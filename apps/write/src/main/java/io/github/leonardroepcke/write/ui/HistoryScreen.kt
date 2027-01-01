package io.github.leonardroepcke.write.ui

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import io.github.leonardroepcke.write.R
import io.github.leonardroepcke.write.core.Entry
import io.github.leonardroepcke.write.data.WriteRepository

@Composable
fun HistoryScreen(repository: WriteRepository, onBack: () -> Unit, onOpen: (Entry) -> Unit) = Column(Modifier.fillMaxSize()) {
    val entries by repository.history.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf(false) }
    Header(R.string.history, onBack) { if (entries.isNotEmpty()) Action(R.string.delete_all, "delete-all") { asking = true } }
    if (entries.isEmpty()) Text(stringResource(R.string.no_history), Modifier.padding(Space.xl), color = Moss.colors.muted)
    LazyColumn(contentPadding = PaddingValues(Space.md), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        items(entries, key = { it.id }) { entry -> EntryCard(entry, { onOpen(entry) }) { repository.delete(entry.id) } }
    }
    if (asking) {
        AlertDialog(
            { asking = false },
            confirmButton = {
                Action(R.string.delete, "confirm-delete") {
                    repository.deleteAll()
                    asking = false
                }
            },
            dismissButton = { Action(R.string.cancel, "cancel") { asking = false } },
            title = { Text(stringResource(R.string.delete_all_question)) },
            containerColor = Moss.colors.surface,
        )
    }
}

@Composable
private fun EntryCard(entry: Entry, onOpen: () -> Unit, onDelete: () -> Unit) = Card(Modifier.clickable(onClick = onOpen).testTag("entry")) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(entry.answer.text.trim(), color = Moss.colors.ink, style = Moss.type.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Hint(DateUtils.getRelativeTimeSpanString(entry.time).toString())
        }
        IconAction(R.drawable.ic_clear, R.string.delete, "delete", onDelete)
    }
}
