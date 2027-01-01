package io.github.leonardroepcke.notes.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.MossTheme
import io.github.leonardroepcke.moss.ui.Space
import io.github.leonardroepcke.notes.Desk
import io.github.leonardroepcke.notes.Message
import io.github.leonardroepcke.notes.R
import io.github.leonardroepcke.notes.core.pdf.FieldKind
import io.github.leonardroepcke.notes.core.pdf.FormField
import io.github.leonardroepcke.notes.core.pdf.PdfEdits
import io.github.leonardroepcke.notes.pdf.PageImages
import io.github.leonardroepcke.notes.pdf.PdfLimit
import io.github.leonardroepcke.notes.session.PdfSession
import io.github.leonardroepcke.notes.session.PdfView
import io.github.leonardroepcke.notes.session.Stage
import kotlinx.coroutines.flow.collectLatest

@Composable
fun PdfScreen(desk: Desk, session: PdfSession) {
    val view by session.view.collectAsStateWithLifecycle()
    val history by session.history.collectAsStateWithLifecycle()
    val content by session.content.collectAsStateWithLifecycle()
    val stage by session.stage.collectAsStateWithLifecycle()
    val refused by session.fieldProblem.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val viewer = remember { PdfViewer(scope, density) }
    var editing by remember { mutableStateOf(false) }
    val limits = content?.limits.orEmpty()
    LaunchedEffect(refused) {
        if (refused) desk.message.value = Message(R.string.field_refused)
        session.fieldProblem.value = false
    }
    val hints = listOfNotNull(
        stringResource(R.string.protected_pdf).takeIf { PdfLimit.PROTECTED in limits },
        stringResource(R.string.signed).takeIf { PdfLimit.SIGNATURE in limits },
        stringResource(R.string.special_form).takeIf { PdfLimit.SPECIAL_FORM in limits },
        notShown(listOf(R.string.limit_attachments)).takeIf { PdfLimit.ATTACHMENTS in limits }
    )
    val undo = history
    FileScreen(
        desk,
        session,
        hints,
        extra = if (content != null && session.canEdit) pageChoices(desk, session, viewer) else emptyList(),
        actions = {
            if (undo != null && (undo.canUndo || undo.canRedo)) {
                IconAction(R.drawable.ic_undo, stringResource(R.string.undo), "undo", enabled = undo.canUndo, onClick = session::undo)
                IconAction(R.drawable.ic_redo, stringResource(R.string.redo), "redo", enabled = undo.canRedo, onClick = session::redo)
            }
            if (content != null &&
                session.canEdit
            ) {
                IconAction(R.drawable.ic_pen, stringResource(R.string.edit_pdf), "edit-pdf", selected = editing) { editing = !editing }
            }
        }
    ) {
        val shown = view
        val edits = history?.now
        if (stage == Stage.Locked) PasswordDialog(session, desk::back)
        if (shown != null && edits != null) PdfPages(session, viewer, shown, edits, editing)
    }
}

@Composable
private fun pageChoices(desk: Desk, session: PdfSession, viewer: PdfViewer): List<Choice> {
    if (viewer.pages.isEmpty()) return emptyList()
    val number = viewer.current + 1
    val index = { viewer.pages[viewer.current].index }
    return listOfNotNull(
        Choice(stringResource(R.string.rotate_page, number), "rotate-page") { index().let { page -> session.change { it.turned(page) } } },
        Choice(stringResource(R.string.delete_page, number), "delete-page") {
            index().let { page -> session.change { it.withoutPage(page) } }
            desk.message.value = Message(R.string.page_deleted, R.string.undo, session::undo)
        }.takeIf { viewer.pages.size > 1 }
    )
}

@Composable
private fun penColors(): List<Color> = listOf(Moss.colors.ink, Moss.colors.info, Moss.colors.danger, Moss.colors.success)

