<div align="center">

# ▶️ RedTube (ردتیوب)

**A clean, free and privacy-focused YouTube client for Android**

Built with Jetpack Compose • Media3 • NewPipeExtractor — with full Persian (RTL) support

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-red.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](#)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin&logoColor=white)](#)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](#)
[![Release](https://img.shields.io/github/v/release/shadowrunner12/RedTube?color=D32F2F)](https://github.com/shadowrunner12/RedTube/releases)

[🇮🇷 فارسی](README.md) &nbsp;|&nbsp; 🇬🇧 English

</div>

---

## 📸 Screenshots

<div align="center">
<img src="docs/screenshots/home.jpg" width="23%" alt="Home" />
<img src="docs/screenshots/player.jpg" width="23%" alt="Player" />
<img src="docs/screenshots/downloads.jpg" width="23%" alt="Downloads" />
<img src="docs/screenshots/settings.jpg" width="23%" alt="Settings (Persian)" />

<sub>Home • Player & SponsorBlock • Offline downloads • Persian settings (AMOLED)</sub>
</div>

> The images above are design mockups and may differ slightly from the exact current UI.

## ✨ Features

| | |
|---|---|
| 🎨 **Material 3 UI** | Dynamic Color (Android 12+), Light / Dark / Pure-Black AMOLED themes, bundled **Vazirmatn** font, Unicode BiDi isolation |
| 👤 **Guest Mode** | No account needed; local subscriptions via RSS, import from **Google Takeout** (CSV/JSON) and **NewPipe** |
| 🔐 **Optional Google Sign-In** | Isolated WebView with no JS bridge, **Android Keystore (AES-256-GCM)** encrypted session, one-tap sign-out & wipe |
| 🎬 **Ad-free playback** | Media3 / ExoPlayer, up to 4K, audio-only, 0.25x–3x speed, original-audio lock (no auto-dub) |
| 🖐️ **Advanced controls** | Mini-player, fullscreen, double-tap seek, brightness/volume swipe, background playback & PiP |
| ⏭️ **SponsorBlock** | Auto-skip with privacy-preserving hash-prefix lookup and instant Undo |
| 👎 **Return YouTube Dislike** | Optional dislike counts |
| 📱 **Shorts & Music** | Shorts pager and Music mode (both hideable) |
| 🕶️ **Incognito** | Pauses watch history |
| ⬇️ **Offline downloads** | MP4 or M4A via WorkManager, no broad storage permission |

## 🔒 Privacy & Security

- ❌ No trackers, analytics, telemetry or remote config
- 🔒 HTTPS only (`usesCleartextTraffic=false`), `allowBackup=false`
- 🧩 Minimal permissions: `INTERNET`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`
- 🌐 Only talks to YouTube/Google, SponsorBlock (optional) and Return YouTube Dislike (optional)

## 🛠️ Tech Stack

Kotlin • Jetpack Compose (Material 3) • Media3 ExoPlayer • NewPipeExtractor • Room • DataStore • WorkManager • OkHttp • Coil 3 • kotlinx.serialization

## 🚀 Build & Run

**Requirements:** JDK 17+ and Android SDK 35 (`minSdk = 26`)

```bash
# Debug build + unit tests
./gradlew assembleDebug testDebugUnitTest

# Release build (R8)
./gradlew assembleRelease
```

Debug output: `app/build/outputs/apk/debug/app-debug.apk`
To sign release builds, copy `signing.properties.example` to `signing.properties` and fill in your keystore.

### 🏷️ Versioning & automated releases

```bash
python3 scripts/version_manager.py show        # show version
python3 scripts/version_manager.py bump patch  # 1.1.4 → 1.1.5
python3 scripts/version_manager.py bump minor  # 1.1.4 → 1.2.0
python3 scripts/version_manager.py set 1.3.0   # set manually
```

To build and publish an APK on GitHub, either run the **Build & Release Version** workflow from the **Actions** tab, or change `VERSION_NAME` in `version.properties` on `main`.

## 📚 More docs

- [DECISIONS.md](DECISIONS.md) — architecture decisions & changelog
- [MANUAL_TEST_CHECKLIST.md](MANUAL_TEST_CHECKLIST.md) — manual QA checklist

## ⚖️ License & Legal

RedTube is an independent open-source project licensed under the [GNU GPL v3.0](LICENSE). It is not affiliated with, endorsed by, or sponsored by Google LLC or YouTube. Users are responsible for complying with applicable laws and terms of service.

<div align="center">

⭐ If you like this project, give it a star!

</div>
