package com.ilsecondodasinistra.parakeet.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * One alarm at a given time, outside routines, activities and pauses: it rings once and is gone. It does not count as
 * the wake-up of its day, so the plan of that day goes on as usual, unless [only]: then the plan's alarm of that day
 * is silent. The plan itself is left as it is until the quick alarm rings, so cancelling it brings the plan back.
 */
data class QuickAlarm(val at: LocalDateTime, val only: Boolean = false) {

    /** [overrides] as they count while this alarm is set. */
    fun applyTo(overrides: Map<LocalDate, DayPlan>): Map<LocalDate, DayPlan> =
        if (only) overrides + (at.toLocalDate() to DayPlan.Skip(at.toLocalDate())) else overrides

    companion object {
        /** The next time it is [time]: later today, or tomorrow. */
        fun next(time: LocalTime, now: LocalDateTime): LocalDateTime =
            now.toLocalDate().atTime(time.withSecond(0).withNano(0)).let { if (it.isAfter(now)) it else it.plusDays(1) }

        /** `date-time` or `date-time|only`; null when [text] cannot be read. */
        fun decode(text: String): QuickAlarm? = runCatching {
            QuickAlarm(LocalDateTime.parse(text.substringBefore('|')), text.endsWith("|only"))
        }.getOrNull()
    }

    fun encode(): String = "$at" + if (only) "|only" else ""
}
