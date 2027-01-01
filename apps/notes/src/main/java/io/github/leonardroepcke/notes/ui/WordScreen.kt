package io.github.leonardroepcke.notes.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import io.github.leonardroepcke.notes.Desk
import io.github.leonardroepcke.notes.R
import io.github.leonardroepcke.notes.core.word.Block
import io.github.leonardroepcke.notes.core.word.Container
import io.github.leonardroepcke.notes.core.word.Hidden
import io.github.leonardroepcke.notes.core.word.ListKind
import io.github.leonardroepcke.notes.core.word.Mark
import io.github.leonardroepcke.notes.core.word.OBJECT_MARK
import io.github.leonardroepcke.notes.core.word.Paragraph
import io.github.leonardroepcke.notes.core.word.WordDocument
import io.github.leonardroepcke.notes.core.word.WordLimit
import io.github.leonardroepcke.notes.core.word.paragraphText
import io.github.leonardroepcke.notes.session.WordSession

private val limitNames = mapOf(
    WordLimit.HEADERS to R.string.limit_headers, WordLimit.FOOTNOTES to R.string.limit_footnotes, WordLimit.COMMENTS to R.string.limit_comments,
    WordLimit.CHARTS to R.string.limit_charts, WordLimit.SHAPES to R.string.limit_shapes, WordLimit.FORMULAS to R.string.limit_formulas,
    WordLimit.OBJECTS to R.string.limit_objects, WordLimit.TRACKED_CHANGES to R.string.limit_changes, WordLimit.MACROS to R.string.limit_macros
)

@Composable
fun WordScreen(desk: Desk, session: WordSession) {
    val history by session.history.collectAsStateWithLifecycle()
    val limits by session.limits.collectAsStateWithLifecycle()
    val caret by session.caret.collectAsStateWithLifecycle()
    val writer = remember { WordWriter(session) }
    LaunchedEffect(caret) { caret?.let { writer.moveTo(it.paragraph, it.offset) } }
    val hints =
        listOfNotNull(
            notShown(limitNames.filterKeys { it in limits }.values.toList()),
            stringResource(R.string.signed).takeIf { WordLimit.SIGNATURE in limits }
        )
    val undo = history
    FileScreen(
        desk,
        session,
        hints,
        actions = {
            if (undo != null && (undo.canUndo || undo.canRedo)) {
                IconAction(R.drawable.ic_undo, stringResource(R.string.undo), "undo", enabled = undo.canUndo) { writer.travel(session::undo) }
                IconAction(R.drawable.ic_redo, stringResource(R.string.redo), "redo", enabled = undo.canRedo) { writer.travel(session::redo) }
            }
        }
    ) {
        val document = history?.now ?: return@FileScreen
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().testTag("document"),
            contentPadding = PaddingValues(start = Space.xl, end = Space.xl, top = Space.sm, bottom = 96.dp)
        ) {
            items(document.blocks, key = { it.id }, contentType = { it is Paragraph }) { block -> BlockView(block, document, writer) }
        }
        if (writer.active != null) WordTools(document, writer)
    }
}

@Composable
private fun BlockView(block: Block, document: WordDocument, writer: WordWriter) {
    when (block) {
        is Paragraph -> ParagraphView(block, document, writer)
        is Container -> TableView(block, document, writer)
        is Hidden -> Unit
    }
}

private val headingGaps = listOf(16.dp, 20.dp, 16.dp, 12.dp)

@Composable
private fun ParagraphView(paragraph: Paragraph, document: WordDocument, writer: WordWriter, dense: Boolean = false) {
    val level = remember(paragraph.node, document.styles) { document.styles.headingLevel(paragraph.node.child("pPr")) }
    val label = document.labels[paragraph.id]
    val images = remember(paragraph.node) { document.images(paragraph) }
    val styled = remember(paragraph.node, document.styles) { styledText(document, paragraph) }
    val onlyPictures = images.isNotEmpty() && styled.text.all { it == SHOWN_OBJECT || it.isWhitespace() }
    val style = headingStyle(level).copy(color = Moss.colors.ink, textAlign = alignment(paragraph))
    val gap = if (dense) 0.dp else level?.let { headingGaps.getOrNull(it) } ?: 0.dp
    Column(Modifier.fillMaxWidth().padding(top = gap, bottom = if (dense) 0.dp else Space.sm)) {
        if (!onlyPictures) {
            Row(Modifier.padding(start = 20.dp * (label?.level ?: 0))) {
                if (label !=
                    null
                ) {
                    Text(
                        label.label,
                        Modifier.width(if (label.label.length > 3) 40.dp else 26.dp),
                        color = Moss.colors.muted,
                        style = style.copy(textAlign = TextAlign.Start)
                    )
                }
                if (writer.active == paragraph.id) ActiveText(paragraph, styled, style, writer) else QuietText(paragraph, styled, style, writer)
            }
        }
        images.forEach { Picture(it, writer.session) }
    }
}

@Composable
private fun headingStyle(level: Int?): TextStyle = when (level) {
    null -> Moss.type.bodyLarge
    0 -> Moss.type.headlineLarge
    1 -> Moss.type.headlineSmall
    2 -> Moss.type.titleLarge
    else -> Moss.type.titleMedium
}

