# Open RPlayer Mobile

Android mobile companion to [Open RPlayer](../README.md), built natively with **Kotlin**, **Jetpack Compose (Material 3)**, and **libmpv**.

> **Status:** The first Android version (0.1.0) works from a local build. It has not been released.

## Build

Needs JDK 17+ and Android SDK platform 37.

```bash
./gradlew :app:assembleDebug                      # all CPU types
./gradlew :app:testDebugUnitTest :player:testDebugUnitTest
./gradlew :player:connectedDebugAndroidTest :app:connectedDebugAndroidTest   # needs a device
```

- `player/`: video engine (libmpv), address checks and watch history. No UI.
- `app/`: activities and the Compose UI.

The app bundles `dev.jdtech.mpv:libmpv`, which is GPL-3.0-or-later, so a built APK must be distributed under the GPL.

## Documents

| Document | Purpose |
|---|---|
| [docs/PRD.md](docs/PRD.md) | Product goals, scope (MVP vs future), user stories, acceptance criteria, distribution notes |
| [docs/CONTEXT.md](docs/CONTEXT.md) | Relationship to desktop Open RPlayer, confirmed local toolchain, architecture, security & licensing notes |
| [docs/DESIGN.md](docs/DESIGN.md) | Visual identity (locked dark + Rust Ember), color/type tokens, screen specs, gesture matrix, asset inventory |

## Visual Mockups

- [Landscape Player & Gesture Controls](docs/assets/landscape-player-mockup.jpg)
- [Portrait Screens — Home & Resume, Tracks & Speed, PiP](docs/assets/portrait-screens-mockup.png)
- [App Icon Source (Ribbon R — Rust Ember)](docs/assets/app-icon.svg)
