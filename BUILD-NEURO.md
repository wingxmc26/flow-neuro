# Flow Neuro 3.1.0-neuro (versionCode 21)

Package id `io.github.aedev.flow`, minSdk 26, targetSdk 36. Built from the `foss` flavor (no self-updater).

**Status: not yet compiled.** The workspace that made these changes had no Android SDK. Only the Auto Shorts
rules (`AutoShortsPolicy`) were compiled and tested (7 tests pass). The first cloud build is the real check.

## Build in GitHub Actions
1. Create an empty GitHub repository and push this folder to its `main` branch, including the hidden `.github` folder.
2. Open Actions, then "Flow Neuro APK". It runs on every push.
3. Download the `flow-neuro-apk` artifact and install the `arm64-v8a` APK after uninstalling the original Flow.

To keep one signing key between builds, add the secrets `RELEASE_KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

## Build locally
JDK 21 and the Android SDK (platform 37.1), with your own `release.keystore` in the project root and
`storePassword`, `keyAlias`, `keyPassword` in `local.properties`:

    ./gradlew :app:assembleFossRelease

## Added
Open them from the two new icons at the top of Downloads.
- Auto Shorts: Manual / Automatic / Custom; per-hour, per-day and kept limits; interval; hour window; pause;
  mobile data, charging, battery and free-space rules; quality and Data Saver; keyword topics; cleanup of
  watched auto downloads (keeps favourites, liked and saved Shorts); Download now; retry; statistics.
- Offline Shorts: vertical swipe, autoplay, loop, search, watched and favourite filters, newest/oldest,
  resume position, favourite, local like/dislike, delete.

## Limitations and what was not done
- Background runs are at least 15 minutes apart, and Android may delay them.
- Rules are checked when Shorts are queued. A download already queued is not stopped if the battery drops
  or the hour window closes. Network type then follows Flow's own "Wi-Fi only" download setting.
- Each run queues at most 5 Shorts.
- Not built: download priority editing, a concurrency setting of its own, separate limits per topic,
  an estimate of data use before download (actual size on disk is shown), and backup of these new settings.
- Google sign-in and YouTube account sync: not implemented. It needs your own Google Cloud OAuth client,
  and the YouTube Data API does not expose watch history.
- Accent colours, AMOLED theme, subtitles, PiP, playback speed, queue pause/resume and notifications come
  from Flow itself and were left unchanged. No redesign of existing screens was done.
- `build.yml` is now manual-only.
