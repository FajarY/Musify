# Musify

A native Android music player that keeps your public YouTube and YouTube Music playlists on your phone and plays them offline, including in the background and with the screen off.

> **Disclaimer:** Musify is an unofficial, personal-use project. It is not affiliated with, endorsed by or connected to Google, YouTube or YouTube Music. Downloading from YouTube is against YouTube's Terms of Service; you are responsible for how you use this app and for respecting the rights of the content's owners. Musify isn't available on Google Play.

<p align="center">
  <img src="docs/screenshots/01-library.png" width="200" alt="Library">
  <img src="docs/screenshots/03-playlist.png" width="200" alt="Playlist">
  <img src="docs/screenshots/04-player.png" width="200" alt="Player">
  <img src="docs/screenshots/05-up-next.png" width="200" alt="Up next">
</p>
<p align="center">
  <img src="docs/screenshots/06-video.png" width="200" alt="Video, big view">
  <img src="docs/screenshots/07-video-full.png" width="200" alt="Video, full view">
  <img src="docs/screenshots/02-songs.png" width="200" alt="Songs">
  <img src="docs/screenshots/08-settings.png" width="200" alt="Settings">
</p>
<p align="center">
  <img src="docs/screenshots/09-dark-library.png" width="200" alt="Library, dark theme">
  <img src="docs/screenshots/10-dark-player.png" width="200" alt="Player, dark theme">
</p>

## Features

- **Playlists:** add any public YouTube or YouTube Music playlist. Paste the link, or share it to Musify from the YouTube or YouTube Music app. Add as many as you like.
- **Manual sync:** nothing runs on a schedule. Tap ⟳ on a playlist to sync it, or the ⟳ at the top to sync all of them. A started sync runs as a foreground job and finishes even if you leave the app or turn the screen off. Cancel it from the banner or the notification.
- **Syncing matches the playlist:** new songs are downloaded. Songs removed from the playlist are deleted from the phone, unless another playlist still has them.
- **YouTube Music fallback:** when a song is blocked or unavailable on YouTube, Musify looks for the same song on YouTube Music (it must be about the same length) and downloads that instead.
- **Offline playback** with Media3:
  - Plays in the background and with the screen off.
  - Lock-screen, notification and Bluetooth controls.
  - Pauses when headphones are unplugged and handles audio focus.
- **Player:**
  - A mini player you can tap or swipe up, and a full player with an artwork-tinted background. Swipe the artwork to skip; drag down to close.
  - Up next: swipe up on the player or the panel. Drag songs to reorder, swipe to remove, tap to jump.
  - Shuffle (the current song stays first) and repeat (off, all, one).
  - Play next and Add to queue in every song's menu.
- **Videos (optional, off by default):**
  - Download a song's video from the icon at the top right of the full player, or from its ⋮ menu. Pick the quality in Settings → Video quality: 144p by default, up to the best available.
  - **Song / Video** switches between the artwork and the video. There are two video views: *big* (cropped, edge to edge, fading into the background, like YouTube Music) and *full* (the whole frame).
  - The mini player plays the video too.
  - Settings → **Download videos** also fetches videos during syncs.
  - Delete one song's video from its ⋮ menu, or every video from Settings → Downloaded videos. The audio always stays.
- **Library:** swipe between Playlists and a searchable Songs view with "Shuffle all".
- **Look:** a minimal, YouTube Music-like design. Light or dark follows the system (or choose one), with optional Material You colors.
- **Private storage:** downloads go to the app's private storage and are removed when the app is uninstalled.

## Install

Download the APK from the Releases page, open it on your phone and allow installing from that source. Android 8.0 or newer is required.

### Keep it playing in the background

Many phones stop background apps to save battery, which can pause music or a sync. Musify asks for this on first start ("Keep music playing with the screen off"); you can also find everything in **Settings → Background playback**:

1. **Battery optimization:** allow Musify to run without restrictions.
2. **Your phone's own switch:** on brands that add their own background killer, Settings shows a shortcut to it:

   | Brand | Shortcut | Turn on |
   |---|---|---|
   | Xiaomi, Redmi, POCO (MIUI / HyperOS) | Autostart | Autostart for Musify; Battery saver → No restrictions |
   | Huawei, Honor | App launch | Manage manually, with Auto-launch and Run in background on |
   | OPPO, realme, OnePlus (ColorOS) | Auto launch | Auto launch; battery use → Allow background activity |
   | vivo, iQOO | Background activity | Background activity and auto-start |
   | Samsung | Background usage | Keep Musify out of Sleeping and Deep sleeping apps |
   | Infinix, TECNO, itel | App launch (Phone Master) | Musify in App Launch |
   | Asus, Meizu, Nokia, LeEco | Auto-start / Background management | Allow Musify |

