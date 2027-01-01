package io.github.leonardroepcke.notes.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import io.github.leonardroepcke.notes.Desk
import io.github.leonardroepcke.notes.Place
import io.github.leonardroepcke.notes.R
import io.github.leonardroepcke.notes.core.Draft
import io.github.leonardroepcke.notes.core.History
import io.github.leonardroepcke.notes.core.LineKind
import io.github.leonardroepcke.notes.core.afterTyping
import io.github.leonardroepcke.notes.core.lineAt
import io.github.leonardroepcke.notes.core.titleOf
import io.github.leonardroepcke.notes.core.toggleBox
import io.github.leonardroepcke.notes.core.toggleInline
import io.github.leonardroepcke.notes.core.toggleLine
import kotlinx.coroutines.delay

private const val SAVE_DELAY_MILLIS = 300L

class NoteEditor(text: String, atEnd: Boolean) {
    var field by mutableStateOf(TextFieldValue(text, TextRange(if (atEnd) text.length else 0)))
        private set
    var history by mutableStateOf(History(Draft(text, if (atEnd) text.length else 0)))
        private set

    private fun draft(value: TextFieldValue) = Draft(value.text, value.selection.min, value.selection.max)

    fun type(next: TextFieldValue) {
        val typed = draft(next)
        val old = draft(field)
        val better = if (typed.text == old.text) typed else afterTyping(old, typed)
        field = if (better == typed) next else TextFieldValue(better.text, TextRange(better.start, better.end))
        if (better.text != old.text) history = history.push(better, "type", SystemClock.elapsedRealtime())
    }

    fun apply(change: (Draft) -> Draft) {
        val next = change(draft(field))
        field = TextFieldValue(next.text, TextRange(next.start, next.end))
        history = history.push(next, null, SystemClock.elapsedRealtime())
    }

    fun travel(step: (History<Draft>) -> History<Draft>) {
        history = step(history)
        field = history.now.let { TextFieldValue(it.text, TextRange(it.start, it.end)) }
    }
}

@Composable
fun NoteScreen(desk: Desk, place: Place.Writing) {
    val known = if (desk.notes.hasBody(place.id)) desk.notes.body(place.id) else null
    val text by produceState(place.offered ?: known, place.id) { if (value == null) value = desk.notes.loadBody(place.id) }
    val loaded = text
    if (loaded == null) TopBar("", null, desk::back) { } else LoadedNote(desk, place, loaded)
}

@Composable
private fun LoadedNote(desk: Desk, place: Place.Writing, text: String) {
    val editor = remember { NoteEditor(text, atEnd = text.isEmpty() || place.offered != null) }
    var accepted by remember { mutableStateOf(place.offered == null) }
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val current by rememberUpdatedState(editor.field.text)
    val save = { if (accepted) desk.notes.save(place.id, editor.field.text) }
    LaunchedEffect(current, accepted) {
        delay(SAVE_DELAY_MILLIS)
        save()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { save() }
    DisposableEffect(Unit) { onDispose { save() } }
    LaunchedEffect(Unit) { if (text.isEmpty()) focus.requestFocus() }
    val leave = {
        save()
        if (accepted || current.isBlank()) desk.back() else desk.abandon(current)
    }
    BackHandler(onBack = leave)
    Column(Modifier.fillMaxSize()) {
        TopBar("", null, leave) {
            if (!accepted) TextButton({ accepted = true }, Modifier.testTag("save-note")) { Text(stringResource(R.string.save_note)) }
            if (focused || editor.history.canUndo) {
                IconAction(R.drawable.ic_undo, stringResource(R.string.undo), "undo", enabled = editor.history.canUndo) {
                    editor.travel(History<Draft>::undo)
                }
                IconAction(R.drawable.ic_redo, stringResource(R.string.redo), "redo", enabled = editor.history.canRedo) {
                    editor.travel(History<Draft>::redo)
                }
            }
            NoteMenu(desk, place.id, editor, save)
        }
        NoteField(editor, focus, { focused = it }) {
            if (!accepted) accepted = true
            editor.type(it)
        }
        if (focused) NoteTools(editor)
    }
}

@Composable
private fun NoteMenu(desk: Desk, id: Long, editor: NoteEditor, save: () -> Unit) {
    val context = LocalContext.current
    val shelf by desk.notes.shelf.collectAsStateWithLifecycle()
    val note = shelf.note(id) ?: return
    val chosen = { editor.field.let { value -> value.text.substring(value.selection.min, value.selection.max).ifBlank { value.text } } }
    val cards = Uri.parse("moss://cards/new")
    val write = Uri.parse("moss://write/check")
    MoreMenu(
        listOfNotNull(
            Choice(stringResource(if (note.pinned) R.string.unpin else R.string.pin), "pin") { desk.notes.togglePin(id) },
            Choice(stringResource(R.string.share), "share") { shareText(context, editor.field.text) },
            Choice(stringResource(R.string.check_wording), "check-wording") {
                openLink(context, write.buildUpon().appendQueryParameter("text", chosen()).build())
            }.takeIf { canOpen(context, write) },
            Choice(stringResource(R.string.make_card), "make-card") {
                val title = titleOf(editor.field.text)
                openLink(
                    context,
                    cards.buildUpon().appendQueryParameter("front", title).appendQueryParameter("back", chosen().substringAfter('\n').trim()).build()
                )
            }.takeIf { canOpen(context, cards) },
            Choice(stringResource(R.string.delete), "delete", danger = true) {
                save()
                desk.notes.shelf.value.note(id)?.let(desk::remove)
            }
        )
    )
}

private fun canOpen(context: Context, link: Uri): Boolean = Intent(Intent.ACTION_VIEW, link).resolveActivity(context.packageManager) != null

private fun openLink(context: Context, link: Uri) = context.startActivity(Intent(Intent.ACTION_VIEW, link))

private fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(intent, null))
}

