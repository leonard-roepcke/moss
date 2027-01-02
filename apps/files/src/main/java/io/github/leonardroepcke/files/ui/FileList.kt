package io.github.leonardroepcke.files.ui

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.files.R
import io.github.leonardroepcke.files.core.Item
import io.github.leonardroepcke.files.core.Kind
import io.github.leonardroepcke.files.core.formatDate
import io.github.leonardroepcke.files.core.formatSize
import io.github.leonardroepcke.files.core.kindOf
import io.github.leonardroepcke.files.core.nameOf
import io.github.leonardroepcke.files.data.Thumbnails
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Radius
import io.github.leonardroepcke.moss.ui.Space
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val SCROLLER_FROM = 60
private const val AHEAD = 24

fun iconOf(kind: Kind): Int = when (kind) {
    Kind.FOLDER -> R.drawable.folder
    Kind.IMAGE -> R.drawable.image
    Kind.VIDEO -> R.drawable.video
    Kind.AUDIO -> R.drawable.audio
    Kind.DOCUMENT -> R.drawable.document
    Kind.ARCHIVE -> R.drawable.archive
    Kind.OTHER -> R.drawable.file
}

private fun detailOf(item: Item, showPlace: Boolean): String {
    val entry = item.entry
    val place = if (showPlace) nameOf(item.parent).takeIf { it != "0" } else null
    val size = if (entry.folder || entry.size < 0) null else formatSize(entry.size)
    val date = if (entry.modified > 0) formatDate(entry.modified, LocalDate.now()) else null
    return listOfNotNull(place, size, date).joinToString(" · ")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileRow(item: Item, thumbnails: Thumbnails, selected: Boolean, showPlace: Boolean, onOpen: () -> Unit, onSelect: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val detail = remember(item, showPlace) { detailOf(item, showPlace) }
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) Moss.colors.accentSoft else Moss.colors.background)
            .combinedClickable(
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onSelect()
                },
                onClick = onOpen,
            )
            .semantics { this.selected = selected }
            .testTag("row-${item.entry.name}")
            .padding(horizontal = Space.lg, vertical = Space.sm),
        horizontalArrangement = Arrangement.spacedBy(Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Preview(item, thumbnails, selected)
        Column(Modifier.weight(1f)) {
            Text(item.entry.name, color = Moss.colors.ink, style = Moss.type.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            if (detail.isNotEmpty()) Text(detail, color = Moss.colors.muted, style = Moss.type.bodySmall, maxLines = 1)
        }
    }
}

@Composable
private fun Preview(item: Item, thumbnails: Thumbnails, selected: Boolean) {
    var picture by remember(item) { mutableStateOf<Bitmap?>(thumbnails.ready(item)) }
    LaunchedEffect(item) { if (picture == null) picture = thumbnails.load(item) }
    val kind = kindOf(item.entry)
    val shape = RoundedCornerShape(Radius.sm)
    Box(Modifier.size(44.dp).clip(shape).background(Moss.colors.surfaceMuted), contentAlignment = Alignment.Center) {
        val shown = picture
        when {
            selected -> Box(Modifier.fillMaxSize().background(Moss.colors.accent), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.check), null, tint = Moss.colors.onAccent)
            }
            shown != null -> Image(remember(shown) { shown.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else -> Icon(
                painterResource(iconOf(kind)),
                null,
                Modifier.size(22.dp),
                tint = if (kind == Kind.FOLDER) Moss.colors.accent else Moss.colors.muted,
            )
        }
    }
}

@Composable
fun ReadAhead(state: LazyListState, count: Int, itemAt: (Int) -> Item, thumbnails: Thumbnails, onFolders: suspend (List<String>) -> Unit) {
    LaunchedEffect(state, count, itemAt) {
        snapshotFlow { state.firstVisibleItemIndex to state.layoutInfo.visibleItemsInfo.size }.collectLatest { (first, visible) ->
            delay(80)
            val end = (first + visible).coerceAtMost(count)
            onFolders((first until end).map(itemAt).filter { it.entry.folder }.map { it.path })
            coroutineScope { for (i in end until (end + AHEAD).coerceAtMost(count)) launch { thumbnails.load(itemAt(i)) } }
        }
    }
}

@Composable
fun BoxScope.Scroller(state: LazyListState, count: Int) {
    if (count < SCROLLER_FROM) return
    val scope = rememberCoroutineScope()
    var height by remember { mutableStateOf(0) }
    val position by remember(count) {
        derivedStateOf { state.firstVisibleItemIndex.toFloat() / (count - state.layoutInfo.visibleItemsInfo.size).coerceAtLeast(1) }
    }
    var dragged by remember { mutableStateOf<Float?>(null) }
    val thumb = 48.dp
    val room = height - with(LocalDensity.current) { thumb.toPx() }
    val drag = rememberDraggableState { amount ->
        val next = ((dragged ?: 0f) + amount / room.coerceAtLeast(1f)).coerceIn(0f, 1f)
        dragged = next
        scope.launch { state.scrollToItem((next * (count - 1)).toInt()) }
    }
    Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(Space.xl).onSizeChanged { height = it.height }) {
        Box(
            Modifier
                .offset { IntOffset(0, (((dragged ?: position).coerceIn(0f, 1f)) * (height - thumb.roundToPx())).toInt()) }
                .size(Space.xl, thumb)
                .testTag("scroller")
                .draggable(
                    drag,
                    Orientation.Vertical,
                    startDragImmediately = true,
                    onDragStarted = { dragged = position.coerceIn(0f, 1f) },
                    onDragStopped = { dragged = null },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(Space.xs, thumb).clip(RoundedCornerShape(Radius.xs)).background(Moss.colors.lineStrong))
        }
    }
}
