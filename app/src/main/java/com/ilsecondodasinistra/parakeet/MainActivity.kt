package com.ilsecondodasinistra.parakeet

import android.content.Intent
import android.os.Bundle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.ilsecondodasinistra.parakeet.alarm.AlarmState
import com.ilsecondodasinistra.parakeet.ui.alarm.AlarmActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.ilsecondodasinistra.parakeet.alarm.PostWake
import com.ilsecondodasinistra.parakeet.data.AlarmMode
import com.ilsecondodasinistra.parakeet.domain.PostWakeEntry
import com.ilsecondodasinistra.parakeet.ui.postwake.PostWakeActivity
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.ilsecondodasinistra.parakeet.ui.about.AboutScreen
import com.ilsecondodasinistra.parakeet.ui.main.MainScreen
import com.ilsecondodasinistra.parakeet.ui.main.MainViewModel
import com.ilsecondodasinistra.parakeet.ui.onboarding.OnboardingScreen
import com.ilsecondodasinistra.parakeet.ui.routines.RoutineEditorScreen
import com.ilsecondodasinistra.parakeet.ui.routines.RoutinesScreen
import com.ilsecondodasinistra.parakeet.ui.stats.ChartFullScreen
import com.ilsecondodasinistra.parakeet.ui.stats.StatsScreen
import com.ilsecondodasinistra.parakeet.ui.settings.SettingsScreen
import com.ilsecondodasinistra.parakeet.ui.theme.ParakeetTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.serialization.Serializable

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @javax.inject.Inject lateinit var syncManager: com.ilsecondodasinistra.parakeet.sync.SyncManager
    @javax.inject.Inject lateinit var settingsRepository: com.ilsecondodasinistra.parakeet.data.SettingsRepository
    @javax.inject.Inject lateinit var taskRepository: com.ilsecondodasinistra.parakeet.data.TaskRepository

    /** The main screen is the one showing (not settings, not onboarding...): remembered when the app goes out of sight. */
    @Volatile private var onHome = false

    /** Keeps the splash screen until the first state (after the one-time data migration) is ready. */
    private var ready = false

    /** Same, until it is known whether a morning in progress has to open on top: the main screen never flashes first. */
    private var morningChecked = true

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { !ready || !morningChecked }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null && isLauncherStart()) {
            morningChecked = false
            lifecycleScope.launch {
                try { openMorningInProgress() } finally { morningChecked = true }
            }
        }
        // Opening Parakeet while the alarm rings leads straight to the screen that stops it
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                AlarmState.ringing.collect { ring ->
                    if (ring != null) {
                        startActivity(Intent(this@MainActivity, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
        }
        // With the app in front: sync once on opening, then every 15 minutes
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { syncManager.foreground() } }
        setContent {
            ParakeetTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    ParakeetRoot(onReady = { ready = true }, onHome = { onHome = it })
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Not tied to the activity: it may be destroyed right after, and the write must still go through
        val home = onHome
        val now = System.currentTimeMillis()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { settingsRepository.setLastLeft(now, home) }
    }

    private fun isLauncherStart() = intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)

    /**
     * A morning is in progress and the app was left on the main screen more than a minute ago: it opens on the ring
     * and list, over the main screen (closing it leads back there). Two small local reads, while the splash screen is still up.
     */
    private suspend fun openMorningInProgress() {
        val s = settingsRepository.current()
        val now = System.currentTimeMillis()
        val timeline = s.postWakeSession?.let { PostWake.timeline(it, taskRepository.tasks.first(), now) }
        val go = PostWakeEntry.shouldOpen(
            s.postWake.enabled, s.postWake.ring, s.alarmMode == AlarmMode.INTERNAL,
            live = timeline != null && !timeline.allResolved && !timeline.exitDue,
            leftOnHome = s.lastLeftOnHome, leftAt = s.lastLeftAt, nowMillis = now,
        )
        if (go) startActivity(Intent(this, PostWakeActivity::class.java))
    }
}

