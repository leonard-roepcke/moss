package io.github.leonardroepcke.cards.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.cards.R
import io.github.leonardroepcke.cards.core.Run
import io.github.leonardroepcke.cards.core.Stage
import io.github.leonardroepcke.cards.data.CardsState
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val swipeDistance = 96.dp

data class SessionActions(
    val onRun: (Run) -> Unit,
    val onGrade: (Step, Int, String) -> Unit,
    val onClose: () -> Unit,
    val onPractise: (List<String>) -> Unit,
)

@Composable
fun SessionScreen(state: CardsState, run: Run, steps: Steps, actions: SessionActions) {
    val step = run.key?.let { steps.at(state, it) }
    LaunchedEffect(run.index) { steps.prepare(state, run.keys.getOrNull(run.index + 1)) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            Action(R.string.close, Modifier.testTag("close"), onClick = actions.onClose)
            val position = if (step == null) "" else stringResource(R.string.position, run.index + 1, run.keys.size)
            Hint(position, Modifier.weight(1f), centered = true)
            Action(R.string.previous, Modifier.testTag("previous"), enabled = run.previous() != null) { actions.onRun(run.back()) }
        }
        val progress = { run.index.toFloat() / maxOf(run.keys.size, 1) }
        LinearProgressIndicator(progress, Modifier.fillMaxWidth(), trackColor = Moss.colors.line, drawStopIndicator = {})
        if (step == null) {
            Summary(state, run, actions)
        } else {
            key(run.index) { StepView(step, run, actions) }
        }
    }
}

@Composable
private fun StepView(step: Step, run: Run, actions: SessionActions) {
    var note by rememberSaveable { mutableStateOf<String?>(null) }
    val stage = if (run.stage == Stage.QUESTION && step.fresh && step.prompt.introduce) Stage.INTRODUCTION else run.stage
    var tried by rememberSaveable { mutableStateOf(false) }
    val shown = if (stage == Stage.INTRODUCTION && tried) Stage.QUESTION else stage
    val reveal = { actions.onRun(run.copy(stage = Stage.ANSWER)) }
    val grade = { grade: Int -> actions.onGrade(step, grade, note.orEmpty().trim()) }
    Column(Modifier.fillMaxSize()) {
        Swipe(shown == Stage.ANSWER, Modifier.weight(1f), grade) {
            val tap = Modifier.clickable(remember { MutableInteractionSource() }, null, shown == Stage.QUESTION, onClick = reveal)
            Column(tap.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.lg), Arrangement.spacedBy(Space.md)) {
                if (step.fresh) Text(stringResource(R.string.new_label), color = Moss.colors.accent, style = Moss.type.labelLarge)
                Question(step, shown)
                if (shown == Stage.ANSWER) Answer(step, note) { note = it }
            }
        }
        Column(Modifier.fillMaxWidth().padding(Space.lg)) {
            when (shown) {
                Stage.INTRODUCTION -> WideButton(R.string.hide_and_try, "try") { tried = true }
                Stage.QUESTION -> WideButton(R.string.show_answer, "reveal", reveal)
                Stage.ANSWER -> if (run.practice) WideButton(R.string.next, "next") { grade(2) } else Grades(step, grade)
            }
        }
    }
}

@Composable
private fun WideButton(title: Int, tag: String, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag(tag)) { Text(stringResource(title), style = Moss.type.titleMedium) }

@Composable
private fun Question(step: Step, stage: Stage) {
    val prompt = step.prompt
    if (stage == Stage.INTRODUCTION) {
        Text(prompt.title, color = Moss.colors.ink, style = Moss.type.headlineMedium)
        RichText(step.answer)
        return
    }
    if (prompt.lead.isNotEmpty()) RichText(step.lead, style = Moss.type.bodyLarge)
    RichText(step.question, style = if (prompt.question.length > 80) Moss.type.titleLarge else Moss.type.headlineMedium)
}

