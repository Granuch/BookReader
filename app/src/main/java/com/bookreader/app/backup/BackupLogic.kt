package com.bookreader.app.backup

import com.bookreader.app.data.BackupFile
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val KEEP = 10
private const val PREFIX = "BookReader-"
internal const val UNFINISHED = ".part"
private val NAME = Regex("BookReader-\\d{4}-\\d{2}-\\d{2}-\\d{6}(-before-restore)?\\.zip")
private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")

/** The name starts with the date, so sorting by name is sorting by time. */
fun backupName(time: Long, zone: ZoneId, beforeRestore: Boolean): String =
    PREFIX + TIME.format(Instant.ofEpochMilli(time).atZone(zone)) + (if (beforeRestore) "-before-restore" else "") + ".zip"

/** Our finished backups, the newest first. */
fun backups(files: List<BackupFile>): List<BackupFile> = files.filter { NAME.matches(it.name) }.sortedByDescending { it.name }

/** Files to delete after a successful backup. Anything that is not ours is never touched. */
fun outdated(files: List<BackupFile>): List<BackupFile> =
    backups(files).drop(KEEP) + files.filter { it.name.startsWith(PREFIX) && it.name.endsWith(".zip$UNFINISHED") }

/** One automatic backup a day, and only when something was read since the last one. */
fun isBackupDue(lastBackupAt: Long?, lastReadAt: Long?, now: Long, zone: ZoneId): Boolean {
    if (lastReadAt == null) return false
    if (lastBackupAt == null) return true
    fun day(time: Long) = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    return lastReadAt > lastBackupAt && day(lastBackupAt) != day(now)
}