@Serializable private data object MainKey : NavKey
@Serializable private data object SettingsKey : NavKey
@Serializable private data object AboutKey : NavKey
@Serializable private data object RoutinesKey : NavKey
@Serializable private data object StatsKey : NavKey
/** A chart of the statistics on its own: [kind] is a ChartKind, [period] the days shown (0 = all). */
@Serializable private data class ChartKey(val kind: String, val period: Int) : NavKey
/** [forDay]: epoch day the new routine is created for, or -1. */
@Serializable private data class RoutineEditorKey(val id: Long, val forDay: Long) : NavKey

private const val NAV_MILLIS = 320

@Composable
private fun ParakeetRoot(onReady: () -> Unit, onHome: (Boolean) -> Unit, viewModel: MainViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.ready) { if (state.ready) onReady() }
    val backStack = rememberNavBackStack(MainKey)
    val onBack: () -> Unit = { if (backStack.size > 1) backStack.removeLastOrNull() }
    val home = state.ready && !state.showOnboarding && backStack.size == 1
    LaunchedEffect(home) { onHome(home) }

    when {
        !state.ready -> Box(Modifier.fillMaxSize())
        state.showOnboarding -> OnboardingScreen(viewModel)
        else -> NavDisplay(
            backStack = backStack,
            onBack = onBack,
            // Forward: the new screen slides in from the right over the current one
            transitionSpec = {
                (slideInHorizontally(tween(NAV_MILLIS)) { it / 3 } + fadeIn(tween(NAV_MILLIS))) togetherWith
                    (slideOutHorizontally(tween(NAV_MILLIS)) { -it / 6 } + fadeOut(tween(NAV_MILLIS / 2)))
            },
            // Back (button or arrow): the opposite movement
            popTransitionSpec = {
                (slideInHorizontally(tween(NAV_MILLIS)) { -it / 6 } + fadeIn(tween(NAV_MILLIS))) togetherWith
                    (slideOutHorizontally(tween(NAV_MILLIS)) { it / 3 } + fadeOut(tween(NAV_MILLIS / 2)))
            },
            // Predictive back: while dragging, the screen shrinks and moves with the finger, staying opaque
            // (it fades only at the very end), and the screen underneath grows back into place.
            predictivePopTransitionSpec = {
                scaleIn(tween(NAV_MILLIS), initialScale = 0.94f) togetherWith
                    (scaleOut(tween(NAV_MILLIS), targetScale = 0.86f) +
                        slideOutHorizontally(tween(NAV_MILLIS)) { it / 8 } +
                        fadeOut(keyframes { durationMillis = NAV_MILLIS; 1f at NAV_MILLIS * 3 / 4 }))
            },
            entryProvider = entryProvider {
                entry<MainKey> {
                    MainScreen(
                        state = state,
                        viewModel = viewModel,
                        onOpenSettings = { backStack.add(SettingsKey) },
                        onOpenAbout = { backStack.add(AboutKey) },
                        onOpenRoutines = { backStack.add(RoutinesKey) },
                        onOpenStats = { backStack.add(StatsKey) },
                        onEditRoutine = { id, date -> backStack.add(RoutineEditorKey(id, date?.toEpochDay() ?: -1L)) },
                    )
                }
                entry<RoutinesKey> {
                    RoutinesScreen(state, viewModel, onBack = onBack, onEdit = { backStack.add(RoutineEditorKey(it, -1L)) })
                }
                entry<StatsKey> {
                    StatsScreen(onBack = onBack, onOpenRoutines = { backStack.add(RoutinesKey) }, onOpenChart = { kind, period -> backStack.add(ChartKey(kind, period)) })
                }
                entry<ChartKey> { key -> ChartFullScreen(key.kind, key.period, onBack = onBack) }
                entry<RoutineEditorKey> { key ->
                    RoutineEditorScreen(
                        routineId = key.id,
                        forDate = key.forDay.takeIf { it >= 0 }?.let(java.time.LocalDate::ofEpochDay),
                        state = state,
                        viewModel = viewModel,
                        onBack = onBack,
                        // The copy replaces the editor on screen, so back returns to the list
                        onDuplicated = { id -> backStack.removeAt(backStack.lastIndex); backStack.add(RoutineEditorKey(id, -1L)) },
                    )
                }
                entry<SettingsKey> { SettingsScreen(state, viewModel, onBack = onBack) }
                entry<AboutKey> { AboutScreen(onBack = onBack) }
            },
        )
    }
}
