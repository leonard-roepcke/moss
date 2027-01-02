package io.github.leonardroepcke.files.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import io.github.leonardroepcke.files.R
import io.github.leonardroepcke.files.core.Choice
import io.github.leonardroepcke.files.core.Item
import io.github.leonardroepcke.files.core.canReplace
import io.github.leonardroepcke.files.core.child
import io.github.leonardroepcke.files.core.formatDate
import io.github.leonardroepcke.files.core.formatSize
import io.github.leonardroepcke.files.core.isValidName
import io.github.leonardroepcke.files.core.nameOf
import io.github.leonardroepcke.files.core.parentOf
import io.github.leonardroepcke.files.core.stemOf
import io.github.leonardroepcke.files.disk.Failure
import io.github.leonardroepcke.files.disk.Reason
import io.github.leonardroepcke.files.disk.measure
import io.github.leonardroepcke.files.disk.readEntry
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun Dialogs(model: FilesModel) {
    val close = { model.dialog = null }
    when (val dialog = model.dialog) {
        null -> Unit
        is Dialog.NewFolder -> NameDialog(model, R.string.new_folder, R.string.create, "", close) { model.createFolder(dialog.parent, it) }
        is Dialog.Rename -> NameDialog(model, R.string.rename, R.string.rename, dialog.item.entry.name, close) { model.rename(dialog.item, it) }
        is Dialog.Details -> DetailsDialog(dialog.items, close)
        is Dialog.Unzip -> Question(
            stringResource(R.string.unzip_title, dialog.item.entry.name),
            stringResource(R.string.unzip_text),
            R.string.unzip,
            close,
        ) { model.jobs.unzip(dialog.item.path) }
        is Dialog.Erase -> Question(
            stringResource(R.string.delete_forever_title),
            stringResource(R.string.delete_forever_text),
            R.string.delete_forever,
            close,
            danger = true,
        ) { model.erase(dialog.items) }
        is Dialog.Failed -> FailedDialog(dialog.failures, close)
        is Dialog.Conflict -> ConflictDialog(dialog, close) { choice, forAll -> model.decide(dialog, choice, forAll) }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DialogButton(title: Int, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    TextButton(onClick, Modifier.semantics { testTagsAsResourceId = true }.testTag("dialog-" + stringResource(title)), enabled = enabled) {
        if (danger) Text(stringResource(title), color = Moss.colors.danger) else Text(stringResource(title))
    }
}

@Composable
fun Question(title: String, text: String, action: Int, onClose: () -> Unit, danger: Boolean = false, onYes: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Moss.colors.surface,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            DialogButton(action, danger = danger) {
                onClose()
                onYes()
            }
        },
        dismissButton = { DialogButton(R.string.cancel, onClick = onClose) },
    )
}

@Composable
private fun NameDialog(model: FilesModel, title: Int, action: Int, current: String, onClose: () -> Unit, onDone: (String) -> Unit) {
    LaunchedEffect(Unit) { model.clearNameError() }
    NameQuestion(title, action, current, model.nameTaken, model::clearNameError, onClose, onDone)
}

@Composable
fun NameQuestion(
    title: Int,
    action: Int,
    current: String,
    taken: Boolean,
    onEdit: () -> Unit,
    onClose: () -> Unit,
    onDone: (String) -> Unit,
) {
    var field by remember { mutableStateOf(TextFieldValue(current, TextRange(0, stemOf(current).length))) }
    val focus = remember { FocusRequester() }
    val name = field.text.trim()
    val valid = isValidName(name)
    val send = { if (name == current) onClose() else if (valid) onDone(name) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Moss.colors.surface,
        title = { Text(stringResource(title)) },
        text = {
            val problem = when {
                taken -> R.string.name_taken
                name.isNotEmpty() && !valid -> R.string.name_not_allowed
                else -> null
            }
            OutlinedTextField(
                field,
                {
                    if (it.text != field.text) onEdit()
                    field = it
                },
                Modifier.fillMaxWidth().focusRequester(focus).testTag("name"),
                singleLine = true,
                isError = problem != null,
                supportingText = problem?.let { { Text(stringResource(it)) } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { send() }),
            )
        },
        confirmButton = { DialogButton(action, enabled = valid, onClick = send) },
        dismissButton = { DialogButton(R.string.cancel, onClick = onClose) },
    )
}

