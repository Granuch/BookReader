package io.github.granuch.tomesmith.book

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EpubParserTest {
    @get:Rule val folder = TemporaryFolder()

    private val parser = EpubParser()

    private fun epub(vararg files: Pair<String, String>): File = folder.newFile().also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            files.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
        }
    }

    private val container = "META-INF/container.xml" to
        """<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/book.opf"/></rootfiles></container>"""

    private fun opf(metadata: String = METADATA, manifest: String = "", spine: String = "<spine toc=\"ncx\">") = "OEBPS/book.opf" to
        """<package xmlns="http://www.idpf.org/2007/opf"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:opf="http://www.idpf.org/2007/opf">$metadata</metadata>
        <manifest><item id="a" href="text/a%20one.xhtml" media-type="application/xhtml+xml"/><item id="b" href="text/b.xhtml" media-type="application/xhtml+xml"/>
        <item id="pic" href="img/c.jpg" media-type="image/jpeg"/>$manifest</manifest>$spine<itemref idref="a"/><itemref idref="b"/></spine></package>"""

    private val one = "OEBPS/text/a one.xhtml" to
        "<html><head><title>x</title><style>p{color:red}</style></head><body><h1>One</h1><p>Hello <i>there</i>&nbsp;you.</p><p><img src=\"../img/c.jpg\"/></p><script>bad()</script></body></html>"
    private val two = "OEBPS/text/b.xhtml" to
        "<html><body><div><h2>Two</h2><div>Loose text<p>Inner</p></div></div><h3 id=\"s2\">Deep</h3><ul><li>Item</li></ul></body></html>"
    private val picture = "OEBPS/img/c.jpg" to "jpeg"

    @Test fun readsMetadata() {
        val data = parser.metadata(epub(container, opf(), one, two, picture))
        assertEquals("The Steppe", data.title)
        assertEquals(listOf(Author("Anton Chekhov", "Chekhov, Anton"), Author("Second Person", "Person, Second")), data.authors)
        assertEquals(SeriesRef("Tales", 3.5), data.series)
        assertEquals("en", data.language)
        assertEquals("A journey.", data.annotation)
        assertArrayEquals("jpeg".toByteArray(), data.cover)
    }

    @Test fun findsTheNumberThatVersionsShare() {
        fun number(metadata: String, marked: String = "") =
            parser.metadata(epub(container, opf(metadata = "<dc:title>A</dc:title>$metadata").let { (name, text) -> name to text.replace("<package ", "<package $marked ") }, one, two, picture)).identifier
        assertEquals("b9fd-48", number("<dc:identifier id=\"isbn\">978</dc:identifier><dc:identifier id=\"main\"> urn:uuid:B9FD-48 </dc:identifier>", "unique-identifier=\"main\""))
        assertEquals("978", number("<dc:identifier id=\"isbn\">978</dc:identifier>"))
        assertEquals(null, number(""))
        assertEquals(null, number("<dc:identifier> </dc:identifier>"))
    }

    @Test fun aCoverThatNobodyHasMarkedIsFound() {
        val story = "word ".repeat(400)
        fun cover(first: String, second: String = "<p>$story</p>", guide: String = ""): Pair<String?, Boolean> {
            val description = opf(metadata = "<dc:title>A</dc:title>").let { (name, text) -> name to text.replace("</package>", "$guide</package>") }
            val data = parser.metadata(epub(container, description, "OEBPS/text/a one.xhtml" to "<html><body>$first</body></html>", "OEBPS/text/b.xhtml" to "<html><body>$second</body></html>", picture))
            return data.cover?.decodeToString() to data.coverGuessed
        }
        assertEquals("jpeg" to true, cover("<img src=\"../img/c.jpg\"/>"))
        assertEquals("jpeg" to true, cover("<svg xmlns:xlink=\"http://www.w3.org/1999/xlink\"><image xlink:href=\"../img/c.jpg\"/></svg>"))
        assertEquals("After a title page", "jpeg" to true, cover("<h1>A</h1>", "<img src=\"../img/c.jpg\"/><p>$story</p>"))
        assertEquals("A picture of the story", null to true, cover("<p>$story</p>", "<img src=\"../img/c.jpg\"/>"))
        assertEquals("jpeg" to true, cover("<p>$story</p>", "<img src=\"../img/c.jpg\"/>", "<guide><reference type=\"cover\" href=\"text/b.xhtml\"/></guide>"))
    }

    @Test fun readsTextAndOldContents() {
        val ncx = "OEBPS/toc.ncx" to
            """<ncx><navMap><navPoint><navLabel><text>First</text></navLabel><content src="text/a%20one.xhtml"/></navPoint>
            <navPoint><navLabel><text>Second</text></navLabel><content src="text/b.xhtml"/><navPoint><navLabel><text>Sub</text></navLabel><content src="text/b.xhtml#s2"/></navPoint></navPoint></navMap></ncx>"""
        val content = parser.content(epub(container, opf(manifest = "<item id=\"ncx\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>"), ncx, one, two, picture))
        val text = content.parts.joinToString("") { it.plainText() }
        assertEquals("OneHello there\u00A0you.\uFFFCTwoLoose textInnerDeepItem", text)
        content.parts.forEach { it.assertOffsets(text) }
        assertEquals(listOf(Chapter("First", 0, 0), Chapter("Second", 20, 0), Chapter("Sub", 38, 1)), content.chapters)
        assertTrue(content.parts[0].html.contains("/image?id=OEBPS%2Fimg%2Fc.jpg"))
        assertFalse(content.parts[0].html.contains("bad()"))
    }

    @Test fun aChapterInTheMiddleOfAFileBeginsANewPage() {
        val long = "word ".repeat(50).trim()
        val file = "OEBPS/text/a one.xhtml" to
            "<html><body><p>Part one</p><h1>One</h1><p>$long</p><h2></h2><h2>1.1</h2><h2>Number Twelve</h2><p>Short.</p><h2>1.2</h2><p>$long</p><h3>Deep</h3><p>End</p></body></html>"
        val content = parser.content(epub(container, opf(), file, two, picture))
        val text = content.parts.joinToString("") { it.plainText() }
        content.parts.forEach { it.assertOffsets(text) }
        val before = content.parts.first().html.split("<div class=\"break\"></div>").map { it.replace(Regex("<[^>]*>"), "|").replace(Regex("\\|+"), "|") }
        // A title after a few words stays, and so do the smaller ones. The last page is the next file.
        assertEquals(listOf("|Part one|One|$long|", "|1.1|Number Twelve|Short.|1.2|$long|Deep|End|", "|Two|Loose text|Inner|Deep|Item|"), before)
    }

    @Test fun readsNewContents() {
        val nav = "OEBPS/nav.xhtml" to
            """<html xmlns:epub="http://www.idpf.org/2007/ops"><body><nav epub:type="landmarks"><ol><li><a href="text/b.xhtml">Wrong</a></li></ol></nav>
            <nav epub:type="toc"><ol><li><a href="text/a%20one.xhtml">First</a><ol><li><a href="text/b.xhtml">Nested</a></li></ol></li></ol></nav></body></html>"""
        val content = parser.content(epub(container, opf(manifest = "<item id=\"nav\" href=\"nav.xhtml\" properties=\"nav\" media-type=\"application/xhtml+xml\"/>"), nav, one, two))
        assertEquals(listOf("First" to 0, "Nested" to 1), content.chapters.map { it.title to it.depth })
    }

    @Test fun aChapterWithALostMarkLeadsToItsFile() {
        val ncx = "OEBPS/toc.ncx" to
            """<ncx><navMap><navPoint><navLabel><text>Lost</text></navLabel><content src="text/b.xhtml#nowhere"/></navPoint>
            <navPoint><navLabel><text>Old</text></navLabel><content src="text/b.xhtml#old"/></navPoint></navMap></ncx>"""
        val second = "OEBPS/text/b.xhtml" to "<html><body><p>Before</p><p><a name=\"old\"></a>After</p></body></html>"
        val content = parser.content(epub(container, opf(manifest = "<item id=\"ncx\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>"), ncx, one, second, picture))
        assertEquals(listOf(Chapter("Lost", 20, 0), Chapter("Old", 26, 0)), content.chapters)
    }

    private fun linked(first: String, second: String) =
        parser.content(epub(container, opf(), "OEBPS/text/a one.xhtml" to "<html><body>$first</body></html>", "OEBPS/text/b.xhtml" to "<html><body>$second</body></html>"))

    /** Bookmarks and quotes are kept as numbers of characters. When this changes, those that the user has already made move. */
    @Test fun aTableIsCountedAsItAlwaysWas() {
        val content = linked(
            "<p>Before</p><table><thead><tr><th>Name</th> <th>Age</th></tr></thead><tbody><tr><td>no</td><td>space</td></tr>\n<tr><td><p>One</p><p>Two</p></td><td>loose</td></tr></tbody></table><p id=\"p\">After</p>",
            "<p><a href=\"a%20one.xhtml#p\">link</a></p>",
        )
        val text = content.parts.single().plainText()
        assertEquals("BeforeName AgenospaceOneTwolooseAfterlink", text)
        assertEquals(text.length, content.length)
        assertEquals(32, content.places["OEBPS/text/a one.xhtml#p"])
        content.parts.single().assertOffsets(text)
    }

    @Test fun findsFootnotesInAnotherFile() {
        val content = linked(
            "<p id=\"r1\">Word<sup><a href=\"b.xhtml#n1\">1</a></sup> and <a id=\"r2\" href=\"b.xhtml#n2\">[2]</a> end</p>",
            "<h2>Notes</h2><p id=\"n1\"><a href=\"a%20one.xhtml#r1\">1</a>. First <i>note</i>.</p><div id=\"n2\"><p><a href=\"a%20one.xhtml#r2\">[2]</a> Second</p><p>goes on. <a href=\"a%20one.xhtml#r2\">↩</a></p></div>",
        )
        assertEquals(mapOf("OEBPS/text/b.xhtml#n1" to "First note.", "OEBPS/text/b.xhtml#n2" to "Second\ngoes on."), content.notes)
        val text = content.parts.single().plainText()
        // The way back from a footnote is a link, not another footnote.
        assertEquals(0, content.places["OEBPS/text/a one.xhtml#r1"])
        assertEquals(text.indexOf("[2] end"), content.places["OEBPS/text/a one.xhtml#r2"])
        assertEquals(text.indexOf("1. First"), content.places["OEBPS/text/b.xhtml#n1"])
        val html = content.parts.single().html
        // Already raised by the book itself.
        assertTrue(html.contains("<sup><a data-t=\"OEBPS/text/b.xhtml#n1\">1</a></sup>"))
        assertTrue(html.contains("<a class=\"note\" data-t=\"OEBPS/text/b.xhtml#n2\">[2]</a>"))
        content.parts.single().assertOffsets(text)
    }

    @Test fun findsMarkedFootnotesAndTextBelowTheNumber() {
        val content = linked(
            "<p>One<a epub:type=\"noteref\" href=\"#x\">see note</a>, two<a href=\"#y\">*</a>, three<a href=\"#z\">3</a></p>" +
                "<aside id=\"x\" epub:type=\"footnote\"><h4>Title</h4><p>Marked.</p></aside><p id=\"y\">*</p><p>Below.</p><p><a id=\"z\"></a>3) Inside.</p>",
            "<p>Text</p>",
        )
        val file = "OEBPS/text/a one.xhtml"
        assertEquals(mapOf("$file#x" to "Title\nMarked.", "$file#y" to "Below.", "$file#z" to "3) Inside."), content.notes)
    }

    @Test fun aNumberThatLeadsToAChapterIsALink() {
        val content = linked("<p>Chapters: <a href=\"b.xhtml#c\">1</a>, <a href=\"b.xhtml\">2</a>, <a href=\"gone.xhtml#c\">3</a></p>", "<div id=\"c\"><h2>Two</h2><p>Text</p></div>")
        assertEquals(emptyMap<String, String>(), content.notes)
        assertEquals(mapOf("OEBPS/text/b.xhtml#c" to 17, "OEBPS/text/b.xhtml" to 17), content.places)
        assertFalse(content.parts.single().html.contains("gone.xhtml"))
    }

    @Test fun usesHeadingsWithoutContents() {
        assertEquals(listOf("One", "Two"), parser.content(epub(container, opf(), one, two)).chapters.map { it.title })
    }

    @Test fun picturesAreReadFromTheArchive() {
        EpubImages(epub(container, opf(), one, two, picture)).use { assertArrayEquals("jpeg".toByteArray(), it.read("OEBPS/img/c.jpg")) }
    }

    @Test fun recognizesCopyProtection() {
        val lock = { algorithm: String -> "META-INF/encryption.xml" to "<encryption><EncryptedData><EncryptionMethod Algorithm=\"$algorithm\"/></EncryptedData></encryption>" }
        val error = assertThrows(BookException::class.java) { parser.metadata(epub(container, opf(), one, two, lock("http://www.w3.org/2001/04/xmlenc#aes128-cbc"))) }
        assertEquals(BookError.PROTECTED, error.error)
        assertEquals("The Steppe", parser.metadata(epub(container, opf(), one, two, lock("http://www.idpf.org/2008/embedding"), picture)).title)
    }

    @Test fun rejectsOtherFiles() {
        val text = folder.newFile().apply { writeText("not a zip") }
        assertEquals(BookError.DAMAGED, assertThrows(BookException::class.java) { parser.metadata(text) }.error)
        assertEquals(BookError.DAMAGED, assertThrows(BookException::class.java) { parser.metadata(epub("a.txt" to "x")) }.error)
    }

    private companion object {
        const val METADATA = """<dc:title>The Steppe</dc:title><dc:creator opf:file-as="Chekhov, Anton">Anton Chekhov</dc:creator><dc:creator>Second Person</dc:creator>
            <dc:language>en</dc:language><dc:description>&lt;p&gt;A journey.&lt;/p&gt;</dc:description><meta name="cover" content="pic"/>
            <meta name="calibre:series" content="Tales"/><meta name="calibre:series_index" content="3.5"/>"""
    }
}