@Composable
private fun ColumnScope.NoteField(editor: NoteEditor, focus: FocusRequester, onFocus: (Boolean) -> Unit, onType: (TextFieldValue) -> Unit) {
    val palette = Moss.colors
    var active by remember { mutableStateOf(false) }
    val field = editor.field
    val line = remember(field.text, field.selection, active) {
        if (active) lineAt(field.text, field.selection.min).start..lineAt(field.text, field.selection.max).end else null
    }
    val look = remember(palette, line) { NoteLook(palette, line) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val boxes by rememberUpdatedState(look.rendered(field.text).boxes)
    Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
        BasicTextField(
            field,
            onType,
            Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.sm).heightIn(min = 480.dp).focusRequester(focus).testTag("editor")
                .onFocusChanged {
                    active = it.isFocused
                    onFocus(it.isFocused)
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val box = layout?.let { boxAt(it, boxes, down.position, 10.dp.toPx()) } ?: return@awaitEachGesture
                        down.consume()
                        if (waitForUpOrCancellation(PointerEventPass.Initial)?.also { it.consume() } != null) {
                            editor.apply { draft -> draft.copy(text = toggleBox(draft.text, box.source)) }
                        }
                    }
                }
                .drawBehind { layout?.let { drawBoxes(it, boxes, palette) } },
            textStyle = Moss.type.bodyLarge.copy(color = palette.ink),
            cursorBrush = SolidColor(palette.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            visualTransformation = look,
            onTextLayout = { layout = it }
        )
        if (field.text.isEmpty()) {
            Text(
                stringResource(R.string.start_writing),
                Modifier.padding(horizontal = Space.xl, vertical = Space.sm),
                color = palette.muted,
                style = Moss.type.headlineSmall
            )
        }
    }
}

@Composable
private fun NoteTools(editor: NoteEditor) = ToolBar {
    val kind = lineAt(editor.field.text, editor.field.selection.min).kind
    val line = { wanted: LineKind -> editor.apply { toggleLine(it, wanted) } }
    IconAction(R.drawable.ic_task, stringResource(R.string.checklist), "task", selected = kind == LineKind.TASK || kind == LineKind.DONE) {
        line(LineKind.TASK)
    }
    IconAction(R.drawable.ic_bullets, stringResource(R.string.bullets), "bullets", selected = kind == LineKind.BULLET) { line(LineKind.BULLET) }
    IconAction(R.drawable.ic_numbers, stringResource(R.string.numbers), "numbers", selected = kind == LineKind.NUMBER) { line(LineKind.NUMBER) }
    LetterAction("H", Moss.type.titleLarge, stringResource(R.string.heading), "heading", kind == LineKind.HEADING) { line(LineKind.HEADING) }
    LetterAction("B", Moss.type.titleLarge, stringResource(R.string.bold), "bold") { editor.apply { toggleInline(it, "**") } }
    LetterAction("I", Moss.type.titleLarge.copy(fontStyle = FontStyle.Italic), stringResource(R.string.italic), "italic") {
        editor.apply { toggleInline(it, "*") }
    }
}
