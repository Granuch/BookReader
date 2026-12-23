package io.github.granuch.tomesmith.backup

import io.github.granuch.tomesmith.data.BackupFile
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupLogicTest {
    private val zone = ZoneId.of("Europe/Kyiv")

    private fun at(day: Int, hour: Int) = LocalDateTime.of(2026, 12, day, hour, 5, 9).atZone(zone).toInstant().toEpochMilli()

    private fun file(name: String) = BackupFile(name, name)

    @Test fun oneBackupADayAndOnlyAfterReading() {
        assertFalse(isBackupDue(null, null, at(22, 12), zone))
        assertTrue(isBackupDue(null, at(22, 11), at(22, 12), zone))
        assertFalse("Already done today", isBackupDue(at(22, 9), at(22, 11), at(22, 12), zone))
        assertTrue(isBackupDue(at(21, 23), at(22, 0), at(22, 0), zone))
        assertFalse("Nothing new", isBackupDue(at(20, 9), at(20, 8), at(22, 12), zone))
    }

    @Test fun aNewBookNeedsABackupWithoutReading() {
        assertTrue(isBackupDue(null, null, at(22, 12), zone, newBooks = true))
        assertTrue(isBackupDue(at(21, 9), at(20, 8), at(22, 12), zone, newBooks = true))
        assertTrue("Nothing was ever read", isBackupDue(at(21, 9), null, at(22, 12), zone, newBooks = true))
        assertFalse("Already done today", isBackupDue(at(22, 9), null, at(22, 12), zone, newBooks = true))
    }

    @Test fun copiesOfBooksAreToldFromEverythingElse() {
        val hash = "0123456789abcdef".repeat(4)
        val copy = file(bookCopyName(hash))
        val part = file("${copy.name}.part")
        val foreign = listOf(file("Tomesmith-book-notes.book"), file("$hash.book"), file("Tomesmith-book-$hash.epub"))
        assertEquals(mapOf(hash to copy), bookCopies(foreign + copy + part))
        assertEquals(listOf(part), unfinishedBooks(foreign + copy + part))
        assertEquals("They are no backups", emptyList<BackupFile>(), backups(listOf(copy, part)) + outdated(listOf(copy, part)))
    }

    @Test fun namesAreRecognizedAndSortedByTime() {
        val old = backupName(at(9, 23), zone, beforeRestore = false)
        val new = backupName(at(10, 1), zone, beforeRestore = true)
        assertEquals("Tomesmith-2026-12-09-230509.zip", old)
        assertEquals(listOf(new, old), backups(listOf(file(old), file("notes.zip"), file(new), file("$new.part"))).map { it.name })
    }

    @Test fun backupsFromTheTimeOfTheOldNameStayInOrder() {
        val names = listOf("BookReader-2026-12-08-100000.zip", "Tomesmith-2026-12-09-100000.zip", "BookReader-2026-12-10-100000-before-restore.zip", "Other-2026-12-11-100000.zip")
        assertEquals(listOf(names[2], names[1], names[0]), backups(names.map(::file)).map { it.name })
    }

    @Test fun onlyOurOldFilesAreDeleted() {
        val ours = (1..12).map { file(backupName(at(it, 10), zone, beforeRestore = false)) }
        val unfinished = file("Tomesmith-2026-12-01-100509.zip.part")
        val foreign = listOf(file("a.zip"), file("Tomesmith-notes.txt"), file("Tomesmith-photos.zip"), file("letter.part"))
        assertEquals(setOf(ours[0], ours[1], unfinished), outdated(ours + foreign + unfinished).toSet())
    }
}
