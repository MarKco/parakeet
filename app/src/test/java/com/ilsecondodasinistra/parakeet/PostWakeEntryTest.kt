package com.ilsecondodasinistra.parakeet

import com.ilsecondodasinistra.parakeet.domain.PostWakeEntry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PostWakeEntryTest {
    private val now = 10_000_000L
    private fun open(
        enabled: Boolean = true, ring: Boolean = true, internal: Boolean = true, live: Boolean = true,
        onHome: Boolean = true, leftAt: Long = now - 2 * PostWakeEntry.AWAY_MILLIS,
    ) = PostWakeEntry.shouldOpen(enabled, ring, internal, live, onHome, leftAt, now)

    @Test fun opensWhenAwayLongOnHomeWithLiveMorning() = assertTrue(open())

    @Test fun notWhenAwayOnlyBriefly() {
        assertFalse(open(leftAt = now - PostWakeEntry.AWAY_MILLIS))
        assertFalse(open(leftAt = now - 10_000))
        assertTrue(open(leftAt = now - PostWakeEntry.AWAY_MILLIS - 1))
    }

    @Test fun notWhenLeftElsewhereOrNeverRecorded() {
        assertFalse(open(onHome = false))
        assertFalse(open(leftAt = 0))
    }

    @Test fun notWithoutALiveMorningOrWithTheScreenOff() {
        assertFalse(open(live = false))
        assertFalse(open(enabled = false))
        assertFalse(open(ring = false))
        assertFalse(open(internal = false))
    }
}
