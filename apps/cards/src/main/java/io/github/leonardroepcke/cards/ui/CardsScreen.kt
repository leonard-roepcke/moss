package io.github.leonardroepcke.cards.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.leonardroepcke.cards.R
import io.github.leonardroepcke.cards.core.Card
import io.github.leonardroepcke.cards.core.Entry
import io.github.leonardroepcke.cards.core.Review
import io.github.leonardroepcke.cards.core.linesOf
import io.github.leonardroepcke.cards.core.partsOf
import io.github.leonardroepcke.cards.data.CardsState
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import java.time.LocalDate

@Composable
fun CardsScreen(state: CardsState, subject: String, onOpen: (String) -> Unit, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(state.cards, subject, query) {
        state.cards.filter { (subject.isEmpty() || it.top == subject) && it.text.contains(query.trim(), ignoreCase = true) }
    }
    Column(Modifier.fillMaxSize()) {
        TopRow(subject.ifEmpty { stringResource(R.string.all_cards) }, onBack)
        OutlinedTextField(
            query,
            { query = it },
            Modifier.fillMaxWidth().padding(horizontal = Space.lg).testTag("search"),
            singleLine = true,
            label = { Text(stringResource(R.string.search)) },
        )
        LazyColumn(contentPadding = PaddingValues(Space.lg)) {
            items(shown, key = Card::key) { card ->
                Column(Modifier.fillMaxWidth().clickable { onOpen("$CARD${card.key}") }.padding(vertical = Space.md)) {
                    Text(card.title, color = Moss.colors.ink, style = Moss.type.bodyLarge)
                    Text("${card.subject} · ${progressText(state.entries[card.key])}", color = Moss.colors.muted, style = Moss.type.bodySmall)
                }
                HorizontalDivider(color = Moss.colors.line)
            }
        }
    }
}

@Composable
private fun progressText(entry: Entry?): String =
    if (entry == null) stringResource(R.string.not_started) else stringResource(R.string.level_due, entry.level, dateText(LocalDate.parse(entry.due)))

@Composable
fun CardScreen(state: CardsState, card: Card, editable: Boolean, onEdit: () -> Unit, onDelete: () -> Unit, onBack: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    val parts = remember(card.text) { partsOf(linesOf(card.text).drop(2).joinToString("\n")) }
    val entry = state.entries[card.key]
    Column(Modifier.fillMaxSize()) {
        TopRow(card.subject, onBack) {
            if (editable) {
                Action(R.string.edit, Modifier.testTag("edit"), onClick = onEdit)
                Action(R.string.delete, Modifier.testTag("delete")) { asking = true }
            }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(Space.lg), Arrangement.spacedBy(Space.md)) {
            Text(card.title, color = Moss.colors.ink, style = Moss.type.headlineMedium)
            RichText(parts)
            Hint(progressText(entry))
            if (entry != null && entry.history.isNotEmpty()) Reviews(entry)
            if (!editable) Hint(stringResource(R.string.synced_hint))
        }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            containerColor = Moss.colors.surface,
            title = { Text(stringResource(R.string.delete_question)) },
            confirmButton = { Action(R.string.delete, Modifier.testTag("confirm-delete"), onClick = onDelete) },
            dismissButton = { Action(R.string.cancel) { asking = false } },
        )
    }
}

@Composable
private fun Reviews(entry: Entry) {
    Panel {
        Heading(stringResource(R.string.history))
        entry.history.asReversed().take(8).forEach { ReviewLine(it) }
        entry.notes.asReversed().take(4).forEach { Hint(it) }
    }
}

@Composable
private fun ReviewLine(review: Review) {
    val names = listOf(R.string.wrong, R.string.unsure, R.string.known)
    val colors = listOf(Moss.colors.danger, Moss.colors.warning, Moss.colors.success)
    Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        Text(dateText(LocalDate.parse(review.date)), Modifier.weight(1f), Moss.colors.muted, style = Moss.type.bodyMedium)
        names.getOrNull(review.grade)?.let { Text(stringResource(it), color = colors[review.grade], style = Moss.type.labelLarge) }
    }
}
