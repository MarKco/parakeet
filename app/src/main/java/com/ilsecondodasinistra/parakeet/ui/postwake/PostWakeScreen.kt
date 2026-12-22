package com.ilsecondodasinistra.parakeet.ui.postwake

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.ilsecondodasinistra.parakeet.R
import com.ilsecondodasinistra.parakeet.domain.MorningLog
import com.ilsecondodasinistra.parakeet.ui.stats.morningSummaryText
import com.ilsecondodasinistra.parakeet.domain.MorningLogBuilder
import com.ilsecondodasinistra.parakeet.domain.MorningSummary
import com.ilsecondodasinistra.parakeet.domain.PostWakeAction
import com.ilsecondodasinistra.parakeet.domain.StepState
import com.ilsecondodasinistra.parakeet.domain.StepStatus
import com.ilsecondodasinistra.parakeet.domain.TimelineState
import com.ilsecondodasinistra.parakeet.ui.LcdText
import com.ilsecondodasinistra.parakeet.ui.formatDuration
import com.ilsecondodasinistra.parakeet.ui.main.LcdPanel
import com.ilsecondodasinistra.parakeet.ui.theme.OverlineStyle
import com.ilsecondodasinistra.parakeet.ui.theme.ParakeetLime
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val TIME: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

/**
 * Ring + list for the morning in progress. The current activity stays current until the user acts: "Done",
 * "Do it later" (swaps with the next row, sliding in step with its arc on the ring) or "Skip for today". Tapping
 * another waiting row starts it now and pauses the current one: the ring reorders, the list does not. Finishing the last activity with margin left starts a burst of confetti.
 */
