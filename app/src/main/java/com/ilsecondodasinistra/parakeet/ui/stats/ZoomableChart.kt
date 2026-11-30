package com.ilsecondodasinistra.parakeet.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * What a chart needs to draw in the current viewport: the plot rectangle ([left], [width], [height]) and where each of
 * the [n] mornings sits. [xOf] already accounts for zoom and scroll; use [clipped] for what must stay inside the plot.
 */
class Plot(val left: Float, val width: Float, val height: Float, val slot: Float, val offset: Float, val n: Int, private val scope: DrawScope) {
    fun xOf(i: Int): Float = left + slot * (i + 0.5f) - offset
    fun visible(i: Int): Boolean = xOf(i) in (left - slot)..(left + width + slot)
    fun clipped(block: DrawScope.() -> Unit) = scope.clipRect(left, 0f, left + width, height) { block() }
}

private const val MAX_VISIBLE_MIN = 7

/**
 * A time chart you can read in detail: pinch to zoom, drag to scroll along the mornings, tap to select one
 * ([onSelect] gets its index and how far along the width the tap was, or -1 when the selection is dropped).
 * Zoom and scroll restart when [n] changes (another period).
 */
@Composable
fun ZoomableChart(
    n: Int,
    selected: Int,
    onSelect: (index: Int, along: Float) -> Unit,
    description: String,
    xLabel: (Int) -> String,
    modifier: Modifier = Modifier,
    draw: DrawScope.(Plot) -> Unit,
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val selectColor = MaterialTheme.colorScheme.onSurface
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelect by rememberUpdatedState(onSelect)
    var size by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember(n) { mutableFloatStateOf(1f) }
    var offset by remember(n) { mutableFloatStateOf(0f) }
    val left = with(density) { 44.dp.toPx() }
    val right = with(density) { 12.dp.toPx() }
    val bottom = with(density) { 24.dp.toPx() }

    fun plotWidth() = (size.width - left - right).coerceAtLeast(1f)
    fun maxScale() = max(1f, n / MAX_VISIBLE_MIN.toFloat())
    fun clampOffset(o: Float, s: Float): Float = o.coerceIn(0f, max(0f, plotWidth() * s - plotWidth()))

    Canvas(
        modifier.fillMaxSize()
            .semantics { contentDescription = description }
            .onSizeChanged { size = it }
            .pointerInput(n) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, maxScale())
                    // the point under the fingers stays under the fingers
                    val anchor = centroid.x - left
                    val scrolled = (offset + anchor) * (newScale / scale) - anchor - pan.x
                    scale = newScale
                    offset = clampOffset(scrolled, newScale)
                }
            }
            .pointerInput(n) {
                detectTapGestures { pos ->
                    if (n == 0 || pos.x < left || pos.x > left + plotWidth()) return@detectTapGestures
                    val slot = plotWidth() * scale / n
                    val index = ((pos.x - left + offset) / slot).toInt().coerceIn(0, n - 1)
                    if (index == currentSelected) currentOnSelect(-1, 0f) else currentOnSelect(index, (pos.x - left) / plotWidth())
                }
            },
    ) {
        if (n == 0 || size.width == 0) return@Canvas
        val h = this.size.height - bottom
        val slot = plotWidth() * scale / n
        val off = clampOffset(offset, scale)
        val plot = Plot(left, plotWidth(), h, slot, off, n, this)
        draw(plot)
        // the selected morning: a vertical line through the plot
        if (selected in 0 until n && plot.visible(selected)) {
            plot.clipped { drawLine(selectColor.copy(alpha = 0.5f), Offset(plot.xOf(selected), 0f), Offset(plot.xOf(selected), h), strokeWidth = 1.5f) }
        }
        // dates along the bottom, as many as fit
        val step = max(1, ceil(with(density) { 72.dp.toPx() } / slot).toInt())
        var i = 0
        while (i < n) {
            if (plot.visible(i) && plot.xOf(i) in left..(left + plotWidth())) {
                val text = xLabel(i)
                val w = measurer.measure(text, TextStyle(fontSize = 10.sp)).size.width
                val x = min(max(plot.xOf(i) - w / 2f, left), left + plotWidth() - w)
                drawText(measurer, text, Offset(x, h + with(density) { 4.dp.toPx() }), TextStyle(fontSize = 10.sp, color = axisColor))
            }
            i += step
        }
    }
}

