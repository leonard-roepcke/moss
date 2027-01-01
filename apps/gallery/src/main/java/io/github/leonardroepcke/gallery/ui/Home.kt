package io.github.leonardroepcke.gallery.ui

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.gallery.Gallery
import io.github.leonardroepcke.gallery.R
import io.github.leonardroepcke.gallery.Shelf
import io.github.leonardroepcke.gallery.core.Grouping
import io.github.leonardroepcke.gallery.core.deleteAlbum
import io.github.leonardroepcke.gallery.core.merge
import io.github.leonardroepcke.gallery.core.relink
import io.github.leonardroepcke.gallery.core.renameAlbum
import io.github.leonardroepcke.gallery.data.Access
import io.github.leonardroepcke.gallery.data.decodeLibrary
import io.github.leonardroepcke.gallery.data.deletesQuietly
import io.github.leonardroepcke.gallery.data.encodeLibrary
import io.github.leonardroepcke.gallery.data.photoPermissions
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun Home(gallery: Gallery, link: String?, onLinkUsed: () -> Unit) {
    val access by gallery.access.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var shelf by remember { mutableStateOf<Shelf?>(null) }
    var searching by rememberSaveable { mutableStateOf<String?>(null) }
    val grid = rememberGridState(gallery.density)
    val askAgain = rememberPhotoRequest(gallery)
    LaunchedEffect(link) {
        if (link == null) return@LaunchedEffect
        searching = link.ifBlank { null }
        shelf = null
        tab = 0
        onLinkUsed()
    }
    val open = shelf
    when {
        access == Access.NONE -> Welcome(askAgain)
        searching != null -> SearchScreen(gallery, searching.orEmpty(), { searching = it }) { searching = null }
        open != null -> ShelfScreen(gallery, open) { shelf = null }
        tab == 1 -> {
            BackHandler { tab = 0 }
            AlbumsScreen(gallery, { shelf = it }) { HomeBar(gallery, tab, { tab = it }) { searching = "" } }
        }
        else -> {
            val listing by gallery.main.collectAsStateWithLifecycle()
            val notice: (@Composable () -> Unit)? = if (access == Access.PARTIAL) ({ PartialNotice(askAgain) }) else null
            Browse(gallery, listing, grid, null, stringResource(R.string.no_pictures), notice) {
                HomeBar(gallery, tab, { tab = it }) { searching = "" }
            }
        }
    }
}

@Composable
fun rememberPhotoRequest(gallery: Gallery): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        gallery.refresh()
        val refused = answers.values.none { it } && gallery.access.value == Access.NONE
        if (refused) context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
    }
    return { launcher.launch(photoPermissions) }
}

@Composable
fun Welcome(onAllow: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Moss.colors.background).padding(Space.xxl),
        Arrangement.spacedBy(Space.lg, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.app_name), color = Moss.colors.ink, style = Moss.type.headlineLarge)
        Text(stringResource(R.string.welcome), color = Moss.colors.muted, style = Moss.type.bodyLarge)
        Button(onAllow, Modifier.testTag("allow")) { Text(stringResource(R.string.allow)) }
    }
}

@Composable
private fun RowScope.HomeBar(gallery: Gallery, tab: Int, onTab: (Int) -> Unit, onSearch: () -> Unit) {
    Row(Modifier.weight(1f).padding(start = Space.lg), Arrangement.spacedBy(Space.lg)) {
        listOf(R.string.pictures, R.string.albums).forEachIndexed { i, title ->
            Text(
                stringResource(title),
                Modifier.clickable(remember { MutableInteractionSource() }, null) { onTab(i) }.testTag("tab-$i").padding(vertical = Space.sm),
                color = if (i == tab) Moss.colors.ink else Moss.colors.muted,
                style = Moss.type.titleLarge,
            )
        }
    }
    IconAction(Icons.search, R.string.search, "search", onClick = onSearch)
    MoreMenu(settingsEntries(gallery))
}

@Composable
private fun settingsEntries(gallery: Gallery): List<MenuEntry> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val series by gallery.groupsSeries.collectAsStateWithLifecycle()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val bytes = encodeLibrary(gallery.library.value).encodeToByteArray()
            runCatching { context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } }
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val text = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()
            val loaded = text?.let { runCatching { decodeLibrary(it) }.getOrNull() } ?: return@launch
            gallery.change { it.merge(loaded.relink(gallery.media.value.orEmpty(), foreign = true)) }
        }
    }
    val quiet = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || context.deletesQuietly()
    return listOfNotNull(
        MenuEntry(if (series) R.string.ungroup_series else R.string.group_series, "series") { gallery.groupSeries(!series) },
        if (quiet) null else MenuEntry(R.string.delete_quietly, "delete-quietly") {
            context.startActivity(Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, "package:${context.packageName}".toUri()))
        },
        MenuEntry(R.string.export_albums, "export") { export.launch("gallery-albums.json") },
        MenuEntry(R.string.import_albums, "import") { import.launch(arrayOf("application/json", "application/octet-stream")) },
    )
}

