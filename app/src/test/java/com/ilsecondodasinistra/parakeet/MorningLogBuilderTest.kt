package com.ilsecondodasinistra.parakeet

import com.ilsecondodasinistra.parakeet.domain.LogOutcome
import com.ilsecondodasinistra.parakeet.domain.LogTask
import com.ilsecondodasinistra.parakeet.domain.MorningLog
import com.ilsecondodasinistra.parakeet.domain.MorningLogBuilder
import com.ilsecondodasinistra.parakeet.domain.MorningSummary
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction.DEFER
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction.DONE
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction.SKIP
import com.ilsecondodasinistra.parakeet.domain.PostWakeEvent
import com.ilsecondodasinistra.parakeet.domain.PostWakeTimeline
import com.ilsecondodasinistra.parakeet.domain.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class MorningLogBuilderTest {

    // Doccia 15 + Colazione 20 + Vestirsi 10: wake 07:00, exit 07:45
    private val tasks = listOf(Task(1, "Doccia", 15, true), Task(2, "Colazione", 20, true), Task(3, "Vestirsi", 10, true))
    private val wake = at(7, 0)
    private val exit = at(7, 45)
    private val base = MorningLog(20000, wake, wake, 0, "r1", "Lavoro")

    private fun at(h: Int, m: Int): Long = LocalDateTime.of(2026, 11, 17, h, m).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun close(now: Long, vararg events: PostWakeEvent) =
        MorningLogBuilder.close(base, PostWakeTimeline.compute(wake, exit, tasks, events.toList(), now)) { "u$it" }

    @Test fun stillOpenBeforeTheExitIsNotClosed() {
        assertNull(close(at(7, 30), PostWakeEvent(1, DONE, at(7, 10))))
    }

    @Test fun everythingDoneBeforeTheExitIsOnTime() {
        val log = close(
            at(7, 40), PostWakeEvent(1, DONE, at(7, 12)), PostWakeEvent(2, DONE, at(7, 30)), PostWakeEvent(3, DONE, at(7, 38)),
        )!!
        assertEquals(LogOutcome.ON_TIME, log.outcome)
        assertEquals(0L, log.lateMillis)
        assertEquals(at(7, 38), log.finishedAtMillis)
        assertEquals(7L * 60_000, log.earlyMillis)
        assertEquals(listOf(12, 18, 8), log.tasks.map { it.actualMin })
        assertEquals("u1", log.tasks[0].uid)
        assertEquals(MorningSummary.OnTime(7), MorningSummary.of(log))
    }

    @Test fun anOpenActivityAtTheExitMakesItLateAndNamesIt() {
        val log = close(at(7, 45), PostWakeEvent(1, DONE, at(7, 15)), PostWakeEvent(2, DONE, at(7, 40)))!!
        assertEquals(LogOutcome.LATE, log.outcome)
        assertNull(log.finishedAtMillis)
        assertTrue(log.lateMillis > 0)
        assertEquals(LogTask.OPEN, log.tasks[2].status)
        assertNull(log.tasks[2].actualMin) // not known: never filled in with the planned time
        val s = MorningSummary.of(log) as MorningSummary.Late
        assertEquals("Vestirsi", s.culprit)
        assertTrue(s.stillOpen)
    }

    @Test fun closingTheLastActivityAfterTheExitGivesTheRealDelay() {
        val log = close(at(7, 55), PostWakeEvent(1, DONE, at(7, 15)), PostWakeEvent(2, DONE, at(7, 40)), PostWakeEvent(3, DONE, at(7, 52)))!!
        assertEquals(LogOutcome.LATE, log.outcome)
        assertEquals(7L * 60_000, log.lateMillis)
        assertEquals(at(7, 52), log.finishedAtMillis)
    }

    @Test fun skippedAndUntouchedAreMissingData() {
        val log = close(at(7, 45), PostWakeEvent(1, SKIP, at(7, 5)), PostWakeEvent(2, DONE, at(7, 25)))!!
        assertEquals(LogTask.SKIPPED, log.tasks[0].status)
        assertNull(log.tasks[0].actualMin)
        assertEquals(20, log.tasks[1].actualMin)
        assertNull(log.tasks[2].actualMin)
    }

    @Test fun aPausedActivitySumsItsSlots() {
        // Doccia 7:00-7:05, put off, then done: it ran 5 min + the later slot
        val log = close(
            at(7, 46), PostWakeEvent(1, DEFER, at(7, 5)), PostWakeEvent(2, DONE, at(7, 25)), PostWakeEvent(1, DONE, at(7, 36)),
            PostWakeEvent(3, DONE, at(7, 44)),
        )!!
        val doccia = log.tasks.first { it.name == "Doccia" }
        assertEquals(LogTask.DONE, doccia.status)
        assertEquals(16, doccia.actualMin) // 5 + 11
    }

    @Test fun closingHoursAfterTheExitRecordsTheDelayAtTheExitNotTheClock() {
        val events = listOf(PostWakeEvent(1, DONE, at(7, 15)), PostWakeEvent(2, DONE, at(7, 40)))
        fun closedAt(now: Long): MorningLog {
            val state = MorningLogBuilder.settle(now, exit) { PostWakeTimeline.compute(wake, exit, tasks, events, it) }
            return MorningLogBuilder.close(base, state) { "u$it" }!!
        }
        val atExit = closedAt(exit)
        val nextMorning = closedAt(at(7, 45) + 20 * 60 * 60_000L)
        assertEquals(LogOutcome.LATE, nextMorning.outcome)
        assertEquals(atExit.lateMillis, nextMorning.lateMillis)
        assertTrue(nextMorning.lateMillis < 30 * 60_000L)
    }

    @Test fun aPlanClosedAfterTheExitKeepsTheRealClosingTime() {
        val events = listOf(PostWakeEvent(1, DONE, at(7, 15)), PostWakeEvent(2, DONE, at(7, 40)), PostWakeEvent(3, DONE, at(7, 52)))
        val state = MorningLogBuilder.settle(at(9, 0), exit) { PostWakeTimeline.compute(wake, exit, tasks, events, it) }
        assertEquals(7L * 60_000, MorningLogBuilder.close(base, state) { "u$it" }!!.lateMillis)
    }
}
