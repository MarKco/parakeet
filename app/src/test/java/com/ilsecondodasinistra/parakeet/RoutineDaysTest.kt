package com.ilsecondodasinistra.parakeet

import com.ilsecondodasinistra.parakeet.domain.AlarmPlanner
import com.ilsecondodasinistra.parakeet.domain.Routine
import com.ilsecondodasinistra.parakeet.domain.RoutineDays
import com.ilsecondodasinistra.parakeet.domain.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.TUESDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDate
import java.time.LocalTime

class RoutineDaysTest {

    private val tasks = listOf(
        Task(1, "Doccia", 15, true), Task(2, "Colazione", 20, true), Task(3, "Borsa palestra", 10, true),
        Task(4, "Gruppo", 0, true, group = true), Task(5, "Denti", 5, true), Task(6, "Pettine", 5, true),
        Task(9, "Imprevisti", 10, true, buffer = true),
    )
    private val weekdays = setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY)
    private val work = Routine(
        1, "Feriali", 0, LocalTime.of(8, 0), listOf(1, 3, 2, 9), weekdays,
        taskDays = mapOf(3L to setOf(WEDNESDAY, FRIDAY)),
    )

    @Test fun anActivityOfSomeDaysIsLeftOutOnTheOthers() {
        assertEquals(listOf(1L, 2L, 9L), RoutineDays.forDay(work, MONDAY, tasks).first)
        assertEquals(listOf(1L, 3L, 2L, 9L), RoutineDays.forDay(work, WEDNESDAY, tasks).first)
    }

    @Test fun theAlarmRingsEarlierOnTheDaysWithMoreToDo() {
        val wed = LocalDate.of(2026, 12, 23)
        val thu = wed.plusDays(1)
        assertEquals(wed.atTime(7, 5), AlarmPlanner.day(wed, listOf(work), emptyMap(), tasks).wakeAt)
        assertEquals(thu.atTime(7, 15), AlarmPlanner.day(thu, listOf(work), emptyMap(), tasks).wakeAt)
    }

    @Test fun aLimitThatLeavesNoDayOfTheRoutineCountsNoMore() {
        val noWedFri = work.copy(days = setOf(MONDAY, TUESDAY))
        assertEquals(emptyMap<Long, Any>(), RoutineDays.limits(noWedFri))
        assertEquals(listOf(1L, 3L, 2L, 9L), RoutineDays.forDay(noWedFri, MONDAY, tasks).first)
    }

    @Test fun choosingEveryDayOfTheRoutineRemovesTheLimit() {
        assertNull(RoutineDays.withDays(work, 3, weekdays).taskDays[3])
        assertNull(RoutineDays.shownDays(work, 1))
        assertEquals(setOf(WEDNESDAY, FRIDAY), RoutineDays.shownDays(work, 3))
    }

    @Test fun aGroupWhoseHeadIsOffGoesWithItsActivities() {
        val r = work.copy(taskIds = listOf(1, 4, 5, 6, 2), alongside = setOf(5, 6), taskDays = mapOf(4L to setOf(WEDNESDAY)))
        assertEquals(listOf(1L, 2L) to emptySet<Long>(), RoutineDays.forDay(r, MONDAY, tasks))
    }

    @Test fun aGroupLeftWithNoActivityGoes() {
        val r = work.copy(taskIds = listOf(1, 4, 5, 6, 2), alongside = setOf(5, 6), taskDays = mapOf(5L to setOf(WEDNESDAY), 6L to setOf(WEDNESDAY)))
        assertEquals(listOf(1L, 2L), RoutineDays.forDay(r, MONDAY, tasks).first)
        val one = r.copy(taskDays = mapOf(5L to setOf(WEDNESDAY)))
        assertEquals(listOf(1L, 4L, 6L, 2L) to setOf(6L), RoutineDays.forDay(one, MONDAY, tasks))
    }

    @Test fun aPlainHeadOffLeavesItsPlaceToTheNextOfTheBlock() {
        val r = work.copy(taskIds = listOf(1, 5, 6, 2), alongside = setOf(5, 6), taskDays = mapOf(1L to setOf(WEDNESDAY)))
        assertEquals(listOf(5L, 6L, 2L) to setOf(6L), RoutineDays.forDay(r, MONDAY, tasks))
    }

    @Test fun savingADayKeepsTheActivitiesOfOtherDaysInPlace() {
        // Monday shows 1, 2 (cushion last); the user swaps them and saves to the routine
        val merged = RoutineDays.merged(work, MONDAY, listOf(2, 1, 9), emptySet(), tasks)
        assertEquals(listOf(2L, 1L, 3L, 9L), merged.taskIds)
        assertEquals(setOf(WEDNESDAY, FRIDAY), merged.taskDays[3])
    }

    @Test fun anActivityDoneOnAnotherDayGetsThatDay() {
        val merged = RoutineDays.merged(work, MONDAY, listOf(1, 3, 2, 9), emptySet(), tasks)
        assertEquals(listOf(1L, 3L, 2L, 9L), merged.taskIds)
        assertEquals(setOf(MONDAY, WEDNESDAY, FRIDAY), merged.taskDays[3])
    }

    @Test fun aRoutineUsedOnADayOutsideItsDaysLeavesOutWhatIsLimited() {
        assertEquals(listOf(1L, 2L, 9L), RoutineDays.forDay(work, SATURDAY, tasks).first)
    }

    @Test fun theUsualTotalIsTheOneOfMostDays() {
        assertEquals(45, RoutineDays.usualTotal(work, tasks))
        assertEquals(mapOf(MONDAY to 45, TUESDAY to 45, WEDNESDAY to 55, THURSDAY to 45, FRIDAY to 55), RoutineDays.totals(work, tasks))
    }
}
