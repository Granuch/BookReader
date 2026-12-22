package io.github.granuch.tomesmith.reader

import android.content.ContentResolver
import android.content.res.AssetManager
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import io.github.granuch.tomesmith.settings.OwnFont
import io.github.granuch.tomesmith.settings.TextFont
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class NotAFontException : IOException("Not a font")

/** The fonts for the text of books: the built-in ones and one file of the user's own. */
class FontStore(private val assets: AssetManager, private val resolver: ContentResolver, private val directory: File) {
    /** Opens a font for the page engine, or returns null when there is no such font. */
    fun open(name: String): InputStream? = when {
        TextFont.entries.any { name in listOf(it.regular, it.bold, it.italic, it.boldItalic) } -> assets.open("fonts/$name")
        else -> ownFile(name)?.inputStream()
    }

    /** The name comes from a web address, so it must not lead out of the folder. */
    fun ownFile(name: String): File? = File(directory, name).takeIf { '/' !in name && name.startsWith(OWN) && it.isFile }

    /** Copies the font. The previous own font is deleted by [clean] when nothing shows it any more. */
    suspend fun add(uri: Uri): OwnFont = withContext(Dispatchers.IO) {
        directory.mkdirs()
        // A new name every time tells the open book that the font is a different one.
        val target = File(directory, "$OWN${System.currentTimeMillis()}.ttf")
        try {
            val input = try {
                resolver.openInputStream(uri)
            } catch (e: RuntimeException) {
                throw IOException("Cannot open the font", e)
            } ?: throw IOException("Cannot open the font")
            input.use { from ->
                target.outputStream().use { to ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0
                    while (true) {
                        val count = from.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_BYTES) throw NotAFontException()
                        to.write(buffer, 0, count)
                    }
                }
            }
            if (!isFont(target)) throw NotAFontException()
            OwnFont(target.name, title(uri))
        } catch (e: IOException) {
            target.delete()
            throw e
        }
    }

    suspend fun clean(current: OwnFont?) = withContext(Dispatchers.IO) {
        directory.listFiles()?.filter { it.name != current?.file }?.forEach { it.delete() }
    }

    /** Android answers with null or with an exception, depending on what is wrong with the file. */
    private fun isFont(file: File): Boolean = try {
        Typeface.Builder(file).build() != null
    } catch (e: RuntimeException) {
        false
    }

    private fun title(uri: Uri): String {
        val name = try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (e: RuntimeException) {
            null
        }
        return name?.substringBeforeLast('.')?.ifBlank { null } ?: "Font"
    }

    private companion object {
        const val OWN = "own-"
        const val MAX_BYTES = 40 * 1024 * 1024
    }
}
