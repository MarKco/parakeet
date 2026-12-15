package com.ilsecondodasinistra.parakeet.domain

/**
 * The order of the activities of a routine or of a day. A plan is the list of the ids that are selected, in the order
 * the user chose; the "time for the unexpected" cushion is never an activity of its own, so it always comes after
 * the real ones. What is not selected is not part of the order: the home list shows it afterwards, in catalog order.
 */
object TaskOrder {

    /** [ids] without duplicates or activities that no longer exist, the cushion(s) last. Order of the rest is kept. */
    fun normalize(ids: List<Long>, catalog: List<Task>): List<Long> {
        val byId = catalog.associateBy { it.id }
        val known = ids.distinct().filter { it in byId }
        return known.filter { byId.getValue(it).buffer.not() } + known.filter { byId.getValue(it).buffer }
    }

    /** Adds [id] to the end of the selected ones (before the cushion). Already there: unchanged. */
    fun added(ids: List<Long>, id: Long, catalog: List<Task>): List<Long> =
        if (id in ids) normalize(ids, catalog) else normalize(ids + id, catalog)

    /** The home list: the selected ones in order (cushion last), then the not selected ones in catalog order. */
    fun display(selected: List<Long>, catalog: List<Task>): List<Task> {
        val byId = catalog.associateBy { it.id }
        val chosen = normalize(selected, catalog)
        return chosen.map { byId.getValue(it) } + catalog.filter { it.id !in chosen }
    }

    /** [ids] with the item at [from] moved to [to]; both positions are among the movable ones (not the cushion). */
    fun move(ids: List<Long>, from: Int, to: Int): List<Long> {
        if (from == to || from !in ids.indices || to !in ids.indices) return ids
        return ids.toMutableList().also { it.add(to, it.removeAt(from)) }
    }

    // ---- blocks ("do it together") ---------------------------------------------------------------------
    // A block is a head and the activities after it that are done alongside it ([alongside]: ids of the inner ones).
    // Only the head takes time in the plan; the inner ones are ticked on the way.

    /** Most activities that can be done inside one block (besides its head). */
    const val MAX_INNER = 8

    /**
     * [alongside] cleaned for [order]: only ids that are in the order, never the cushion, never the head of a group,
     * never the first activity (nothing above it to be alongside), and at most [MAX_INNER] per block (the first ones win).
     */
    fun cleanAlongside(order: List<Long>, alongside: Set<Long>, catalog: List<Task>): Set<Long> {
        val buffers = catalog.filter { it.buffer }.map { it.id }.toSet()
        val groups = catalog.filter { it.group }.map { it.id }.toSet()
        val result = LinkedHashSet<Long>()
        var inBlock = 0
        order.forEachIndexed { i, id ->
            if (id in buffers) return@forEachIndexed
            if (id in groups) { inBlock = 0; return@forEachIndexed }
            if (i > 0 && id in alongside && order[i - 1] !in buffers && inBlock < MAX_INNER) {
                result += id; inBlock++
            } else inBlock = 0
        }
        return result
    }

    /** The blocks of [order]: each head with its inner ones, in order (a plain activity is a block of one). */
    fun blocks(order: List<Long>, alongside: Set<Long>): List<List<Long>> {
        val out = ArrayList<MutableList<Long>>()
        order.forEach { id -> if (id in alongside && out.isNotEmpty()) out.last() += id else out += mutableListOf(id) }
        return out
    }

    /**
     * Minutes of the plan. A block lasts the time of its head plus the time of its inner activities, so putting
     * activities together never changes the plan (and the wake-up time with it): the sum of everything.
     */
    fun minutes(order: List<Long>, @Suppress("UNUSED_PARAMETER") alongside: Set<Long>, catalog: List<Task>): Int {
        val byId = catalog.associateBy { it.id }
        return order.sumOf { byId[it]?.minutes ?: 0 }
    }

    /**
     * The minutes of each block that has inner activities, by head: the head's own plus theirs. [Task.minutes] of the
     * head stays its own time; this is what the block takes in all.
     */
    fun blockMinutes(order: List<Long>, alongside: Set<Long>, catalog: List<Task>): Map<Long, Int> {
        val byId = catalog.associateBy { it.id }
        return blocks(order, alongside).filter { it.size > 1 }.associate { b -> b.first() to b.sumOf { byId[it]?.minutes ?: 0 } }
    }

    /**
     * Moves the head at [from] (with its inner ones) so that it ends up at [to], both positions in [order]. An inner
     * row moves alone. The result is not cleaned: use [cleanAlongside] on it.
     */
    fun moveBlock(order: List<Long>, alongside: Set<Long>, from: Int, to: Int): List<Long> {
        if (from == to || from !in order.indices || to !in order.indices) return order
        val id = order[from]
        if (id in alongside) return move(order, from, to)
        var end = from + 1
        while (end < order.size && order[end] in alongside) end++
        if (to in from until end) return order // dropped on its own inner rows
        val moving = order.subList(from, end).toList()
        val rest = order.filterIndexed { i, _ -> i < from || i >= end }
        // the position of [to] in what is left: after it when moving down (past its whole block), before it when moving up
        val anchor = order[to]
        var at = rest.indexOf(anchor)
        if (to > from) {
            at++
            while (at < rest.size && rest[at] in alongside) at++
        } else {
            // up: before the whole block of the row passed over, never in the middle of it (that would split it)
            while (at > 0 && rest[at] in alongside) at--
        }
        return rest.subList(0, at) + moving + rest.subList(at, rest.size)
    }

