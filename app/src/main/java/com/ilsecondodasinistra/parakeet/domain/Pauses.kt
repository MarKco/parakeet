package com.ilsecondodasinistra.parakeet.domain

import java.time.LocalDate
import java.time.LocalDateTime

/**
 * No alarms from [start] to [end], both included, whatever routines and one-time changes say. [rings]: days inside it
 * that the user switched on again, one by one (a flight during the holidays); there the plan counts as usual.
 */
data class Pause(val start: LocalDate, val end: LocalDate, val rings: Set<LocalDate> = emptySet()) {
    operator fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(end)

    /** The alarm of [date] is suspended. */
    fun silences(date: LocalDate): Boolean = date in this && date !in rings
}

/** What a pause would do, for the dialog that creates it: how many alarms it suspends and which one comes after it. */
data class PausePreview(val alarms: Int, val next: DaySchedule?)

/** The pauses planned so far: sorted, never overlapping. */
object Pauses {

    /**
     * Adds [pause] (in the place of [replacing], when it is an edit). Pauses that overlap or touch become one, and those
     * already over on [today] are dropped.
     */
    fun put(pauses: List<Pause>, pause: Pause, today: LocalDate, replacing: Pause? = null): List<Pause> {
        val edited = pause.copy(rings = pause.rings + replacing?.rings.orEmpty())
        return (pauses - setOfNotNull(replacing) + edited)
            .filter { !it.end.isBefore(today) }
            .sortedBy { it.start }
            .fold(emptyList<Pause>()) { done, p ->
                val last = done.lastOrNull()
                if (last == null || p.start.isAfter(last.end.plusDays(1))) done + p
                else done.dropLast(1) + Pause(last.start, maxOf(last.end, p.end), last.rings + p.rings)
            }
            .map { p -> p.copy(rings = p.rings.filter { it in p }.toSet()) }
    }

    /** Switches [date] on ([on]) or off again inside the pause it belongs to. */
    fun setRings(pauses: List<Pause>, date: LocalDate, on: Boolean): List<Pause> =
        pauses.map { if (date in it) it.copy(rings = if (on) it.rings + date else it.rings - date) else it }

    /** The effect of [pause], were it put in the place of [replacing]. */
    fun preview(
        pause: Pause, replacing: Pause?, pauses: List<Pause>, now: LocalDateTime, lastRungDate: LocalDate?,
        routines: List<Routine>, overrides: Map<LocalDate, DayPlan>, tasks: List<Task>,
    ): PausePreview {
        val after = put(pauses, pause, now.toLocalDate(), replacing)
        val result = after.firstOrNull { pause.start in it } ?: pause
        val alarms = generateSequence(maxOf(result.start, now.toLocalDate())) { it.plusDays(1) }
            .takeWhile { !it.isAfter(result.end) }
            .filter { result.silences(it) && (lastRungDate == null || it.isAfter(lastRungDate)) }
            .count { AlarmPlanner.day(it, routines, overrides, tasks).wakeAt?.isAfter(now) == true }
        val resume = maxOf(now, result.end.atTime(23, 59))
        return PausePreview(alarms, AlarmPlanner.next(resume, routines, overrides, tasks, after, lastRungDate))
    }

    /** `start-end[:day,day]` joined by `;`, in epoch days: for the settings and the sync. */
    fun encode(pauses: List<Pause>): String = pauses.sortedBy { it.start }.joinToString(";") { p ->
        "${p.start.toEpochDay()}-${p.end.toEpochDay()}" +
            if (p.rings.isEmpty()) "" else p.rings.sorted().joinToString(",", prefix = ":") { it.toEpochDay().toString() }
    }

    /** Null when [text] cannot be read. */
    fun decode(text: String): List<Pause>? = runCatching {
        text.split(';').filter { it.isNotBlank() }.map { entry ->
            val (range, rings) = entry.split(':').let { it[0] to it.getOrNull(1).orEmpty() }
            val (start, end) = range.split('-').map { LocalDate.ofEpochDay(it.toLong()) }
            require(!end.isBefore(start))
            Pause(start, end, rings.split(',').filter { it.isNotBlank() }.map { LocalDate.ofEpochDay(it.toLong()) }.toSet())
        }
    }.getOrNull()
}
