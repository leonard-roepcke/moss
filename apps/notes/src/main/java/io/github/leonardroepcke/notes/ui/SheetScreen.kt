package io.github.leonardroepcke.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import io.github.leonardroepcke.notes.Desk
import io.github.leonardroepcke.notes.Message
import io.github.leonardroepcke.notes.R
import io.github.leonardroepcke.notes.core.sheet.Address
import io.github.leonardroepcke.notes.core.sheet.NumberPrinter
import io.github.leonardroepcke.notes.core.sheet.Refusal
import io.github.leonardroepcke.notes.core.sheet.SheetLimit
import io.github.leonardroepcke.notes.core.sheet.Spot
import io.github.leonardroepcke.notes.core.sheet.Workbook
import io.github.leonardroepcke.notes.core.sheet.shownFormula
import io.github.leonardroepcke.notes.core.sheet.spotName
import io.github.leonardroepcke.notes.session.SheetSession
import java.util.Locale

private val limitNames = mapOf(
    SheetLimit.CHARTS to R.string.limit_charts,
    SheetLimit.PICTURES to R.string.limit_pictures,
    SheetLimit.COMMENTS to R.string.limit_comments,
    SheetLimit.CONDITIONAL_COLORS to R.string.limit_conditional,
    SheetLimit.PIVOT_TABLES to R.string.limit_pivot,
    SheetLimit.MACROS to R.string.limit_macros
)

fun editText(book: Workbook, address: Address): String {
    val cell = book.sheets[address.sheet][address.spot] ?: return ""
    return cell.formula?.let(::shownFormula) ?: NumberPrinter(Locale.getDefault(), book.date1904).editable(cell.value, book.styles[cell.style].format)
}

@Composable
fun SheetScreen(desk: Desk, session: SheetSession) {
    val history by session.history.collectAsStateWithLifecycle()
    val limits by session.limits.collectAsStateWithLifecycle()
    val stale = history?.now?.staleCount ?: 0
    val hints = listOfNotNull(
        notShown(limitNames.filterKeys { it in limits }.values.toList()),
        stringResource(R.string.signed).takeIf { SheetLimit.SIGNATURE in limits },
        if (stale > 0) stringResource(R.string.stale, stale) else null
    )
    val undo = history
    FileScreen(
        desk,
        session,
        hints,
        actions = {
            if (undo != null && (undo.canUndo || undo.canRedo)) {
                IconAction(R.drawable.ic_undo, stringResource(R.string.undo), "undo", enabled = undo.canUndo, onClick = session::undo)
                IconAction(R.drawable.ic_redo, stringResource(R.string.redo), "redo", enabled = undo.canRedo, onClick = session::redo)
            }
        }
    ) { history?.now?.let { SheetContent(desk, session, it) } }
}

@Composable
private fun ColumnScope.SheetContent(desk: Desk, session: SheetSession, book: Workbook) {
    var index by remember { mutableIntStateOf(book.activeSheet) }
    var spots by remember { mutableStateOf(emptyMap<Int, Spot>()) }
    val spot = spots[index] ?: Spot(0, 0)
    val address = Address(index, spot)
    val content = editText(book, address)
    var field by remember(address, content) { mutableStateOf(TextFieldValue(content, TextRange(content.length))) }
    val focus = remember { FocusRequester() }
    val sheet = book.sheets[index]
    val enter = {
        val refused = if (field.text != content) session.refusal(address, field.text) else null
        if (refused != null) desk.message.value = Message(if (refused == Refusal.LOCKED) R.string.cell_locked else R.string.formula_refused)
        if (refused == null && field.text != content) session.type(address, field.text)
        refused == null
    }
    val select = { next: Spot -> if (enter()) spots = spots + (index to sheet.anchor(next)) }
    CellBar(spotName(spot), field, { field = it }, focus, onEnter = { select(Spot(spot.row + 1, spot.column)) }, onLeave = { enter() })
    SheetGrid(
        book,
        index,
        spot,
        field.text.takeIf { it != content },
        Modifier.weight(1f).fillMaxWidth()
    ) { next -> if (next == spot) focus.requestFocus() else select(next) }
    if (book.sheets.size > 1) SheetTabs(book.sheets.map { it.name }, index) { if (enter()) index = it }
}

@Composable
private fun CellBar(
    name: String,
    field: TextFieldValue,
    onChange: (TextFieldValue) -> Unit,
    focus: FocusRequester,
    onEnter: () -> Unit,
    onLeave: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = MaterialTheme.shapes.small
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.xs).clip(shape).background(Moss.colors.surface)
            .border(1.dp, if (focused) Moss.colors.accent else Moss.colors.line, shape),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            name,
            Modifier.widthIn(min = 52.dp).padding(start = Space.md).testTag("cell-name"),
            color = Moss.colors.muted,
            style = Moss.type.labelLarge
        )
        BasicTextField(
            field,
            onChange,
            Modifier.weight(1f).padding(vertical = Space.md).focusRequester(focus).testTag("cell").onFocusChanged {
                if (focused && !it.isFocused) onLeave()
                focused = it.isFocused
            },
            singleLine = '\n' !in field.text,
            maxLines = 4,
            textStyle = Moss.type.bodyLarge.copy(color = Moss.colors.ink),
            cursorBrush = SolidColor(Moss.colors.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions { onEnter() },
            decorationBox = { inner ->
                if (field.text.isEmpty()) Text(stringResource(R.string.cell_value), color = Moss.colors.muted, style = Moss.type.bodyLarge)
                inner()
            }
        )
        if (focused) IconAction(R.drawable.ic_check, stringResource(R.string.enter), "enter", onClick = onEnter)
    }
}

@Composable
private fun SheetTabs(names: List<String>, chosen: Int, onChoose: (Int) -> Unit) {
    LazyRow(Modifier.fillMaxWidth().background(Moss.colors.surface).padding(horizontal = Space.sm, vertical = Space.xs)) {
        itemsIndexed(names) { i, name ->
            Text(
                name,
                Modifier.clip(MaterialTheme.shapes.small).background(
                    if (i ==
                        chosen
                    ) {
                        Moss.colors.accentSoft
                    } else {
                        Moss.colors.surface
                    }
                ).clickable { onChoose(i) }
                    .testTag("sheet-$i").padding(horizontal = Space.lg, vertical = Space.md),
                color = if (i == chosen) Moss.colors.ink else Moss.colors.muted,
                style = Moss.type.labelLarge
            )
        }
    }
}
