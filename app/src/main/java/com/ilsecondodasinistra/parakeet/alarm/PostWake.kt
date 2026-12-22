package com.ilsecondodasinistra.parakeet.alarm

import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import androidx.annotation.RequiresApi
import androidx.core.graphics.createBitmap
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.ilsecondodasinistra.parakeet.MainActivity
import com.ilsecondodasinistra.parakeet.R
import com.ilsecondodasinistra.parakeet.data.AlarmMode
import com.ilsecondodasinistra.parakeet.data.MorningLogger
import com.ilsecondodasinistra.parakeet.data.PostWakeSession
import com.ilsecondodasinistra.parakeet.data.SettingsRepository
import com.ilsecondodasinistra.parakeet.data.TaskRepository
import com.ilsecondodasinistra.parakeet.domain.MorningLog
import com.ilsecondodasinistra.parakeet.domain.MorningSummary
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction
import com.ilsecondodasinistra.parakeet.domain.PostWakeEvent
import com.ilsecondodasinistra.parakeet.domain.PostWakeTimeline
import com.ilsecondodasinistra.parakeet.domain.ErodingArgb
import com.ilsecondodasinistra.parakeet.domain.StepColors
import com.ilsecondodasinistra.parakeet.domain.StepState
import com.ilsecondodasinistra.parakeet.domain.StepStatus
import com.ilsecondodasinistra.parakeet.domain.Task
import com.ilsecondodasinistra.parakeet.domain.TaskOrder
import com.ilsecondodasinistra.parakeet.domain.TimelineState
import com.ilsecondodasinistra.parakeet.ui.postwake.PostWakeActivity
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "After the alarm": from Stop to the exit, the day's activities laid end to end ([PostWakeTimeline]).
 * Owns the persisted [PostWakeSession], the ongoing "next thing to do" notification and the AlarmManager
 * wake-ups at the moments the timeline moves on by itself. The ring + list screen reads the same session.
 */
