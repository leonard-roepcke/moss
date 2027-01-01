package io.github.leonardroepcke.cpr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.cpr.R
import io.github.leonardroepcke.cpr.core.SessionRecord
import io.github.leonardroepcke.cpr.core.Totals
import io.github.leonardroepcke.cpr.core.durationText
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SessionsScreen(records: List<SessionRecord>, onBack: () -> Unit, onRemove: (Long) -> Unit) {
    var asked by rememberSaveable { mutableStateOf<Long?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Space.lg), verticalArrangement = Arrangement.spacedBy(Space.md)) {
        item(key = "top") {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(stringResource(R.string.sessions), color = Moss.colors.ink, style = Moss.type.headlineLarge)
                TextButton(onBack, Modifier.testTag("back")) { Text(stringResource(R.string.back)) }
            }
            val note = if (records.isEmpty()) R.string.no_sessions else R.string.beats_note
            Text(stringResource(note), color = Moss.colors.muted, style = Moss.type.bodyMedium)
        }
        items(records, key = { it.startedAt }) { record -> RecordCard(record) { asked = record.startedAt } }
    }
    val chosen = asked ?: return
    AlertDialog(
        onDismissRequest = { asked = null },
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        title = { Text(stringResource(R.string.delete_question)) },
        dismissButton = { TextButton({ asked = null }) { Text(stringResource(R.string.cancel)) } },
        confirmButton = {
            TextButton({ onRemove(chosen).also { asked = null } }, Modifier.testTag("confirm-delete")) {
                Text(stringResource(R.string.delete), color = Moss.colors.danger)
            }
        },
    )
}

@Composable
fun RecordSummary(record: SessionRecord) = Row(
    Modifier.fillMaxWidth().testTag("summary"),
    Arrangement.SpaceBetween,
    Alignment.CenterVertically,
) {
    Text(durationText(record.millis), color = Moss.colors.ink, style = Moss.type.displaySmall)
    Text(totalsText(record.totals), Modifier.weight(1f), color = Moss.colors.muted, style = Moss.type.bodyLarge, textAlign = TextAlign.End)
}

@Composable
private fun RecordCard(record: SessionRecord, onDelete: () -> Unit) {
    val shape = MaterialTheme.shapes.medium
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Moss.colors.surface).border(1.dp, Moss.colors.line, shape)
            .padding(Space.lg).testTag("record"),
        Arrangement.spacedBy(Space.sm),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(dateText(record.startedAt), color = Moss.colors.muted, style = Moss.type.titleSmall)
            TextButton(onDelete, Modifier.testTag("delete")) { Text(stringResource(R.string.delete)) }
        }
        Text(durationText(record.millis), color = Moss.colors.ink, style = Moss.type.displaySmall)
        Text(totalsText(record.totals), color = Moss.colors.ink, style = Moss.type.bodyLarge)
        record.steps.forEach { step ->
            Text("${durationText(step.atMillis)}   ${modeTitle(step.mode)}", color = Moss.colors.muted, style = Moss.type.bodyMedium)
        }
        if (!record.finished) Text(stringResource(R.string.interrupted), color = Moss.colors.warning, style = Moss.type.bodyMedium)
    }
}

@Composable
private fun totalsText(totals: Totals): String = listOfNotNull(
    totals.cycles.takeIf { totals.breaths > 0 }?.let { pluralStringResource(R.plurals.cycles, it.toInt(), it) },
    pluralStringResource(R.plurals.beats, totals.compressions.toInt(), totals.compressions),
    totals.breaths.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.breaths, it.toInt(), it) },
).joinToString(" · ")

private fun dateText(startedAt: Long): String {
    val start = Instant.ofEpochMilli(startedAt).atZone(ZoneId.systemDefault())
    return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.MEDIUM).format(start)
}
