# Tomesmith

A free e-book reader for Android: a library that keeps itself in order, comfortable reading, and honest statistics about it. Without ads and accounts, and it never goes online by itself.

| Library | Reading | Quotes | Statistics |
|---|---|---|---|
| ![The library as a grid of covers](docs/images/library.png) | ![A page in the dark theme with a marked quote](docs/images/reading.png) | ![Quotes and a note under the names of their books](docs/images/quotes.png) | ![A month of reading day by day](docs/images/statistics.png) |

| Contents | Footnotes | Search |
|---|---|---|
| ![The table of contents in the black theme](docs/images/contents.png) | ![A footnote over the page](docs/images/footnote.png) | ![Every found place with the words around it](docs/images/search.png) |

## What it does

- **Library.** Choose the folder with your FB2, EPUB, PDF and TXT books once. New, changed and deleted files are noticed by themselves, and nothing in the folder is changed unless you delete a book yourself. A book can also be opened from a file manager or shared from another app; Tomesmith then keeps its own copy, which can be deleted on the page of the book.
- **Order.** Group the books by author, series, genre, status or shelves of your own, as covers or as a list, and search in them. A long press opens the page of a book with its annotation and details, where a wrong title, author or series can be corrected without changing the file. When you copy a new version of a book to the phone, Tomesmith offers to delete the old ones.
- **Books over Wi-Fi.** Open the address on the screen of the phone in any browser in the same Wi-Fi, enter the code and drop your books there. Tomesmith receives only while that screen is open, takes nothing but books and gives nothing away. The connection is encrypted; the browser warns the first time, because the phone makes its certificate itself, and the phone shows how to check it.
- **Moving from FBReader.** The settings can take over how far you are in your books.
- **Reading.** Pages turn with a tap or a swipe, or the book scrolls as one long text (an experiment). A page of a PDF can be enlarged with two fingers or a double tap. The font, its size, spacing, margins and colors can be changed, and sliding a finger along the left edge sets the brightness. A table of contents, bookmarks and a slider lead to any place in the book, and one tap leads back.
- **Quotes and notes.** Hold a finger on a word to select text: keep it as a quote, write a note about it, copy or share it, or look it up in a dictionary or translator that is installed on the phone.
- **Footnotes, links and search.** Footnotes open over the page. The search lists every place with the words around it and marks them on the page.
- **Statistics.** Days, weeks, months and years with their books, the hours when you read, your speed, and a calendar, measured by the pages that were really read.
- **Backup.** Once a day the progress, quotes, statistics and settings are saved to a folder of your choice; the last ten copies are kept and can be restored.

The project is young. What has changed in every version is in the [changelog](CHANGELOG.md).

## Install

Download the APK from the [latest release](https://github.com/Granuch/Tomesmith/releases) and open it on the phone. Android asks once whether the browser or the file manager may install apps. Android 13 or later is needed.

Updates install over the old version and keep everything. “Check for a new version” in the settings asks GitHub, and only when you tap it; [Obtainium](https://github.com/ImranR98/Obtainium) can watch this page for you.

To make sure that an APK was built from this code on GitHub:

```sh
gh attestation verify tomesmith-<version>.apk --repo Granuch/Tomesmith
```

## Build it yourself

JDK 17 and the Android SDK (platform 37.1, build-tools 36.0.0)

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

## Making a release

1. In a pull request, set the version in `version.properties` and turn "Unreleased" in `CHANGELOG.md` into that version with the date.
2. After the merge, put a tag with the same version on `master`, for example `v0.1.0`. A version like `0.2.0-beta.1` becomes a pre-release and takes its text from "Unreleased".
3. The workflow `release.yml` builds the APK, waits for an approval before it signs, and leaves a draft release.
4. Install the APK from the draft. If it is good, publish the draft. A bad release is never replaced: fix it and release the next version.

## Third-party assets

The interface font is Fira Sans Condensed; Literata, PT Serif and PT Sans are included for the text of books. All of them are under the SIL Open Font License. The license texts are in `app/src/main/assets/licenses/`.

## License

Tomesmith is free software under the [GNU General Public License, version 3](LICENSE): you may use, study, share and change it, and changed versions that you pass on have to stay under the same license, with their source code.