@Composable
fun PostWakeScreen(
    state: TimelineState, onLockScreen: Boolean, showSummary: Boolean = false, closing: MorningSummary? = null,
    canRectify: Boolean = false, onConfirmOnTime: () -> Unit = {}, onAct: (Long, PostWakeAction) -> Unit, onStart: (Long) -> Unit, onRevive: (Long) -> Unit = {},
    onAlongside: (Long) -> Unit = {}, onInner: (Long, PostWakeAction) -> Unit = { _, _ -> }, onLeave: (leftAtMillis: Long?, notDone: Set<Long>) -> Unit = { _, _ -> }, openLeavePick: Boolean = false, onClose: () -> Unit,
) {
    val context = LocalContext.current
    // "I left, let me choose what I did": opened by the button, or by a tap on the "time to leave" notification
    var showLeavePick by rememberSaveable { mutableStateOf(openLeavePick) }
    // No confetti for people who turned animations off
    val animationsOn = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }
    val celebrate = state.allResolved && !state.exitDue && state.marginMillis > 0
    // Only when the last activity is finished on screen, not each time the screen is opened already finished
    var celebrated by rememberSaveable { mutableStateOf(celebrate) }
    var burst by remember { mutableIntStateOf(0) }
    var ringCenter by remember { mutableStateOf(Offset.Zero) }
    // Celebrations and boxes only when the screen is in front: what happened while away is marked as seen, not replayed
    // The state is not collected while the screen is away, so what changed meanwhile arrives just after it is back
    // in front: the first moments after coming back count as "not looking" too.
    val visibleNow = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    var settleAt by remember { mutableLongStateOf(0L) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { settleAt = SystemClock.elapsedRealtime() + RESUME_GRACE_MILLIS }
    val visible = visibleNow && SystemClock.elapsedRealtime() >= settleAt
    LaunchedEffect(celebrate, visible) {
        if (celebrate && !celebrated) {
            celebrated = true
            if (animationsOn && visible) burst++
        }
    }
    // Two moments explained once, in a box that comes and goes: the margin appears (you are ahead) and the margin
    // is gone (you are late). Not when the screen is opened with the margin already there.
    var callout by remember { mutableStateOf<Callout?>(null) }
    // "Gained" is what is above the cushion planned from the start, not the cushion itself
    var gainedShown by rememberSaveable { mutableStateOf(state.gainedMillis > 0) }
    var lateShown by rememberSaveable { mutableStateOf(state.overflowMillis > 0) }
    // Whether there ever was a lead: "your lead is gone" only makes sense then, otherwise just "from here you are late"
    var hadLead by rememberSaveable { mutableStateOf(state.marginMillis > 0) }
    LaunchedEffect(state.marginMillis > 0) { if (state.marginMillis > 0) hadLead = true }
    LaunchedEffect(state.gainedMillis > 0, visible) {
        if (state.gainedMillis > 0 && !gainedShown) { gainedShown = true; if (visible) callout = Callout.GAINED }
    }
    LaunchedEffect(state.overflowMillis > 0, visible) {
        if (state.overflowMillis > 0 && !lateShown) {
            lateShown = true
            if (visible) callout = if (hadLead) Callout.LEAD_GONE else Callout.LATE
        }
    }
    LaunchedEffect(callout) {
        if (callout != null) {
            delay(CALLOUT_MILLIS)
            callout = null
        }
    }

    // The rows slide to their new places only while the order is changing
    val heads = state.steps.filter { it.innerOf == null }
    val order = heads.map { it.task.id }
    val shownOrder = remember { arrayOf(order) }
    var sliding by remember { mutableStateOf(false) }
    val slideRows = sliding || order != shownOrder[0]
    LaunchedEffect(order) {
        if (order != shownOrder[0]) {
            sliding = true
            shownOrder[0] = order
            delay(SLIDE_MILLIS + 150L)
            sliding = false
        }
    }

    // Light app theme, not over the lock screen: ring and digits straight on the page, in the theme's dark green
    val lightHeader = !onLockScreen && !isSystemInDarkTheme()
    Surface(
        modifier = Modifier.fillMaxSize(),
        // Over the lock screen: near black, like the alarm. Otherwise the colours of the app
        color = if (onLockScreen) Color(0xFF080A06) else MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    Modifier.widthIn(max = 480.dp).fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "ring") { RingHeader(state, callout, onLockScreen, lightHeader, onBack = onClose, onDismissCallout = { callout = null }) { ringCenter = it } }
                    if (showSummary && (state.allResolved || state.exitDue)) {
                        // What the saved morning says (the user may have put it right), else what this timeline says
                        (closing ?: MorningLogBuilder.close(MorningLog(0, 0, null, 0, null, null), state) { null }?.let(MorningSummary::of))?.let { s ->
                            item(key = "summary") { SummaryCard(s) }
                        }
                    }
                    // The exit passed with activities open: "I left" with everything done, or let me choose what was done
                    if (state.exitDue && state.canLeave && !state.allResolved) {
                        item(key = "exit_due") {
                            ExitDueCard(onAll = { onLeave(null, emptySet()) }, onPick = { showLeavePick = true })
                        }
                    }
                    // The exit passed with activities open, too long ago to say "I left" now: it may be they were done in time
                    if (state.exitDue && !state.allResolved && !state.canLeave && canRectify) {
                        item(key = "rectify") {
                            Button(
                                onClick = onConfirmOnTime,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ParakeetLime, contentColor = Color(0xFF1E290A)),
                            ) { Text(stringResource(R.string.postwake_on_time_button)) }
                        }
                    }
                    // One card per activity; a block's activities sit inside the card of their head
                    items(heads, key = { it.task.id }) { head ->
                        BlockCard(
                            head, state.steps.filter { it.innerOf == head.task.id }, state, onAct, onStart, onRevive, onAlongside, onInner,
                            // Rows slide only when the order changes ("later"): when a card grows or shrinks, the ones below just follow it
                            Modifier.animateItem(placementSpec = if (slideRows) tween(SLIDE_MILLIS, easing = FastOutSlowInEasing) else null),
                        )
                    }
                    // Leaving with things still open: they were done, just not ticked; the real time of leaving is kept
                    if (state.canLeave && !state.exitDue) {
                        item(key = "leave") {
                            FilledTonalButton(onClick = { onLeave(null, emptySet()) }, modifier = Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = 52.dp)) {
                                Icon(Icons.AutoMirrored.Filled.DirectionsWalk, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.postwake_leave))
                            }
                        }
                    }
                    item(key = "close") {
                        OutlinedButton(onClick = onClose, modifier = Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = 52.dp)) {
                            Text(stringResource(R.string.postwake_close))
                        }
                    }
                }
            }
            ConfettiBurst(burst, ringCenter)
        }
    }
    if (showLeavePick && state.canLeave) {
        LeaveSheet(state, onConfirm = onLeave, onDismiss = { showLeavePick = false })
    }
}