@Composable
private fun ShelfScreen(gallery: Gallery, shelf: Shelf, onBack: () -> Unit) {
    val library by gallery.library.collectAsStateWithLifecycle()
    val listing by remember(shelf) { gallery.listing(shelf) }.collectAsState(null)
    var renaming by remember { mutableStateOf(false) }
    val album = (shelf as? Shelf.Own)?.let { own -> library.albums.firstOrNull { it.id == own.id } }
    val title = when (shelf) {
        Shelf.Favourites -> stringResource(R.string.favourites)
        Shelf.Hidden -> stringResource(R.string.hidden)
        Shelf.Trash -> stringResource(R.string.recently_deleted)
        is Shelf.Own -> album?.name.orEmpty()
        is Shelf.Folder -> shelf.name
        is Shelf.Search -> shelf.text
        is Shelf.Kinds -> ""
    }
    val note: (@Composable () -> Unit)? = if (shelf == Shelf.Hidden) ({ HiddenNotice() }) else null
    BackHandler(onBack = onBack)
    Browse(gallery, listing, rememberGridState(gallery.density, shelf.toString()), shelf, stringResource(R.string.nothing_here), note) {
        IconAction(Icons.back, R.string.back, "back", onClick = onBack)
        Text(title, Modifier.weight(1f), color = Moss.colors.ink, style = Moss.type.titleLarge, maxLines = 1)
        if (album != null) {
            MoreMenu(
                listOf(
                    MenuEntry(R.string.rename, "rename") { renaming = true },
                    MenuEntry(R.string.delete_album, "delete-album") {
                        gallery.change { it.deleteAlbum(album.id) }
                        onBack()
                    },
                ),
            )
        }
    }
    if (renaming && album != null) {
        NameDialog(R.string.rename, album.name, { name ->
            gallery.change { it.renameAlbum(album.id, name) }
            renaming = false
        }) { renaming = false }
    }
}

@Composable
private fun HiddenNotice() {
    Text(
        stringResource(R.string.hidden_explained),
        Modifier.fillMaxWidth().background(Moss.colors.surfaceMuted).padding(Space.lg, Space.md, Space.lg, Space.xxl),
        color = Moss.colors.muted,
        style = Moss.type.bodySmall,
    )
}

@Composable
private fun SearchScreen(gallery: Gallery, text: String, onText: (String) -> Unit, onBack: () -> Unit) {
    var asked by remember { mutableStateOf(text) }
    LaunchedEffect(text) {
        delay(60)
        asked = text
    }
    val listing by remember(asked) { gallery.listing(Shelf.Search(asked)) }.collectAsState(null)
    var last by remember { mutableStateOf(listing) }
    if (listing != null) last = listing
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (text.isEmpty()) focus.requestFocus() }
    BackHandler(onBack = onBack)
    Box(Modifier.fillMaxSize()) {
        Browse(
            gallery,
            last,
            rememberGridState(gallery.density),
            Shelf.Search(asked),
            if (text.isBlank()) "" else stringResource(R.string.nothing_found),
        ) {
            IconAction(Icons.back, R.string.back, "back", onClick = onBack)
            Box(Modifier.weight(1f), Alignment.CenterStart) {
                if (text.isEmpty()) Text(stringResource(R.string.search_hint), color = Moss.colors.muted, style = Moss.type.bodyLarge)
                BasicTextField(
                    text,
                    onText,
                    Modifier.fillMaxWidth().focusRequester(focus).testTag("search-text"),
                    textStyle = Moss.type.bodyLarge.copy(color = Moss.colors.ink),
                    singleLine = true,
                    cursorBrush = SolidColor(Moss.colors.accent),
                )
            }
            if (text.isNotEmpty()) IconAction(Icons.close, R.string.clear, "clear") { onText("") } else Spacer(Modifier.padding(Space.sm))
        }
        if (text.isBlank()) Suggestions(gallery, onText)
    }
}

@Composable
private fun Suggestions(gallery: Gallery, onText: (String) -> Unit) {
    val main by gallery.main.collectAsStateWithLifecycle()
    val library by gallery.library.collectAsStateWithLifecycle()
    val years = remember(main) { main?.sections(Grouping.YEAR)?.days?.map { LocalDate.ofEpochDay(it).year.toString() }.orEmpty() }
    Row(
        Modifier.statusBarsPadding().padding(top = 56.dp).fillMaxWidth().horizontalScroll(rememberScrollState()).padding(Space.lg, Space.sm),
        Arrangement.spacedBy(Space.sm),
    ) {
        (library.albums.map { it.name } + years).forEach { word ->
            SuggestionChip({ onText(word) }, { Text(word) }, Modifier.testTag("suggest-$word"))
        }
    }
}

