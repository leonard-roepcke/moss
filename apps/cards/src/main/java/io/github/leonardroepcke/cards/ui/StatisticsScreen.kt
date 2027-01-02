package io.github.leonardroepcke.cards.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.cards.R
import io.github.leonardroepcke.cards.core.SubjectStats
import io.github.leonardroepcke.cards.core.Weak
import io.github.leonardroepcke.cards.data.CardsState
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Radius
import io.github.leonardroepcke.moss.ui.Space
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

private const val TALLEST = 72

@Composable
fun StatisticsScreen(state: CardsState, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val stats = state.stats
    val weak = remember(stats) {
        stats.subjects.filterNot(SubjectStats::paused).flatMap(SubjectStats::weak).sortedByDescending(Weak::mistakes).take(5)
    }
    Column(Modifier.fillMaxSize()) {
        TopRow(stringResource(R.string.statistics), onBack) { Action(R.string.all_cards, Modifier.testTag("all-cards")) { onOpen(CARDS) } }
        LazyColumn(Modifier.testTag("stats"), contentPadding = PaddingValues(Space.lg), verticalArrangement = Arrangement.spacedBy(Space.md)) {
            item(key = "streak") {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Text(pluralStringResource(R.plurals.days, stats.streak, stats.streak), color = Moss.colors.ink, style = Moss.type.displaySmall)
                    Hint(stringResource(R.string.streak), Modifier.padding(bottom = Space.xs))
                }
            }
            item(key = "week") { Week(stats.week, state.today) }
            items(stats.subjects, key = { "subject ${it.subject}" }) { SubjectPanel(it) { onOpen("$CARDS${it.subject}") } }
            if (weak.isNotEmpty()) item(key = "weak") { Heading(stringResource(R.string.weak), Modifier.padding(top = Space.sm)) }
            items(weak, key = { "weak ${it.card.key}" }) { WeakPanel(it) { onOpen("$CARD${it.card.key}") } }
        }
    }
}

@Composable
private fun Week(week: List<Int>, today: LocalDate) {
    val most = maxOf(week.max(), 1)
    Panel {
        Heading(stringResource(R.string.coming_week))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Space.sm), Alignment.Bottom) {
            week.forEachIndexed { i, count ->
                Column(Modifier.weight(1f), Arrangement.spacedBy(Space.xs), Alignment.CenterHorizontally) {
                    Text("$count", color = Moss.colors.ink, style = Moss.type.labelMedium)
                    val shape = RoundedCornerShape(topStart = Radius.xs, topEnd = Radius.xs)
                    Box(Modifier.fillMaxWidth().height((TALLEST * count / most).dp).clip(shape).background(Moss.colors.accent))
                    val day = today.plusDays(i + 1L).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
                    Text(day, color = Moss.colors.muted, style = Moss.type.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun SubjectPanel(stats: SubjectStats, onOpen: () -> Unit) {
    Panel(Modifier.clickable(onClick = onOpen).testTag("stats-${stats.subject}")) {
        Row {
            Heading(stats.subject, Modifier.weight(1f))
            if (stats.paused) Hint(stringResource(R.string.paused_label))
        }
        LinearProgressIndicator(
            { stats.started.toFloat() / maxOf(stats.total, 1) },
            Modifier.fillMaxWidth(),
            trackColor = Moss.colors.line,
            drawStopIndicator = {},
        )
        Hint(stringResource(R.string.started_of, stats.started, stats.total))
    }
}

@Composable
private fun WeakPanel(weak: Weak, onOpen: () -> Unit) {
    Panel(Modifier.clickable(onClick = onOpen)) {
        Heading(weak.card.title)
        val detail = if (weak.mistakes > 0) {
            stringResource(R.string.wrong_times, weak.mistakes, weak.level)
        } else {
            stringResource(R.string.level_only, weak.level)
        }
        Hint(detail)
        weak.notes.lastOrNull()?.let { Hint(it) }
    }
}
