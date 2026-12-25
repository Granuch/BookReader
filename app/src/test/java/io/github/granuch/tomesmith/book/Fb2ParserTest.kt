package io.github.granuch.tomesmith.book

import java.io.File
import java.nio.charset.Charset
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.kxml2.io.KXmlParser

class Fb2ParserTest {
    @get:Rule val folder = TemporaryFolder()

    private val parser = Fb2Parser { KXmlParser() }
    private val picture = byteArrayOf(1, 2, 3, 4)

    private fun book(body: String, encoding: String = "utf-8", description: String = DESCRIPTION) = """
        <?xml version="1.0" encoding="$encoding"?>
        <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" xmlns:l="http://www.w3.org/1999/xlink">
        <description><title-info>$description</title-info></description>
        $body
        <binary id="cover.jpg" content-type="image/jpeg">${Base64.getEncoder().encodeToString(picture)}</binary>
        </FictionBook>
    """.trimIndent()

    private fun file(text: String, charset: Charset = Charsets.UTF_8): File =
        folder.newFile().apply { writeBytes(text.toByteArray(charset)) }

    private fun content(body: String) = parser.content(file(book(body))) { _, _ -> }

    @Test fun readsMetadata() {
        val data = parser.metadata(file(book("<body><section><p>Text</p></section></body>")))
        assertEquals("Степь", data.title)
        assertEquals(listOf(Author("Антон Павлович Чехов", "Чехов, Антон Павлович")), data.authors)
        assertEquals(SeriesRef("Повести", 2.0), data.series)
        assertEquals(listOf("prose_classic"), data.genres)
        assertEquals("ru", data.language)
        assertEquals("История одной поездки.", data.annotation)
        assertArrayEquals(picture, data.cover)
    }

    @Test fun thePictureBeforeTheTextMayBeTheCover() {
        val data = Base64.getEncoder().encodeToString(picture)
        fun cover(body: String) = parser.metadata(file("<FictionBook xmlns:l=\"http://www.w3.org/1999/xlink\"><description><title-info><book-title>T</book-title></title-info></description><body>$body</body><binary id=\"p\">$data</binary></FictionBook>"))
            .let { (it.cover != null) to it.coverGuessed }
        assertEquals(true to true, cover("<image l:href=\"#p\"/><section><p>Text</p></section>"))
        assertEquals("A picture of the story", false to false, cover("<section><p>${"word ".repeat(400)}</p><image l:href=\"#p\"/></section>"))
    }

    @Test fun findsTheNumberOfTheDocument() {
        val info = "<document-info><author><nickname>me</nickname><id>author</id></author><id>ABC-1</id><version>2</version></document-info>"
        val data = parser.metadata(file(book("<section><p>A</p></section>", description = "<book-title>T</book-title></title-info>$info<title-info>")))
        assertEquals("T" to "abc-1", data.title to data.identifier)
    }

    @Test fun readsOldRussianEncoding() {
        val data = parser.metadata(file(book("<body><section><p>Текст</p></section></body>", "windows-1251"), Charset.forName("windows-1251")))
        assertEquals("Степь", data.title)
    }

    @Test fun readsZippedBook() {
        val zip = folder.newFile("book.fb2.zip")
        ZipOutputStream(zip.outputStream()).use {
            it.putNextEntry(ZipEntry("readme.txt")); it.write(byteArrayOf(65)); it.closeEntry()
            it.putNextEntry(ZipEntry("book.fb2")); it.write(book("<body><section><p>Text</p></section></body>").toByteArray()); it.closeEntry()
        }
        assertEquals("Степь", parser.metadata(zip).title)
    }

    @Test fun repairsInvalidXml() {
        val text = book("<body><section><title><p>One</p></title><p>Fish &nbsp;& chips<p>Second</p></section></body>")
        val content = parser.content(file(text)) { _, _ -> }
        assertTrue(content.parts.single().html.contains("&amp; chips"))
        assertEquals("One", content.chapters.single().title)
    }

    @Test fun rejectsOtherFiles() {
        val error = assertThrows(BookException::class.java) { parser.metadata(file("<html><body>Hello</body></html>")) }
        assertEquals(BookError.DAMAGED, error.error)
    }

    @Test fun missingMetadataIsNull() {
        val data = parser.metadata(file(book("<body><section><p>Text</p></section></body>", description = "<genre>sf</genre>")))
        assertNull(data.title)
        assertTrue(data.authors.isEmpty())
        assertNull(data.series)
        assertNull(data.cover)
    }

    @Test fun offsetsMatchTheText() {
        val content = content("<body><section><title><p>One</p></title><p>First  line\n here.</p><p>Second &lt;b&gt;</p></section><section><title><p>Two</p></title><p>Third</p></section></body>")
        // Short sections share a web page, but each begins on a new screen.
        assertEquals(1, content.parts.single().html.split("<div class=\"break\"></div><h2").size - 1)
        val text = content.parts.joinToString("") { it.plainText() }
        assertEquals("OneFirst line here.Second <b>TwoThird", text)
        assertEquals(text.length, content.length)
        content.parts.forEach { it.assertOffsets(text) }
        assertEquals(listOf(Chapter("One", 0, 0), Chapter("Two", 29, 0)), content.chapters)
    }

