package com.ilsecondodasinistra.parakeet.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ilsecondodasinistra.parakeet.R
import com.ilsecondodasinistra.parakeet.domain.Pause
import com.ilsecondodasinistra.parakeet.domain.PausePreview
import com.ilsecondodasinistra.parakeet.ui.lcd
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "24 dic": a pause may be far away, so the month is always there. */
fun LocalDate.dayMonthLabel(): String = format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))

/** "fino al 6 gen" while it is on, "24 dic – 6 gen" before. */
@Composable
fun pauseLabel(pause: Pause, today: LocalDate): String = when {
    !pause.start.isAfter(today) -> stringResource(R.string.paused_until, pause.end.dayMonthLabel())
    pause.start == pause.end -> pause.start.dayMonthLabel()
    else -> stringResource(R.string.pause_range, pause.start.dayMonthLabel(), pause.end.dayMonthLabel())
}

private fun LocalDate.utcMillis() = atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
private fun Long.utcDate() = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

/**
 * First and last day of a pause on one calendar, with what it does written above it. [editing] null = a new one, that
 * may start with [from] already chosen (the day open on the main screen).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PauseDialog(
    today: LocalDate, from: LocalDate?, editing: Pause?,
    preview: (start: LocalDate, end: LocalDate) -> PausePreview?,
    onSave: (start: LocalDate, end: LocalDate) -> Unit, onDismiss: () -> Unit,
) {
    val first = (editing?.start ?: from)?.let { maxOf(it, today) }
    val picker = rememberDateRangePickerState(
        initialSelectedStartDateMillis = first?.utcMillis(),
        initialSelectedEndDateMillis = editing?.end?.utcMillis(),
        initialDisplayedMonthMillis = (first ?: today).utcMillis(),
        yearRange = today.year..today.year + 2,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= today.utcMillis()
            override fun isSelectableYear(year: Int) = year >= today.year
        },
    )
    val start = picker.selectedStartDateMillis?.utcDate()
    val end = picker.selectedEndDateMillis?.utcDate()
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(enabled = start != null && end != null, onClick = { if (start != null && end != null) onSave(start, end) }) {
                Text(stringResource(if (editing == null) R.string.pause_confirm else R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) {
        DateRangePicker(
            state = picker,
            modifier = Modifier.weight(1f),
            showModeToggle = false,
            title = {
                Text(
                    stringResource(R.string.pause_title), style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp),
                )
            },
            headline = {
                Column(Modifier.padding(start = 24.dp, end = 12.dp, top = 4.dp, bottom = 12.dp).heightIn(min = 84.dp)) {
                    Text(
                        when {
                            start == null -> stringResource(R.string.pause_pick_start)
                            end == null -> stringResource(R.string.pause_range, start.dayMonthLabel(), "…")
                            start == end -> start.dayMonthLabel()
                            else -> stringResource(R.string.pause_range, start.dayMonthLabel(), end.dayMonthLabel())
                        },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    val effect = remember(start, end) { if (start != null && end != null) preview(start, end) else null }
                    val detail = when {
                        start != null && end == null -> stringResource(R.string.pause_pick_end)
                        effect == null -> null
                        else -> {
                            val count = if (effect.alarms == 0) stringResource(R.string.pause_effect_none)
                            else pluralStringResource(R.plurals.pause_effect, effect.alarms, effect.alarms)
                            val wake = effect.next?.wakeAt
                            if (wake == null) count
                            else count + "\n" + stringResource(R.string.pause_effect_next, "${wake.toLocalDate().shortLabel()} ${wake.format(MONTH)}", wake.lcd())
                        }
                    }
                    if (detail != null) {
                        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            },
        )
    }
}

private val MONTH: DateTimeFormatter get() = DateTimeFormatter.ofPattern("MMM", Locale.getDefault())

/** The pauses planned so far: tap one to change it, or add another. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PausesSheet(pauses: List<Pause>, today: LocalDate, onEdit: (Pause) -> Unit, onDelete: (Pause) -> Unit, onAdd: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.pauses_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
            )
            pauses.forEach { p ->
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                        .clickable(onClickLabel = stringResource(R.string.pause_edit)) { onEdit(p) }
                        .heightIn(min = 64.dp).padding(start = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Pause, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(16.dp))
                    Text(pauseLabel(p, today).replaceFirstChar { it.titlecase(Locale.getDefault()) }, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onDelete(p) }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = stringResource(R.string.cd_pause_delete, pauseLabel(p, today)))
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onAdd).heightIn(min = 56.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Text(stringResource(R.string.pause_add), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