@Composable
private fun highlightColors(): List<Color> = listOf(Moss.colors.highlight.copy(alpha = 1f), Moss.colors.success, Moss.colors.info, Moss.colors.danger)

@Composable
private fun ColumnScope.PdfPages(session: PdfSession, viewer: PdfViewer, view: PdfView, edits: PdfEdits, editing: Boolean) {
    val content by session.content.collectAsStateWithLifecycle()
    val images = remember { PageImages() }
    val density = LocalDensity.current
    var size by remember { mutableStateOf(Size.Zero) }
    var pens = emptyList<Color>()
    var markers = emptyList<Color>()
    MossTheme(dark = false) {
        pens = penColors()
        markers = highlightColors()
    }
    val artist = remember { PdfArtist(session, viewer) }
    artist.frames = content?.frames.orEmpty()
    artist.colors =
        mapOf(Tool.PEN to pens, Tool.HIGHLIGHTER to markers, Tool.TEXT to pens).mapValues { (_, colors) -> colors.map { it.toArgb() and 0xFFFFFF } }
    if (!editing) artist.rest()
    LaunchedEffect(edits.pages, view, size) { if (size != Size.Zero) viewer.arrange(edits.pages, view.sizes, size, with(density) { 10.dp.toPx() }) }
    LaunchedEffect(view) { snapshotFlow { viewer.wanted() }.collectLatest { images.prepare(view, it) } }
    var field by remember { mutableStateOf<FormField?>(null) }
    val fields by rememberUpdatedState(content?.fields.orEmpty())
    val values by rememberUpdatedState(edits.fields)
    val tap = { position: Offset ->
        val found = viewer.touch(position)?.let { touch ->
            artist.pagePoint(touch)?.let { point -> fields.firstOrNull { it.page == touch.page.index && point in it.box.grown(4f) } }
        }
        if (found != null && session.canEdit) openField(session, found, values) { field = it }
        found != null
    }
    val painter = PdfPainter(viewer, images, artist, rememberTextMeasurer(), Moss.type.bodyLarge, Moss.colors)
    val description = if (viewer.pages.isEmpty()) "" else stringResource(R.string.page_description, viewer.current + 1, viewer.pages.size)
    Box(Modifier.weight(1f).fillMaxWidth()) {
        Canvas(
            Modifier.fillMaxSize().clipToBounds().testTag("pdf").semantics {
                contentDescription = description
            }.onSizeChanged { size = Size(it.width.toFloat(), it.height.toFloat()) }
                .pointerInput(Unit) { watchPdf(viewer, artist::actions, tap) }
        ) { painter.draw(this, edits, view, fields) }
        if (viewer.pages.size > 1) PageNumber(viewer, Modifier.align(Alignment.BottomCenter))
    }
    if (editing) PdfTools(artist, pens, markers)
    artist.writing?.let { RemarkDialog(artist, it) }
    field?.let { FieldDialog(session, it, edits.fields[it.name] ?: it.value) { field = null } }
}

private fun openField(session: PdfSession, field: FormField, values: Map<String, String>, ask: (FormField) -> Unit) {
    if (field.kind != FieldKind.CHECK) return ask(field)
    val now = values[field.name] ?: field.value
    session.change { it.withField(field.name, if (now == field.onValue) "" else field.onValue) }
}

@Composable
private fun PageNumber(viewer: PdfViewer, modifier: Modifier) = Text(
    stringResource(R.string.page_of, viewer.current + 1, viewer.pages.size),
    modifier.padding(Space.md).clip(CircleShape).background(Moss.colors.surface).border(1.dp, Moss.colors.line, CircleShape)
        .padding(horizontal = Space.md, vertical = Space.xs).testTag("page-number"),
    color = Moss.colors.muted,
    style = Moss.type.labelMedium
)

