package io.github.granuch.tomesmith.book

import java.io.File
import java.util.zip.ZipException
import java.util.zip.ZipFile

/**
 * Recognizes a book by its content. Other apps often hand over a file without a name or with a type
 * that only means "some file". Returns null when it is not a book that the app can read.
 */
fun detectFormat(file: File): BookFormat? {
    val start = file.inputStream().use { input ->
        val buffer = ByteArray(8 * 1024)
        buffer.copyOf(input.read(buffer).coerceAtLeast(0))
    }
    if (start.size > 1 && start[0] == 'P'.code.toByte() && start[1] == 'K'.code.toByte()) {
        return try {
            ZipFile(file).use { zip ->
                val names = zip.entries().asSequence().map { it.name.lowercase() }.toList()
                when {
                    names.any { it == "meta-inf/container.xml" || it.endsWith(".opf") } -> BookFormat.EPUB
                    names.any { it.endsWith(".fb2") } -> BookFormat.FB2
                    else -> null
                }
            }
        } catch (e: ZipException) {
            null
        }
    }
    // The name of the root element is plain Latin in every encoding; UTF-16 only adds zeros.
    val text = String(start.filter { it != 0.toByte() }.toByteArray(), Charsets.ISO_8859_1)
    return if ("<FictionBook" in text || ":FictionBook" in text) BookFormat.FB2 else null
}
