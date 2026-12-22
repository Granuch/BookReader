package io.github.granuch.tomesmith.book

import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TxtParserTest {
    @get:Rule val folder = TemporaryFolder()

    private val russian = "Из N., уездного города Z-ой губернии, ранним июльским утром выехала и с громом покатила по почтовому тракту безрессорная, ошарпанная бричка."
    private val ukrainian = "Ще сонячні промені спали, досвітні вогні вже горять. Їжак і єнот пішли в ліс."

    private fun file(data: ByteArray) = folder.newFile().apply { writeBytes(data) }

    @Test fun findsTheEncoding() {
        for (encoding in listOf(TextEncoding.UTF_8, TextEncoding.WINDOWS_1251, TextEncoding.KOI8, TextEncoding.DOS, TextEncoding.UTF_16LE, TextEncoding.UTF_16BE)) {
            val data = russian.toByteArray(Charset.forName(encoding.charset))
            assertEquals(encoding, detectEncoding(data))
            assertEquals(russian, decode(data, encoding))
        }
        for (encoding in listOf(TextEncoding.UTF_8, TextEncoding.WINDOWS_1251, TextEncoding.KOI8)) {
            assertEquals(encoding, detectEncoding(ukrainian.toByteArray(Charset.forName(encoding.charset))))
        }
        // Capital letters only, as in a title page, are what KOI8 and windows-1251 confuse most easily.
        assertEquals(TextEncoding.WINDOWS_1251, detectEncoding(("СТЕПЬ. ИСТОРИЯ ОДНОЙ ПОЕЗДКИ\n$russian").toByteArray(charset("windows-1251"))))
        assertEquals(TextEncoding.WINDOWS_1252, detectEncoding("Le café était fermé, déjà à midi. It was a dark night.".toByteArray(charset("windows-1252"))))
        assertEquals(TextEncoding.UTF_8, detectEncoding("Plain English".toByteArray()))
    }

    @Test fun aMarkAtTheBeginningIsNotText() {
        val data = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Text".toByteArray()
        assertEquals("Text", decode(data, detectEncoding(data)))
    }

    @Test fun aLetterCutByTheSampleIsNoReasonToDoubt() {
        for (shift in 0..1) assertEquals(TextEncoding.UTF_8, detectEncoding(("a".repeat(shift) + "ж".repeat(200_000)).toByteArray()))
    }

    private fun shown(text: String) = textBlocks(text).map { if (it is TextBlock.Paragraph) it.text else it.toString() }

    @Test fun everyLineIsAParagraph() {
        assertEquals(listOf("One.", "Two.", "Three."), shown("One.\r\nTwo.\r\n\r\nThree.\r\n"))
        assertEquals(listOf("One.", "Gap", "Two."), shown("One.\n\n\n\nTwo.\n\n\n"))
    }

    @Test fun linesOfAFixedWidthAreJoined() {
        val line = "word ".repeat(13) + "end"
        assertEquals(listOf("$line $line short end.", "$line $line"), shown("   $line\n$line\nshort end.\n   $line\n$line\n"))
        assertEquals(listOf("$line $line", "$line last."), shown("$line\n$line\n\n$line\nlast.\n"))
        // Without any marks, only the short last line shows where a paragraph ends.
        assertEquals(listOf("$line $line the end.", "$line $line"), shown("$line\n$line\nthe end.\n$line\n$line\n"))
        assertEquals(listOf("$line $line", "— $line $line"), shown("$line\n$line\n— $line\n$line\n"))
    }

    @Test fun chaptersComeFromTheirHeadings() {
        val text = "Глава 1\n\nТекст.\n\nГлава вторая. Дорога\nТекст.\nЧасть людей ушла домой\n\nIV\n\nТекст.\nЭПИЛОГ\nКонец.\nChapter One: Rain\nEnd."
        val content = TxtParser().content(file(text.toByteArray()), null)
        assertEquals(listOf("Глава 1", "Глава вторая. Дорога", "IV", "ЭПИЛОГ", "Chapter One: Rain"), content.chapters.map { it.title })
        val whole = content.parts.joinToString("") { it.plainText() }
        content.parts.forEach { it.assertOffsets(whole) }
        assertEquals("IV", whole.substring(content.chapters[2].start).take(2))
    }

    @Test fun theChosenEncodingWins() {
        val data = file(russian.toByteArray(charset("KOI8-U")))
        assertEquals(russian.length, TxtParser().content(data, null).length)
        assertEquals(true, "Из N." in TxtParser().content(data, null).parts[0].html)
        assertEquals(false, "Из N." in TxtParser().content(data, TextEncoding.WINDOWS_1251).parts[0].html)
    }

    @Test fun anEmptyTextIsNotABook() {
        assertEquals(BookError.EMPTY, assertThrows(BookException::class.java) { TxtParser().metadata(file(" \n\n".toByteArray())) }.error)
    }
}
