<div align="center">

<img src="docs/images/icon.svg" width="112" alt="">

# Tomesmith

**A quiet e-book reader for Android.**<br>
Your books in order, comfortable pages, and honest reading statistics.<br>
No ads, no account, nothing to pay for.

[![Release](https://img.shields.io/github/v/release/Granuch/Tomesmith?label=release&color=1e48b4)](https://github.com/Granuch/Tomesmith/releases/latest)
[![CI](https://img.shields.io/github/actions/workflow/status/Granuch/Tomesmith/ci.yml?branch=master&label=checks)](https://github.com/Granuch/Tomesmith/actions/workflows/ci.yml)
[![License](https://img.shields.io/github/license/Granuch/Tomesmith?color=5a6373)](LICENSE)

### [Download the APK](https://github.com/Granuch/Tomesmith/releases/latest)

Android 13 or later

<img src="docs/images/screens.png" width="100%" alt="The library, a page in the dark theme with a marked quote, the list of quotes, and a month of reading">

</div>

## What it does

<table>
<tr><td><b>Reads</b></td><td>FB2, FB2.ZIP, EPUB, PDF, TXT, and comics in CBZ, a manga from right to left</td></tr>
<tr><td><b>Makes PDF readable</b></td><td>The empty margins are cut off, pages turn or scroll, and the whole book can be searched. The table of contents, links, quotes and files with a password work too</td></tr>
<tr><td><b>Keeps order</b></td><td>Authors, genres, status and shelves of your own. Series with a page for each and the next volume one tap away. Favorites with a star. One search looks into the text of all books. Wrong titles, authors and covers can be corrected without changing the file, also with the help of an open catalogue</td></tr>
<tr><td><b>Feels like a book</b></td><td>Fonts, spacing, margins and four page colors, for all books or for one. Warmer light in the evening. Pages turn by themselves at your own speed when you like. The number of the page and of all pages below the text. Footnotes open over the page, one tap leads back after a jump, and pictures open on the whole screen</td></tr>
<tr><td><b>Remembers</b></td><td>Bookmarks, quotes in four colors and your own notes, all of them searchable. Quotes can be shared as text or as a picture, or saved as Markdown. Words can be looked up in the dictionary on your phone</td></tr>
<tr><td><b>Counts honestly</b></td><td>Time by day, week, month and year, your speed, a calendar, when you will probably finish, and what you have finished. No goals and no streaks</td></tr>
<tr><td><b>Gets books easily</b></td><td>From a folder, from other apps, or from any browser in the same Wi-Fi</td></tr>
<tr><td><b>Loses nothing</b></td><td>A backup every day into a folder of your choice, together with the books that only the app has. Progress can be taken over from FBReader</td></tr>
</table>

## Your data stays yours

Everything is stored on the phone. Tomesmith never goes online by itself: it listens in your Wi-Fi only while you receive books, asks GitHub for a new version and downloads it only when you tap the button, and sends the title of a book, or a few words from it, to a catalogue only when you look it up. Books are never changed, and nothing is deleted unless you do it.

## Install

1. Open the [latest release](https://github.com/Granuch/Tomesmith/releases/latest) on the phone and download the `.apk` file.
2. Open it. Android asks once whether the browser may install apps.
3. Choose the folder with your books.

Later versions come from the app itself: **Settings**, then **Check for a new version**. Tomesmith downloads the new version, checks that it is genuine, makes a backup, and hands it to Android. Updates install over the old version and keep everything. [Obtainium](https://github.com/ImranR98/Obtainium) can also install them for you.

## More

- [What is new](CHANGELOG.md) in every version
- [Building, tests and releases](docs/DEVELOPMENT.md), and how to check that an APK is genuine
- Found a mistake or miss something? [Open an issue](https://github.com/Granuch/Tomesmith/issues)

## License

Tomesmith is free software under the [GNU General Public License, version 3](LICENSE). The fonts Fira Sans Condensed, Literata, PT Serif and PT Sans are under the [SIL Open Font License](app/src/main/assets/licenses).