/** The exit time has passed with things still open: two ways to say "I left", the quick one and the one that asks what was done. */
@Composable
private fun ExitDueCard(onAll: () -> Unit, onPick: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = LateColor.copy(alpha = 0.14f), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.postwake_exit_due_title), style = MaterialTheme.typography.titleMedium)
            Button(
                onClick = onAll, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ParakeetLime, contentColor = Color(0xFF1E290A)),
            ) {
                Icon(Icons.AutoMirrored.Filled.DirectionsWalk, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.postwake_left_all))
            }
            OutlinedButton(onClick = onPick, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(stringResource(R.string.postwake_left_pick))
            }
        }
    }
}

/**
 * Ring, number and status. Over the lock screen they sit on the near-black screen; otherwise in the same dark
 * "radio display" panel as the next alarm on the main screen, where the lime digits stay readable on a light theme.
 */
@Composable
private fun HeaderContainer(onLockScreen: Boolean, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    if (onLockScreen) Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, content = content)
    else Box(modifier) { LcdPanel(content = content) }
}

@Composable
private fun RingHeader(state: TimelineState, callout: Callout?, onLockScreen: Boolean, light: Boolean, onBack: () -> Unit, onDismissCallout: () -> Unit, onRingCenter: (Offset) -> Unit) {
    val accent = if (light) MaterialTheme.colorScheme.primary else ParakeetLime
    val soft = (if (light) MaterialTheme.colorScheme.onBackground else Color.White).copy(alpha = 0.65f)
    val dot = if (light) MaterialTheme.colorScheme.onBackground else Color.White
    HeaderContainer(onLockScreen || light, Modifier.padding(bottom = 12.dp)) {
        // The way back is at the top, where the thumb finds it however long the list is
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = accent)
            }
            Text(stringResource(R.string.postwake_title).uppercase(), style = OverlineStyle, color = accent.copy(alpha = 0.9f))
        }
        Spacer(Modifier.height(4.dp))
        val ringDescription = stringResource(R.string.cd_postwake_ring)
        Box(Modifier.fillMaxWidth()) {
        SegmentedRing(
            state,
            dotColor = dot,
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 280.dp).fillMaxWidth(0.8f)
                .onGloballyPositioned { onRingCenter(it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f)) }
                .semantics { contentDescription = ringDescription },
        ) {
            // The inside of the ring: the number never gets wider than this, it shrinks to fit
            Column(Modifier.fillMaxWidth(0.58f), horizontalAlignment = Alignment.CenterHorizontally) {
                val leftAt = state.leftAtMillis
                if (leftAt != null) {
                    // Gone: no countdown any more, just when it happened
                    FitWidth {
                        Text(
                            stringResource(R.string.postwake_left_at, Instant.ofEpochMilli(leftAt).atZone(ZoneId.systemDefault()).format(TIME)),
                            style = MaterialTheme.typography.titleLarge, color = accent,
                        )
                    }
                } else if (state.exitDue) {
                    FitWidth { Text(stringResource(R.string.postwake_time_up), style = MaterialTheme.typography.titleLarge, color = accent) }
                } else {
                    // Always the real time to the exit: the ring may show margin, this number never lies
                    LcdDuration(state.remainingToExitMillis, accent)
                    FitWidth(Modifier.padding(top = 6.dp)) {
                        Text(
                            stringResource(R.string.postwake_to_exit, exitTime(state)),
                            style = MaterialTheme.typography.labelLarge,
                            color = accent.copy(alpha = 0.8f),
                        )
                    }
                }
            }
        }
        CalloutBox(callout, state, onDismissCallout, Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = 8.dp))
        }
        Spacer(Modifier.height(10.dp))
        if (state.allResolved && !state.exitDue) {
            if (state.marginMillis > 0) {
                Text(
                    stringResource(R.string.postwake_congrats), style = MaterialTheme.typography.titleMedium,
                    color = accent, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                StatusLine(state, soft)
            } else {
                Text(stringResource(R.string.postwake_all_done), style = MaterialTheme.typography.titleMedium, color = accent)
            }
        } else {
            StatusLine(state, soft)
        }
    }
}

