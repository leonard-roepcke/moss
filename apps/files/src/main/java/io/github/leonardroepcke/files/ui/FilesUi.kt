package io.github.leonardroepcke.files.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.files.R
import io.github.leonardroepcke.files.core.Item
import io.github.leonardroepcke.files.core.Screen
import io.github.leonardroepcke.files.core.encodeScreen
import io.github.leonardroepcke.files.core.isZip
import io.github.leonardroepcke.files.disk.Outcome
import io.github.leonardroepcke.files.work.Action
import io.github.leonardroepcke.files.work.Event
import io.github.leonardroepcke.files.work.Running
import io.github.leonardroepcke.files.work.titleOf
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FilesUi(model: FilesModel, access: @Composable () -> Unit, onLongWork: () -> Unit) {
    val context = LocalContext.current
    val snacks = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val holder = rememberSaveableStateHolder()
    val screen = model.stack.last()
    val say = { text: Int -> scope.launch { snacks.showSnackbar(context.getString(text)) }.let { } }
    val open = { item: Item ->
        when {
            model.selected.isNotEmpty() -> model.toggle(item)
            item.entry.folder -> model.go(Screen.Folder(item.path))
            model.pending != null -> Unit
            isZip(item.entry.name) -> model.dialog = Dialog.Unzip(item)
            else -> openFile(context, item.path)?.let(say) ?: Unit
        }
    }
    val known = remember { mutableSetOf<String>() }
    LaunchedEffect(model.stack.toList()) {
        val now = model.stack.map(::encodeScreen).toSet()
        (known - now).forEach(holder::removeState)
        known.clear()
        known.addAll(now)
    }
    BackHandler(model.selected.isNotEmpty() || model.stack.size > 1 || model.pending != null, model::back)
    LaunchedEffect(Unit) { model.jobs.events.collect { event -> scope.launch { tell(context, model, snacks, event) } } }
    Box(Modifier.fillMaxSize().background(Moss.colors.background).semantics { testTagsAsResourceId = true }) {
        Column(Modifier.safeDrawingPadding()) {
            Box(Modifier.weight(1f)) {
                holder.SaveableStateProvider(encodeScreen(screen)) {
                    when {
                        screen is Screen.Picked -> PickedScreen(screen, model::go, model::back, say)
                        !model.fullAccess -> access()
                        else -> Column {
                            TopBar(model, screen)
                            Content(model, screen, open)
                        }
                    }
                }
                SnackbarHost(snacks, Modifier.align(Alignment.BottomCenter)) {
                    Snackbar(it, containerColor = Moss.colors.ink, contentColor = Moss.colors.background, actionColor = Moss.colors.background)
                }
            }
            JobPanel(model, onLongWork)
            if (model.selected.isNotEmpty()) SelectionPanel(model) else if (model.pending != null && model.fullAccess) PendingPanel(model, screen)
        }
        Dialogs(model)
    }
}

@Composable
private fun Content(model: FilesModel, screen: Screen, onOpen: (Item) -> Unit) = when (screen) {
    Screen.Home -> HomeScreen(model, onOpen)
    Screen.Trash -> TrashScreen(model)
    is Screen.Folder -> FolderScreen(model, screen.path, onOpen)
    is Screen.Search -> SearchScreen(model, screen.under, onOpen)
    is Screen.Picked -> Unit
}

@Composable
private fun TopBar(model: FilesModel, screen: Screen) {
    val volumes by model.library.volumes.collectAsStateWithLifecycle()
    val count = model.selected.size
    when {
        count > 0 -> Bar(pluralStringResource(R.plurals.selected, count, count), model.selected::clear, closes = true) {
            MoreMenu(selectionMenu(model, screen))
        }
        screen is Screen.Folder -> Bar(titleOfFolder(screen.path, volumes), model::back) { FolderActions(model, screen.path) }
        screen == Screen.Trash -> Bar(stringResource(R.string.trash), model::back) { TrashActions(model) }
        screen == Screen.Home -> Bar(stringResource(R.string.app_name), null) {
            Tool(R.drawable.trash, R.string.trash, "trash") { model.go(Screen.Trash) }
        }
    }
}

@Composable
private fun selectionMenu(model: FilesModel, screen: Screen): List<MenuEntry> {
    val items = model.selected.values.toList()
    val single = items.singleOrNull()
    return listOfNotNull(
        single?.let { MenuEntry(stringResource(R.string.rename), "rename") { model.dialog = Dialog.Rename(it) } },
        MenuEntry(stringResource(R.string.zip), "zip", onClick = model::zipSelected),
        MenuEntry(stringResource(R.string.details), "details") { model.dialog = Dialog.Details(items) },
        (screen as? Screen.Folder)?.let { folder ->
            MenuEntry(stringResource(R.string.select_all), "select-all") {
                model.select(model.library.shownIn(folder.path))
            }
        },
    )
}