@Composable
private fun DetailsDialog(items: List<Item>, onClose: () -> Unit) {
    val size by produceState<String?>(null) {
        val total = withContext(Dispatchers.IO) { runInterruptible { measure(items.map { it.path }) } }
        value = formatSize(total.bytes)
    }
    val single = items.singleOrNull()
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Moss.colors.surface,
        title = { Text(single?.entry?.name ?: pluralStringResource(R.plurals.items, items.size, items.size)) },
        text = {
            SelectionContainer {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.md)) {
                    Detail(R.string.size, size ?: "…")
                    if (single != null) Detail(R.string.changed, formatDate(single.entry.modified, LocalDate.MIN))
                    Detail(R.string.location, items.first().parent)
                }
            }
        },
        confirmButton = { DialogButton(R.string.close, onClick = onClose) },
    )
}

@Composable
private fun Detail(title: Int, text: String) {
    Column {
        Text(stringResource(title), color = Moss.colors.muted, style = Moss.type.labelMedium)
        Text(text, color = Moss.colors.ink, style = Moss.type.bodyMedium)
    }
}

private fun textOf(reason: Reason): Int = when (reason) {
    Reason.FULL -> R.string.failed_full
    Reason.GONE -> R.string.failed_gone
    Reason.DENIED -> R.string.failed_denied
    Reason.CHANGED -> R.string.failed_changed
    Reason.DAMAGED_COPY -> R.string.failed_copy
    Reason.BAD_ARCHIVE -> R.string.failed_archive
    Reason.UNSAFE_ARCHIVE -> R.string.failed_unsafe
    Reason.INTO_ITSELF -> R.string.cannot_move_here
    Reason.OTHER -> R.string.failed_other
}

@Composable
private fun FailedDialog(failures: List<Failure>, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Moss.colors.surface,
        title = { Text(stringResource(R.string.failed_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.md)) {
                failures.take(20).forEach { failure ->
                    Column {
                        Text(nameOf(failure.path), color = Moss.colors.ink, style = Moss.type.titleSmall)
                        Text(stringResource(textOf(failure.reason)), color = Moss.colors.muted, style = Moss.type.bodyMedium)
                    }
                }
                if (failures.size > 20) Text("+ ${failures.size - 20}", color = Moss.colors.muted)
            }
        },
        confirmButton = { DialogButton(R.string.ok, onClick = onClose) },
    )
}

private suspend fun describe(path: String): String = withContext(Dispatchers.IO) {
    val entry = readEntry(parentOf(path), nameOf(path)) ?: return@withContext ""
    val size = if (entry.folder) null else formatSize(entry.size)
    listOfNotNull(size, formatDate(entry.modified, LocalDate.now())).joinToString(" · ")
}

@Composable
private fun ConflictDialog(question: Dialog.Conflict, onClose: () -> Unit, onChoice: (Choice, Boolean) -> Unit) {
    val source = question.open.firstOrNull() ?: return
    val target = child(question.folder, nameOf(source))
    var forAll by remember { mutableStateOf(false) }
    val there by produceState("", target) { value = describe(target) }
    val new by produceState("", source) { value = describe(source) }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Moss.colors.surface,
        title = { Text(stringResource(R.string.conflict_title, nameOf(source))) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Text(stringResource(R.string.conflict_there, there))
                Text(stringResource(R.string.conflict_new, new))
                Text(stringResource(R.string.conflict_replace_hint), color = Moss.colors.muted, style = Moss.type.bodySmall)
                if (question.open.size > 1) {
                    Row(Modifier.fillMaxWidth().clickable { forAll = !forAll }.testTag("for-all"), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(forAll, null)
                        Text(stringResource(R.string.conflict_all, question.open.size))
                    }
                }
            }
        },
        confirmButton = { DialogButton(R.string.keep_both) { onChoice(Choice.KEEP_BOTH, forAll) } },
        dismissButton = {
            DialogButton(R.string.skip) { onChoice(Choice.SKIP, forAll) }
            DialogButton(R.string.replace, enabled = canReplace(source, question.folder)) { onChoice(Choice.REPLACE, forAll) }
        },
    )
}
