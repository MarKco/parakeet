package com.ilsecondodasinistra.parakeet

import com.ilsecondodasinistra.parakeet.domain.LogOutcome
import com.ilsecondodasinistra.parakeet.domain.LogTask
import com.ilsecondodasinistra.parakeet.domain.MorningLog
import com.ilsecondodasinistra.parakeet.domain.MorningReview
import com.ilsecondodasinistra.parakeet.domain.TaskVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MorningReviewTest {
    private val min = 60_000L

    private fun morning(day: Long, late: Int = 0, lost: Int = 5, followed: Boolean = true, tasks: List<LogTask> = emptyList()) = MorningLog(
        day, 1_000_000L, 1_000_000L + lost * min, 0, null, null, 2_000_000L,
        if (!followed) LogOutcome.NONE else if (late > 0) LogOutcome.LATE else LogOutcome.ON_TIME, late * min, null, tasks,
    )

    @Test fun verdictsPerActivity() {
        val t = { planned: Int, actual: Int?, status: String -> MorningReview.verdict(LogTask("u", "n", planned, actual, status)) }
        assertEquals(TaskVerdict.Early(-3), t(10, 7, LogTask.DONE))
        assertEquals(TaskVerdict.OnTime, t(10, 10, LogTask.DONE))
        assertEquals(TaskVerdict.Over(6), t(10, 16, LogTask.DONE))
        assertEquals(TaskVerdict.Skipped, t(10, null, LogTask.SKIPPED))
        assertEquals(TaskVerdict.Untouched, t(10, null, LogTask.OPEN))
    }

    @Test fun worstTaskIsTheBiggestOverrun() {
        val log = morning(100, late = 4, tasks = listOf(
            LogTask("a", "Doccia", 10, 12, LogTask.DONE), LogTask("b", "Colazione", 15, 24, LogTask.DONE), LogTask("c", "Borsa", 5, 4, LogTask.DONE),
        ))
        assertEquals("Colazione", MorningReview.of(log, listOf(log)).worstTask!!.name)
        assertNull(MorningReview.of(morning(100, tasks = listOf(LogTask("c", "Borsa", 5, 4, LogTask.DONE))), emptyList()).worstTask)
    }

    @Test fun noComparisonBelowFiveMorningsAndTheDayItselfDoesNotCount() {
        val today = morning(100, late = 10)
        assertNull(MorningReview.of(today, (96L..99L).map { morning(it) } + today).versusAverage)
        val v = MorningReview.of(today, (95L..99L).map { morning(it, late = 2, lost = 10) } + today).versusAverage!!
        assertEquals(5, v.mornings)
        assertEquals(8, v.lateDelta) // 10 against 2
        assertEquals(2, v.averageLate)
        assertEquals(-5, v.lostDelta) // 5 against 10
    }

    @Test fun onlyTheLastThirtyDaysAndOnlyFollowedMorningsCount() {
        val today = morning(100)
        val old = (40L..60L).map { morning(it, late = 30) }          // too old
        val unfollowed = (90L..99L).map { morning(it, followed = false) } // not followed
        assertNull(MorningReview.of(today, old + unfollowed + today).versusAverage)
    }

    @Test fun streakCountsFollowedOnTimeMorningsEndingAtTheDay() {
        val logs = listOf(morning(1, late = 5), morning(2), morning(3), morning(4), morning(5, followed = false))
        assertEquals(3, MorningReview.of(logs[3], logs).onTimeStreak) // days 2, 3, 4 ... then the late one stops it
        assertNull(MorningReview.of(logs[1], logs).onTimeStreak)      // the day after a late one: a streak of 1 is not shown
        assertNull(MorningReview.of(logs[0], logs).onTimeStreak)      // a late morning has no streak
    }
}
