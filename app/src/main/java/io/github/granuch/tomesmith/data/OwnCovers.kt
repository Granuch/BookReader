package io.github.granuch.tomesmith.data

import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Covers that the user has chosen. They go before the one in the book. */
class OwnCovers(private val library: LibraryDao, private val covers: CoverStore) {
    /** Returns false when [picture] is not a picture. Throws [IOException] when it cannot be stored. */
    suspend fun set(bookId: Long, picture: ByteArray): Boolean = withContext(Dispatchers.IO) {
        val small = covers.shrink(picture) ?: return@withContext false
        // Another picture has another name, otherwise the library would go on showing the old one.
        val name = "own-" + MessageDigest.getInstance("SHA-256").digest(small).take(16).joinToString("") { "%02x".format(it) } + ".webp"
        covers.write(name, small)
        library.saveOwnCover(OwnCoverEntity(bookId, name, small))
        true
    }

    /** Back to the cover in the book. */
    suspend fun remove(bookId: Long) = library.removeOwnCover(bookId)

    /** After a restore the pictures are in the database, but their files are not there. */
    suspend fun tidy() = withContext(Dispatchers.IO) {
        for (cover in library.ownCovers()) if (!covers.file(cover.coverFile).exists()) library.ownPicture(cover.id)?.let { covers.write(cover.coverFile, it) }
    }
}
