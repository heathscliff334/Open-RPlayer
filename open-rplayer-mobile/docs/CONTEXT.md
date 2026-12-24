# Open RPlayer Mobile — Project Context

**Last updated:** 2026-12-24
**Location:** `open-Rplayer/open-rplayer-mobile/`
**Implementation status:** First Android version (0.1.0) implemented, not released

---

## 1. Relationship to Desktop Open RPlayer

| Aspect | Desktop (`..`) | Mobile (`open-rplayer-mobile/`) |
|---|---|---|
| Platforms | macOS (Apple Silicon, 15+), Windows 10/11 x64 | Android (first); iOS later if desired |
| Current version | `0.1.1` (MIT code, GPL bundled installers) | `0.1.0`, not released |
| UI stack | Rust + GPUI (`0.3.0`) + GPUI Component (`1.1.0`) | Kotlin + Jetpack Compose + Material 3 |
| Playback engine | `libmpv` via `libmpv2` (`7`) / `libmpv2-sys` (`4`) | `libmpv` via Maven (`dev.jdtech.mpv:libmpv:1.1.0`) |
| Packaging / updates | macOS `.dmg`, Windows Inno Setup `-setup.exe`, minisign-verified OTA | APK sideload first (Play Store / GitHub Release decision deferred) |

### Why Kotlin + Compose Instead of Rust + GPUI?
- Desktop UI is designed for mouse, keyboard, and menu bars — very little UI code would be reusable on mobile.
- `gpui-mobile` is a third-party crate at `0.1.0` and is not mature enough for production video surfaces, PiP, and Android lifecycle integration.
- Using `libmpv` natively from Kotlin gives parity on codec/container/subtitle support while unlocking native Android PiP, SAF intents, audio focus, and smooth Compose Material 3 UI.
- Desktop logic worth mirroring in Kotlin (conceptually, not via FFI):
  - **Source allowlist** (`../src/source.rs`): only accept local files/`content://` and `http://`/`https://` — block unsafe mpv schemes like `edl://` and `av://`.
  - **Resume history** (`../src/history.rs`): 30-day retention, only save positions strictly between `5%` and `95%`, validate against file size to detect replaced files, atomic write (temp file + rename).
  - **Brand & icons** (`../packaging/macos/AppIcon.svg`, `../assets/icons/`): Ribbon-R Rust Ember icon and crisp minimalist playback icons.

## 2. Confirmed Local Development Environment (Mac)

Checked on **2026-12-24**:

| Tool | Status |
|---|---|
| Android Studio | Installed (`/Applications/Android Studio.app`) |
| JDK | OpenJDK 17 at `JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home` (Android Studio JBR is OpenJDK 25.0.3) |
| Android SDK | `~/Library/Android/sdk` — platforms `31`, `33`, `34`, `35`, `36`, `37.0`; build-tools `34.0.0`, `35.0.0`, `36.0.0` |
| NDK | `26.3.11579264`, `27.1.12297006`, `28.2.13676358` |
| Emulator / AVDs | `Pixel_4`, `Pixel_4_API_34` (Android 14; `emulator-5554` verified online) |
| System images | `android-34` (Play Store, arm64-v8a), `android-37.1` (Play Store 16 KB page size, arm64-v8a) |
| CLI `gradle` / `kotlinc` | Not installed globally — fine, project will use Gradle wrapper (`./gradlew`) |
| Disk / RAM | ~128 GB free / 16 GB RAM |

> **Testing note:** Use the emulator for UI/layout/navigation checks, but test actual video decoding performance (especially 1080p/4K HDR) on a **real Android device** over USB debugging. Also watch out for **16 KB page size** native library compatibility on newer Android versions (note the `android-37.1` `ps16k` image installed).

## 3. Architecture

```text
open-rplayer-mobile/
├── player/   # Android library, no UI
│   └── Contract.kt       # State and actions shared by the engine and the UI
│       MpvPlayer.kt      # libmpv lifecycle, events, tracks, seek, speed, surface
│       Source.kt         # Allowlist: content/file/http/https only
│       HistoryStore.kt   # Watch history and resume (30 days, 5%–95%)
│       Labels.kt         # Track and quality labels
└── app/
    ├── MainActivity.kt   # Home, Open file, Open URL
    ├── PlayerActivity.kt # Playback screen, PiP, audio focus, rotation
    ├── ui/               # HomeScreen, PlayerScreen, TracksSpeedSheet, Theme
    └── src/debug/        # GalleryActivity: every screen with sample data
```

### Technical notes
1. **libmpv:** all bundled `.so` files are aligned for 16 KB pages.
2. **Decoding:** `hwdec=mediacodec,mediacodec-copy` on a `SurfaceView`. Emulators use software decoding for H.264/HEVC because their decoders hang.
3. **Files:** `content://` videos are opened by the app and handed to mpv as `fd://`; no storage permission is needed. Users can't enter `fd://` themselves.
4. **HTTPS:** mpv has no certificate list on Android, so the system's list is written to the cache folder. Bad certificates are refused.
5. **PiP and rotation:** `PlayerActivity` handles its own configuration changes, so libmpv keeps running.

## 4. Reference Files in Parent Repo

- [../README.md](../README.md) — Desktop feature list, keyboard shortcuts, licensing note
- [../Cargo.toml](../Cargo.toml) — Desktop version (`0.1.1`) and dependencies
- [../src/history.rs](../src/history.rs) — Resume position rules (`MAX_AGE_SECS`, `0.05..0.95`, size check, atomic rename)
- [../src/source.rs](../src/source.rs) — Allowed URI scheme validation
- [../packaging/macos/AppIcon.svg](../packaging/macos/AppIcon.svg) — Ribbon R Rust Ember SVG icon source
- [../packaging/THIRD-PARTY-NOTICES.md](../packaging/THIRD-PARTY-NOTICES.md) — GPL notices reference for bundled libmpv/FFmpeg
- [../assets/icons/](../assets/icons/) — Desktop SVG icon set (`back-10`, `forward-10`, `play`, `pause`, `pip-enter`, `pip-exit`, `fullscreen`, `speaker-*`, `chevron-down`, `xmark`)

**App ID:** `com.laurenscodes.open_rplayer` (final; the code package stays `dev.openrplayer.mobile`).

## 5. Open Questions

- Distribution: Play Store, or a signed APK on GitHub Releases?
- Keep inside this repo or split later?
