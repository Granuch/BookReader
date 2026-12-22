package io.github.granuch.tomesmith.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicFileTest {
    private fun info(fields: String) = ComicInfo.parse("<?xml version=\"1.0\"?><ComicInfo xmlns:xsd=\"x\">$fields</ComicInfo>".byteInputStream())

    @Test fun pagesAreSortedAsPeopleCount() {
        assertEquals(listOf("1.jpg", "2.jpg", "10.jpg", "11.jpg"), comicPages(listOf("10.jpg", "2.jpg", "11.jpg", "1.jpg")))
        assertEquals(listOf("p02.png", "p3.PNG", "P10.png"), comicPages(listOf("P10.png", "p3.PNG", "p02.png")))
        assertEquals("Volume 2 comes before volume 10", listOf("v2/c1/9.webp", "v2/c1/10.webp", "v2/c1x/1.webp", "v10/c1/1.webp"), comicPages(listOf("v10/c1/1.webp", "v2/c1x/1.webp", "v2/c1/10.webp", "v2/c1/9.webp")))
        assertEquals("The cover lies next to the folders", listOf("z.jpg", "a/1.jpg"), comicPages(listOf("a/1.jpg", "z.jpg")))
        assertEquals("Longer than any number", listOf("1", "2").map { "9".repeat(30) + "$it.jpg" }, comicPages(listOf("2", "1").map { "9".repeat(30) + "$it.jpg" }))
        assertEquals("Letters after a number", listOf("7.jpg", "7a.jpg", "8.jpg"), comicPages(listOf("8.jpg", "7a.jpg", "7.jpg")))
    }

    @Test fun theOrderHasNoContradictions() {
        val names = listOf("1", "01", "001", "1a", "a1", "a01", "a", "A", "", "1.5", "10", "x/1", "x/01", "x/y/1", "9".repeat(25))
        for (a in names) for (b in names) {
            assertEquals("$a, $b", Integer.signum(naturalPaths.compare(a, b)), -Integer.signum(naturalPaths.compare(b, a)))
            for (c in names) if (naturalPaths.compare(a, b) <= 0 && naturalPaths.compare(b, c) <= 0) assertTrue("$a, $b, $c", naturalPaths.compare(a, c) <= 0)
        }
    }

    @Test fun otherFilesAreNoPages() {
        val files = listOf("__MACOSX/._1.jpg", ".hidden/2.jpg", "a/.3.jpg", "a/Thumbs.db", "ComicInfo.xml", "read me.txt", "a/", "a/1.jpg", "jpg")
        assertEquals(listOf("a/1.jpg"), comicPages(files))
        assertTrue(isComic(files - "jpg"))
        assertFalse("A program has pictures as well", isComic(listOf("res/1.png", "res/2.png", "classes.dex")))
        assertFalse("A text with pictures", isComic(listOf("[Content_Types].xml", "_rels/.rels", "word/document.xml", "word/media/1.png", "word/_rels/document.xml.rels")))
        assertFalse(isComic(listOf("read me.txt")))
        assertFalse(isComic(emptyList()))
    }

    @Test fun everyFolderIsAChapter() {
        assertEquals(emptyList<Chapter>(), comicChapters(listOf("Name/1.jpg", "Name/2.jpg")))
        assertEquals(
            listOf(Chapter("Chapter 1", 1, 0), Chapter("Chapter 2", 3, 0)),
            comicChapters(listOf("cover.jpg", "Book/Chapter 1/1.jpg", "Book/Chapter 1/2.jpg", "Book/Chapter 2/1.jpg")),
        )
    }

    @Test fun theDescriptionIsRead() {
        val comic = info(
            "<Title>Дорога &amp; поле</Title><Series>Long  Road</Series><Number>1.5</Number><Volume>2</Volume><Writer>Anna Example, Пётр Пример</Writer>" +
                "<Summary>One.\nTwo.</Summary><Genre>Drama, Travel</Genre><LanguageISO>ru</LanguageISO><Manga>YesAndRightToLeft</Manga><Pages><Page Image=\"0\"/></Pages>",
        )
        val book = comic.metadata
        assertEquals("Дорога & поле", book.title)
        assertEquals(listOf(Author("Anna Example", "Example, Anna"), Author("Пётр Пример", "Пример, Пётр")), book.authors)
        assertEquals(SeriesRef("Long Road", 1.5), book.series)
        assertEquals(listOf("Drama", "Travel"), book.genres)
        assertEquals("ru" to "One.\nTwo.", book.language to book.annotation)
        assertEquals(ReadingDirection.RIGHT_TO_LEFT, comic.direction)
    }

    @Test fun whatIsNotSaidStaysUnknown() {
        val empty = info("<Title> </Title>")
        assertNull(empty.metadata.title)
        assertNull(empty.metadata.identifier)
        assertNull(empty.direction)
        assertNull("It only says where the comic comes from", info("<Manga>Yes</Manga>").direction)
        assertEquals(ReadingDirection.LEFT_TO_RIGHT, info("<Manga>No</Manga>").direction)
        assertNull(ComicInfo.parse("no description at all".byteInputStream()).metadata.title)
        assertEquals("Road 3", info("<Series>Road</Series><Number>3</Number>").metadata.title)
        assertEquals(SeriesRef("Road", 4.0), info("<Series>Road</Series><Volume>4</Volume>").metadata.series)
        assertEquals("The year is no number", SeriesRef("Road", null), info("<Series>Road</Series><Volume>2012</Volume>").metadata.series)
    }

    @Test fun comicsOfTwoSeriesAreNoVersionsOfEachOther() {
        fun id(series: String, number: Int, language: String = "en") = info("<Title>Volume $number</Title><Series>$series</Series><Number>$number</Number><LanguageISO>$language</LanguageISO>").metadata.identifier
        assertEquals(id("The Road", 1), id("the road", 1))
        assertNotEquals(id("The Road", 1), id("The River", 1))
        assertNotEquals(id("The Road", 1), id("The Road", 1, "ru"))
    }
}
