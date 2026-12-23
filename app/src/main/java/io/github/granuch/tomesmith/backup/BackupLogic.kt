package io.github.granuch.tomesmith.backup

import io.github.granuch.tomesmith.data.BackupFile
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val KEEP = 10
private const val PREFIX = "Tomesmith-"
internal const val UNFINISHED = ".part"

/** The app was called BookReader at first, and its backups are still good. */
private val NAME = Regex("(?:Tomesmith|BookReader)-(\\d{4}-\\d{2}-\\d{2}-\\d{6}(?:-before-restore)?\\.zip)")
private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")

fun backupName(time: Long, zone: ZoneId, beforeRestore: Boolean): String =
    PREFIX + TIME.format(Instant.ofEpochMilli(time).atZone(zone)) + (if (beforeRestore) "-before-restore" else "") + ".zip"

/** Our finished backups, the newest first. */
fun backups(files: List<BackupFile>): List<BackupFile> = files
    .mapNotNull { file -> NAME.matchEntire(file.name)?.let { file to it.groupValues[1] } }
    // What follows the name of the app starts with the date, so this is sorting by time.
    .sortedByDescending { (_, date) -> date }
    .map { (file, _) -> file }

/** Files to delete after a successful backup. Anything that is not ours is never touched. */
fun outdated(files: List<BackupFile>): List<BackupFile> =
    backups(files).drop(KEEP) + files.filter { it.name.endsWith(UNFINISHED) && NAME.matches(it.name.removeSuffix(UNFINISHED)) }

/** One automatic backup a day, and only when something was read since the last one or [newBooks] are not saved yet. */
fun isBackupDue(lastBackupAt: Long?, lastReadAt: Long?, now: Long, zone: ZoneId, newBooks: Boolean = false): Boolean {
    if (lastReadAt == null && !newBooks) return false
    if (lastBackupAt == null) return true
    fun day(time: Long) = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    return (newBooks || lastReadAt != null && lastReadAt > lastBackupAt) && day(lastBackupAt) != day(now)
}

private val BOOK_NAME = Regex("Tomesmith-book-([0-9a-f]{64})\\.book")

/**
 * A book that only the app has lies next to the backups, once for all of them. The name must not end like the name of
 * a book: the folder may be inside of the book folder, and the book would be found there a second time.
 */
fun bookCopyName(hash: String): String = "Tomesmith-book-$hash.book"

/** The copies of books by the hash of their content. */
fun bookCopies(files: List<BackupFile>): Map<String, BackupFile> =
    files.mapNotNull { file -> BOOK_NAME.matchEntire(file.name)?.let { it.groupValues[1] to file } }.toMap()

/** Copies of books that were interrupted. */
fun unfinishedBooks(files: List<BackupFile>): List<BackupFile> =
    files.filter { it.name.endsWith(UNFINISHED) && BOOK_NAME.matches(it.name.removeSuffix(UNFINISHED)) }
