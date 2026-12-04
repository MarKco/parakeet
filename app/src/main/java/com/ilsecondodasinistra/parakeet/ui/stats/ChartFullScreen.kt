package com.ilsecondodasinistra.parakeet.ui.stats

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ilsecondodasinistra.parakeet.R
import com.ilsecondodasinistra.parakeet.domain.LogTask
import com.ilsecondodasinistra.parakeet.domain.MorningLog
import com.ilsecondodasinistra.parakeet.domain.MorningStats
import com.ilsecondodasinistra.parakeet.domain.MorningSummary
import com.ilsecondodasinistra.parakeet.domain.RoutineColors
import com.ilsecondodasinistra.parakeet.ui.postwake.LateColor
import com.ilsecondodasinistra.parakeet.ui.theme.ParakeetLime
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.ZoneId
import java.time.Instant

object ChartKind {
    const val TIMES = "times"
    const val LATE = "late"
    const val SNOOZE = "snooze"
    const val TASKS = "tasks"
}

private val ShortDay: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")
private val LongDay: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/**
 * A chart on its own, as large as the screen (landscape is the natural way to hold it, but it follows the sensor like
 * the rest of the app). System bars go away while it is open and come back with a swipe. Zoom, scroll, tap a morning
 * for its detail. [kind] is a [ChartKind]; [periodDays] is the period the statistics screen was showing.
 */
@Composable
fun ChartFullScreen(kind: String, periodDays: Int, onBack: () -> Unit, viewModel: StatsViewModel = hiltViewModel()) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    // The period of the screen that opened this one, once: a rotation brings this back and must not undo the user's choice
    var periodApplied by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!periodApplied) { viewModel.setPeriod(periodDays); periodApplied = true } }

    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.activity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back)) }
                Text(stringResource(titleOf(kind)), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                listOf(7, 30, 90, 0).forEach { d ->
                    FilterChip(
                        selected = ui.periodDays == d,
                        onClick = { viewModel.setPeriod(d) },
                        label = { Text(if (d == 0) stringResource(R.string.stats_period_all) else stringResource(R.string.stats_period_days, d), maxLines = 1) },
                        modifier = Modifier.padding(start = 6.dp).heightIn(min = 40.dp),
                    )
                }
            }
            val stats = ui.stats
            if (!ui.loaded) {
                // first read of the history: nothing to say yet
            } else if (stats == null || ui.logs.isEmpty()) {
                Text(stringResource(R.string.stats_empty_period), modifier = Modifier.padding(16.dp))
            } else when (kind) {
                ChartKind.TIMES -> TimesFull(ui.logs)
                ChartKind.LATE -> BarsFull(ui.logs.filter { it.followed }, late = true)
                ChartKind.SNOOZE -> BarsFull(ui.logs.filter { it.lostMinutes != null }, late = false)
                else -> TasksFull(stats)
            }
        }
    }
}

private fun titleOf(kind: String) = when (kind) {
    ChartKind.TIMES -> R.string.stats_chart_times_title
    ChartKind.LATE -> R.string.stats_chart_late_title
    ChartKind.SNOOZE -> R.string.stats_chart_snooze_title
    else -> R.string.stats_tasks_title
}

// ---- the two charts over time ------------------------------------------------------------------

