# Architectural & Engineering Decisions

## 1. Extractor: NewPipeExtractor (`v0.27.1`)
- **Decision**: Use `com.github.TeamNewPipe:NewPipeExtractor` over JitPack with a clean `OkHttpDownloader` and an in-memory LRU cache (20-minute TTL).
- **Rationale**: NewPipeExtractor is the most actively maintained JVM YouTube extractor (covering streams, adaptive audio tracks with `AudioTrackType.ORIGINAL`, Shorts, Music search, and channels). Because it is GPL-3.0, RedTube is licensed under GPL-3.0.
- **Maintenance risk**: YouTube frequently changes page structures and signature/poToken checks. We surface a friendly retry UI and an in-app "Update extractor / Report issue" link + cache-clear button in Settings.

## 2. Dependency Injection: Lightweight Manual `AppContainer`
- **Decision**: Use a lazy `AppContainer` in `RedTubeApp` instead of Hilt/Dagger.
- **Rationale**: Eliminates annotation processing overhead on startup, reduces APK size, keeps cold start fast (<1s target), and keeps the dependency graph transparent and trivial to test.

## 3. Session Encryption: Android Keystore AES-256-GCM
- **Decision**: Implement `EncryptedSessionStore` directly with `AndroidKeyStore` (`AES/GCM/NoPadding`, 256-bit key) storing ciphertext in `noBackupFilesDir/session.enc`.
- **Rationale**: Avoids deprecated `androidx.security:security-crypto`, adds zero extra dependencies, guarantees cloud backup exclusion, and enables deterministic key + file + WebView cookie/storage deletion on sign-out.

## 4. Isolated Login WebView
- **Decision**: Use `WebView` solely in `GoogleSignInScreen`, with **zero** `@JavascriptInterface` bridges, HTTPS-only allowlisted Google/YouTube hosts, disabled file/content access, and immediate destruction once `SAPISID` is captured.
- **Rationale**: Minimizes attack surface while still supporting Google's standard authentication flow.

## 5. Offline Storage Without Storage Permissions
- **Decision**: Save offline downloads via WorkManager (`FOREGROUND_SERVICE_DATA_SYNC`) into app-specific external directories (`getExternalFilesDir(DIRECTORY_MOVIES / DIRECTORY_MUSIC)`).
- **Rationale**: Requires zero `READ_EXTERNAL_STORAGE` / `WRITE_EXTERNAL_STORAGE` / `READ_MEDIA_*` permissions on API 26–35 and keeps downloaded media cleanly managed by the app.

## 6. Persian (Farsi) Typography & Mixed RTL/LTR BiDi
- **Decision**: Bundle Vazirmatn (Regular, Medium, Bold — ~364 KB total) and wrap dynamic YouTube titles/channel names in Unicode First-Strong Isolates (`\u2068...\u2069`) and timestamps/resolutions in LTR Isolates (`\u2066...\u2069`).
- **Rationale**: Prevents scrambled punctuation, inverted durations (`12:34`), and broken mixed Persian/English titles in RTL layouts.

## 7. Reproducible & Optimized Release Builds
- **Decision**: Enable R8 minification, resource shrinking, `dependenciesInfo { includeInApk = false }`, `resourceConfigurations += listOf("en", "fa")`, and ship `baseline-prof.txt` with `profileinstaller`.
- **Rationale**: Minimizes APK size, improves AOT cold startup performance, and avoids embedding Play Store signing metadata blocks that hurt build reproducibility.

## v1.0.9 additions (beyond original feature list)
- Accessibility: in-app text size scale (85–150%).
- Autoplay next video (off by default) and a sleep timer (15/30/60 min) in the speed sheet.
- Related videos show view counts and (via Return YouTube Dislike, already an allowed endpoint) like counts.
- Signed-in stream resolution probes each candidate client's stream URL (Range 0-1) and skips clients that return 403.

## v1.0.10 additions (WebView fallback player)
- Added sandboxed `WebVideoPlayer` (zero JS bridges, no cleartext, domain-restricted to YouTube/Google) as an automatic fallback when direct `googlevideo.com` streams fail with HTTP 403 due to PO Token / SABR enforcement, plus manual Web Player / Mobile Web toggles in the player action bar. Approved by user to ensure reliable playback without implementing anti-bot challenge bypasses.
- Added `Origin`/`Referer` headers for web-client `googlevideo.com` requests and `WEB_SAFARI` HLS client in signed-in extraction.

