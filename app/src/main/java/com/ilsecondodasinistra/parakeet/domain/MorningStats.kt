package com.ilsecondodasinistra.parakeet.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One morning on the time charts. Times are minutes since midnight, local. */
data class DayPoint(val epochDay: Long, val wakeMinute: Int, val stopMinute: Int?, val lostMinutes: Int?, val snoozes: Int, val lateMinutes: Int?)

data class Overview(
    val mornings: Int,
    val followed: Int,
    val onTime: Int,
    val late: Int,
    val avgLateMinutes: Int,
    val avgSnoozes: Float,
    val avgLostMinutes: Int?,
) {
    /** 0..1, null when no morning was followed. */
    val onTimeRate: Float? get() = if (followed == 0) null else onTime.toFloat() / followed
}

/** How an activity went over the period. Only the mornings where its time is known count in [observations]. */
data class TaskStat(
    val uid: String,
    val name: String,
    val plannedMin: Int,
    val appearances: Int,
    val observations: Int,
    val avgActualMin: Float,
    val overrunRate: Float,
    /** Average minutes over its time, on the late mornings where it was known (null if none). */
    val lateContributionMin: Float?,
    val skipped: Int,
) {
    val skipRate: Float get() = if (appearances == 0) 0f else skipped.toFloat() / appearances
}

data class RoutineStat(val uid: String?, val name: String, val mornings: Int, val late: Int) {
    val lateRate: Float get() = if (mornings == 0) 0f else late.toFloat() / mornings
}

data class WeekdayStat(val day: DayOfWeek, val followed: Int, val late: Int) {
    val lateRate: Float get() = if (followed == 0) 0f else late.toFloat() / followed
}

/** Followed mornings grouped by how many times Snooze was used: [label] is 0, 1 (1-2) or 3 (3 or more). */
data class SnoozeBucket(val label: Int, val followed: Int, val late: Int) {
    val lateRate: Float get() = if (followed == 0) 0f else late.toFloat() / followed
}

data class Stats(
    val overview: Overview,
    val points: List<DayPoint>,
    val tasks: List<TaskStat>,
    val routines: List<RoutineStat>,
    val weekdays: List<WeekdayStat>,
    val snoozeBuckets: List<SnoozeBucket> = emptyList(),
)

/**
 * A hint to leave on time. [id] is stable (kind, subject, rounded value): a closed one comes back only if it changes.
 * Only [Extend] can be applied, and only when the user taps it.
 */
sealed interface Suggestion {
    val id: String

    /** The activity [uid] ([name]) took about [suggestedMin] minutes in [overrunCount] of [observations] mornings, its time is [currentMin]. */
    data class Extend(val uid: String, val name: String, val currentMin: Int, val suggestedMin: Int, val overrunCount: Int, val observations: Int) : Suggestion {
        override val id get() = "extend:$uid:$suggestedMin"
    }

    /** On [day] you are late in [late] of [followed] mornings. */
    data class Weekday(val day: DayOfWeek, val late: Int, val followed: Int) : Suggestion {
        override val id get() = "weekday:${day.name}"
    }

    /** The activity was skipped [skipped] times out of [appearances]: maybe it does not belong in the routine. */
    data class Skipped(val uid: String, val name: String, val skipped: Int, val appearances: Int) : Suggestion {
        override val id get() = "skipped:$uid"
    }

    /** The activity [uid] is ticked while [hostUid] is current in [count] of [appearances] mornings: it could be in a block with it. */
    data class Block(val uid: String, val name: String, val hostUid: String, val hostName: String, val count: Int, val appearances: Int) : Suggestion {
        override val id get() = "block:$uid:$hostUid"
    }

    /** Between the alarm and Stop pass [avgLostMinutes] minutes on average. */
    data class Snoozing(val avgLostMinutes: Int) : Suggestion {
        override val id get() = "snoozing:${avgLostMinutes / 5 * 5}"
    }
}

object MorningStats {

    /** Mornings needed (with the post-wake followed) before any suggestion; an activity needs [MIN_OBSERVATIONS] of its own. */
    const val MIN_MORNINGS = 7
    const val MIN_OBSERVATIONS = 4
    const val SUGGESTION_WINDOW_DAYS = 60

    /** Mornings an activity must be ticked during the same other one before a block is suggested. */
    const val BLOCK_MIN_MORNINGS = 5

