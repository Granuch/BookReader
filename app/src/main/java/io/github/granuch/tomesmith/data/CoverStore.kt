package io.github.granuch.tomesmith.data

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.Size
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.min

/** Keeps small copies of the covers, so that the library never has to open the books. */
class CoverStore(private val directory: File) {
    /**
     * Returns the name of the saved picture, or null when the data is not a picture. When it is only [guessed]
     * to be a cover, it has to look like one: many books begin with a small ornament or a map.
     */
    fun save(hash: String, data: ByteArray, guessed: Boolean = false): String? {
        var original = Size(0, 0)
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data))) { decoder, info, _ ->
                original = info.size
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = min(1.0, WIDTH.toDouble() / info.size.width)
                decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
            }
        } catch (e: IOException) {
            return null
        }
        if (guessed && !looksLikeCover(original)) return null
        directory.mkdirs()
        val name = "$hash.webp"
        val temporary = File(directory, "$name.tmp")
        temporary.outputStream().use { bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 85, it) }
        if (!temporary.renameTo(File(directory, name))) throw IOException("Cannot save the cover")
        return name
    }

    private fun looksLikeCover(size: Size) = size.width >= 250 && size.height.toFloat() / size.width in 1.15f..2f

    fun file(name: String) = File(directory, name)

    private companion object {
        const val WIDTH = 480
    }
}
