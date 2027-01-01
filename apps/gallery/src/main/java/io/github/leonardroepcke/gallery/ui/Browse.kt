package io.github.leonardroepcke.gallery.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.gallery.Gallery
import io.github.leonardroepcke.gallery.R
import io.github.leonardroepcke.gallery.Shelf
import io.github.leonardroepcke.gallery.core.Library
import io.github.leonardroepcke.gallery.core.Listing
import io.github.leonardroepcke.gallery.core.Media
import io.github.leonardroepcke.gallery.core.addTo
import io.github.leonardroepcke.gallery.core.cover
import io.github.leonardroepcke.gallery.core.createAlbum
import io.github.leonardroepcke.gallery.core.favourite
import io.github.leonardroepcke.gallery.core.hide
import io.github.leonardroepcke.gallery.core.removeFrom
import io.github.leonardroepcke.gallery.core.selectedMedia
import io.github.leonardroepcke.gallery.core.stack
import io.github.leonardroepcke.gallery.core.unstack
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space

private val barHeight = 56.dp
private val actionsHeight = 64.dp

data class BarAction(val icon: ImageVector, val title: Int, val tag: String, val danger: Boolean = false, val run: () -> Unit)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Browse(
    gallery: Gallery,
    listing: Listing?,
    grid: GridState,
    shelf: Shelf?,
    empty: String,
    notice: (@Composable () -> Unit)? = null,
    bar: @Composable RowScope.() -> Unit,
) {
    val library by gallery.library.collectAsStateWithLifecycle()
    val messages = remember { SnackbarHostState() }
    val actions = rememberActions(gallery, messages)
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var viewing by remember { mutableStateOf<Int?>(null) }
    var flying by remember { mutableStateOf<Media?>(null) }
    var filing by remember { mutableStateOf<List<Media>?>(null) }
    var detailed by remember { mutableStateOf<Media?>(null) }
    val top = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding() + barHeight
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + Space.lg
    val chosen = remember(listing, selected) { listing?.selectedMedia(selected).orEmpty() }
    val selecting = selected.isNotEmpty()
    BackHandler(selecting) { selected = emptySet() }

    Box(Modifier.fillMaxSize().background(Moss.colors.background)) {
        if (listing != null) {
            val absent = flying?.let { media -> listing.cells[listing.cellOf(listing.flat.indexOfFirst { it.id == media.id }.coerceAtLeast(0))].id }
            PhotoGrid(
                gallery,
                listing,
                grid,
                Marks(selected, selecting, library.favourites, absent),
                top,
                bottom + if (selecting) actionsHeight else 0.dp,
                { selected = it },
            ) {
                viewing = listing.flatIndex(it)
            }
            if (listing.cells.isEmpty()) {
                Text(empty, Modifier.align(Alignment.Center).padding(Space.xl), color = Moss.colors.muted, style = Moss.type.bodyLarge)
            }
        }
        Column(Modifier.fillMaxWidth().background(Moss.colors.background.copy(alpha = 0.94f)).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(barHeight), verticalAlignment = Alignment.CenterVertically) {
                if (selecting) SelectionBar(chosen.size) { selected = emptySet() } else bar()
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            if (!selecting) notice?.invoke()
            if (selecting) {
                val done = { selected = emptySet() }
                val note = stringResource(R.string.hidden_note)
                ActionBar(selectionActions(chosen, shelf, library, actions, note, { filing = chosen }, done))
            }
        }
        val opened = viewing
        if (opened != null && listing != null) {
            Viewer(
                gallery,
                listing.flat,
                opened.coerceIn(0, maxOf(listing.flat.lastIndex, 0)),
                boxOf = { media ->
                    val flat = listing.flat.indexOfFirst { it.id == media.id }
                    if (flat < 0) null else listing.cellOf(flat).let { cell ->
                        grid.reveal(cell)
                        grid.boxOf(cell)
                    }
                },
                onFlying = { flying = it },
                onClose = { viewing = null },
                top = { media, back ->
                    val members = remember(listing, media) { listing.stackOf(media) }
                    val note = if (members.size > 1) stringResource(R.string.place_in_group, members.indexOf(media) + 1, members.size) else null
                    ViewerTop(
                        media,
                        note,
                        back,
                        stackEntries(media, members, actions) + hideEntry(media, library, actions) +
                            outsideEntries(media, actions) { detailed = media },
                    )
                },
                bottom = { media -> ActionBar(viewerActions(media, shelf, library, actions) { filing = listOf(media) }) },
            )
        }
        SnackbarHost(
            messages,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding()
                .padding(bottom = actionsHeight + if (viewing == null) 0.dp else 44.dp),
        )
    }
    filing?.let { media -> Filing(gallery, media, actions, { selected = emptySet() }) { filing = null } }
    detailed?.let { DetailsSheet(it, actions) { detailed = null } }
}

@Composable
private fun RowScope.SelectionBar(count: Int, onClose: () -> Unit) {
    IconAction(Icons.close, R.string.stop_selecting, "stop-selecting", onClick = onClose)
    Text("$count", Modifier.weight(1f).testTag("selected-count"), color = Moss.colors.ink, style = Moss.type.titleLarge)
}

