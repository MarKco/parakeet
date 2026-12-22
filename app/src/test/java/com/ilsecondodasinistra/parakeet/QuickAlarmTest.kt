package com.ilsecondodasinistra.parakeet

import com.ilsecondodasinistra.parakeet.domain.AlarmPlanner
import com.ilsecondodasinistra.parakeet.domain.DayPlan
import com.ilsecondodasinistra.parakeet.domain.QuickAlarm
import com.ilsecondodasinistra.parakeet.domain.Routine
import com.ilsecondodasinistra.parakeet.domain.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

class QuickAlarmTest {
    private val today = LocalDate.of(2026, 12, 22)
    private val now = today.atTime(22, 30, 40)
    private val tasks = listOf(Task(1, "Doccia", 20, true))
    private val school = Routine(1, "Scuola", 0, LocalTime.of(8, 15), listOf(1), DayOfWeek.entries.toSet())

    @Test fun itRingsTheNextTimeItIsThatTime() {
        assertEquals(today.atTime(23, 0), QuickAlarm.next(LocalTime.of(23, 0), now))
        assertEquals(today.plusDays(1).atTime(8, 0), QuickAlarm.next(LocalTime.of(8, 0), now))
        // The minute that is running is already gone
        assertEquals(today.plusDays(1).atTime(22, 30), QuickAlarm.next(LocalTime.of(22, 30), now))
    }

    @Test fun onlyThisOneSilencesThePlanOfItsDayAndNoOther() {
        val at = today.plusDays(1).atTime(9, 0)
        fun next(quick: QuickAlarm) = AlarmPlanner.next(now, listOf(school), quick.applyTo(emptyMap()), tasks)?.date
        assertEquals(today.plusDays(2), next(QuickAlarm(at, only = true)))
        assertEquals(today.plusDays(1), next(QuickAlarm(at)))
    }

    @Test fun theChangesOfTheDayAreStillThereOnceItIsCancelled() {
        val date = today.plusDays(1)
        val plans = mapOf<LocalDate, DayPlan>(date to DayPlan.Custom(date, 1, LocalTime.of(9, 0), listOf(1)))
        val quick = QuickAlarm(date.atTime(10, 0), only = true)
        assertEquals(DayPlan.Skip(date), quick.applyTo(plans)[date])
        assertEquals(LocalTime.of(9, 0), (plans.getValue(date) as DayPlan.Custom).exitTime)
    }

    @Test fun textRoundTrip() {
        listOf(QuickAlarm(today.atTime(16, 0)), QuickAlarm(today.atTime(8, 5), only = true)).forEach {
            assertEquals(it, QuickAlarm.decode(it.encode()))
        }
        assertNull(QuickAlarm.decode("rubbish"))
    }
}
