package com.ilsecondodasinistra.parakeet.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Fired by AlarmManager at the wake-up time: starts the ringing foreground service. A real wake-up (not a
 * snooze, not the test) marks its date as done and arms the next occurrence of the weekly plan; a quick alarm is only taken away.
 *
 * An alarm delivered long after the moment it was armed for (the clock jumped forward past it, as when an emulator
 * resumes from an old snapshot) is not a wake-up: it does not ring and does not use up a day, it only re-arms the plan.
 */
@AndroidEntryPoint
class AlarmReceiver : BroadcastReceiver() {
    @Inject lateinit var sync: AlarmSync

    override fun onReceive(context: Context, intent: Intent) {
        val snooze = intent.getBooleanExtra(InternalAlarmScheduler.EXTRA_SNOOZE, false)
        val test = intent.getBooleanExtra(InternalAlarmScheduler.EXTRA_TEST, false)
        val quick = intent.getBooleanExtra(InternalAlarmScheduler.EXTRA_QUICK, false)
        val armedFor = intent.getLongExtra(InternalAlarmScheduler.EXTRA_AT, 0L)
        if (isStale(armedFor, System.currentTimeMillis())) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.Default).launch {
                try { sync.sync() } finally { pending.finish() }
            }
            return
        }
        ContextCompat.startForegroundService(
            context,
            Intent(context, AlarmService::class.java)
                .putExtra(InternalAlarmScheduler.EXTRA_SNOOZE, snooze).putExtra(InternalAlarmScheduler.EXTRA_TEST, test)
                .putExtra(InternalAlarmScheduler.EXTRA_QUICK, quick),
        )
        if (snooze || test) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try { if (quick) sync.onQuickRang() else sync.onRang() } finally { pending.finish() }
        }
    }

    companion object {
        /** Later than this after the armed moment, an alarm is a leftover, not a wake-up. */
        const val STALE_MILLIS = 10 * 60_000L

        /** [armedFor] is 0 for an alarm armed before the moment was recorded: those are never stale. */
        fun isStale(armedFor: Long, nowMillis: Long): Boolean = armedFor > 0 && nowMillis - armedFor > STALE_MILLIS
    }
}
