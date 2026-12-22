package com.ilsecondodasinistra.parakeet.ui.postwake

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ilsecondodasinistra.parakeet.R
import com.ilsecondodasinistra.parakeet.ui.RectifySheet
import com.ilsecondodasinistra.parakeet.domain.MorningSummary
import com.ilsecondodasinistra.parakeet.domain.TimelineState
import com.ilsecondodasinistra.parakeet.ui.stats.morningSummaryText
import com.ilsecondodasinistra.parakeet.ui.theme.ParakeetLime

/**
 * The morning in progress, on the main screen: the same coloured bar as the ongoing notification, the activity
 * under way and the time left in it. A tap opens the ring + list. Nothing when there is no morning to show.
 */
@Composable
fun PostWakeStrip(onOpen: () -> Unit, modifier: Modifier = Modifier, viewModel: PostWakeViewModel = hiltViewModel()) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val timeline = ui.timeline
    if (!ui.ring || timeline == null) return
    val closing = ui.closing
    val day = ui.day
    var sheet by rememberSaveable { mutableStateOf(false) }
    when {
        !timeline.allResolved && !timeline.exitDue -> LiveStrip(timeline, onOpen, modifier)
        closing != null && day != null && day != ui.stripDismissedDay ->
            ClosingStrip(closing, onOpen, onDismiss = { viewModel.dismissStrip(day) }, onRectify = if (ui.canRectify) ({ sheet = true }) else null, modifier)
    }
    val log = ui.log
    if (sheet && log != null) {
        RectifySheet(log, onSave = { leftAt, done -> viewModel.rectify(log.epochDay, leftAt, done) }, onDismiss = { sheet = false })
    }
}

/** After the morning: how it went, until it is closed with the cross (it comes back with the next morning). */
@Composable
private fun ClosingStrip(summary: MorningSummary, onOpen: () -> Unit, onDismiss: () -> Unit, onRectify: (() -> Unit)?, modifier: Modifier) {
    val accent = if (summary is MorningSummary.Late) LateColor else ParakeetLime
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = accent.copy(alpha = 0.16f),
        modifier = modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.postwake_open), onClick = onOpen),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                morningSummaryText(summary), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).padding(vertical = 12.dp),
            )
            if (onRectify != null) TextButton(onClick = onRectify) { Text(stringResource(R.string.rectify_action)) }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_postwake_strip_close))
            }
        }
    }
}

@Composable
private fun LiveStrip(state: TimelineState, onOpen: () -> Unit, modifier: Modifier) {
    val current = state.current
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.postwake_open), onClick = onOpen),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (current != null) stringResource(R.string.notif_postwake_title_now, current.task.name) else stringResource(R.string.postwake_title),
                        style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (current != null) {
                        val late = current.overrun
                        Text(
                            if (late) stringResource(R.string.postwake_late_row, durationText(state.nowMillis - current.plannedEndMillis))
                            else stringResource(R.string.postwake_left, durationText(current.plannedEndMillis - state.nowMillis)),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (late) (if (state.marginEroding) erodingTextColor else LateColor) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                        )
                    }
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            }
            Row { MorningBar(state, Modifier.weight(1f).height(12.dp)); Spacer(Modifier.width(8.dp)) }
        }
    }
}

private val GoneColor = Color(0xFFB4B9AC)

/** Wake-up to exit as one bar: a coloured piece per activity, the margin in grey (amber while it is being eaten), a dot where "now" is; what is past is solid. */
@Composable
private fun MorningBar(state: TimelineState, modifier: Modifier = Modifier) {
    val edge = MaterialTheme.colorScheme.surfaceContainer
    Canvas(modifier) {
        val span = (state.exitAtMillis - state.wakeAtMillis).coerceAtLeast(1).toFloat()
        fun x(t: Long) = ((t - state.wakeAtMillis) / span).coerceIn(0f, 1f) * size.width
        val gap = 2.dp.toPx()
        val barH = 8.dp.toPx()
        val top = (size.height - barH) / 2
        val radius = CornerRadius(barH / 2)
        val nowX = x(state.nowMillis)

        fun piece(from: Float, to: Float, color: Color) {
            val w = to - from - gap
            if (w <= 0f) return
            val offset = Offset(from + gap / 2, top)
            val box = Size(w, barH)
            drawRoundRect(color.copy(alpha = 0.3f), offset, box, radius)
            clipRect(right = nowX) { drawRoundRect(color, offset, box, radius) }
        }
        // The minutes of a snooze are gone before the plan starts: a thin line, not to be taken for margin
        val goneW = x(state.startAtMillis) - gap
        val goneH = 2.dp.toPx()
        if (goneW > 0f) drawRoundRect(GoneColor, Offset(gap / 2, (size.height - goneH) / 2), Size(goneW, goneH), CornerRadius(goneH / 2))
        state.segments.forEach { piece(x(it.startMillis), x(it.endMillis), stepColor(it.colorIndex)) }
        val lastEnd = state.segments.lastOrNull()?.endMillis ?: state.startAtMillis
        piece(x(lastEnd), size.width, marginColor(state))

        val dot = (state.current?.let { stepColor(it.colorIndex) }) ?: MarginColor
        val r = size.height / 2
        val cx = nowX.coerceIn(r, size.width - r)
        drawCircle(Color.White, r, Offset(cx, size.height / 2))
        drawCircle(dot, r - 2.dp.toPx(), Offset(cx, size.height / 2))
    }
}