@Composable
private fun TimesFull(logs: List<MorningLog>) {
    val zone = ZoneId.systemDefault()
    val points = remember(logs) { MorningStats.compute(logs, zone).points }
    val wake = Color(RoutineColors[0]); val stop = Color(RoutineColors[2])
    val measurer = rememberTextMeasurer()
    val axis = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    var selected by remember(logs.size) { mutableIntStateOf(-1) }
    var along by remember { mutableStateOf(0f) }
    val values = points.flatMap { listOfNotNull(it.wakeMinute, it.stopMinute) }
    val lo = Math.floorDiv(values.min() - 10, 30) * 30
    val hi = (-Math.floorDiv(-(values.max() + 10), 30) * 30).coerceAtLeast(lo + 30)
    ChartWithDetail(logs, selected, along, { i, a -> selected = i; along = a }) {
        ZoomableChart(
            n = points.size, selected = selected, onSelect = { i, a -> selected = i; along = a },
            description = stringResource(R.string.stats_chart_times_desc, points.size, clock(points.minOf { it.wakeMinute }), clock(points.maxOf { it.wakeMinute })),
            xLabel = { LocalDate.ofEpochDay(points[it].epochDay).format(ShortDay) },
        ) { p ->
            fun y(m: Int) = p.height - (m - lo).toFloat() / (hi - lo) * p.height
            val step = if (hi - lo > 180) 60 else 30
            var m = lo
            while (m <= hi) {
                drawLine(grid, Offset(p.left, y(m)), Offset(p.left + p.width, y(m)), strokeWidth = 1f)
                drawText(measurer, clock(m), Offset(0f, y(m) - 7.dp.toPx()), TextStyle(fontSize = 10.sp, color = axis))
                m += step
            }
            fun line(color: Color, pick: (com.ilsecondodasinistra.parakeet.domain.DayPoint) -> Int?) = p.clipped {
                val pts = points.mapIndexedNotNull { i, d -> pick(d)?.let { Offset(p.xOf(i), y(it)) } }
                if (pts.size > 1) drawPath(Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }, color, style = Stroke(2.dp.toPx()))
                if (p.slot > 6.dp.toPx()) pts.forEach { drawCircle(color, 3.5.dp.toPx(), it) }
            }
            line(stop) { it.stopMinute }
            line(wake) { it.wakeMinute }
        }
    }
}

/** Bars per morning: lateness at the exit ([late] true) or minutes between the alarm and Stop. */
@Composable
private fun BarsFull(logs: List<MorningLog>, late: Boolean) {
    if (logs.isEmpty()) { Text(stringResource(R.string.stats_empty_period), modifier = Modifier.padding(16.dp)); return }
    val measurer = rememberTextMeasurer()
    val axis = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    val color = if (late) LateColor else Color(RoutineColors[2])
    val ok = ParakeetLime
    fun value(l: MorningLog): Int = if (late) ((l.lateMillis + 59_999L) / 60_000L).toInt() else l.lostMinutes ?: 0
    val top = (logs.maxOf { value(it) }.coerceAtLeast(5)).let { -Math.floorDiv(-it, 5) * 5 }
    var selected by remember(logs.size, late) { mutableIntStateOf(-1) }
    var along by remember { mutableStateOf(0f) }
    ChartWithDetail(logs, selected, along, { i, a -> selected = i; along = a }) {
        ZoomableChart(
            n = logs.size, selected = selected, onSelect = { i, a -> selected = i; along = a },
            description = stringResource(if (late) R.string.stats_chart_late_title else R.string.stats_chart_snooze_title),
            xLabel = { LocalDate.ofEpochDay(logs[it].epochDay).format(ShortDay) },
        ) { p ->
            val quarter = top / 4
            for (g in 0..4) {
                val v = if (g == 4) top else g * quarter
                val y = p.height - v.toFloat() / top * p.height
                drawLine(grid, Offset(p.left, y), Offset(p.left + p.width, y), strokeWidth = 1f)
                drawText(measurer, "$v", Offset(0f, (y - 7.dp.toPx()).coerceAtLeast(0f)), TextStyle(fontSize = 10.sp, color = axis))
            }
            val bar = (p.slot * 0.7f).coerceIn(2.dp.toPx(), 36.dp.toPx())
            p.clipped {
                logs.forEachIndexed { i, l ->
                    if (!p.visible(i)) return@forEachIndexed
                    val v = value(l)
                    val x = p.xOf(i)
                    if (v > 0) {
                        val h = v.toFloat() / top * p.height
                        drawRect(color, Offset(x - bar / 2, p.height - h), Size(bar, h))
                    } else if (late) {
                        drawRect(ok, Offset(x - bar / 2, p.height - 3.dp.toPx()), Size(bar, 3.dp.toPx()))
                    }
                }
            }
        }
    }
}