    /** Bookmarks and quotes are kept as numbers of characters. When this changes, those that the user has already made move. */
    @Test fun aTableIsCountedAsItAlwaysWas() {
        val content = content(
            "<body><section><p>Before</p><table><tr><th>Name</th><th>Age</th></tr><tr><td>Anna <strong>B.</strong></td><td>7</td></tr><tr><td/><td>last</td></tr></table>" +
                "<p id=\"p\">After</p><p><a l:href=\"#p\">link</a></p></section></body>",
        )
        val text = content.parts.single().plainText()
        assertEquals("BeforeName AgeAnna B. 7lastAfterlink", text)
        assertEquals(text.length, content.length)
        assertEquals(mapOf("p" to 27), content.places)
        content.parts.single().assertOffsets(text)
    }

    @Test fun nestedSectionsBecomeNestedChapters() {
        val content = content("<body><section><title><p>Part</p></title><section><title><p>Chapter</p><p>First</p></title><p>Text</p></section></section></body>")
        assertEquals(listOf("Part" to 0, "Chapter. First" to 1), content.chapters.map { it.title to it.depth })
    }

    @Test fun collectsNotes() {
        val content = content(
            "<body><section><p>Word<a l:href=\"#n1\" type=\"note\">[1]</a> end</p></section></body>" +
                "<body name=\"notes\"><section id=\"n1\"><title><p>1</p></title><p>Meaning.</p></section></body>",
        )
        assertEquals(mapOf("n1" to "Meaning."), content.notes)
        assertTrue(content.parts.single().html.contains("<a class=\"note\" data-t=\"n1\">[1]</a>"))
        assertEquals("Word[1] end", content.parts.single().plainText())
        // The notes of an FB2 are not a part of the text.
        assertEquals(emptyMap<String, Int>(), content.places)
    }

    @Test fun linksLeadToPlacesInTheText() {
        val content = content(
            "<body><section><p>See <a l:href=\"#two\">chapter two</a>, <a l:href=\"#p\">this</a>, <a l:href=\"#gone\">lost</a> and <a l:href=\"https://a.b\">web</a></p></section>" +
                "<section id=\"two\"><title><p>Two</p></title><p>Text</p><p id=\"p\">Here</p></section></body>",
        )
        val text = content.parts.single().plainText()
        assertEquals(mapOf("two" to text.indexOf("Two"), "p" to text.indexOf("Here")), content.places)
        val html = content.parts.single().html
        assertTrue(html.contains("<a data-t=\"two\">chapter two</a>"))
        assertTrue(html.contains("<a>lost</a>"))
        assertFalse(html.contains("a.b"))
    }

    @Test fun passesPicturesOn() {
        val images = HashMap<String, ByteArray>()
        val content = parser.content(file(book("<body><section><image l:href=\"#cover.jpg\"/><p>Text</p></section></body>"))) { id, data -> images[id] = data }
        assertArrayEquals(picture, images["cover.jpg"])
        assertTrue(content.parts.single().html.contains("<img src=\"/image?id=cover.jpg\" decoding=\"sync\">"))
    }

    @Test fun separatorsAreOnlyWrittenBetweenContent() {
        val html = content("<body><section><empty-line/><p>One</p><empty-line/><empty-line/><p>Two</p><empty-line/></section><section><empty-line/><p>Three</p><empty-line/></section></body>").parts.single().html
        assertEquals("<div class=\"gap\"></div><p data-o=\"0\">One</p><div class=\"gap\"></div><p data-o=\"3\">Two</p><div class=\"break\"></div><p data-o=\"6\">Three</p>", html)
    }

    @Test fun aBookWithOnlyPicturesHasNoText() {
        val error = assertThrows(BookException::class.java) { content("<body><section><image l:href=\"#cover.jpg\"/></section></body>") }
        assertEquals(BookError.EMPTY, error.error)
    }

    @Test fun neverLetsMarkupThrough() {
        val html = content("<body><section><p>&lt;script&gt;alert(1)&lt;/script&gt;</p><script>alert(2)</script><p onclick=\"x()\">Text</p></section></body>").parts.single().html
        assertFalse(html.contains("<script"))
        assertFalse(html.contains("onclick"))
    }

    @Test fun splitsLongChapters() {
        val content = content("<body><section><title><p>Long</p></title>" + "<p>${"word ".repeat(200)}</p>".repeat(200) + "</section></body>")
        assertTrue(content.parts.size > 3)
        assertTrue(content.parts.all { it.length <= 41_000 })
        assertEquals(1, content.chapters.size)
        assertEquals(content.parts.map { it.start + it.length }.dropLast(1), content.parts.map { it.start }.drop(1))
    }

    @Test fun emptyBookIsAnError() {
        assertEquals(BookError.EMPTY, assertThrows(BookException::class.java) { content("<body><section><empty-line/></section></body>") }.error)
    }

    private companion object {
        const val DESCRIPTION = "<genre>prose_classic</genre><author><first-name>Антон</first-name><middle-name>Павлович</middle-name><last-name>Чехов</last-name></author>" +
            "<book-title>Степь</book-title><annotation><p>История одной поездки.</p></annotation><coverpage><image l:href=\"#cover.jpg\"/></coverpage><lang>ru</lang>" +
            "<translator><last-name>Nobody</last-name></translator><sequence name=\"Повести\" number=\"2\"/>"
    }
}