    fun compute(logs: List<MorningLog>, zone: ZoneId = ZoneId.systemDefault()): Stats {
        val sorted = logs.sortedBy { it.epochDay }
        val followed = sorted.filter { it.followed }
        val lates = followed.filter { it.late }
        val lost = sorted.mapNotNull { it.lostMinutes }
        val overview = Overview(
            mornings = sorted.size,
            followed = followed.size,
            onTime = followed.size - lates.size,
            late = lates.size,
            avgLateMinutes = if (lates.isEmpty()) 0 else (lates.sumOf { it.lateMillis } / lates.size / 60_000L).toInt(),
            avgSnoozes = if (sorted.isEmpty()) 0f else sorted.sumOf { it.snoozes }.toFloat() / sorted.size,
            avgLostMinutes = if (lost.isEmpty()) null else (lost.sum().toFloat() / lost.size).toInt(),
        )
        val points = sorted.map { l ->
            DayPoint(l.epochDay, minuteOfDay(l.wakeAtMillis, zone), l.stopAtMillis?.let { minuteOfDay(it, zone) }, l.lostMinutes, l.snoozes,
                if (l.followed) ((l.lateMillis + 59_999L) / 60_000L).toInt() else null)
        }
        return Stats(overview, points, taskStats(followed), routineStats(followed), weekdayStats(followed), snoozeBuckets(followed))
    }

    private fun minuteOfDay(millis: Long, zone: ZoneId): Int {
        val t = Instant.ofEpochMilli(millis).atZone(zone).toLocalTime()
        return t.hour * 60 + t.minute
    }

    private fun taskStats(followed: List<MorningLog>): List<TaskStat> {
        val byUid = followed.flatMap { log -> log.tasks.map { log to it } }.groupBy { it.second.uid }
        return byUid.map { (uid, rows) ->
            val latest = rows.maxByOrNull { it.first.epochDay }!!.second
            val known = rows.filter { it.second.actualMin != null }
            val overs = known.filter { it.second.actualMin!! > it.second.plannedMin }
            val lateKnown = known.filter { it.first.late }
            TaskStat(
                uid = uid, name = latest.name, plannedMin = latest.plannedMin, appearances = rows.size, observations = known.size,
                avgActualMin = if (known.isEmpty()) 0f else known.sumOf { it.second.actualMin!! }.toFloat() / known.size,
                overrunRate = if (known.isEmpty()) 0f else overs.size.toFloat() / known.size,
                lateContributionMin = if (lateKnown.isEmpty()) null
                else lateKnown.sumOf { (it.second.actualMin!! - it.second.plannedMin).coerceAtLeast(0) }.toFloat() / lateKnown.size,
                skipped = rows.count { it.second.status == LogTask.SKIPPED },
            )
        }.sortedWith(compareByDescending<TaskStat> { it.lateContributionMin ?: 0f }.thenBy { it.name })
    }

    private fun routineStats(followed: List<MorningLog>): List<RoutineStat> =
        followed.groupBy { it.routineUid ?: it.routineName.orEmpty() }.map { (_, rows) ->
            RoutineStat(rows.first().routineUid, rows.maxByOrNull { it.epochDay }!!.routineName.orEmpty(), rows.size, rows.count { it.late })
        }.sortedByDescending { it.mornings }

    private fun snoozeBuckets(followed: List<MorningLog>): List<SnoozeBucket> =
        listOf(0, 1, 3).map { label ->
            val rows = followed.filter { (if (it.snoozes >= 3) 3 else if (it.snoozes >= 1) 1 else 0) == label }
            SnoozeBucket(label, rows.size, rows.count { it.late })
        }

    private fun weekdayStats(followed: List<MorningLog>): List<WeekdayStat> =
        DayOfWeek.entries.map { d ->
            val rows = followed.filter { LocalDate.ofEpochDay(it.epochDay).dayOfWeek == d }
            WeekdayStat(d, rows.size, rows.count { it.late })
        }

