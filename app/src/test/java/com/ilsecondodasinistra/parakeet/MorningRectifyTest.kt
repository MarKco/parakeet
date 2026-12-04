package com.ilsecondodasinistra.parakeet

import com.ilsecondodasinistra.parakeet.domain.LogOutcome
import com.ilsecondodasinistra.parakeet.domain.LogTask
import com.ilsecondodasinistra.parakeet.domain.MorningLog
import com.ilsecondodasinistra.parakeet.domain.MorningRectify
import com.ilsecondodasinistra.parakeet.domain.MorningReview
import com.ilsecondodasinistra.parakeet.domain.TaskVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MorningRectifyTest {
    private val min = 60_000L
    private val exit = 10_000_000L

    private fun lateMorning(day: Long = 100) = MorningLog(
        day, exit - 60 * min, exit - 55 * min, 0, "r", "Routine", exit, LogOutcome.LATE, 6 * min, null,
        listOf(
            LogTask("a", "Doccia", 15, 14, LogTask.DONE),
            LogTask("b", "Caffè", 7, null, LogTask.OPEN),
            LogTask("c", "Denti", 3, null, LogTask.OPEN),
        ),
    )

    @Test fun onTimeWithEverythingDone() {
        val fixed = MorningRectify.apply(lateMorning(), leftAtMillis = null, doneUids = setOf("b", "c"))
        assertEquals(LogOutcome.ON_TIME, fixed.outcome)
        assertEquals(0L, fixed.lateMillis)
        assertEquals(exit, fixed.finishedAtMillis)
        assertTrue(fixed.tasks.drop(1).all { it.status == LogTask.DONE && it.actualMin == null })
        assertEquals(14, fixed.tasks[0].actualMin) // what was timed stays as it was
    }

    @Test fun leftLateAtAGivenTimeWithSomeDone() {
        val fixed = MorningRectify.apply(lateMorning(), leftAtMillis = exit + 4 * min, doneUids = setOf("b"))
        assertEquals(LogOutcome.LATE, fixed.outcome)
        assertEquals(4 * min, fixed.lateMillis)
        assertEquals(exit + 4 * min, fixed.finishedAtMillis)
        assertEquals(LogTask.DONE, fixed.tasks[1].status)
        assertEquals(LogTask.OPEN, fixed.tasks[2].status) // not ticked: still not done
    }

    @Test fun leavingBeforeTheExitCountsAsOnTime() {
        val fixed = MorningRectify.apply(lateMorning(), leftAtMillis = exit - 5 * min, doneUids = emptySet())
        assertEquals(LogOutcome.ON_TIME, fixed.outcome)
        assertEquals(exit, fixed.finishedAtMillis)
    }

    @Test fun onlyOpenTasksChange() {
        val fixed = MorningRectify.apply(lateMorning(), null, setOf("a", "b"))
        assertEquals(14, fixed.tasks[0].actualMin)
        assertEquals(LogTask.DONE, fixed.tasks[1].status)
    }

    @Test fun rectifiedTasksAreNeitherTimedNorCountedAsUntouched() {
        val fixed = MorningRectify.apply(lateMorning(), null, setOf("b"))
        assertEquals(TaskVerdict.Unrecorded, MorningReview.verdict(fixed.tasks[1]))
        assertNull(fixed.tasks[1].actualMin)
    }

    @Test fun sevenDaysAndOnlyWhenThereIsSomethingToPutRight() {
        assertTrue(MorningRectify.canRectify(lateMorning(100), 107))
        assertFalse(MorningRectify.canRectify(lateMorning(100), 108))
        val clean = MorningRectify.apply(lateMorning(), null, setOf("b", "c"))
        assertFalse(MorningRectify.canRectify(clean, 100))
        assertFalse(MorningRectify.canRectify(lateMorning().copy(outcome = LogOutcome.NONE), 100))
        assertNotNull(MorningRectify.openTasks(lateMorning()).firstOrNull())
    }
}
