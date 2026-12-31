package io.github.leonardroepcke.files.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.files.R
import io.github.leonardroepcke.files.core.Item
import io.github.leonardroepcke.files.core.Screen
import io.github.leonardroepcke.files.core.child
import io.github.leonardroepcke.files.core.formatSize
import io.github.leonardroepcke.files.data.Volume
import io.github.leonardroepcke.files.data.internalRoot
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Radius
import io.github.leonardroepcke.moss.ui.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class Place(val path: String, val title: String, val icon: Int, val detail: String? = null)

@Composable
private fun placesFor(volumes: List<Volume>): List<Place> {
    val internal = internalRoot()
    val shortcuts = listOf(
        Place(child(internal, "Download"), stringResource(R.string.downloads), R.drawable.download),
        Place(child(internal, "Documents"), stringResource(R.string.documents), R.drawable.document),
        Place(child(internal, "Pictures"), stringResource(R.string.pictures), R.drawable.image),
    )
    val stores = volumes.map {
        val free = stringResource(R.string.free_of, formatSize(it.free), formatSize(it.total))
        Place(it.path, it.label, if (it.removable) R.drawable.card else R.drawable.storage, free)
    }
    return shortcuts + stores.ifEmpty { listOf(Place(internal, stringResource(R.string.internal_storage), R.drawable.storage)) }
}

@Composable
fun HomeScreen(model: FilesModel, onOpen: (Item) -> Unit) {
    val volumes by model.library.volumes.collectAsStateWithLifecycle()
    val recent by model.library.recent.collectAsStateWithLifecycle()
    val places = placesFor(volumes)
    LaunchedEffect(places.size) { withContext(Dispatchers.IO) { model.library.prepare(places.map { it.path }) } }
    LazyColumn(Modifier.fillMaxSize().testTag("home"), contentPadding = PaddingValues(bottom = Space.xl)) {
        item(key = "search") { SearchPill { model.go(Screen.Search(null)) } }
        items(places.chunked(2), key = { "place-" + it.first().path }) { pair ->
            Row(Modifier.padding(horizontal = Space.lg, vertical = Space.xs), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                pair.forEach { place -> PlaceCard(place, Modifier.weight(1f)) { model.go(Screen.Folder(place.path)) } }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
        item(key = "recent") { Heading(stringResource(R.string.recent)) }
        val files = recent
        if (files.isNullOrEmpty()) {
            item(key = "none") {
                val text = stringResource(if (files == null) R.string.indexing else R.string.no_recent)
                Text(text, Modifier.padding(horizontal = Space.lg), color = Moss.colors.muted, style = Moss.type.bodyMedium)
            }
        }
        items(files.orEmpty(), key = { it.path }) { item ->
            FileRow(item, model.thumbnails, item.path in model.selected, true, { onOpen(item) }) { model.toggle(item) }
        }
    }
}

@Composable
private fun SearchPill(onClick: () -> Unit) {
    val shape = RoundedCornerShape(Radius.lg)
    Row(
        Modifier.padding(horizontal = Space.lg, vertical = Space.sm).fillMaxWidth().clip(shape).background(Moss.colors.surface)
            .border(1.dp, Moss.colors.line, shape).clickable(onClick = onClick).testTag("search").padding(horizontal = Space.lg, vertical = Space.md),
        horizontalArrangement = Arrangement.spacedBy(Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.search), null, Modifier.size(20.dp), tint = Moss.colors.muted)
        Text(stringResource(R.string.search_files), color = Moss.colors.muted, style = Moss.type.bodyLarge)
    }
}

@Composable
private fun PlaceCard(place: Place, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Radius.md)
    Row(
        modifier.clip(shape).background(Moss.colors.surface).border(1.dp, Moss.colors.line, shape).clickable(onClick = onClick)
            .testTag("place-${place.title}").heightIn(min = 64.dp).padding(Space.md),
        horizontalArrangement = Arrangement.spacedBy(Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(place.icon), null, Modifier.size(22.dp), tint = Moss.colors.accent)
        Column {
            Text(place.title, color = Moss.colors.ink, style = Moss.type.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (place.detail != null) Text(place.detail, color = Moss.colors.muted, style = Moss.type.labelSmall, maxLines = 2)
        }
    }
}
