package com.ilsecondodasinistra.parakeet.ui.postwake

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ilsecondodasinistra.parakeet.alarm.PostWake
import com.ilsecondodasinistra.parakeet.data.MorningLogger
import com.ilsecondodasinistra.parakeet.data.PostWakeSession
import com.ilsecondodasinistra.parakeet.data.SettingsRepository
import com.ilsecondodasinistra.parakeet.data.TaskRepository
import com.ilsecondodasinistra.parakeet.domain.MorningLog
import com.ilsecondodasinistra.parakeet.domain.MorningLogBuilder
import com.ilsecondodasinistra.parakeet.domain.MorningRectify
import com.ilsecondodasinistra.parakeet.domain.MorningSummary
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction
import com.ilsecondodasinistra.parakeet.domain.PostWakeEvent
import com.ilsecondodasinistra.parakeet.domain.StepStatus
import com.ilsecondodasinistra.parakeet.domain.Task
import com.ilsecondodasinistra.parakeet.domain.PostWakeTimeline
import com.ilsecondodasinistra.parakeet.domain.TimelineState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** [timeline] is null until a session exists; [ready] says the first read of the settings is done. */
data class PostWakeUi(
    val timeline: TimelineState? = null,
    val ready: Boolean = false,
    val summary: Boolean = true,
    /** The feature is on and the ring + list screen is allowed: what the strip on the main screen needs to lead there. */
    val ring: Boolean = false,
    /** Epoch day of the session, to tell which morning the strip's "closed" belongs to; null without a session. */
    val day: Long? = null,
    /** A rehearsal (sped-up clock), not a real morning. */
    val demo: Boolean = false,
    /** How the morning went, once it is over (plan closed or exit reached); null while it is still open, and for a rehearsal. */
    val closing: MorningSummary? = null,
    /** Epoch day of the morning whose closing strip was closed by the user. */
    val stripDismissedDay: Long? = null,
    /** The saved log of the session's morning, if it is closed: what the summary is read from once the user may have put it right. */
    val log: MorningLog? = null,
    /** The morning can be put right: exit passed with activities open, and the saved morning says so. */
    val canRectify: Boolean = false,
    /** ... and some activity is still open in it: the "I did make it" shortcut makes sense. */
    val canConfirm: Boolean = false,
)

private data class Source(val session: PostWakeSession?, val summary: Boolean, val ring: Boolean, val dismissedDay: Long?)

