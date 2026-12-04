package com.ilsecondodasinistra.parakeet.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ilsecondodasinistra.parakeet.R
import com.ilsecondodasinistra.parakeet.domain.MorningLog
import com.ilsecondodasinistra.parakeet.domain.MorningRectify
import com.ilsecondodasinistra.parakeet.domain.MorningSummary
import com.ilsecondodasinistra.parakeet.ui.postwake.LateColor
import com.ilsecondodasinistra.parakeet.ui.stats.morningSummaryText
import com.ilsecondodasinistra.parakeet.ui.theme.ParakeetLime
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val TIME: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val OFFSETS = listOf(5, 10, 15)

/**
 * "How did it really go?" for a morning that closed late or with activities open: when the user left (on time unless
 * said otherwise) and which of the open activities were done. Everything starts filled in for the usual case, the
 * line at the bottom says what the morning becomes, and one tap saves.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RectifySheet(log: MorningLog, onSave: (leftAtMillis: Long?, doneUids: Set<String>) -> Unit, onDismiss: () -> Unit) {
    val exit = log.exitAtMillis ?: return
    val zone = ZoneId.systemDefault()
    fun clock(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone).format(TIME)
    val open = remember(log) { MorningRectify.openTasks(log) }
    // 0 = on time, otherwise minutes after the exit; CUSTOM = a time picked by hand
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var custom by rememberSaveable { mutableLongStateOf(exit) }
    var pickTime by remember { mutableStateOf(false) }
    var unchecked by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val done = open.map { it.uid }.filter { it !in unchecked }.toSet()
    val leftAt: Long? = when (offset) {
        0 -> null
        CUSTOM -> custom
        else -> exit + offset * 60_000L
    }
    val result = remember(log, leftAt, done) { MorningRectify.apply(log, leftAt, done) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.rectify_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.rectify_left), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(selected = offset == 0, onClick = { offset = 0 }, label = { Text(stringResource(R.string.rectify_on_time, clock(exit))) })
                OFFSETS.forEach { m ->
                    FilterChip(selected = offset == m, onClick = { offset = m }, label = { Text(stringResource(R.string.rectify_plus, m)) })
                }
                FilterChip(
                    selected = offset == CUSTOM, onClick = { pickTime = true },
                    label = { Text(if (offset == CUSTOM) stringResource(R.string.rectify_at, clock(custom)) else stringResource(R.string.rectify_other)) },
                )
            }
            if (open.isNotEmpty()) {
                Text(stringResource(R.string.rectify_done_too), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                open.forEach { t ->
                    val on = t.uid in done
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .toggleable(value = on, role = Role.Checkbox, onValueChange = { v -> unchecked = if (v) unchecked - t.uid else unchecked + t.uid }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = on, onCheckedChange = null)
                        Text(t.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
            val summary = MorningSummary.of(result)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = (if (summary is MorningSummary.Late) LateColor else ParakeetLime).copy(alpha = 0.16f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    summary?.let { morningSummaryText(it) }.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
            Button(
                onClick = { onSave(leftAt, done); onDismiss() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ParakeetLime, contentColor = Color(0xFF1E290A)),
            ) { Text(stringResource(R.string.rectify_save)) }
        }
    }
    if (pickTime) {
        val initial = Instant.ofEpochMilli(if (offset == CUSTOM) custom else exit).atZone(zone).toLocalTime()
        TimePickerDialog(
            initial = initial,
            onConfirm = {
                // On the day of the exit; a time before it is the same as being on time
                custom = LocalDate.ofInstant(Instant.ofEpochMilli(exit), zone).atTime(it).atZone(zone).toInstant().toEpochMilli()
                offset = if (custom <= exit) 0 else CUSTOM
                pickTime = false
            },
            onDismiss = { pickTime = false },
        )
    }
}

private const val CUSTOM = -1