@Singleton
class PostWake @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val tasks: TaskRepository,
    private val alarmSync: AlarmSync,
    private val morningLogger: MorningLogger,
) {
    private val alarmManager = context.getSystemService(AlarmManager::class.java)
    private val mutex = Mutex()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Fire-and-forget [begin], for callers that are about to be destroyed (the stopping alarm service). */
    fun beginAsync() {
        appScope.launch { begin() }
    }

    /**
     * The user stopped the alarm: the morning is recorded for the statistics (not for a test alarm) and the guide begins.
     * The row is written first, so the guide never finds a morning that is not there yet.
     */
    fun stopAsync(test: Boolean) {
        appScope.launch {
            if (!test) runCatching { recordStop() }
            begin()
        }
    }

    private suspend fun recordStop() {
        val s = settings.current()
        val day = s.plan.lastRungDay ?: return
        val schedule = alarmSync.dayFor(LocalDate.ofEpochDay(day))
        val wake = schedule.wakeAt?.toMillis() ?: return
        morningLogger.recordStop(day, wake, System.currentTimeMillis(), s.snoozesUsed, schedule.routine?.id, schedule.routine?.name)
    }

    /**
     * Starts the morning for the occurrence that just rang. Called when the alarm is stopped by the user
     * (not on snooze, not on auto-stop). Returns false when there is nothing to guide: feature off, Clock
     * mode, fewer than two activities, or the exit already passed.
     */
    suspend fun begin(): Boolean = mutex.withLock {
        closeOpenMorning() // the guide of an earlier morning that nobody closed (phone off at the exit)
        settings.clearPostWakeSession() // whatever the outcome below, an older morning must not linger
        val s = settings.current()
        if (!s.postWake.enabled || s.alarmMode != AlarmMode.INTERNAL) return false
        val day = s.plan.lastRungDay ?: return false
        val schedule = alarmSync.dayFor(LocalDate.ofEpochDay(day))
        val wake = schedule.wakeAt ?: return false
        val exit = schedule.exitAt ?: return false
        val byId = tasks.tasks.first().associateBy { it.id }
        val steps = schedule.taskIds.mapNotNull(byId::get) // in the order of the day
        // Two activities at least (the cushion of the plan is not one); the cushion stays in the session for the ring
        if (steps.count { !it.buffer } < 2 || exit.toMillis() <= System.currentTimeMillis()) return false
        start(
            PostWakeSession(
                day, wake.toMillis(), exit.toMillis(), steps.map { it.id }, PostWakeTimeline.MINUTE_MILLIS, emptyList(),
                startedAtMillis = System.currentTimeMillis(), // the plan starts at Stop: a snooze eats the cushion
                alongside = schedule.alongside,
            ),
        )
        true
    }

    /** A rehearsal: the next day's activities (or the checked ones) at 1 minute = 5 seconds, starting now. */
    suspend fun startDemo(): Boolean = mutex.withLock {
        val catalog = tasks.tasks.first()
        val nextDay = alarmSync.next()
        val planned = nextDay?.taskIds.orEmpty()
        val byId = catalog.associateBy { it.id }
        var steps = planned.mapNotNull(byId::get)
        if (steps.count { !it.buffer } < 2) steps = catalog.filter { it.checked }
        if (steps.count { !it.buffer } < 2) steps = catalog
        // Blocks only if the plan used was the day's own
        val plan = steps.filter { !it.buffer }
        val inner = if (planned.isNotEmpty() && plan.all { it.id in planned }) nextDay?.alongside.orEmpty() else emptySet()
        // A handful of activities, and the cushion of the plan if there is one. The handful counts the blocks, not their
        // inner activities (they take no time): a block is never cut in the middle
        var heads = 0
        steps = plan.filter { it.id in inner || ++heads <= DEMO_MAX_STEPS } + steps.filter { it.buffer }
        if (steps.count { !it.buffer } < 2) return false
        val now = System.currentTimeMillis()
        val ids = steps.map { it.id }
        val alongside = TaskOrder.cleanAlongside(ids, inner, catalog)
        val exit = now + TaskOrder.minutes(ids, alongside, catalog) * DEMO_MS_PER_MINUTE
        start(PostWakeSession(LocalDate.now().toEpochDay(), now, exit, ids, DEMO_MS_PER_MINUTE, emptyList(), alongside = alongside))
        true
    }

    /** Records the outcome of the session in the settings, if its morning is over: before it is cleared for a new one. */
    suspend fun closeOpenMorning() {
        val session = settings.current().postWakeSession ?: return
        runCatching { morningLogger.close(session, tasks.tasks.first(), System.currentTimeMillis()) }
    }

    private suspend fun start(session: PostWakeSession) {
        settings.startPostWakeSession(session)
        refreshLocked()
    }

    /**
     * "Done" / "Do it later" / "Skip for today" on [taskId]. Ignored unless that task is the current one (a stale
     * notification tap). [atMillis] is when the user acted: the screen shows the change at once and passes its own
     * time, so what it showed and what is saved are the same event. True when the event was recorded.
     */
    suspend fun act(taskId: Long, action: PostWakeAction, atMillis: Long = System.currentTimeMillis()): Boolean = mutex.withLock {
        val session = settings.current().postWakeSession ?: return@withLock false
        val state = timeline(session, tasks.tasks.first(), atMillis)
        if (state.current?.task?.id != taskId) return@withLock false
        if (action == PostWakeAction.DEFER && !state.canDefer) return@withLock false // nobody else to do first
        if (action == PostWakeAction.DONE && state.current?.task?.group == true) return@withLock false // done by itself
        settings.appendPostWakeEvent(PostWakeEvent(taskId, action, atMillis))
        refreshLocked()
        true
    }

    /**
     * The user begins [targetId] without finishing the current activity: that one is paused and [targetId] is
     * current at once. Ignored unless [targetId] is still waiting. [atMillis] and the result as in [act].
     */
    suspend fun start(targetId: Long, atMillis: Long = System.currentTimeMillis()): Boolean = mutex.withLock {
        val session = settings.current().postWakeSession ?: return@withLock false
        val state = timeline(session, tasks.tasks.first(), atMillis)
        val current = state.current ?: return@withLock false
        if (current.task.id == targetId) return@withLock false
        if (state.steps.none { it.task.id == targetId && it.status == StepStatus.UPCOMING }) return@withLock false
        settings.appendPostWakeEvent(PostWakeEvent(current.task.id, PostWakeAction.START, atMillis, targetId))
        refreshLocked()
        true
    }

    /**
     * Brings back [taskId], skipped for today or ticked as done alongside (by mistake): it waits again at its place.
     * Ignored unless [TimelineState.canRevive]. If the morning had closed with everything resolved, it is reopened.
     * [atMillis] and the result as in [act].
     */
    suspend fun revive(taskId: Long, atMillis: Long = System.currentTimeMillis()): Boolean = mutex.withLock {
        val session = settings.current().postWakeSession ?: return@withLock false
        val state = timeline(session, tasks.tasks.first(), atMillis)
        if (state.steps.none { it.task.id == taskId && state.canRevive(it) }) return@withLock false
        if (state.allResolved) runCatching { morningLogger.reopen(session) }
        settings.appendPostWakeEvent(PostWakeEvent(taskId, PostWakeAction.REVIVE, atMillis))
        refreshLocked()
        true
    }

    /**
     * [taskId], still waiting, was done meanwhile, alongside the current one: done, not timed, its time to the margin.
     * [atMillis] and the result as in [act].
     */
    suspend fun alongside(taskId: Long, atMillis: Long = System.currentTimeMillis()): Boolean = mutex.withLock {
        val session = settings.current().postWakeSession ?: return@withLock false
        val state = timeline(session, tasks.tasks.first(), atMillis)
        if (state.currentIndex < 0 || state.steps.none { it.task.id == taskId && it.status == StepStatus.UPCOMING }) return@withLock false
        settings.appendPostWakeEvent(PostWakeEvent(taskId, PostWakeAction.ALONGSIDE, atMillis))
        refreshLocked()
        true
    }

    /**
     * [taskId], an activity inside a block that is still waiting, is skipped for today ([PostWakeAction.OMIT]) or put off
     * ([PostWakeAction.DETACH]: it leaves its block and becomes an activity of its own). [atMillis] and the result as in [act].
     */
    suspend fun inner(taskId: Long, action: PostWakeAction, atMillis: Long = System.currentTimeMillis()): Boolean = mutex.withLock {
        if (action != PostWakeAction.OMIT && action != PostWakeAction.DETACH) return@withLock false
        val session = settings.current().postWakeSession ?: return@withLock false
        val state = timeline(session, tasks.tasks.first(), atMillis)
        if (state.currentIndex < 0 || state.steps.none { it.task.id == taskId && it.status == StepStatus.UPCOMING && it.innerOf != null }) return@withLock false
        settings.appendPostWakeEvent(PostWakeEvent(taskId, action, atMillis))
        refreshLocked()
        true
    }

    /**
     * "I left": the current activity ends here and every open one is taken as done, except the [notDone] ones (skipped);
     * the morning closes with the real time of leaving, [leftAtMillis] (now when null; never before the current
     * activity began, nor in the future), late if it is past the exit. Ignored unless [TimelineState.canLeave].
     */
    suspend fun leave(leftAtMillis: Long? = null, notDone: Set<Long> = emptySet()): Boolean = mutex.withLock {
        val session = settings.current().postWakeSession ?: return@withLock false
        val now = System.currentTimeMillis()
        val state = timeline(session, tasks.tasks.first(), now)
        val current = state.current?.takeIf { state.canLeave } ?: return@withLock false
        settings.appendPostWakeEvent(leaveEvent(state, current, leftAtMillis, notDone, now))
        refreshLocked()
        NotificationManagerCompat.from(context).cancel(ExitAlarmReceiver.NOTIFICATION_ID) // the "time to leave" one is answered
        true
    }

    /**
     * "I did make it": the exit has passed with activities still open, and the user says they were all done in time.
     * The morning closes on time (see [MorningLogger.rectify]); the activities are done without a duration.
     */
    suspend fun confirmOnTime(): Boolean = mutex.withLock {
        val session = settings.current().postWakeSession ?: return@withLock false
        val now = System.currentTimeMillis()
        // The row of the morning may not be closed yet (the exit has only just passed): close it as it stood
        runCatching { morningLogger.close(session, tasks.tasks.first(), now) }
        val done = morningLogger.rectify(session.day, null, null, LocalDate.now().toEpochDay())
        if (done) refreshLocked()
        done
    }

    /** Re-reads the session and brings notification and wake-ups in line (boundary reached, boot, time change). */
    suspend fun refresh() = mutex.withLock { refreshLocked() }

    /** Ends the session now (feature switched off). */
    suspend fun clear() = mutex.withLock {
        settings.clearPostWakeSession()
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        NotificationManagerCompat.from(context).cancel(ALERT_ID)
        alarmManager.cancel(tickIntent())
    }

    private suspend fun refreshLocked() {
        val s = settings.current()
        val session = s.postWakeSession
        val state = session?.let { timeline(it, tasks.tasks.first(), System.currentTimeMillis()) }
        val next = state?.nextBoundaryMillis
        // The morning is over (plan closed, or the exit came): it goes to the history, and the summary is shown once
        if (session != null && state != null && (state.allResolved || state.exitDue)) {
            if (runCatching { morningLogger.close(session, tasks.tasks.first(), System.currentTimeMillis()) }.getOrDefault(false)) {
                morningLogger.takeSummary(session.day)?.let { log -> if (s.postWake.summary) postSummary(log) }
            }
        }
        if (session == null || state == null || next == null || state.leftAtMillis != null || !s.postWake.enabled) {
            // Exit passed (the "time to leave" notification takes over), the user left, or feature off
            val manager = NotificationManagerCompat.from(context)
            manager.cancel(NOTIFICATION_ID); manager.cancel(ALERT_ID)
            alarmManager.cancel(tickIntent())
            return
        }
        val showing = s.postWake.notify && Notifications.canPost(context)
        if (state.allResolved) NotificationManagerCompat.from(context).cancel(ALERT_ID) // nothing is late any more
        if (showing) post(state, s.postWake.ring)
        else NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        // The one alert of the morning: the margin is gone and the plan no longer fits before the exit
        if (showing && state.overflowMillis > 0 && !session.lateAlerted) {
            postLateAlert(state, s.postWake.ring)
            settings.markPostWakeLateAlerted()
        }
        // The progress bar does not tick by itself: wake up once a minute while the notification is on screen
        val wakeAt = if (showing) minOf(next, System.currentTimeMillis() + state.msPerMinute) else next
        val pi = tickIntent()
        if (alarmManager.canScheduleExact()) alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, wakeAt, pi)
        else alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, wakeAt, pi)
    }

    /** The "how it went" notification of [epochDay], if it is still on screen, says what the morning says now (it was put right). */
    suspend fun refreshSummary(epochDay: Long) {
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        if (runCatching { manager.activeNotifications.none { it.id == SUMMARY_ID } }.getOrDefault(true)) return
        val log = morningLogger.current().firstOrNull { it.epochDay == epochDay } ?: return
        postSummary(log)
    }

    /** The silent "how it went" notification after the exit. */
    private fun postSummary(log: MorningLog) {
        if (!Notifications.canPost(context)) return
        val text = summaryText(context, log)
        val notification = NotificationCompat.Builder(context, Notifications.CHANNEL_POST_WAKE_SUMMARY)
            .setSmallIcon(R.drawable.ic_stat_parakeet)
            .setContentTitle(context.getString(R.string.notif_summary_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setSilent(true)
            .setTimeoutAfter(SUMMARY_TIMEOUT_MILLIS)
            .setContentIntent(openIntent(true))
            .build()
        @Suppress("MissingPermission") // checked above
        NotificationManagerCompat.from(context).notify(SUMMARY_ID, notification)
        // The morning is told: "time to leave", the live one and the late alert have nothing more to say
        Notifications.dismiss(context, Notifications.ID_EXIT, NOTIFICATION_ID, ALERT_ID)
    }

    private fun openIntent(ring: Boolean): PendingIntent = PendingIntent.getActivity(
        context, RC_OPEN,
        Intent(context, if (ring) PostWakeActivity::class.java else MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun post(state: TimelineState, ring: Boolean) {
        val current = state.current
        val exitTime = Instant.ofEpochMilli(state.exitAtMillis).atZone(ZoneId.systemDefault()).format(TIME)
        val spanSeconds = ((state.exitAtMillis - state.wakeAtMillis) / 1000).toInt().coerceAtLeast(1)
        val elapsedSeconds = ((state.nowMillis - state.wakeAtMillis) / 1000).toInt().coerceIn(0, spanSeconds)
        val builder = NotificationCompat.Builder(context, Notifications.CHANNEL_POST_WAKE)
            .setSmallIcon(R.drawable.ic_stat_parakeet)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openIntent(ring))
            // The whole morning, wake-up to exit, filled by the clock (the plain bar of older Android versions)
            .setProgress(spanSeconds, elapsedSeconds, false)
        if (current != null) {
            // The system draws the live clock: down to the end of the planned time, up once the activity runs over
            val next = state.segments.firstOrNull { it.status == StepStatus.UPCOMING } // the next in time, not in the list
            val text = when {
                // Over its time but still within the margin: not late yet, as on the screen
                state.marginEroding -> context.getString(R.string.notif_postwake_eroding, exitTime)
                current.overrun -> context.getString(R.string.notif_postwake_late, exitTime)
                next != null -> context.getString(R.string.notif_postwake_text_next, next.task.name, exitTime)
                else -> context.getString(R.string.notif_postwake_text, exitTime)
            }
            // "(+1)": activities of its block still waiting to be ticked
            val pendingInner = state.steps.count { it.innerOf == current.task.id && it.status == StepStatus.UPCOMING }
            val withInner = if (pendingInner > 0) " (+$pendingInner)" else ""
            // The accent (small icon, buttons) is the colour of this activity's arc: the same colour on the bar
            builder.setColor(StepColors[current.colorIndex % StepColors.size])
                .setContentTitle(boldTitle(context.getString(R.string.notif_postwake_title_now, current.task.name + withInner)))
                .setContentText(text)
                .setShowWhen(true).setWhen(current.plannedEndMillis).setUsesChronometer(true).setChronometerCountDown(!current.overrun)
            // The head of a group is done by itself, when its last activity is ticked in the app
            if (!current.task.group) builder.addAction(0, context.getString(R.string.postwake_done), action(ACTION_DONE, RC_DONE, current.task.id))
            if (state.canDefer) {
                builder.addAction(0, context.getString(R.string.postwake_later), action(ACTION_LATER, RC_LATER, current.task.id))
            }
            // "Skip for today" stays on the screen: from the shade, leaving is what is needed most
            builder.addAction(0, context.getString(R.string.postwake_leave), action(ACTION_LEAVE, RC_LEAVE, current.task.id))
        } else {
            builder.setContentTitle(context.getString(R.string.notif_postwake_all_done))
                .setContentText(context.getString(R.string.notif_postwake_margin, state.marginMinutes, exitTime))
                .setShowWhen(true).setWhen(state.exitAtMillis).setUsesChronometer(true).setChronometerCountDown(true)
        }
        var notification = builder.build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            // Android 16: the bar becomes the ring (one coloured segment per activity, the margin in grey)
            progressStyle(state)?.let { style ->
                val recovered = Notification.Builder.recoverBuilder(context, notification).setStyle(style)
                // From 16 QPR2 (API 36.1) it can also ask to be a Live Update: a chip in the status bar and a place
                // on the lock screen
                if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) recovered.setRequestPromotedOngoing(true)
                notification = recovered.build()
            }
        }
        @Suppress("MissingPermission") // checked by Notifications.canPost
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    /** Bold: the system keeps this style in the title (a larger size it drops, and a Live Update has no custom layout). */
    private fun boldTitle(text: String): CharSequence = SpannableString(text).apply {
        setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** A round marker in the colour of the current activity, with a white edge, to sit on the bar where "now" is. */
    private fun trackerIcon(argb: Int): Icon {
        val size = 96
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.WHITE
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.color = argb
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - 12f, paint)
        return Icon.createWithBitmap(bitmap)
    }

    /** The ring as a segmented bar: the same arcs, the margin at the end, and the clock as progress. */
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun progressStyle(state: TimelineState): Notification.ProgressStyle? {
        fun clamp(t: Long) = t.coerceIn(state.wakeAtMillis, state.exitAtMillis)
        val style = Notification.ProgressStyle().setStyledByProgress(true)
        var total = 0
        // The minutes of a snooze: already gone, in a neutral colour, before the first activity
        val gone = ((clamp(state.startAtMillis) - state.wakeAtMillis) / 1000).toInt()
        if (gone > 0) {
            style.addProgressSegment(Notification.ProgressStyle.Segment(gone).setColor(GONE_ARGB))
            total += gone
        }
        for (s in state.segments) {
            val length = ((clamp(s.endMillis) - clamp(s.startMillis)) / 1000).toInt()
            if (length <= 0) continue
            style.addProgressSegment(Notification.ProgressStyle.Segment(length).setColor(StepColors[s.colorIndex % StepColors.size]))
            total += length
        }
        val lastEnd = state.segments.lastOrNull()?.endMillis ?: state.wakeAtMillis
        val margin = ((state.exitAtMillis - clamp(lastEnd)) / 1000).toInt()
        if (margin > 0) {
            style.addProgressSegment(Notification.ProgressStyle.Segment(margin).setColor(if (state.marginEroding) ErodingArgb else MARGIN_ARGB))
            total += margin
        }
        if (total <= 0) return null
        state.current?.let { style.setProgressTrackerIcon(trackerIcon(StepColors[it.colorIndex % StepColors.size])) }
        return style.setProgress(((state.nowMillis - state.wakeAtMillis) / 1000).toInt().coerceIn(0, total))
    }

    /** Once per morning, when the margin is gone: a heads-up without sound, then it goes away by itself. */
    private fun postLateAlert(state: TimelineState, ring: Boolean) {
        val notification = NotificationCompat.Builder(context, Notifications.CHANNEL_POST_WAKE_ALERT)
            .setSmallIcon(R.drawable.ic_stat_parakeet)
            .setContentTitle(context.getString(R.string.notif_postwake_alert_title))
            .setContentText(context.getString(R.string.notif_postwake_alert_text, state.overflowMinutes))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setTimeoutAfter(ALERT_TIMEOUT_MILLIS)
            .setContentIntent(openIntent(ring))
            .build()
        @Suppress("MissingPermission") // checked by the caller
        NotificationManagerCompat.from(context).notify(ALERT_ID, notification)
    }

    private fun action(action: String, requestCode: Int, taskId: Long): PendingIntent = PendingIntent.getBroadcast(
        context, requestCode,
        Intent(context, PostWakeReceiver::class.java).setAction(action).putExtra(EXTRA_TASK, taskId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun tickIntent(): PendingIntent = PendingIntent.getBroadcast(
        context, RC_TICK, Intent(context, PostWakeReceiver::class.java).setAction(ACTION_TICK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun java.time.LocalDateTime.toMillis(): Long = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    companion object {
        /** The event of leaving: the same rules for the screen (which shows it at once) and for what is saved. */
        fun leaveEvent(state: TimelineState, current: StepState, leftAtMillis: Long?, notDone: Set<Long>, nowMillis: Long): PostWakeEvent {
            val at = (leftAtMillis ?: nowMillis).coerceIn(minOf(current.startMillis, nowMillis), nowMillis)
            val open = state.steps.filter { it.status == StepStatus.CURRENT || it.status == StepStatus.UPCOMING }.map { it.task.id }.toSet()
            val said = notDone.intersect(open)
            // A group whose activities are all left undone was not done itself
            val groups = state.steps.filter { it.task.group && it.task.id in open }.filter { head ->
                state.steps.filter { it.innerOf == head.task.id }.all { it.task.id in said || it.status == StepStatus.SKIPPED }
            }.map { it.task.id }
            return PostWakeEvent(current.task.id, PostWakeAction.LEAVE, at, notDone = said + groups)
        }

        const val EXTRA_PICK_LEAVE = "pick_leave"
        const val RC_PICK_LEAVE = 27
        const val RC_LEAVE_EXIT = 28
        const val ACTION_TICK = "com.ilsecondodasinistra.parakeet.POSTWAKE_TICK"
        const val ACTION_DONE = "com.ilsecondodasinistra.parakeet.POSTWAKE_DONE"
        const val ACTION_LATER = "com.ilsecondodasinistra.parakeet.POSTWAKE_LATER"
        const val ACTION_SKIP = "com.ilsecondodasinistra.parakeet.POSTWAKE_SKIP"
        const val ACTION_ON_TIME = "com.ilsecondodasinistra.parakeet.POSTWAKE_ON_TIME"
        const val ACTION_LEAVE = "com.ilsecondodasinistra.parakeet.POSTWAKE_LEAVE"
        const val EXTRA_TASK = "task"
        private const val NOTIFICATION_ID = Notifications.ID_POST_WAKE
        private const val RC_TICK = 20
        private const val RC_DONE = 21
        private const val RC_LATER = 22
        private const val RC_OPEN = 23
        const val RC_ON_TIME = 25
        private const val RC_LEAVE = 26
        private const val ALERT_ID = Notifications.ID_POST_WAKE_ALERT
        private const val SUMMARY_ID = Notifications.ID_POST_WAKE_SUMMARY
        private const val SUMMARY_TIMEOUT_MILLIS = 6 * 3600_000L
        private const val ALERT_TIMEOUT_MILLIS = 30_000L
        private const val MARGIN_ARGB = 0xFF70756A.toInt()
        private const val GONE_ARGB = 0xFFB4B9AC.toInt()
        private const val DEMO_MS_PER_MINUTE = 5_000L
        private const val DEMO_MAX_STEPS = 5
        private val TIME: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

        /** The session resolved against the catalog (edited names show up, deleted activities drop out). */
        fun timeline(session: PostWakeSession, catalog: List<Task>, nowMillis: Long): TimelineState {
            val byId = catalog.associateBy { it.id }
            val planned = session.taskIds.mapNotNull(byId::get)
            return PostWakeTimeline.compute(
                session.wakeAtMillis, session.exitAtMillis, planned.filter { !it.buffer },
                session.events, nowMillis, session.msPerMinute,
                bufferMillis = planned.filter { it.buffer }.sumOf { it.minutes } * session.msPerMinute,
                startAtMillis = session.startedAtMillis,
                alongside = session.alongside,
            )
        }
    }
}

/** The one line of the summary of a morning, for the notification. */
fun summaryText(context: Context, log: MorningLog): String = when (val s = MorningSummary.of(log)) {
    is MorningSummary.OnTime ->
        if (s.earlyMinutes >= 1) context.getString(R.string.summary_on_time_early, s.earlyMinutes) else context.getString(R.string.summary_on_time)
    is MorningSummary.Late -> when {
        s.culprit == null -> context.getString(R.string.summary_late, s.lateMinutes)
        s.stillOpen -> context.getString(R.string.summary_late_open, s.lateMinutes, s.culprit)
        else -> context.getString(R.string.summary_late_over, s.lateMinutes, s.culprit)
    }
    null -> ""
}

/** Notification buttons ("Done", "Do it later", "I'm leaving now") and the wake-up at each moment the timeline moves on. */
@AndroidEntryPoint
class PostWakeReceiver : BroadcastReceiver() {
    @Inject lateinit var postWake: PostWake

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val taskId = intent.getLongExtra(PostWake.EXTRA_TASK, -1L)
        CoroutineScope(Dispatchers.Default).launch {
            try {
                when (intent.action) {
                    PostWake.ACTION_DONE -> postWake.act(taskId, PostWakeAction.DONE)
                    PostWake.ACTION_LATER -> postWake.act(taskId, PostWakeAction.DEFER)
                    PostWake.ACTION_SKIP -> postWake.act(taskId, PostWakeAction.SKIP)
                    PostWake.ACTION_LEAVE -> {
                        postWake.leave()
                        NotificationManagerCompat.from(context).cancel(ExitAlarmReceiver.NOTIFICATION_ID)
                    }
                    PostWake.ACTION_ON_TIME -> {
                        postWake.confirmOnTime()
                        NotificationManagerCompat.from(context).cancel(ExitAlarmReceiver.NOTIFICATION_ID)
                    }
                    else -> postWake.refresh()
                }
            } finally {
                pending.finish()
            }
        }
    }
}