@HiltViewModel
class PostWakeViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    tasks: TaskRepository,
    private val postWake: PostWake,
    private val morningLogger: MorningLogger,
) : ViewModel() {

    /**
     * What the user just did and the disk has not confirmed yet: it is applied to the screen at once (the saving waits
     * for the disk and for the lock the notification work holds), then drops out when the saved session has it.
     */
    private val pending = MutableStateFlow<List<PostWakeEvent>>(emptyList())

    private val ticker = flow { while (true) { emit(System.currentTimeMillis()); delay(1000) } }

    val state: StateFlow<PostWakeUi> = combine(
        settingsRepository.settings.map { Source(it.postWakeSession, it.postWake.summary, it.postWake.enabled && it.postWake.ring, it.stripDismissedDay) }.distinctUntilChanged(),
        tasks.tasks,
        ticker,
        pending,
        morningLogger.logs,
    ) { (savedSession, summary, ring, dismissedDay), catalog, tick, unsaved, logs ->
        // The saved session plus what is not saved yet (of this session only: an older one's leftovers do not count)
        val extra = savedSession?.let { s -> unsaved.filter { it !in s.events && it.atMillis >= s.startedAtMillis } }.orEmpty()
        val session = if (extra.isEmpty()) savedSession else savedSession?.copy(events = savedSession.events + extra)
        // An event is never in the future of the clock the timeline is read at: the tick can be up to a second old, and
        // once the event is saved it would be ignored (and the screen would flash back) until the next tick
        val now = maxOf(tick, session?.events?.maxOfOrNull { it.atMillis } ?: 0L)
        val demo = session != null && session.msPerMinute != PostWakeTimeline.MINUTE_MILLIS
        val log = if (session == null || demo) null else logs.firstOrNull { it.epochDay == session.day && it.followed }
        PostWakeUi(
            session?.let { PostWake.timeline(it, catalog, now) }, ready = true, summary = summary, ring = ring,
            day = session?.day, demo = demo, closing = if (session == null || demo || !summary) null else log?.let(MorningSummary::of) ?: closing(session, catalog, now),
            stripDismissedDay = dismissedDay, log = log,
            canRectify = log != null && MorningRectify.canRectify(log, java.time.LocalDate.now().toEpochDay()),
            canConfirm = log != null && MorningRectify.canRectify(log, java.time.LocalDate.now().toEpochDay()) && MorningRectify.openTasks(log).isNotEmpty(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PostWakeUi())

    /** The outcome, as at the exit when it came with something unfinished (the clock does not keep adding lateness after it). */
    private fun closing(session: PostWakeSession, catalog: List<Task>, now: Long): MorningSummary? {
        val state = MorningLogBuilder.settle(now, session.exitAtMillis) { PostWake.timeline(session, catalog, it) }
        if (!state.allResolved && !state.exitDue) return null
        return MorningLogBuilder.close(MorningLog(0, 0, null, 0, null, null), state) { null }?.let(MorningSummary::of)
    }

    /** The user puts the morning right with the sheet (see [MorningRectify]). */
    fun rectify(epochDay: Long, leftAtMillis: Long?, doneUids: Set<String>) {
        viewModelScope.launch { morningLogger.rectify(epochDay, leftAtMillis, doneUids, java.time.LocalDate.now().toEpochDay()) }
    }

    /** "I did make it": see [PostWake.confirmOnTime]. */
    fun confirmOnTime() {
        viewModelScope.launch { postWake.confirmOnTime() }
    }

    /** Close the "how it went" strip of the morning on screen. */
    fun dismissStrip(day: Long) {
        viewModelScope.launch { settingsRepository.dismissPostWakeStrip(day) }
    }

    fun act(taskId: Long, action: PostWakeAction) {
        val timeline = state.value.timeline ?: return
        if (timeline.current?.task?.id != taskId) return
        if (action == PostWakeAction.DEFER && !timeline.canDefer) return
        if (action == PostWakeAction.DONE && timeline.current?.task?.group == true) return
        val now = System.currentTimeMillis()
        record(PostWakeEvent(taskId, action, now)) { postWake.act(taskId, action, now) }
    }

    /** The user begins another activity without finishing the current one. */
    fun start(taskId: Long) {
        val timeline = state.value.timeline ?: return
        val current = timeline.current ?: return
        if (current.task.id == taskId || timeline.steps.none { it.task.id == taskId && it.status == StepStatus.UPCOMING }) return
        val now = System.currentTimeMillis()
        record(PostWakeEvent(current.task.id, PostWakeAction.START, now, taskId)) { postWake.start(taskId, now) }
    }

    /** A task skipped, or ticked as done alongside, by mistake is brought back: it waits again at its place. */
    fun revive(taskId: Long) {
        val timeline = state.value.timeline ?: return
        if (timeline.steps.none { it.task.id == taskId && timeline.canRevive(it) }) return
        val now = System.currentTimeMillis()
        record(PostWakeEvent(taskId, PostWakeAction.REVIVE, now)) { postWake.revive(taskId, now) }
    }

    /** A waiting task was done meanwhile, alongside the current one (the ✓ on its row). */
    fun alongside(taskId: Long) {
        val timeline = state.value.timeline ?: return
        if (timeline.currentIndex < 0 || timeline.steps.none { it.task.id == taskId && it.status == StepStatus.UPCOMING }) return
        val now = System.currentTimeMillis()
        record(PostWakeEvent(taskId, PostWakeAction.ALONGSIDE, now)) { postWake.alongside(taskId, now) }
    }

    /** An activity inside a block is skipped for today (OMIT) or put off, out of its block (DETACH): see [PostWake.inner]. */
    fun inner(taskId: Long, action: PostWakeAction) {
        val timeline = state.value.timeline ?: return
        if (timeline.currentIndex < 0 || timeline.steps.none { it.task.id == taskId && it.status == StepStatus.UPCOMING && it.innerOf != null }) return
        val now = System.currentTimeMillis()
        record(PostWakeEvent(taskId, action, now)) { postWake.inner(taskId, action, now) }
    }

    /** "I left": see [PostWake.leave]. [leftAtMillis] null = now; [notDone] are the activities the user did not manage. */
    fun leave(leftAtMillis: Long? = null, notDone: Set<Long> = emptySet()) {
        val timeline = state.value.timeline ?: return
        val current = timeline.current?.takeIf { timeline.canLeave } ?: return
        val now = System.currentTimeMillis()
        record(PostWake.leaveEvent(timeline, current, leftAtMillis, notDone, now)) { postWake.leave(leftAtMillis, notDone) }
    }

    /** Shows [event] now and saves it; if the saving turns it down (the situation changed meanwhile) the screen goes back. */
    private fun record(event: PostWakeEvent, save: suspend () -> Boolean) {
        pending.value += event
        viewModelScope.launch {
            if (!save()) pending.value -= event
        }
    }

    /** The screen is on: make sure the notification and the next wake-up match what it shows. */
    fun refresh() {
        viewModelScope.launch { postWake.refresh() }
    }
}
