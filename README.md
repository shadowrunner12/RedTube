# RedTube (ردتیوب)

[نسخه فارسی (Farsi README)](README.fa.md)

A clean, privacy-focused, Material 3 YouTube client for Android built with Jetpack Compose, Media3 (ExoPlayer), and NewPipeExtractor — featuring full English and Persian (Farsi) RTL localization.

## Features

- **Material 3 UI/UX**: Dynamic Color (Android 12+), Light, Dark, and Pure-Black AMOLED themes, subtle transitions, and bundled Vazirmatn font for crisp Persian + Latin typography with Unicode BiDi isolation.
- **Guest Mode & Optional Google Sign-In**:
  - Works out of the box with zero account required.
  - Local subscriptions with fast concurrent YouTube Atom RSS feed fetching and Google Takeout (CSV/JSON) + NewPipe JSON import.
  - Optional Google sign-in via an isolated, zero-JS-bridge WebView with Android Keystore AES-256-GCM encrypted session storage and one-tap Sign-out & Wipe.
- **Ad-Free Playback & Controls**:
  - Media3 (ExoPlayer) adaptive/merged video + audio streaming, quality selector (up to 4K + Audio Only), playback speed (0.25x–3.0x), and original-audio track lock to prevent YouTube auto-dubbing.
  - Persistent collapsible mini-player, full-screen player with configurable auto-rotate, customizable double-tap seek (5s–30s), vertical swipe gestures for brightness & volume, and keep-screen-on option.
  - Background playback via `MediaSessionService` and Picture-in-Picture (PiP).
- **Community Privacy Integrations**:
  - **SponsorBlock**: Privacy-preserving SHA-256 4-char hash-prefix lookup with automatic segment skipping, configurable categories, and instant Undo.
  - **Return YouTube Dislike**: Optional dislike count display (hideable in Settings).
- **Modes & Offline**:
  - **Shorts** vertical pager (hideable in Settings).
  - **Music Mode** toggle for audio-first playback and music search/trending (hideable in Settings).
  - **Incognito Mode** pauses watch history and bypasses signed-in account feeds.
  - **Offline Downloads** via WorkManager with quality picker (MP4 video qualities or M4A audio-only) and foreground progress notification saved to app-private external media directories.

## Privacy & Network Endpoints

- Zero third-party analytics, zero crash reporting, zero telemetry, zero remote config.
- `android:allowBackup="false"`, `android:usesCleartextTraffic="false"`, system certificate validation untouched.
- Only contacted endpoints:
  1. YouTube / Google (`youtube.com`, `googlevideo.com`, `accounts.google.com` during optional login)
  2. YouTube image CDNs (`i.ytimg.com`, `yt3.ggpht.com`)
  3. SponsorBlock (`sponsor.ajay.app`, hash-prefix only, disableable)
  4. Return YouTube Dislike (`returnyoutubedislikeapi.com`, disableable)

## Build & Run

### Prerequisites
- JDK 17+ (tested on OpenJDK 21)
- Android SDK Platform 35 (`compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`)

### Debug Build & Unit Tests
```bash
./gradlew assembleDebug testDebugUnitTest
```
Output APK: `app/build/outputs/apk/debug/app-debug.apk`

### Release Build (R8 Minified + Resource Shrunk)
```bash
./gradlew assembleRelease
```
Output APK: `app/build/outputs/apk/release/app-release-unsigned.apk` (or `app-release.apk` when signing is configured).

To sign a release build, either copy `signing.properties.example` to `signing.properties` (gitignored) or export:
- `REDTUBE_KEYSTORE_PATH`
- `REDTUBE_KEYSTORE_PASSWORD`
- `REDTUBE_KEY_ALIAS`
- `REDTUBE_KEY_PASSWORD`

### Version Manager & GitHub Actions Build
App versioning is managed centrally in `version.properties` (`VERSION_NAME` & `VERSION_CODE`) via `scripts/version_manager.py`:
```bash
python3 scripts/version_manager.py show          # Display current version
python3 scripts/version_manager.py bump patch    # Bump patch (1.1.4 -> 1.1.5) & versionCode +1
python3 scripts/version_manager.py bump minor    # Bump minor (1.1.4 -> 1.2.0) & versionCode +1
python3 scripts/version_manager.py set 1.3.0     # Set an explicit version
```
To build a new APK/Release directly on GitHub after editing files manually:
1. **From GitHub Actions ("Build & Release Version")**: click **Run workflow** and choose `patch`, `minor`, `major`, `custom`, or `current`.
2. **Or edit `version.properties` directly on `main`**: changing `VERSION_NAME` to a new version automatically builds and publishes a new GitHub Release (`v<VERSION_NAME>`).

## Pinned Dependencies & Licenses

| Library | Version | License |
|---|---|---|
| NewPipeExtractor | `v0.27.1` | GPL-3.0 |
| Jetpack Compose BOM | `2025.02.00` | Apache-2.0 |
| AndroidX Media3 (ExoPlayer / Session / UI) | `1.5.1` | Apache-2.0 |
| AndroidX Room | `2.6.1` | Apache-2.0 |
| AndroidX DataStore Preferences | `1.1.3` | Apache-2.0 |
| AndroidX Navigation Compose | `2.8.8` | Apache-2.0 |
| AndroidX WorkManager | `2.10.0` | Apache-2.0 |
| AndroidX ProfileInstaller | `1.4.1` | Apache-2.0 |
| OkHttp | `4.12.0` | Apache-2.0 |
| Coil 3 (Compose + OkHttp) | `3.1.0` | Apache-2.0 |
| kotlinx.serialization-json | `1.8.0` | Apache-2.0 |
| kotlinx.coroutines | `1.10.1` | Apache-2.0 |
| Vazirmatn Font | `v33.003` | SIL OFL-1.1 |

## Legal Note

RedTube is an independent, free and open-source project licensed under the GNU GPL v3.0. It is not affiliated with, endorsed by, or sponsored by Google LLC or YouTube. Users are responsible for complying with applicable laws and terms of service in their jurisdiction.

## License

Licensed under the [GNU General Public License v3.0](LICENSE).
