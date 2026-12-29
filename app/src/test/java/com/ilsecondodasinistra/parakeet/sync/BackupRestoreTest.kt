package com.ilsecondodasinistra.parakeet.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupRestoreTest {
    private fun file(state: SyncState, version: Int = BackupFile.VERSION, format: String = BackupFile.FORMAT) =
        BackupFile(format, version, createdAt = 1, state = state, device = DeviceSettings(mapOf("ringtone" to "x")))

    private fun why(text: String) = BackupCodec.decode(text).exceptionOrNull()?.message

    @Test fun whatIsWrittenIsReadBack() {
        val f = file(
            state(
                task("a", at = 5).copy(checked = false), task("seed", at = 0), task("gone", at = 7, deleted = true),
                routines = listOf(routine("r", mask = 3, at = 6, tasks = listOf("a")).copy(taskDays = mapOf("a" to 1))),
                plans = listOf(plan(20_000, "r", at = 8)), settings = mapOf("k" to StampedValue("v", 9)),
            ).copy(morningLogs = mapOf("19999" to MorningLogRec(19_999, updatedAt = 4)), logsClearedAt = 2),
        )
        assertEquals(f, BackupCodec.decode(BackupCodec.encode(f)).getOrThrow())
    }

    @Test fun filesThatAreNotABackupAreRefused() {
        assertEquals("unreadable", why(""))
        assertEquals("unreadable", why("not json"))
        assertEquals("unreadable", why(BackupCodec.encode(file(SyncState())).dropLast(10)))
        assertEquals("format", why(BackupCodec.encode(file(SyncState(), format = "parakeet-sync"))))
        assertEquals("newer", why(BackupCodec.encode(file(SyncState(), version = BackupFile.VERSION + 1))))
    }

    @Test fun keysOfALaterReleaseAreIgnored() {
        val text = BackupCodec.encode(file(state(task("a", at = 1)))).replaceFirst("{", "{ \"later\": 1,")
        assertEquals(setOf("a"), BackupCodec.decode(text).getOrThrow().state.tasks.keys)
    }

    @Test fun onAnEmptyPhoneEverythingComesBack() {
        val s = state(task("a", at = 5), task("seed", at = 0), routines = listOf(routine("r", mask = 1, at = 6, tasks = listOf("a"))))
        assertEquals(s, BackupCodec.restored(SyncState(), file(s)))
    }

    @Test fun whatIsNewerHereStaysAndWhatIsMissingComesBack() {
        val here = state(task("a", "New name", at = 10), task("mine", at = 3))
        val old = state(task("a", "Old name", at = 5), task("lost", at = 5))
        val out = BackupCodec.restored(here, file(old)).tasks
        assertEquals(setOf("a", "mine", "lost"), out.keys)
        assertEquals("New name", out.getValue("a").name)
    }

    @Test fun deletionsFollowTheirTimeBothWays() {
        val here = state(task("a", at = 10, deleted = true), task("b", at = 4))
        val backup = state(task("a", at = 5), task("b", at = 9, deleted = true))
        val out = BackupCodec.restored(here, file(backup)).tasks
        assertTrue(out.getValue("a").deleted) // deleted after the backup was made
        assertTrue(out.getValue("b").deleted)
    }

    @Test fun restoredRoutinesNeverShareAWeekday() {
        val here = state(routines = listOf(routine("new", mask = 0b11, at = 10)))
        val out = BackupCodec.restored(here, file(state(routines = listOf(routine("old", mask = 0b110, at = 5))))).routines
        assertEquals(0b11, out.getValue("new").daysMask)
        assertEquals(0b100, out.getValue("old").daysMask)
        assertFalse(out.getValue("old").deleted)
    }
}
