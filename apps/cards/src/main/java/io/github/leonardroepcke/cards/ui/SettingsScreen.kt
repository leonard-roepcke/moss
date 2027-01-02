package io.github.leonardroepcke.cards.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.cards.R
import io.github.leonardroepcke.cards.core.repositoryName
import io.github.leonardroepcke.cards.data.Link
import io.github.leonardroepcke.cards.remind.ReminderSetting
import io.github.leonardroepcke.cards.sync.Problem
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import java.time.LocalTime

private const val TOKEN_PAGE = "https://github.com/settings/personal-access-tokens/new?name=Moss%20Cards&contents=write"

data class SettingsActions(
    val onConnect: (String, String) -> Unit,
    val onDisconnect: () -> Unit,
    val onSync: () -> Unit,
    val onReminder: (ReminderSetting) -> Unit,
    val onBack: () -> Unit,
)

@Composable
fun SettingsScreen(link: Link, waiting: Int, reminder: ReminderSetting, refused: Boolean, actions: SettingsActions) {
    Column(Modifier.fillMaxSize()) {
        TopRow(stringResource(R.string.settings), actions.onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(Space.lg), Arrangement.spacedBy(Space.lg)) {
            if (link.repository == null) ConnectPanel(actions.onConnect) else ConnectedPanel(link, waiting, actions)
            ReminderPanel(reminder, refused, actions.onReminder)
        }
    }
}

@Composable
private fun ConnectPanel(onConnect: (String, String) -> Unit) {
    var repository by rememberSaveable { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    val pages = LocalUriHandler.current
    val name = repositoryName(repository)
    Panel {
        Heading(stringResource(R.string.connect))
        Hint(stringResource(R.string.token_hint))
        val plain = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri)
        OutlinedTextField(
            repository,
            { repository = it },
            Modifier.fillMaxWidth().testTag("repository"),
            singleLine = true,
            label = { Text(stringResource(R.string.repository)) },
            keyboardOptions = plain,
        )
        OutlinedTextField(
            token,
            { token = it.trim() },
            Modifier.fillMaxWidth().testTag("token"),
            singleLine = true,
            label = { Text(stringResource(R.string.token)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
            val connect = {
                onConnect(name.orEmpty(), token)
                token = ""
            }
            Button(connect, Modifier.testTag("connect-now"), enabled = name != null && token.isNotEmpty()) {
                Text(stringResource(R.string.connect_short))
            }
            Action(R.string.create_token) { pages.openUri(TOKEN_PAGE) }
        }
    }
}

@Composable
private fun ConnectedPanel(link: Link, waiting: Int, actions: SettingsActions) {
    Panel {
        Heading(stringResource(R.string.connected_to, link.repository.orEmpty()))
        val text = when {
            link.syncing -> stringResource(R.string.syncing)
            link.problem != null -> stringResource(problemText(link.problem))
            link.offline -> stringResource(R.string.offline)
            waiting > 0 -> pluralStringResource(R.plurals.waiting, waiting, waiting)
            else -> stringResource(R.string.up_to_date)
        }
        Text(text, Modifier.testTag("sync-state"), if (link.problem == null) Moss.colors.muted else Moss.colors.danger, style = Moss.type.bodyMedium)
        Row {
            Action(R.string.sync_now, Modifier.testTag("sync-now"), enabled = !link.syncing, onClick = actions.onSync)
            Action(R.string.disconnect, Modifier.testTag("disconnect"), enabled = !link.syncing, onClick = actions.onDisconnect)
        }
        Hint(stringResource(R.string.disconnect_hint))
    }
}

fun problemText(problem: Problem): Int = when (problem) {
    Problem.TOKEN -> R.string.problem_token
    Problem.ACCESS -> R.string.problem_access
    Problem.REPOSITORY -> R.string.problem_repository
    Problem.NOT_CARDS -> R.string.problem_not_cards
    Problem.BROKEN -> R.string.problem_broken
    Problem.BUSY -> R.string.problem_busy
}

@Composable
private fun ReminderPanel(reminder: ReminderSetting, refused: Boolean, onChange: (ReminderSetting) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Heading(stringResource(R.string.reminder), Modifier.weight(1f))
            Switch(reminder.enabled, { onChange(reminder.copy(enabled = it)) }, Modifier.testTag("reminder"))
        }
        Hint(stringResource(if (refused) R.string.reminder_refused else R.string.reminder_hint))
        if (reminder.enabled) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { choosing = true }, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.time), Modifier.weight(1f), Moss.colors.ink, style = Moss.type.bodyLarge)
                Text(reminder.time.toString(), Modifier.testTag("reminder-time"), Moss.colors.accent, style = Moss.type.titleMedium)
            }
        }
    }
    if (choosing) {
        TimeDialog(reminder.time, { choosing = false }) {
            onChange(reminder.copy(time = it))
            choosing = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(time: LocalTime, onClose: () -> Unit, onSave: (LocalTime) -> Unit) {
    val picker = rememberTimePickerState(time.hour, time.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Moss.colors.surface,
        title = { Text(stringResource(R.string.reminder)) },
        text = { TimeInput(picker) },
        confirmButton = { Action(R.string.save) { onSave(LocalTime.of(picker.hour, picker.minute)) } },
        dismissButton = { Action(R.string.cancel, onClick = onClose) },
    )
}
