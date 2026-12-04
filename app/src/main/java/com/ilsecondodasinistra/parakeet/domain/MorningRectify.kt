package com.ilsecondodasinistra.parakeet.domain

/**
 * Putting a morning right after the fact: "I did make it" or "I left at X, and I did these too". The activities set
 * right become DONE without a duration (the time they took is not known, and the statistics skip them), and the
 * morning closes as of the time of leaving.
 */
object MorningRectify {
    /** Only the mornings of the last days: the memory of an older one is not reliable. */
    const val DAYS = 7

    /** A followed morning of the last [DAYS] days that closed late or with activities left open. */
    fun canRectify(log: MorningLog, todayEpochDay: Long): Boolean =
        log.followed && log.exitAtMillis != null && log.epochDay >= todayEpochDay - DAYS &&
            (log.late || log.tasks.any { it.status == LogTask.OPEN })

    /** The activities that can be ticked: the ones left open. */
    fun openTasks(log: MorningLog): List<LogTask> = log.tasks.filter { it.status == LogTask.OPEN }

    /**
     * [log] as it was after all: the activities of [doneUids] (null = all of them) that were open are done, and the morning ended when the
     * user left, [leftAtMillis] (null or before the exit = on time, at the exit). The result is final: the live
     * session does not close it again.
     */
    fun apply(log: MorningLog, leftAtMillis: Long?, doneUids: Set<String>?): MorningLog {
        val exit = log.exitAtMillis ?: return log
        val leftAt = maxOf(leftAtMillis ?: exit, exit)
        val late = leftAt - exit
        return log.copy(
            tasks = log.tasks.map { if (it.status == LogTask.OPEN && (doneUids == null || it.uid in doneUids)) it.copy(status = LogTask.DONE, actualMin = null) else it },
            outcome = if (late > 0) LogOutcome.LATE else LogOutcome.ON_TIME,
            lateMillis = late,
            finishedAtMillis = leftAt,
        )
    }
}
