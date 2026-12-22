package io.github.granuch.tomesmith.book

import java.io.File
import java.util.zip.ZipException
import java.util.zip.ZipFile

/**
 * Recognizes a book by its content. Other apps often hand over a file without a name or with a type
 * that only means "some file". Returns null when it is not a book that the app can read.
 */
fun detectFormat(file: File): BookFormat? {
    if (file.length() < 2) return null
    val start = file.inputStream().use { input ->
        val buffer = ByteArray(8 * 1024)
        buffer.copyOf(input.read(buffer).coerceAtLeast(0))
    }
    if (start.size > 1 && start[0] == 'P'.code.toByte() && start[1] == 'K'.code.toByte()) {
        return try {
            openZip(file).use { zip ->
                val names = zip.entries().asSequence().map { it.name.lowercase() }.toList()
                when {
                    names.any { it == "meta-inf/container.xml" || it.endsWith(".opf") } -> BookFormat.EPUB
                    names.any { it.endsWith(".fb2") } -> BookFormat.FB2
                    isComic(names) -> BookFormat.CBZ
                    else -> null
                }
            }
        } catch (e: ZipException) {
            null
        } catch (e: IllegalArgumentException) {
            // Older versions of Android answer this way to names in another encoding.
            null
        }
    }
    // The name of the root element is plain Latin in every encoding; UTF-16 only adds zeros.
    val text = String(start.filter { it != 0.toByte() }.toByteArray(), Charsets.ISO_8859_1)
    return when {
        // Some programs write a few bytes of their own before it.
        "%PDF-" in text.take(1024) -> BookFormat.PDF
        "<FictionBook" in text || ":FictionBook" in text -> BookFormat.FB2
        // Web pages and other marked files would show their marks.
        text.trimStart().removePrefix("\u00EF\u00BB\u00BF").startsWith('<') -> null
        file.length() >= MIN_TEXT_BYTES && isPlainText(start) -> BookFormat.TXT
        else -> null
    }
}

/**
 * Old programs write the names of files in the encoding of their computer. As UTF-8 such names cannot be read:
 * Java refuses the archive, and Android puts question marks into the names and then does not find the files.
 * Read as Latin the names are wrong but complete, and their numbers are right.
 */
internal fun openZip(file: File, onWrongNames: () -> Unit = {}): ZipFile {
    try {
        val zip = ZipFile(file)
        val readable = try {
            zip.entries().asSequence().none { '\uFFFD' in it.name }
        } catch (e: IllegalArgumentException) {
            // Android 13 notices it only here.
            false
        }
        if (readable) return zip
        zip.close()
    } catch (e: ZipException) {
        // It may also be no archive at all; then the next line says so.
    }
    return ZipFile(file, Charsets.ISO_8859_1).also { onWrongNames() }
}

/** A few words are a note or a log and not a book. */
internal const val MIN_TEXT_BYTES = 4 * 1024L

/** Pictures, programs and archives are full of control characters. */
private fun isPlainText(start: ByteArray): Boolean {
    val text = decode(start, detectEncoding(start))
    return text.count { it < ' ' && it !in "\n\r\t\u000C" || it == '\uFFFD' } <= text.length / 200
}
