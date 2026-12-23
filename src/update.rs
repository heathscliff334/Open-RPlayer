//! Updates from GitHub releases: find a newer tag, download, verify, install.
//!
//! Every package is signed with minisign and the signature names the file, so
//! neither a changed package nor an older one under a new name is installed.
//! Downloads go through the curl that macOS and Windows ship with.

use std::{
    fs,
    path::{Path, PathBuf},
    process::Command,
};

use minisign_verify::{PublicKey, Signature};

const REPOSITORY: &str = "https://github.com/heathscliff334/Open-RPlayer";
/// The public half of the release signing key, the same as packaging/minisign.pub.
const PUBLIC_KEY: &str = "RWSV8ut0eUKxieJU5dbr86sc1la/133Qb+Ac1QmV57M+wV3uFuGDfI8T";

pub const CURRENT: &str = env!("CARGO_PKG_VERSION");

fn version(text: &str) -> Option<[u64; 3]> {
    let mut parts = text.split('.').map(|part| part.parse().ok());
    let version = [parts.next()??, parts.next()??, parts.next()??];
    parts.next().is_none().then_some(version)
}

/// The version in the address "releases/latest" redirects to, if it is newer.
fn newer(redirect: &str, current: &str) -> Option<String> {
    let tag = redirect.trim().rsplit_once("/releases/tag/v")?.1;
    (version(tag)? > version(current)?).then(|| tag.to_string())
}

/// The newest released version, when it is newer than this one.
pub fn latest() -> Result<Option<String>, String> {
    let nowhere = if cfg!(windows) { "NUL" } else { "/dev/null" };
    let redirect = run(curl()
        .args([
            "--max-time",
            "30",
            "--output",
            nowhere,
            "--write-out",
            "%{redirect_url}",
        ])
        .arg(format!("{REPOSITORY}/releases/latest")))?;
    Ok(newer(&String::from_utf8_lossy(&redirect), CURRENT))
}

/// What can be replaced by an update: the app bundle on macOS, the program on
/// Windows. A copy started from a build folder is left alone.
pub fn installed_at() -> Result<PathBuf, String> {
    let not_installed = || "Only an installed copy of Open RPlayer can update itself.".to_string();
    let program = std::env::current_exe().map_err(|_| not_installed())?;
    let installed = if cfg!(target_os = "macos") {
        // OpenRPlayer.app/Contents/MacOS/open-rplayer
        program
            .ancestors()
            .nth(3)
            .filter(|bundle| bundle.extension().is_some_and(|extension| extension == "app"))
            .map(Path::to_path_buf)
    } else {
        // The Windows installer leaves its uninstaller beside the program.
        (cfg!(windows) && program.with_file_name("unins000.exe").is_file()).then_some(program)
    };
    installed.ok_or_else(not_installed)
}

fn package_name(version: &str) -> String {
    if cfg!(windows) {
        format!("OpenRPlayer-{version}-x64-setup.exe")
    } else {
        format!("OpenRPlayer-{version}-arm64.dmg")
    }
}

/// Downloads `version`, checks its signature and gets it ready to replace
/// `installed`. The app has to quit afterwards for the replacement to happen.
pub fn install(version: &str, installed: &Path) -> Result<(), String> {
    let folder = std::env::temp_dir().join(format!("open-rplayer-update-{}", std::process::id()));
    let _ = fs::remove_dir_all(&folder);
    fs::create_dir(&folder).map_err(|error| format!("Could not create a folder for the download: {error}"))?;

    let name = package_name(version);
    let address = format!("{REPOSITORY}/releases/download/v{version}/{name}");
    let package = folder.join(&name);
    let follow = ["--location", "--proto-redir", "=https", "--max-time", "900"];
    run(curl().args(follow).arg("--output").arg(&package).arg(&address))?;
    let signature = run(curl().args(follow).arg(format!("{address}.minisig")))?;

    let data = fs::read(&package).map_err(|error| format!("Could not read the download: {error}"))?;
    verify(&data, &String::from_utf8_lossy(&signature), &name, PUBLIC_KEY)?;
    replace(&package, installed)
}

