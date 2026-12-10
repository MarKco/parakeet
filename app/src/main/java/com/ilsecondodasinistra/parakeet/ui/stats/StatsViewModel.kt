package com.ilsecondodasinistra.parakeet.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ilsecondodasinistra.parakeet.data.MorningLogger
import com.ilsecondodasinistra.parakeet.data.PlanMode
import com.ilsecondodasinistra.parakeet.data.SettingsRepository
import com.ilsecondodasinistra.parakeet.data.TaskRepository
import com.ilsecondodasinistra.parakeet.domain.LogOutcome
import com.ilsecondodasinistra.parakeet.domain.LogTask
import com.ilsecondodasinistra.parakeet.domain.MorningLog
import com.ilsecondodasinistra.parakeet.domain.MorningStats
import com.ilsecondodasinistra.parakeet.domain.Stats
import com.ilsecondodasinistra.parakeet.domain.Suggestion
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlin.random.Random

/** [periodDays] 0 = the whole history. */
data class StatsUi(
    val loaded: Boolean = false,
    val periodDays: Int = 30,
    val total: Int = 0,
    val stats: Stats? = null,
    /** The mornings of the period, oldest first: what the charts are drawn from. */
    val logs: List<MorningLog> = emptyList(),
    /** Every hint (not only the ones left open): the screen lists them all. */
    val suggestions: List<Suggestion> = emptyList(),
    val dismissed: Set<String> = emptySet(),
    val todayEpochDay: Long = 0,
    /** Simple mode: one alarm at a time, no weekly routines: the cards about routines and weekdays say nothing there. */
    val simple: Boolean = false,
)

@HiltViewModel
class StatsViewModel @Inject constructor(
    private val logger: MorningLogger,
    private val settings: SettingsRepository,
    private val tasks: TaskRepository,
) : ViewModel() {

    private val period = MutableStateFlow(30)

    val state: StateFlow<StatsUi> = combine(logger.logs, period, settings.settings) { logs, days, s ->
        val today = LocalDate.now().toEpochDay()
        val shown = if (days == 0) logs else logs.filter { it.epochDay > today - days }
        StatsUi(
            loaded = true, periodDays = days, total = logs.size,
            stats = MorningStats.compute(shown),
            logs = shown.sortedBy { it.epochDay },
            suggestions = MorningStats.suggestions(logs, today).filter { s.planMode != PlanMode.SIMPLE || (it !is Suggestion.Weekday && it !is Suggestion.Block) },
            dismissed = s.dismissedSuggestions,
            todayEpochDay = today,
            simple = s.planMode == PlanMode.SIMPLE,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsUi())

    /** The user puts a morning of the last days right (see [MorningRectify]). */
    fun rectify(epochDay: Long, leftAtMillis: Long?, doneUids: Set<String>) {
        viewModelScope.launch { logger.rectify(epochDay, leftAtMillis, doneUids, LocalDate.now().toEpochDay()) }
    }

    fun setPeriod(days: Int) { period.update { days } }

    fun dismiss(id: String) { viewModelScope.launch { settings.dismissSuggestion(id) } }

    /** Only on the user's tap: the activity gets the suggested minutes. */
    fun apply(s: Suggestion.Extend) {
        viewModelScope.launch {
            if (tasks.setMinutesByUid(s.uid, s.suggestedMin)) settings.dismissSuggestion(s.id)
        }
    }

    suspend fun csv(): String = MorningStats.csv(logger.current(), ZoneId.systemDefault())

    /** Clears the history here and, through the sync, on the other devices. */
    fun clear() { viewModelScope.launch { logger.clearAll() } }

    /** Debug builds: two months of made-up mornings, a few of the habits the hints look for. */
    fun seedDemo() {
        viewModelScope.launch {
            val rnd = Random(42)
            val today = LocalDate.now()
            val zone = ZoneId.systemDefault()
            val logs = (0..60).map { back ->
                val day = today.minusDays(back.toLong())
                val wake = day.atTime(6, 30 + rnd.nextInt(0, 20)).atZone(zone).toInstant().toEpochMilli()
                val snoozes = rnd.nextInt(0, 4)
                val stop = wake + (snoozes * 10 + rnd.nextInt(0, 6)) * 60_000L
                val exit = day.atTime(8, 15).atZone(zone).toInstant().toEpochMilli()
                val breakfast = 15 + rnd.nextInt(2, 9) // habitually over its 15 minutes
                val shower = 8 + rnd.nextInt(0, 5)
                val plan = listOf(
                    LogTask("demo-shower", "Shower", 10, shower, LogTask.DONE),
                    LogTask("demo-breakfast", "Breakfast", 15, breakfast, LogTask.DONE),
                    LogTask("demo-bag", "Pack the bag", 5, if (rnd.nextInt(10) < 7) null else 4, if (rnd.nextInt(10) < 7) LogTask.SKIPPED else LogTask.DONE),
                )
                val lost = (day.dayOfWeek.value == 1 && rnd.nextInt(10) < 8) || rnd.nextInt(10) < 3
                val late = if (lost) rnd.nextInt(2, 14) * 60_000L else 0L
                MorningLog(
                    epochDay = day.toEpochDay(), wakeAtMillis = wake, stopAtMillis = stop, snoozes = snoozes,
                    routineUid = "demo-routine", routineName = "Work days", exitAtMillis = exit,
                    outcome = if (lost) LogOutcome.LATE else LogOutcome.ON_TIME, lateMillis = late,
                    finishedAtMillis = exit + late - (if (lost) 0 else rnd.nextInt(1, 9) * 60_000L), tasks = plan,
                )
            }
            logger.putAll(logs)
        }
    }
}