/** The chart on the left, the detail of the tapped morning on the side away from the tap so the finger never covers it. */
@Composable
private fun ChartWithDetail(
    logs: List<MorningLog>, selected: Int, along: Float, onDrop: (Int, Float) -> Unit,
    viewModel: StatsViewModel = hiltViewModel(), chart: @Composable () -> Unit,
) {
    // The morning being put right (epoch day), if the sheet is open
    var rectifyDay by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Long?>(null) }
    Box(Modifier.fillMaxSize()) {
        chart()
        logs.getOrNull(selected)?.let { log ->
            Box(Modifier.align(if (along > 0.5f) Alignment.TopStart else Alignment.TopEnd).padding(start = 48.dp, end = 12.dp, top = 4.dp)) {
                MorningDetail(log, onClose = { onDrop(-1, 0f) }, onRectify = { rectifyDay = log.epochDay })
            }
        }
    }
    rectifyDay?.let { d ->
        logs.firstOrNull { it.epochDay == d }?.let { log ->
            com.ilsecondodasinistra.parakeet.ui.RectifySheet(
                log, onSave = { leftAt, done -> viewModel.rectify(d, leftAt, done) }, onDismiss = { rectifyDay = null },
            )
        }
    }
}

// ---- what happened that morning -------------------------------------------------------------------

@Composable
fun morningSummaryText(s: MorningSummary): String = when (s) {
    is MorningSummary.OnTime ->
        if (s.earlyMinutes >= 1) stringResource(R.string.summary_on_time_early, s.earlyMinutes) else stringResource(R.string.summary_on_time)
    is MorningSummary.Late -> when {
        s.culprit == null -> stringResource(R.string.summary_late, s.lateMinutes)
        s.stillOpen -> stringResource(R.string.summary_late_open, s.lateMinutes, s.culprit)
        else -> stringResource(R.string.summary_late_over, s.lateMinutes, s.culprit)
    }
}

@Composable
private fun MorningDetail(log: MorningLog, onClose: () -> Unit, onRectify: () -> Unit) {
    val zone = ZoneId.systemDefault()
    fun time(ms: Long?) = ms?.let { val t = Instant.ofEpochMilli(it).atZone(zone).toLocalTime(); clock(t.hour * 60 + t.minute) }.orEmpty()
    Surface(
        shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 4.dp,
        modifier = Modifier.widthIn(max = 300.dp),
    ) {
        Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(start = 14.dp, top = 8.dp, end = 4.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(LocalDate.ofEpochDay(log.epochDay).format(LongDay), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_close)) }
            }
            log.routineName?.takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(stringResource(R.string.detail_times, time(log.wakeAtMillis), time(log.stopAtMillis)), style = MaterialTheme.typography.bodyMedium)
            log.lostMinutes?.takeIf { it > 0 || log.snoozes > 0 }?.let {
                Text(stringResource(R.string.detail_lost, it, androidx.compose.ui.platform.LocalContext.current.resources.getQuantityString(R.plurals.snooze_count, log.snoozes, log.snoozes)), style = MaterialTheme.typography.bodyMedium)
            }
            MorningSummary.of(log)?.let {
                Text(morningSummaryText(it), style = MaterialTheme.typography.bodyMedium, color = if (log.late) LateColor else MaterialTheme.colorScheme.onSurface)
            }
            if (androidx.compose.runtime.remember(log) { com.ilsecondodasinistra.parakeet.domain.MorningRectify.canRectify(log, LocalDate.now().toEpochDay()) }) {
                androidx.compose.material3.TextButton(onClick = onRectify) { Text(stringResource(R.string.rectify_action)) }
            }
            log.tasks.forEach { t ->
                Row(Modifier.padding(top = 4.dp, end = 10.dp)) {
                    Text(t.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when {
                            t.actualMin != null -> stringResource(R.string.stats_task_row, t.plannedMin, t.actualMin)
                            t.status == LogTask.SKIPPED -> stringResource(R.string.detail_task_skipped, t.plannedMin)
                            t.status == LogTask.DONE -> stringResource(R.string.detail_task_done_untimed, t.plannedMin)
                            else -> stringResource(R.string.detail_task_open, t.plannedMin)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (t.actualMin != null && t.actualMin > t.plannedMin) LateColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ---- activities, all of them -------------------------------------------------------------------

@Composable
private fun TasksFull(stats: com.ilsecondodasinistra.parakeet.domain.Stats) {
    val rows = stats.tasks.filter { it.observations > 0 }
    if (rows.isEmpty()) { Text(stringResource(R.string.stats_empty_period), modifier = Modifier.padding(16.dp)); return }
    val scaleMax = rows.maxOf { maxOf(it.plannedMin.toFloat(), it.avgActualMin) }.coerceAtLeast(1f)
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
        items(rows, key = { it.uid }) { t -> TaskRow(t, scaleMax, showObservations = true) }
    }
}
