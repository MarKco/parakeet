package com.ilsecondodasinistra.parakeet

import com.ilsecondodasinistra.parakeet.domain.ErodingArgb
import com.ilsecondodasinistra.parakeet.domain.LateArgb
import com.ilsecondodasinistra.parakeet.domain.StepColors
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction.ALONGSIDE
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction.DEFER
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction.DONE
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction.DETACH
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction.LEAVE
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction.OMIT
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction.SKIP
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction.REVIVE
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction.START
import com.ilsecondodasinistra.parakeet.domain.PostWakeEvent
import com.ilsecondodasinistra.parakeet.domain.PostWakeTimeline
import com.ilsecondodasinistra.parakeet.domain.StepStatus
import com.ilsecondodasinistra.parakeet.domain.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class PostWakeTimelineTest {

    // Doccia 15 + Colazione 20 + Vestirsi 10 = 45 min: wake 07:00, exit 07:45, Tuesday 17 Nov 2026
    private val tasks = listOf(Task(1, "Doccia", 15, true), Task(2, "Colazione", 20, true), Task(3, "Vestirsi", 10, true))
    private val wake = at(7, 0)
    private val exit = at(7, 45)
    private val minute = 60_000L

    private fun at(h: Int, m: Int, s: Int = 0): Long =
        LocalDateTime.of(2026, 11, 17, h, m, s).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun compute(now: Long, vararg events: PostWakeEvent) =
        PostWakeTimeline.compute(wake, exit, tasks, events.toList(), now)

    @Test fun onTimeThereIsNoMarginAndNoLateness() {
        val t = compute(at(7, 10))
        assertEquals(listOf(StepStatus.CURRENT, StepStatus.UPCOMING, StepStatus.UPCOMING), t.steps.map { it.status })
        assertEquals(0L, t.marginMillis)
        assertEquals(0L, t.overflowMillis)
        assertFalse(t.steps[0].overrun)
        assertEquals(at(7, 15), t.nextBoundaryMillis) // the current task passes its time
    }

    @Test fun nothingMovesOnByItself() {
        // 07:20: Doccia was planned until 07:15 but nobody said "done": it is still current and keeps growing
        val t = compute(at(7, 20))
        assertEquals(StepStatus.CURRENT, t.steps[0].status)
        assertTrue(t.steps[0].overrun)
        assertEquals(wake, t.steps[0].startMillis)
        assertEquals(at(7, 20), t.steps[0].endMillis)
        assertEquals(at(7, 15), t.steps[0].plannedEndMillis)
        // the later slots are pushed forward and the last one no longer ends before the exit
        assertEquals(at(7, 20), t.steps[1].startMillis)
        assertEquals(at(7, 50), t.steps[2].endMillis)
        assertTrue(t.steps[2].beyondExit)
        assertFalse(t.steps[1].beyondExit)
        assertEquals(5 * minute, t.overflowMillis)
        assertEquals(0L, t.marginMillis)
        assertEquals(exit, t.nextBoundaryMillis) // past its time there is nothing left to wait for but the exit
    }

    @Test fun beforeWakeNothingIsCurrent() {
        val t = compute(at(6, 50))
        assertEquals(-1, t.currentIndex)
        assertEquals(List(3) { StepStatus.UPCOMING }, t.steps.map { it.status })
        assertEquals(wake, t.nextBoundaryMillis)
        assertFalse(t.canSkip)
    }

    @Test fun doneEarlyMovesTheUnusedTimeToTheMargin() {
        val t = compute(at(7, 8), PostWakeEvent(1, DONE, at(7, 5)))
        assertEquals(StepStatus.DONE, t.steps[0].status)
        assertEquals(at(7, 5), t.steps[0].endMillis)
        assertEquals(at(7, 5), t.steps[1].startMillis)
        assertEquals(at(7, 25), t.steps[1].endMillis)
        assertEquals(10 * minute, t.marginMillis)
        assertEquals(10, t.marginMinutes)
        assertEquals(0L, t.overflowMillis)
        assertEquals(1, t.eventCount)
    }

    @Test fun skipFreesTheTimeLikeDoneButIsNotDone() {
        val t = compute(at(7, 8), PostWakeEvent(1, SKIP, at(7, 5)))
        assertEquals(StepStatus.SKIPPED, t.steps[0].status)
        assertEquals(StepStatus.CURRENT, t.steps[1].status)
        assertEquals(10 * minute, t.marginMillis)
    }

    @Test fun runningLateEatsTheMarginBeforeItBecomesLateness() {
        // Doccia done at 07:05 leaves 10 min of margin; Colazione (until 07:25) is still going at 07:30
        val t = compute(at(7, 30), PostWakeEvent(1, DONE, at(7, 5)))
        assertTrue(t.steps[1].overrun)
        assertEquals(at(7, 30), t.steps[1].endMillis)
        assertEquals(at(7, 40), t.steps[2].endMillis)
        assertEquals(5 * minute, t.marginMillis)
        assertEquals(0L, t.overflowMillis)
        assertTrue(t.marginEroding)
        assertFalse(t.steps[2].beyondExit)
    }

    @Test fun theMarginRunningOutIsAMomentToWakeUpFor() {
        // Doccia done at 07:05 leaves 10 min of margin; Colazione is planned until 07:25 and the margin ends at 07:35
        val before = compute(at(7, 10), PostWakeEvent(1, DONE, at(7, 5)))
        assertEquals(at(7, 25), before.nextBoundaryMillis) // first the activity passes its time
        val over = compute(at(7, 30), PostWakeEvent(1, DONE, at(7, 5)))
        assertEquals(5 * minute, over.marginMillis)
        assertEquals(at(7, 35), over.nextBoundaryMillis) // then the margin runs out: lateness starts
    }

    @Test fun onceTheMarginIsGoneItIsLateness() {
        val t = compute(at(7, 40), PostWakeEvent(1, DONE, at(7, 5)))
        assertEquals(0L, t.marginMillis)
        assertEquals(5 * minute, t.overflowMillis)
        assertEquals(5, t.overflowMinutes)
        assertTrue(t.steps[2].beyondExit)
        assertFalse(t.marginEroding)
    }

    @Test fun deferKeepsTheMinutesStillNeeded() {
        // Doccia deferred at 07:05 after 5 of its 15 min: 10 min come back right after Colazione (they swap)
        val t = compute(at(7, 8), PostWakeEvent(1, DEFER, at(7, 5)))
        assertEquals(listOf("Doccia", "Colazione", "Doccia", "Vestirsi"), t.segments.map { it.task.name })
        assertEquals(StepStatus.DEFERRED, t.segments[0].status)
        assertEquals(at(7, 5), t.segments[0].endMillis)
        assertEquals(listOf("Colazione", "Doccia", "Vestirsi"), t.steps.map { it.task.name })
        assertEquals(0, t.currentIndex)
        val later = t.steps[1]
        assertTrue(later.postponed)
        assertEquals(at(7, 25), later.startMillis)
        assertEquals(at(7, 35), later.endMillis)
        assertEquals(0L, t.marginMillis)
        assertEquals(0L, t.overflowMillis) // the scale never changes
    }

    @Test fun deferKeepsTheColourOfTheOriginalPosition() {
        val t = compute(at(7, 8), PostWakeEvent(1, DEFER, at(7, 5)))
        assertEquals(listOf(0, 1, 0, 2), t.segments.map { it.colorIndex })
    }

    @Test fun deferNeverQueuesLessThanFiveMinutes() {
        // 13 of 15 min used: 2 would be left, 5 are queued
        val short = compute(at(7, 14), PostWakeEvent(1, DEFER, at(7, 13)))
        assertEquals(5 * minute, short.steps[1].let { it.endMillis - it.startMillis })
    }

    @Test fun deferAfterOverrunQueuesFiveMinutesAndAddsToTheLateness() {
        // Doccia (15 min) deferred at 07:20: nothing was left, 5 min are queued after Colazione
        val t = compute(at(7, 22), PostWakeEvent(1, DEFER, at(7, 20)))
        assertEquals(listOf("Colazione", "Doccia", "Vestirsi"), t.steps.map { it.task.name })
        val later = t.steps[1]
        assertEquals(at(7, 40), later.startMillis)
        assertEquals(at(7, 45), later.endMillis)
        assertEquals(10 * minute, t.overflowMillis)
    }

    @Test fun aShortTaskIsNotStretchedToTheMinimum() {
        val quick = listOf(Task(1, "Vitamine", 3, true), Task(2, "Colazione", 20, true))
        val t = PostWakeTimeline.compute(wake, wake + 23 * minute, quick, listOf(PostWakeEvent(1, DEFER, wake)), wake + minute)
        assertEquals(3 * minute, t.steps.last().let { it.endMillis - it.startMillis })
    }

    @Test fun deferAfterEarlyFinishStillFitsInFull() {
        // Doccia done at 07:05 (10 min of margin), Colazione deferred at 07:10 after 5 of 20 min: 15 come back
        val t = compute(at(7, 12), PostWakeEvent(1, DONE, at(7, 5)), PostWakeEvent(2, DEFER, at(7, 10)))
        assertEquals(listOf("Doccia", "Colazione", "Vestirsi", "Colazione"), t.segments.map { it.task.name })
        val later = t.steps.last()
        assertEquals(at(7, 20), later.startMillis)
        assertEquals(at(7, 35), later.endMillis)
        assertEquals(10 * minute, t.marginMillis)
    }

    @Test fun aTaskCanBePutOffMoreThanOnce() {
        val t = compute(at(7, 12), PostWakeEvent(1, DEFER, at(7, 5)), PostWakeEvent(2, DEFER, at(7, 10)))
        // Doccia swaps with Colazione, then Colazione swaps with Doccia back: the second "later" undoes the first
        assertEquals(listOf("Doccia", "Colazione", "Vestirsi"), t.steps.map { it.task.name })
        assertEquals(StepStatus.CURRENT, t.steps[0].status)
        assertEquals(2, t.eventCount)
    }

    @Test fun startingAnotherPausesTheCurrentOneAndKeepsTheListStill() {
        // At 07:05 Doccia (5 of 15 min used) is paused to start Vestirsi
        val t = compute(at(7, 8), PostWakeEvent(1, START, at(7, 5), 3))
        assertEquals(listOf("Doccia", "Vestirsi", "Doccia", "Colazione"), t.segments.map { it.task.name })
        assertEquals(StepStatus.DEFERRED, t.segments[0].status)
        assertEquals(StepStatus.CURRENT, t.segments[1].status)
        assertEquals(at(7, 5), t.segments[1].startMillis)
        assertEquals(listOf(0, 2, 0, 1), t.segments.map { it.colorIndex })
        // The list does not move
        assertEquals(listOf("Doccia", "Colazione", "Vestirsi"), t.steps.map { it.task.name })
        assertEquals(2, t.currentIndex)
        assertEquals(StepStatus.UPCOMING, t.steps[0].status)
        assertEquals(10 * minute, t.steps[0].let { it.endMillis - it.startMillis })
        assertEquals(1, t.eventCount)
    }

    @Test fun aPausedTaskCanBeResumedAndKeepsItsMinutes() {
        val t = compute(at(7, 20), PostWakeEvent(1, START, at(7, 5), 3), PostWakeEvent(3, START, at(7, 10), 1))
        // Vestirsi's rest goes back after Colazione, its place in the original order
        assertEquals(listOf("Doccia", "Vestirsi", "Doccia", "Colazione", "Vestirsi"), t.segments.map { it.task.name })
        assertEquals(StepStatus.CURRENT, t.segments[2].status)
        assertEquals(listOf("Doccia", "Colazione", "Vestirsi"), t.steps.map { it.task.name })
        assertEquals(0, t.currentIndex)
        assertEquals(2, t.eventCount)
    }

    @Test fun startedEventsRoundTrip() {
        val events = listOf(PostWakeEvent(1, START, 1000L, 3), PostWakeEvent(3, DONE, 2000L))
        assertEquals(events, PostWakeTimeline.decode(PostWakeTimeline.encode(events)))
        assertTrue(PostWakeTimeline.decode("1:T:1000").isEmpty())
    }

    @Test fun anEventNeverEndsTheSlotItOpened() {
        // "later" on the last task: it gets a second slot and the same event must not end that one too
        val t = compute(
            at(7, 25),
            PostWakeEvent(1, DONE, at(7, 5)), PostWakeEvent(2, DONE, at(7, 20)), PostWakeEvent(3, DEFER, at(7, 22)),
        )
        assertEquals(2, t.segments.count { it.task.id == 3L })
        assertEquals(StepStatus.CURRENT, t.steps.last().status)
        assertEquals(at(7, 22), t.steps.last().startMillis)
    }

    @Test fun deferAndSkipOnlyWhenTheyMakeSense() {
        assertTrue(compute(at(7, 10)).canDefer) // others wait behind Doccia
        assertTrue(compute(at(7, 10)).canSkip)
        val last = compute(at(7, 30), PostWakeEvent(1, DONE, at(7, 5)), PostWakeEvent(2, DONE, at(7, 25)))
        assertEquals(StepStatus.CURRENT, last.current?.status)
        assertFalse(last.canDefer) // Vestirsi is the last one
        assertTrue(last.canSkip)
    }

    @Test fun eventsOutOfTurnAreIgnored() {
        // "done" of Colazione while Doccia is current, and a second "done" on Doccia: only the first on Doccia counts
        val t = compute(
            at(7, 10),
            PostWakeEvent(2, DONE, at(7, 3)),
            PostWakeEvent(1, DONE, at(7, 4)),
            PostWakeEvent(1, DONE, at(7, 9)),
        )
        assertEquals(StepStatus.DONE, t.steps[0].status)
        assertEquals(at(7, 4), t.steps[0].endMillis)
        assertEquals(StepStatus.CURRENT, t.steps[1].status)
        assertEquals(1, t.eventCount)
    }

    @Test fun everythingDoneEarlyLeavesAllTheMarginAtTheEnd() {
        val t = compute(
            at(7, 20),
            PostWakeEvent(1, DONE, at(7, 5)), PostWakeEvent(2, DONE, at(7, 12)), PostWakeEvent(3, DONE, at(7, 15)),
        )
        assertTrue(t.allResolved)
        assertEquals(-1, t.currentIndex)
        assertEquals(30 * minute, t.marginMillis)
        assertEquals(exit, t.nextBoundaryMillis)
        assertFalse(t.exitDue)
        assertFalse(t.canSkip)
    }

    @Test fun afterTheExitOnlyTheClockIsLeft() {
        val t = compute(at(7, 50))
        assertTrue(t.exitDue)
        assertNull(t.nextBoundaryMillis)
        assertEquals(0L, t.remainingToExitMillis)
    }

    @Test fun demoScaleSpeedsUpTheClock() {
        // 1 minute = 5 seconds: Doccia (15 min) is planned for 75 s, so at 80 s it has run over
        val t = PostWakeTimeline.compute(wake, wake + 45 * 5_000, tasks, emptyList(), wake + 80_000, msPerMinute = 5_000)
        assertEquals(StepStatus.CURRENT, t.steps[0].status)
        assertTrue(t.steps[0].overrun)
        assertEquals(1, t.overflowMinutes) // 5 s late = under one demo minute, rounded up
    }

    // A planned cushion of 5 min: the morning is 45 min of activities + 5 min of cushion, exit at 07:50
    private fun withCushion(now: Long, vararg events: PostWakeEvent) =
        PostWakeTimeline.compute(wake, at(7, 50), tasks, events.toList(), now, bufferMillis = 5 * minute)

    @Test fun aPlannedCushionIsMarginFromTheStart() {
        val t = withCushion(at(7, 10))
        assertEquals(5 * minute, t.marginMillis)
        assertEquals(5 * minute, t.bufferMillis)
        assertEquals(0L, t.gainedMillis) // nothing gained yet: the cushion was planned
        assertEquals(0L, t.overflowMillis)
    }

    @Test fun runningOverUsesTheCushionWithoutLateness() {
        // Doccia (until 07:15) still going at 07:18: 3 min over, the cushion goes from 5 to 2
        val t = withCushion(at(7, 18))
        assertEquals(2 * minute, t.marginMillis)
        assertEquals(0L, t.overflowMillis)
        assertTrue(t.marginEroding)
    }

    @Test fun lateOnlyOnceTheCushionIsGone() {
        val t = withCushion(at(7, 21))
        assertEquals(0L, t.marginMillis)
        assertEquals(1 * minute, t.overflowMillis)
        // and the moment it runs out is a moment to wake up for
        assertEquals(at(7, 20), withCushion(at(7, 18)).nextBoundaryMillis)
    }

    @Test fun gainedIsWhatIsAboveTheCushion() {
        // Doccia done 10 min early: 5 planned + 10 gained
        val t = withCushion(at(7, 8), PostWakeEvent(1, DONE, at(7, 5)))
        assertEquals(15 * minute, t.marginMillis)
        assertEquals(10 * minute, t.gainedMillis)
        assertEquals(10, t.gainedMinutes)
    }

    @Test fun theColoursOfTheStatusAreNeverThoseOfAnActivity() {
        assertTrue(ErodingArgb !in StepColors)
        assertTrue(LateArgb !in StepColors)
    }

    @Test fun withoutACushionNothingChanges() {
        val t = compute(at(7, 10))
        assertEquals(0L, t.bufferMillis)
        assertEquals(t.marginMillis, t.gainedMillis)
    }

    // Snooze: the alarm was due at 07:00 and stopped later. The cushion is 5 min, the activities 45 min, exit 07:50.
    private fun snoozed(stoppedAt: Long, now: Long, vararg events: PostWakeEvent) =
        PostWakeTimeline.compute(wake, at(7, 50), tasks, events.toList(), now, bufferMillis = 5 * minute, startAtMillis = stoppedAt)

    @Test fun aSnoozeLongerThanTheCushionIsLatenessAtOnce() {
        // 10 min of snooze, 5 min of cushion: late by 5 from the very first moment
        val t = snoozed(at(7, 10), at(7, 12))
        assertEquals(5 * minute, t.overflowMillis)
        assertEquals(0L, t.marginMillis)
        assertEquals(at(7, 10), t.startAtMillis)
    }

    @Test fun theFirstActivityKeepsAllItsMinutesAfterASnooze() {
        val t = snoozed(at(7, 10), at(7, 12))
        assertEquals(at(7, 10), t.steps[0].startMillis)
        assertEquals(at(7, 25), t.steps[0].plannedEndMillis) // the full 15 min, from the stop
        assertFalse(t.steps[0].overrun)
    }

    @Test fun aShortSnoozeOnlyUsesPartOfTheCushion() {
        val t = snoozed(at(7, 3), at(7, 5))
        assertEquals(2 * minute, t.marginMillis)
        assertEquals(0L, t.overflowMillis)
        assertEquals(0L, t.gainedMillis)
    }

    @Test fun noSnoozeStartsAtTheWakeUp() {
        assertEquals(withCushion(at(7, 10)).marginMillis, snoozed(wake, at(7, 10)).marginMillis)
        // a stop "before" the wake-up (clock oddities) never moves the start earlier
        assertEquals(wake, snoozed(at(6, 59), at(7, 10)).startAtMillis)
    }

    @Test fun finishingEarlyAfterASnoozeStillCountsFromTheStop() {
        // stopped at 07:03, Doccia done at 07:08 (5 of its 15 min): 10 min go back to the cushion (5 - 3 + 10)
        val t = snoozed(at(7, 3), at(7, 10), PostWakeEvent(1, DONE, at(7, 8)))
        assertEquals(12 * minute, t.marginMillis)
        assertEquals(7 * minute, t.gainedMillis)
    }

    @Test fun theWaterOfLatenessIsAFractionOfThirtyMinutes() {
        assertEquals(0f, compute(at(7, 10)).lateWaterLevel, 0.0001f) // on time
        assertEquals(0f, withCushion(at(7, 18)).lateWaterLevel, 0.0001f) // the cushion absorbs it: dry
        // 3 min over the exit: 3 of 30
        assertEquals(0.1f, snoozed(at(7, 8), at(7, 9)).lateWaterLevel, 0.0001f)
    }

    @Test fun theWaterStopsAtThirtyMinutes() {
        // stopped at 07:35 for a 45 min plan with the exit at 07:45: 35 min late
        val late = PostWakeTimeline.compute(wake, exit, tasks, emptyList(), at(7, 36), startAtMillis = at(7, 35))
        assertEquals(35 * minute, late.overflowMillis)
        assertEquals(1f, late.lateWaterLevel, 0.0001f) // more than 30 min late: full, not more
    }

    @Test fun theWaterFollowsTheDemoScale() {
        // 1 minute = 5 seconds: 6 demo seconds are not 6 minutes, so the level is judged in demo minutes
        val t = PostWakeTimeline.compute(
            wake, wake + 45 * 5_000, tasks, emptyList(), wake + 20_000, msPerMinute = 5_000, startAtMillis = wake + 15_000,
        )
        assertEquals(15_000L, t.overflowMillis) // 3 demo minutes
        assertEquals(3f / 30f, t.lateWaterLevel, 0.01f)
    }

    @Test fun eventsRoundTripThroughTheStringFormat() {
        val events = listOf(PostWakeEvent(1, DONE, 1000L), PostWakeEvent(7, DEFER, 2000L), PostWakeEvent(9, SKIP, 3000L))
        assertEquals(events, PostWakeTimeline.decode(PostWakeTimeline.encode(events)))
        assertTrue(PostWakeTimeline.decode(null).isEmpty())
        assertTrue(PostWakeTimeline.decode("garbage;1:Z:5;a:D:1").isEmpty())
    }

    @Test fun aSkippedTaskComesBackAtItsPlaceWithItsWholeDuration() {
        // Colazione (2) skipped at 07:15 (it was current from 07:15 after Doccia done), brought back at 07:16: Vestirsi is current
        val t = compute(
            at(7, 17),
            PostWakeEvent(1, DONE, at(7, 15)), PostWakeEvent(2, SKIP, at(7, 15, 30)), PostWakeEvent(2, REVIVE, at(7, 16)),
        )
        // Vestirsi is current; Colazione is back in the original order, which puts it before Vestirsi (it will run after it in time)
        assertEquals(listOf(StepStatus.DONE, StepStatus.UPCOMING, StepStatus.CURRENT), t.steps.map { it.status })
        assertEquals(20 * minute, t.steps[1].plannedEndMillis - t.steps[1].startMillis)
        assertFalse(t.steps[1].postponed)
        assertEquals(3, t.eventCount) // done, skip and the revival all count
    }

    @Test fun reviveWhenEverythingWasResolvedBringsItBackAsCurrent() {
        val t = compute(
            at(7, 22),
            PostWakeEvent(1, DONE, at(7, 5)), PostWakeEvent(2, DONE, at(7, 10)), PostWakeEvent(3, SKIP, at(7, 12)),
            PostWakeEvent(3, REVIVE, at(7, 13)),
        )
        assertFalse(t.allResolved)
        assertEquals(StepStatus.CURRENT, t.steps[2].status)
        assertEquals(at(7, 12), t.steps[2].startMillis) // it picks up where the plan had ended
        assertEquals(at(7, 22), t.steps[2].plannedEndMillis)
    }

    @Test fun reviveOfATaskThatIsNotSkippedIsIgnored() {
        val withRevive = compute(at(7, 10), PostWakeEvent(1, REVIVE, at(7, 5)))
        assertEquals(compute(at(7, 10)).steps.map { it.status }, withRevive.steps.map { it.status })
        assertEquals(3, withRevive.segments.size)
    }

    @Test fun aRevivedTaskCanBeSkippedAgain() {
        val t = compute(
            at(7, 30),
            PostWakeEvent(1, SKIP, at(7, 1)), PostWakeEvent(1, REVIVE, at(7, 2)),
            PostWakeEvent(2, START, at(7, 3), 1), PostWakeEvent(1, SKIP, at(7, 4)),
        )
        // back in the queue it waited behind the current one, then was started and skipped again
        assertEquals(StepStatus.SKIPPED, t.steps[0].status)
        assertEquals(StepStatus.CURRENT, t.steps[1].status)
    }

    @Test fun reviveSurvivesEncoding() {
        val events = listOf(PostWakeEvent(4, SKIP, 1000L), PostWakeEvent(4, REVIVE, 2000L))
        assertEquals(events, PostWakeTimeline.decode(PostWakeTimeline.encode(events)))
    }

    @Test fun doneAlongsideLeavesTheCurrentOneAndFreesItsTime() {
        // 07:05, during Doccia: Colazione was done meanwhile
        val t = compute(at(7, 10), PostWakeEvent(2, ALONGSIDE, at(7, 5)))
        assertEquals(listOf(StepStatus.CURRENT, StepStatus.DONE, StepStatus.UPCOMING), t.steps.map { it.status })
        assertTrue(t.steps[1].alongside)
        assertEquals(at(7, 15), t.steps[2].startMillis) // Vestirsi right after Doccia
        assertEquals(20 * minute, t.marginMillis) // Colazione's 20 minutes are now lead
        assertEquals(1, t.eventCount)
        // no time on the ring, and the margin arc still starts after the last real slot
        assertEquals(at(7, 25), t.segments.last().endMillis)
        assertTrue(t.canRevive(t.steps[1]))
    }

    @Test fun aTaskDoneAlongsideByMistakeComesBack() {
        val t = compute(at(7, 10), PostWakeEvent(2, ALONGSIDE, at(7, 5)), PostWakeEvent(2, REVIVE, at(7, 6)))
        assertEquals(listOf(StepStatus.CURRENT, StepStatus.UPCOMING, StepStatus.UPCOMING), t.steps.map { it.status })
        assertFalse(t.steps[1].alongside)
        assertEquals(0L, t.marginMillis)
    }

    @Test fun leavingTakesTheOpenOnesAsDone() {
        val t = compute(at(7, 31), PostWakeEvent(1, DONE, at(7, 15)), PostWakeEvent(2, LEAVE, at(7, 30)))
        assertTrue(t.allResolved)
        assertEquals(at(7, 30), t.leftAtMillis)
        assertEquals(listOf(StepStatus.DONE, StepStatus.DONE, StepStatus.DONE), t.steps.map { it.status })
        assertFalse(t.steps[1].atLeave) // the current one is just done, at the time of leaving
        assertTrue(t.steps[2].atLeave)
        assertFalse(t.canRevive(t.steps[2]))
        assertFalse(t.canLeave)
    }

    @Test fun leavingIsPossibleUpToAnHourAfterTheExit() {
        assertTrue(compute(at(8, 44)).canLeave)
        assertFalse(compute(at(8, 45)).canLeave)
        assertFalse(compute(at(6, 55)).canLeave) // before the wake-up nothing is open yet
    }

    @Test fun newActionsSurviveEncoding() {
        val events = listOf(PostWakeEvent(4, ALONGSIDE, 1000L), PostWakeEvent(5, LEAVE, 2000L))
        assertEquals(events, PostWakeTimeline.decode(PostWakeTimeline.encode(events)))
    }

    // Blocks: Colazione (2) is done alongside Doccia (1), so the block takes 15 + 20 = 35 min, then Vestirsi 10 = 45 min;
    // exit 08:05: 20 min of lead
    private val blockExit = at(8, 5)
    private fun block(now: Long, vararg events: PostWakeEvent) =
        PostWakeTimeline.compute(wake, blockExit, tasks, events.toList(), now, alongside = setOf(2L))

    @Test fun anInnerActivityHasNoSlotAndWaitsForItsHead() {
        val t = block(at(7, 5))
        assertEquals(listOf(1L, 2L, 3L), t.steps.map { it.task.id })
        assertEquals(listOf(StepStatus.CURRENT, StepStatus.UPCOMING, StepStatus.UPCOMING), t.steps.map { it.status })
        assertEquals(1L, t.steps[1].innerOf)
        assertEquals(at(7, 35), t.steps[2].startMillis) // Vestirsi right after the block: Doccia 15 + Colazione 20
        assertEquals(35, t.steps[0].task.minutes) // the head shows what the whole block takes
        assertEquals(20 * minute, t.marginMillis)
        assertFalse(t.canDefer.not()) // Vestirsi is waiting: Doccia can be put off
        assertFalse(t.allResolved)
    }

    @Test fun anInnerActivityCanBeTickedAndUntickedWhileItsHeadRuns() {
        val ticked = block(at(7, 10), PostWakeEvent(2, ALONGSIDE, at(7, 5)))
        assertEquals(StepStatus.DONE, ticked.steps[1].status)
        assertTrue(ticked.steps[1].alongside)
        assertTrue(ticked.canRevive(ticked.steps[1]))
        val back = block(at(7, 10), PostWakeEvent(2, ALONGSIDE, at(7, 5)), PostWakeEvent(2, REVIVE, at(7, 6)))
        assertEquals(StepStatus.UPCOMING, back.steps[1].status)
        assertEquals(1L, back.steps[1].innerOf)
    }

    @Test fun whenTheHeadIsDoneTheUntickedInnerOnesAreDoneWithIt() {
        val t = block(at(7, 20), PostWakeEvent(1, DONE, at(7, 12)))
        assertEquals(listOf(StepStatus.DONE, StepStatus.DONE, StepStatus.CURRENT), t.steps.map { it.status })
        assertTrue(t.steps[1].alongside)
        assertEquals(at(7, 12), t.steps[2].startMillis)
    }

    @Test fun whenTheHeadIsSkippedTheInnerOnesBecomeActivitiesOfTheirOwn() {
        val t = block(at(7, 20), PostWakeEvent(1, SKIP, at(7, 12)))
        assertEquals(StepStatus.SKIPPED, t.steps[0].status)
        assertEquals(StepStatus.CURRENT, t.steps[1].status) // Colazione, with its own 20 minutes
        assertEquals(20 * minute, t.steps[1].plannedEndMillis - t.steps[1].startMillis)
        assertEquals(null, t.steps[1].innerOf)
        assertEquals(StepStatus.UPCOMING, t.steps[2].status)
    }

    @Test fun aTickedInnerOneStaysDoneWhenTheHeadIsSkipped() {
        val t = block(at(7, 20), PostWakeEvent(2, ALONGSIDE, at(7, 5)), PostWakeEvent(1, SKIP, at(7, 12)))
        assertEquals(StepStatus.DONE, t.steps[1].status)
        assertEquals(StepStatus.CURRENT, t.steps[2].status)
    }

    @Test fun puttingOffTheHeadTakesTheBlockAlong() {
        val t = block(at(7, 8), PostWakeEvent(1, DEFER, at(7, 6)))
        // Vestirsi first, then Doccia with its Colazione: the rows trade places as blocks
        assertEquals(listOf(3L, 1L, 2L), t.steps.map { it.task.id })
        assertEquals(StepStatus.CURRENT, t.steps[0].status)
        assertEquals(1L, t.steps[2].innerOf)
    }

    @Test fun leavingTakesTheBlockAsDoneToo() {
        val t = block(at(7, 30), PostWakeEvent(1, LEAVE, at(7, 29)))
        assertTrue(t.allResolved)
        assertEquals(listOf(StepStatus.DONE, StepStatus.DONE, StepStatus.DONE), t.steps.map { it.status })
    }

    @Test fun aBlockOfOneOrTheFirstActivityAsInnerIsJustAHead() {
        val t = PostWakeTimeline.compute(wake, exit, tasks, emptyList(), at(7, 5), alongside = setOf(1L))
        assertEquals(StepStatus.CURRENT, t.steps[0].status)
        assertEquals(null, t.steps[0].innerOf)
        assertEquals(45 * minute, t.steps.sumOf { it.plannedEndMillis - it.startMillis })
    }

    // Leaving and saying what was not done: Doccia (1) current at 07:10, Colazione (2) and Vestirsi (3) waiting
    @Test fun leavingWithSomeActivitiesNotDoneSkipsThose() {
        val t = compute(at(7, 50), PostWakeEvent(1, LEAVE, at(7, 50), notDone = setOf(1L, 3L)))
        assertEquals(listOf(StepStatus.SKIPPED, StepStatus.DONE, StepStatus.SKIPPED), t.steps.map { it.status })
        assertTrue(t.steps[1].atLeave) // the one not mentioned was done, at no time
        assertFalse(t.steps[2].atLeave)
        assertEquals(at(7, 50), t.leftAtMillis)
        assertTrue(t.allResolved)
    }

    @Test fun leavingWithNothingMentionedTakesEverythingAsDone() {
        val t = compute(at(7, 20), PostWakeEvent(1, LEAVE, at(7, 20)))
        assertEquals(listOf(StepStatus.DONE, StepStatus.DONE, StepStatus.DONE), t.steps.map { it.status })
    }

    @Test fun theLeaveEventKeepsItsNotDoneListInTheEncoding() {
        val events = listOf(PostWakeEvent(2, DONE, 1000L), PostWakeEvent(3, LEAVE, 2000L, notDone = setOf(5L, 3L)), PostWakeEvent(4, LEAVE, 3000L))
        val back = PostWakeTimeline.decode(PostWakeTimeline.encode(events))
        assertEquals(events, back)
        assertEquals("2:D:1000;3:E:2000:3,5;4:E:3000", PostWakeTimeline.encode(events))
    }

    @Test fun anInnerActivityNotDoneWhenLeavingIsSkippedWithItsBlock() {
        val t = PostWakeTimeline.compute(wake, at(8, 5), tasks, listOf(PostWakeEvent(1, LEAVE, at(7, 20), notDone = setOf(2L))), at(7, 30), alongside = setOf(2L))
        val colazione = t.steps.first { it.task.id == 2L }
        assertEquals(StepStatus.SKIPPED, colazione.status)
        assertEquals(1L, colazione.innerOf)
        assertEquals(StepStatus.DONE, t.steps.first { it.task.id == 3L }.status)
    }

    @Test fun anInnerActivitySkippedStaysInItsBlockAndCanComeBack() {
        val skipped = block(at(7, 10), PostWakeEvent(2, OMIT, at(7, 5)))
        assertEquals(StepStatus.SKIPPED, skipped.steps[1].status)
        assertEquals(1L, skipped.steps[1].innerOf)
        assertEquals(StepStatus.CURRENT, skipped.steps[0].status)
        assertTrue(skipped.canRevive(skipped.steps[1]))
        val back = block(at(7, 10), PostWakeEvent(2, OMIT, at(7, 5)), PostWakeEvent(2, REVIVE, at(7, 6)))
        assertEquals(StepStatus.UPCOMING, back.steps[1].status)
        // the head resolved: the skipped one stays skipped, it is not done with it
        val closed = block(at(7, 40), PostWakeEvent(2, OMIT, at(7, 5)), PostWakeEvent(1, DONE, at(7, 20)))
        assertEquals(StepStatus.SKIPPED, closed.steps[1].status)
    }

    @Test fun anInnerActivityPutOffBecomesAnActivityOfItsOwnRightAfterItsBlock() {
        val t = block(at(7, 10), PostWakeEvent(2, DETACH, at(7, 5)))
        assertEquals(listOf(1L, 2L, 3L), t.steps.map { it.task.id })
        assertEquals(15, t.steps[0].task.minutes) // the block is shorter by what left it
        assertNull(t.steps[1].innerOf)
        assertEquals(at(7, 15), t.steps[1].startMillis) // right after Doccia
        assertEquals(at(7, 35), t.steps[2].startMillis) // the plan lasts the same
        assertEquals(StepStatus.UPCOMING, t.steps[1].status)
    }

    @Test fun anActivityPutOffInTheMiddleOfABlockLeavesTheRestWithTheHead() {
        val four = tasks + Task(4, "Caffe", 5, true)
        val t = PostWakeTimeline.compute(wake, at(8, 30), four, listOf(PostWakeEvent(2, DETACH, at(7, 5))), at(7, 10), alongside = setOf(2L, 3L))
        // Doccia keeps Vestirsi; Colazione is on its own, after the block
        assertEquals(listOf(1L, 3L, 2L, 4L), t.steps.map { it.task.id })
        assertEquals(1L, t.steps[1].innerOf)
        assertNull(t.steps[2].innerOf)
        assertEquals(25, t.steps[0].task.minutes) // Doccia 15 + Vestirsi 10
    }

    @Test fun skipAndPutOffSurviveEncoding() {
        val events = listOf(PostWakeEvent(2, OMIT, 1000L), PostWakeEvent(3, DETACH, 2000L))
        assertEquals(events, PostWakeTimeline.decode(PostWakeTimeline.encode(events)))
    }

    // A group: its own head (no minutes) over Doccia 15 and Colazione 20, then Vestirsi 10; exit 08:05 (the group takes 35 min)
    private val head = Task(9, "Mattina", 0, true, group = true)
    private val groupTasks = listOf(head, tasks[0], tasks[1], tasks[2])
    private fun group(now: Long, vararg events: PostWakeEvent) =
        PostWakeTimeline.compute(wake, blockExit, groupTasks, events.toList(), now, alongside = setOf(1L, 2L))

    @Test fun theHeadOfAGroupTakesTheTimeOfItsActivities() {
        val t = group(at(7, 5))
        assertEquals(listOf(9L, 1L, 2L, 3L), t.steps.map { it.task.id })
        assertEquals(StepStatus.CURRENT, t.steps[0].status)
        assertEquals(35, t.steps[0].task.minutes)
        assertEquals(at(7, 35), t.steps[3].startMillis)
        assertEquals(20 * minute, t.marginMillis)
    }

    @Test fun theHeadIsDoneWhenTheLastActivityIsTickedAndTheTimeIsTheRealOne() {
        val half = group(at(7, 20), PostWakeEvent(1, ALONGSIDE, at(7, 10)))
        assertEquals(StepStatus.CURRENT, half.steps[0].status)
        val done = group(at(7, 25), PostWakeEvent(1, ALONGSIDE, at(7, 10)), PostWakeEvent(2, ALONGSIDE, at(7, 15)))
        assertEquals(StepStatus.DONE, done.steps[0].status)
        assertEquals(at(7, 15), done.steps[0].endMillis) // 20 min early: the time not used goes to the margin
        assertEquals(StepStatus.CURRENT, done.steps[3].status)
        assertEquals(at(7, 15), done.steps[3].startMillis)
        assertEquals(StepStatus.DONE, done.steps[1].status)
    }

    @Test fun skippingTheLastOneAlsoClosesTheGroupAndUntickingReopensIt() {
        val closed = group(at(7, 25), PostWakeEvent(1, ALONGSIDE, at(7, 10)), PostWakeEvent(2, OMIT, at(7, 15)))
        assertEquals(StepStatus.DONE, closed.steps[0].status)
        assertEquals(StepStatus.SKIPPED, closed.steps[2].status)
        val reopened = group(at(7, 25), PostWakeEvent(1, ALONGSIDE, at(7, 10)), PostWakeEvent(2, ALONGSIDE, at(7, 15)), PostWakeEvent(2, REVIVE, at(7, 16)))
        assertEquals(StepStatus.CURRENT, reopened.steps[0].status)
        assertEquals(StepStatus.UPCOMING, reopened.steps[2].status)
    }

    @Test fun skippingTheHeadSkipsEverythingNotTicked() {
        val t = group(at(7, 20), PostWakeEvent(1, ALONGSIDE, at(7, 10)), PostWakeEvent(9, SKIP, at(7, 12)))
        assertEquals(StepStatus.SKIPPED, t.steps[0].status)
        assertEquals(StepStatus.DONE, t.steps[1].status) // ticked: stays done
        assertEquals(StepStatus.SKIPPED, t.steps[2].status) // not ticked: skipped with the group, not an activity of its own
        assertEquals(9L, t.steps[2].innerOf)
    }

    @Test fun aGroupWhoseActivitiesAreAllDoneBeforeItsTurnIsDoneAtOnce() {
        // Doccia is current at 07:00, so give the group a predecessor: Vestirsi first, the group later
        val reordered = listOf(tasks[2], head, tasks[0], tasks[1])
        val t = PostWakeTimeline.compute(
            wake, blockExit, reordered,
            listOf(PostWakeEvent(1, ALONGSIDE, at(7, 2)), PostWakeEvent(2, ALONGSIDE, at(7, 3))), at(7, 5), alongside = setOf(1L, 2L),
        )
        assertEquals(StepStatus.CURRENT, t.steps[0].status) // Vestirsi, 10 min
        assertEquals(StepStatus.DONE, t.steps[1].status)
        assertEquals(at(7, 10), t.steps[1].startMillis) // no time for the group any more
        assertEquals(at(7, 10), t.steps[1].endMillis)
    }
}
