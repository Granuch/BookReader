# Changelog

What is new in every version of Tomesmith. The form follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), the numbers follow [Semantic Versioning](https://semver.org/).

## [Unreleased]

### Updates
- Tomesmith can update itself. When there is a new version, “Update” in the settings shows what is new, downloads it, and hands it to Android. You can cancel while it is downloading.
- Before anything is installed, Tomesmith makes a backup. When that is not possible, it says so and you decide.
- A downloaded file is only installed when it is complete, newer than your version, and signed by the same hand. Otherwise it is deleted, and Tomesmith tells you why.
- After an update Tomesmith tells you once what is new.
- The download page is still there for when something does not work.

### Safety
- When there is too little space for a backup, Tomesmith now says that the backup failed. Until now it could close by itself.

## [0.10.1] - 2026-12-26

Two repairs for a text that is scrolled: Tomesmith no longer closes by itself, and your place is no longer lost on the way to the next chapter.

### Fixed
- Tomesmith could close by itself while a text was scrolled, above all with “Auto”, when the next chapter came to the top in the very moment in which the page told where its links are.
- While a text is scrolled, a movement to the next chapter could get lost when that chapter was not ready yet: the place in the book stayed where it was before, and the text just read was missing in the statistics.

## [0.10.0] - 2026-12-26

Quotes and search: quotes in colors, as a file and as a picture, and a search in the text of all your books.

### Quotes
- Quotes in four colors: blue, yellow, green and red. Tap a quote to change its color; the next quotes get the same one. All quotes that you have already are blue.
- The list of quotes can show only one color.
- Search in your quotes and notes. The title and the author of a book count too.
- Share or save your quotes as a Markdown file, which Obsidian and many other apps for notes can read: those of one book, or everything that the list shows at the moment.
- Share a quote as a picture, with the cover, the title and the author of the book, in the colors of the page.

### Library
- Search in the text of all books. Type a word into the search of the library and choose “Search for … in the text of all books”. A found place opens its book there, and Back leads to the list again. Your place in that book stays until you turn a page.

### Safety
- Books no longer disappear from the library when Android shows the folder as empty by mistake. Tomesmith says that the folder cannot be read right now and keeps showing your books. The backup folder is treated with the same care.
- What you have read and marked goes into the main file of the database whenever you leave the app. Until now it could stay in a separate file for hours, and damage to that file would have cost all of it.

### Good to know
- This version changes the database. An older version cannot be installed over it.

## [0.9.0] - 2026-12-25

Comfort while reading: a look for every book, warmer light, and pages that turn by themselves.

### Reading
- Four more settings for the text: the space between paragraphs, the indent of their first line, thicker letters, and the space between letters. Thicker letters work with every font, also with a font file of your own.
- Warmer light for the evening: a setting that takes the blue out of the page, in PDF and comics too. Black stays black.
- The page can be darker than the phone allows. Go on sliding down along the left edge when the brightness is at 0%.
- Keep the screen upright or sideways while a book is open, whatever the phone does. The switch is in the text settings and holds the screen as it is at that moment.
- Go to the previous and the next chapter with the arrows beside its name in the menu. The number of the page is shown there too, also while you move the slider.
- After “Back to 12%” you can go forward again to the place that you have just left.
- Text settings for one book: switch on “Only for this book”, and what you change then stays with this book. Everything else still follows the settings for all books.
- Pages turn by themselves, or the text moves slowly when you scroll: “Auto” in the menu. It begins at your own reading speed, can be made slower or faster on the way, and a tap stops it. It also stops when you leave the app, and by itself half an hour after you have begun or changed the speed.

### Fixed
- The clock and the signs at the top of the phone can be read on the screen for a password too when the page is dark and the app is light.

### Good to know
- This version changes the database. An older version cannot be installed over it.

## [0.8.1] - 2026-12-25

Pages turn calmly, in books, PDF and comics.

### Reading
- A page glides to its place, with every picture that the screen can show. After a tap or a volume key it starts gently and slows down before it stops. After a swipe it goes on as fast as the finger was, and then slows down; until now it jumped the rest of the way.
- The next tap or swipe does not have to wait until the page has arrived, and nothing jumps when it comes earlier. A finger can also catch a page that is still moving.
- Pages glide even if the battery saver switches animations off, and always at the same speed. Pages still change at once when you have switched animations off for the whole phone, or "Slide pages" in the text settings.

### Fixed
- When the next chapter began, a page of the chapter before could come into the screen first and then change into the right one.
- A tap on a page that is still moving turns it, and no longer follows a link that happens to come under the finger.

## [0.8.0] - 2026-12-24

PDF files are read like every other book: scrolled, searched, and with their contents and links.

### PDF
- Scroll through a PDF from page to page without turning them, as in every other book. The switch is in the text settings while a PDF is open. A page can be enlarged there as well.
- Search, quotes and everything else with the words of a PDF now also work on Android 13 and 14, when the phone has its Google Play system updates.
- Search in the whole book, as in every other format. The places appear in the list while the search goes on, and all of them are marked on the pages. A scan has no words, and Tomesmith says so.
- The table of contents of a PDF: go to a chapter from the menu, see on which page each one begins, and see the chapters in the line below the page. Quotes and found words show their page and their chapter.
- Links work: one inside of the document leads to its page, and one tap below the page brings you back. An address in the web is shown in full before anything opens.
- A PDF with a password can be read. Tomesmith asks for the password every time the book is opened and does not keep it. Until now such a file was listed as copy-protected.
- Go to a page by its number: tap "Page 12 of 340" in the menu. This works in comics too.
- The empty margins of the pages are cut off, so the letters are larger. All pages of a book are cut in the same way, and everything printed there stays, also a pale note at the edge. The text settings of the book have a switch for it.
- When a page is larger than the screen, because it is enlarged or the phone is held sideways, a tap or a volume key shows the rest of it before the next page comes. Until now it skipped the lower part.
- Tomesmith remembers how you have enlarged and moved the pages of a book: when you turn the phone, jump to another place, or open the book again. This and the taps work in comics too.

## [0.7.1] - 2026-12-24

The number of pages in every book, and a selection that follows the finger.

### Reading
- The number of the page and of all pages is shown below the text, for example "120 of 340", as it already was for PDF and comics. They are the pages on your screen, so another font or another size of the text changes them. When a book is opened for the first time, its pages are counted while you read; until then "~340" is a guess. With scrolling, a page is what one tap moves.
- The number of the chapter has moved up next to the clock.
- A small lightning bolt next to the battery level shows that the phone is charging.

### Fixed
- The round ends of a selection follow the finger. On a page that ended in the middle of a paragraph, pulling one of them selected everything up to the end of the page and then turned it.
- A tap beside an open menu or panel closes it, wherever it is. Near the edges it used to turn the page, and the menu stayed.
- When a book could not be opened, the message was hard to read with a dark page in a light app.

## [0.7.0] - 2026-12-23

From one volume straight to the next, pictures on the whole screen, and backups that hold your books too.

### Library
- At the end of a book the next volume of its series is one tap away, and the library offers it as well. When a volume in between is missing, you are told so.
- A page for every series: the volumes in their order, how many you have finished, how long you have read, and which numbers are not in the library. Tap the name of a series in the library or on the page of a book.
- The page of a book tells when you finished it. Tomesmith remembers the day by itself, also when you read a book again, and finds it for books that you have finished here before. You can add, change or remove a day, for example for a book from FBReader.

### Reading
- Hold a finger on a picture in a book to see it on the whole screen. Two fingers or a double tap enlarge it, a swipe leads to the other pictures of the book, and it can be shared. Your place in the book stays.
- Turn pages with the volume keys, in every kind of book. Switch it on in the text settings; outside of a page the keys change the volume as always.

### Statistics
- A month and a year show which books you have finished, and how many.

### Backup
- Books that came over Wi-Fi or from another app are saved in the backup folder too, each of them once, and return with a backup. Until now only their progress and quotes did. Before restoring you see how many of them are there.

### Fixed
- The app could close by itself when the screen for books over Wi-Fi was left right after it had been opened.

### Good to know
- This version changes the database. An older version cannot be installed over it.

## [0.6.0] - 2026-12-23

Books that say nothing about themselves find their title, their author and their series.

### Library
- Books whose file says nothing about them: when you look one up online, Tomesmith reads the title, the author and the ISBN in the book itself and puts them into the search. This happens on the phone.
- When a book has no title page either, it can be found by a few words from its text. You see the words, can change them or take other ones, and they are sent to Google Books only when you tap “Search”. It needs your key for Google Books.
- Volumes of one series are recognized by the names in them, without the internet: when one of them has its author and series, the others can take them over with one tap. This also helps with translations by fans, which no catalogue knows. What was read on the first page can be used without a search.
- Books whose title is only a row of letters and digits, or “Unknown” with the name of whoever has made the file, count as books without data too.
- Go through all books without a title or an author one after another: the settings, under “Book data”, tell how many there are. Every book begins with the search, and what should stay as it is is not offered again.
- The annotation of a book can be corrected or written by hand, and Google Books fills it in when it was empty.

### Settings
- A place for the language of the app. English is the only one so far.

## [0.5.0] - 2026-12-23

Comics and manga, favorites, and help for books that say little about themselves.

### Library
- Books that say nothing about themselves get their title and author from the name of the file, for example “Anton Chekhov - The Steppe.epub”, and their first picture as the cover when it looks like one. Your corrections stay.
- Favorites: the star on the page of a book puts it into a group of its own.
- Choose another cover for a book: a picture from the phone or one that was found online. It is a part of the backup, and the file is not changed.
- Look a book up online when its data are missing. You see the words before they are sent, and what you choose only fills the form. Open Library needs nothing; Google Books is asked as well when you enter a key of your own in the settings.
- Comics and manga: CBZ files, with their title, series, author and description when the file has them.

### Reading
- The pages of a comic keep their colors in every theme, can be enlarged like those of a PDF, and are shown whole when the phone is held sideways. The folders inside of the file are its chapters.
- In a manga the next page is on the left, for taps, swipes and the progress bar. The file says so, or you switch it on in the text settings of the comic; the same switch works for a PDF.
- Quotes in a PDF: hold a finger on a word and pull the round ends, as in every other book, then keep the words as a quote, write a note, copy, share or look them up. The marks stay on the words when the page is enlarged. It needs Android 15; scanned pages have no words, and Tomesmith says so.

### Statistics
- Pages of comics have a speed of their own, so they do not disturb the forecast for a PDF or a text.

## [0.4.0] - 2026-12-22

Books reach the phone over the Wi-Fi, without a cable and without another program.

### Library
- Send books to the phone from any browser in the same Wi-Fi. The phone shows an address and a code, and receives only while that screen is open. The connection is encrypted. The browser warns you the first time, because the phone makes its certificate itself.

### Settings
- “Check for a new version” tells whether there is a newer release and leads to it. The app asks GitHub only when you tap it.

## [0.3.0] - 2026-12-22

Bookmarks, quotes and notes, and statistics that answer more questions.

### Reading
- Bookmarks: the ribbon in the menu puts one on the page, also in a PDF. All of them are listed next to the contents, with the words of the page.
- Quotes: hold a finger on a word and pull the round ends of the selection, also over the end of the page. The words stay marked in the book and are listed next to the contents.
- Write a note of your own about a quote. A tap on the quote shows it again.
- A tab with the quotes of all books. A tap opens the book there without moving the place where you are reading, and the quotes of a book can be shared as text. They stay when the book is deleted.
- Look up or translate selected words in an app that is installed on the phone, copy them, or share them with the author and the title.
- A chapter begins on a new page also when the file of the book holds several chapters, and a title has room above it.
- An experiment: scroll the book as one long text instead of turning pages. The switch is in the text settings.

### Statistics
- Look at a day, a week, a month or a year, also earlier ones: the time, when during the day you read, the longest sessions and the books. A tap on a day or a month leads into it.
- A calendar with the minutes of every day in the colors of the books.
- See how long the rest of the chapter and of the book takes at your own speed, below the page and in the statistics, and on which day you will probably finish.
- Your reading speed in words per minute for every day, week, month and year. It is an estimate from the length of the text, and PDF books are left out.
- Delete a session that was recorded by mistake.
- The time after which a page counts as forgotten follows your own speed: three times as long as you usually need, between half a minute and five minutes.

## [0.2.0] - 2026-12-22

A library that is really in order, PDF and plain text, and an easy way to move from FBReader.

### Library
- Group the books by author, series, genre, status or shelves of your own, as covers or as a list. A long list of authors has an alphabet at the side.
- Search by title, author and series, and choose the order of the books.
- Hold a finger on a book to open the page about it: the annotation, the genres, the file, its shelves and its status: planned, reading, finished or dropped.
- Correct a wrong title, author or series by hand. The file is not changed, and the corrections are a part of the backup.
- Delete a book with its file on the page of the book. Tomesmith asks for the permission to change the folder only when you delete something for the first time.
- Notice older versions of a book that was changed and copied to the phone again, and offer to delete them. The newest version takes over the shelves, the corrections and the place where you are reading.

### Formats
- PDF books. A page fits the screen, two fingers or a double tap enlarge it, and the dark page themes turn the brightness around but keep the colors of pictures.
- Plain text files (TXT). The encoding is found by itself, chapters are recognized by their headings, and a wrong encoding can be changed on the page of the book.

### Moving from FBReader
- Take over the progress from FBReader, in the settings. Books are recognized by the content of their files, and you see what would change first.

### Good to know
- This version changes the database. The older version 0.1.0 cannot be installed over it.

## [0.1.0] - 2026-12-22

The first version: a library and a reader for FB2 and EPUB books.

### Library
- Choose the folder with your books once. New, changed and deleted files are noticed by themselves, and nothing in the folder is ever changed.
- Open a book from a file manager or share it from another app; Tomesmith keeps its own copy.
- A moved or renamed book keeps its progress.

### Reading
- Pages turn with a tap on the edges or a swipe.
- Four fonts or a font file of your own, size, line spacing, margins, hyphenation, and four page themes: light, paper, grey and black.
- A table of contents, a slider through the book, and one tap back to where you were.
- Footnotes open over the page, and links inside a book work.
- Search in the book, with every found place marked on the page.
- Slide a finger along the left edge to change the brightness.

### Statistics and backup
- Reading time for today, for the week and for every book.
- An automatic backup once a day into a folder of your choice, and a way to restore it.
