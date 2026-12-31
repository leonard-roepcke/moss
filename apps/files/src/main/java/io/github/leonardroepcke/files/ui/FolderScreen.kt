package io.github.leonardroepcke.files.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.leonardroepcke.files.R
import io.github.leonardroepcke.files.core.Item
import io.github.leonardroepcke.files.core.Screen
import io.github.leonardroepcke.files.core.SortBy
import io.github.leonardroepcke.files.core.isInside
import io.github.leonardroepcke.files.core.nameOf
import io.github.leonardroepcke.files.core.parentOf
import io.github.leonardroepcke.files.data.Volume
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun titleOfFolder(path: String, volumes: List<Volume>): String =
    volumes.firstOrNull { it.path == path }?.label ?: if (path.endsWith("/0")) stringResource(R.string.internal_storage) else nameOf(path)

@Composable
fun FolderActions(model: FilesModel, path: String) {
    val order by model.library.order.collectAsStateWithLifecycle()
    Tool(R.drawable.search, R.string.search, "search") { model.go(Screen.Search(path)) }
    val sorts = listOf(SortBy.NAME to R.string.name, SortBy.DATE to R.string.date, SortBy.SIZE to R.string.size, SortBy.TYPE to R.string.type)
    val hidden = stringResource(if (order.showHidden) R.string.hide_hidden else R.string.show_hidden)
    val entries = listOf(MenuEntry(stringResource(R.string.new_folder), "new-folder") { model.dialog = Dialog.NewFolder(path) }) +
        sorts.map { (by, name) ->
            val title = stringResource(R.string.sort_by, stringResource(name).lowercase())
            MenuEntry(title, "sort-${by.name}", order.by == by) { model.library.setOrder(order.choose(by)) }
        } + MenuEntry(hidden, "hidden") { model.library.setOrder(order.copy(showHidden = !order.showHidden)) }
    MoreMenu(entries)
}

@Composable
fun FolderScreen(model: FilesModel, path: String, onOpen: (Item) -> Unit) {
    val volumes by model.library.volumes.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    val arranged by produceState(model.library.arrangedNow(path), path) { model.library.observe(path).collect { value = it } }
    LaunchedEffect(path) { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.library.follow(path) } }
    Column(Modifier.fillMaxSize()) {
        Crumbs(path, volumes, model::jumpTo)
        val shown = arranged
        when {
            shown == null -> Unit
            !shown.source.readable -> Hint(stringResource(R.string.unreadable_folder))
            shown.entries.isEmpty() -> Hint(stringResource(R.string.empty_folder))
            else -> {
                val itemAt = remember(shown) { { i: Int -> Item(path, shown.entries[i]) } }
                ItemList(model, shown.entries.size, itemAt, showPlace = false, onOpen = onOpen)
            }
        }
    }
}

@Composable
fun ItemList(model: FilesModel, count: Int, itemAt: (Int) -> Item, showPlace: Boolean, onOpen: (Item) -> Unit) {
    val state = rememberLazyListState()
    ReadAhead(state, count, itemAt, model.thumbnails) { folders -> withContext(Dispatchers.IO) { model.library.prepare(folders) } }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag("list"), state, contentPadding = PaddingValues(bottom = Space.xl)) {
            items(count, key = { itemAt(it).path }) { i ->
                val item = itemAt(i)
                FileRow(item, model.thumbnails, item.path in model.selected, showPlace, { onOpen(item) }) { model.toggle(item) }
            }
        }
        Scroller(state, count)
    }
}

@Composable
private fun Crumbs(path: String, volumes: List<Volume>, onJump: (String) -> Unit) {
    val root = volumes.map { it.path }.filter { isInside(path, it) }.maxByOrNull { it.length } ?: return
    if (path == root) return
    val parents = generateSequence(parentOf(path)) { parentOf(it) }.takeWhile { isInside(it, root) }.toList().reversed()
    val scroll = rememberScrollState(Int.MAX_VALUE)
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = Space.md)) {
        parents.forEach { parent ->
            Text(
                titleOfFolder(parent, volumes) + "  ›",
                Modifier.clickable { onJump(parent) }.testTag("crumb-${nameOf(parent)}").padding(horizontal = Space.xs, vertical = Space.sm),
                color = Moss.colors.muted,
                style = Moss.type.labelMedium,
            )
        }
    }
}
