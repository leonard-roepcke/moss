package io.github.leonardroepcke.files.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.files.R
import io.github.leonardroepcke.files.core.Entry
import io.github.leonardroepcke.files.core.formatDate
import io.github.leonardroepcke.files.core.kindOf
import io.github.leonardroepcke.files.core.nameOf
import io.github.leonardroepcke.files.core.parentOf
import io.github.leonardroepcke.files.disk.Trashed
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import java.time.LocalDate

@Composable
fun TrashActions(model: FilesModel) {
    val items = model.trashed.orEmpty()
    if (items.isEmpty()) return
    MoreMenu(listOf(MenuEntry(stringResource(R.string.empty_trash), "empty-trash") { model.dialog = Dialog.Erase(items) }))
}

@Composable
fun TrashScreen(model: FilesModel) {
    val running by model.jobs.running.collectAsStateWithLifecycle()
    LaunchedEffect(running.isEmpty()) { model.loadTrash() }
    val items = model.trashed ?: return
    if (items.isEmpty()) return Hint(stringResource(R.string.trash_empty))
    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "hint") {
            Text(
                stringResource(R.string.trash_hint),
                Modifier.padding(horizontal = Space.lg, vertical = Space.sm),
                color = Moss.colors.muted,
                style = Moss.type.bodySmall,
            )
        }
        items(items, key = { it.file.path }) { item -> TrashRow(item, { model.restore(listOf(item)) }) { model.dialog = Dialog.Erase(listOf(item)) } }
    }
}

@Composable
private fun TrashRow(item: Trashed, onRestore: () -> Unit, onErase: () -> Unit) {
    val name = nameOf(item.original)
    Row(
        Modifier.fillMaxWidth().padding(start = Space.lg, end = Space.xs, top = Space.xs, bottom = Space.xs),
        horizontalArrangement = Arrangement.spacedBy(Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(iconOf(kindOf(Entry(name, item.folder, 0, 0)))), null, Modifier.size(22.dp), tint = Moss.colors.muted)
        Column(Modifier.weight(1f)) {
            Text(name, color = Moss.colors.ink, style = Moss.type.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            val place = nameOf(parentOf(item.original)).takeIf { it != "0" }
            Text(
                listOfNotNull(place, formatDate(item.deletedAt, LocalDate.now())).joinToString(" · "),
                color = Moss.colors.muted,
                style = Moss.type.bodySmall,
                maxLines = 1,
            )
        }
        TextButton(onRestore, Modifier.testTag("restore-$name")) { Text(stringResource(R.string.restore)) }
        Tool(R.drawable.close, R.string.delete_forever, "erase-$name", onErase)
    }
}