## v1.0.13 additions (Saved account quick sign-in & 2-second playback cutoff fix)
- Added optional AES-256-GCM Keystore-encrypted Saved Account (`saved_session.enc` in `noBackupFilesDir`) so signing out can preserve the encrypted account locally for 1-tap instant re-login without revisiting Google's login WebView, with an explicit Forget option for full cryptographic wipe.
- Fixed the 2-second playback cutoff: normalized `&range=start-end` responses from HTTP 200 to 206 Partial Content so Media3 `OkHttpDataSource` sets `bytesToSkip = 0` on DASH segments > 0, and removed the post-`onReady` WebView timer that prematurely redirected active embeds.

## v1.0.14 additions (Native ExoPlayer QuackJS cipher solver, always-on Related Videos, & heat/jank elimination)
- Replaced Mozilla Rhino per-format JS evaluation with **QuackJS (`v0.1.4`, GPL-3.0, `MetrolistGroup/quackjs`)** pure-Kotlin `PlayerProgram` compilation (`YouTubeCipherSolver`), 6-hour disk caching of `base.js`, and batch memoization of distinct `s` and `n` parameters across late-2026 non-POT InnerTube clients (`VISIONOS`, `TVHTML5_SIMPLY_EMBEDDED_PLAYER`, `TVHTML5` Samsung Tizen, `TVHTML5` Cobalt, `TVHTML5_SIMPLY`, and `WEB` Safari HLS). This restores direct native ExoPlayer playback without BotGuard/PO-token anti-bot solving and eliminates 150x Rhino CPU burn.
- Decoupled Related Videos (`PlayerUiState.relatedVideos`) via `InnerTubeAccountClient.getWatchNext` (`/youtubei/v1/next`, both signed-in and anonymous, with search fallback) so recommendations always render even if stream extraction fails.
- Eliminated UI lag and device heating: moved `positionMs` out of `PlayerUiState` into a dedicated `StateFlow<Long>` collected only inside `MiniPlayerBar` (stopping 3x/sec root and `FullPlayerSheet` recompositions), removed the subtree `MutationObserver` from `WebVideoPlayer`, batched `relatedLikes` into a single state update, and stopped/cleared ExoPlayer buffers whenever `WebVideoPlayer` is active.


## v1.0.15
- Description and comment text are selectable (SelectionContainer); explicit "…more / Show less" toggle.
- Gesture overlay no longer covers the controller seekbar (bottom 96dp excluded). Hold right half = 2x speed; hold left half = 2x rewind (repeated seeks while paused).
- Comments auto-load once the video is ready; replies thread expand/collapse (NewPipe reply pages); signed-in like/post via `InnerTubeCommentClient` replaying params from YouTube's signed-in /next response (best effort).
- Swiping the app away calls `PlayerController.shutdown()` from `PlaybackService.onTaskRemoved` and stops the service.
- Network: DNS returns IPv4 only when available so player and googlevideo requests share an egress family (v2rayNG).