@Composable
private fun Answer(step: Step, note: String?, onNote: (String) -> Unit) {
    val prompt = step.prompt
    HorizontalDivider(color = Moss.colors.line)
    if (prompt.open) Hint(stringResource(R.string.open_hint))
    if (prompt.question != prompt.title && prompt.lead != prompt.title) Text(prompt.title, color = Moss.colors.ink, style = Moss.type.titleLarge)
    RichText(step.answer, Modifier.testTag("answer"))
    if (prompt.links.isNotEmpty()) Hint(stringResource(R.string.goes_with, prompt.links))
    if (step.notes.isNotEmpty()) {
        Panel {
            Heading(stringResource(R.string.last_time))
            step.notes.forEach { Hint(it) }
        }
    }
    if (note == null) {
        Action(R.string.add_note, Modifier.testTag("add-note")) { onNote("") }
    } else {
        OutlinedTextField(note, onNote, Modifier.fillMaxWidth().testTag("note"), label = { Text(stringResource(R.string.note)) })
    }
}

@Composable
private fun Grades(step: Step, onGrade: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        listOf(R.string.wrong, R.string.unsure, R.string.known).forEachIndexed { grade, title ->
            Button(
                { onGrade(grade) },
                Modifier.weight(1f).heightIn(min = 72.dp).testTag("grade-$grade"),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(lerp(Moss.colors.surface, gradeColor(grade), 0.2f), Moss.colors.ink),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(title), style = Moss.type.titleMedium, maxLines = 1)
                    val days = step.days[grade]
                    Text(pluralStringResource(R.plurals.days, days, days), color = Moss.colors.muted, style = Moss.type.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun gradeColor(grade: Int): Color = listOf(Moss.colors.danger, Moss.colors.warning, Moss.colors.success)[grade]

@Composable
private fun Swipe(enabled: Boolean, modifier: Modifier, onGrade: (Int) -> Unit, content: @Composable () -> Unit) {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val limit = with(LocalDensity.current) { swipeDistance.toPx() }
    val drag = rememberDraggableState { delta -> scope.launch { offset.snapTo(offset.value + delta) } }
    Column(modifier.draggable(drag, Orientation.Horizontal, enabled, onDragStopped = {
        val moved = offset.value
        if (abs(moved) > limit) onGrade(if (moved > 0) 2 else 0) else offset.animateTo(0f)
    })) {
        val target = if (offset.value > 0) 2 else 0
        val strength = (abs(offset.value) / limit).coerceAtMost(1f)
        if (strength > 0.2f) {
            val color = lerp(Moss.colors.muted, gradeColor(target), strength)
            val side = if (target == 2) Alignment.Start else Alignment.End
            val title = stringResource(if (target == 2) R.string.known else R.string.wrong)
            Text(title, Modifier.align(side).padding(horizontal = Space.lg, vertical = Space.sm), color, style = Moss.type.titleMedium)
        }
        Column(Modifier.weight(1f).offset { IntOffset(offset.value.roundToInt(), 0) }) { content() }
    }
}

@Composable
private fun Summary(state: CardsState, run: Run, actions: SessionActions) {
    val counts = (0..2).map { grade -> run.grades.values.count { it == grade } }
    Column(Modifier.fillMaxSize().padding(Space.lg), Arrangement.spacedBy(Space.sm, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        val title = if (run.practice) R.string.practice_done else R.string.done_today
        Text(stringResource(title), Modifier.testTag("finished"), Moss.colors.ink, style = Moss.type.headlineLarge)
        if (!run.practice) Hint(stringResource(R.string.summary, counts[2], counts[1], counts[0]))
        Hint(tomorrowText(state))
        Column(Modifier.padding(top = Space.lg), Arrangement.spacedBy(Space.sm), Alignment.CenterHorizontally) {
            WideButton(R.string.finish, "finish", actions.onClose)
            if (!run.practice && run.shaky.isNotEmpty()) {
                Action(R.string.practise_shaky, Modifier.testTag("practise")) { actions.onPractise(run.shaky) }
            }
        }
    }
}
