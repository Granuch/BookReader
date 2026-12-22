package io.github.granuch.tomesmith.library

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_BYTES = 40 * 1024 * 1024

/** A picture that the user has picked, or null when it cannot be read or is far too large for a cover. */
suspend fun readPicture(resolver: ContentResolver, picture: Uri): ByteArray? = withContext(Dispatchers.IO) {
    try {
        resolver.openInputStream(picture)?.use { it.readNBytes(MAX_BYTES + 1) }?.takeIf { it.size <= MAX_BYTES }
    } catch (e: IOException) {
        Log.w("PictureReader", "The picture cannot be read", e)
        null
    } catch (e: SecurityException) {
        Log.w("PictureReader", "The picture may not be read", e)
        null
    }
}
