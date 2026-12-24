# Open RPlayer Mobile — Product Requirements Document (PRD)

**Status:** Draft (Approved direction — ready for future implementation)
**Target Platform (v1):** Android (minSdk TBD, targetSdk 35/36)
**Future Platform:** iOS (out of scope for v1)
**Stack:** Kotlin + Jetpack Compose (Material 3) + `libmpv`

---

## 1. Product Vision

Bring the calm, distraction-free, play-anything experience of **Open RPlayer** desktop (macOS & Windows) to Android — without bloated ads, forced accounts, or cloud lock-in.

Open RPlayer Mobile uses the same underlying engine (`libmpv`) as desktop so users can open MKV, AVI, WebM, MP4, and embedded/external subtitles directly with no conversion step, wrapped in a native touch-first Material 3 interface sharing the desktop brand (**cinema dark + Rust Ember `#F97316`**).

## 2. Goals & Non-Goals

### Goals (v1 / MVP)
- Play local media files directly via Android's Storage Access Framework (`content://`) and `ACTION_VIEW` intents ("Open with Open RPlayer").
- Play direct `http://` and `https://` video stream URLs.
- Mirror desktop playback safety and resume semantics (30-day retention, resume between 5% and 95% progress).
- Provide effortless one-handed & landscape touch controls: vertical brightness/volume swipes, horizontal seek swipe, double-tap ±10s, playback lock.
- Support embedded and external subtitle (`.srt`, `.ass`) and audio track selection plus playback speed control (`0.5×`–`2.0×`).
- Support native Android Picture-in-Picture (PiP) with compact controls.

### Non-Goals (v1)
- No Rust/GPUI port to mobile (desktop UI is mouse/keyboard oriented; `gpui-mobile` is early v0.1.0).
- No account system, cloud sync, telemetry, or ads.
- No full media library indexer / DLNA / SMB / torrent streaming in v1.
- No custom video filters, equalizer, or frame-by-frame editor in v1.
- No Play Store submission work until distribution path is decided.
- No iOS build in v1.

## 3. Target Users & Distribution

### Primary Use Cases
1. Watching downloaded local videos (MKV/MP4/WebM/AVI) with multi-language subtitles on Android phones.
2. Opening direct video URLs (`http://` / `https://`) without switching apps.
3. Picking up a long video right where the user stopped, even days later.
4. Continuing playback in a floating PiP window while checking chats or other apps.

### Distribution Notes (Important)
Starting **30 September 2026**, Android developer verification rules apply to APK sideloading outside Play Store in Indonesia and Singapore:
- **Personal / close friends:** Hobbyist developer account (no ID verification, device count limit).
- **Public APK on GitHub Releases:** Full developer account (ID verification + $25 fee).
- **Google Play Store:** Play handles updates (in-app updater would not be needed).

> **Open Decision:** Final distribution target (personal sideload vs public GitHub APK vs Play Store) is deferred until after MVP works locally.

## 4. MVP Scope & Acceptance Criteria

### P0 — Core Playback & Entry
| ID | Requirement | Acceptance Criteria |
|---|---|---|
| F-01 | Open local file | User can pick a video via system file picker (SAF) or launch from Files/gallery via `ACTION_VIEW`. Persists read URI permission where granted so recent files stay reopenable. |
| F-02 | Open stream URL | User can paste an `http://` or `https://` URL and play it. Other schemes (`edl://`, `av://`, etc.) are rejected before passing to `libmpv`, matching desktop `src/source.rs`. |
| F-03 | Direct format playback | Plays MP4, MOV, MKV, AVI, WebM directly via `libmpv` with hardware decoding enabled by default (fallback to software decoding). |
| F-04 | Transport controls | Play/pause, seek bar scrubbing, skip `-10s` / `+10s`, tabular elapsed/total timestamps (`01:45 / 10:34`). Auto-hide overlay after inactivity; tap toggles visibility. |
| F-05 | Fullscreen & orientation | Auto-rotate / manual rotate toggle, immersive system bars (edge-to-edge), display-cutout safe padding for controls. |

