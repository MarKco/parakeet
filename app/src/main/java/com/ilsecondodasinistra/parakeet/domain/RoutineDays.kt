package com.ilsecondodasinistra.parakeet.domain

import java.time.DayOfWeek

/**
 * Activities of a routine done on some of its days only (5.21), e.g. "pack the gym bag" on Wednesday and Friday.
 * The routine keeps one list; on a given weekday the activities that are not done that day are left out of it.
 */
object RoutineDays {

    /**
     * The limits that count for [routine]: only activities of the routine, and never a limit that leaves none of the
     * routine's days (its days changed since): such an activity is done every day again.
     */
    fun limits(routine: Routine): Map<Long, Set<DayOfWeek>> = routine.taskDays.filter { (id, days) ->
        id in routine.taskIds && days.isNotEmpty() && (routine.days.isEmpty() || days.any { it in routine.days })
    }

    /** The days [id] is shown as limited to in the editor (those of the routine), null when it is done every day. */
    fun shownDays(routine: Routine, id: Long): Set<DayOfWeek>? {
        val days = limits(routine)[id] ?: return null
        val mine = if (routine.days.isEmpty()) days else days.filter { it in routine.days }.toSet()
        return mine.takeIf { routine.days.isEmpty() || it != routine.days }
    }

    /** [routine] with [id] done on [days] only; null (or every day of the routine) = every day. */
    fun withDays(routine: Routine, id: Long, days: Set<DayOfWeek>?): Routine {
        val all = days == null || days.isEmpty() || (routine.days.isNotEmpty() && routine.days.all { it in days })
        return routine.copy(taskDays = if (all) routine.taskDays - id else routine.taskDays + (id to days!!))
    }

    /**
     * The activities of [routine] on [day], in order, and those of them done alongside the one above. An activity not
     * done that day is left out; a group whose head is not done that day goes with all its activities, and a group left
     * with none of its activities goes too. A plain activity heading a block that is not done that day leaves its place
     * to the first one of the block that is.
     */
    fun forDay(routine: Routine, day: DayOfWeek, catalog: List<Task>): Pair<List<Long>, Set<Long>> {
        val limits = limits(routine)
        if (limits.isEmpty()) return routine.taskIds to routine.alongside
        fun off(id: Long) = limits[id]?.let { day !in it } == true
        val groups = catalog.filter { it.group }.map { it.id }.toSet()
        val ids = mutableListOf<Long>()
        val inner = LinkedHashSet<Long>()
        for (block in TaskOrder.blocks(routine.taskIds, routine.alongside)) {
            val head = block.first()
            val members = block.drop(1).filter { !off(it) }
            when {
                head in groups -> if (!off(head) && members.isNotEmpty()) { ids += head; ids += members; inner += members }
                off(head) -> if (members.isNotEmpty()) { ids += members; inner += members.drop(1) }
                else -> { ids += head; ids += members; inner += members }
            }
        }
        return ids to inner
    }

    /**
     * [routine] with [ids] (and [inner]) as edited on a [day] it is used on: what the user sees that day becomes the
     * routine, while the activities the routine leaves out that day keep their place and their days. An activity the
     * user does that day although it was not done on it gets that day back.
     */
    fun merged(routine: Routine, day: DayOfWeek, ids: List<Long>, inner: Set<Long>, catalog: List<Task>): Routine {
        val shown = forDay(routine, day, catalog).first.toSet()
        val hidden = routine.taskIds.filter { it !in shown && it !in ids }
        val out = ids.toMutableList()
        for (h in hidden) {
            val before = routine.taskIds.subList(0, routine.taskIds.indexOf(h)).lastOrNull { it in out }
            out.add(if (before == null) 0 else out.indexOf(before) + 1, h)
        }
        val order = TaskOrder.normalize(out, catalog)
        var result = routine.copy(taskIds = order, alongside = inner + routine.alongside.filter { it in hidden })
        // Done today although limited to other days: today is one of its days now
        limits(routine).forEach { (id, days) -> if (id in ids && day !in days) result = withDays(result, id, days + day) }
        return result.copy(taskDays = result.taskDays.filterKeys { it in order })
    }

    /** Minutes of [routine] on each of its days (every weekday when it has none), with the activities of that day. */
    fun totals(routine: Routine, catalog: List<Task>): Map<DayOfWeek, Int> =
        (routine.days.ifEmpty { DayOfWeek.entries.toSet() }).sorted().associateWith { d ->
            forDay(routine, d, catalog).let { (ids, inner) -> TaskOrder.minutes(ids, inner, catalog) }
        }

    /** The minutes most days of [routine] take (ties: the shorter), for a single time to show. */
    fun usualTotal(routine: Routine, catalog: List<Task>): Int =
        totals(routine, catalog).values.groupingBy { it }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key }).firstOrNull()?.key ?: 0
}
