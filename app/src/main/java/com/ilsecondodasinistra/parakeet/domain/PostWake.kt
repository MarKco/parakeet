package com.ilsecondodasinistra.parakeet.domain

/**
 * What the user did to the task that was current at [PostWakeEvent.atMillis]. DEFER = "do it later": the task
 * swaps places with the one after it. SKIP = "skip for today": its unused time goes to the margin. START = the user
 * began another activity ([PostWakeEvent.targetId]) before finishing this one: this one is paused, with the time it
 * still needs kept at its place, and the chosen one takes over at once. REVIVE = a task skipped for today is brought
 * back (it was skipped by mistake): it waits again at its place in the original order, with its whole duration. It
 * is not tied to the slot that was current: it is about [PostWakeEvent.taskId], a task that was skipped (or ticked
 * as done alongside). ALONGSIDE = a waiting task was done meanwhile, alongside the current one (the user does several
 * things at once): it is done, not timed, and its time goes to the margin; the current one stays current. LEAVE = the
 * user leaves now: the current task ends there (done) and every task still open is taken as done, not timed, except
 * the ones the user said were not done ([PostWakeEvent.notDone]): those are skipped. OMIT = an activity inside a
 * block, still waiting, is skipped for today (the block keeps its time). DETACH = such an activity is put off: it
 * leaves its block and becomes an activity of its own, right after it, with its own minutes.
 */
enum class PostWakeAction { DONE, DEFER, SKIP, START, REVIVE, ALONGSIDE, LEAVE, OMIT, DETACH }

/**
 * [targetId] is only for [PostWakeAction.START]: the activity that takes over from [taskId]. [notDone] is only for
 * [PostWakeAction.LEAVE]: the activities that were not done by the time of leaving (the current one included).
 */
data class PostWakeEvent(
    val taskId: Long, val action: PostWakeAction, val atMillis: Long, val targetId: Long? = null,
    val notDone: Set<Long> = emptySet(),
)

enum class StepStatus {
    /** Ticked by the user. */
    DONE,

    /** Skipped for today. */
    SKIPPED,

    /** Put off ("do it later") or paused (another activity was started): this slot ended there and the task has another one later. */
    DEFERRED,
    CURRENT,
    UPCOMING,
}

/**
 * One slot of a task on the post-wake timeline. For [StepStatus.CURRENT] and [StepStatus.UPCOMING] the times are
 * projected. [plannedEndMillis] is where the slot ends if all goes as planned; [endMillis] is later than that for
 * a current task that is [overrun]. [colorIndex] is the position of the task in the original order, so its colour
 * never changes when it is postponed. [postponed] marks a later slot of a task that was put off before.
 * [beyondExit] is a task that, at this pace, no longer ends before the exit.
 */
data class StepState(
    val task: Task,
    val status: StepStatus,
    val startMillis: Long,
    val endMillis: Long,
    val plannedEndMillis: Long,
    val colorIndex: Int,
    val postponed: Boolean = false,
    val overrun: Boolean = false,
    val beyondExit: Boolean = false,
    /** Done alongside another activity ([PostWakeAction.ALONGSIDE]): not timed, it takes no time on the ring. */
    val alongside: Boolean = false,
    /** Taken as done when the user left ([PostWakeAction.LEAVE]): not timed, it takes no time on the ring. */
    val atLeave: Boolean = false,
    /** The head of the block this activity is inside (waiting for it, or done with it): it only gets a tick; the head carries the time. */
    val innerOf: Long? = null,
    /** For a task ticked as done alongside ([alongside], not in a block): the task that was current at that moment. */
    val during: Task? = null,
)