private enum class Callout { GAINED, LEAD_GONE, LATE }

private const val CALLOUT_MILLIS = 4500L
private const val RESUME_GRACE_MILLIS = 1500L

/**
 * A short explanation next to the ring, on top of it a little: it grows in from the corner, stays a few seconds,
 * fades out, and goes away on a tap. Keeps the last text while it fades out.
 */
@Composable
private fun CalloutBox(callout: Callout?, state: TimelineState, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(callout) }
    if (callout != null) shown = callout
    val origin = TransformOrigin(1f, 0f)
    AnimatedVisibility(
        visible = callout != null,
        modifier = modifier,
        enter = fadeIn(tween(300)) + scaleIn(tween(400, easing = FastOutSlowInEasing), initialScale = 0.7f, transformOrigin = origin) +
            slideInVertically(tween(400, easing = FastOutSlowInEasing)) { -it / 3 },
        exit = fadeOut(tween(350)) + scaleOut(tween(300), targetScale = 0.9f, transformOrigin = origin),
    ) {
        val kind = shown ?: return@AnimatedVisibility
        val accent = if (kind == Callout.GAINED) ParakeetLime else LateColor
        val shape = RoundedCornerShape(16.dp)
        Text(
            when (kind) {
                Callout.GAINED -> stringResource(R.string.postwake_callout_gained, maxOf(1, state.gainedMinutes))
                Callout.LEAD_GONE -> stringResource(R.string.postwake_callout_lead_gone)
                Callout.LATE -> stringResource(R.string.postwake_callout_late)
            },
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
            modifier = Modifier
                .widthIn(max = 190.dp)
                .clip(shape)
                .background(Color(0xFF161B10))
                .border(1.dp, accent.copy(alpha = 0.8f), shape)
                .clickable(onClick = onDismiss)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

/**
 * The margin, on time or late, in words: the margin in grey (amber, and said so, while it is being eaten), lateness
 * in coral. The number is always the whole grey arc, planned cushion included, so it is never called "ahead". A small
 * sample of the arc it talks about stands in front of the words, with the arc's colour and thickness, so the line
 * works as the legend of the ring: the thick grey arc is the lead, the thin coral one outside the ring is the delay.
 */
@Composable
private fun StatusLine(state: TimelineState, soft: Color) {
    val (text, target) = when {
        state.overflowMillis > 0 -> stringResource(R.string.postwake_status_late, state.overflowMinutes) to LateColor
        state.marginEroding -> maxOf(1, state.marginMinutes).let { pluralStringResource(R.plurals.postwake_status_eroding, it, it) } to erodingTextColor
        // The gained part is worth saying only next to a planned cushion: without one it is the whole margin
        state.gainedMinutes in 1 until state.marginMinutes ->
            pluralStringResource(R.plurals.postwake_status_margin_gained, state.gainedMinutes, state.gainedMinutes, state.marginMinutes) to soft
        state.marginMillis > 0 -> stringResource(R.string.postwake_status_margin, maxOf(1, state.marginMinutes)) to soft
        else -> stringResource(R.string.postwake_status_on_time) to soft
    }
    val color by animateColorAsState(target, tween(SLIDE_MILLIS / 2), label = "statusColor")
    val marginSample by animateColorAsState(marginColor(state), tween(SLIDE_MILLIS / 2), label = "marginSample")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        // A sample of what this line is about: the thick grey arc of the lead, or a wave of the water of lateness
        when {
            state.overflowMillis > 0 -> { WaveSample(LateColor); Spacer(Modifier.width(8.dp)) }
            state.marginMillis > 0 -> {
                Box(Modifier.width(22.dp).height(8.dp).clip(CircleShape).background(marginSample))
                Spacer(Modifier.width(8.dp))
            }
        }
        Text(text, style = MaterialTheme.typography.titleSmall, color = color, textAlign = TextAlign.Center)
    }
}

/** A small wave, the sign of the water of lateness. */
@Composable
private fun WaveSample(color: Color) {
    Canvas(Modifier.size(width = 22.dp, height = 12.dp)) {
        val path = Path()
        val amplitude = size.height * 0.28f
        var x = 0f
        path.moveTo(0f, size.height / 2)
        while (x <= size.width) {
            path.lineTo(x, size.height / 2 + amplitude * kotlin.math.sin(2f * Math.PI.toFloat() * 1.5f * x / size.width))
            x += 1.5f
        }
        drawPath(path, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

/**
 * The card of an activity: its row and, for the head of a block, the rows of the activities inside, all on one
 * background that takes the colour of the head while it is the current one.
 */
@Composable
private fun BlockCard(
    head: StepState, inners: List<StepState>, state: TimelineState, onAct: (Long, PostWakeAction) -> Unit, onStart: (Long) -> Unit,
    onRevive: (Long) -> Unit, onAlongside: (Long) -> Unit, onInner: (Long, PostWakeAction) -> Unit, modifier: Modifier = Modifier,
) {
    val ink = MaterialTheme.colorScheme.onBackground
    // The state changes are eased too: a row taking the highlight or losing it
    val fill by animateColorAsState(
        if (head.status == StepStatus.CURRENT) stepColor(head.colorIndex).copy(alpha = 0.14f) else ink.copy(alpha = 0.04f),
        tween(SLIDE_MILLIS / 2), label = "rowFill",
    )
    // Only one activity of the block shows its choices at a time
    var openChoices by rememberSaveable(head.task.id) { mutableStateOf<Long?>(null) }
    Column(modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(fill)) {
        StepRow(head, state, onAct, onStart, onRevive, onAlongside, onInner)
        for (inner in inners) key(inner.task.id) {
            StepRow(
                inner, state, onAct, onStart, onRevive, onAlongside, onInner,
                choicesOpen = openChoices == inner.task.id,
                onToggleChoices = { openChoices = if (openChoices == inner.task.id) null else inner.task.id },
            )
        }
        // The last row of a block breathes like the head does at the top
        if (inners.isNotEmpty()) Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun StepRow(
    step: StepState, state: TimelineState, onAct: (Long, PostWakeAction) -> Unit, onStart: (Long) -> Unit, onRevive: (Long) -> Unit,
    onAlongside: (Long) -> Unit, onInner: (Long, PostWakeAction) -> Unit, modifier: Modifier = Modifier,
    choicesOpen: Boolean = false, onToggleChoices: () -> Unit = {},
) {
    val color = stepColor(step.colorIndex)
    val ink = MaterialTheme.colorScheme.onBackground
    val current = step.status == StepStatus.CURRENT
    val faded = step.status == StepStatus.SKIPPED
    val contentAlpha by animateFloatAsState(if (faded) 0.38f else 1f, tween(SLIDE_MILLIS), label = "rowAlpha")
    val blurRadius by animateDpAsState(if (faded) 1.6.dp else 0.dp, tween(SLIDE_MILLIS), label = "rowBlur")
    val beyondDescription = stringResource(R.string.cd_postwake_beyond)
    val tickable = step.status == StepStatus.UPCOMING && state.currentIndex >= 0
    // An activity of a block has no time of its own and cannot be started: only ticked, put off or skipped
    val startable = tickable && step.innerOf == null
    val headName = step.innerOf?.let { id -> state.steps.firstOrNull { it.task.id == id }?.task?.name }
    val startLabel = stringResource(R.string.cd_postwake_start)
    // A skipped one, or one ticked as done alongside, can be brought back (by mistake) until the exit
    val revivable = state.canRevive(step)
    val reviveLabel = stringResource(R.string.cd_postwake_revive)
    // The activities of a block open their own two buttons on a tap
    val innerChoices = tickable && step.innerOf != null
    val choicesLabel = stringResource(R.string.cd_postwake_inner_choices)
    Column(
        modifier
            .fillMaxWidth()
            // Tapping a waiting activity starts it now: the current one is paused
            .then(if (startable) Modifier.clickable(onClickLabel = startLabel) { onStart(step.task.id) } else Modifier)
            .then(if (revivable) Modifier.clickable(onClickLabel = reviveLabel) { onRevive(step.task.id) } else Modifier)
            .then(if (innerChoices) Modifier.clickable(onClickLabel = choicesLabel, onClick = onToggleChoices) else Modifier)
            .padding(start = if (step.innerOf != null) 26.dp else 14.dp, end = 14.dp, top = if (step.innerOf != null) 8.dp else 12.dp, bottom = if (step.innerOf != null) 8.dp else 12.dp),
    ) {
        // Only the content fades and blurs, so the buttons of the current row stay crisp
        Row(
            Modifier.fillMaxWidth().alpha(contentAlpha).then(if (blurRadius > 0.dp) Modifier.blur(blurRadius) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    step.task.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = ink.copy(alpha = if (step.status == StepStatus.DONE) 0.6f else 1f),
                    textDecoration = if (step.status == StepStatus.DONE) TextDecoration.LineThrough else null,
                )
                val detail = when (step.status) {
                    StepStatus.CURRENT ->
                        if (step.overrun) stringResource(R.string.postwake_late_row, durationText(state.nowMillis - step.plannedEndMillis))
                        else stringResource(R.string.postwake_left, durationText(step.plannedEndMillis - state.nowMillis))
                    StepStatus.UPCOMING ->
                        if (headName != null) stringResource(R.string.postwake_with_head, headName)
                        else stringResource(
                            if (step.postponed) R.string.postwake_postponed_from else R.string.postwake_from,
                            Instant.ofEpochMilli(step.startMillis).atZone(ZoneId.systemDefault()).format(TIME),
                        )
                    StepStatus.SKIPPED -> stringResource(if (revivable) R.string.postwake_skipped_revive else R.string.postwake_skipped)
                    StepStatus.DONE -> when {
                        step.alongside -> stringResource(if (revivable) R.string.postwake_alongside_revive else R.string.postwake_alongside)
                        step.atLeave -> stringResource(R.string.postwake_at_leave)
                        else -> null
                    }
                    else -> null
                }
                if (detail != null) {
                    Text(
                        detail, style = MaterialTheme.typography.bodySmall,
                        // Amber while the margin covers it, coral once it is real lateness, like the line under the ring
                        color = if (step.overrun) (if (state.marginEroding) erodingTextColor else LateColor) else ink.copy(alpha = 0.65f),
                    )
                }
                // The head of a block lasts what the whole block takes: say so
                val together = if (step.status == StepStatus.CURRENT || step.status == StepStatus.UPCOMING) state.steps.count { it.innerOf == step.task.id } else 0
                if (together > 0) {
                    Text(
                        pluralStringResource(R.plurals.postwake_block_includes, together, together),
                        style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.65f),
                    )
                }
                if (step.beyondExit) {
                    Text(stringResource(R.string.postwake_beyond_exit), style = MaterialTheme.typography.bodySmall, color = LateColor)
                }
            }
            if (step.status == StepStatus.DONE) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            } else {
                if (step.beyondExit) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(LateColor).semantics { contentDescription = beyondDescription })
                    Spacer(Modifier.width(8.dp))
                }
                if (step.innerOf == null) Text(formatDuration(step.task.minutes), style = MaterialTheme.typography.labelLarge, color = ink.copy(alpha = 0.65f))
                if (tickable && !step.task.group) {
                    // Done meanwhile, alongside the current one: ticked without starting it
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = { onAlongside(step.task.id) }, modifier = Modifier.size(40.dp)) {
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).border(1.5.dp, ink.copy(alpha = 0.45f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Check, contentDescription = stringResource(R.string.cd_postwake_alongside, step.task.name),
                                tint = ink.copy(alpha = 0.7f), modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
        // The buttons come and go with the row taking or losing the highlight, fading and growing instead of popping
        AnimatedVisibility(
            visible = current,
            enter = fadeIn(tween(SLIDE_MILLIS / 2)) + expandVertically(tween(SLIDE_MILLIS / 2)),
            exit = fadeOut(tween(SLIDE_MILLIS / 3)) + shrinkVertically(tween(SLIDE_MILLIS / 2)),
        ) {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // The head of a group has no "Done": it is done by itself when its last activity is
                if (!step.task.group) Button(
                    onClick = { onAct(step.task.id, PostWakeAction.DONE) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ParakeetLime, contentColor = Color(0xFF1E290A)),
                ) { Text(stringResource(R.string.postwake_done)) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.canDefer) {
                        OutlinedButton(
                            onClick = { onAct(step.task.id, PostWakeAction.DEFER) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            border = BorderStroke(1.dp, ink.copy(alpha = 0.4f)),
                        ) { Text(stringResource(R.string.postwake_later), color = ink, maxLines = 1) }
                    }
                    OutlinedButton(
                        onClick = { onAct(step.task.id, PostWakeAction.SKIP) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        border = BorderStroke(1.dp, ink.copy(alpha = 0.4f)),
                    ) { Text(stringResource(R.string.postwake_skip), color = ink, maxLines = 1) }
                }
            }
        }
        // An activity inside a block: put it off (it becomes an activity of its own, right after) or skip it
        AnimatedVisibility(
            visible = innerChoices && choicesOpen,
            enter = fadeIn(tween(SLIDE_MILLIS / 2)) + expandVertically(tween(SLIDE_MILLIS / 2)),
            exit = fadeOut(tween(SLIDE_MILLIS / 3)) + shrinkVertically(tween(SLIDE_MILLIS / 2)),
        ) {
            // Small chips named after this one activity, so they are not mistaken for the buttons of the block's head
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(
                        onClick = { onToggleChoices(); onInner(step.task.id, PostWakeAction.DETACH) },
                        label = { Text(stringResource(R.string.postwake_inner_later)) },
                    )
                    AssistChip(
                        onClick = { onToggleChoices(); onInner(step.task.id, PostWakeAction.OMIT) },
                        label = { Text(stringResource(R.string.postwake_inner_skip)) },
                    )
                }
                Text(stringResource(R.string.postwake_inner_later_hint), style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.65f))
            }
        }
    }
}

private fun exitTime(state: TimelineState): String =
    Instant.ofEpochMilli(state.exitAtMillis).atZone(ZoneId.systemDefault()).format(TIME)

/**
 * The time left on the LCD: the digits in the LCD font, the units in plain text next to them, so "1 h 24 m" cannot
 * be read as minutes and seconds. Hours and minutes from an hour up, minutes and seconds below, then seconds.
 */
@Composable
private fun LcdDuration(millis: Long, color: Color) {
    val total = (millis / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    val parts = when {
        h > 0 -> listOf(h.toString() to "h", "%02d".format(m) to "m")
        m > 0 -> listOf(m.toString() to "m", "%02d".format(s) to "s")
        else -> listOf(s.toString() to "s")
    }
    // Four digits plus two units must still fit inside the ring
    val size = if (parts.sumOf { it.first.length } >= 4) 52.sp else 64.sp
    FitWidth {
        Row {
            parts.forEachIndexed { index, (digits, unit) ->
                if (index > 0) Spacer(Modifier.width(8.dp))
                LcdText(digits, size, Modifier.alignByBaseline(), color)
                Text(
                    unit, style = MaterialTheme.typography.titleMedium, color = color.copy(alpha = 0.85f),
                    modifier = Modifier.padding(start = 3.dp).alignByBaseline(),
                )
            }
        }
    }
}

/** Measures [content] at its natural size and, if it is wider than the space it is given, scales it down to fit. */
@Composable
private fun FitWidth(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val placeable = measurables.first().measure(Constraints())
        val scale = if (constraints.hasBoundedWidth && placeable.width > constraints.maxWidth) {
            constraints.maxWidth.toFloat() / placeable.width
        } else 1f
        layout((placeable.width * scale).toInt(), (placeable.height * scale).toInt()) {
            placeable.placeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }
}

/** "1 h 24 min", "14 min 45 s" or "45 s": words, not a clock face, for the rows of the list. */
@Composable
internal fun durationText(millis: Long): String {
    val total = (millis / 1000).coerceAtLeast(0)
    val h = (total / 3600).toInt()
    val m = ((total % 3600) / 60).toInt()
    val s = (total % 60).toInt()
    return when {
        h > 0 -> stringResource(R.string.duration_h_m, h, m)
        m > 0 -> stringResource(R.string.duration_m_s, m, s)
        else -> stringResource(R.string.duration_s, s)
    }
}

/** "How it went": the plan closed ahead of the exit, or by how much and because of which activity you were late. */
@Composable
private fun SummaryCard(s: MorningSummary) {
    val accent = if (s is MorningSummary.Late) LateColor else ParakeetLime
    Surface(shape = RoundedCornerShape(16.dp), color = accent.copy(alpha = 0.16f), modifier = Modifier.fillMaxWidth()) {
        Text(morningSummaryText(s), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
    }
}