fn verify(data: &[u8], signature: &str, name: &str, key: &str) -> Result<(), String> {
    let refused = |why: String| format!("The download is not signed by Open RPlayer and was not installed ({why}).");
    let key = PublicKey::from_base64(key).map_err(|error| refused(error.to_string()))?;
    let signature = Signature::decode(signature).map_err(|error| refused(error.to_string()))?;
    key.verify(data, &signature, false)
        .map_err(|error| refused(error.to_string()))?;
    if signature.trusted_comment() != format!("file:{name}") {
        return Err(refused("it was signed as a different file".into()));
    }
    Ok(())
}

#[cfg(windows)]
fn replace(installer: &Path, _installed: &Path) -> Result<(), String> {
    Command::new(installer)
        .args(["/SILENT", "/NORESTART", "/CLOSEAPPLICATIONS"])
        .spawn()
        .map(drop)
        .map_err(|error| format!("Could not start the installer: {error}"))
}

/// Copies the new app next to the old one while errors can still be shown, then
/// leaves a small script behind that swaps them once this app has quit.
#[cfg(unix)]
fn replace(image: &Path, bundle: &Path) -> Result<(), String> {
    let staging = bundle.with_file_name(".OpenRPlayer-update.app");
    let previous = bundle.with_file_name(".OpenRPlayer-previous.app");
    let mount = image.with_extension("mount");

    run(Command::new("/usr/bin/hdiutil")
        .args(["attach", "-nobrowse", "-readonly", "-mountpoint"])
        .arg(&mount)
        .arg(image))?;
    let _ = fs::remove_dir_all(&staging);
    let copied = run(Command::new("/usr/bin/ditto")
        .arg(mount.join("OpenRPlayer.app"))
        .arg(&staging));
    let _ = run(Command::new("/usr/bin/hdiutil").arg("detach").arg(&mount));
    copied
        .map_err(|error| format!("Move Open RPlayer to the Applications folder and try again.\n{error}"))
        .and_then(|_| {
            run(Command::new("/usr/bin/codesign")
                .args(["--verify", "--deep", "--strict"])
                .arg(&staging))
        })
        .inspect_err(|_| drop(fs::remove_dir_all(&staging)))?;

    swap_after_exit(std::process::id(), &staging, bundle, &previous, "/usr/bin/open")
        .map(drop)
        .map_err(|error| format!("Could not start the update: {error}"))
}

#[cfg(unix)]
fn swap_after_exit(
    process: u32,
    staging: &Path,
    bundle: &Path,
    previous: &Path,
    opener: &str,
) -> std::io::Result<std::process::Child> {
    use std::{os::unix::process::CommandExt, process::Stdio};

    // The old app is only deleted once the new one is in its place.
    const SCRIPT: &str = r#"
        while kill -0 "$1" 2>/dev/null; do sleep 0.2; done
        rm -rf "$4"
        if mv "$3" "$4"; then
            if mv "$2" "$3"; then rm -rf "$4"; else mv "$4" "$3"; fi
        fi
        rm -rf "$2"
        "$5" "$3"
    "#;
    Command::new("/bin/sh")
        .args(["-c", SCRIPT, "sh"])
        .arg(process.to_string())
        .args([staging, bundle, previous])
        .arg(opener)
        // Its own group, so that it outlives the app.
        .process_group(0)
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::null())
        .spawn()
}

fn curl() -> Command {
    let program = if cfg!(windows) {
        let windows = std::env::var_os("SystemRoot").unwrap_or_else(|| r"C:\Windows".into());
        PathBuf::from(windows).join("System32").join("curl.exe")
    } else {
        "/usr/bin/curl".into()
    };
    let mut command = Command::new(program);
    command.args(["--silent", "--show-error", "--fail", "--proto", "=https"]);
    command.args(["--connect-timeout", "15"]);
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        command.creation_flags(CREATE_NO_WINDOW);
    }
    command
}

