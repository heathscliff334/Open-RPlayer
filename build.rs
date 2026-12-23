fn main() {
    println!("cargo:rerun-if-env-changed=MPV_LIB_DIR");
    let target = std::env::var("CARGO_CFG_TARGET_OS").unwrap_or_default();
    if let Ok(dir) = std::env::var("MPV_LIB_DIR") {
        println!("cargo:rustc-link-search=native={dir}");
    } else if target == "macos" {
        for dir in ["/opt/homebrew/lib", "/usr/local/lib"] {
            println!("cargo:rustc-link-search=native={dir}");
        }
    }
    if target == "windows" {
        windows_resources();
    }
}

/// The program's icon and the name Windows shows for it. The application
/// manifest comes from GPUI.
fn windows_resources() {
    println!("cargo:rerun-if-changed=packaging/windows/app.ico");
    let version = env!("CARGO_PKG_VERSION");
    let numbers = version.replace('.', ",");
    let icon = format!("{}/packaging/windows/app.ico", env!("CARGO_MANIFEST_DIR")).replace('\\', "/");
    let script = format!(
        r#"1 ICON "{icon}"
1 VERSIONINFO
FILEVERSION {numbers},0
PRODUCTVERSION {numbers},0
BEGIN
  BLOCK "StringFileInfo"
  BEGIN
    BLOCK "040904b0"
    BEGIN
      VALUE "FileDescription", "Open RPlayer"
      VALUE "ProductName", "Open RPlayer"
      VALUE "FileVersion", "{version}"
      VALUE "ProductVersion", "{version}"
      VALUE "OriginalFilename", "open-rplayer.exe"
    END
  END
  BLOCK "VarFileInfo"
  BEGIN
    VALUE "Translation", 0x409, 1200
  END
END
"#
    );
    let path = std::path::Path::new(&std::env::var("OUT_DIR").expect("cargo sets OUT_DIR")).join("app.rc");
    std::fs::write(&path, script).expect("could not write the resource script");
    embed_resource::compile(&path, embed_resource::NONE)
        .manifest_required()
        .expect("could not compile the Windows resources");
}