data class TimelineState(
    /** Every slot in time order, including the used part of postponed tasks: what the ring draws. */
    val segments: List<StepState>,
    /**
     * One row per task, in the original order (the list never moves because another activity was started; "do it
     * later" swaps a task with the next one): the list. Each row holds the latest slot of its task.
     */
    val steps: List<StepState>,
    /** Index in [steps] of the task being done now, -1 when none (before the wake-up, or everything is resolved). */
    val currentIndex: Int,
    /** The one "contingency" block at the end of the ring: time left between the end of the last slot and the exit. */
    val marginMillis: Long,
    /** How far the end of the last slot is past the exit (the margin is used up and the plan no longer fits). */
    val overflowMillis: Long,
    val wakeAtMillis: Long,
    val exitAtMillis: Long,
    /** Where the plan starts: the moment the alarm was stopped. The time from the wake-up to here (a snooze) is already gone. */
    val startAtMillis: Long,
    val nowMillis: Long,
    val msPerMinute: Long,
    /** The "time for the unexpected" planned at the end of the morning (it is part of [marginMillis] from the start). */
    val bufferMillis: Long,
    /** Next instant at which the state changes on its own (the current task passes its time, the margin runs out, the exit), null after the exit. */
    val nextBoundaryMillis: Long?,
    /** How many events shaped this timeline: changes exactly when the user acts, which is when the ring animates. */
    val eventCount: Int,
    /** When the user said "I'm leaving now" ([PostWakeAction.LEAVE]), null when they did not. */
    val leftAtMillis: Long? = null,
) {
    val exitDue: Boolean get() = nowMillis >= exitAtMillis
    val allResolved: Boolean get() = steps.none { it.status == StepStatus.CURRENT || it.status == StepStatus.UPCOMING }
    val current: StepState? get() = steps.getOrNull(currentIndex)
    val remainingToExitMillis: Long get() = (exitAtMillis - nowMillis).coerceAtLeast(0)

    /**
     * How high the water of lateness stands, 0 to 1: the real lateness ([overflowMinutes] once the cushion and the
     * lead are gone) against [LATE_WATER_FULL_MINUTES], which is as much as the ring can hold: that late is
     * hardly recoverable, so more does not rise any further.
     */
    val lateWaterLevel: Float
        get() = (overflowMillis.toFloat() / (LATE_WATER_FULL_MINUTES * msPerMinute)).coerceIn(0f, 1f)

    /** What was gained on the plan: the margin above the planned cushion. */
    val gainedMillis: Long get() = (marginMillis - bufferMillis).coerceAtLeast(0)

    /** Rounded down: the margin is never overstated. */
    val marginMinutes: Int get() = (marginMillis / msPerMinute).toInt()

    /** Rounded down, like the margin it is part of. */
    val gainedMinutes: Int get() = (gainedMillis / msPerMinute).toInt()

    /** Rounded up: lateness is never understated. */
    val overflowMinutes: Int get() = ((overflowMillis + msPerMinute - 1) / msPerMinute).toInt()

    /** The current task is taking longer than planned and is eating into the margin. */
    val marginEroding: Boolean get() = current?.overrun == true && marginMillis > 0

    /** "Do it later" and starting another activity only make sense while another task is waiting. */
    val canDefer: Boolean
        get() = currentIndex >= 0 && steps.any { it.status == StepStatus.UPCOMING && it.innerOf == null }

    val canSkip: Boolean get() = currentIndex >= 0

    /** A row the user can bring back to the waiting ones: skipped, or ticked as done alongside, before the exit. */
    fun canRevive(step: StepState): Boolean = !exitDue && leftAtMillis == null &&
        (step.status == StepStatus.SKIPPED || (step.status == StepStatus.DONE && step.alongside))

    /** "I'm leaving now": while something is open, up to [LEAVE_WINDOW_MINUTES] after the exit. */
    val canLeave: Boolean
        get() = currentIndex >= 0 && nowMillis < exitAtMillis + LEAVE_WINDOW_MINUTES * msPerMinute
}

