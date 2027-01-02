package io.github.leonardroepcke.maps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import io.github.leonardroepcke.maps.R
import io.github.leonardroepcke.maps.core.Found
import io.github.leonardroepcke.maps.core.LatLon
import io.github.leonardroepcke.maps.core.Pin
import io.github.leonardroepcke.maps.core.Spot
import io.github.leonardroepcke.maps.core.distanceText
import io.github.leonardroepcke.maps.core.fold
import io.github.leonardroepcke.maps.core.metersBetween
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space

data class SearchData(val pins: List<Pin>, val recents: List<Spot>, val here: LatLon?, val internet: Boolean)

@Composable
fun SearchScreen(model: MapsModel, data: SearchData) {
    val hunt = model.hunt
    val matching = remember(hunt.query, data.pins) {
        val wanted = fold(hunt.query)
        data.pins.filter { wanted.isBlank() || fold("${it.name} ${it.group}").contains(wanted) }.sortedBy { it.name.lowercase() }
    }
    Column(Modifier.fillMaxSize().background(Moss.colors.background).safeDrawingPadding()) {
        SearchField(hunt.query, model::type) {
            val first = matching.firstOrNull()?.spot() ?: hunt.found.firstOrNull()?.spot
            if (hunt.done && first != null) model.pick(first)
        }
        LazyColumn(Modifier.fillMaxSize().testTag("results"), contentPadding = PaddingValues(horizontal = Space.lg, vertical = Space.xs)) {
            if (model.purpose == Purpose.FROM && hunt.query.isBlank()) {
                item(key = "here") { Entry(stringResource(R.string.my_position), "", Modifier.testTag("my-position"), { model.pick(null) }) }
            }
            pinRows(if (hunt.query.isBlank()) matching else matching.take(5), hunt.query.isBlank(), model)
            if (hunt.query.isBlank()) recentRows(data.recents, model) else foundRows(hunt, data, model)
        }
    }
}

private fun LazyListScope.pinRows(pins: List<Pin>, titled: Boolean, model: MapsModel) {
    if (pins.isNotEmpty() && titled) item(key = "pins") { Heading(R.string.pins) }
    items(pins, key = { "pin-${it.id}" }) { pin ->
        Entry(pin.name, pin.group.ifBlank { stringResource(R.string.pin) }, Modifier.testTag("pick-pin-${pin.id}"), { model.pick(pin.spot()) })
    }
}

private fun LazyListScope.recentRows(recents: List<Spot>, model: MapsModel) {
    if (recents.isNotEmpty()) item(key = "recent") { Heading(R.string.recent) }
    items(recents, key = { "recent-${it.name}-${it.detail}" }) { spot -> Entry(spot.name, spot.detail, onClick = { model.pick(spot) }) }
}

private fun LazyListScope.foundRows(hunt: Hunt, data: SearchData, model: MapsModel) {
    items(hunt.found, key = { "${it.spot.name}|${it.spot.detail}|${it.kind}|${it.spot.point}" }) { found ->
        Entry(found.spot.name, details(found), Modifier.testTag("found"), { model.pick(found.spot) }) {
            data.here?.let { Text(distanceText(metersBetween(it, found.spot.point)), color = Moss.colors.muted, style = Moss.type.bodySmall) }
        }
    }
    if (hunt.done && hunt.found.isEmpty()) {
        val text = if (hunt.online == Hunt.Online.SHOWN) R.string.nothing_found_internet else R.string.nothing_found
        item(key = "nothing") { Text(
            stringResource(text),
            Modifier.padding(vertical = Space.md),
            color = Moss.colors.muted,
            style = Moss.type.bodyMedium,
        ) }
    }
    if (hunt.done && data.internet && hunt.online != Hunt.Online.SHOWN) item(key = "online") { OnlineSearch(hunt.online, model::searchOnline) }
}

@Composable
private fun details(found: Found): String =
    listOf(
        found.kind.replaceFirstChar(Char::uppercase).takeIf { it != "Address" }.orEmpty(),
        found.spot.detail,
    ).filter(String::isNotBlank).joinToString(" · ")

@Composable
private fun OnlineSearch(state: Hunt.Online, onSearch: () -> Unit) {
    val hint = if (state == Hunt.Online.FAILED) R.string.search_failed else R.string.ask_search_hint
    Entry(stringResource(R.string.ask_search), stringResource(hint), Modifier.testTag("search-online"), onSearch) {
        if (state == Hunt.Online.LOADING) CircularProgressIndicator(color = Moss.colors.accent)
    }
}

fun settled(typed: TextFieldValue, query: String): TextFieldValue =
    if (typed.text == query) typed else TextFieldValue(query, TextRange(query.length))

@Composable
private fun SearchField(query: String, onType: (String) -> Unit, onDone: () -> Unit) {
    val latest by rememberUpdatedState(query)
    val focus = remember { FocusRequester() }
    var typed by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
    val field = settled(typed, query)
    LaunchedEffect(Unit) { focus.requestFocus() }
    Panel(Modifier.padding(horizontal = Space.lg, vertical = Space.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconAction(Icons.search, R.string.search, color = Moss.colors.muted, onClick = onDone)
            BasicTextField(
                field,
                { changed ->
                    val before = settled(typed, latest).text
                    typed = changed
                    if (changed.text != before) onType(changed.text)
                },
                Modifier.weight(1f).focusRequester(focus).testTag("query"),
                textStyle = Moss.type.bodyLarge.copy(color = Moss.colors.ink),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions { onDone() },
                cursorBrush = SolidColor(Moss.colors.accent),
                decorationBox = { inner ->
                    if (field.text.isEmpty()) Text(
                        stringResource(R.string.search),
                        color = Moss.colors.muted,
                        style = Moss.type.bodyLarge,
                        maxLines = 1,
                    )
                    inner()
                },
            )
            if (field.text.isNotEmpty()) IconAction(Icons.close, R.string.clear, color = Moss.colors.muted) { onType("") }
        }
    }
}