@Composable
private fun PdfTools(artist: PdfArtist, pens: List<Color>, markers: List<Color>) = ToolBar {
    val tool = artist.tool
    IconAction(R.drawable.ic_pen, stringResource(R.string.pen), "pen", selected = tool == Tool.PEN) { artist.pick(Tool.PEN) }
    IconAction(R.drawable.ic_highlighter, stringResource(R.string.highlighter), "highlighter", selected = tool == Tool.HIGHLIGHTER) {
        artist.pick(Tool.HIGHLIGHTER)
    }
    IconAction(R.drawable.ic_text, stringResource(R.string.text_note), "text-note", selected = tool == Tool.TEXT) { artist.pick(Tool.TEXT) }
    IconAction(R.drawable.ic_eraser, stringResource(R.string.eraser), "eraser", selected = tool == Tool.ERASER) { artist.pick(Tool.ERASER) }
    if (tool == Tool.PEN || tool == Tool.HIGHLIGHTER || tool == Tool.TEXT) {
        val colors = if (tool == Tool.HIGHLIGHTER) markers else pens
        colors.forEachIndexed { i, color -> ColorDot(color, i == artist.colorIndex, "color-$i") { artist.colorIndex = i } }
    }
}

@Composable
private fun ColorDot(color: Color, chosen: Boolean, tag: String, onClick: () -> Unit) {
    Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onClick).testTag(tag), contentAlignment = Alignment.Center) {
        val ring = if (chosen) Modifier.border(2.dp, Moss.colors.accent, CircleShape) else Modifier
        Box(Modifier.size(28.dp).then(ring), contentAlignment = Alignment.Center) { Box(Modifier.size(18.dp).background(color, CircleShape)) }
    }
}

@Composable
private fun TextDialog(title: String, start: String, lines: Int, tag: String, onClose: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(start, TextRange(start.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onClose,
        title = { Text(title, style = Moss.type.titleMedium) },
        text = {
            OutlinedTextField(
                text,
                { text = it },
                Modifier.fillMaxWidth().focusRequester(focus).testTag(tag),
                singleLine = lines == 1,
                maxLines = lines
            )
        },
        confirmButton = { TextButton({ onDone(text.text) }, Modifier.testTag("done")) { Text(stringResource(R.string.done)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
        containerColor = Moss.colors.surface
    )
}

@Composable
private fun RemarkDialog(artist: PdfArtist, draft: RemarkDraft) =
    TextDialog(stringResource(R.string.write_note), draft.text, 6, "remark", { artist.writing = null }) { artist.finishRemark(draft, it) }

@Composable
private fun FieldDialog(session: PdfSession, field: FormField, value: String, onClose: () -> Unit) {
    val finish = { text: String ->
        session.change { it.withField(field.name, text) }
        onClose()
    }
    if (field.kind == FieldKind.TEXT) return TextDialog(field.name, value, if (field.multiline) 6 else 1, "field", onClose, finish)
    AlertDialog(
        onClose,
        title = { Text(field.name, style = Moss.type.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                field.options.forEach { option ->
                    TextButton({ finish(option) }) { Text(option, color = if (option == value) Moss.colors.accent else Moss.colors.ink) }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
        containerColor = Moss.colors.surface
    )
}

@Composable
private fun PasswordDialog(session: PdfSession, onBack: () -> Unit) {
    val wrong by session.wrongPassword.collectAsStateWithLifecycle()
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onBack,
        title = { Text(stringResource(R.string.password_title), style = Moss.type.titleMedium) },
        text = {
            OutlinedTextField(
                password,
                { password = it },
                Modifier.fillMaxWidth().testTag("password"),
                singleLine = true,
                isError = wrong,
                label = { Text(stringResource(if (wrong) R.string.password_wrong else R.string.password)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
            )
        },
        confirmButton = { TextButton({ session.openWith(password) }, Modifier.testTag("open")) { Text(stringResource(R.string.open)) } },
        dismissButton = { TextButton(onBack) { Text(stringResource(R.string.cancel)) } },
        containerColor = Moss.colors.surface
    )
}
