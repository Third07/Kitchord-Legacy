# Kitchord Legacy

A small Android music-player compatibility project targeting Android 4.4 (API 19).

## Current milestone
- Native Java Android app scaffold
- Scans indexed local music with MediaStore
- Plays local tracks with Android MediaPlayer
- Minimal song list and previous / play-pause / next controls

## Not implemented yet
- YouTube Music / online search and streaming
- Background playback service and lock-screen controls
- Playlists, artwork and downloads

Online streaming is not represented as working functionality. It needs a separately verified extractor or service compatible with this old Android runtime.

## Build
Requires JDK 8, Android SDK Platform 28, and Gradle 5.6.4 / Android Gradle Plugin 3.6.4. Open the project in Android Studio and build the debug APK. A Gradle wrapper is not included yet.

## Compatibility notes
The minimum SDK is API 19. Test on an actual Android 4.4 device before treating this as a working release. This is an early source prototype, not a tested APK.

## License
The upstream BitChord project is GPL-3.0. Preserve the upstream license and attribution if upstream code is incorporated. This initial prototype is a separate minimal implementation.
