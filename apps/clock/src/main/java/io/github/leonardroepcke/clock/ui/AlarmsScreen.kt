package io.github.leonardroepcke.clock.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.leonardroepcke.clock.R
import io.github.leonardroepcke.clock.core.Alarm
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

private fun DayOfWeek.short() = getDisplayName(TextStyle.SHORT, Locale.getDefault())

@Composable
fun AlarmsScreen(
    alarms: List<Alarm>,
    draft: Alarm?,
    onDraftTaken: () -> Unit,
    onAdd: (Alarm) -> Unit,
    onChange: (Long, (Alarm) -> Alarm) -> Unit,
    onRemove: (Long) -> Unit,
) {
    var edited by rememberSaveable { mutableStateOf<Alarm?>(null) }
    LaunchedEffect(draft) {
        if (draft == null) return@LaunchedEffect
        edited = draft
        onDraftTaken()
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Space.lg),
        verticalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        item(key = "new") {
            Button({ edited = Alarm(0, "", LocalTime.of(7, 0)) }, Modifier.fillMaxWidth().testTag("new-alarm")) {
                Text(stringResource(R.string.new_alarm))
            }
        }
        if (alarms.isEmpty()) item(key = "empty") { Text(stringResource(R.string.no_alarms), color = Moss.colors.muted) }
        items(alarms.sortedBy { it.time }, key = { it.id }) { alarm ->
            AlarmCard(alarm, { edited = alarm }) { enabled -> onChange(alarm.id) { it.copy(enabled = enabled) } }
        }
    }
    val open = edited ?: return
    key(open) {
        AlarmEditor(
            open,
            onSave = { saved ->
                if (saved.id == 0L) onAdd(saved) else onChange(saved.id) { saved }
                edited = null
            },
            onDelete = { onRemove(open.id).also { edited = null } },
            onClose = { edited = null },
        )
    }
}

@Composable
private fun AlarmCard(alarm: Alarm, onOpen: () -> Unit, onEnable: (Boolean) -> Unit) {
    val days = if (alarm.days.isEmpty()) stringResource(R.string.once) else alarm.days.sorted().joinToString(" ") { it.short() }
    Card(Modifier.clickable(onClick = onOpen).testTag("alarm-${alarm.id}")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(alarm.time.toString(), color = if (alarm.enabled) Moss.colors.ink else Moss.colors.muted, style = Moss.type.displayMedium)
                val details = listOf(alarm.label, days).filter(String::isNotBlank).joinToString(" · ")
                Text(details, color = Moss.colors.muted, style = Moss.type.bodyMedium)
            }
            Switch(alarm.enabled, onEnable)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlarmEditor(alarm: Alarm, onSave: (Alarm) -> Unit, onDelete: () -> Unit, onClose: () -> Unit) {
    val picker = rememberTimePickerState(alarm.time.hour, alarm.time.minute, is24Hour = true)
    var label by rememberSaveable { mutableStateOf(alarm.label) }
    var days by rememberSaveable { mutableStateOf(alarm.days) }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Moss.colors.surface,
        title = { Text(stringResource(R.string.alarm)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                TimeInput(picker)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    DayOfWeek.entries.forEach { day ->
                        FilterChip(day in days, { days = if (day in days) days - day else days + day }, { Text(day.short()) })
                    }
                }
                OutlinedTextField(label, { label = it }, singleLine = true, label = { Text(stringResource(R.string.name_optional)) })
            }
        },
        confirmButton = {
            val saved = alarm.copy(label = label.trim(), time = LocalTime.of(picker.hour, picker.minute), days = days, enabled = true)
            Action(R.string.save) { onSave(saved) }
        },
        dismissButton = {
            if (alarm.id != 0L) Action(R.string.delete, onDelete)
            Action(R.string.cancel, onClose)
        },
    )
}
