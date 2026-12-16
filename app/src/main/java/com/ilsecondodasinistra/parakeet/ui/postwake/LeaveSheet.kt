package com.ilsecondodasinistra.parakeet.ui.postwake

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ilsecondodasinistra.parakeet.R
import com.ilsecondodasinistra.parakeet.domain.StepStatus
import com.ilsecondodasinistra.parakeet.domain.TimelineState
import com.ilsecondodasinistra.parakeet.ui.theme.ParakeetLime
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val TIME: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val AGO_MINUTES = listOf(0, 5, 10)
private const val AT_EXIT = -1

/**
 * "I left, let me choose what I did": every activity still open starts ticked as done (the usual case), the user
 * takes the tick off the ones not done and says when they left (now, a few minutes ago, or at the exit time).
 * [onConfirm] gets the time of leaving and the ids of the activities not done.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LeaveSheet(state: TimelineState, onConfirm: (leftAtMillis: Long, notDone: Set<Long>) -> Unit, onDismiss: () -> Unit) {
    val open = state.steps.filter { it.status == StepStatus.CURRENT || it.status == StepStatus.UPCOMING }
    var ago by rememberSaveable { mutableIntStateOf(0) }
    var unchecked by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    fun clock(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(TIME)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.leave_sheet_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.leave_sheet_when), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AGO_MINUTES.forEach { m ->
                    FilterChip(
                        selected = ago == m, onClick = { ago = m },
                        label = { Text(if (m == 0) stringResource(R.string.leave_sheet_now) else stringResource(R.string.leave_sheet_ago, m)) },
                    )
                }
                // The exit already passed: "I left on time" is one tap away too
                if (state.exitDue) {
                    FilterChip(
                        selected = ago == AT_EXIT, onClick = { ago = AT_EXIT },
                        label = { Text(stringResource(R.string.leave_sheet_at_exit, clock(state.exitAtMillis))) },
                    )
                }
            }
            Text(stringResource(R.string.leave_sheet_done), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            open.forEach { step ->
                if (step.task.group) {
                    // The head of a group is not ticked: it is done when its activities are
                    Text(step.task.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
                    return@forEach
                }
                val on = step.task.id !in unchecked
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .padding(start = if (step.innerOf != null) 24.dp else 0.dp)
                        .toggleable(value = on, role = Role.Checkbox, onValueChange = { v -> unchecked = if (v) unchecked - step.task.id else unchecked + step.task.id }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = on, onCheckedChange = null)
                    Text(step.task.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                }
            }
            Button(
                onClick = {
                    val now = System.currentTimeMillis()
                    val leftAt = if (ago == AT_EXIT) state.exitAtMillis else now - ago * 60_000L
                    onConfirm(leftAt, unchecked.toSet())
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ParakeetLime, contentColor = Color(0xFF1E290A)),
            ) { Text(stringResource(R.string.leave_sheet_confirm)) }
        }
    }
}
