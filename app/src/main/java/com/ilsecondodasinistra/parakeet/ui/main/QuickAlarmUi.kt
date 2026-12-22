package com.ilsecondodasinistra.parakeet.ui.main

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlarmAdd
import androidx.compose.material.icons.outlined.AlarmOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ilsecondodasinistra.parakeet.R
import com.ilsecondodasinistra.parakeet.domain.QuickAlarm
import com.ilsecondodasinistra.parakeet.ui.dayLabel
import com.ilsecondodasinistra.parakeet.ui.lcd
import java.time.LocalDateTime
import java.time.LocalTime

/** The way to a quick alarm; once it is set, the alarm itself (tap to change it). */
@Composable
fun QuickAlarmRow(quick: QuickAlarm?, now: LocalDateTime, onOpen: () -> Unit, onCancel: () -> Unit) {
    if (quick == null) {
        OutlinedButton(onClick = onOpen, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.AlarmAdd, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.quick_alarm))
        }
        return
    }
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.clickable(onClickLabel = stringResource(R.string.pause_edit), onClick = onOpen).heightIn(min = 64.dp).padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.AlarmOn, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(
                    stringResource(R.string.quick_alarm_at, quick.at.lcd()),
                    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    "${dayLabel(quick.at, now.toLocalDate())} · ${countdown(now, quick.at)}" +
                        if (quick.only) "\n" + stringResource(R.string.quick_alarm_only) else "",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.alarm_cancel)) }
        }
    }
}

/** The clock, with the day it will ring on written under it: the next time it is that time. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickAlarmDialog(initial: LocalTime, now: LocalDateTime, onConfirm: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val picker = rememberTimePickerState(initial.hour, initial.minute, DateFormat.is24HourFormat(LocalContext.current))
    val time = LocalTime.of(picker.hour, picker.minute)
    val at = QuickAlarm.next(time, now)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.quick_alarm)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                TimePicker(state = picker)
                Text("${dayLabel(at, now.toLocalDate())} · ${countdown(now, at)}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(time) }) { Text(stringResource(R.string.quick_alarm_set)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The plan already has an alarm on that day: which ones ring? */
@Composable
fun QuickAlarmQuestion(question: QuickQuestion, now: LocalDateTime, onAnswer: (only: Boolean) -> Unit, onDismiss: () -> Unit) {
    val planned = question.planned.wakeAt ?: return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.quick_conflict_title, planned.lcd())) },
        text = {
            Text(
                listOfNotNull(dayLabel(planned, now.toLocalDate()), question.planned.routine?.name).joinToString(" · ") +
                    "\n\n" + stringResource(R.string.quick_conflict_body),
            )
        },
        confirmButton = { TextButton(onClick = { onAnswer(true) }) { Text(stringResource(R.string.quick_conflict_only, question.at.lcd())) } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text(stringResource(R.string.quick_conflict_both)) } },
    )
}
