package com.ilsecondodasinistra.parakeet

import com.ilsecondodasinistra.parakeet.domain.LogOutcome
import com.ilsecondodasinistra.parakeet.domain.LogTask
import com.ilsecondodasinistra.parakeet.domain.MorningLog
import com.ilsecondodasinistra.parakeet.domain.MorningStats
import com.ilsecondodasinistra.parakeet.domain.Suggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset

class MorningStatsTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 11, 30).toEpochDay()
    private val min = 60_000L

    private fun millis(day: Long, h: Int, m: Int) = LocalDate.ofEpochDay(day).atTime(h, m).toInstant(zone).toEpochMilli()

    /** A followed morning [back] days ago. */
    private fun morning(
        back: Int, late: Int = 0, breakfast: Int? = 20, snoozes: Int = 0, stopAfter: Int = 3,
        bag: String = LogTask.DONE, routine: String = "r1", timed: Boolean? = true, bagDuring: String? = null,
    ): MorningLog {
        val day = today - back
        val wake = millis(day, 6, 30)
        return MorningLog(
            day, wake, wake + stopAfter * min, snoozes, routine, "Lavoro", millis(day, 8, 0),
            if (late > 0) LogOutcome.LATE else LogOutcome.ON_TIME, late * min, millis(day, 8, 0) + late * min,
            listOf(
                LogTask("shower", "Doccia", 10, 10, LogTask.DONE, timed),
                LogTask("breakfast", "Colazione", 15, breakfast, if (breakfast == null) LogTask.OPEN else LogTask.DONE, timed),
                LogTask("bag", "Borsa", 5, null, bag, during = bagDuring),
            ),
        )
    }

    @Test fun overviewCountsOnlyFollowedMorningsForLateness() {
        val logs = listOf(morning(1, late = 6), morning(2), morning(3, late = 10), MorningLog(today - 4, millis(today - 4, 6, 30), millis(today - 4, 6, 40), 1, null, null))
        val o = MorningStats.compute(logs, zone).overview
        assertEquals(4, o.mornings)
        assertEquals(3, o.followed)
        assertEquals(2, o.late)
        assertEquals(1, o.onTime)
        assertEquals(8, o.avgLateMinutes)
        assertEquals(1f / 3f, o.onTimeRate!!, 0.001f)
    }

    @Test fun pointsCarryWakeStopAndLostMinutes() {
        val p = MorningStats.compute(listOf(morning(1, stopAfter = 25)), zone).points.single()
        assertEquals(6 * 60 + 30, p.wakeMinute)
        assertEquals(6 * 60 + 55, p.stopMinute)
        assertEquals(25, p.lostMinutes)
    }

    @Test fun taskStatsUseOnlyKnownDurations() {
        val logs = (1..6).map { morning(it, late = if (it <= 3) 5 else 0, breakfast = if (it == 6) null else 22) }
        val b = MorningStats.compute(logs, zone).tasks.first { it.uid == "breakfast" }
        assertEquals(6, b.appearances)
        assertEquals(5, b.observations) // the sixth was not known
        assertEquals(22f, b.avgActualMin, 0.001f)
        assertEquals(1f, b.overrunRate, 0.001f)
        assertEquals(7f, b.lateContributionMin!!, 0.001f)
    }

    @Test fun noSuggestionsBeforeSevenFollowedMornings() {
        val logs = (1..6).map { morning(it) }
        assertTrue(MorningStats.suggestions(logs, today).isEmpty())
    }

    @Test fun anActivityThatOverrunsGetsAnExtendSuggestionRoundedUp() {
        val logs = (1..8).map { morning(it, breakfast = 21) }
        val s = MorningStats.suggestions(logs, today).filterIsInstance<Suggestion.Extend>().single()
        assertEquals("breakfast", s.uid)
        assertEquals(15, s.currentMin)
        assertEquals(25, s.suggestedMin) // 21 rounded up to 5
        assertEquals(8, s.observations)
    }

    @Test fun timesRecordedBefore514AreNotTrustedBySuggestions() {
        // Same overrun as above, but logged by an older version (no "timed" mark): late, bunched ticks made those times up
        val logs = (1..8).map { morning(it, breakfast = 21, timed = null) }
        assertTrue(MorningStats.suggestions(logs, today).filterIsInstance<Suggestion.Extend>().isEmpty())
    }

    @Test fun anActivityOnTimeGetsNoSuggestion() {
        val logs = (1..8).map { morning(it, breakfast = 14) }
        assertTrue(MorningStats.suggestions(logs, today).filterIsInstance<Suggestion.Extend>().isEmpty())
    }

    @Test fun aBadWeekdayIsFlagged() {
        // today is a Monday: every Monday late, the other days on time
        val mondays = listOf(7L, 14, 21, 28).map { morning(it.toInt(), late = 8) }
        val others = (1..6).map { morning(it) } + listOf(8, 9, 10, 11).map { morning(it) }
        val s = MorningStats.suggestions(mondays + others, today).filterIsInstance<Suggestion.Weekday>()
        assertEquals(DayOfWeek.MONDAY, LocalDate.ofEpochDay(today).dayOfWeek)
        assertEquals(listOf(DayOfWeek.MONDAY), s.map { it.day })
        assertEquals(4, s.single().late)
    }

    @Test fun anAlwaysSkippedActivityAndSnoozingAreFlagged() {
        val logs = (1..8).map { morning(it, bag = LogTask.SKIPPED, stopAfter = 20) }
        val s = MorningStats.suggestions(logs, today)
        assertEquals("bag", s.filterIsInstance<Suggestion.Skipped>().single().uid)
        assertEquals(20, s.filterIsInstance<Suggestion.Snoozing>().single().avgLostMinutes)
    }

    @Test fun suggestionIdsChangeWithTheValueSoAClosedOneReturnsOnlyWhenItChanges() {
        val a = MorningStats.suggestions((1..8).map { morning(it, breakfast = 21) }, today).first()
        val sameAgain = MorningStats.suggestions((1..8).map { morning(it, breakfast = 21) }, today).first()
        val worse = MorningStats.suggestions((1..8).map { morning(it, breakfast = 31) }, today).first()
        assertEquals(a.id, sameAgain.id)
        assertNotEquals(a.id, worse.id)
    }

    @Test fun oldMorningsDoNotCountForSuggestions() {
        val logs = (70..80).map { morning(it, breakfast = 25) }
        assertTrue(MorningStats.suggestions(logs, today).isEmpty())
    }

    @Test fun csvDefusesCellsThatLookLikeFormulas() {
        val log = morning(1).copy(routineName = "=HYPERLINK(\"x\")", tasks = listOf(LogTask("a", "+cmd", 5, 5, LogTask.DONE)))
        val row = MorningStats.csv(listOf(log), zone).lines()[1]
        assertTrue(row.contains(",\"'=HYPERLINK(\"\"x\"\")\","))
        assertTrue(row.contains(",'+cmd,"))
    }

    @Test fun csvHasOneRowPerActivityAndEscapes() {
        val csv = MorningStats.csv(listOf(morning(1, late = 4).copy(routineName = "Lavoro, base")), zone).lines()
        assertEquals(1 + 3 + 1, csv.size) // header, three activities, trailing empty line
        assertTrue(csv[1].startsWith("${LocalDate.ofEpochDay(today - 1)},\"Lavoro, base\",06:30,06:33,0,late,4,"))
        assertTrue(csv[2].endsWith("Colazione,15,20,done"))
        assertTrue(csv[3].endsWith("Borsa,5,,done"))
    }
    @Test fun anActivityAlwaysTickedDuringAnotherGetsABlockSuggestion() {
        val logs = (1..8).map { morning(it, bag = LogTask.DONE, bagDuring = "shower") }
        val s = MorningStats.suggestions(logs, today).filterIsInstance<Suggestion.Block>().single()
        assertEquals("bag", s.uid)
        assertEquals("shower", s.hostUid)
        assertEquals(8, s.count)
    }

    @Test fun aFewTicksDuringAnotherAreNotABlock() {
        val logs = (1..8).map { morning(it, bagDuring = if (it <= 3) "shower" else null) }
        assertTrue(MorningStats.suggestions(logs, today).filterIsInstance<Suggestion.Block>().isEmpty())
    }
}

class SnoozeBucketsTest {
    private fun m(day: Long, snoozes: Int, late: Boolean) = MorningLog(
        day, 0, 0, snoozes, null, null, 0, if (late) LogOutcome.LATE else LogOutcome.ON_TIME, if (late) 60_000 else 0, 0,
    )

    @Test fun groupsFollowedMorningsBySnoozesAndCountsLate() {
        val logs = listOf(m(1, 0, false), m(2, 0, false), m(3, 1, true), m(4, 2, false), m(5, 3, true), m(6, 5, true))
        val b = MorningStats.compute(logs).snoozeBuckets
        assertEquals(listOf(0, 1, 3), b.map { it.label })
        assertEquals(listOf(2, 2, 2), b.map { it.followed })
        assertEquals(listOf(0, 1, 2), b.map { it.late })
    }
}
