package io.github.granuch.tomesmith.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class BookTextTest {
    /** Nothing here is as it is by default. */
    private val all = TextSettings(
        TextFont.PT_SANS, OwnFont("a.ttf", "A"), 21, 170, 32, 20, 100, 1, 2, justify = false, hyphens = false, PageTheme.PAPER, animation = false,
        scroll = true, volumeKeys = true, cropMargins = false, scrollPages = true, warmth = 3, rotation = PageRotation.UPRIGHT,
    )

    private val other = TextSettings(
        TextFont.LITERATA, OwnFont("a.ttf", "A"), 30, 120, 8, 50, 0, 4, 7, justify = true, hyphens = true, PageTheme.BLACK, animation = true,
        scroll = false, volumeKeys = false, cropMargins = true, scrollPages = false, warmth = 9, rotation = PageRotation.SIDEWAYS,
    )

    @Test fun withoutChangesABookLooksLikeAllOthers() {
        assertEquals(all, BookText().over(all))
        assertEquals(BookText(), BookText().changed(all, all))
    }

    @Test fun onlyWhatWasChangedStaysWithTheBook() {
        val own = BookText().changed(all, all.copy(size = 26))
        assertEquals(BookText(size = 26), own)
        // Later the margins change for all books, and this one goes with them.
        assertEquals(all.copy(size = 26, margin = 48), own.over(all.copy(size = 15, margin = 48)))
        val more = own.changed(own.over(all), own.over(all).copy(theme = PageTheme.GREY))
        assertEquals("What was set before stays set", BookText(size = 26, theme = PageTheme.GREY), more)
        assertEquals("Also when it is the same as for all others now", 26, more.over(all.copy(size = 26)).size)
    }

    @Test fun everySettingGoesToOneOfTheTwo() {
        val own = BookText().changed(all, other)
        val shared = BookText.shared(all, all, other)
        assertEquals(other, own.over(shared))
        // The sliding of pages, the keys and the light belong to the reader, not to the book.
        assertEquals(all.copy(animation = other.animation, volumeKeys = other.volumeKeys, warmth = other.warmth), shared)
    }

    @Test fun noChangeForgetsAnotherOne() {
        val own = BookText().changed(all, other)
        assertEquals(own, own.changed(other, other))
        assertEquals(own.copy(size = 12), own.changed(other, other.copy(size = 12)))
        assertEquals(own.copy(rotation = PageRotation.UPRIGHT), own.changed(other, other.copy(rotation = PageRotation.UPRIGHT)))
    }

    @Test fun aFontThatWasAddedIsThereForAllBooks() {
        val before = TextSettings()
        val after = before.copy(font = TextFont.OWN, ownFont = OwnFont("b.ttf", "B"))
        assertEquals(BookText(font = TextFont.OWN), BookText().changed(before, after))
        assertEquals(before.copy(ownFont = OwnFont("b.ttf", "B")), BookText.shared(before, before, after))
        // Without the file the book is still readable.
        assertEquals(TextFont.NOTO_SERIF, BookText(font = TextFont.OWN).over(before).font)
    }
}
