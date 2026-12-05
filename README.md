# Intro Player

A standalone Android music player that plays a short **intro segment** of
each song, then auto-advances to the next song — like the Intro Player
plugin for Winamp.

Samsung Music has no plugin system, so this is its own player app instead
of a plugin. It reads the songs already on the device (MediaStore) and
works fully offline.

## The two settings (like the Winamp plugin)

- **Start at X% of track** — where in the song the intro starts, as a
  percentage of the track length (0–90%, default 20%).
- **Play Y seconds** — how long the intro plays before moving to the next
  song (5–60 seconds, default 10 seconds).

Both settings are adjustable with sliders and are saved on the device
(SharedPreferences), so they survive closing the app. Changing a setting
applies live to the song that is playing.

## How it works

1. Grant access to the music on the device (READ_MEDIA_AUDIO).
2. The song list shows title, artist and duration. Tap a song to play
   its intro, or press Play to start from the first song.
3. Each intro starts at the chosen percent of the track and plays for the
   chosen number of seconds, then the next song starts automatically.
4. Play/pause, next and previous controls are on screen and in the
   playback notification.

## Build

Requires JDK 17 and the Android SDK (API 34). Build the debug APK with
Gradle (no wrapper is committed; use an installed Gradle 8.7+, or run
`gradle wrapper` once to generate it):

```sh
gradle :app:assembleDebug
```

The APK is at `app/build/outputs/apk/debug/app-debug.apk`.

GitHub Actions (`.github/workflows/build.yml`) builds the same debug APK
on every push to `main` and on manual dispatch.

- Package: `com.saeid.introplayer`
- minSdk 26, targetSdk 34, Kotlin, Jetpack Compose (Material 3)
- No internet, no ads, no analytics.
