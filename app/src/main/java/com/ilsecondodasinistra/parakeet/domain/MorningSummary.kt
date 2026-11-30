package com.ilsecondodasinistra.parakeet.domain

/** What the summary of a morning says, as data: the text is built by the UI layer from the strings. */
sealed interface MorningSummary {
    /** The plan closed [earlyMinutes] before the exit (0 = just in time). */
    data class OnTime(val earlyMinutes: Int) : MorningSummary

    /** Late by [lateMinutes]; [culprit] is the activity that was still open or went over its time the most. */
    data class Late(val lateMinutes: Int, val culprit: String?, val stillOpen: Boolean) : MorningSummary

    companion object {
        fun of(log: MorningLog): MorningSummary? = when (log.outcome) {
            LogOutcome.ON_TIME -> OnTime(((log.earlyMillis ?: 0) / 60_000L).toInt())
            LogOutcome.LATE -> {
                val open = log.tasks.firstOrNull { it.status == LogTask.OPEN }
                val over = log.tasks.filter { it.actualMin != null && it.actualMin > it.plannedMin }.maxByOrNull { it.actualMin!! - it.plannedMin }
                Late(((log.lateMillis + 59_999L) / 60_000L).toInt(), (open ?: over)?.name, open != null)
            }
            else -> null
        }
    }
}