@Composable
private fun SelectionPanel(model: FilesModel) {
    val context = LocalContext.current
    BottomPanel {
        if (model.selected.values.none { it.entry.folder }) {
            ToolWithName(R.drawable.share, R.string.share, "share") {
                shareFiles(context, model.selected.keys.toList())
                model.selected.clear()
            }
        }
        ToolWithName(R.drawable.copy, R.string.copy, "copy") { model.pickUp(move = false) }
        ToolWithName(R.drawable.move, R.string.move, "move") { model.pickUp(move = true) }
        ToolWithName(R.drawable.trash, R.string.delete, "delete", model::trashSelected)
    }
}

@Composable
private fun PendingPanel(model: FilesModel, screen: Screen) {
    val pending = model.pending ?: return
    val title = when {
        pending is Pending.Save -> R.string.save_here
        (pending as Pending.Transfer).move -> R.string.move_here
        else -> R.string.copy_here
    }
    BottomPanel {
        DialogButton(R.string.cancel, onClick = model::drop)
        if (screen is Screen.Folder) {
            Button({ model.putDown(screen.path) }, Modifier.testTag("put-down")) { Text(stringResource(title)) }
        } else {
            Text(stringResource(R.string.choose_folder), color = Moss.colors.muted, style = Moss.type.bodyMedium)
        }
    }
}

@Composable
private fun JobPanel(model: FilesModel, onLongWork: () -> Unit) {
    val running by model.jobs.running.collectAsStateWithLifecycle()
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(running.isEmpty()) {
        shown = false
        if (running.isNotEmpty()) {
            delay(400)
            shown = true
            delay(1500)
            onLongWork()
        }
    }
    val first = running.firstOrNull()
    if (shown && first != null) JobRow(first) { model.jobs.stop(first.id) }
}

@Composable
private fun JobRow(job: Running, onStop: () -> Unit) {
    val context = LocalContext.current
    BottomPanel {
        Column(Modifier.weight(1f).testTag("job")) {
            Text(titleOf(context, job), color = Moss.colors.ink, style = Moss.type.titleSmall)
            Row(Modifier.padding(vertical = Space.xs)) {
                val part = job.part
                if (part == null) LinearProgressIndicator(Modifier.fillMaxWidth(), trackColor = Moss.colors.line)
                else LinearProgressIndicator({ part }, Modifier.fillMaxWidth(), trackColor = Moss.colors.line)
            }
            Text(job.name, color = Moss.colors.muted, style = Moss.type.bodySmall, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        }
        DialogButton(R.string.cancel, onClick = onStop)
    }
}

private suspend fun tell(context: Context, model: FilesModel, snacks: SnackbarHostState, event: Event) {
    val failures = when (event) {
        is Event.Finished -> event.outcome.failures
        is Event.Deleted -> event.failures
        is Event.Restored -> event.failures
    }
    if (failures.isNotEmpty()) model.dialog = Dialog.Failed(failures)
    val text = when (event) {
        is Event.Finished -> summary(context, event.action, event.outcome)
        is Event.Deleted -> counted(context, R.plurals.deleted, event.trashed.size)
        is Event.Restored -> counted(context, R.plurals.restored, event.count)
    } ?: return
    val undo = (event as? Event.Deleted)?.let { context.getString(R.string.undo) }
    snacks.currentSnackbarData?.dismiss()
    val answer = snacks.showSnackbar(text, undo, duration = if (undo == null) SnackbarDuration.Short else SnackbarDuration.Long)
    if (answer == SnackbarResult.ActionPerformed && event is Event.Deleted) model.jobs.restore(event.trashed)
}

private fun counted(context: Context, text: Int, count: Int): String? =
    if (count == 0) null else context.resources.getQuantityString(text, count, count)

private fun summary(context: Context, action: Action, outcome: Outcome): String? {
    if (outcome.stopped) return context.getString(R.string.stopped)
    if (outcome.done == 0) return null
    return when (action) {
        Action.COPY -> counted(context, R.plurals.copied, outcome.done)
        Action.MOVE -> counted(context, R.plurals.moved, outcome.done)
        Action.SAVE -> counted(context, R.plurals.saved, outcome.done)
        Action.ERASE -> counted(context, R.plurals.deleted, outcome.done)
        Action.ZIP -> context.getString(R.string.zipped)
        Action.UNZIP -> context.getString(R.string.unzipped)
    }
}
