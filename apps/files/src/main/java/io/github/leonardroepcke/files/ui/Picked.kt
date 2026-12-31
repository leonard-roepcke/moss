package io.github.leonardroepcke.files.ui

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.files.R
import io.github.leonardroepcke.files.core.Entry
import io.github.leonardroepcke.files.core.Order
import io.github.leonardroepcke.files.core.Screen
import io.github.leonardroepcke.files.core.arrange
import io.github.leonardroepcke.files.core.formatDate
import io.github.leonardroepcke.files.core.formatSize
import io.github.leonardroepcke.files.core.kindOf
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.time.LocalDate

private class PickedFile(val document: String, val entry: Entry)

private val columns = arrayOf(
    Document.COLUMN_DOCUMENT_ID,
    Document.COLUMN_DISPLAY_NAME,
    Document.COLUMN_MIME_TYPE,
    Document.COLUMN_SIZE,
    Document.COLUMN_LAST_MODIFIED,
)

fun screenOf(tree: Uri): Screen.Picked {
    val document = DocumentsContract.getTreeDocumentId(tree)
    return Screen.Picked(tree.toString(), document, document.trimEnd('/').substringAfterLast('/').substringAfter(':').ifEmpty { document })
}

private fun readPicked(resolver: ContentResolver, screen: Screen.Picked): List<PickedFile>? {
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(Uri.parse(screen.tree), screen.document)
    val files = attempt {
        resolver.query(children, columns, null, null, null)?.use { rows ->
            generateSequence { if (rows.moveToNext()) rows else null }.map {
                val folder = it.getString(2) == Document.MIME_TYPE_DIR
                PickedFile(it.getString(0), Entry(it.getString(1).orEmpty(), folder, if (folder) 0 else it.getLong(3), it.getLong(4)))
            }.toList()
        }
    } ?: return null
    val byEntry = files.groupBy { it.entry }
    return arrange(byEntry.keys.toList(), Order()).flatMap { byEntry.getValue(it) }
}

private fun <Result> attempt(work: () -> Result?): Result? = try {
    work()
} catch (_: SecurityException) {
    null
} catch (_: FileNotFoundException) {
    null
} catch (_: IllegalArgumentException) {
    null
} catch (_: IllegalStateException) {
    null
}

private class PickedActions(private val context: Context, private val screen: Screen.Picked) {
    private val tree = Uri.parse(screen.tree)

    fun uriOf(document: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, document)

    fun rename(file: PickedFile, name: String) = attempt {
        DocumentsContract.renameDocument(context.contentResolver, uriOf(file.document), name)
    } != null

    fun delete(file: PickedFile) = attempt { DocumentsContract.deleteDocument(context.contentResolver, uriOf(file.document)) } == true

    fun create(name: String) = attempt {
        DocumentsContract.createDocument(context.contentResolver, uriOf(screen.document), Document.MIME_TYPE_DIR, name)
    } != null
}

@Composable
fun PickedScreen(screen: Screen.Picked, onGo: (Screen) -> Unit, onBack: () -> Unit, onMessage: (Int) -> Unit) {
    val context = LocalContext.current
    val actions = remember(screen) { PickedActions(context, screen) }
    val scope = rememberCoroutineScope()
    var round by remember { mutableIntStateOf(0) }
    var chosen by remember { mutableStateOf<PickedFile?>(null) }
    var naming by remember { mutableStateOf<PickedFile?>(null) }
    var deleting by remember { mutableStateOf<PickedFile?>(null) }
    var creating by remember { mutableStateOf(false) }
    val state by produceState<Pair<Boolean, List<PickedFile>?>>(false to null, screen, round) {
        value = true to withContext(Dispatchers.IO) { readPicked(context.contentResolver, screen) }
    }
    val run = { work: () -> Boolean ->
        scope.launch {
            if (!withContext(Dispatchers.IO) { work() }) onMessage(R.string.action_failed)
            round++
        }
        Unit
    }
    Column(Modifier.fillMaxSize()) {
        Bar(screen.name, onBack) { MoreMenu(listOf(MenuEntry(stringResource(R.string.new_folder), "new-folder") { creating = true })) }
        val (loaded, files) = state
        when {
            !loaded -> Unit
            files == null -> Hint(stringResource(R.string.unreadable_folder))
            files.isEmpty() -> Hint(stringResource(R.string.empty_folder))
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(files, key = { it.document }) { file ->
                    PickedRow(file, { chosen = file }) {
                        if (file.entry.folder) onGo(Screen.Picked(screen.tree, file.document, file.entry.name))
                        else openUri(context, actions.uriOf(file.document), file.entry.name)?.let(onMessage)
                    }
                }
            }
        }
    }
    chosen?.let { file ->
        AlertDialog(
            onDismissRequest = { chosen = null },
            containerColor = Moss.colors.surface,
            title = { Text(file.entry.name) },
            confirmButton = {
                DialogButton(R.string.rename) {
                    naming = file
                    chosen = null
                }
            },
            dismissButton = {
                DialogButton(R.string.delete, danger = true) {
                    deleting = file
                    chosen = null
                }
            },
        )
    }
    naming?.let { file ->
        NameQuestion(R.string.rename, R.string.rename, file.entry.name, false, {}, { naming = null }) { name ->
            naming = null
            run { actions.rename(file, name) }
        }
    }
    deleting?.let { file ->
        val text = stringResource(R.string.delete_forever_text)
        Question(stringResource(R.string.delete_forever_title), "${file.entry.name}\n$text", R.string.delete_forever, { deleting = null }, true) {
            run { actions.delete(file) }
        }
    }
    if (creating) {
        NameQuestion(R.string.new_folder, R.string.create, "", false, {}, { creating = false }) { name ->
            creating = false
            run { actions.create(name) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PickedRow(file: PickedFile, onSelect: () -> Unit, onOpen: () -> Unit) {
    val entry = file.entry
    Row(
        Modifier.fillMaxWidth().combinedClickable(onLongClick = onSelect, onClick = onOpen).testTag("row-${entry.name}")
            .padding(horizontal = Space.lg, vertical = Space.md),
        horizontalArrangement = Arrangement.spacedBy(Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(iconOf(kindOf(entry))), null, Modifier.size(22.dp), tint = Moss.colors.muted)
        Column {
            Text(entry.name, color = Moss.colors.ink, style = Moss.type.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            val size = if (entry.folder) null else formatSize(entry.size)
            val date = if (entry.modified > 0) formatDate(entry.modified, LocalDate.now()) else null
            Text(listOfNotNull(size, date).joinToString(" · "), color = Moss.colors.muted, style = Moss.type.bodySmall)
        }
    }
}
