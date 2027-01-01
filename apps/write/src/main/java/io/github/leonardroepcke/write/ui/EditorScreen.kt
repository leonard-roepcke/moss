package io.github.leonardroepcke.write.ui

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Tab
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import io.github.leonardroepcke.write.Phase
import io.github.leonardroepcke.write.R
import io.github.leonardroepcke.write.Screen
import io.github.leonardroepcke.write.WriteModel
import io.github.leonardroepcke.write.WriteState
import io.github.leonardroepcke.write.core.Language
import io.github.leonardroepcke.write.core.Mode
import io.github.leonardroepcke.write.core.Problem
import io.github.leonardroepcke.write.core.Target
import io.github.leonardroepcke.write.core.Tone
import io.github.leonardroepcke.write.core.detectLanguage
import io.github.leonardroepcke.write.core.joined
import io.github.leonardroepcke.write.data.WriteRepository
import kotlinx.coroutines.launch

@Composable
fun EditorScreen(model: WriteModel, repository: WriteRepository, onSetUp: () -> Unit, onScreen: (Screen) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val key by repository.key.collectAsStateWithLifecycle()
    val missingKey = key == null && repository.keyLoaded.isCompleted
    Column(Modifier.fillMaxSize()) {
        TopBar(state.request.mode, model::setMode, onScreen)
        BoxWithConstraints(Modifier.weight(1f)) {
            val half = maxHeight * 0.45f
            Column(Modifier.fillMaxSize().padding(Space.md), Arrangement.spacedBy(Space.md)) {
                InputCard(state, model, !missingKey, Modifier.heightIn(max = half))
                if (missingKey) ConnectCard(onSetUp) else ResultCard(state, model, repository, onSetUp, Modifier.weight(1f, fill = false))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(mode: Mode, onMode: (Mode) -> Unit, onScreen: (Screen) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    var open by remember { mutableStateOf(false) }
    SecondaryTabRow(mode.ordinal, Modifier.weight(1f), containerColor = Moss.colors.background, divider = {}) {
        Tab(mode == Mode.IMPROVE, { onMode(Mode.IMPROVE) }, Modifier.testTag("improve"), text = { Text(stringResource(R.string.correct)) })
        Tab(mode == Mode.TRANSLATE, { onMode(Mode.TRANSLATE) }, Modifier.testTag("translate"), text = { Text(stringResource(R.string.translate)) })
    }
    Box {
        IconAction(R.drawable.ic_more, R.string.more, "more") { open = true }
        DropdownMenu(open, { open = false }, containerColor = Moss.colors.surface) {
            listOf(R.string.history to Screen.HISTORY, R.string.settings to Screen.SETTINGS).forEach { (title, screen) ->
                DropdownMenuItem({ Text(stringResource(title)) }, { onScreen(screen) })
            }
        }
    }
}

@Composable
private fun InputCard(state: WriteState, model: WriteModel, connected: Boolean, modifier: Modifier) = Card(modifier) {
    val text = state.request.text
    BasicTextField(
        text,
        model::type,
        Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 96.dp).testTag("input"),
        textStyle = Moss.type.bodyLarge.copy(color = Moss.colors.ink),
        cursorBrush = SolidColor(Moss.colors.accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        decorationBox = { field ->
            Box {
                if (text.isEmpty()) Text(stringResource(R.string.write_here), color = Moss.colors.muted, style = Moss.type.bodyLarge)
                field()
            }
        },
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (state.request.mode == Mode.IMPROVE) ToneChoice(state.request.tone, model::setTone) else TargetChoice(state, model::setTarget)
        Spacer(Modifier.weight(1f))
        val replaced = state.replaced
        when {
            replaced != null -> Action(R.string.undo, "undo", model::restore)
            text.isNotEmpty() -> IconAction(R.drawable.ic_clear, R.string.clear, "clear", model::clear)
        }
        val waiting = state.phase == Phase.Idle || state.phase is Phase.Failed
        if (connected && text.isNotBlank() && !state.fresh && waiting) {
            val title = if (state.request.mode == Mode.IMPROVE) R.string.correct else R.string.translate
            Button(model::run, Modifier.testTag("run")) { Text(stringResource(title)) }
        }
    }
}

@Composable
private fun ToneChoice(tone: Tone, onTone: (Tone) -> Unit) =
    Choice(stringResource(toneTitle(tone)), "tone", Tone.entries.map { it to stringResource(toneTitle(it)) }, onTone)

private fun toneTitle(tone: Tone): Int = when (tone) {
    Tone.NEUTRAL -> R.string.neutral
    Tone.SIMPLER -> R.string.simpler
    Tone.FORMAL -> R.string.formal
    Tone.FRIENDLIER -> R.string.friendlier
}

@Composable
private fun TargetChoice(state: WriteState, onTarget: (Target) -> Unit) {
    val target = state.request.target
    val language = remember(state.request.text) { detectLanguage(state.request.text) }
    val automatic = when (language) {
        Language.GERMAN -> R.string.into_english
        Language.ENGLISH -> R.string.into_german
        null -> R.string.german_english
    }
    val label = if (target == Target.AUTO) stringResource(automatic) else stringResource(R.string.into, target.english)
    Choice(label, "target", Target.entries.map { it to if (it == Target.AUTO) stringResource(R.string.german_english) else it.english }, onTarget)
}

@Composable
private fun ConnectCard(onSetUp: () -> Unit) = Card {
    Text(stringResource(R.string.connect_title), color = Moss.colors.ink, style = Moss.type.titleMedium)
    Hint(stringResource(R.string.connect_text))
    Button(onSetUp, Modifier.testTag("connect")) { Text(stringResource(R.string.connect)) }
}

@Composable
private fun ResultCard(state: WriteState, model: WriteModel, repository: WriteRepository, onSetUp: () -> Unit, modifier: Modifier) {
    if (state.result == null && state.phase == Phase.Idle) return
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Card(modifier) {
        ResultBody(state, model::select, model::use)
        val problem = (state.phase as? Phase.Failed)?.problem
        if (problem == Problem.BadKey) Action(R.string.change_key, "change-key", onSetUp)
        if (problem is Problem.DailyLimit) OtherModel(model, repository)
        val text = state.result?.pieces?.joined()
        if (state.fresh && text != null) {
            Row(Modifier.fillMaxWidth(), Arrangement.End) {
                Action(R.string.use_text, "accept") { model.accept(text) }
                Button({ scope.launch { clipboard.copy(text) } }, Modifier.testTag("copy")) { Text(stringResource(R.string.copy)) }
            }
        }
    }
}

@Composable
private fun OtherModel(model: WriteModel, repository: WriteRepository) {
    val settings by repository.settings.collectAsStateWithLifecycle()
    val other = repository.engines.last()
    if (settings.engineId == other.id) return
    Action(R.string.use_smaller, "smaller") {
        repository.change { it.copy(engineId = other.id) }
        model.run()
    }
}

suspend fun Clipboard.copy(text: String) = setClipEntry(ClipEntry(ClipData.newPlainText(null, text)))
