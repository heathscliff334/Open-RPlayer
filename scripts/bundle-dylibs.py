#!/usr/bin/env python3
"""Makes an .app self-contained: copies every non-system library its program
needs into Contents/Frameworks, rewrites the references, collects the licences,
and fails if anything still points outside the bundle.

Usage: bundle-dylibs.py path/to/App.app
"""
import os
import plistlib
import shutil
import subprocess
import sys
from pathlib import Path

SYSTEM = ("/usr/lib/", "/System/")


def run(*command):
    return subprocess.run(command, check=True, capture_output=True, text=True).stdout


def references(binary):
    """Libraries `binary` links to, without itself."""
    own = run("otool", "-D", binary).splitlines()[1:]
    lines = run("otool", "-L", binary).splitlines()[1:]
    return [name for name in (line.split(" (")[0].strip() for line in lines) if name not in own]


def resolve(reference, source):
    """The file a reference stands for, as seen from the library's original place."""
    if reference.startswith("@loader_path/"):
        candidates = [source.parent / reference.split("/", 1)[1]]
    elif reference.startswith("@rpath/"):
        name = reference.split("/", 1)[1]
        candidates = [source.parent / name, Path("/opt/homebrew/lib") / name]
    else:
        candidates = [Path(reference)]
    for candidate in candidates:
        if candidate.exists():
            return candidate.resolve()
    sys.exit(f"cannot find {reference}, needed by {source}")


def minimum_macos(binary):
    for line in run("otool", "-l", binary).splitlines():
        words = line.split()
        if words[:1] == ["minos"]:
            return tuple(int(part) for part in words[1].split("."))
    return (0,)


def copy_licences(libraries, destination):
    components = []
    for library in sorted(libraries):
        parts = library.parts
        if "Cellar" not in parts:
            sys.exit(f"do not know the licence of {library}")
        at = parts.index("Cellar")
        name, version = parts[at + 1], parts[at + 2]
        root = Path(*parts[: at + 3])
        folder = destination / name
        folder.mkdir(parents=True, exist_ok=True)
        for file in root.iterdir():
            if file.is_file() and ("GPL" in file.name or file.name.upper().startswith(("LICENSE", "LICENCE", "COPYING", "COPYRIGHT"))):
                shutil.copyfile(file, folder / file.name)
        components.append(f"{name} {version}  https://formulae.brew.sh/formula/{name}")
    listing = "\n".join(dict.fromkeys(components))
    (destination / "components.txt").write_text(listing + "\n")


def main(app):
    contents = app / "Contents"
    frameworks = contents / "Frameworks"
    frameworks.mkdir(exist_ok=True)
    with open(contents / "Info.plist", "rb") as file:
        info = plistlib.load(file)
    program = contents / "MacOS" / info["CFBundleExecutable"]

    # (file inside the bundle, where it came from)
    queue = [(program, program.resolve())]
    copied = {}
    while queue:
        inside, source = queue.pop()
        for reference in references(source):
            if reference.startswith(SYSTEM):
                continue
            original = resolve(reference, source)
            if original not in copied:
                target = frameworks / original.name
                if target.exists():
                    sys.exit(f"two different libraries are called {original.name}")
                shutil.copyfile(original, target)
                target.chmod(0o755)
                run("install_name_tool", "-id", f"@executable_path/../Frameworks/{target.name}", target)
                copied[original] = target
                queue.append((target, original))
            run("install_name_tool", "-change", reference,
                f"@executable_path/../Frameworks/{copied[original].name}", inside)

    for library in copied.values():
        run("codesign", "--force", "--sign", "-", library)
    for binary in [program, *copied.values()]:
        outside = [r for r in references(binary) if not r.startswith((*SYSTEM, "@executable_path/"))]
        if outside:
            sys.exit(f"{binary} still needs {outside}")

    copy_licences(copied, contents / "Resources" / "licenses")

    # Say which macOS this build really needs, so older ones get a clear message.
    needed = max(minimum_macos(binary) for binary in [program, *copied.values()])
    info["LSMinimumSystemVersion"] = ".".join(map(str, needed))
    with open(contents / "Info.plist", "wb") as file:
        plistlib.dump(info, file)
    print(f"Bundled {len(copied)} libraries; needs macOS {info['LSMinimumSystemVersion']}")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
