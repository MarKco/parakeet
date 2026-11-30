package com.ilsecondodasinistra.parakeet.sync

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MorningLogSyncTest {
    private fun log(day: Long, at: Long, outcome: Int = 0) = MorningLogRec(day, wakeAtMillis = 1, outcome = outcome, updatedAt = at)
    private fun withLogs(vararg l: MorningLogRec, cleared: Long = 0) = SyncState(morningLogs = l.associateBy { it.epochDay.toString() }, logsClearedAt = cleared)

    @Test fun eachDayKeepsItsLatestVersion() {
        val a = withLogs(log(1, 100), log(2, 100))
        val b = withLogs(log(1, 200, outcome = 1), log(3, 100))
        val m = a.mergedWith(b)
        assertEquals(setOf("1", "2", "3"), m.morningLogs.keys)
        assertEquals(1, m.morningLogs["1"]!!.outcome)
        assertEquals(m, b.mergedWith(a))
    }

    @Test fun clearingOnOneDeviceClearsTheOlderRowsEverywhereAndKeepsTheNewer() {
        val cleared = withLogs(cleared = 500)
        val other = withLogs(log(1, 100), log(2, 600))
        val m = cleared.mergedWith(other)
        assertEquals(500L, m.logsClearedAt)
        assertEquals(setOf("2"), m.morningLogs.keys)
        assertEquals(m, other.mergedWith(cleared))
    }

    @Test fun prunedNeverCutsTheHistoryByDate() {
        val s = withLogs(log(1, 100))
        assertEquals(s.morningLogs, s.pruned(todayEpochDay = 90_000, nowMillis = 10_000).morningLogs)
    }

    @Test fun anOldFileWithoutTheKeyStillDecodesAndMerges() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val old = json.decodeFromString(SyncState.serializer(), """{"tasks":{},"routines":{},"dayPlans":{},"settings":{}}""")
        assertTrue(old.morningLogs.isEmpty())
        assertEquals(0L, old.logsClearedAt)
        assertEquals(1, old.mergedWith(withLogs(log(1, 100))).morningLogs.size)
    }

    @Test fun twoDevicesConvergeThroughTheEngine() = runBlocking {
        val folder = FakeFolder()
        val a = FakeStore(withLogs(log(1, 100)))
        val b = FakeStore(withLogs(log(2, 100)))
        SyncEngine.run(folder, a, "A", "A", 1_000, 90_000, false)
        SyncEngine.run(folder, b, "B", "B", 2_000, 90_000, false)
        SyncEngine.run(folder, a, "A", "A", 3_000, 90_000, false)
        assertEquals(setOf("1", "2"), a.state.morningLogs.keys)
        assertEquals(setOf("1", "2"), b.state.morningLogs.keys)
    }
}
