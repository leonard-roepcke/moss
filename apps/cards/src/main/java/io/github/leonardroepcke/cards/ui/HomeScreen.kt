package io.github.leonardroepcke.cards.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.cards.R
import io.github.leonardroepcke.cards.core.Card
import io.github.leonardroepcke.cards.core.activeFocus
import io.github.leonardroepcke.cards.data.CardsState
import io.github.leonardroepcke.cards.data.Link
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun HomeScreen(state: CardsState?, link: Link, onOpen: (String) -> Unit, onLearn: (List<Card>) -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = Space.lg)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), Arrangement.End, Alignment.CenterVertically) {
            Action(R.string.settings, Modifier.testTag("settings")) { onOpen(SETTINGS) }
        }
        Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(Space.sm, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            when {
                state == null -> Unit
                state.cards.isEmpty() -> Welcome(link, onOpen)
                state.day.cards.isEmpty() -> Finished(state, onLearn)
                else -> Today(state, onLearn)
            }
        }
        if (state != null) SyncLine(state, link)
        Row(Modifier.fillMaxWidth().padding(vertical = Space.lg), Arrangement.spacedBy(Space.md)) {
            OutlinedButton({ onOpen(NEW) }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("new-card")) { Text(stringResource(R.string.new_card)) }
            OutlinedButton({ onOpen(STATISTICS) }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("statistics")) {
                Text(stringResource(R.string.statistics))
            }
        }
    }
}

@Composable
private fun Today(state: CardsState, onLearn: (List<Card>) -> Unit) {
    val day = state.day
    val detail = when {
        day.fresh == 0 -> stringResource(R.string.only_reviews)
        day.reviews == 0 -> stringResource(R.string.only_new)
        else -> stringResource(R.string.reviews_and_new, day.reviews, day.fresh)
    }
    Text("${day.cards.size}", Modifier.testTag("count"), Moss.colors.ink, style = Moss.type.displayLarge)
    Text(pluralStringResource(R.plurals.cards_today, day.cards.size), color = Moss.colors.ink, style = Moss.type.titleLarge)
    Hint(detail)
    FocusLine(state)
    Spacer(Modifier.heightIn(min = Space.lg))
    Button({ onLearn(day.cards) }, Modifier.fillMaxWidth().heightIn(min = 60.dp).testTag("start")) {
        Text(stringResource(R.string.start), style = Moss.type.titleMedium)
    }
}

@Composable
private fun FocusLine(state: CardsState) {
    val focus = state.library.config.activeFocus(state.today) ?: return
    val left = ChronoUnit.DAYS.between(state.today, LocalDate.parse(focus.until)).toInt()
    Hint(stringResource(R.string.focus, focus.name, pluralStringResource(R.plurals.days, left, left)))
}

@Composable
private fun Finished(state: CardsState, onLearn: (List<Card>) -> Unit) {
    Text(stringResource(R.string.done_today), Modifier.testTag("done"), Moss.colors.ink, style = Moss.type.headlineLarge)
    Hint(tomorrowText(state))
    FocusLine(state)
    val offered = state.day.offered
    if (offered.isNotEmpty()) {
        OutlinedButton({ onLearn(offered) }, Modifier.padding(top = Space.lg).testTag("offered")) {
            Text(pluralStringResource(R.plurals.offered, offered.size, offered.size))
        }
    }
}

@Composable
fun tomorrowText(state: CardsState): String {
    val count = state.stats.week.first()
    return if (count == 0) stringResource(R.string.nothing_tomorrow) else pluralStringResource(R.plurals.tomorrow, count, count)
}

@Composable
private fun Welcome(link: Link, onOpen: (String) -> Unit) {
    Text(stringResource(R.string.no_cards), color = Moss.colors.ink, style = Moss.type.headlineLarge)
    Hint(stringResource(R.string.no_cards_hint), centered = true)
    if (link.repository == null) Action(R.string.connect, Modifier.testTag("connect")) { onOpen(SETTINGS) }
}

@Composable
private fun SyncLine(state: CardsState, link: Link) {
    if (link.repository == null) return
    val waiting = state.work.events.size
    val text = when {
        link.problem != null -> stringResource(problemText(link.problem))
        link.offline && waiting > 0 -> pluralStringResource(R.plurals.waiting, waiting, waiting)
        else -> return
    }
    Hint(text, Modifier.fillMaxWidth().testTag("sync-line"), centered = true)
}
