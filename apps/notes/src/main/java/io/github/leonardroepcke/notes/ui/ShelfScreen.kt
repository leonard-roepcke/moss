package io.github.leonardroepcke.notes.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import io.github.leonardroepcke.notes.Desk
import io.github.leonardroepcke.notes.R
import io.github.leonardroepcke.notes.core.FileKind
import io.github.leonardroepcke.notes.core.Item
import io.github.leonardroepcke.notes.core.Note
import io.github.leonardroepcke.notes.core.OpenedFile
import io.github.leonardroepcke.notes.core.shortDate
import io.github.leonardroepcke.notes.data.SyncState

private val openTypes = arrayOf(
    "application/pdf",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.ms-word.document.macroEnabled.12",
    "application/vnd.ms-excel.sheet.macroEnabled.12"
)

@Composable
fun ShelfScreen(desk: Desk) {
    val items by desk.items.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf(desk.query.value) }
    var folderOpen by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(desk::openUri) }
    val choices = listOf(
        Choice(stringResource(R.string.open_file), "open-file") { picker.launch(openTypes) },
        Choice(stringResource(R.string.notes_folder), "notes-folder") { folderOpen = true }
    )
    Box(Modifier.fillMaxSize()) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = Space.xl, end = Space.sm, top = Space.sm), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.app_name), Modifier.weight(1f), color = Moss.colors.ink, style = Moss.type.headlineLarge)
                MoreMenu(choices)
            }
            SearchField(query) {
                query = it
                desk.query.value = it
            }
            ItemList(items, query, desk)
        }
        FloatingActionButton(
            { desk.newNote() },
            Modifier.align(Alignment.BottomEnd).padding(Space.xl).testTag("new-note"),
            containerColor = Moss.colors.accent,
            contentColor = Moss.colors.onAccent,
            shape = MaterialTheme.shapes.large
        ) { Icon(painterResource(R.drawable.ic_add), stringResource(R.string.new_note)) }
    }
    if (folderOpen) FolderDialog(desk) { folderOpen = false }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.sm).clip(MaterialTheme.shapes.medium).background(
            Moss.colors.surfaceMuted
        )
            .padding(start = Space.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(painterResource(R.drawable.ic_search), null, Modifier.size(20.dp), tint = Moss.colors.muted)
        BasicTextField(
            query,
            onChange,
            Modifier.weight(1f).padding(horizontal = Space.sm, vertical = Space.md).testTag("search"),
            singleLine = true,
            textStyle = Moss.type.bodyLarge.copy(color = Moss.colors.ink),
            cursorBrush = SolidColor(Moss.colors.accent),
            decorationBox = { field ->
                if (query.isEmpty()) Text(stringResource(R.string.search), color = Moss.colors.muted, style = Moss.type.bodyLarge)
                field()
            }
        )
        if (query.isNotEmpty()) IconAction(R.drawable.ic_close, stringResource(R.string.close), "clear-search") { onChange("") }
    }
}

@Composable
private fun ItemList(items: List<Item>, query: String, desk: Desk) {
    val list = rememberLazyListState()
    LaunchedEffect(query, items.firstOrNull()?.id) { if (list.firstVisibleItemIndex < 3) list.scrollToItem(0) }
    if (items.isEmpty()) {
        val text = if (query.isBlank()) R.string.no_notes else R.string.nothing_found
        Text(stringResource(text), Modifier.padding(Space.xl), color = Moss.colors.muted, style = Moss.type.bodyLarge)
    }
    LazyColumn(
        Modifier.fillMaxSize().testTag("items"),
        list,
        contentPadding = PaddingValues(start = Space.lg, end = Space.lg, top = Space.xs, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(Space.sm)
    ) {
        items(items, key = { it.id }, contentType = { it is Note }) { item -> ItemRow(item, desk, Modifier.animateItem()) }
    }
}

@Composable
private fun ItemRow(item: Item, desk: Desk, modifier: Modifier) {
    var menu by remember { mutableStateOf(false) }
    val shape = MaterialTheme.shapes.medium
    Box(modifier) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(Moss.colors.surface).border(1.dp, Moss.colors.line, shape)
                .combinedClickable(onLongClick = { menu = true }) { desk.show(item) }.padding(horizontal = Space.lg, vertical = Space.md),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.title.ifEmpty { stringResource(R.string.untitled) },
                    Modifier.weight(1f),
                    color = Moss.colors.ink,
                    style = Moss.type.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.pinned) {
                    Icon(
                        painterResource(R.drawable.ic_pin),
                        stringResource(R.string.pin),
                        Modifier.size(16.dp),
                        tint = Moss.colors.accent
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text(
                    shortDate(item.modified, System.currentTimeMillis(), LocalLocale.current.platformLocale),
                    color = Moss.colors.muted,
                    style = Moss.type.bodySmall
                )
                Text(detail(item), color = Moss.colors.muted, style = Moss.type.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val pin = if (item.pinned) R.string.unpin else R.string.pin
        val remove = if (item is Note) R.string.delete else R.string.remove
        ChoiceMenu(
            menu,
            listOf(
                Choice(stringResource(pin), "pin") { desk.notes.togglePin(item.id) },
                Choice(stringResource(remove), "delete", danger = true) { desk.remove(item) }
            )
        ) { menu = false }
    }
}

@Composable
private fun detail(item: Item): String = when (item) {
    is Note -> item.preview
    is OpenedFile -> stringResource(kindName(item.kind))
}

fun kindName(kind: FileKind): Int = when (kind) {
    FileKind.PDF -> R.string.pdf
    FileKind.WORD -> R.string.word
    FileKind.SHEET -> R.string.sheet
}

@Composable
private fun FolderDialog(desk: Desk, onClose: () -> Unit) {
    val state by desk.notes.syncFolder.collectAsStateWithLifecycle()
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let { desk.notes.useFolder(it.toString()) } }
    AlertDialog(
        onClose,
        title = { Text(stringResource(R.string.folder_title), style = Moss.type.titleLarge) },
        text = { FolderText(state) },
        confirmButton = {
            val label = if (state.folder == null) R.string.folder_choose else R.string.folder_replace
            TextButton({ picker.launch(null) }, Modifier.testTag("choose-folder")) { Text(stringResource(label)) }
        },
        dismissButton = {
            if (state.folder == null) {
                TextButton(onClose) { Text(stringResource(R.string.close)) }
            } else {
                TextButton({ desk.notes.useFolder(null) }) { Text(stringResource(R.string.folder_stop)) }
            }
        },
        containerColor = Moss.colors.surface
    )
}

@Composable
private fun FolderText(state: SyncState) = Column(verticalArrangement = Arrangement.spacedBy(Space.md)) {
    Text(stringResource(R.string.folder_text), style = Moss.type.bodyLarge)
    state.folder?.let { Text(stringResource(R.string.folder_now, it), color = Moss.colors.ink, style = Moss.type.titleSmall) }
    if (state.failed) Text(stringResource(R.string.folder_failed), color = Moss.colors.danger, style = Moss.type.bodyMedium)
}