/**
 * The morning after the alarm: tasks laid end to end from the moment the alarm was stopped, the whole ring being
 * wake-up → exit (the minutes between the scheduled wake-up and the stop, a snooze, show as time already gone). The cursor is the real clock; nothing moves on by itself.
 *
 * - The current task stays current until the user acts. Past its planned time its slot keeps growing with the
 *   clock ([StepState.overrun]), pushing the later slots forward and eating the margin.
 * - "Done" or "Skip" end the slot right there: the time not used moves to the margin, one block at the end.
 * - The "time for the unexpected" is not a task of the queue: [tasks] leaves it out and [bufferMillis] says how
 *   much of the end of the ring it is. It is just margin from the start, consumed by running over without any alert.
 * - "Do it later" ends the slot there too and queues the task again right after the next one (they swap places),
 *   with the minutes it still needed (at least [DEFER_MIN_MINUTES], or its whole duration if that is shorter).
 * - Starting another activity pauses the current one the same way, but its remaining minutes go back to their
 *   place in the original order, and the chosen activity takes the slot at once.
 * - Once the end of the last slot passes the exit, the plan no longer fits: [TimelineState.overflowMillis].
 *
 * Pure function of the event log, so it can be recomputed after a process death.
 */
object PostWakeTimeline {

    const val MINUTE_MILLIS = 60_000L
    const val DEFER_MIN_MINUTES = 5

    /** Events about a task other than the current one. */
    private val LOOSE = setOf(PostWakeAction.REVIVE, PostWakeAction.ALONGSIDE, PostWakeAction.OMIT, PostWakeAction.DETACH)

    private data class Slot(val colorIndex: Int, val task: Task, val budgetMillis: Long, val postponed: Boolean)

