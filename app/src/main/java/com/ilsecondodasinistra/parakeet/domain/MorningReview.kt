package com.ilsecondodasinistra.parakeet.domain

/** How one activity of a morning went against its time. [delta] is in minutes (negative = ahead). */
sealed interface TaskVerdict {
    data class Early(val delta: Int) : TaskVerdict
    data object OnTime : TaskVerdict
    data class Over(val delta: Int) : TaskVerdict
    data object Skipped : TaskVerdict
    /** Done, but not timed: put right afterwards by the user. */
    data object Unrecorded : TaskVerdict

    /** Not touched (or still running at the exit): its time is not known. */
    data object Untouched : TaskVerdict
}

data class ReviewTask(val task: LogTask, val verdict: TaskVerdict)

/** A morning against the ones before it: positive = worse than usual. Minutes, rounded. */
data class VersusAverage(val lateDelta: Int, val lostDelta: Int?, val averageLate: Int, val mornings: Int)

data class Review(
    val tasks: List<ReviewTask>,
    /** Null until there are [MorningReview.MIN_MORNINGS] followed mornings in the window before this one. */
    val versusAverage: VersusAverage?,
    /** The activity that went over its time the most that morning, if any. */
    val worstTask: LogTask?,
    /** Followed mornings in a row, ending at this one, that closed on time (null below 2). */
    val onTimeStreak: Int?,
)

/** What to say about one morning of the history. Pure, so it can be tested. */
object MorningReview {
    const val MIN_MORNINGS = 5
    const val WINDOW_DAYS = 30
    private const val MIN_STREAK = 2

    fun of(log: MorningLog, all: List<MorningLog>): Review {
        val tasks = log.tasks.map { ReviewTask(it, verdict(it)) }
        val worst = log.tasks.filter { it.actualMin != null && it.actualMin > it.plannedMin }.maxByOrNull { it.actualMin!! - it.plannedMin }
        return Review(tasks, versusAverage(log, all), worst, streak(log, all))
    }

    fun verdict(t: LogTask): TaskVerdict = when {
        t.status == LogTask.SKIPPED -> TaskVerdict.Skipped
        t.status == LogTask.DONE && t.actualMin == null -> TaskVerdict.Unrecorded
        t.actualMin == null -> TaskVerdict.Untouched
        t.actualMin < t.plannedMin -> TaskVerdict.Early(t.actualMin - t.plannedMin)
        t.actualMin > t.plannedMin -> TaskVerdict.Over(t.actualMin - t.plannedMin)
        else -> TaskVerdict.OnTime
    }

    private fun minutes(millis: Long) = ((millis + 59_999L) / 60_000L).toInt()

    /** Followed mornings in the [WINDOW_DAYS] days before [log] (not [log] itself): lateness counts 0 when on time. */
    private fun versusAverage(log: MorningLog, all: List<MorningLog>): VersusAverage? {
        if (!log.followed) return null
        val before = all.filter { it.followed && it.epochDay < log.epochDay && it.epochDay >= log.epochDay - WINDOW_DAYS }
        if (before.size < MIN_MORNINGS) return null
        val avgLate = before.sumOf { minutes(it.lateMillis) }.toFloat() / before.size
        val lostBefore = before.mapNotNull { it.lostMinutes }
        val lostDelta = log.lostMinutes?.takeIf { lostBefore.isNotEmpty() }?.let { Math.round(it - lostBefore.sum().toFloat() / lostBefore.size) }
        return VersusAverage(Math.round(minutes(log.lateMillis) - avgLate), lostDelta, Math.round(avgLate), before.size)
    }

    private fun streak(log: MorningLog, all: List<MorningLog>): Int? {
        if (!log.followed || log.late) return null
        val followed = all.filter { it.followed && it.epochDay <= log.epochDay }.sortedByDescending { it.epochDay }
        var n = 0
        for (m in followed) { if (m.late) break; n++ }
        return n.takeIf { it >= MIN_STREAK }
    }
}