### P1 — Touch Gestures, Resume & Tracks
| ID | Requirement | Acceptance Criteria |
|---|---|---|
| F-06 | Swipe gestures | Left vertical drag adjusts screen brightness with vertical pill HUD. Right vertical drag adjusts media volume with vertical pill HUD (`0%–100%`). Horizontal drag previews and seeks timeline. |
| F-07 | Double-tap & Lock | Double-tap left/right skips `-10s` / `+10s`. Lock toggle hides/disables player controls & gestures until unlocked. |
| F-08 | Resume history | Saves playback position per media item (keyed by URI/identifier + file size where available). Retains up to 30 days. Resumes only when saved progress is strictly between **5% and 95%**. |
| F-09 | Home & Recent Files | Displays "Continue Watching" hero card (when resumable item exists) with thin ember-orange progress bar, recent files list, and quick "Open File" / "Open URL" bottom actions. |
| F-10 | Speed control | Bottom sheet offers `0.5×`, `0.75×`, `1.0×`, `1.25×`, `1.5×`, `2.0×` speed chips. Current speed is reflected on the landscape speed pill. |
| F-11 | Audio & Subtitle tracks | Lists embedded audio and subtitle tracks from `libmpv` with radio selection (plus `Off` for subtitles). Allows loading an external `.srt` / `.ass` file via SAF picker. |
| F-12 | Picture-in-Picture (PiP) | Enters native Android PiP manually via button (and optionally on Home gesture while playing). Displays close, expand/return, `-10s`, play/pause, `+10s` remote actions. |

### P2 — Polish (After MVP)
- Aspect-ratio / zoom modes (`Fit`, `Fill`, `16:9`, `Original`).
- Audio focus & Bluetooth/headset unplug auto-pause (may promote into P1 if straightforward).
- MediaSession / notification controls when backgrounding audio.
- Same-name external subtitle auto-discovery inside granted folder trees.
- Subtitle styling options (font size, vertical offset, background opacity).
- Long-press `2.0×` temporary boost gesture.
- Local video folder browser (MediaStore opt-in) with search.
- Optional in-app update check (only if distributed via GitHub Releases, signed with minisign).

## 5. Non-Functional Requirements

- **Performance:** Smooth hardware-accelerated 1080p/4K playback on real Android devices; zero dropped UI frames on gesture HUD overlays.
- **Reliability:** Atomic/safe persistence for history (crash mid-write must never corrupt resume data); graceful error states for unreadable URIs, revoked permissions, or unreachable URLs.
- **Privacy & Safety:** Strict URL scheme allowlist (`http`, `https`, `content`, `file`); no analytics SDKs; no unnecessary storage permissions (prefer SAF over `MANAGE_EXTERNAL_STORAGE`).
- **Licensing:** App code MIT; packaged `libmpv`/FFmpeg binaries are GPL — include third-party notices equivalent to desktop `packaging/THIRD-PARTY-NOTICES.md`.

## 6. Success Criteria for v1

- Installs cleanly as a debug/release APK on a real Android device via USB debugging and runs basic UI smoke checks on `Pixel_4_API_34`.
- Plays a sample MKV with embedded subtitles and multiple audio tracks, resumes accurately after closing and reopening, switches speed/tracks via bottom sheet, responds smoothly to brightness/volume/seek swipes, and transitions into/out of native Android PiP without losing playback state.

## 7. Phased Execution Plan (Future)

1. **Phase 0 — Scaffold:** Create Gradle Kotlin DSL project (`open-rplayer-mobile`), integrate `dev.jdtech.mpv:libmpv`, verify debug APK builds and launches on emulator.
2. **Phase 1 — Core Player:** `libmpv` surface + hardware decode, SAF file picker, URL open dialog, URL allowlist, immersive landscape controls, play/pause/seek.
3. **Phase 2 — Gestures & Tracks:** Swipe brightness/volume/seek HUDs, double-tap ±10s, lock mode, Material 3 bottom sheet for speed, audio, embedded & external subtitles.
4. **Phase 3 — Home, Resume & PiP:** Home/Continue Watching screen, atomic 30-day 5%–95% history store, native Android PiP with remote actions, audio focus handling.
5. **Phase 4 — Real-Device QA & Distribution:** Test MKV/MP4/WebM/AVI 1080p/4K on physical Android device; decide sideload vs GitHub Release vs Play Store packaging.
