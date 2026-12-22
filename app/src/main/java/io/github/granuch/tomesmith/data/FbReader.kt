package io.github.granuch.tomesmith.data

import android.content.ContentResolver
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.RemoteException
import java.io.IOException

/** How far another reader is in a book. [sha1] identifies the file; [read] of [total] are parts of any size. */
data class ForeignProgress(val sha1: String, val read: Long, val total: Long, val openedAt: Long)

/** Asks one question by its name and returns the first column of the answer. Throws [IOException] when there is none. */
fun interface FbReaderQuery {
    fun ask(name: String, argument: String): List<String?>
}

/**
 * Reads the progress that FBReader has saved. FBReader offers its library to other apps, but it would
 * also accept changes there, so only the questions below may ever be asked.
 */
class FbReader(private val query: FbReaderQuery) {
    /** Every book that was opened at least once and has a place. */
    fun progress(): List<ForeignProgress> = query.ask("list_books_recently_opened", "10000").filterNotNull().mapNotNull(::read)

    private fun read(book: String): ForeignProgress? {
        val (read, total) = progressOf(book) ?: return null
        val id = ID.find(book)?.groupValues?.get(1) ?: return null
        val hash = query.ask("list_hashes_for_book", book).firstOrNull()?.lowercase() ?: return null
        val time = query.ask("latest_open_timestamp", id).firstOrNull()?.toLongOrNull() ?: return null
        return ForeignProgress(hash, read, total, time)
    }

    companion object {
        const val AUTHORITY = "com.fbreader.library"
        private val ID = Regex("<id[^>]*>\\s*(\\d+)")
        private val PROGRESS = Regex("<progress\\b[^>]*>")

        // The description of a book claims to be XML 1.1, which the parser of Android refuses.
        internal fun progressOf(book: String): Pair<Long, Long>? {
            val tag = PROGRESS.find(book)?.value ?: return null
            fun number(name: String) = Regex("\\b$name=\"(\\d+)\"").find(tag)?.groupValues?.get(1)?.toLongOrNull()
            val read = number("numerator") ?: return null
            val total = number("denominator")?.takeIf { it > 0 } ?: return null
            return read.coerceAtMost(total) to total
        }

        fun isInstalled(packages: PackageManager): Boolean = packages.resolveContentProvider(AUTHORITY, 0) != null

        fun open(resolver: ContentResolver) = FbReader(query(resolver))

        internal fun query(resolver: ContentResolver) = FbReaderQuery { name, argument ->
            try {
                // "Unstable" means that a crash there does not close this app.
                val client = resolver.acquireUnstableContentProviderClient(AUTHORITY) ?: throw IOException("FBReader does not answer")
                client.use { it.query(Uri.parse("content://$AUTHORITY/$name"), null, null, arrayOf(argument), null)?.use(::answer) } ?: throw IOException("FBReader does not know $name")
            } catch (e: RemoteException) {
                throw IOException("FBReader has stopped", e)
            } catch (e: RuntimeException) {
                throw IOException("FBReader refused $name", e)
            }
        }

        private fun answer(cursor: Cursor): List<String?> {
            if (cursor.getColumnIndex("error") >= 0) throw IOException("FBReader answered with an error")
            return buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
    }
}
