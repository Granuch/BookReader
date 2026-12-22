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
