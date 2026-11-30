package com.ilsecondodasinistra.parakeet.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ilsecondodasinistra.parakeet.domain.DayPoint
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val DayLabel: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")

fun clock(minuteOfDay: Int): String = "%d:%02d".format(minuteOfDay / 60 % 24, minuteOfDay % 60)

/** Left margin for the axis labels, in dp. */
private const val AXIS_DP = 40f
private const val BOTTOM_DP = 20f

/**
 * The alarm and the Stop over time: minutes since midnight on the vertical axis, days on the horizontal one. Two lines
 * ([wake] = scheduled, [stop] = when it was stopped) and a dot per morning.
 */
@Composable
fun TimeOfDayChart(points: List<DayPoint>, wakeColor: Color, stopColor: Color, description: String, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.fillMaxWidth().height(200.dp).semantics { contentDescription = description }) {
        if (points.isEmpty()) return@Canvas
        val values = points.flatMap { listOfNotNull(it.wakeMinute, it.stopMinute) }
        val lo = (values.min() - 10).floorTo(30)
        val hi = (values.max() + 10).ceilTo(30).coerceAtLeast(lo + 30)
        val left = AXIS_DP.dp.toPx(); val bottom = BOTTOM_DP.dp.toPx()
        val w = size.width - left; val h = size.height - bottom
        fun y(m: Int) = h - (m - lo).toFloat() / (hi - lo) * h
        val first = points.first().epochDay; val span = (points.last().epochDay - first).coerceAtLeast(1)
        fun x(day: Long) = left + (day - first).toFloat() / span * w
        // grid every 30 or 60 minutes
        val step = if (hi - lo > 180) 60 else 30
        var m = lo
        while (m <= hi) {
            drawLine(gridColor, Offset(left, y(m)), Offset(size.width, y(m)), strokeWidth = 1f)
            axisLabel(measurer, clock(m), Offset(0f, y(m) - 7.dp.toPx()), axisColor)
            m += step
        }
        axisLabel(measurer, LocalDate.ofEpochDay(first).format(DayLabel), Offset(left, h + 4.dp.toPx()), axisColor)
        if (span > 0) {
            val last = LocalDate.ofEpochDay(points.last().epochDay).format(DayLabel)
            val width = measurer.measure(last, TextStyle(fontSize = 10.sp)).size.width
            axisLabel(measurer, last, Offset(size.width - width, h + 4.dp.toPx()), axisColor)
        }
        fun line(color: Color, pick: (DayPoint) -> Int?) {
            val pts = points.mapNotNull { p -> pick(p)?.let { Offset(x(p.epochDay), y(it)) } }
            if (pts.size > 1) {
                val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
                drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
            }
            if (pts.size <= 45) pts.forEach { drawCircle(color, 3.dp.toPx(), it) }
        }
        line(stopColor) { it.stopMinute }
        line(wakeColor) { it.wakeMinute }
    }
}

/** Minutes of lateness per followed morning: a coral bar when late, a small tick of [okColor] when on time. */
@Composable
fun LateBarsChart(
    points: List<DayPoint>, lateColor: Color, okColor: Color?, description: String, modifier: Modifier = Modifier,
    valueOf: (DayPoint) -> Int? = { it.lateMinutes },
) {
    val measurer = rememberTextMeasurer()
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val followed = points.filter { valueOf(it) != null }
    Canvas(modifier.fillMaxWidth().height(140.dp).semantics { contentDescription = description }) {
        if (followed.isEmpty()) return@Canvas
        val top = (followed.maxOf { valueOf(it)!! }.coerceAtLeast(5)).ceilTo(5)
        val left = AXIS_DP.dp.toPx(); val bottom = BOTTOM_DP.dp.toPx()
        val w = size.width - left; val h = size.height - bottom
        drawLine(gridColor, Offset(left, h), Offset(size.width, h), strokeWidth = 1f)
        axisLabel(measurer, "0", Offset(0f, h - 7.dp.toPx()), axisColor)
        axisLabel(measurer, "$top min", Offset(0f, 0f), axisColor)
        val slot = w / followed.size
        val bar = (slot * 0.7f).coerceIn(2.dp.toPx(), 18.dp.toPx())
        followed.forEachIndexed { i, p ->
            val cx = left + slot * (i + 0.5f)
            val late = valueOf(p)!!
            if (late > 0) {
                val bh = late.toFloat() / top * h
                drawRect(lateColor, Offset(cx - bar / 2, h - bh), Size(bar, bh))
            } else if (okColor != null) {
                drawRect(okColor, Offset(cx - bar / 2, h - 3.dp.toPx()), Size(bar, 3.dp.toPx()))
            }
        }
        axisLabel(measurer, LocalDate.ofEpochDay(followed.first().epochDay).format(DayLabel), Offset(left, h + 4.dp.toPx()), axisColor)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.axisLabel(measurer: TextMeasurer, text: String, at: Offset, color: Color) {
    drawText(measurer, text, at, TextStyle(fontSize = 10.sp, color = color))
}

private fun Int.floorTo(step: Int) = Math.floorDiv(this, step) * step
private fun Int.ceilTo(step: Int) = -Math.floorDiv(-this, step) * step