3. **Still stopping?** "Still stops in the background?" opens your phone brand's guide on [dontkillmyapp.com](https://dontkillmyapp.com).

It also helps to lock Musify in the recent apps screen on phones that support it.

## Build

Requirements: JDK 17+ and the Android SDK (set `sdk.dir` in `local.properties`, or `ANDROID_HOME`). The Gradle wrapper is included.

```bash
./gradlew :app:assembleRelease          # → app/build/outputs/apk/release/app-release.apk
./gradlew :app:installDebug             # debug build straight to a connected phone
./gradlew :app:testDebugUnitTest        # unit tests
```

Release builds are shrunk with R8 (about 4 MB).

### Signing

Debug and release builds are both signed with the key described in `keystore.properties` in the project root, so they install over each other and keep the library. Without that file, builds use the standard debug key, so anyone can still build. To set up a key:

```bash
keytool -genkeypair -keystore keystore/musify-release.jks -storetype PKCS12 \
  -alias musify -keyalg RSA -keysize 4096 -validity 36500
```

Then create `keystore.properties`:

```properties
storeFile=keystore/musify-release.jks
storePassword=...
keyAlias=musify
keyPassword=...
```

`storeFile` is relative to the project root (an absolute path works too). `keystore.properties`, the `keystore/` folder and keystore files are git-ignored; never commit them. Keep a backup of the keystore and its password: Android only installs updates signed with the same key, so losing it means users have to uninstall (and lose their downloads) to move to a new build.

## How it works

| Piece | Where |
|---|---|
| Playlist, stream and YouTube Music search (NewPipeExtractor, no API key) | `data/youtube/YouTubeSource.kt` |
| Library database (Room): playlists, tracks, playlist↔track links | `data/db/` |
| Sync logic: compare with YouTube, queue new songs, delete removed ones | `data/LibraryRepository.kt` |
| Background sync job (WorkManager, foreground `dataSync`) | `sync/SyncWorker.kt`, `sync/SyncController.kt` |
| Chunked, resumable downloads (avoid YouTube's throttling) | `sync/StreamDownloader.kt` |
| Optional video downloads | `sync/VideoDownloader.kt`, `sync/VideoWorker.kt` |
| Playback service (Media3 `MediaSessionService`, queue persistence) | `playback/PlaybackService.kt` |
| Audio + video playback (video-only stream merged with the audio file) | `playback/AudioVideoSourceFactory.kt` |
| Phone-brand background settings | `ui/BackgroundPermissions.kt` |
| UI (Jetpack Compose, Material 3) | `ui/` |

Audio is saved in YouTube's own format (Opus in WebM, or AAC in M4A), and videos are saved as video-only streams that play alongside the audio, so nothing is re-encoded. Video is only decoded while it's on screen, so background and screen-off playback stay audio-only.

## When downloads stop working

YouTube changes its internals from time to time, and that breaks every downloader until its extraction library catches up. If syncing or downloads start failing:

1. Check the latest release at https://github.com/TeamNewPipe/NewPipeExtractor/releases.
2. Update the version in `app/build.gradle.kts` (`com.github.TeamNewPipe:NewPipeExtractor:vX.Y.Z`).
3. Rebuild and reinstall. Your library and downloads are kept.

## How it was made

Musify was built with AI assistance: the code, README and screenshots were written with [Claude Code](https://claude.com/claude-code), using Anthropic's **Claude Opus 5.5** model at **High** reasoning effort. The project owner directed the work and chose the features, and the builds were tested on real phones.

## License

Musify is free software, licensed under the [GNU General Public License v3.0](LICENSE). You may use, study, change and share it, as long as anything you distribute based on it is also GPL-3.0 with its source code available.

It is built on these open-source projects:

- [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) (GPL-3.0)
- [AndroidX Media3](https://github.com/androidx/media), Jetpack Compose, Room and WorkManager (Apache-2.0)
- [OkHttp](https://github.com/square/okhttp) and [Coil](https://github.com/coil-kt/coil) (Apache-2.0)

YouTube and YouTube Music are trademarks of Google LLC. They are mentioned only to describe what the app works with.