    fun compute(
        wakeAtMillis: Long,
        exitAtMillis: Long,
        tasks: List<Task>,
        events: List<PostWakeEvent>,
        nowMillis: Long,
        msPerMinute: Long = MINUTE_MILLIS,
        bufferMillis: Long = 0,
        startAtMillis: Long = wakeAtMillis,
        alongside: Set<Long> = emptySet(),
    ): TimelineState {
        // The plan starts when the alarm was stopped, not at the scheduled wake-up: a snooze in between is time lost
        // from the cushion (and from the lead, then into lateness), the first activity keeps all its minutes.
        val planStart = maxOf(wakeAtMillis, minOf(startAtMillis, nowMillis))
        val segments = ArrayList<StepState>(tasks.size)
        // Blocks: an activity done alongside the one above it has no slot, it rides with its head (the nearest one above)
        val headOf = HashMap<Long, Long>() // inner id -> head id
        val innerOf = HashMap<Long, MutableList<Task>>() // head id -> its inner activities, in order
        // An activity put off ("later") left its block: it is an activity of its own from the start
        val detached = events.filter { it.action == PostWakeAction.DETACH && it.atMillis <= nowMillis }.map { it.taskId }.toSet()
        run {
            var head: Task? = null
            for (t in tasks) {
                if (t.id in alongside && head != null) {
                    if (t.id !in detached) { headOf[t.id] = head.id; innerOf.getOrPut(head.id) { mutableListOf() } += t }
                } else head = t
            }
        }
        // A block lasts its head's time plus its inner ones': the head carries it all (its task shows the total)
        val effective = tasks.map { t -> innerOf[t.id]?.sumOf { it.minutes }?.let { t.copy(minutes = t.minutes + it) } ?: t }
        val queue = ArrayDeque(tasks.mapIndexedNotNull { i, t -> if (t.id in headOf) null else Slot(i, effective[i], effective[i].minutes * msPerMinute, false) })
        val finalized = HashSet<Long>() // inner activities whose head is resolved: they are normal rows from there on
        val consumed = HashSet<Int>() // an event ends exactly one slot, never the one it just opened
        // Events about a task that is not the current one: they apply once the slot they happened in is over
        val loose = events.indices.filter { events[it].action in LOOSE && events[it].atMillis <= nowMillis }
        val looseDone = HashSet<Int>()
        var leftAt: Long? = null
        // the order of the rows: only "later" changes it; a block's activities follow their head (one put off, out of its block, goes after it)
        var listOrder = tasks.filter { it.id !in headOf }.flatMap { listOf(it.id) + innerOf[it.id].orEmpty().map { i -> i.id } }
        var cursor = planStart
        var currentFound = false

        /** The last tick of [id] up to [upTo]: when it was ticked as done alongside, null when not (or ticked and undone). */
        fun tickOf(id: Long, upTo: Long): Long? = events
            .filter { it.taskId == id && it.action in LOOSE && it.atMillis <= upTo }
            .maxWithOrNull(compareBy { it.atMillis })?.takeIf { it.action == PostWakeAction.ALONGSIDE }?.atMillis

        /**
         * When the activities of the group headed by [headId] were all dealt with (ticked or skipped) by [upTo]: the moment
         * of the last one; Long.MIN_VALUE when nothing is left in the group; null while something is still waiting.
         */
        fun groupDoneAt(headId: Long, upTo: Long): Long? {
            var latest = Long.MIN_VALUE
            for (inner in innerOf[headId].orEmpty()) {
                val last = events
                    .filter { it.taskId == inner.id && it.action in LOOSE && it.atMillis <= upTo }
                    .maxWithOrNull(compareBy { it.atMillis }) ?: return null
                if (last.action != PostWakeAction.ALONGSIDE && last.action != PostWakeAction.OMIT) return null
                latest = maxOf(latest, last.atMillis)
            }
            return latest
        }

        /** True when the last thing said about [id] up to [upTo] is that it was skipped for today (it is inside a block). */
        fun omitted(id: Long, upTo: Long): Boolean = events
            .filter { it.taskId == id && it.action in LOOSE && it.atMillis <= upTo }
            .maxWithOrNull(compareBy { it.atMillis })?.action == PostWakeAction.OMIT

        /**
         * The head [headId] is resolved at [at] ([action]: DONE, SKIP or LEAVE): its inner activities that were ticked stay
         * done alongside; the others are done with it (DONE, LEAVE) or become activities of their own in the queue (SKIP).
         */
        fun finalizeInner(headId: Long, at: Long, action: PostWakeAction, notDone: Set<Long> = emptySet()) {
            for (inner in innerOf[headId].orEmpty()) {
                if (!finalized.add(inner.id)) continue
                for (r in loose) if (events[r].taskId == inner.id && events[r].atMillis <= at) looseDone += r
                val index = tasks.indexOfFirst { it.id == inner.id }
                val ticked = tickOf(inner.id, at)
                // Skipping the head of a group skips everything not ticked in it; in a plain block those become activities of their own
                val groupSkip = action == PostWakeAction.SKIP && tasks.firstOrNull { it.id == headId }?.group == true
                if (ticked == null && (inner.id in notDone || omitted(inner.id, at) || groupSkip)) {
                    // Skipped by itself, or said not done when leaving: skipped with its head, no time on the ring
                    segments += StepState(inner, StepStatus.SKIPPED, cursor, cursor, cursor, index, false, innerOf = headId)
                } else if (ticked != null || action != PostWakeAction.SKIP) {
                    segments += StepState(
                        inner, StepStatus.DONE, cursor, cursor, cursor, index, false, alongside = true,
                        atLeave = ticked == null && action == PostWakeAction.LEAVE, innerOf = headId,
                    )
                } else {
                    val place = queue.indexOfFirst { it.colorIndex > index }
                    queue.add(if (place < 0) queue.size else place, Slot(index, inner, inner.minutes * msPerMinute, false))
                }
            }
        }
        while (queue.isNotEmpty()) {
            val slot = queue.removeFirst()
            val task = slot.task
            val start = cursor
            val plannedEnd = start + slot.budgetMillis
            val reached = !currentFound && start <= nowMillis
            val eventIndex = if (reached) {
                events.indices
                    .filter {
                        it !in consumed && events[it].action !in LOOSE && events[it].taskId == task.id &&
                            events[it].atMillis in start..nowMillis
                    }
                    .minByOrNull { events[it].atMillis }
            } else null
            // The head of a group is done by itself when the last of its activities is: no "Done" for it
            val groupAt = if (eventIndex == null && task.group) groupDoneAt(task.id, nowMillis) else null
            val event = eventIndex?.let { events[it] } ?: groupAt?.let { PostWakeEvent(task.id, PostWakeAction.DONE, maxOf(it, start)) }
            if (eventIndex != null) consumed += eventIndex
            val state = when {
                event != null -> {
                    val status = when (event.action) {
                        PostWakeAction.DONE -> StepStatus.DONE
                        PostWakeAction.LEAVE -> if (task.id in event.notDone) StepStatus.SKIPPED else StepStatus.DONE
                        PostWakeAction.SKIP -> StepStatus.SKIPPED
                        PostWakeAction.DEFER, PostWakeAction.START -> StepStatus.DEFERRED
                        PostWakeAction.REVIVE, PostWakeAction.ALONGSIDE, PostWakeAction.OMIT, PostWakeAction.DETACH -> error("never ends a slot")
                    }
                    if (event.action == PostWakeAction.DEFER || event.action == PostWakeAction.START) {
                        val remaining = (plannedEnd - event.atMillis).coerceAtLeast(0)
                        val minimum = minOf(DEFER_MIN_MINUTES * msPerMinute, task.minutes * msPerMinute)
                        val rest = slot.copy(budgetMillis = maxOf(remaining, minimum), postponed = true)
                        if (event.action == PostWakeAction.DEFER) {
                            // Swap with the next one: after it in time, and in the list
                            val next = queue.firstOrNull()
                            if (next == null) {
                                queue.addLast(rest)
                            } else {
                                queue.add(1, rest)
                                // the two blocks of rows (a head and its inner ones) trade places
                                val blocks = TaskOrder.blocks(listOrder, headOf.keys).toMutableList()
                                val a = blocks.indexOfFirst { it.first() == task.id }
                                val b = blocks.indexOfFirst { it.first() == next.task.id }
                                if (a >= 0 && b >= 0) { val tmp = blocks[a]; blocks[a] = blocks[b]; blocks[b] = tmp }
                                listOrder = blocks.flatten()
                            }
                        } else {
                            // The chosen one goes first; the rest of this one goes back to its place by original order
                            val chosen = queue.indexOfFirst { it.task.id == event.targetId }
                            if (chosen > 0) queue.add(0, queue.removeAt(chosen))
                            val place = queue.drop(if (chosen >= 0) 1 else 0).indexOfFirst { it.colorIndex > rest.colorIndex }
                            val head = if (chosen >= 0) 1 else 0
                            queue.add(if (place < 0) queue.size else head + place, rest)
                        }
                    }
                    StepState(task, status, start, event.atMillis, plannedEnd, slot.colorIndex, slot.postponed)
                }
                reached -> {
                    currentFound = true
                    StepState(
                        task, StepStatus.CURRENT, start, maxOf(plannedEnd, nowMillis), plannedEnd, slot.colorIndex,
                        slot.postponed, overrun = nowMillis > plannedEnd,
                    )
                }
                else -> StepState(task, StepStatus.UPCOMING, start, plannedEnd, plannedEnd, slot.colorIndex, slot.postponed)
            }
            val open = state.status == StepStatus.CURRENT || state.status == StepStatus.UPCOMING
            val flagged = if (open && state.endMillis > exitAtMillis) state.copy(beyondExit = true) else state
            segments += flagged
            cursor = flagged.endMillis
            if (event != null && (event.action == PostWakeAction.DONE || event.action == PostWakeAction.SKIP || event.action == PostWakeAction.LEAVE)) {
                finalizeInner(task.id, event.atMillis, event.action, event.notDone)
            }
            if (event?.action == PostWakeAction.LEAVE) {
                // Leaving: whatever is still open was done (the user just did not tick it), at no time on the ring
                leftAt = event.atMillis
                while (queue.isNotEmpty()) {
                    val rest = queue.removeFirst()
                    segments += if (rest.task.id in event.notDone) StepState(rest.task, StepStatus.SKIPPED, cursor, cursor, cursor, rest.colorIndex, rest.postponed)
                    else StepState(rest.task, StepStatus.DONE, cursor, cursor, cursor, rest.colorIndex, rest.postponed, atLeave = true)
                    finalizeInner(rest.task.id, event.atMillis, PostWakeAction.LEAVE, event.notDone)
                }
                continue
            }
            for (r in loose) {
                if (r in looseDone || (events[r].atMillis > cursor && queue.isNotEmpty())) continue
                looseDone += r
                val id = events[r].taskId
                if (id in headOf && id !in finalized) continue // an inner activity of an open block: its state is read from the events at the end
                val index = tasks.indexOfFirst { it.id == id }
                if (index < 0) continue
                val last = segments.lastOrNull { it.task.id == id }
                when (events[r].action) {
                    PostWakeAction.REVIVE -> {
                        // Skipped (or ticked) by mistake: it waits again at its place in the original order
                        val back = last?.status == StepStatus.SKIPPED || (last?.status == StepStatus.DONE && last.alongside)
                        if (!back || queue.any { it.task.id == id } || id in headOf && id !in finalized) continue
                        val place = queue.indexOfFirst { it.colorIndex > index }
                        queue.add(if (place < 0) queue.size else place, Slot(index, effective[index], effective[index].minutes * msPerMinute, false))
                    }
                    PostWakeAction.ALONGSIDE -> {
                        // Done meanwhile: out of the queue, a row with no time, placed where the slot it happened in starts
                        val waiting = queue.filter { it.task.id == id }
                        if (waiting.isEmpty()) continue
                        queue.removeAll { it.task.id == id }
                        val at = flagged.startMillis
                        val host = flagged.task.takeIf { events[r].atMillis in flagged.startMillis..flagged.endMillis && flagged.status != StepStatus.UPCOMING }
                        segments.add(
                            segments.size - 1,
                            StepState(tasks[index], StepStatus.DONE, at, at, at, index, waiting.first().postponed, alongside = true, during = host),
                        )
                        finalizeInner(id, events[r].atMillis, PostWakeAction.DONE)
                    }
                    else -> Unit
                }
            }
        }
        // The inner activities of blocks that are still open: ticked, or waiting for their head to be done
        for ((headId, inners) in innerOf) {
            for (inner in inners) {
                if (inner.id in finalized) continue
                val index = tasks.indexOfFirst { it.id == inner.id }
                val ticked = tickOf(inner.id, nowMillis)
                segments += if (ticked != null) StepState(inner, StepStatus.DONE, cursor, cursor, cursor, index, false, alongside = true, innerOf = headId)
                else if (omitted(inner.id, nowMillis)) StepState(inner, StepStatus.SKIPPED, cursor, cursor, cursor, index, false, innerOf = headId)
                else StepState(inner, StepStatus.UPCOMING, cursor, cursor, cursor, index, false, innerOf = headId)
            }
        }
        for (r in loose) if (events[r].taskId in headOf && events[r].taskId !in finalized) looseDone += r
        // The list shows each task once, at its latest slot
        val lastSlot = HashMap<Long, Int>()
        segments.forEachIndexed { i, s -> lastSlot[s.task.id] = i }
        val rowOf = listOrder.withIndex().associate { (i, id) -> id to i }
        val steps = segments.filterIndexed { i, s -> lastSlot[s.task.id] == i }.sortedBy { rowOf[it.task.id] ?: Int.MAX_VALUE }
        val currentIndex = steps.indexOfFirst { it.status == StepStatus.CURRENT }
        val current = steps.getOrNull(currentIndex)
        val marginMillis = (exitAtMillis - cursor).coerceAtLeast(0)
        val boundary = when {
            nowMillis >= exitAtMillis -> null
            else -> listOfNotNull(
                current?.plannedEndMillis,
                // the moment the margin runs out if the current activity keeps going: from then on it is lateness
                current?.takeIf { marginMillis > 0 }?.let { maxOf(it.plannedEndMillis, nowMillis) + marginMillis },
                // before the wake-up nothing runs yet: the first task starts at the wake-up
                wakeAtMillis.takeIf { currentIndex == -1 && it > nowMillis },
                exitAtMillis,
            ).filter { it > nowMillis }.minOrNull()
        }
        return TimelineState(
            segments = segments,
            steps = steps,
            currentIndex = currentIndex,
            marginMillis = marginMillis,
            overflowMillis = (cursor - exitAtMillis).coerceAtLeast(0),
            wakeAtMillis = wakeAtMillis,
            exitAtMillis = exitAtMillis,
            startAtMillis = planStart,
            nowMillis = nowMillis,
            msPerMinute = msPerMinute,
            bufferMillis = bufferMillis,
            nextBoundaryMillis = boundary,
            eventCount = consumed.size + looseDone.size,
            leftAtMillis = leftAt,
        )
    }

