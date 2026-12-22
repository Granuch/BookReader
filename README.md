# Tomesmith

A personal e-book reader for Android, written in Kotlin with Jetpack Compose.

The project is at an early stage. The app builds a library from the FB2 and EPUB files in a folder on the phone and shows it as a grid of covers. Books open page by page, and the app remembers the place and records the reading time. A table of contents and a slider lead to any place in the book, and one tap leads back. The font, its size, spacing, margins and colors can be changed while reading, and sliding a finger along the left edge sets the brightness. Footnotes open over the page, and links inside a book work. The search lists every place with the words around it and marks them on the page. Planned: PDF and TXT, and more detailed statistics.

A book can also be opened from a file manager or shared from another app. Tomesmith then keeps its own copy, which can be removed with a long press in the library.

Once a day the app saves its database to a folder of your choice, keeps the last ten copies and can restore them.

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

### Signed release

`./gradlew assembleRelease` signs the APK when the project root has a `keystore.properties` file with one line, `signing=<path>`. The path leads to a properties file outside the project with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Without it the release APK is left unsigned. Neither file belongs in Git.

## Checks

CI runs the same command on every push and pull request:

```sh
./gradlew assembleDebug lintDebug testDebugUnitTest
```

The tests in `app/src/androidTest` need a device or an emulator and do not run in CI:

```sh
./gradlew connectedDebugAndroidTest
```

## Third-party assets

The interface font is Fira Sans Condensed; Literata, PT Serif and PT Sans are included for the text of books. All of them are under the SIL Open Font License. The license texts are in `app/src/main/assets/licenses/`.

## License

Tomesmith is free software under the [GNU General Public License, version 3](LICENSE): you may use, study, share and change it, and changed versions that you pass on have to stay under the same license, with their source code.
