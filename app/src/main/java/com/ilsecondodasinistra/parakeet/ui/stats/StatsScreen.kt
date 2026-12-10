package com.ilsecondodasinistra.parakeet.ui.stats

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ilsecondodasinistra.parakeet.BuildConfig
import com.ilsecondodasinistra.parakeet.R
import com.ilsecondodasinistra.parakeet.domain.MorningStats
import com.ilsecondodasinistra.parakeet.domain.RoutineColors
import com.ilsecondodasinistra.parakeet.domain.Stats
import com.ilsecondodasinistra.parakeet.domain.Suggestion
import com.ilsecondodasinistra.parakeet.ui.postwake.LateColor
import com.ilsecondodasinistra.parakeet.ui.theme.ParakeetLime
import kotlinx.coroutines.launch
import java.time.format.TextStyle
import java.util.Locale

private val Periods = listOf(7, 30, 90, 0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(onBack: () -> Unit, onOpenRoutines: () -> Unit, onOpenChart: (kind: String, periodDays: Int) -> Unit, viewModel: StatsViewModel = hiltViewModel()) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            val text = viewModel.csv()
            val ok = runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } }.isSuccess
            Toast.makeText(context, if (ok) R.string.stats_exported else R.string.stats_export_failed, Toast.LENGTH_SHORT).show()
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            text = { Text(stringResource(R.string.stats_clear_confirm)) },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; viewModel.clear() }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.stats_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back)) }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = null) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.stats_export)) },
                                enabled = ui.total > 0,
                                onClick = { menu = false; export.launch("parakeet-mornings.csv") },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.stats_clear)) },
                                enabled = ui.total > 0,
                                onClick = { menu = false; confirmClear = true },
                            )
                            if (BuildConfig.DEBUG) {
                                DropdownMenuItem(text = { Text("Debug: demo data") }, onClick = { menu = false; viewModel.seedDemo() })
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            val stats = ui.stats
            if (!ui.loaded || stats == null) return@Box
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Periods.forEach { d ->
                        FilterChip(
                            selected = ui.periodDays == d,
                            onClick = { viewModel.setPeriod(d) },
                            label = { Text(if (d == 0) stringResource(R.string.stats_period_all) else stringResource(R.string.stats_period_days, d)) },
                            modifier = Modifier.heightIn(min = 40.dp),
                        )
                    }
                }
                if (stats.overview.mornings == 0) {
                    StatsCard { Text(stringResource(R.string.stats_empty_period), style = MaterialTheme.typography.bodyMedium) }
                } else {
                    SuggestionsSection(ui.suggestions, ui.dismissed, stats.overview.followed, ui.simple, viewModel, onOpenRoutines)
                    OverviewCard(stats)
                    TimesCard(stats) { onOpenChart(ChartKind.TIMES, ui.periodDays) }
                    SnoozeCard(stats) { onOpenChart(ChartKind.SNOOZE, ui.periodDays) }
                    if (stats.overview.followed > 0) {
                        LateCard(stats) { onOpenChart(ChartKind.LATE, ui.periodDays) }
                        SnoozeCorrelationCard(stats)
                        TasksCard(stats) { onOpenChart(ChartKind.TASKS, ui.periodDays) }
                        if (!ui.simple) {
                            WeekdaysCard(stats)
                            RoutinesCard(stats)
                        }
                    } else {
                        StatsCard { Text(stringResource(R.string.stats_need_followed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatsCard(title: String? = null, hint: String? = null, onExpand: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (onExpand != null) {
                        IconButton(onClick = onExpand, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Outlined.Fullscreen, contentDescription = stringResource(R.string.cd_expand, title))
                        }
                    }
                }
            }
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

@Composable
private fun Kpi(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun OverviewCard(stats: Stats) {
    val o = stats.overview
    StatsCard(stringResource(R.string.stats_overview_title)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            o.onTimeRate?.let { Kpi(stringResource(R.string.stats_kpi_on_time), "${(it * 100).toInt()}%") }
            if (o.followed > 0) {
                Kpi(stringResource(R.string.stats_kpi_late), stringResource(R.string.stats_times, o.late))
                if (o.late > 0) Kpi(stringResource(R.string.stats_kpi_avg_late), stringResource(R.string.stats_minutes, o.avgLateMinutes))
            }
            o.avgLostMinutes?.let { Kpi(stringResource(R.string.stats_kpi_lost), stringResource(R.string.stats_minutes, it)) }
            Kpi(stringResource(R.string.stats_kpi_snoozes), "%.1f".format(o.avgSnoozes))
        }
    }
}

@Composable
private fun TimesCard(stats: Stats, onExpand: () -> Unit) {
    val pts = stats.points
    val wake = Color(RoutineColors[0]); val stop = Color(RoutineColors[2])
    val description = stringResource(R.string.stats_chart_times_desc, pts.size, clock(pts.minOf { it.wakeMinute }), clock(pts.maxOf { it.wakeMinute }))
    StatsCard(stringResource(R.string.stats_chart_times_title), onExpand = onExpand) {
        TimeOfDayChart(pts, wake, stop, description)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Legend(wake, stringResource(R.string.stats_legend_wake))
            Legend(stop, stringResource(R.string.stats_legend_stop))
        }
    }
}

@Composable
private fun LateCard(stats: Stats, onExpand: () -> Unit) {
    val o = stats.overview
    val description = stringResource(R.string.stats_chart_late_desc, o.late, o.followed, o.avgLateMinutes)
    StatsCard(stringResource(R.string.stats_chart_late_title), hint = stringResource(R.string.stats_chart_late_hint), onExpand = onExpand) {
        LateBarsChart(stats.points, LateColor, ParakeetLime, description)
    }
}

@Composable
private fun TasksCard(stats: Stats, onExpand: () -> Unit) {
    val rows = stats.tasks.filter { it.observations > 0 }.take(8)
    if (rows.isEmpty()) return
    StatsCard(stringResource(R.string.stats_tasks_title), hint = stringResource(R.string.stats_tasks_hint), onExpand = onExpand) {
        val scaleMax = rows.maxOf { maxOf(it.plannedMin.toFloat(), it.avgActualMin) }.coerceAtLeast(1f)
        rows.forEach { t -> TaskRow(t, scaleMax, showObservations = false) }
    }
}

/** One activity: planned against real, the lateness it adds, how often it is skipped. */
@Composable
internal fun TaskRow(t: com.ilsecondodasinistra.parakeet.domain.TaskStat, scaleMax: Float, showObservations: Boolean) {
    val over = t.avgActualMin > t.plannedMin
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.stats_task_row, t.plannedMin, Math.round(t.avgActualMin)), style = MaterialTheme.typography.bodySmall)
        }
        Bar(t.plannedMin / scaleMax, MaterialTheme.colorScheme.outline)
        Bar(t.avgActualMin / scaleMax, if (over) LateColor else ParakeetLime)
        t.lateContributionMin?.takeIf { it >= 1f }?.let {
            Text(stringResource(R.string.stats_task_late, Math.round(it)), style = MaterialTheme.typography.bodySmall, color = LateColor)
        }
        if (t.skipped > 0) {
            Text(pluralStringResource(R.plurals.stats_task_skipped, t.skipped, t.skipped, t.appearances), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (showObservations) {
            Text(stringResource(R.string.stats_task_obs, t.observations), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Minutes between the alarm and Stop, morning by morning. */
@Composable
private fun SnoozeCard(stats: Stats, onExpand: () -> Unit) {
    val pts = stats.points.filter { it.lostMinutes != null }
    if (pts.isEmpty()) return
    val o = stats.overview
    val description = stringResource(R.string.stats_chart_snooze_desc, pts.size, o.avgLostMinutes ?: 0, pts.maxOf { it.lostMinutes!! })
    StatsCard(stringResource(R.string.stats_chart_snooze_title), hint = stringResource(R.string.stats_chart_snooze_hint), onExpand = onExpand) {
        LateBarsChart(stats.points, Color(RoutineColors[2]), null, description, valueOf = { it.lostMinutes })
    }
}

/** Is it worth snoozing less (or setting the alarm earlier)? Lateness at the exit by how many snoozes the morning had. */
@Composable
private fun SnoozeCorrelationCard(stats: Stats) {
    val buckets = stats.snoozeBuckets
    if (buckets.sumOf { it.followed } == 0) return
    val none = buckets.first { it.label == 0 }
    val some = buckets.filter { it.label != 0 }
    val someFollowed = some.sumOf { it.followed }
    val someLate = some.sumOf { it.late }
    StatsCard(stringResource(R.string.stats_snooze_corr_title), hint = stringResource(R.string.stats_snooze_corr_hint)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            buckets.forEach { b ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.height(64.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.fillMaxWidth().fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
                        if (b.followed > 0) {
                            Box(
                                Modifier.fillMaxWidth().height((64 * b.lateRate).coerceAtLeast(3f).dp).clip(RoundedCornerShape(6.dp))
                                    .background(if (b.late > 0) LateColor else ParakeetLime),
                            )
                        }
                    }
                    Text(
                        when (b.label) {
                            0 -> stringResource(R.string.stats_snooze_none)
                            1 -> stringResource(R.string.stats_snooze_some)
                            else -> stringResource(R.string.stats_snooze_many)
                        },
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(if (b.followed == 0) "–" else "${b.late}/${b.followed}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        // Words only when both sides have enough mornings to compare
        if (none.followed >= 3 && someFollowed >= 3) {
            val withRate = (100f * someLate / someFollowed).toInt()
            val withoutRate = (100f * none.late / none.followed).toInt()
            Text(
                if (withRate - withoutRate >= 20) stringResource(R.string.stats_snooze_insight_worse, withRate, withoutRate)
                else stringResource(R.string.stats_snooze_insight_same),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun Bar(fraction: Float, color: Color) {
    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).fillMaxHeight().clip(CircleShape).background(color))
    }
}

@Composable
private fun WeekdaysCard(stats: Stats) {
    StatsCard(stringResource(R.string.stats_weekdays_title), hint = stringResource(R.string.stats_weekdays_hint)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            stats.weekdays.forEach { w ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.height(64.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.fillMaxWidth().fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
                        if (w.followed > 0) {
                            Box(
                                Modifier.fillMaxWidth().height((64 * w.lateRate).coerceAtLeast(3f).dp).clip(RoundedCornerShape(6.dp))
                                    .background(if (w.late > 0) LateColor else ParakeetLime),
                            )
                        }
                    }
                    Text(w.day.getDisplayName(TextStyle.SHORT, Locale.getDefault()), style = MaterialTheme.typography.labelSmall)
                    Text(if (w.followed == 0) "–" else "${w.late}/${w.followed}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun RoutinesCard(stats: Stats) {
    if (stats.routines.isEmpty()) return
    StatsCard(stringResource(R.string.stats_routines_title)) {
        stats.routines.forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.name.ifEmpty { "–" }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.stats_routine_row, r.mornings, r.late), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

// ---- suggestions --------------------------------------------------------------------------------

@Composable
fun suggestionText(s: Suggestion): String = when (s) {
    is Suggestion.Extend -> stringResource(R.string.sugg_extend, s.name, s.suggestedMin, s.currentMin, s.overrunCount, s.observations)
    is Suggestion.Weekday -> stringResource(R.string.sugg_weekday, s.day.getDisplayName(TextStyle.FULL, Locale.getDefault()), s.late, s.followed)
    is Suggestion.Skipped -> stringResource(R.string.sugg_skipped, s.name, s.skipped, s.appearances)
    is Suggestion.Block -> stringResource(R.string.sugg_block, s.name, s.hostName, s.count, s.appearances)
    is Suggestion.Snoozing -> stringResource(R.string.sugg_snoozing, s.avgLostMinutes)
}

@Composable
private fun SuggestionsSection(
    all: List<Suggestion>,
    dismissed: Set<String>,
    followed: Int,
    simple: Boolean,
    viewModel: StatsViewModel,
    onOpenRoutines: () -> Unit,
) {
    StatsCard(stringResource(R.string.stats_suggestions_title)) {
        val open = all.filter { it.id !in dismissed }
        if (all.isEmpty()) {
            Text(
                if (followed < MorningStats.MIN_MORNINGS) stringResource(R.string.stats_suggestions_wait, MorningStats.MIN_MORNINGS)
                else stringResource(R.string.stats_suggestions_none),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        open.forEach { s ->
            SuggestionRow(s, simple = simple, onApply = { (s as? Suggestion.Extend)?.let(viewModel::apply) }, onOpenRoutines = onOpenRoutines, onDismiss = { viewModel.dismiss(s.id) })
        }
        if (all.isNotEmpty() && open.isEmpty()) {
            Text(stringResource(R.string.stats_suggestions_closed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SuggestionRow(s: Suggestion, simple: Boolean, onApply: () -> Unit, onOpenRoutines: () -> Unit, onDismiss: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(suggestionText(s), style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (s) {
                is Suggestion.Extend -> FilledTonalButton(onClick = onApply, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.sugg_extend_action, s.suggestedMin))
                }
                // Simple mode has no routines screen to open
                is Suggestion.Weekday, is Suggestion.Skipped, is Suggestion.Block -> if (!simple) TextButton(onClick = onOpenRoutines, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.sugg_open_routines))
                }
                is Suggestion.Snoozing -> {}
            }
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.sugg_dismiss)) }
        }
    }
}

/** The card on the main screen: one open hint, closable. "Apply" (only for a longer time) always asks nothing more: the tap is the approval. */
@Composable
fun SuggestionCard(s: Suggestion, onApply: (Suggestion.Extend) -> Unit, onOpenStats: () -> Unit, onDismiss: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.sugg_card_title), style = MaterialTheme.typography.titleSmall)
                    Text(suggestionText(s), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_close)) }
            }
            Row {
                if (s is Suggestion.Extend) {
                    TextButton(onClick = { onApply(s) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.sugg_extend_action, s.suggestedMin)) }
                }
                TextButton(onClick = onOpenStats, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.sugg_open_stats)) }
            }
        }
    }
}