    /**
     * `taskId:D|L|S|T|R|A|E:millis[:targetId]` joined by `;`, for the DataStore (D = done, L = later, S = skip, T = started
     * another, R = revived, A = done alongside, E = left, with the ids not done as the optional last field).
     */
    fun encode(events: List<PostWakeEvent>): String =
        events.joinToString(";") {
            val code = when (it.action) {
                PostWakeAction.DONE -> 'D'
                PostWakeAction.DEFER -> 'L'
                PostWakeAction.SKIP -> 'S'
                PostWakeAction.START -> 'T'
                PostWakeAction.REVIVE -> 'R'
                PostWakeAction.ALONGSIDE -> 'A'
                PostWakeAction.LEAVE -> 'E'
                PostWakeAction.OMIT -> 'O'
                PostWakeAction.DETACH -> 'X'
            }
            "${it.taskId}:$code:${it.atMillis}" + when {
                it.action == PostWakeAction.LEAVE && it.notDone.isNotEmpty() -> ":" + it.notDone.sorted().joinToString(",")
                it.targetId != null -> ":${it.targetId}"
                else -> ""
            }
        }

    fun decode(raw: String?): List<PostWakeEvent> = raw.orEmpty().split(';').mapNotNull { part ->
        val f = part.split(':')
        if (f.size != 3 && f.size != 4) return@mapNotNull null
        val id = f[0].toLongOrNull() ?: return@mapNotNull null
        val at = f[2].toLongOrNull() ?: return@mapNotNull null
        val action = when (f[1]) {
            "D" -> PostWakeAction.DONE
            "L" -> PostWakeAction.DEFER
            "S" -> PostWakeAction.SKIP
            "T" -> PostWakeAction.START
            "R" -> PostWakeAction.REVIVE
            "A" -> PostWakeAction.ALONGSIDE
            "E" -> PostWakeAction.LEAVE
            "O" -> PostWakeAction.OMIT
            "X" -> PostWakeAction.DETACH
            else -> return@mapNotNull null
        }
        if (action == PostWakeAction.LEAVE) {
            // The fourth field, if any, is the list of the activities not done when leaving
            val notDone = f.getOrNull(3)?.split(',')?.map { it.toLongOrNull() ?: return@mapNotNull null }?.toSet().orEmpty()
            return@mapNotNull PostWakeEvent(id, action, at, notDone = notDone)
        }
        val target = f.getOrNull(3)?.let { it.toLongOrNull() ?: return@mapNotNull null }
        if (action == PostWakeAction.START && target == null) return@mapNotNull null
        PostWakeEvent(id, action, at, target)
    }
}

/** Lateness that fills the ring with water: past this nothing is recoverable any more, so the level stops. */
const val LATE_WATER_FULL_MINUTES = 30

/** "I'm leaving now" stays possible this long after the exit: leaving late is real lateness, worth recording. */
const val LEAVE_WINDOW_MINUTES = 60
