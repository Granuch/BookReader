package io.github.granuch.tomesmith.backup

import android.content.Context
import android.database.SQLException
import androidx.room3.useWriterConnection
import io.github.granuch.tomesmith.book.BookException
import io.github.granuch.tomesmith.book.LimitedInputStream
import io.github.granuch.tomesmith.book.MAX_BOOK_BYTES
import io.github.granuch.tomesmith.data.AppDatabase
import io.github.granuch.tomesmith.data.ReadingSummary
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.json.JSONException
import org.json.JSONObject

/** What a backup contains, so that the user can decide. */
data class BackupInfo(val createdAt: Long, val settings: JSONObject, val summary: ReadingSummary)

class NotABackupException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * A backup is a ZIP file with a copy of the database and a small description. A copy of the whole
 * database cannot forget a table, and an old one is brought up to date by the usual migrations.
 * Covers are left out: the next scan extracts them again. The addresses of folders are left out too,
 * because the permissions behind them cannot be copied.
 */
class BackupArchive(private val context: Context) {
    suspend fun write(database: AppDatabase, settings: JSONObject, createdAt: Long, target: File) {
        val copy = File(target.path + ".db")
        try {
            database.copyTo(copy)
            ZipOutputStream(target.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry(DESCRIPTION))
                zip.write(JSONObject().put("format", FORMAT).put("createdAt", createdAt).put("settings", settings).toString().toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry(DATABASE))
                copy.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        } finally {
            copy.delete()
        }
    }

    /**
     * Unpacks the database of [archive] into [target], already checked and up to date, or throws
     * [NotABackupException]. The app must never start with a database that it cannot open.
     */
    suspend fun read(archive: File, target: File): BackupInfo {
        val copy = File(target.path + ".unpacked")
        try {
            val description = unpack(archive, copy)
            val database = AppDatabase.open(context, copy.path)
            val summary = try {
                target.delete()
                database.copyTo(target)
                database.reading().summary()
            } finally {
                database.close()
            }
            return BackupInfo(
                createdAt = description.optLong("createdAt"),
                // The first backups had only the theme, directly in the description.
                settings = description.optJSONObject("settings") ?: description,
                summary = summary,
            )
        } catch (e: BookException) {
            throw NotABackupException("The file is too large", e)
        } catch (e: SQLException) {
            throw NotABackupException("The database is damaged", e)
        } catch (e: IllegalStateException) {
            // Room answers this way to a database of another app or of a newer version.
            throw NotABackupException("The database does not fit", e)
        } finally {
            listOf("", "-wal", "-shm", "-journal", ".lck").forEach { File(copy.path + it).delete() }
        }
    }

    private fun unpack(archive: File, database: File): JSONObject = try {
        ZipFile(archive).use { zip ->
            fun open(name: String): InputStream =
                LimitedInputStream(zip.getInputStream(zip.getEntry(name) ?: throw NotABackupException("No $name in the file")), MAX_BOOK_BYTES)
            val description = JSONObject(open(DESCRIPTION).use { it.readBytes().decodeToString() })
            if (description.optInt("format") != FORMAT) throw NotABackupException("Unknown format")
            open(DATABASE).use { input -> database.outputStream().use { input.copyTo(it) } }
            description
        }
    } catch (e: java.util.zip.ZipException) {
        throw NotABackupException("Not a ZIP file", e)
    } catch (e: JSONException) {
        throw NotABackupException("The description is damaged", e)
    }

    /** Writes a complete copy into one file, also while the database is in use. */
    private suspend fun AppDatabase.copyTo(file: File) = useWriterConnection { connection ->
        connection.usePrepared("VACUUM INTO ?") {
            it.bindText(1, file.path)
            it.step()
        }
    }

    private companion object {
        const val FORMAT = 1
        const val DESCRIPTION = "backup.json"
        const val DATABASE = "library.db"
    }
}
