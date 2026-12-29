package com.ilsecondodasinistra.parakeet.domain

/**
 * The time written on an edit, by which the devices decide which one is the latest. The clocks of two phones are never
 * the same: an edit always comes after the version it was made on, so its stamp does too, even when that version came
 * from a phone whose clock runs ahead. Otherwise the edit would lose the merge and vanish.
 */
object EditStamp {
    /** [now], or just after the latest of [seen] (what this edit replaces) if that is not in the past. */
    fun next(now: Long, vararg seen: Long?): Long = maxOf(now, seen.maxOfOrNull { it ?: 0L }?.plus(1) ?: 0L)
}
