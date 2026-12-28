# Gramophone
![GitHub](https://img.shields.io/github/license/FoedusProgramme/Gramophone?style=flat-square&logoColor=white&labelColor=black&color=white)
![GitHub tag (with filter)](https://img.shields.io/github/v/tag/FoedusProgramme/Gramophone?style=flat-square&logoColor=white&labelColor=black&color=white)
[![Static Badge](https://img.shields.io/badge/Telegram-Content?style=flat-square&logo=telegram&logoColor=black&color=white)](https://t.me/FoedusProgramme)

[日本語](./readme_ja.md)

A sane music player built with media3 and the Material Design library that is following Android's standard strictly.

[<img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png"
     alt="Get it on F-Droid"
     height="80">](https://f-droid.org/packages/org.akanework.gramophone/)
[<img src="https://gitlab.com/IzzyOnDroid/repo/-/raw/master/assets/IzzyOnDroid.png" alt="Get it on IzzyOnDroid" height="80">](https://apt.izzysoft.de/fdroid/index/apk/org.akanework.gramophone)
[<img src="https://play.google.com/intl/en_us/badges/images/generic/en-play-badge.png" alt="Get it on Google Play" height="80">](https://play.google.com/store/apps/details?id=org.akanework.gramophone&utm_source=github.com&utm_campaign=readme)

## Features
- Light, stable, and minimalistic
- Up-to-date Material 3 design and theme
  - Dynamic player UI Monet color
  - Monet themed icon (Android 12+)
- Music library features
  - Search and browse for your favourite music
  - Uses MediaStore to quickly access on-device music
  - List and grid views
  - Browse songs by folder and filesystem
  - Natural sorting and various other sorting options
  - Playlist support
- Synced lyrics
  - LRC, TTML, SRT
  - Supports word/syllable Karaoke lyrics synchronization
- Full support for ReplayGain 2.0
- Support for system/third-party Equalizer apps

## Personal fork additions

This repository is a personal fork of [Gramophone](https://github.com/FoedusProgramme/Gramophone);
the `beta` branch contains all of the following on top of upstream.

### Listening recap
- A swipeable recap with four pages: listening time, top songs, top artists and top music
  directors, for the current month, quarter, year or all time.
- Every page can be shared as a 1080×1920 image.
- The history stays on the device. A private "hide mode" pauses recording, and turning the
  recap off deletes the history after a seven day grace period.
- A play is counted once `min(30 s, half of the song)` was actually listened to, no matter
  how the song was skipped, seeked or ended (seeking adds no listening time). Repeat-one and
  repeat-all loops count too.
- Once a play has counted, seeking back to the start of the track (the first 15 %) and
  listening to the threshold again counts as another play.
- The time format shown in the recap (and its notification and share image) can be changed
  in the recap settings: hours and minutes, total minutes, days and hours, days/hours/minutes,
  or everything down to seconds.
- The backup is a compact leaderboard (totals plus the top 20 songs, artists and music
  directors) instead of every session. Full session backups from older versions still import
  and merge with the current history.

### Music directors
- The composer tag is used as the music director and is shown as the primary credit: in the
  mini player, the full player, the pre-player screen, and under song titles in lists.
- Tapping the music director opens a page listing every song they composed, including songs
  sung by others and directors who never appear in an artist tag.
- The metadata editor labels the fields as *Singers* and *Music director*.

### Other changes
- A metadata editor that writes tags without re-encoding the audio, plus a metadata health
  check for missing or inconsistent fields.
- Artist entries merge spelling variants and split multi-artist credits (`A, B`, `A feat. B`),
  and artists can be grouped with their composer and album artist credits.
- Queue durability and memory leak fixes (transitions, volume callbacks, pause-manager race).
- A debug-only batch metadata fix tool. It is compiled only into debug builds and is not part
  of release builds.

## Screenshots
| ![Screenshot 1](https://raw.githubusercontent.com/FoedusProgramme/Gramophone/beta/fastlane/metadata/android/en-US/images/phoneScreenshots/screenshot_1.jpg) | ![Screenshot 2](https://raw.githubusercontent.com/FoedusProgramme/Gramophone/beta/fastlane/metadata/android/en-US/images/phoneScreenshots/screenshot_2.jpg) | ![Screenshot 3](https://raw.githubusercontent.com/FoedusProgramme/Gramophone/beta/fastlane/metadata/android/en-US/images/phoneScreenshots/screenshot_3.jpg) |
|------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------|
| ![Screenshot 4](https://raw.githubusercontent.com/FoedusProgramme/Gramophone/beta/fastlane/metadata/android/en-US/images/phoneScreenshots/screenshot_4.jpg) | ![Screenshot 5](https://raw.githubusercontent.com/FoedusProgramme/Gramophone/beta/fastlane/metadata/android/en-US/images/phoneScreenshots/screenshot_5.jpg) | ![Screenshot 6](https://raw.githubusercontent.com/FoedusProgramme/Gramophone/beta/fastlane/metadata/android/en-US/images/phoneScreenshots/screenshot_6.jpg) |
| ![Screenshot 7](https://raw.githubusercontent.com/FoedusProgramme/Gramophone/beta/fastlane/metadata/android/en-US/images/phoneScreenshots/screenshot_7.jpg) | ![Screenshot 8](https://raw.githubusercontent.com/FoedusProgramme/Gramophone/beta/fastlane/metadata/android/en-US/images/phoneScreenshots/screenshot_8.jpg) | ![Screenshot 9](https://raw.githubusercontent.com/FoedusProgramme/Gramophone/beta/fastlane/screenshot_9.jpg) |


## Installation
You can download the latest stable version of the app from either [GitHub releases](https://github.com/FoedusProgramme/Gramophone/releases/latest), [F-Droid](https://f-droid.org/packages/org.akanework.gramophone/), or from [IzzyOnDroid](https://apt.izzysoft.de/fdroid/index/apk/org.akanework.gramophone).

Beta versions and sneak peeks are available in the [telegram channel](https://t.me/FoedusProgramme) or [chat](https://t.me/FoedusDiscussion).

## Building
To build this app, you will need the latest beta version of [Android Studio](https://developer.android.com/studio) and a fast network.

### 1. Submodules

Gramophone includes certain dependencies such as media3 as git submodule. Make sure you download git submodules by running `git submodule update --init --recursive` before trying to build Gramophone.

### 2. Set up package type
Gramophone has a package type that indicates the source of the application package. Package type string is extracted from an external file named `package.properties`.

Simply open your favorite text editor, type `releaseType=SelfBuilt`, and save it in the root folder of the repository as `package.properties`.

### 3. Start the build
Launch Android Studio and import your own app signing signature. You should be able to build Gramophone now.

## License
This project is licensed under the GNU General Public License v3.0 - see the [LICENSE](https://github.com/FoedusProgramme/Gramophone/blob/beta/LICENSE) file for details.

## Translation
<a href="https://hosted.weblate.org/engage/gramophone/">
<img src="https://hosted.weblate.org/widget/gramophone/strings-xml/horizontal-auto.svg" alt="Translation status" />
</a>

## Notice
- Discussion chat: [Telegram](https://t.me/FoedusDiscussion)
- GitHub/F-Droid/IzzyOnDroid certificate SHA-256 digest: f451197ad7b80bd1bc981ba38a2c49d471856fb38bcc333676d6e8f8f3ce5d6e
- Play Store certificate SHA-256 digest: 178869b0f9130d145b53404df4d4e5e311095406cb3c51a3e7a4b03bb3e87786

## FAQ

**Why can't I see songs shorter than 60 seconds?**
Gramophone hides songs shorter than 60 seconds by default. You can change it in _Three dots > Settings > Behaviour_ (set the setting to 0 to show all songs).

**I changed the minimum song length setting, but some songs are still missing!**
Make sure you haven't excluded the folder in _Behaviour > Folder blacklist_.
Then, try to reboot your phone, then wait a few minutes (this will rescan the system-wide media database that Gramophone uses to find songs).
If it's still not visible, your system version may not support scanning this file extension: this is most commonly observed for .opus, which will only be scanned since Android 10 (pro tip: rename your .opus file to .ogg, and it will be detected on Android 6 and later).

**My song isn't playing! / My song is playing, but it's completely silent, yet the volume is turned up!**
Please note that Gramophone relies on system media codecs to make the app smaller. This means
- int32 (32-bit) FLAC files will only work on Android 14 or later
- FLAC files often do work even on versions prior to Android 8, but are only officially supported on Android 8 or later
- xHE-AAC files in general will only work on Android 9 or later
- Dolby Digital (AC-3) / Dolby Digital Plus (E-AC-3) / AC-4 requires a device that has licensed decoders for these formats

There is one exception: ALAC files can be played even without the system ALAC decoder as Gramophone includes an extremely lightweight Java ALAC decoder.

## Friends
[SongSync](https://github.com/lambada10/songsync)