## v1.1.0
- Restored IPv4-first DNS with IPv6 fallback (fixing Proton VPN regression from v1.0.15), added `ANDROID_VR` and anonymous `tv_simply_embed` clients, added HTTP 403 POST->GET fallback in `YouTubePlaybackHttp`, and flushed OkHttp connection pool + cached visitorData + stream cache on retry for cleaner Proton VPN / v2rayNG switching.
- Added an explicit Show / Collapse button on a YouTube-style Comments preview card (collapsed by default with top comment snippet, expands to full comments, composer, and reply threads).
- Restyled the app to match official YouTube mobile UI/UX: YouTube Dark (#0F0F0F / #272727) & Light (#FFFFFF / #F2F2F2) palettes with YouTube Red (#FF0000), red play-badge top bar logo, flat bottom nav bar, edge-to-edge 16:9 feed cards, bottom-edge red progress bar in MiniPlayerBar, segmented Like|Dislike pill, high-contrast Subscribe pill, inline `...more` description toggle, and full-width Up Next cards.

## v1.1.2
- Fixed dual-stack IPv4+IPv6 playback failure on v2rayNG: `GoogleVideoDns` now defaults to `IPV4_ONLY` (matching Proton VPN's IPv4-only behavior while still falling back to IPv6 when no IPv4 address exists) and uses system DNS first instead of overriding it with DoH (which bypassed v2rayNG's TUN DNS / FakeDNS and mixed Cloudflare IPv4 with system IPv6).
- Added extraction-time address-family rotation in `PlayerController` (`IPV4_ONLY -> IPV6_ONLY -> AUTO`) so both extraction and playback network failures recover automatically.
- Removed stray `network-family.patch` file and added unit test coverage for `GoogleVideoDns`.

## v1.1.3
- Fixed `NetworkOnMainThreadException` crash on v2rayNG when retrying playback: `okHttpClient.connectionPool.evictAll()` was called on the Main thread inside `PlayerController.retryCurrent()`, triggering TLS `close_notify` on the UI thread. Moved `evictAll()` onto `Dispatchers.IO` and extended address-family rotation across extraction retries as well.
- Added `http` scheme alongside `https` for YouTube deep-links in `AndroidManifest.xml` and added an "Open YouTube links by default" shortcut in `SettingsScreen` launching `ACTION_APP_OPEN_BY_DEFAULT_SETTINGS`.

## v1.1.4
- Fixed `v2rayNG` playback stall where only video duration appeared without playback:
  - `GoogleVideoDns`: preserves v2rayNG FakeDNS (`198.18.0.0/15`, `fc00::/18`), filters out DNS-poisoned/private IPs (such as `10.10.34.x` inside `10.0.0.0/8`), and resolves `*.googlevideo.com` via domain-based DoH (`dns.google`, `cloudflare-dns.com`) through the tunnel first so split-routing (`Bypass Mainland/Iran`) never sends video streams to domestic GGC IPs outside the V2Ray tunnel.
  - `YouTubeCipherSolver` & `InnerTubeAccountClient`: skip downloading/compiling the 3 MB `base.js` cipher script for direct mobile/VR clients (`VISIONOS`, `ANDROID_VR`, `IOS`), added `IOS` gapis fallback, probe both adaptive video and audio streams in parallel (validating media `Content-Type` and readable payload bytes with a 5s timeout), fall back cleanly to progressive muxed MP4 or HLS, and removed the `firstUnverified` fallback that returned failed stream URLs as `Result.success`.
  - `PlayerController`: tries muxed and HLS fallbacks immediately before re-extracting and includes a 16-second initial-buffering watchdog so silent DPI TLS blackholes never freeze the player on `00:00 / duration`.
- Added centralized version management (`version.properties` + `scripts/version_manager.py`) and `.github/workflows/build-release.yml` for 1-click manual version bumping/releasing and automatic release builds when `version.properties` is edited.

## v1.2.0
- **Eliminated false `WebVideoPlayer` fallback & sped up playback startup**:
  - Per-client `visitorData` cache (`visitorDataByClient` keyed by `clientName`) in `InnerTubeAccountClient` prevents cross-client visitor token poisoning (`VISIONOS` token rejecting `IOS`/`ANDROID_VR` with `LOGIN_REQUIRED`), prioritizes `IOS` (`20.10.4` on `youtubei.googleapis.com`) immediately after `VISIONOS`, and pre-warms `VISIONOS` + `IOS` tokens & TLS sockets on app launch (`SadafTubeApp.onCreate`).
  - Decoupled `/youtubei/v1/next` (`watchNextMetaFallback`) from `getSignedInVideoDetails` so stream URLs start playing 1.5–4s faster while recommendations/avatars load asynchronously, added `DefaultLoadControl` (`bufferForPlaybackMs = 1_000`) for 2.5x faster first frame, parallelized all 4 channel tabs (`videos`, `shorts`, `livestreams`, `playlists`), and added 10-minute in-memory feed/playlist/channel caches.
  - Stopped/cleared `ExoPlayer` immediately on video switch, tagged merged media items with `video.id` to ignore stale errors from previous tracks, and separated `manualWebPlayer` from `autoWebFallback` in `FullPlayerSheet` so native playback never falsely latches onto `WebVideoPlayer`.
- **Live Streams & Full YouTube Playlists + Active Queue**:
  - Distinguished active live broadcasts (`vd["isLive"] == true`) from archived livestream VODs (`isLiveContent == true` with static DASH `initRange`), fast-pathed active live streams directly to HLS, added `searchLiveStreams` (`EgJAAQ==` live filter) + Home `Live` chip + Search `Live` filter + Channel `Live` tab + red `● LIVE` & `"X watching"` badges.
  - Added remote YouTube playlist extraction & pagination (`PlaylistScreen` with `Play all`, `Shuffle`, `Save playlist`, and `youtube.com/playlist?list=...` deep-links) plus active **Playlist Queue** state in `PlayerController` & `FullPlayerSheet` (auto-advance, background next-track prefetch, Next/Previous controls, `"Play next in queue"`, and collapsible Queue card).
- **Authentic YouTube UI & Shimmer Skeletons**:
  - Defaulted `dynamicColor = false` so authentic YouTube Dark (`#0F0F0F`) / Light (`#FFFFFF`) / Red (`#FF0000`) applies on Android 12+, added `SkeletonLoading.kt` (`youtubeShimmer`) across Home, Search, Subscriptions, Channel, Playlist, Shorts, and Player, added Home category chips, rounded-pill Search bar with persisted history & filter chips, 3-dot `⋮` video action sheets, filled/outlined bottom navigation icons with user avatar, and redesigned the **"You"** hub tab (`LibraryScreen`).

## v1.2.1
- **Fixed `"App not installed as package conflicts with an existing package"` on updates**:
  - Root cause: GitHub Actions runners are ephemeral VMs that generated a brand-new random `~/.android/debug.keystore` on every build (`v1.1.4` and `v1.2.0` had different SHA-256 certificates), while `release` builds were unsigned without Secrets. Android rejects in-place APK upgrades when signing certificates differ.
  - Added a persistent shared public debug-only keystore (`app/debug.keystore`, alias `androiddebugkey`, password `android`, SHA-256 `98:7E:8C:10:FE:DB:F4:55:39:A4:D8:9B:25:D2:B9:6E:76:6E:D3:4F:70:37:83:BC:58:77:DA:03:29:A1:25:0C`) wired to `signingConfigs.debug` in `app/build.gradle.kts` so every CI and local `-debug.apk` shares one permanent signature and updates in-place cleanly without deleting the app. (Real production release signing still uses optional `REDTUBE_KEYSTORE_*` GitHub Secrets.)
  - Updated `UpdateChecker.selectApkDownloadUrl()` to match the running build type (`BuildConfig.DEBUG`) so debug builds only download `-debug.apk` and release builds only download signed release APKs.
  - Aligned `auto-release.yml` with `build-release.yml` to decode optional `REDTUBE_KEYSTORE_BASE64` secrets and log/publish the APK SHA-256 certificate fingerprint on every release.

## v1.2.2
- **Upgraded to `NewPipeExtractor v0.27.2` (Kotlin `2.5.0`, KSP `2.3.16`, Room `2.8.5`)** and fixed native playback failures:
  - Fixed false-positive `probeHls()` in `InnerTubeAccountClient` that stopped after checking only the master `.m3u8` (which returns HTTP 200 even when media segments return 403). `probeHls()` now follows `master.m3u8 -> variant.m3u8 -> real media segment` and registers the exact HLS `User-Agent` so ExoPlayer `HlsMediaSource` matches the client.
  - Updated `YouTubePlaybackHttp.probeStream()` to probe with clean `GET` `Range: bytes=0-1023` (falling back to `POST {0x78,0}` + `&range=` only when needed) and stopped sending desktop `TE: trailers` headers to non-web mobile/VR streams.
  - Added `ANDROID` (`20.10.38`) and `ANDROID_VR` (`1.71.26`) client profiles and removed dead `TVHTML5_SIMPLY_EMBEDDED_PLAYER` (HTTP 403) / `TVHTML5_SIMPLY` (`UNPLAYABLE`).
- **Removed `WebVideoPlayer` completely**: Deleted `WebVideoPlayer.kt` and removed all automatic/manual WebView fallback paths and pills from `FullPlayerSheet`, `ShortsScreen`, and string resources. Errors now stay in the native player with Retry/Settings/Sign-in actions.
- **Custom YouTube-style on-screen player controls (`YouTubePlayerControls.kt`)**:
  - Replaced default ExoPlayer controls with a custom auto-hiding Compose overlay featuring top-bar resolution pill (`1080p60`), speed pill (`1.0x`), real `CC` captions toggle & track picker (`onTracksChanged`), player settings gear sheet (Quality, Speed, Captions, Loop Video, Original Audio, Audio Only, PiP), translucent center Play/Pause/Previous/Next circles, timestamp / red `● LIVE` badge, inline green `Sponsor (Skipped)` undo label, and an interactive YouTube Red seekbar with colored SponsorBlock timeline segments, edge tick marks, and downward triangle marker.

## v1.2.3
- **Authentic YouTube Mobile Android Player UI/UX (2025/2026 redesign) — zero changes to playback/extraction logic**:
  - **Storyboard seek-preview thumbnails (`Storyboard.kt`)**: Added read-only parsing of InnerTube `storyboards.playerStoryboardSpecRenderer.spec` and NewPipeExtractor `previewFrames` (`Frameset`) inside `runCatching`. While dragging the seekbar, a floating rounded 16:9 preview card (`136×76dp` portrait / `176×99dp` landscape) crops the exact sprite sheet cell via Coil 3's existing `ImageLoader` (clamping source rect against actual bitmap bounds), shows the active chapter title and timestamp pill, and gracefully falls back to timestamp-only when unavailable.
  - **Clean center & top controls**: Removed Next/Previous/`-10s` clutter from single videos — Play/Pause now sits cleanly dead-center (Previous/Next appear only during active playlist/queue playback). Moved resolution & speed pills out of the top bar into the Settings gear sheet (`⚙`), added a YouTube-style compact Autoplay toggle switch, CC underline indicator, and landscape title/channel header.
  - **Soft top/bottom gradients & landscape pill bar**: Replaced heavy full-screen pause dimming with subtle top/bottom scrims only. Added a larger circular fullscreen toggle button, inline clickable chapter chip (`• Chapter ›`) + Chapters sheet, chapter gap ticks on the seekbar, and a fullscreen bottom-left translucent quick-action pill bar (`Like`, `Dislike`, `Comments` sheet, `Save`, `Share`).
  - **Refined YouTube gestures & RTL safety**: Locked the player timeline & controls to `LTR` (with BiDi-isolated titles/chapters), added portrait swipe-up (fullscreen) / swipe-down (minimize) and fullscreen center swipe-down (exit), compact side double-tap seek indicators (`« 10 seconds` / `10 seconds »`), top-center `2x ▶▶` hold-speed pill, and kept controls visible while scrubbing.

## v1.2.4
- **Signed-in YouTube Watch History Sync**:
  - Previously RedTube only saved watch history locally (`watch_history` Room DB) and read `FEhistory` one-way while playback extraction ran anonymously (`supportsCookies = false`).
  - Added isolated, fire-and-forget `reportPlaybackStart()` and `reportWatchProgress()` in `InnerTubeAccountClient` using YouTube's authenticated `playbackTracking.videostatsPlaybackUrl` / `videostatsWatchtimeUrl` (skipped in Guest, Incognito, and offline modes; zero impact on playback/extraction).
- **Fixed missing video publish date**:
  - Parsed `microformat.playerMicroformatRenderer.publishDate` / `uploadDate` in `InnerTubeAccountClient.parsePlayerResponseObject` (`formatIsoDate`), extracted `dateText`, `relativeDateText`, and `subscriberCountText` in `fetchWatchNext`, added `DateWrapper` fallback in `YouTubeExtractorService`, and stopped `PlayerController.mergedVideo` from overwriting a non-blank `uploadDate` with an empty string.
- **YouTube-style Description Card & Rich Description Sheet (`YouTubeDescriptionSheet.kt`)**:
  - Replaced plain inline text with a rounded preview card (`views • publish date`, `#hashtags`, 2-line preview + `…more`) opening a full modal sheet with channel header, 3-column stats cards (`Likes`, `Views`, `Published`), horizontal chapters carousel, and selectable rich text with clickable blue timestamps (seek directly), clickable URLs, `#hashtags`, and `@mentions`.
- **Redesigned Player Options Sheets (`YouTubePlayerSheets.kt`)**:
  - Replaced bare `ListItem`/`RadioButton` dialogs with rounded YouTube-style modal bottom sheets (`skipPartiallyExpanded = true`, centered drag handle, grouped rounded cards, trailing values + chevrons, checkmark selection, interactive speed slider with `-`/`+` steppers & presets, sleep timer pill selector, and active red chapter highlight).

## v1.2.5
- **Crisp HD Thumbnails & Like Counts on Related Videos**:
  - Added `VideoItem.highResThumbnailUrl()` / `fallbackThumbnailUrl()` (`Models.kt`) upgrading low-res YouTube sidebar thumbnails (`default`, `mqdefault`, `hqdefault`) to `hq720.jpg` (1280×720) with automatic `onError` fallback (`hq720.jpg -> sddefault.jpg -> original`).
  - Added `likeCount` to `VideoCard`, expanded `PlayerController.populateRelatedLikesOnce` to fetch up to 12 missing items, and wired `state.relatedLikes[relatedVideo.id]` in `FullPlayerSheet`.
- **Fixed Videos Stuck on 360p Quality Only**:
  - Root cause: `InnerTubeAccountClient.getSignedInVideoDetails` broke out of the client loop and stripped all `videoOnlyStreams` the moment *any* client failed adaptive probing while its 360p muxed MP4 (`itag 18`) returned 200.
  - Updated the resolver to prefer MP4 video-only (`480p–720p`) with one alternate video-only retry, save 360p muxed & HLS as fallbacks **without breaking early**, and resolve in strict priority order: **HD Adaptive DASH → Adaptive HLS → 360p Muxed MP4**.
- **True Edge-to-Edge Landscape Fullscreen (Zero Quality Loss)**:
  - `MainActivity` now reacts to actual orientation changes (`ORIENTATION_LANDSCAPE` / `ORIENTATION_PORTRAIT`) to auto-enter/exit fullscreen, hides system bars with `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`, and enables `LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`.
  - Added YouTube-style fullscreen **two-finger pinch-to-zoom** (`Initial` pointer pass so single-finger swipes stay untouched) + top-bar **`FitScreen` button** toggling `RESIZE_MODE_FIT` ↔ `RESIZE_MODE_ZOOM` (fills the screen with zero distortion or resolution loss).

## v1.2.6
- **Deeper Fix for 360p-Only Streams (Verified Live Against YouTube)**:
  - Live-probed `VISIONOS`, `IOS`, `ANDROID`, and `ANDROID_VR (1.60.19)` and confirmed all 4 return `2160p..144p` (`HTTP 206`, `sc=0`) directly with **no web `base.js` transform needed**, whereas `ANDROID_VR (1.71.26)` returns `HTTP 403` on muxed 360p and empty adaptive formats.
  - Fixed `YouTubeCipherSolver.resolveFormatUrls()` (`skipNTransform = profile.useGapis`) which previously matched `hasNParam` on every mobile/VR URL, defeating the fast-path comment and needlessly downloading/running web `base.js` `n`-transforms.
  - Added `parseHlsMasterVariants()` in `InnerTubeAccountClient` + `application/x-mpegURL` handling in `PlayerController.prepareStreamOption()` so HLS fallback exposes real selectable `1080p`/`720p`/`480p`/`360p` quality options instead of an empty sheet.
  - Updated `YouTubeExtractorService.getVideoDetails()` to try `NewPipeExtractor v0.27.2` when InnerTube returns only `<= 360p` muxed (keeping the working 360p stream if NewPipe has nothing higher).
  - Added concise `streamDiagnostic` trace shown subtly at the bottom of `YouTubeQualitySheet` **only** when max quality is `<= 360p`.
- **Full-Bleed Fullscreen Default (Zero Side Black Bars)**:
  - Defaulted `zoomToFill = true` (`AspectRatioFrameLayout.RESIZE_MODE_ZOOM`) in `FullPlayerSheet` so clicking Fullscreen immediately fills wide 19.5:9/20:9 displays with zero black bars on left/right while keeping exact resolution and zero stretching (pinch-in or top-bar `FitScreen` button toggles back to `Original`).
  - Upgraded fullscreen cutout mode to `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS` on Android 11+ (API 30+), falling back to `SHORT_EDGES` on API 28–29.

## v1.2.7
- **Real Signed-In YouTube Home Feed (`FEwhat_to_watch`)**:
  - Replaced fake `accVideos.shuffled()` refreshes and hardcoded search-query pagination with real InnerTube `FEwhat_to_watch` `continuation` scroll pagination (`InnerTubeAccountClient.getAccountHomePage`, `AccountHomePage`, `HomeFeedChip`, `parseAccountHomePageJson`).
  - Wired real personalized `feedFilterChipBarRenderer` chips (BiDi-safe with `BidiUtils.isolate`), deduplication, local `watch_history` video filtering (including live removal as videos are watched), `LifecycleEventObserver` `ON_RESUME` auto-refresh (30s cooldown), and explicit error state instead of silently falling back to hardcoded searches.
- **Improved Watch-History `videostats` Sync**:
  - Rewrote `buildVideostatsUrl()` to merge/replace query parameters via OkHttp `HttpUrl` (`toHttpUrlOrNull()?.newBuilder()?.setQueryParameter(...)`) so duplicate parameters are eliminated.
  - Added missing `X-Goog-Api-Format-Version: 2`, `X-Youtube-Client-Name: 1`, and `X-Youtube-Client-Version` headers to `pingReq` and `reportWatchProgress`.
- **Signed-In YouTube Subscriptions Sync**:
  - Added `getSubscribedChannels()` (paging `FEchannels` up to 10 pages via `parseChannelsFromBrowseJson`) and synced subscribed channels into the local Room `subscriptions` table on launch/sign-in in `MainActivity` so `ChannelScreen` and `FullPlayerSheet` accurately display `"Subscribed"`.
  - Added `setChannelSubscribed(channelId, subscribed)` calling `/youtubei/v1/subscription/subscribe` and `/unsubscribe`, wired to Subscribe/Unsubscribe button clicks in `ChannelScreen` and `FullPlayerSheet`.
  - Fixed a nested `/*` inside the KDoc comment above `setChannelSubscribed` and added 4 unit tests in `HomeFeedAndSubscriptionsTest.kt` (52/52 total passing).

## v1.2.8
- **Root-Cause Fix for 360p-Only Quality on VPN/Signed-In Accounts**:
  - User diagnostic screenshot proved all 6 unauthenticated mobile/VR/TV clients hit `LOGIN_REQUIRED / Sign in` on VPN IPs, `tv_downgraded` hit YouTube's server-side `UNPLAYABLE / The page needs to be reloaded` (`yt-dlp#17389`), and `web_safari` returned SABR-only adaptiveFormats + HTTP 403 on HLS chunks (leaving only 360p `itag 18`).
  - Added on-device `WebViewPoTokenProvider.kt` (offline Android WebView BotGuard PO Token minter on `https://www.youtube.com` using existing `OkHttpClient`, zero new deps) to mint per-video BotGuard `&pot=` tokens and `serviceIntegrityDimensions.poToken`.
  - Added signed-in **`WEB_REMIX`** (`music.youtube.com`, `1.20260804.16.00`, live-verified to return decipherable `144p..2160p` `adaptiveFormats` with `HTTP 206` at both `0..2KB` and `2MB+`) and **`WEB_CREATOR`** (`1.20260708.06.00`) ahead of `web_safari`/`tv_downgraded`, parameterized `buildFullAuthHeader(..., origin)` for `https://music.youtube.com`, aligned `YouTubePlaybackHttp` `Origin`/`Referer` headers, and added a 10-minute `unauthBotCheckCooldownUntilMs` after 2 consecutive `LOGIN_REQUIRED`s so VPN sessions skip straight to signed-in HD.
- **Exact Live Subscribed Status on Video Playing Page & Channel Page**:
  - Upgraded `InnerTubeAccountClient.parseWatchNextMetaJson()` (`/youtubei/v1/next`) to read `subscribeButtonRenderer.subscribed` + `channelId` and `frameworkUpdates.entityBatchUpdate.mutations[*].payload.subscriptionStateEntity.subscribed` directly from YouTube for every opened video.
  - Exposed `PlayerUiState.isSubscribedFromAccount` (wired into `FullPlayerSheet` with instant optimistic updates on Subscribe/Unsubscribe taps) and synced YouTube's true subscribed state into Room (`PlayerController.ensureRelatedVideosLoaded`).
  - Added `InnerTubeAccountClient.isChannelSubscribed(channelId)` for `ChannelScreen`, and expanded `getSubscribedChannels()` to also parse `gridChannelRenderer` and merge `/youtubei/v1/guide` `guideEntryRenderer` entries.
- **Home Feed & Watch-History Sync Improvements**:
  - Swapped `s.youtube.com` → `www.youtube.com` in `buildVideostatsUrl()` (matching `Origin`/`SAPISIDHASH`), added `c=WEB`/`cver`, and flushed final `final=1` watchtime pings on playback end/switch/close.
  - Merged signed-in YouTube `FEhistory` IDs with local Room `watch_history` IDs in `MainActivity` so videos watched in the official YouTube app are also filtered out of Home; parsed modern `chipViewModel` chips in `parseAccountHomePageJson()` and lowered Home `ON_RESUME` auto-refresh cooldown to 15s.
  - Expanded unit test suite to 56/56 passing tests.





