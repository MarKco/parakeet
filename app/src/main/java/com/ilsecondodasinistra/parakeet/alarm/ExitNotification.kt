package com.ilsecondodasinistra.parakeet.alarm

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ilsecondodasinistra.parakeet.MainActivity
import com.ilsecondodasinistra.parakeet.R
import com.ilsecondodasinistra.parakeet.data.AlarmMode
import com.ilsecondodasinistra.parakeet.data.SettingsRepository
import com.ilsecondodasinistra.parakeet.data.TaskRepository
import com.ilsecondodasinistra.parakeet.domain.PostWakeTimeline
import com.ilsecondodasinistra.parakeet.ui.postwake.PostWakeActivity
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

object Notifications {
    const val CHANNEL_EXIT = "exit"
    const val CHANNEL_ALARM = "alarm"
    const val CHANNEL_UPCOMING = "upcoming"
    const val CHANNEL_POST_WAKE = "postwake_live"
    const val CHANNEL_POST_WAKE_ALERT = "postwake_alert"
    const val CHANNEL_POST_WAKE_SUMMARY = "postwake_summary"
    private const val LEGACY_CHANNEL_POST_WAKE = "postwake"

    // The notifications that come one after the other: a new one takes the older ones away when they no longer serve
    const val ID_EXIT = 1
    const val ID_PRE_ALARM = 10
    const val ID_EVENING = 11
    const val ID_POST_WAKE = 20
    const val ID_POST_WAKE_ALERT = 21
    const val ID_POST_WAKE_SUMMARY = 22

    /** Takes the notifications [ids] off the shade (the ones that are not there are ignored). */
    fun dismiss(context: Context, vararg ids: Int) {
        val manager = NotificationManagerCompat.from(context)
        ids.forEach { manager.cancel(it) }
    }

    fun createChannels(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_EXIT,
            context.getString(R.string.channel_exit_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply { description = context.getString(R.string.channel_exit_description) }
        val alarm = NotificationChannel(
            CHANNEL_ALARM,
            context.getString(R.string.channel_alarm_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_alarm_description)
            setSound(null, null) // the alarm sound is played by AlarmService on the alarm stream
            enableVibration(false)
            setBypassDnd(true)
        }
        val upcoming = NotificationChannel(
            CHANNEL_UPCOMING,
            context.getString(R.string.channel_upcoming_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply { description = context.getString(R.string.channel_upcoming_description) }
        // Default importance but silent: it sits with the normal notifications, not in the "silent" ones below
        val postWake = NotificationChannel(
            CHANNEL_POST_WAKE,
            context.getString(R.string.channel_postwake_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.channel_postwake_description)
            setSound(null, null)
            enableVibration(false)
        }
        val postWakeAlert = NotificationChannel(
            CHANNEL_POST_WAKE_ALERT,
            context.getString(R.string.channel_postwake_alert_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_postwake_alert_description)
            setSound(null, null)
            enableVibration(false)
        }
        val postWakeSummary = NotificationChannel(
            CHANNEL_POST_WAKE_SUMMARY,
            context.getString(R.string.channel_postwake_summary_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply { description = context.getString(R.string.channel_postwake_summary_description) }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.deleteNotificationChannel(LEGACY_CHANNEL_POST_WAKE) // the low-importance one of development builds
        manager.createNotificationChannels(listOf(channel, alarm, upcoming, postWake, postWakeAlert, postWakeSummary))
    }

    fun canPost(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED && NotificationManagerCompat.from(context).areNotificationsEnabled()
}

/** Schedules the "time to leave" notification. Exact when the user allowed it, otherwise best effort. */
@Singleton
class ExitNotificationScheduler @Inject constructor(@ApplicationContext private val context: Context) {

    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    fun canScheduleExact(): Boolean = alarmManager.canScheduleExact()

    fun schedule(atMillis: Long) {
        if (atMillis <= System.currentTimeMillis()) return
        val pi = pendingIntent()
        if (canScheduleExact()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi)
        }
    }

    fun cancel() {
        alarmManager.cancel(pendingIntent())
    }

    private fun pendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, ExitAlarmReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private companion object {
        const val REQUEST_CODE = 1
    }
}

@AndroidEntryPoint
class ExitAlarmReceiver : BroadcastReceiver() {
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var tasks: TaskRepository

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val current = settings.current()
                if (current.notifyOnExit && Notifications.canPost(context)) {
                    val text = current.exitText.ifBlank { context.getString(R.string.notification_exit_text) }
                    // Leaving with activities still open: one tap says "I left, all done"; a tap on the body lets the user pick
                    val openAtExit = current.postWake.enabled && current.postWakeSession?.let { session ->
                        session.msPerMinute == PostWakeTimeline.MINUTE_MILLIS &&
                            !PostWake.timeline(session, tasks.tasks.first(), System.currentTimeMillis()).allResolved
                    } == true
                    val builder = NotificationCompat.Builder(context, Notifications.CHANNEL_EXIT)
                        .setSmallIcon(R.drawable.ic_stat_parakeet)
                        .setContentTitle(context.getString(R.string.notification_exit_title))
                        .setContentText(text)
                        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                        .setCategory(NotificationCompat.CATEGORY_REMINDER)
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setAutoCancel(true)
                    if (openAtExit) {
                        builder.setContentIntent(PendingIntent.getActivity(
                            context, PostWake.RC_PICK_LEAVE,
                            Intent(context, PostWakeActivity::class.java).putExtra(PostWake.EXTRA_PICK_LEAVE, true),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        ))
                        val left = PendingIntent.getBroadcast(
                            context, PostWake.RC_LEAVE_EXIT,
                            Intent(context, PostWakeReceiver::class.java).setAction(PostWake.ACTION_LEAVE),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        )
                        builder.addAction(0, context.getString(R.string.postwake_left_action), left)
                    } else {
                        builder.setContentIntent(PendingIntent.getActivity(
                            context, 0, Intent(context, MainActivity::class.java),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        ))
                    }
                    @Suppress("MissingPermission") // checked by Notifications.canPost
                    NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val NOTIFICATION_ID = Notifications.ID_EXIT
    }
}

/** Re-arms everything after reboot, clock/time-zone changes or when exact-alarm permission changes. */
@AndroidEntryPoint
class RescheduleReceiver : BroadcastReceiver() {
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var scheduler: ExitNotificationScheduler
    @Inject lateinit var alarmSync: AlarmSync
    @Inject lateinit var postWake: PostWake

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val current = settings.current()
                if (current.alarmMode == AlarmMode.INTERNAL) {
                    // Weekly plan: the next occurrence is recomputed from the data, never from a stored moment
                    alarmSync.sync()
                    postWake.refresh() // a morning in progress survives a reboot
                } else {
                    val alarm = current.activeAlarm
                    if (current.notifyOnExit && alarm != null && alarm.exitAtMillis > System.currentTimeMillis()) {
                        scheduler.schedule(alarm.exitAtMillis)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