    /**
     * [moveBlock] together with what happens to the "together" flag: a head takes its block along and stays a head.
     * An inner row stays inner only while it is still in its own block; dragged out of it, it becomes an activity of
     * its own (it does not end up inside the next block just because it was dropped under it). Returns the new order
     * and the new inner set (not cleaned: use [cleanAlongside]).
     */
    fun moveRow(order: List<Long>, alongside: Set<Long>, from: Int, to: Int): Pair<List<Long>, Set<Long>> {
        if (from == to || from !in order.indices || to !in order.indices) return order to alongside
        val id = order[from]
        if (id !in alongside) return moveBlock(order, alongside, from, to) to alongside
        fun headBefore(list: List<Long>, index: Int): Long? {
            var k = index - 1
            while (k >= 0 && list[k] in alongside) k--
            return list.getOrNull(k)
        }
        val before = headBefore(order, from)
        val moved = move(order, from, to)
        return moved to if (headBefore(moved, moved.indexOf(id)) == before) alongside else alongside - id
    }

    /** Putting [id] under its predecessor in its block (or taking it out): [together] true makes it inner. */
    fun withAlongside(alongside: Set<Long>, id: Long, together: Boolean): Set<Long> = if (together) alongside + id else alongside - id

    /**
     * Takes [id] out of [order]. If it headed a block, its first inner activity becomes the head of the rest
     * (it keeps its own minutes). Returns the new order and the new inner set.
     */
    fun removed(order: List<Long>, alongside: Set<Long>, id: Long): Pair<List<Long>, Set<Long>> {
        val i = order.indexOf(id)
        if (i < 0) return order to alongside
        val next = order.getOrNull(i + 1)
        val promote = id !in alongside && next != null && next in alongside
        return (order - id) to (alongside - id - (if (promote) setOf(next!!) else emptySet()))
    }

    // ---- groups (the head is an activity of its own, [Task.group]) ---------------------------------------

    /**
     * Turns every block of [order] that has inner activities into a group: a new head (made by [newHead] from the old
     * head's id) goes in front, and the old head becomes the first inner one, keeping its own minutes. Used once, to
     * convert what was made before groups had heads of their own.
     */
    fun groupBlocks(order: List<Long>, alongside: Set<Long>, newHead: (Long) -> Long): Pair<List<Long>, Set<Long>> {
        val out = ArrayList<Long>()
        val inner = LinkedHashSet(alongside)
        for (block in blocks(order, alongside)) {
            if (block.size > 1) { out += newHead(block.first()); inner += block.first() }
            out += block
        }
        return out to inner
    }

    /**
     * Puts the activity [id] under the group it follows, or the two activities [above] and [id] into a new group headed
     * by [header]: what the connector between two rows does. [above] must be a free activity (not in a group) when a
     * group is created.
     */
    fun grouped(order: List<Long>, alongside: Set<Long>, above: Long, id: Long, header: Long): Pair<List<Long>, Set<Long>> {
        val i = order.indexOf(above)
        if (i < 0 || order.indexOf(id) != i + 1) return order to alongside
        return order.toMutableList().also { it.add(i, header) } to (alongside + above + id)
    }

    /** The head of [id]'s block: the last row at or above [id] that is not inner. */
    fun headOf(order: List<Long>, alongside: Set<Long>, id: Long): Long? {
        var k = order.indexOf(id)
        if (k < 0) return null
        while (k > 0 && order[k] in alongside) k--
        return order[k]
    }

    /**
     * Takes the group headed by [header] apart: the head goes, its activities become free rows (what the X on a head
     * does). Returns the new order and inner set.
     */
    fun dissolved(order: List<Long>, alongside: Set<Long>, header: Long): Pair<List<Long>, Set<Long>> {
        val block = blocks(order, alongside).firstOrNull { it.first() == header } ?: return order to alongside
        return (order - header) to (alongside - block.drop(1).toSet())
    }

    /**
     * Groups that no longer make sense: a head with fewer than two activities is dissolved (the one left becomes a
     * free row). Returns the new order and inner set and the heads that went (the caller deletes those tasks).
     */
    fun settleGroups(order: List<Long>, alongside: Set<Long>, catalog: List<Task>): Triple<List<Long>, Set<Long>, Set<Long>> {
        val groups = catalog.filter { it.group }.map { it.id }.toSet()
        var ids = order
        var inner = alongside
        val gone = LinkedHashSet<Long>()
        for (block in blocks(order, alongside)) {
            val head = block.first()
            if (head in groups && block.size - 1 < 2) {
                val (o, a) = dissolved(ids, inner, head)
                ids = o; inner = a; gone += head
            }
        }
        // A head that is not in this order at all is not touched here
        return Triple(ids, inner, gone)
    }
}
