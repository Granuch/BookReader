# BookReader

A personal e-book reader for Android, written in Kotlin with Jetpack Compose.

The project is at an early stage: the app currently shows a single placeholder screen. Planned: a library built from a folder on the phone, reading EPUB, FB2, PDF and TXT, and detailed reading statistics.

## Requirements

- Android 13 or later
- To build: JDK 17 and the Android SDK (platform 37.1, build-tools 36.0.0)

## Build

```sh
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Install it on a connected phone with:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Checks

CI runs the same command on every push and pull request:

```sh
./gradlew assembleDebug lintDebug testDebugUnitTest
```
