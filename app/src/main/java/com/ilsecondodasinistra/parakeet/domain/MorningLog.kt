package com.ilsecondodasinistra.parakeet.domain

import kotlinx.serialization.Serializable

/** How a morning ended: [NONE] = no post-sveglia was followed (only the alarm was recorded). */
object LogOutcome {
    const val NONE = 0
    const val ON_TIME = 1
    const val LATE = 2
}

/**
 * One activity of a morning, as it was then (the catalog may change afterwards). [actualMin] is null when it is not
 * known: untouched, skipped, still running at the exit, done alongside another, taken as done when leaving, or ticked
 * less than a minute after it began (a burst of ticks, not a real time). It is never filled in with the planned time.
 * [status]: DONE, SKIPPED or OPEN. [timed] is written from 5.14 on: true when [actualMin] is a real measure. Older
 * rows have null, and the suggestions do not trust their times (they came from late and bunched ticks).
 */
@Serializable
data class LogTask(
    val uid: String, val name: String, val plannedMin: Int, val actualMin: Int? = null, val status: String = OPEN,
    val timed: Boolean? = null,
    /** uid of the activity that was current when this one was ticked as done alongside (not for the ones inside a block). */
    val during: String? = null,
    /** Inside a block (from 5.16): its minutes are already part of its head's [plannedMin], which is the whole block. */
    val inner: Boolean = false,
    /** The head of a group (5.19): its [plannedMin] is the sum of its activities'; no suggestion is made about it. */
    val group: Boolean = false,
) {
    /**
     * [actualMin] is a duration worth averaging: a measure, and not an outlier. An activity ticked long after its time
     * (the user did it, then opened the app to say so) has a "duration" that is the wait for the tick, so what is more
     * than twice the planned time and more than [LATE_TICK_MINUTES] over it does not count.
     */
    val trusted: Boolean get() = actualMin != null && actualMin <= maxOf(plannedMin * 2, plannedMin + LATE_TICK_MINUTES)

    companion object {
        /** A tick later than this after the planned end is taken as "said afterwards": its duration is not a measure. */
        const val LATE_TICK_MINUTES = 10
        const val DONE = "DONE"
        const val SKIPPED = "SKIPPED"
        const val OPEN = "OPEN"
    }
}

/** What is kept of one morning. One per date, the same on every device (the sync). */
data class MorningLog(
    val epochDay: Long,
    val wakeAtMillis: Long,
    val stopAtMillis: Long?,
    val snoozes: Int,
    val routineUid: String?,
    val routineName: String?,
    val exitAtMillis: Long? = null,
    val outcome: Int = LogOutcome.NONE,
    val lateMillis: Long = 0,
    val finishedAtMillis: Long? = null,
    val tasks: List<LogTask> = emptyList(),
    val updatedAt: Long = 0,
) {
    /** The morning was followed with the post-wake screen or notification. */
    val followed: Boolean get() = outcome != LogOutcome.NONE
    val late: Boolean get() = outcome == LogOutcome.LATE

    /** Minutes between the scheduled wake-up and Stop (snoozes and sleeping on). */
    val lostMinutes: Int? get() = stopAtMillis?.let { ((it - wakeAtMillis).coerceAtLeast(0) / 60_000L).toInt() }

    /** The minutes of the plan of that morning: what the activities not inside a block (and the blocks) took in all. */
    val plannedMinutes: Int get() = tasks.filter { !it.inner }.sumOf { it.plannedMin }

    /** The plan closed before the exit by this much, or null when it did not. */
    val earlyMillis: Long? get() = if (outcome == LogOutcome.ON_TIME && exitAtMillis != null && finishedAtMillis != null)
        (exitAtMillis - finishedAtMillis).coerceAtLeast(0) else null
}

/** Turns the timeline of a morning into the closing data of its log. Pure, so it can be tested. */
object MorningLogBuilder {

    /**
     * The timeline to close a morning with. A plan still open when [nowMillis] is past the exit is looked at as it was at
     * the exit: an unfinished activity keeps growing with the clock, so closing it hours later would record hours of delay.
     */
    fun settle(nowMillis: Long, exitMillis: Long, timelineAt: (Long) -> TimelineState): TimelineState {
        val now = timelineAt(nowMillis)
        return if (!now.allResolved && nowMillis > exitMillis) timelineAt(exitMillis) else now
    }

    /**
     * [base] with the outcome filled in, or null while the morning is still open (the plan is not closed and the exit
     * has not come). [uidOf] gives the stable identity of a catalog activity.
     */
    fun close(base: MorningLog, state: TimelineState, uidOf: (Long) -> String?): MorningLog? {
        val resolved = state.allResolved
        if (!resolved && !state.exitDue) return null
        val perMinute = state.msPerMinute
        val tasks = state.steps.map { step ->
            val actual = if (step.status == StepStatus.DONE && !step.alongside && !step.atLeave) {
                // A task that was paused and resumed has several slots: all of them are time spent on it
                val ms = state.segments.filter { it.task.id == step.task.id && it.status != StepStatus.CURRENT && it.status != StepStatus.UPCOMING }
                    .sumOf { (it.endMillis - it.startMillis).coerceAtLeast(0) }
                // Ticked less than a minute after it began: one of a burst of ticks, not how long it took
                if (ms < perMinute) null
                // Ticked long after its time: the user did it and told the app later, so the wait is not how long it took
                else if (ms > (step.task.minutes + LogTask.LATE_TICK_MINUTES) * perMinute) null
                else ((ms + perMinute / 2) / perMinute).toInt()
            } else null
            LogTask(
                uid = uidOf(step.task.id) ?: step.task.id.toString(), name = step.task.name, plannedMin = step.task.minutes, actualMin = actual,
                status = when (step.status) {
                    StepStatus.DONE -> LogTask.DONE
                    StepStatus.SKIPPED -> LogTask.SKIPPED
                    else -> LogTask.OPEN
                },
                timed = actual != null,
                during = step.during?.takeIf { step.alongside && !step.atLeave && step.innerOf == null }?.let { uidOf(it.id) },
                inner = step.innerOf != null,
                group = step.task.group,
            )
        }
        val finishedAt = if (resolved) state.leftAtMillis ?: state.segments.maxOfOrNull { it.endMillis } ?: state.startAtMillis else null
        val late = if (resolved) (finishedAt!! - state.exitAtMillis).coerceAtLeast(0) else state.overflowMillis
        val isLate = if (resolved) late > 0 else true
        return base.copy(
            exitAtMillis = state.exitAtMillis,
            outcome = if (isLate) LogOutcome.LATE else LogOutcome.ON_TIME,
            lateMillis = late,
            finishedAtMillis = finishedAt,
            tasks = tasks,
        )
    }
}
