# Kitchord Legacy

A small Android music-player compatibility project targeting Android 4.4 (API 19).

## Features
- Library, Discover (YouTube via Invidious) and Saved (favorites, recently played)
- Starts playing while the song downloads; up to 300 MB of songs cached for offline replay
- Background playback, notification, lock screen and headset controls
- Queue, shuffle, repeat, save to phone
- Autoplay of similar songs, Up next list
- Playlists, live search suggestions, sleep timer, resumes the last queue
- Download whole playlists, home screen widget, backup and restore
- Editable server list with a test button, data saver
- No third-party libraries

Android 4.4 needs a system TLS fix for the HTTPS connections.

## Build
Requires JDK 8, Android SDK Platform 28, and Gradle 5.6.4 / Android Gradle Plugin 3.6.4. Open the project in Android Studio and build the debug APK. A Gradle wrapper is not included yet.

## Compatibility notes
The minimum SDK is API 19. Test on an actual Android 4.4 device before treating this as a working release.

## License
The upstream BitChord project is GPL-3.0. Preserve the upstream license and attribution if upstream code is incorporated. This app is a separate minimal implementation.
