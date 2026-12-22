package io.github.granuch.tomesmith.data

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.Size
import java.io.ByteArrayOutputStream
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
        val small = shrink(data, guessed) ?: return null
        return "$hash.webp".also { write(it, small) }
    }

    /** Makes the small copy of a picture that the user has chosen, or returns null when it is none. */
    fun shrink(data: ByteArray): ByteArray? = shrink(data, guessed = false)

    private fun shrink(data: ByteArray, guessed: Boolean): ByteArray? {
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
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 85, it) }.toByteArray()
    }

    /** Puts a small copy in its place. */
    fun write(name: String, small: ByteArray) {
        directory.mkdirs()
        val temporary = File(directory, "$name.tmp")
        temporary.writeBytes(small)
        if (!temporary.renameTo(File(directory, name))) throw IOException("Cannot save the cover")
    }

    private fun looksLikeCover(size: Size) = size.width >= 250 && size.height.toFloat() / size.width in 1.15f..2f

    fun file(name: String) = File(directory, name)

    private companion object {
        const val WIDTH = 480
    }
}
