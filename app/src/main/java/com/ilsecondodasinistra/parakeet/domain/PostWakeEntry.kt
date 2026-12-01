package com.ilsecondodasinistra.parakeet.domain

/** When opening the app leads straight to the morning in progress instead of the main screen. */
object PostWakeEntry {
    /** The app has to have been out of sight for longer than this: a quick look away does not move the user. */
    const val AWAY_MILLIS = 60_000L

    /**
     * [live]: a session exists, with something left to do and the exit not reached. [leftOnHome]/[leftAt]: how the
     * app was last left (never recorded = [leftAt] 0: not on the first run after an update).
     */
    fun shouldOpen(enabled: Boolean, ring: Boolean, internal: Boolean, live: Boolean, leftOnHome: Boolean, leftAt: Long, nowMillis: Long): Boolean =
        enabled && ring && internal && live && leftOnHome && leftAt > 0 && nowMillis - leftAt > AWAY_MILLIS
}
