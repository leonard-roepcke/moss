package io.github.leonardroepcke.write.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.MossColors
import io.github.leonardroepcke.moss.ui.Space
import io.github.leonardroepcke.write.Phase
import io.github.leonardroepcke.write.R
import io.github.leonardroepcke.write.Result
import io.github.leonardroepcke.write.WriteState
import io.github.leonardroepcke.write.core.Mode
import io.github.leonardroepcke.write.core.Piece
import io.github.leonardroepcke.write.core.Problem

@Composable
fun ColumnScope.ResultBody(state: WriteState, onSelect: (Int?) -> Unit, onUse: (Int, String) -> Unit) {
    val phase = state.phase
    val result = state.result
    if (phase is Phase.Running) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("running"), trackColor = Moss.colors.line)
    if (phase is Phase.Waiting) Hint(stringResource(R.string.waiting, phase.seconds))
    if (phase is Phase.Failed) {
        Text(problemText(phase.problem), Modifier.testTag("problem"), color = Moss.colors.danger, style = Moss.type.bodyMedium)
    }
    if (state.fresh && result != null) ResultNotice(result)
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
        when {
            phase is Phase.Running && phase.partial.isNotEmpty() ->
                Text(phase.partial, Modifier.testTag("partial"), Moss.colors.ink, style = Moss.type.bodyLarge)
            result != null -> MarkedText(result.pieces, state.fresh, state.selected, onSelect)
        }
    }
    val selected = state.selected?.let { result?.pieces?.getOrNull(it) as? Piece.Change }
    if (selected != null && state.fresh) ChangeDetails(selected) { onUse(state.selected, it) }
}

@Composable
private fun ResultNotice(result: Result) {
    val unchanged = result.request.mode == Mode.IMPROVE && result.pieces.none { it is Piece.Change }
    if (result.doubtful) {
        Text(stringResource(R.string.doubtful), Modifier.testTag("doubtful"), color = Moss.colors.warning, style = Moss.type.bodySmall)
    }
    if (unchanged) Hint(stringResource(R.string.nothing_to_improve))
}

@Composable
fun Hint(text: String) = Text(text, color = Moss.colors.muted, style = Moss.type.bodySmall)

@Composable
private fun MarkedText(pieces: List<Piece>, fresh: Boolean, selected: Int?, onSelect: (Int?) -> Unit) {
    val colors = Moss.colors
    val text = remember(pieces, colors, selected) { marked(pieces, colors, selected, onSelect) }
    Text(text, Modifier.testTag("result").alpha(if (fresh) 1f else 0.45f), color = colors.ink, style = Moss.type.bodyLarge)
}

private fun marked(pieces: List<Piece>, colors: MossColors, selected: Int?, onSelect: (Int?) -> Unit): AnnotatedString = buildAnnotatedString {
    pieces.forEachIndexed { i, piece ->
        if (piece is Piece.Change) {
            val removed = piece.shown.isBlank() && piece.old.isNotBlank()
            val style = changeStyle(colors, removed, piece.shown == piece.old, i == selected)
            withLink(LinkAnnotation.Clickable("change-$i", TextLinkStyles(style)) { onSelect(i) }) {
                append(if (removed) piece.old else piece.shown)
            }
        } else {
            append(piece.shown)
        }
    }
}

private fun changeStyle(colors: MossColors, removed: Boolean, original: Boolean, selected: Boolean): SpanStyle = when {
    removed -> SpanStyle(colors.muted, textDecoration = TextDecoration.LineThrough, background = if (selected) colors.accentSoft else colors.surface)
    original -> SpanStyle(colors.ink, textDecoration = TextDecoration.Underline)
    selected -> SpanStyle(colors.onAccent, background = colors.accent)
    else -> SpanStyle(colors.ink, background = colors.highlight)
}

@Composable
private fun ChangeDetails(change: Piece.Change, onUse: (String) -> Unit) = Column(
    Modifier.fillMaxWidth().testTag("change"),
    Arrangement.spacedBy(Space.xs),
) {
    HorizontalDivider(color = Moss.colors.line)
    val original = change.old.trim().ifEmpty { stringResource(R.string.nothing_there) }
    Text(stringResource(R.string.original, original), color = Moss.colors.ink, style = Moss.type.bodyMedium)
    if (change.why.isNotEmpty()) Hint(change.why)
    val others = (listOf(change.new) + change.alternatives).filter { it != change.shown && it.isNotBlank() }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        others.forEach { wording -> SuggestionChip({ onUse(wording) }, { Text(wording.trim()) }, Modifier.testTag("alternative")) }
        if (change.shown != change.old) {
            SuggestionChip({ onUse(change.old) }, { Text(stringResource(R.string.keep_original)) }, Modifier.testTag("keep-original"))
        }
    }
}

@Composable
fun problemText(problem: Problem): String = when (problem) {
    Problem.BadKey -> stringResource(R.string.problem_key)
    Problem.Offline -> stringResource(R.string.problem_offline)
    Problem.TooLong -> stringResource(R.string.problem_long)
    Problem.Broken -> stringResource(R.string.problem_broken)
    Problem.ServiceDown -> stringResource(R.string.problem_down)
    Problem.Refused -> stringResource(R.string.problem_refused)
    is Problem.ShortLimit -> stringResource(R.string.problem_minute)
    is Problem.DailyLimit ->
        problem.waitMillis?.let { stringResource(R.string.problem_day_wait, duration(it)) } ?: stringResource(R.string.problem_day)
}

@Composable
private fun duration(millis: Long): String {
    val minutes = (millis / 60_000 + 1).toInt()
    return if (minutes < 60) stringResource(R.string.minutes, minutes) else stringResource(R.string.hours, minutes / 60, minutes % 60)
}
