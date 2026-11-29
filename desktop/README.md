# Pitstop Video for the desktop

A lightweight Windows / macOS / Linux player with the phone app's content: the Video, Music and
Live tabs with the same platforms, feeds, categories, search, creator pages and follows, plus
playlists and Bilibili / NetEase QR sign-in. It compiles the phone app's platform code
(`app/src/main/java`, see `build.gradle.kts` for the shared folders) with Compose for Desktop. The
few Android types that code touches are small JVM stand-ins in `src/main/kotlin/android`.

## Run

Needs **VLC 3 (64-bit)** installed (videolan.org). Playback goes through it, embedded in the window.

```
./gradlew :desktop:run
./gradlew :desktop:packageMsi      # installer in desktop/build/compose/binaries
```

Settings, cookies, playlists and follows are kept in `%APPDATA%\PitstopVideo`.

## Music on the computer and Google Drive

- **On this computer**: the system Music folder, or folders added with *Add a folder*.
- **Google Drive → Google Drive for desktop**: the folder Google Drive for desktop syncs (found by
  itself on its drive letter, e.g. `G:\My Drive`), or one added by hand. No sign-in needed.
- **Google Drive → Sign in with Google**: Google's Drive picker in the browser, `drive.file` scope
  like the phone (only picked songs are visible). This needs two credentials from the
  `pitstop-video` Cloud project, set in `local.properties`, with `-P` or as environment variables:

  | Property | Environment | What |
  |---|---|---|
  | `pitstop.desktopClientId` | `PITSTOP_DESKTOP_CLIENT_ID` | OAuth client of type *Desktop app* |
  | `pitstop.desktopClientSecret` | `PITSTOP_DESKTOP_CLIENT_SECRET` | its secret (not confidential for installed apps) |
  | `pitstop.pickerApiKey` | `PITSTOP_PICKER_API_KEY` | API key for the Google Picker API |
  | `pitstop.googleProjectNumber` | `PITSTOP_GOOGLE_PROJECT_NUMBER` | defaults to 875564077132 |

  The Google Picker API has to be enabled in the project. Without these values the Drive tab shows
  "not set up" and the synced folder still works.

## Resource use

The JVM runs with a capped heap and the serial collector (`jvmArgs` in `build.gradle.kts`). Covers
are decoded at 320 px into a cache of about 24 MB. Songs play with VLC's video output off.
