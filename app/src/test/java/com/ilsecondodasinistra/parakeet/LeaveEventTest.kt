package com.ilsecondodasinistra.parakeet

import com.ilsecondodasinistra.parakeet.alarm.PostWake
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction
import com.ilsecondodasinistra.parakeet.domain.PostWakeTimeline
import com.ilsecondodasinistra.parakeet.domain.Task
import org.junit.Assert.assertEquals
import org.junit.Test

class LeaveEventTest {
    private val tasks = listOf(Task(1, "Doccia", 15, true), Task(2, "Colazione", 20, true), Task(3, "Vestirsi", 10, true))
    private val wake = 1_000_000_000_000L
    private val exit = wake + 45 * 60_000L
    private val minute = 60_000L

    private fun state(now: Long) = PostWakeTimeline.compute(wake, exit, tasks, emptyList(), now)

    @Test fun leavingNowIsAtTheCurrentTime() {
        val now = exit + 5 * minute
        val s = state(now)
        val e = PostWake.leaveEvent(s, s.current!!, null, emptySet(), now)
        assertEquals(PostWakeAction.LEAVE, e.action)
        assertEquals(now, e.atMillis)
    }

    @Test fun leavingMinutesAgoIsKept() {
        val now = exit + 10 * minute
        val s = state(now)
        assertEquals(now - 5 * minute, PostWake.leaveEvent(s, s.current!!, now - 5 * minute, emptySet(), now).atMillis)
    }

    @Test fun neverBeforeTheCurrentActivityBeganNorInTheFuture() {
        val now = wake + 5 * minute
        val s = state(now)
        assertEquals(wake, PostWake.leaveEvent(s, s.current!!, wake - 10 * minute, emptySet(), now).atMillis)
        assertEquals(now, PostWake.leaveEvent(s, s.current!!, now + 10 * minute, emptySet(), now).atMillis)
    }

    @Test fun onlyOpenActivitiesCanBeNotDone() {
        val now = wake + 5 * minute
        val s = state(now)
        assertEquals(setOf(2L), PostWake.leaveEvent(s, s.current!!, null, setOf(2L, 99L), now).notDone)
    }
}
