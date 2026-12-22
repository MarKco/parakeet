package com.ilsecondodasinistra.parakeet

import com.ilsecondodasinistra.parakeet.data.PlanPrefs
import com.ilsecondodasinistra.parakeet.domain.AlarmPlanner
import com.ilsecondodasinistra.parakeet.domain.DayPlan
import com.ilsecondodasinistra.parakeet.domain.Pause
import com.ilsecondodasinistra.parakeet.domain.Pauses
import com.ilsecondodasinistra.parakeet.domain.Routine
import com.ilsecondodasinistra.parakeet.domain.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

class PausesTest {
    private val tasks = listOf(Task(1, "Doccia", 20, true))
    private val school = Routine(1, "Scuola", 0, LocalTime.of(8, 15), listOf(1), DayOfWeek.entries.take(5).toSet())
    private val routines = listOf(school)
    private val today = LocalDate.of(2026, 12, 22) // a Tuesday
    private val now = today.atTime(18, 0)
    private fun dec(d: Int) = LocalDate.of(2026, 12, d)
    private fun jan(d: Int) = LocalDate.of(2027, 1, d)
    private val christmas = Pause(dec(24), jan(6))

    private fun next(at: java.time.LocalDateTime, pauses: List<Pause>, overrides: Map<LocalDate, DayPlan> = emptyMap()) =
        AlarmPlanner.next(at, routines, overrides, tasks, pauses)

    @Test fun aPlannedPauseLeavesTheDaysBeforeIt() {
        assertEquals(dec(23), next(now, listOf(christmas))?.date)
        assertEquals(jan(7), next(dec(23).atTime(12, 0), listOf(christmas))?.date)
    }

    @Test fun aDaySwitchedOnInsideRingsAndTheOthersDoNot() {
        val pauses = Pauses.setRings(listOf(christmas), dec(29), true)
        assertEquals(dec(29), next(dec(24).atTime(0, 0), pauses)?.date)
        assertEquals(jan(7), next(dec(29).atTime(12, 0), pauses)?.date)
        assertEquals(listOf(christmas), Pauses.setRings(pauses, dec(29), false))
    }

    @Test fun changesMadeBeforeThePauseStaySuspended() {
        val plans = mapOf(dec(26) to DayPlan.UseRoutine(dec(26), 1)) // an extra alarm on a Saturday
        assertEquals(jan(7), next(dec(24).atTime(0, 0), listOf(christmas), plans)?.date)
        assertEquals(dec(26), next(dec(24).atTime(0, 0), Pauses.setRings(listOf(christmas), dec(26), true), plans)?.date)
    }

    @Test fun separatePausesStayApartAndTouchingOnesJoin() {
        val easter = Pause(LocalDate.of(2027, 3, 25), LocalDate.of(2027, 3, 30))
        assertEquals(listOf(christmas, easter), Pauses.put(listOf(easter), christmas, today))
        assertEquals(listOf(Pause(dec(24), jan(10))), Pauses.put(listOf(christmas), Pause(jan(7), jan(10)), today))
        assertEquals(listOf(christmas), Pauses.put(listOf(christmas), Pause(dec(28), dec(30)), today))
    }

    @Test fun editingReplacesAndKeepsTheRingingDaysStillInside() {
        val old = christmas.copy(rings = setOf(dec(29), jan(5)))
        assertEquals(listOf(Pause(dec(24), dec(31), setOf(dec(29)))), Pauses.put(listOf(old), Pause(dec(24), dec(31)), today, old))
    }

    @Test fun pausesAlreadyOverAreDropped() {
        assertEquals(listOf(christmas), Pauses.put(listOf(Pause(dec(1), dec(21))), christmas, today))
    }

    @Test fun thePreviewCountsTheAlarmsAndTheFirstOneAfter() {
        val p = Pauses.preview(christmas, null, emptyList(), now, null, routines, emptyMap(), tasks)
        assertEquals(10, p.alarms) // two working weeks, the weekends have no alarm
        assertEquals(jan(7).atTime(7, 55), p.next?.wakeAt)
        val weekend = Pauses.preview(Pause(dec(26), dec(27)), null, emptyList(), now, null, routines, emptyMap(), tasks)
        assertEquals(0, weekend.alarms)
    }

    @Test fun textRoundTripAndUnreadableText() {
        val pauses = listOf(christmas.copy(rings = setOf(dec(29), jan(2))), Pause(jan(20), jan(20)))
        assertEquals(pauses, Pauses.decode(Pauses.encode(pauses)))
        assertEquals("", Pauses.encode(PlanPrefs().pauses))
        assertEquals(emptyList<Pause>(), Pauses.decode(""))
        assertNull(Pauses.decode("rubbish"))
        assertNull(Pauses.decode("20-10"))
    }

    @Test fun bothEndsAreIncluded() {
        assertTrue(christmas.silences(dec(24)))
        assertTrue(christmas.silences(jan(6)))
        assertFalse(christmas.silences(dec(23)))
        assertFalse(christmas.silences(jan(7)))
    }
}
