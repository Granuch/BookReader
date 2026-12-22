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
        assertEquals("Only pictures", BookFormat.CBZ, detect(zip("Том 1/", "Том 1/01.JPG", "ComicInfo.xml")))
        assertNull("Pictures of a program", detect(zip("res/icon.png", "classes.dex")))
        assertNull(detect(zip("read me.txt")))
    }

    @Test fun namesInAnOldEncodingAreNoReasonToRefuseAnArchive() {
        val archive = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out, charset("IBM866")).use { zip -> listOf("Глава 1/1.jpg", "Глава 1/2.jpg").forEach { zip.putNextEntry(ZipEntry(it)); zip.write(1); zip.closeEntry() } }
        }.toByteArray()
        assertEquals(BookFormat.CBZ, detect(archive))
    }

    @Test fun findsPdfAlsoAfterAFewStrangeBytes() {
        assertEquals(BookFormat.PDF, detect("%PDF-1.7\n".toByteArray()))
        assertEquals(BookFormat.PDF, detect("\u0001\u0002 mail header\n%PDF-1.4\n".toByteArray()))
    }

    @Test fun findsPlainTextInEveryEncoding() {
        val text = "Из города выехала бричка.\r\n".repeat(300)
        for (name in listOf("UTF-8", "windows-1251", "KOI8-R", "IBM866", "UTF-16", "UTF-16LE")) assertEquals(name, BookFormat.TXT, detect(text.toByteArray(charset(name))))
        assertNull("A note", detect("Buy milk".toByteArray()))
        assertNull("A web page", detect(("<!DOCTYPE html>" + "<p>text</p>".repeat(1000)).toByteArray()))
        assertNull("A picture", detect(ByteArray(10_000) { (it * 31 % 251).toByte() }))
    }

    @Test fun refusesOtherFiles() {
        assertNull(detect(ByteArray(0)))
        assertNull(detect("P".toByteArray()))
        assertNull(detect("PK but not an archive".toByteArray()))
        assertNull(detect("<html><body>FictionBook</body></html>".toByteArray()))
    }
}
