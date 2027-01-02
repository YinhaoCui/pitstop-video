# Pitstop Video

**English** | [简体中文](README_zh.md)

A video and music player for the car's screen. Video plays **only while parked**; music and
audio-only playback keep going while driving. It covers YouTube, Bilibili and videos on
the device, plus YouTube Music, NetEase Cloud Music, SoundCloud,
Google Drive and live streams, with or without accounts. The goal is one all-in-one entertainment
app for the car and the phone.

It comes in two versions of the same app (install one or the other, see
[Put it on the car screen](#put-it-on-the-car-screen)):

- **Pitstop Video**: the main app. **Use this one if you don't use Android Auto**, and on cars
  where the full-screen version isn't needed.
- **Mirror Video**: the same app, but on Android Auto the video fills the whole car screen. It has
  its own name because Android Auto's launcher cuts long names, so "Pitstop Video" and a
  "Pitstop Video (full screen)" would look alike there and it wouldn't be clear which to open.

Built to run on:

| Where | How |
|---|---|
| **Android Auto, any car brand** | Phone app projected to the car screen. Wide, portrait and small screens; touch, rotary knob and touchpad. |
| **Android Automotive OS** (Google built-in: Volvo, Polestar, GM, Honda, …) | Install the APK on the car. The app runs on the car screen; the car blocks video while driving. |
| **Aftermarket Android head units** | Install the APK on the unit and turn on *Account → This device is installed in a car* (GPS-based lock). |
| **Phones, tablets, foldables** | Android 8.0+. Side-by-side layout on tablets / landscape; picture-in-picture; split-screen. |

Not supported: Apple CarPlay / iOS (CarPlay does not allow third-party video apps), Huawei HiCar and Baidu CarLife (closed SDKs).

## Features

The app has three tabs, **Video**, **Music** and **Live**, each with a row of platforms. A button
at the end of the row (or *Settings → Platforms*) hides the ones you don't use and sets their order;
the car's browse list follows the same choice.

### Platforms

| Tab | Platform | Without an account | With sign-in |
|---|---|---|---|
| Video | **YouTube** | Popular / Trending (endless, through every trending chart), categories, search | Google sign-in on Google's own page (nothing to set up): *Subscriptions*, *Liked videos*, *Watch later*, *History* |
| Video | **Bilibili** | Recommended, Popular, video zones, search (480p); multi-part videos (分P) become one entry per part | Web page or QR code: 1080p and the *Following* feed |
| Video | **On this device** | Every video in the device's MediaStore (Camera, Downloads, Movies…), offline | – |
| Music | **Bilibili Music** | Music charts and sub-zones, search | Higher audio quality |
| Music | **YouTube Music** | Charts, genres and moods, search | Same Google sign-in: *Liked music* and your playlists |
| Music | **NetEase Cloud Music** | Official charts, playlist tags, artist pages, search; big playlists play in full | Web page or QR code: *Daily picks* and your playlists |
| Music | **SoundCloud** | Charts, search, albums and playlists as folders | – |
| Music | **Google Drive** | *Pick from Google Drive* (Google's own picker) or *Add from files*; see [Google Drive](#google-drive) | Personal builds only: browse the whole Drive |
| Music | **On this phone** | Songs stored on the device | – |
| Live | **Bilibili Live** | Recommended, popular, live areas, search | The account's followed streamers join *Following* |
| Live | **Twitch** | Top streams, top 100 categories, search; audio-only renditions | – |
| Live | **Douyu** | Popular, all categories, search | – |

Paid content is never unlocked: NetEase VIP songs and Bilibili paid trial clips are refused, not
played as previews. Bilibili songs that only play in mainland China are played from YouTube Music
or NetEase instead.

### Browsing and search

- Feeds, categories, search results and creator pages scroll endlessly. Back from the player (or
  full screen) returns to the same place in the list.
- *Categories* opens a window with every category of the platform, grouped and filterable.
- Search suggests while you type and remembers recent searches. The *All platforms* chip searches
  every platform of the tab at once, with *More* for one platform's full results.
- *Sort & filter* on every list: sort by title, creator or length; filter by length, words or
  platform. Platform-side options too: YouTube upload date / length, Bilibili sort and length,
  uploader sort, radio sort.
- Tap a creator's name for their latest uploads, and *Follow* them there or
  from an item's menu. Every video and music platform with creators gets two chips
  after Categories: *Followed videos* / *Followed music* (the latest uploads of everyone you follow
  there, mixed) and *Followed creators* (the list of them). The car has the same rows.
- **Blocked words** (*Settings → Blocked words*, or *Block…* on an item): videos, songs and streams with one
  of them in the title are hidden from feeds, searches and recommendations on every platform.
- **Following** (Live tab, all three platforms, no account needed): tap a streamer's name, or
  *Follow* in a room's menu. The *Following* chip, first on each live platform, lists everyone you
  follow: live rooms first, the rest greyed as *Not live*. It is checked when you open it or pull to
  refresh, never in the background. Under a playing stream, the followed streamers who are live now
  are one tap away; the car's *Following* row lists the live ones.
- Stars are gone: the first time 0.8.2 runs, the creator of everything you had starred is followed,
  and the *Starred* playlist stays as an ordinary playlist (rename or delete it as you like).

### Queue and playlists

- Long-press any item in any list (feeds, search, folders, playlists, the queue) to select several:
  *Select all*, *Invert*, then play, queue, add to a playlist or remove them together. Each item's
  ⋮ button opens its own menu: *Play next*, *Add to queue*, *Follow* (its creator), *Download*, add to a playlist.
- Playing from a following feed, a creator's page or a collection (liked, watch later…) queues that list
  in its order and keeps loading its next pages; other lists continue with the platform's recommendations.
  Picked in the middle of any list (your playlists too), the queue starts there: what came before isn't queued.
- *Settings → Playback → Remove finished items → Remove played items from the queue* (off by default) takes each item out once it has
  played and the next one starts.
- A video that can't be played (deleted, paid, not out yet) is skipped. The queue and the position are
  still there after the app was closed: press play to go on.
- Queue rows show thumbnails. Drag the ⋮⋮ grip on the left of a row to reorder; the list scrolls
  when you hold a row near the edge. Swipe a row to the side to take it
  out, with *Undo* at the bottom for a moment; the ⋮ menu moves it to the top or adds it to a
  playlist (and removes the playing one). Screen readers get *Move up* / *Move down* / *Remove* actions.
- Playlists mix every platform, videos and songs alike (a song after a video shows its cover, even
  in full screen). Reorder them by dragging (in their own order), sort them and keep a sorted
  order, play or shuffle from the phone or the car.
- **Import** (Playlists tab): paste a link or a song list, or open a file. NetEase, YouTube /
  YouTube Music playlists and Bilibili favourites import as they are. QQ Music and Spotify
  playlists, CSV files (Exportify, TuneMyMusic…) and "Artist - Title" text are matched
  song by song on the platforms you choose. Short share links are resolved first.
- **Export**: a re-importable Pitstop file (one playlist or all), CSV or plain text through the
  share sheet.
- **Backup**: one file with any of playlists, settings, followed creators, the block list, Watch /
  Listen later and History; on import each part is merged into what's there or replaces it.
  Sign-ins are never in the file, and they are left out of Android's cloud backup and phone-to-phone
  transfer as well: you sign in again on a new phone.
- **History** (under *Library* on upright phones, the clock at the top on wide screens; with Watch later): the last 500 things you played, by day, on this
  device only. Remove single entries, clear the list, or turn it off in *Settings → Playback*.

### Playback

- One player shared by phone and car: pick on either one, and with Android Auto connected the
  video goes to the car display.
- Shuffle (restorable) and repeat off / all / one.
- Quality in the player's ⋮ menu, with separate defaults for Wi-Fi and
  mobile data: Auto / 4K / 1440p / 1080p / 720p / 480p / 360p / *Audio only*. Audio only fetches just the sound and
  shows the cover like a song.
- Picks only streams the device can decode; on a decoder failure it retries once at 480p AVC.
  Reconnects with backoff at the same position, refreshes expired stream links, and steps quality
  down after repeated stalls. The next item is looked up in advance.
- Live streams join at the live edge. A stream picked from the Live tab plays on its own: no queue,
  no previous / next, and it never jumps to another room. A stream inside a playlist or queue you
  built keeps it.
- **Subtitles**: YouTube uploaded tracks, auto-generated captions and auto-translation into your
  language; Bilibili uploaded and AI subtitles (AI ones usually need sign-in). Style them in
  *Settings*: language, size, colour, text and background opacity, edge style, with a live preview.
- **Background playback**: notification, lock screen, headset and Bluetooth controls; picture-in-
  picture (automatic on Android 12+). The screen stays on while a video plays.
- **Data saver** on mobile data and hotspots: audio capped at about 128 kbps, a shorter buffer,
  no lookahead for the next track, and thumbnails at the size shown.
- **Lyrics** for songs, looked up online (NetEase Cloud Music, LRCLIB): *KTV* shows the line being
  sung and colours it in as it is sung; *Scrolling* shows the whole song with the sung line in the
  middle, translations under their lines. On the phone, drag the list to look ahead (it comes back
  after a few seconds) and tap a line to jump to it. Off / KTV / Scrolling is set separately for the
  phone and the car in *Settings → Playback*; the car screen shows lyrics only while parked.
- **Continue where you left off**: videos longer than 10 minutes start again
  where they were stopped (not in their last 5%, which counts as finished). Songs and live streams
  always start at the beginning. Needs History to be on.
- **Speed** 0.5× to 2× for videos, remembered for the next one. Songs and live streams
  play at 1×.
- **Gestures**: double-tap the left / right of the picture for ∓10 s, the middle to pause, hold to play faster;
  swipe sideways to seek (let go at the top of the picture to give it up). In full screen swipe up / down on the
  left for brightness and on the right for volume. On the player page pull the picture down to close it, swipe it
  up for full screen; a song's cover or lyrics swiped left / right play the next / previous one. Swipe a row out of
  History, Watch / Listen later or a playlist, with *Undo*. On the list pages
  a sideways swipe changes the platform, then the page (Video / Music / Live); on the bar at the bottom
  swipe up to open the player, left / right for the next / previous item.
- **Comments** (YouTube, Bilibili, read-only) and **bullet comments** over Bilibili videos (how much of the
  picture they cover, or off, is in the player's ⋮ panel).
- **Sleep timer**: pause after 15, 30 or 60 minutes, or at the end of the current item.
- **Chapters** (YouTube, Bilibili): marks on the progress bar, the current chapter under the player,
  tap one to jump to it.

### Downloads

- *Download* in the player and in every item's menu: video at 1080 / 720 / 480 / 360p or audio
  only; songs as they are. Split video and audio streams are merged into one MP4 without
  re-encoding.
- Save to the phone (*Download/Pitstop* or a folder you pick) and / or to Google Drive (an
  app-made *Pitstop* folder, or one picked in Google's Drive picker).
- Runs in the background with a progress notification; cancel, retry or open finished files in
  *Settings*.
- Public builds don't save YouTube or YouTube Music videos (see [Build options](#build-options)).

### Car screen

On a real car Pitstop runs as a parked app: the video alone, or the whole phone app, with the phone
as the remote (see [Put it on the car screen](#put-it-on-the-car-screen)). The template screen below
is what developer head units show.

- **Full screen**: video fills the visible area, with title and author beside Android Auto's
  buttons. **Split**: video beside (or, on portrait screens, above) title, progress and up next.
  Toggle with *Split / Full*.
- *Browse* opens as a side panel with the video shrunk beside it. *Queue* opens a side panel over
  the video; tap any entry (or Bilibili part) to jump to it. *CC* turns subtitles on and off.
- −10 s / +10 s buttons; tap the progress bar to jump, or drag it to scrub with a preview.
- **Parked-only lock**: when the car moves, video on the car screen is hidden. By default the sound
  keeps playing (audio-only); you can choose to pause instead. Music is not affected. Speed comes
  from the car, or GPS as a fallback. The lock can't be turned off.
- The queue panel also has the speed, the sleep timer and, while parked, the video's chapters.
- **Android Auto's media app** (the music player with the album art) lists your playlists, Watch /
  Listen later, History, followed music and the music platforms
  included. Videos picked there play as sound only. Voice search ("play … on Pitstop") looks in
  your playlists first, then on your first music platform, and goes on with its recommendations.

### Look and language

- Pastel light theme or night theme (Light / Night / System), optional background picture from
  your own gallery, and a choice of player layout on narrow phones: a separate page with a mini bar,
  or a draggable floating window.
- English and Simplified Chinese, switched live on phone and car.
- Avatar (Settings, and the header on wide screens): the author's picture by default; a local `header_avatar` image replaces it in
  your own builds.

## How it works

- Android Auto gives the app a drawing surface through its map templates (car API 7+). The *parked*
  build registers as a point-of-interest car app (`MAP_TEMPLATES`, `androidx.car.app.category.POI`)
  and uses `MapWithContentTemplate`; the *nav* build registers as a navigation app
  (`NAVIGATION_TEMPLATES`) and uses `NavigationTemplate`, which gives the video the whole screen.
  `CarVideoRenderer` receives that surface, creates a
  private `VirtualDisplay` on it and shows `CarPresentation` (a normal Android view tree with a
  Media3 `PlayerView`) there.
- Playback is one Media3 ExoPlayer in `PlaybackHub`, shared by phone and car.
- YouTube streams are resolved with [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor).
  Personal feeds come from YouTube's web API with the session of a Google sign-in done on Google's
  own page (`youtube/YouTubeAccount.kt`); no API key, Cloud project or quota. Playback never uses
  that session. Subscribed channels are remembered, and *Subscriptions* falls back to their public
  RSS feeds if the web API changes or the session ends.
- Bilibili uses its public web API (WBI-signed), DASH video + audio merged by ExoPlayer.
- SoundCloud also comes through NewPipeExtractor. NetEase uses its web API
  (weapi encryption), Twitch its HLS playlists, Douyu its signed web API.
- Every platform implements `core/VideoSource` (feeds, categories, search, creator pages), so the
  phone UI, the car screens and search treat them all the same way.

```
app/src/main/java/app/pitstop/video/
  core/       models, VideoSource interface, HTTP, settings, playlists, I18n (EN / ZH)
  youtube/    YouTube + YouTube Music sources, YouTubeAccount (web sign-in, feeds, RSS fallback), subtitles
  bilibili/   BiliApi, video / music / live sources, cookie jar, WBI signer, CDN choice
  netease/    NetEase Cloud Music API, crypto, source
  newpipe/    SoundCloud
  live/       Twitch, Douyu
  gdrive/     Drive picker (drive.file) and Drive source
  local/      videos and songs on the device (MediaStore)
  importer/   playlist import (NetEase, YouTube, Bilibili, QQ Music, Spotify, CSV, text) and track matching
  download/   download service, stream merging, Drive upload
  player/     PlaybackHub, PlaybackService, StreamSelector, data saver, DrivingMonitor (parked-only lock)
  car/        CarAppService, screens, VirtualDisplay renderer + presentation
  ui/         Compose phone UI, sign-in pages, drag to reorder
```

## Build

Requirements: JDK 17+ (21 used), Android SDK platform 37. The app itself runs on Android 8.0 (API 26) and newer.

```bash
./gradlew testParkedDebugUnitTest assembleDebug
```

This builds both flavors of the app (same application id, install one or the other):
`app/build/outputs/apk/parked/debug/app-parked-debug.apk` (Pitstop Video) and
`.../nav/debug/app-nav-debug.apk` (Mirror Video).
See [Put it on the car screen](#put-it-on-the-car-screen) for the difference.

> The Android build tools fail on paths with non-ASCII characters. If the checkout lives under
> e.g. `OneDrive\桌面`, map it to a drive letter first (`build.ps1` does this):
> `subst P: "<project folder>"` and build from `P:\`.

Install on the phone: `adb install -r app/build/outputs/apk/parked/debug/app-parked-debug.apk`
(Mirror Video: `tools/install-mirror-video.sh app/build/outputs/apk/nav/debug/app-nav-debug.apk`).

Release builds are shrunk with R8 (`app/proguard-rules.pro`; names are kept, so stack traces stay
readable). CI also runs lint, and `.github/workflows/platform-health.yml` asks every platform once a
day for a feed, a search and a playable link, and opens an issue when one stops answering (Bilibili
and NetEase often refuse GitHub's servers abroad: those are reported as warnings only).

When something fails (a platform, a stream, a download, a crash), *Settings → Updates & about → Error
log* keeps what failed and when, on the device only: no links' parameters, no titles, no search
words. You can read it, share it or clear it.

### Releases

Pushing a version tag (`git tag v0.6.0 && git push origin v0.6.0`) runs
`.github/workflows/release.yml`: it runs the unit tests, builds a release APK signed with your own
key and attaches it to a GitHub release. One-time setup:

1. Create a key (keep it safe; every future update must be signed with it):
   `keytool -genkeypair -v -keystore pitstop-release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias pitstop`
2. In the repository: *Settings → Secrets and variables → Actions*, add `KEYSTORE_BASE64`
   (`base64 -w0 pitstop-release.jks`), `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`.

Installing the release over a debug build fails (different key): uninstall the debug build first.

**Beta versions.** A tag with a pre-release part (`v0.7.0-beta.1`, `v0.7.0-rc.1`) is published as a
GitHub pre-release. Apps with *Settings → Updates & about → Update options → Beta versions* on are offered it; everyone else
only gets final releases. Merge features to `main`, tag betas as they land, and tag the final version
(`v0.7.0`) once a batch has proven itself. Versions order like semver
(0.7.0-beta.1 < 0.7.0-beta.2 < 0.7.0-rc.1 < 0.7.0), and every tagged build needs a higher `versionCode`
than the one before, betas included, since Android never installs a lower one over a higher one.

### Build options

Off by default, and off in the public release. Turn them on for your own build in
`local.properties` (or with `-P` on the Gradle command line):

| Property | Effect |
|---|---|
| `pitstop.youtubeDownloads=true` | Allows saving YouTube / YouTube Music videos to the device. |
| `pitstop.driveFullAccess=true` | Browse all of Google Drive after signing in (restricted `drive.readonly` scope, see *Google Drive*). |
| `pitstop.idSuffix=.dev`, `pitstop.appLabel=Name` | Builds a test copy with its own package name and label, to install beside the release. |

## Put it on the car screen

Android Auto only shows apps that are not from the Play Store when developer mode allows it:

1. On the phone: **Settings → Connected devices → Connection preferences → Android Auto**.
2. Scroll down, tap **Version** ~10 times → accept developer mode.
3. ⋮ menu → **Developer settings** → enable **Unknown sources**.
4. **Customize launcher** → make sure *Pitstop Video* is ticked.
5. Plug into the car (or connect wirelessly) and open *Pitstop Video* from the Android Auto launcher.

Each release has two APKs of the same app. Install **one or the other**: they share the package
name, so installing one replaces the other (your data and sign-ins stay), and each one updates to
its own kind. Not using Android Auto? Take *Pitstop Video*.

- `PitstopVideo-vX.Y.Z.apk` → **Pitstop Video**: the **parked app** plus the template screen
  described below. Install it any way you like; it updates itself from *Settings → Updates & about*.
- `PitstopVideo-vX.Y.Z.mirror.apk` → **Mirror Video**: a **navigation** template app only, with the video
  **full screen** (Android Auto's buttons float over it and fade out; tap to bring them back). Video
  still stops when the car moves. **It can't be installed the usual way:** real cars only list
  it when the Play Store is recorded as its installer, and Android only records that for an install
  started by the *shell* user (adb). With USB debugging on and the phone connected, run

  ```bash
  tools/install-mirror-video.sh
  ```

  (Git Bash on Windows, or `powershell -File tools/install-mirror-video.ps1`; both download the newest
  release, or take an APK file as argument) and confirm on the phone. Installing an APK on the phone
  itself, even over Mirror Video, makes Android Auto hide it again.

  **Updating without a computer:** install [Shizuku](https://shizuku.rikka.app/) and start it (it
  pairs with the phone's wireless debugging once, and has to be started again after a reboot). With
  Shizuku running, *Settings → Updates & about* in Mirror Video gets a *Download and install* button that
  installs the same way the script does. Without Shizuku it only links the release page.
  *Settings → Updates & about → Android Auto* shows whether the car will list the installed copy,
  and offers *Reinstall with Shizuku* when it won't.

In the steps above, look for *Mirror Video* instead of *Pitstop Video* if that's the one you installed.

Pitstop reaches the car screen in two ways, and Android Auto picks what it allows:

- **Parked app (real cars).** Android Auto shows Pitstop's own screen on the car display while the
  car is parked. By default it shows **only the video**, as large as it fits; tap it for pause,
  skip, seek and quality. The phone app stays usable at the same time and works as the remote:
  pick a video on the phone and it plays on the car screen, while the phone shows *Playing on the
  car display* with the controls and the queue. *Settings → Car screen: video only* (or the button
  at the top right of the car screen) switches the car screen to the whole app instead.
  When the car moves, Android Auto closes it (*Not available while driving*). This route works
  whatever installed the app. Parked apps need Android 15
  or newer and a category Android Auto has enabled; the video category isn't yet, so the app
  declares itself a game (the phone may list it under games).
- **Car App Library screen (developer head units).** The template screen with *Browse*, *Queue* and
  *Split / Full* described under [Car screen](#car-screen). On real cars Android Auto refuses it
  (log: `CAR.VALIDATOR: Package DENIED; failed all other checks`) unless the Play Store is recorded
  as the app's installer, whatever the *Unknown sources* setting or the app category;
  `adb install -i com.android.vending` doesn't count, and neither does an install the app starts
  itself (Android drops the Play Store name then). `tools/install-mirror-video.sh` sends the system
  installer's install intent naming the Play Store from adb, which does count. Developer head units
  (the Desktop Head Unit) skip the check.

The first launch right after installing or updating can show *This can't be accessed on your
Android Auto at this time*; open it again.

When Pitstop opens on the car screen, it shows a reminder to keep your eyes on the road; if the
phone app is open when the template screen connects, the phone shows it too.

Pitstop Video is listed in the Android Auto app grid (A–Z, after *Phone*). It draws its video on
Android Auto's map surface; use *Browse → Exit* to pause and close it. Switching to another car app pauses
the video.

Mazda Connect notes: the touchscreen only works while parked (by Mazda's design); the commander
knob moves between the on-screen buttons (*Browse*, play/pause, *Split/Full*, next, ±10 s).
The on-screen keyboard for car search is also parked-only — or search on the phone, which plays
straight onto the car screen.

## YouTube sign-in

*Settings → YouTube → Sign in with Google* opens Google's own sign-in page. When it returns to
YouTube, the app keeps the youtube.com session cookies in its private storage and uses them only
to list your feeds. Nothing needs to be registered with Google, so this works in any build.

If Google says *"This browser or app may not be secure"*, try again later or from another network;
Google sometimes blocks sign-in pages it thinks are embedded. *Subscriptions* keeps working from the
remembered channels while signed out.

## Google Drive

Three ways to add your songs in *Music → Google Drive*:

- **Add a folder** (best for a big library): pick a Drive folder in the phone's folder picker once;
  every song in it and its subfolders is added, through a single permission. Needs the Google Drive
  app on the phone.
- **Pick from Google Drive**: Google's own Drive picker. Select songs (several at once); the app sees
  only those (the non-sensitive `drive.file` scope) and doesn't need the Google Drive app. Folders
  can't be picked here: that permission covers a folder but not the songs inside it.
- **Add from files**: the phone's file picker. Android keeps access to at most 512 files added this
  way per app and silently drops the oldest; songs that lost access are marked, and *Fix with my
  folders* points playlists at the same files in an added folder.

Downloads can also be saved to Drive.

Publishing your own build? The picker needs a one-time Google Cloud setup for your signing key:
see [docs/google-drive-setup.md](docs/google-drive-setup.md).

## Bilibili sign-in

- **Sign in (web)** opens Bilibili's own mobile login page (password / SMS) and keeps the session cookies.
- **Sign in (QR code)** shows a QR code to scan with the Bilibili app on another device, or opens the Bilibili app on this phone to confirm.

Cookies are stored in the app's private storage only.

Outside mainland China the app prefers Bilibili's Akamai servers and avoids its peer-to-peer
(PCDN) nodes, which stall badly abroad (`bilibili/BiliCdn.kt`).

## Caveats

- YouTube changes often; if YouTube playback breaks, update `newpipe` in
  `gradle/libs.versions.toml` to the latest NewPipeExtractor release.
- Google Play would not accept this app; it is meant to be installed directly.
- Watching video while driving is unsafe and illegal. The parked-only lock is on by design and
  cannot be turned off.

## Legal

- Pitstop Video is an independent project. It is not affiliated with, endorsed by or sponsored by
  Google, YouTube, Bilibili, NetEase, Twitch, Douyu or any other service it can open. Their names
  are used only to say which service a feature works with; the app uses no logos or other brand
  assets of theirs.
- The app hosts no content. It plays what each service serves to a normal visitor or to your own
  account, and you are responsible for following each service's terms.
- Paid content is never unlocked: songs and videos that need a purchase or membership you don't
  have are refused (NetEase VIP songs, Bilibili paid trial clips), not played as previews.
- Public builds do not save YouTube or YouTube Music videos to the device.
- Rights holders with a concern can open an issue on this repository.
- Privacy: the app collects nothing for the developer; see [PRIVACY.md](PRIVACY.md).

## License

Copyright (C) 2026 Pitstop Video contributors

Pitstop Video is free software: you can redistribute it and/or modify it under the terms of the
GNU General Public License as published by the Free Software Foundation, either version 3 of the
License, or (at your option) any later version. It is distributed in the hope that it will be
useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
FOR A PARTICULAR PURPOSE. See [LICENSE](LICENSE) for the full text.

In short: anyone may use, study, change and share the app. Anyone who distributes it, changed or
not, must do so under the same license and make the complete source code available.

It includes [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) (GPL-3.0) and
other open-source libraries under their own compatible licenses.
