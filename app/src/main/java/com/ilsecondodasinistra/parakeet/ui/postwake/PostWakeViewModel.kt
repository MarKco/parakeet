package com.ilsecondodasinistra.parakeet.ui.postwake

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ilsecondodasinistra.parakeet.alarm.PostWake
import com.ilsecondodasinistra.parakeet.data.PostWakeSession
import com.ilsecondodasinistra.parakeet.data.SettingsRepository
import com.ilsecondodasinistra.parakeet.data.TaskRepository
import com.ilsecondodasinistra.parakeet.domain.MorningLog
import com.ilsecondodasinistra.parakeet.domain.MorningLogBuilder
import com.ilsecondodasinistra.parakeet.domain.MorningSummary
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction
import com.ilsecondodasinistra.parakeet.domain.Task
import com.ilsecondodasinistra.parakeet.domain.PostWakeTimeline
import com.ilsecondodasinistra.parakeet.domain.TimelineState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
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
)

private data class Source(val session: PostWakeSession?, val summary: Boolean, val ring: Boolean, val dismissedDay: Long?)

@HiltViewModel
class PostWakeViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    tasks: TaskRepository,
    private val postWake: PostWake,
) : ViewModel() {

    private val ticker = flow { while (true) { emit(System.currentTimeMillis()); delay(1000) } }

    val state: StateFlow<PostWakeUi> = combine(
        settingsRepository.settings.map { Source(it.postWakeSession, it.postWake.summary, it.postWake.enabled && it.postWake.ring, it.stripDismissedDay) }.distinctUntilChanged(),
        tasks.tasks,
        ticker,
    ) { (session, summary, ring, dismissedDay), catalog, now ->
        val demo = session != null && session.msPerMinute != PostWakeTimeline.MINUTE_MILLIS
        PostWakeUi(
            session?.let { PostWake.timeline(it, catalog, now) }, ready = true, summary = summary, ring = ring,
            day = session?.day, demo = demo, closing = if (session == null || demo || !summary) null else closing(session, catalog, now),
            stripDismissedDay = dismissedDay,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PostWakeUi())

    /** The outcome, as at the exit when it came with something unfinished (the clock does not keep adding lateness after it). */
    private fun closing(session: PostWakeSession, catalog: List<Task>, now: Long): MorningSummary? {
        val state = MorningLogBuilder.settle(now, session.exitAtMillis) { PostWake.timeline(session, catalog, it) }
        if (!state.allResolved && !state.exitDue) return null
        return MorningLogBuilder.close(MorningLog(0, 0, null, 0, null, null), state) { null }?.let(MorningSummary::of)
    }

    /** Close the "how it went" strip of the morning on screen. */
    fun dismissStrip(day: Long) {
        viewModelScope.launch { settingsRepository.dismissPostWakeStrip(day) }
    }

    fun act(taskId: Long, action: PostWakeAction) {
        viewModelScope.launch { postWake.act(taskId, action) }
    }

    /** The user begins another activity without finishing the current one. */
    fun start(taskId: Long) {
        viewModelScope.launch { postWake.start(taskId) }
    }

    /** The screen is on: make sure the notification and the next wake-up match what it shows. */
    fun refresh() {
        viewModelScope.launch { postWake.refresh() }
    }
}
