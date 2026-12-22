package io.github.granuch.tomesmith.book

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FormatDetectorTest {
    @get:Rule val folder = TemporaryFolder()

    private fun detect(data: ByteArray): BookFormat? = detectFormat(folder.newFile().apply { writeBytes(data) })

    private fun zip(vararg names: String) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> names.forEach { zip.putNextEntry(ZipEntry(it)); zip.write(1); zip.closeEntry() } }
    }.toByteArray()

    @Test fun findsFb2InEveryEncoding() {
        val text = "<?xml version=\"1.0\"?>\n<!-- Комментарий -->\n<FictionBook xmlns=\"x\">"
        for (name in listOf("UTF-8", "windows-1251", "UTF-16", "UTF-16LE")) assertEquals(name, BookFormat.FB2, detect(text.toByteArray(charset(name))))
        assertEquals(BookFormat.FB2, detect("<fb:FictionBook>".toByteArray()))
    }

    @Test fun looksIntoArchives() {
        assertEquals(BookFormat.EPUB, detect(zip("mimetype", "META-INF/container.xml", "OPS/a.xhtml")))
        assertEquals(BookFormat.EPUB, detect(zip("content.opf")))
        assertEquals(BookFormat.FB2, detect(zip("Книга.FB2")))
        assertNull(detect(zip("photo.jpg")))
    }

    @Test fun refusesOtherFiles() {
        assertNull(detect(ByteArray(0)))
        assertNull(detect("P".toByteArray()))
        assertNull(detect("PK but not an archive".toByteArray()))
        assertNull(detect("<html><body>FictionBook</body></html>".toByteArray()))
    }
}
