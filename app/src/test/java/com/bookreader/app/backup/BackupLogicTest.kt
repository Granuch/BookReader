package com.bookreader.app.backup

import com.bookreader.app.data.BackupFile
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

    @Test fun namesAreRecognizedAndSortedByTime() {
        val old = backupName(at(9, 23), zone, beforeRestore = false)
        val new = backupName(at(10, 1), zone, beforeRestore = true)
        assertEquals("BookReader-2026-12-09-230509.zip", old)
        assertEquals(listOf(new, old), backups(listOf(file(old), file("notes.zip"), file(new), file("$new.part"))).map { it.name })
    }

    @Test fun onlyOurOldFilesAreDeleted() {
        val ours = (1..12).map { file(backupName(at(it, 10), zone, beforeRestore = false)) }
        val unfinished = file("BookReader-2026-12-01-100509.zip.part")
        val foreign = listOf(file("a.zip"), file("BookReader-notes.txt"), file("BookReader-photos.zip"), file("letter.part"))
        assertEquals(setOf(ours[0], ours[1], unfinished), outdated(ours + foreign + unfinished).toSet())
    }
}
