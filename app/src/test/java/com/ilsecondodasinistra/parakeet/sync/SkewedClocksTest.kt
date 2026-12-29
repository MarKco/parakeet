package com.ilsecondodasinistra.parakeet.sync

import com.ilsecondodasinistra.parakeet.domain.EditStamp
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Two phones whose clocks do not agree: "fast" runs ahead of "slow". */
class SkewedClocksTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L
    private val today = 20_000L

    private suspend fun sync(folder: FakeFolder, store: FakeStore, id: String, clock: Long) =
        SyncEngine.run(folder, store, id, id, clock, today)

    private fun edited(store: FakeStore, uid: String, name: String, clock: Long, deleted: Boolean = false) {
        val at = EditStamp.next(clock, store.state.tasks[uid]?.updatedAt)
        store.state = store.state.copy(tasks = store.state.tasks + (uid to task(uid, name, at, deleted)))
    }

    @Test fun aStampIsNowUnlessItReplacesSomethingFromTheFuture() {
        assertEquals(now, EditStamp.next(now))
        assertEquals(now, EditStamp.next(now, null, 0L, now - 1))
        assertEquals(now + 1, EditStamp.next(now, now))
        assertEquals(now + hour + 1, EditStamp.next(now, now - 5, now + hour))
    }

    @Test fun anEditOnTheSlowPhoneWinsOverTheOlderOneOfTheFastPhone() = runTest {
        val folder = FakeFolder(); val fast = FakeStore(); val slow = FakeStore()
        edited(fast, "a", "Shower", now + hour)
        sync(folder, fast, "fast", now + hour); sync(folder, slow, "slow", now)
        assertEquals("Shower", slow.state.tasks.getValue("a").name)

        edited(slow, "a", "Long shower", now + 60_000) // a minute later in the real world, an hour behind on the clock
        sync(folder, slow, "slow", now + 60_000); sync(folder, fast, "fast", now + hour + 60_000)
        assertEquals("Long shower", fast.state.tasks.getValue("a").name)
        assertEquals(slow.state, fast.state)
    }

    @Test fun aDeletionOnTheSlowPhoneIsNotUndoneByTheFastOne() = runTest {
        val folder = FakeFolder(); val fast = FakeStore(); val slow = FakeStore()
        edited(fast, "a", "Shower", now + hour)
        sync(folder, fast, "fast", now + hour); sync(folder, slow, "slow", now)
        edited(slow, "a", "", now + 60_000, deleted = true)
        sync(folder, slow, "slow", now + 60_000); sync(folder, fast, "fast", now + hour + 60_000); sync(folder, slow, "slow", now + 120_000)
        assertTrue(fast.state.tasks.getValue("a").deleted)
        assertTrue(slow.state.tasks.getValue("a").deleted)
    }

    @Test fun editsMadeApartStillConvergeToTheSameState() = runTest {
        val folder = FakeFolder(); val fast = FakeStore(); val slow = FakeStore()
        edited(fast, "a", "From fast", now + hour); edited(slow, "a", "From slow", now)
        repeat(2) { i -> sync(folder, fast, "fast", now + hour + i); sync(folder, slow, "slow", now + i) }
        assertEquals(fast.state, slow.state)
        assertEquals("From fast", slow.state.tasks.getValue("a").name) // nobody can know better: the later stamp
    }

    @Test fun aTombstoneFromTheFutureIsNotPruned() {
        val s = state(task("a", at = now + hour, deleted = true)).pruned(today, now)
        assertTrue(s.tasks.getValue("a").deleted)
    }

    @Test fun aMorningAfterAClearingFromTheFutureIsKept() {
        val cleared = SyncState(logsClearedAt = now + hour)
        val stamp = EditStamp.next(now, null, cleared.logsClearedAt)
        val mine = cleared.copy(morningLogs = mapOf("$today" to MorningLogRec(today, updatedAt = stamp)))
        assertEquals(1, cleared.mergedWith(mine).morningLogs.size)
    }
}
