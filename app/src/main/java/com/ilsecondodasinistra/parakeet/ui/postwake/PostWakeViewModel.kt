package com.ilsecondodasinistra.parakeet.ui.postwake

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ilsecondodasinistra.parakeet.alarm.PostWake
import com.ilsecondodasinistra.parakeet.data.PostWakeSession
import com.ilsecondodasinistra.parakeet.data.SettingsRepository
import com.ilsecondodasinistra.parakeet.data.TaskRepository
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction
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
)

private data class Source(val session: PostWakeSession?, val summary: Boolean, val ring: Boolean)

@HiltViewModel
class PostWakeViewModel @Inject constructor(
    settings: SettingsRepository,
    tasks: TaskRepository,
    private val postWake: PostWake,
) : ViewModel() {

    private val ticker = flow { while (true) { emit(System.currentTimeMillis()); delay(1000) } }

    val state: StateFlow<PostWakeUi> = combine(
        settings.settings.map { Source(it.postWakeSession, it.postWake.summary, it.postWake.enabled && it.postWake.ring) }.distinctUntilChanged(),
        tasks.tasks,
        ticker,
    ) { (session, summary, ring), catalog, now ->
        PostWakeUi(
            session?.let { PostWake.timeline(it, catalog, now) }, ready = true, summary = summary, ring = ring,
            day = session?.day, demo = session != null && session.msPerMinute != PostWakeTimeline.MINUTE_MILLIS,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PostWakeUi())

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
