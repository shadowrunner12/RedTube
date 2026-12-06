# SadafTube Manual Test Checklist

## Phase 1 — Core Playback, Theme, RTL & Guest Mode
- [ ] Cold launch on a mid-range device completes smoothly with no ANR or jank.
- [ ] Switch themes in Settings: System, Light, Dark, Pure-Black AMOLED; verify pure `#000000` background on AMOLED.
- [ ] Toggle Dynamic Color (Android 12+) on/off and confirm color scheme updates.
- [ ] Switch Language to فارسی (Persian): verify full RTL layout mirroring, Vazirmatn font rendering, and mixed Persian + English titles (no scrambled punctuation or reversed timestamps like `12:34`).
- [ ] Browse Home Trending feed in Guest Mode; pull to refresh.
- [ ] Open Search, type a query, verify live suggestions appear, run search, and play a video.
- [ ] Verify ad-free playback, open Quality selector (switch between 360p/720p/1080p/Audio Only), and verify playback resumes smoothly from the same position.
- [ ] Minimize player to Mini-Player bar; verify play/pause, expand, and close controls.

## Phase 2 — Channels, Subscriptions, RSS, Import, Library, SponsorBlock & Gestures
- [ ] Tap a channel name/avatar to open `ChannelScreen`; subscribe and unsubscribe.
- [ ] Open `Subscriptions` tab; verify subscribed channels strip and merged RSS video feed load.
- [ ] Import a Google Takeout `subscriptions.csv` (and/or NewPipe `.json`) via the upload button; verify imported count toast and RSS feed refresh.
- [ ] Play a video with known SponsorBlock segments; verify automatic skip, "Skipped <category>" pill, and pressing **Undo** jumps back without re-skipping.
- [ ] Verify Return YouTube Dislike count appears next to Likes (and disappears when disabled in Settings).
- [ ] Toggle **Original Audio** lock on a multi-audio/auto-dubbed video; verify original audio track is selected.
- [ ] Test playback speed selector (0.25x–3.0x).
- [ ] Test player gestures: double-tap left (-10s), double-tap right (+10s), vertical swipe left (brightness), vertical swipe right (volume).
- [ ] Open `Library`: verify Watch History entries appear, delete single entry, clear history; create a local Playlist, save a video to it, play from it, and delete it.

## Phase 3 — Downloads, PiP, Background Playback, Shorts, Music Mode & Incognito
- [ ] Trigger Download (MP4 video and M4A audio-only) from player; verify foreground notification progress and completed item in `Library -> Downloads`.
- [ ] Enable Airplane Mode and play a completed download offline.
- [ ] Delete a download and confirm both the UI row and local file are removed.
- [ ] Press Home while playing video: verify Picture-in-Picture (PiP) activates cleanly with no UI chrome.
- [ ] Lock screen / switch apps while in Audio Only or Music Mode: verify background playback continues via `PlaybackService` with lockscreen media controls.
- [ ] Open `Shorts` tab: swipe vertically through Shorts and tap to play. Hide Shorts in Settings and confirm the bottom nav tab disappears.
- [ ] Toggle `Music` mode chip on Home: verify Music Trending feed and audio-only default playback. Hide Music mode in Settings and confirm chip disappears.
- [ ] Toggle `Incognito` icon on Home: verify banner appears and watched videos are NOT added to Watch History.

## Phase 4 — Google Sign-In & Sign-Out Wipe
- [ ] Open `Settings -> Account -> Sign in with Google`: verify risk notice is displayed and WebView restricts navigation to Google/YouTube HTTPS hosts.
- [ ] Complete login: verify session is captured, WebView closes, and Settings shows "Signed in (Encrypted session)".
- [ ] Restart app and confirm signed-in state persists from encrypted Keystore file.
- [ ] Verify Home, Subscriptions, and Library History pull account feeds (and fall back gracefully when offline or in Incognito).
- [ ] Tap `Sign out & wipe session`: verify toast appears, `session.enc` is deleted, and re-opening Sign-In requires fresh credentials (cookies wiped).

## Phase 5 — Release Build & R8 Verification
- [ ] Install `app-release-unsigned.apk` (signed with a test key) on a device and verify no R8 `ClassNotFoundException` or serialization crashes on NewPipeExtractor, SponsorBlock, Return YouTube Dislike, Room, or InnerTube.
- [ ] Verify `adb shell dumpsys package io.sadaftube.app | grep permission` shows only `INTERNET`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `FOREGROUND_SERVICE_DATA_SYNC`.