@Composable
fun ActionBar(entries: List<BarAction>) {
    Row(Modifier.fillMaxWidth().background(Moss.colors.background.copy(alpha = 0.94f)).navigationBarsPadding().height(actionsHeight)) {
        entries.forEach { entry ->
            val tint = if (entry.danger) Moss.colors.danger else Moss.colors.ink
            Column(
                Modifier.weight(1f).height(actionsHeight).clip(MaterialTheme.shapes.small).clickable(onClick = entry.run).testTag(entry.tag),
                Arrangement.spacedBy(Space.xs, Alignment.CenterVertically),
                Alignment.CenterHorizontally,
            ) {
                Icon(entry.icon, null, tint = tint)
                Text(stringResource(entry.title), color = tint, style = Moss.type.labelSmall, maxLines = 1)
            }
        }
    }
}

private fun trashActions(media: List<Media>, actions: Actions, done: () -> Unit) = listOf(
    BarAction(Icons.restore, R.string.restore, "restore") {
        actions.restore(media)
        done()
    },
    BarAction(Icons.trash, R.string.delete_forever, "erase", true) {
        actions.erase(media)
        done()
    },
)

private fun selectionActions(
    media: List<Media>,
    shelf: Shelf?,
    library: Library,
    actions: Actions,
    hiddenNote: String,
    onFile: () -> Unit,
    done: () -> Unit,
): List<BarAction> {
    if (shelf == Shelf.Trash) return trashActions(media, actions, done)
    val then = { change: () -> Unit ->
        {
            change()
            done()
        }
    }
    val loved = media.isNotEmpty() && media.all { it.id in library.favourites }
    val hidden = shelf == Shelf.Hidden
    return listOfNotNull(
        BarAction(Icons.share, R.string.share, "share") { actions.share(media) },
        BarAction(
            if (loved) Icons.heartFull else Icons.heart,
            R.string.favourite,
            "favourite",
            run = then { actions.change(null) { it.favourite(media, !loved) } },
        ),
        BarAction(Icons.album, R.string.album, "album", run = onFile),
        middleAction(media, shelf, actions, then),
        BarAction(
            if (hidden) Icons.show else Icons.hide,
            if (hidden) R.string.show else R.string.hide,
            "hide",
            run = then { actions.change(if (hidden) null else hiddenNote) { it.hide(media, !hidden) } },
        ),
        if (actions.canTrash) BarAction(Icons.trash, R.string.delete, "delete", true, then { actions.trash(media) }) else null,
    )
}

private fun middleAction(media: List<Media>, shelf: Shelf?, actions: Actions, then: (() -> Unit) -> () -> Unit): BarAction? = when {
    shelf is Shelf.Own -> BarAction(Icons.remove, R.string.remove, "remove", run = then { actions.change(null) { it.removeFrom(shelf.id, media) } })
    shelf == null && media.size > 1 -> BarAction(Icons.group, R.string.group, "group", run = then { actions.change(null) { it.stack(media) } })
    else -> null
}

private fun viewerActions(media: Media, shelf: Shelf?, library: Library, actions: Actions, onFile: () -> Unit): List<BarAction> {
    val single = listOf(media)
    if (shelf == Shelf.Trash) return trashActions(single, actions) { }
    val loved = media.id in library.favourites
    return listOfNotNull(
        BarAction(Icons.share, R.string.share, "share") { actions.share(single) },
        BarAction(
            if (loved) Icons.heartFull else Icons.heart,
            R.string.favourite,
            "favourite",
        ) { actions.change(null) { it.favourite(single, !loved) } },
        BarAction(Icons.album, R.string.album, "album", run = onFile),
        if (actions.canTrash) BarAction(Icons.trash, R.string.delete, "delete", true) { actions.trash(single) } else null,
    )
}

private fun stackEntries(media: Media, members: List<Media>, actions: Actions): List<MenuEntry> = if (members.size < 2) emptyList() else listOf(
    MenuEntry(R.string.make_cover, "make-cover") { actions.change(null) { it.cover(members, media) } },
    MenuEntry(R.string.ungroup, "ungroup") { actions.change(null) { it.unstack(members) } },
)

@Composable
private fun hideEntry(media: Media, library: Library, actions: Actions): List<MenuEntry> {
    val hidden = media.id in library.hidden
    val note = stringResource(R.string.hidden_note)
    return listOf(
        MenuEntry(if (hidden) R.string.show else R.string.hide, "hide-one") {
            actions.change(if (hidden) null else note) { it.hide(listOf(media), !hidden) }
        },
    )
}

@Composable
private fun Filing(gallery: Gallery, media: List<Media>, actions: Actions, onFiled: () -> Unit, onClose: () -> Unit) {
    val overview by gallery.overview.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    var naming by remember { mutableStateOf(false) }
    val finish = {
        onFiled()
        onClose()
    }
    if (naming) {
        NameDialog(R.string.new_album, "", { name ->
            actions.change(resources.getString(R.string.added_to, name)) { it.createAlbum(name, media) }
            finish()
        }, onClose)
    } else {
        AlbumSheet(gallery, overview?.own.orEmpty(), { cover ->
            val id = (cover.shelf as Shelf.Own).id
            actions.change(resources.getString(R.string.added_to, cover.name)) { it.addTo(id, media) }
            finish()
        }, { naming = true }, onClose)
    }
}

@Composable
fun PartialNotice(onChange: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Moss.colors.surfaceMuted).navigationBarsPadding().padding(horizontal = Space.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.partial), Modifier.weight(1f), color = Moss.colors.muted, style = Moss.type.bodySmall)
        TextButton(onChange, Modifier.testTag("choose-more")) { Text(stringResource(R.string.change)) }
    }
}