/// Runs a command and returns what it printed, or what it complained about.
fn run(command: &mut Command) -> Result<Vec<u8>, String> {
    let output = command.output().map_err(|error| error.to_string())?;
    if output.status.success() {
        Ok(output.stdout)
    } else {
        Err(String::from_utf8_lossy(&output.stderr).trim().to_string())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn offers_only_newer_releases() {
        let tag = |tag| format!("https://github.com/x/y/releases/tag/{tag}");
        assert_eq!(newer(&tag("v0.2.0"), "0.1.0"), Some("0.2.0".into()));
        assert_eq!(newer(&tag("v0.10.0"), "0.9.0"), Some("0.10.0".into()));
        assert_eq!(newer(&tag("v0.1.0"), "0.1.0"), None);
        assert_eq!(newer(&tag("v0.0.9"), "0.1.0"), None);
        assert_eq!(newer(&tag("v1.0.0-beta"), "0.1.0"), None);
        // What GitHub answers while there is no release.
        assert_eq!(newer("https://github.com/x/y/releases", "0.1.0"), None);
    }

    #[test]
    fn installs_only_what_was_signed_for_that_name() {
        // Signed with a throwaway key: minisign -S -t file:OpenRPlayer-9.9.9.dmg
        let key = "RWRg9Z30laWqCZl0i68l1cX7+ipwJsLdcuAUyEiJ/U5xOiLtEY691mAs";
        let signature = "untrusted comment: signature from minisign secret key\n\
            RURg9Z30laWqCbYBdZeM+YQJSSF+BRkb4fhBaoz/DDiwQrZ7/paphA4iNIgUE5ifQapQrmjM5vQKx9qjZCeLnHPWlGf+GOxCXgI=\n\
            trusted comment: file:OpenRPlayer-9.9.9.dmg\n\
            B7N2EejSQk1ccO5BOaUwca6WWNrpeFVq7wfbr3Tq0RJ9VZjzmN0DVnd6lG3mt8UaGKIF4Hy0s+eiWLYDuxQMCQ==\n";
        let package = b"open rplayer test package";
        let name = "OpenRPlayer-9.9.9.dmg";

        assert_eq!(verify(package, signature, name, key), Ok(()));
        assert!(verify(b"something else", signature, name, key).is_err());
        assert!(verify(package, signature, "OpenRPlayer-10.0.0.dmg", key).is_err());
        assert!(verify(package, signature, name, PUBLIC_KEY).is_err());
        assert!(verify(package, "not a signature", name, key).is_err());
    }

    #[cfg(unix)]
    #[test]
    fn swaps_the_app_after_it_has_quit() {
        let folder = std::env::temp_dir().join(format!("rplayer-swap-{}", std::process::id()));
        let [staging, bundle, previous] =
            ["new.app", "installed app.app", "previous.app"].map(|name| folder.join(name));
        for (app, content) in [(&staging, "new"), (&bundle, "old")] {
            fs::create_dir_all(app).unwrap();
            fs::write(app.join("version"), content).unwrap();
        }

        let mut app = Command::new("/bin/sleep").arg("1").spawn().unwrap();
        let mut swap = swap_after_exit(app.id(), &staging, &bundle, &previous, "true").unwrap();
        std::thread::sleep(std::time::Duration::from_millis(400));
        assert_eq!(fs::read_to_string(bundle.join("version")).unwrap(), "old");

        app.wait().unwrap();
        assert!(swap.wait().unwrap().success());
        assert_eq!(fs::read_to_string(bundle.join("version")).unwrap(), "new");
        assert!(!staging.exists() && !previous.exists());
        fs::remove_dir_all(folder).unwrap();
    }
}
