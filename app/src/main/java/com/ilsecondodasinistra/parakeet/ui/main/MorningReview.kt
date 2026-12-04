package com.ilsecondodasinistra.parakeet.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ilsecondodasinistra.parakeet.R
import com.ilsecondodasinistra.parakeet.domain.MorningLog
import com.ilsecondodasinistra.parakeet.domain.MorningRectify
import com.ilsecondodasinistra.parakeet.domain.MorningReview
import com.ilsecondodasinistra.parakeet.domain.MorningSummary
import com.ilsecondodasinistra.parakeet.domain.Review
import com.ilsecondodasinistra.parakeet.domain.ReviewTask
import com.ilsecondodasinistra.parakeet.domain.TaskVerdict
import com.ilsecondodasinistra.parakeet.ui.formatDuration
import com.ilsecondodasinistra.parakeet.ui.postwake.LateColor
import com.ilsecondodasinistra.parakeet.ui.stats.clock
import com.ilsecondodasinistra.parakeet.ui.stats.morningSummaryText
import com.ilsecondodasinistra.parakeet.ui.theme.ParakeetLime
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * How a morning that already happened went, in place of the plan: the outcome, the times, each activity against its
 * time, how it compares with the usual mornings, and the way to the statistics.
 */
@Composable
fun MorningReviewCard(log: MorningLog, all: List<MorningLog>, onOpenStats: () -> Unit, onRectify: (MorningLog) -> Unit = {}, modifier: Modifier = Modifier) {
    val review = remember(log, all) { MorningReview.of(log, all) }
    val zone = ZoneId.systemDefault()
    fun time(ms: Long?) = ms?.let { val t = Instant.ofEpochMilli(it).atZone(zone).toLocalTime(); clock(t.hour * 60 + t.minute) }.orEmpty()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.review_title), style = MaterialTheme.typography.titleMedium)
            MorningSummary.of(log)?.let { s ->
                Text(
                    morningSummaryText(s), style = MaterialTheme.typography.bodyLarge,
                    color = if (log.late) LateColor else MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(stringResource(R.string.detail_times, time(log.wakeAtMillis), time(log.stopAtMillis)), style = MaterialTheme.typography.bodyMedium)
            val lost = log.lostMinutes
            if (lost != null && (lost > 0 || log.snoozes > 0)) {
                val snoozes = LocalContext.current.resources.getQuantityString(R.plurals.snooze_count, log.snoozes, log.snoozes)
                Text(stringResource(R.string.detail_lost, lost, snoozes), style = MaterialTheme.typography.bodySmall, color = muted)
            }
            if (log.exitAtMillis != null) {
                Text(
                    stringResource(R.string.review_exit_line, time(log.exitAtMillis), formatDuration(log.tasks.sumOf { it.plannedMin })),
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
            }
            if (!log.followed) {
                Text(stringResource(R.string.review_no_activity), style = MaterialTheme.typography.bodySmall, color = muted)
            } else {
                review.tasks.forEach { TaskLine(it) }
                Comparison(review)
            }
            Row(Modifier.fillMaxWidth()) {
                TextButton(onClick = onOpenStats, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.sugg_open_stats)) }
                if (remember(log) { MorningRectify.canRectify(log, LocalDate.now().toEpochDay()) }) {
                    TextButton(onClick = { onRectify(log) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.rectify_action)) }
                }
            }
        }
    }
}

@Composable
private fun TaskLine(t: ReviewTask) {
    val (label, color) = when (val v = t.verdict) {
        is TaskVerdict.Early -> stringResource(R.string.review_early, -v.delta) to ParakeetLime.darker()
        TaskVerdict.OnTime -> stringResource(R.string.review_on_time) to MaterialTheme.colorScheme.onSurfaceVariant
        is TaskVerdict.Over -> stringResource(R.string.review_over, v.delta) to LateColor
        TaskVerdict.Skipped -> stringResource(R.string.review_skipped) to MaterialTheme.colorScheme.onSurfaceVariant
        TaskVerdict.Unrecorded -> stringResource(R.string.review_unrecorded) to MaterialTheme.colorScheme.onSurfaceVariant
        TaskVerdict.Untouched -> stringResource(R.string.review_untouched) to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().padding(end = 8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(t.task.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (t.task.actualMin != null) stringResource(R.string.stats_task_row, t.task.plannedMin, t.task.actualMin)
                else stringResource(R.string.stats_minutes, t.task.plannedMin),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(label, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

@Composable
private fun Comparison(review: Review) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    review.versusAverage?.let { v ->
        Text(
            when {
                v.lateDelta < 0 -> stringResource(R.string.review_vs_better, -v.lateDelta, v.averageLate)
                v.lateDelta > 0 -> stringResource(R.string.review_vs_worse, v.lateDelta, v.averageLate)
                else -> stringResource(R.string.review_vs_same, v.averageLate)
            },
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp),
        )
        v.lostDelta?.takeIf { it != 0 }?.let {
            Text(
                if (it < 0) stringResource(R.string.review_lost_less, -it) else stringResource(R.string.review_lost_more, it),
                style = MaterialTheme.typography.bodySmall, color = muted,
            )
        }
    }
    review.worstTask?.let { w ->
        Text(stringResource(R.string.review_worst, w.name, w.actualMin!! - w.plannedMin), style = MaterialTheme.typography.bodySmall, color = muted)
    }
    review.onTimeStreak?.let { Text(stringResource(R.string.review_streak, it), style = MaterialTheme.typography.bodyMedium, color = ParakeetLime.darker()) }
}

/** The lime of the app is too light for text on a light card: a darker take of it. */
private fun Color.darker(): Color = Color(red * 0.62f, green * 0.62f, blue * 0.62f, alpha)
