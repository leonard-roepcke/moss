package io.github.leonardroepcke.gallery.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.gallery.Cover
import io.github.leonardroepcke.gallery.Gallery
import io.github.leonardroepcke.gallery.R
import io.github.leonardroepcke.gallery.Shelf
import io.github.leonardroepcke.gallery.core.createAlbum
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space

@Composable
fun AlbumsScreen(gallery: Gallery, onOpen: (Shelf) -> Unit, bar: @Composable RowScope.() -> Unit) {
    val overview by gallery.overview.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Moss.colors.background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically, content = bar)
        val shown = overview ?: return@Column
        LazyVerticalGrid(
            GridCells.Adaptive(150.dp),
            Modifier.fillMaxSize().navigationBarsPadding().testTag("albums"),
            contentPadding = PaddingValues(Space.lg, Space.sm, Space.lg, Space.xl),
            verticalArrangement = Arrangement.spacedBy(Space.lg),
            horizontalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            item(key = "favourites") { AlbumCard(gallery, shown.favourites, stringResource(R.string.favourites)) { onOpen(Shelf.Favourites) } }
            items(shown.own, key = { "own-${(it.shelf as Shelf.Own).id}" }) { cover -> AlbumCard(gallery, cover, cover.name) { onOpen(cover.shelf) } }
            item(key = "new") { NewCard { naming = true } }
            if (shown.folders.isNotEmpty()) heading(R.string.on_this_phone)
            items(shown.folders, key = { "folder-${it.name}" }) { cover -> AlbumCard(gallery, cover, cover.name) { onOpen(cover.shelf) } }
            line("hidden", Icons.hide, R.string.hidden, shown.hidden) { onOpen(Shelf.Hidden) }
            line("trash", Icons.trash, R.string.recently_deleted, shown.trash) { onOpen(Shelf.Trash) }
        }
    }
    if (naming) {
        NameDialog(R.string.new_album, "", { name ->
            gallery.change { it.createAlbum(name, emptyList()) }
            naming = false
        }) { naming = false }
    }
}

private fun LazyGridScope.heading(title: Int) = item(key = "heading-$title", span = { GridItemSpan(maxLineSpan) }) {
    Text(stringResource(title), Modifier.padding(top = Space.sm), color = Moss.colors.ink, style = Moss.type.titleMedium)
}

private fun LazyGridScope.line(tag: String, icon: ImageVector, title: Int, count: Int, onClick: () -> Unit) =
    item(key = tag, span = { GridItemSpan(maxLineSpan) }) {
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).testTag("shelf-$tag").padding(Space.sm, Space.md),
            Arrangement.spacedBy(Space.md),
            Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = Moss.colors.muted)
            Text(stringResource(title), Modifier.weight(1f), color = Moss.colors.ink, style = Moss.type.bodyLarge)
            Text("$count", color = Moss.colors.muted, style = Moss.type.bodyMedium)
        }
    }

@Composable
private fun AlbumCard(gallery: Gallery, cover: Cover, name: String, onClick: () -> Unit) {
    Column(Modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).testTag("album-$name"), Arrangement.spacedBy(Space.xs)) {
        CoverImage(gallery, cover.first, Modifier.fillMaxWidth().aspectRatio(1f))
        Text(
            name,
            Modifier.padding(horizontal = Space.xs),
            color = Moss.colors.ink,
            style = Moss.type.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text("${cover.count}", Modifier.padding(Space.xs, 0.dp, Space.xs, Space.xs), color = Moss.colors.muted, style = Moss.type.labelMedium)
    }
}

@Composable
private fun NewCard(onClick: () -> Unit) {
    Column(Modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).testTag("new-album"), Arrangement.spacedBy(Space.xs)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium).background(Moss.colors.surfaceMuted), Alignment.Center) {
            Icon(Icons.plus, null, tint = Moss.colors.accent)
        }
        Text(
            stringResource(R.string.new_album),
            Modifier.padding(Space.xs, 0.dp, Space.xs, Space.xs),
            color = Moss.colors.ink,
            style = Moss.type.titleSmall,
        )
    }
}
