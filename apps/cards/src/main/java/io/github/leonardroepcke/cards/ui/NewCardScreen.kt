package io.github.leonardroepcke.cards.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.cards.R
import io.github.leonardroepcke.cards.core.AddEvent
import io.github.leonardroepcke.cards.core.CATCH_ALL
import io.github.leonardroepcke.cards.core.Card
import io.github.leonardroepcke.cards.core.Draft
import io.github.leonardroepcke.cards.core.FIRST_SUBJECT
import io.github.leonardroepcke.cards.core.Similar
import io.github.leonardroepcke.cards.core.activeFocus
import io.github.leonardroepcke.cards.core.composeCard
import io.github.leonardroepcke.cards.core.limits
import io.github.leonardroepcke.cards.data.CardsState
import io.github.leonardroepcke.moss.ui.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID

private const val PAUSE_MILLIS = 150L

@Composable
fun NewCardScreen(state: CardsState, draft: Draft, edited: AddEvent?, onSave: (AddEvent) -> Unit, onBack: () -> Unit) {
    var front by rememberSaveable { mutableStateOf(draft.front) }
    var back by rememberSaveable { mutableStateOf(draft.back) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val similar = rememberSimilar(state, "$front $back")
    val subjects = remember(state.library) { state.library.files.keys.sorted().ifEmpty { listOf(FIRST_SUBJECT) } }
    val fallback = if (CATCH_ALL in subjects) CATCH_ALL else subjects.first()
    val subject = edited?.key?.substringBeforeLast('/') ?: chosen ?: similar.firstOrNull()?.subject ?: fallback
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (front.isEmpty()) focus.requestFocus() }
    Column(Modifier.fillMaxSize()) {
        TopRow(stringResource(if (edited == null) R.string.new_card else R.string.edit_card), onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(Space.lg), Arrangement.spacedBy(Space.md)) {
            val sentences = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
            OutlinedTextField(
                front,
                { front = it },
                Modifier.fillMaxWidth().focusRequester(focus).testTag("front"),
                label = { Text(stringResource(R.string.front)) },
                keyboardOptions = sentences,
                maxLines = 4,
            )
            OutlinedTextField(
                back,
                { back = it },
                Modifier.fillMaxWidth().testTag("back-side"),
                label = { Text(stringResource(R.string.back_side)) },
                keyboardOptions = sentences,
                minLines = 4,
            )
            if (edited == null && subjects.size > 1) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    items(subjects, key = { it }) { name ->
                        FilterChip(name == subject, { chosen = name }, { Text(name) }, Modifier.testTag("subject-$name"))
                    }
                }
            }
            PausedHint(state, subject)
        }
        val save = {
            val id = edited?.key?.substringAfterLast('/')
            val (key, text) = composeCard(state.cards, similar, subject, Draft(front, back), id)
            onSave(AddEvent(UUID.randomUUID().toString(), key, text, front.trim(), back.trim()))
        }
        Button(save, Modifier.fillMaxWidth().padding(Space.lg).heightIn(min = 56.dp).testTag("save"), enabled = front.isNotBlank()) {
            Text(stringResource(R.string.save))
        }
    }
}

@Composable
private fun rememberSimilar(state: CardsState, typed: String): List<Card> {
    val index by produceState<Similar?>(null, state.cards) { value = withContext(Dispatchers.Default) { Similar(state.cards) } }
    val found by produceState(emptyList<Card>(), index, typed) {
        delay(PAUSE_MILLIS)
        value = withContext(Dispatchers.Default) { index?.to(typed).orEmpty() }
    }
    return found
}

@Composable
private fun PausedHint(state: CardsState, subject: String) {
    val config = state.library.config
    val top = subject.substringBefore('/')
    if (!config.limits(top, state.today).paused) return
    val until = config.activeFocus(state.today)?.until?.let(LocalDate::parse)
    val resumes = until != null && !config.limits(top, until.plusDays(1)).paused
    Hint(if (resumes) stringResource(R.string.paused_until, subject, dateText(until)) else stringResource(R.string.paused, subject))
}

fun dateText(date: LocalDate): String = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