    /**
     * Hints from the last [SUGGESTION_WINDOW_DAYS] days, none before [MIN_MORNINGS] followed mornings. Simple, explainable
     * rules, most useful first.
     */
    fun suggestions(logs: List<MorningLog>, todayEpochDay: Long): List<Suggestion> {
        // The head of a group has no time of its own to put right, nor a place to be skipped from: no suggestions about it
        val recent = logs.filter { it.followed && it.epochDay > todayEpochDay - SUGGESTION_WINDOW_DAYS }
            .map { log -> log.copy(tasks = log.tasks.filter { !it.group }) }
        if (recent.size < MIN_MORNINGS) return emptyList()
        val out = mutableListOf<Suggestion>()

        // 1. An activity that goes over its time most of the time
        for ((uid, rows) in recent.flatMap { l -> l.tasks.map { l to it } }.groupBy { it.second.uid }) {
            // Only times measured from 5.14 on: before, late and bunched ticks made them up
            val known = rows.filter { it.second.actualMin != null && it.second.timed == true }
            if (known.size < MIN_OBSERVATIONS) continue
            val latest = rows.maxByOrNull { it.first.epochDay }!!.second
            val overs = known.count { it.second.actualMin!! > latest.plannedMin }
            if (overs * 2 < known.size) continue
            val avg = known.sumOf { it.second.actualMin!! }.toFloat() / known.size
            val suggested = (kotlin.math.ceil(avg / 5f) * 5).toInt()
            if (suggested > latest.plannedMin) out += Suggestion.Extend(uid, latest.name, latest.plannedMin, suggested, overs, known.size)
        }
        // 2. A day of the week that goes wrong much more than the rest
        val overallRate = recent.count { it.late }.toFloat() / recent.size
        for (d in DayOfWeek.entries) {
            val rows = recent.filter { LocalDate.ofEpochDay(it.epochDay).dayOfWeek == d }
            val late = rows.count { it.late }
            if (rows.size >= 3 && late.toFloat() / rows.size >= 0.6f && late.toFloat() / rows.size - overallRate >= 0.2f) {
                out += Suggestion.Weekday(d, late, rows.size)
            }
        }
        // 3. An activity that is almost always skipped
        for ((uid, rows) in recent.flatMap { l -> l.tasks.map { l to it } }.groupBy { it.second.uid }) {
            val skipped = rows.count { it.second.status == LogTask.SKIPPED }
            if (rows.size >= 5 && skipped * 10 >= rows.size * 6) {
                out += Suggestion.Skipped(uid, rows.maxByOrNull { it.first.epochDay }!!.second.name, skipped, rows.size)
            }
        }
        // 3b. An activity that is almost always ticked while another one is current: they are done together
        for ((uid, rows) in recent.flatMap { l -> l.tasks.map { l to it } }.groupBy { it.second.uid }) {
            val withHost = rows.filter { it.second.during != null }
            val host = withHost.groupBy { it.second.during!! }.maxByOrNull { it.value.size } ?: continue
            if (host.value.size < BLOCK_MIN_MORNINGS || host.value.size * 10 < rows.size * 6) continue
            val hostName = recent.flatMap { it.tasks }.lastOrNull { it.uid == host.key }?.name ?: continue
            out += Suggestion.Block(uid, rows.maxByOrNull { it.first.epochDay }!!.second.name, host.key, hostName, host.value.size, rows.size)
        }
        // 4. Time that goes between the alarm and Stop
        val lost = recent.mapNotNull { it.lostMinutes }
        if (lost.size >= MIN_MORNINGS) {
            val avg = (lost.sum().toFloat() / lost.size).toInt()
            if (avg >= 10) out += Suggestion.Snoozing(avg)
        }
        return out
    }

    /** One row per activity of each morning (a morning without activities gets one row), for a spreadsheet. */
    fun csv(logs: List<MorningLog>, zone: ZoneId = ZoneId.systemDefault()): String {
        fun time(millis: Long?) = millis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime().withSecond(0).withNano(0).toString() }.orEmpty()
        fun cell(raw: String): String {
            val s = if (raw.firstOrNull() in listOf('=', '+', '-', '@')) "'$raw" else raw // not a formula
            return if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
        }
        val sb = StringBuilder("date,routine,wake,stop,snoozes,outcome,late_min,finished,task,planned_min,actual_min,status\n")
        for (l in logs.sortedBy { it.epochDay }) {
            val head = listOf(
                LocalDate.ofEpochDay(l.epochDay).toString(), cell(l.routineName.orEmpty()), time(l.wakeAtMillis), time(l.stopAtMillis),
                l.snoozes.toString(), when (l.outcome) { LogOutcome.ON_TIME -> "on_time"; LogOutcome.LATE -> "late"; else -> "" },
                if (l.followed) ((l.lateMillis + 59_999L) / 60_000L).toString() else "", time(l.finishedAtMillis),
            )
            if (l.tasks.isEmpty()) sb.append(head.joinToString(",")).append(",,,,\n")
            else l.tasks.forEach { t ->
                sb.append(head.joinToString(",")).append(',').append(cell(t.name)).append(',').append(t.plannedMin).append(',')
                    .append(t.actualMin?.toString().orEmpty()).append(',').append(t.status.lowercase()).append('\n')
            }
        }
        return sb.toString()
    }
}