private fun alignment(paragraph: Paragraph): TextAlign = when (paragraph.node.child("pPr")?.child("jc")?.attr("val")) {
    "center" -> TextAlign.Center
    "right", "end" -> TextAlign.End
    else -> TextAlign.Start
}

@Composable
private fun QuietText(paragraph: Paragraph, styled: Styled, style: TextStyle, writer: WordWriter) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val id by rememberUpdatedState(paragraph.id)
    Text(
        styled.view,
        Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { tap -> writer.moveTo(id, layout?.getOffsetForPosition(tap) ?: 0) } },
        style = style,
        onTextLayout = { layout = it }
    )
}

@Composable
private fun ActiveText(paragraph: Paragraph, styled: Styled, style: TextStyle, writer: WordWriter) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(writer.focusCalls) { focus.requestFocus() }
    val length = styled.text.length + 1
    val range = TextRange(writer.selection.start.coerceIn(1, length), writer.selection.end.coerceIn(1, length))
    BasicTextField(
        TextFieldValue(styled.edit, range, writer.composition?.takeIf { it.end <= length }),
        { writer.type(paragraph, styled.text, it) },
        Modifier.fillMaxWidth().focusRequester(focus).testTag("paragraph"),
        textStyle = style,
        cursorBrush = SolidColor(Moss.colors.accent)
    )
}

@Composable
private fun Picture(part: String, session: WordSession) {
    val bitmap by produceState<ImageBitmap?>(null, part) { value = session.picture(part)?.asImageBitmap() }
    val shown = bitmap
    if (shown == null) {
        Text(SHOWN_OBJECT.toString(), color = Moss.colors.muted, style = Moss.type.bodyLarge)
        return
    }
    Image(shown, null, Modifier.padding(vertical = Space.xs), contentScale = ContentScale.Fit)
}

@Composable
private fun TableView(table: Container, document: WordDocument, writer: WordWriter) {
    val rows = remember(table) { table.child("tr").toList() }
    val columns = remember(table) { rows.maxOfOrNull { row -> row.child("tc").sumOf(::span) } ?: 1 }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = Space.sm)) {
        val unit = maxOf(maxWidth / columns, 88.dp)
        Column(Modifier.horizontalScroll(rememberScrollState()).border(1.dp, Moss.colors.line)) {
            rows.forEach { row ->
                Row(Modifier.height(IntrinsicSize.Min)) {
                    row.child("tc").forEach { cell ->
                        Column(Modifier.width(unit * span(cell)).fillMaxHeight().border(0.5.dp, Moss.colors.line).padding(Space.sm)) {
                            cell.visible().forEach { block ->
                                if (block is Paragraph) ParagraphView(block, document, writer, dense = true) else NestedTable(block, document, writer)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NestedTable(block: Block, document: WordDocument, writer: WordWriter) {
    (block as? Container)?.child("tr").orEmptySequence().forEach { row ->
        row.child("tc").forEach { cell ->
            cell.visible().forEach { inner ->
                if (inner is Paragraph) ParagraphView(inner, document, writer, dense = true) else NestedTable(inner, document, writer)
            }
        }
    }
}

private fun Sequence<Container>?.orEmptySequence(): Sequence<Container> = this ?: emptySequence()

private fun span(cell: Container): Int = cell.node.child("tcPr")?.child("gridSpan")?.attr("val")?.toIntOrNull()?.coerceIn(1, 60) ?: 1

@Composable
private fun WordTools(document: WordDocument, writer: WordWriter) = ToolBar {
    val id = writer.active ?: return@ToolBar
    val paragraph = document.paragraph(id) ?: return@ToolBar
    val marks = writer.marksNow(document, paragraph)
    val kind = document.listKind(id)
    LetterAction("B", Moss.type.titleLarge, stringResource(R.string.bold), "bold", Mark.BOLD in marks) {
        writer.toggle(document, paragraph, Mark.BOLD)
    }
    LetterAction("I", Moss.type.titleLarge.copy(fontStyle = FontStyle.Italic), stringResource(R.string.italic), "italic", Mark.ITALIC in marks) {
        writer.toggle(document, paragraph, Mark.ITALIC)
    }
    LetterAction(
        "U",
        Moss.type.titleLarge.copy(textDecoration = TextDecoration.Underline),
        stringResource(R.string.underline),
        "underline",
        Mark.UNDERLINE in marks
    ) {
        writer.toggle(document, paragraph, Mark.UNDERLINE)
    }
    if (document.canStyle) {
        LetterAction("H", Moss.type.titleLarge, stringResource(R.string.heading), "heading", document.heading(id) != null) {
            writer.session.nextHeading(id)
        }
    }
    IconAction(R.drawable.ic_bullets, stringResource(R.string.bullets), "bullets", selected = kind == ListKind.BULLET) {
        writer.session.toggleList(id, ListKind.BULLET)
    }
    IconAction(R.drawable.ic_numbers, stringResource(R.string.numbers), "numbers", selected = kind == ListKind.NUMBER) {
        writer.session.toggleList(id, ListKind.NUMBER)
    }
}

const val SHOWN_OBJECT = '\u25AB'

fun shownText(paragraph: Paragraph): String = paragraphText(paragraph.node).replace(OBJECT_MARK, SHOWN_OBJECT)
