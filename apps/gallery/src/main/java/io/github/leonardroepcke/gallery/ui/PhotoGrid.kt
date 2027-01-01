package io.github.leonardroepcke.gallery.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.gallery.Gallery
import io.github.leonardroepcke.gallery.R
import io.github.leonardroepcke.gallery.core.GridGeometry
import io.github.leonardroepcke.gallery.core.Grouping
import io.github.leonardroepcke.gallery.core.Listing
import io.github.leonardroepcke.gallery.core.columnsFor
import io.github.leonardroepcke.gallery.core.densities
import io.github.leonardroepcke.gallery.core.selectRange
import io.github.leonardroepcke.gallery.core.toggle
import io.github.leonardroepcke.gallery.core.toggleAll
import io.github.leonardroepcke.gallery.image.Aim
import io.github.leonardroepcke.gallery.image.sharpSide
import io.github.leonardroepcke.moss.ui.Moss
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private data class Sweep(val before: Set<Long>, val start: Int, val at: Offset)

private fun headerHeight(grouping: Grouping): Dp = when (grouping) {
    Grouping.DAY -> 44.dp
    Grouping.MONTH -> 48.dp
    Grouping.YEAR -> 56.dp
}

@Composable
fun PhotoGrid(
    gallery: Gallery,
    listing: Listing,
    state: GridState,
    marks: Marks,
    before: Dp,
    after: Dp,
    onSelect: (Set<Long>) -> Unit,
    onOpen: (Int) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    val density = LocalDensity.current
    remember(listing, width, height, before, after) {
        val grids = with(density) {
            densities.map {
                val columns = columnsFor(it, width, height)
                val gap = if (columns <= 4) 2.dp.toPx() else if (columns <= 14) 1.dp.toPx() else 1f
                GridGeometry(
                    listing.sections(it.grouping).counts,
                    columns,
                    width.toFloat(),
                    gap,
                    headerHeight(it.grouping).toPx(),
                    before.toPx(),
                    after.toPx(),
                )
            }
        }
        state.adopt(listing, grids, width.toFloat(), height.toFloat())
        listing
    }
    val measurer = rememberTextMeasurer(0)
    val colors = Moss.colors
    val headline = Moss.type.titleMedium.copy(color = colors.ink)
    val badge = Moss.type.labelSmall.copy(color = colors.ink)
    val resources = LocalResources.current
    val painter = remember(listing, colors, headline, resources) { GridPainter(gallery, listing, colors, measurer, headline, badge, resources) }
    val latestMarks by rememberUpdatedState(marks)
    val select by rememberUpdatedState(onSelect)
    val open by rememberUpdatedState(onOpen)
    var sweep by remember(listing) { mutableStateOf<Sweep?>(null) }
    val scope = rememberCoroutineScope()
    val settling = remember { arrayOfNulls<Job>(1) }

    LoadVisible(gallery, listing, state)
    if (sweep != null) SweepSelection(state, listing, { sweep }, onSelect)
    val summary = resources.getQuantityString(R.plurals.pictures, listing.cells.size, listing.cells.size)
    Canvas(
        Modifier.fillMaxSize().testTag("grid").semantics { contentDescription = summary }
            .pointerInput(state) {
                pinches({ settling[0]?.cancel(); state.beginPinch(it) }, state::pinchBy) {
                    settling[0] = scope.launch {
                        state.endPinch()
                        gallery.density = state.density
                    }
                }
            }
            .scrollable(state.scrolling, Orientation.Vertical)
            .pointerInput(listing, state) {
                touches(
                    onPress = { position -> listing.cells.getOrNull(state.cellAt(position))?.let { gallery.screens.prepare(listOf(it)) } },
                    onTap = { position ->
                        val cell = state.cellAt(position)
                        val section = state.sectionAt(position)
                        val now = latestMarks
                        when {
                            cell >= 0 && now.selecting -> select(toggle(now.selected, listing.cells[cell].id))
                            cell >= 0 -> open(cell)
                            section >= 0 && now.selecting -> select(toggleAll(now.selected, sectionIds(listing, state, section)))
                        }
                    },
                    onHold = { position ->
                        val cell = state.cellAt(position)
                        if (cell >= 0) {
                            sweep = Sweep(latestMarks.selected, cell, position)
                            select(selectRange(latestMarks.selected, listing.cells, cell, cell))
                        }
                    },
                    onDrag = { position -> sweep = sweep?.copy(at = position) },
                    onDone = { sweep = null },
                )
            },
    ) { painter.draw(this, state, latestMarks) }
    Box(Modifier.fillMaxSize()) { FastScroller(listing, state, before, after) }
}

private fun sectionIds(listing: Listing, state: GridState, section: Int): List<Long> {
    val grid = state.grid ?: return emptyList()
    return listing.cells.subList(grid.firsts[section], grid.firsts[section + 1]).map { it.id }
}

@Composable
private fun LoadVisible(gallery: Gallery, listing: Listing, state: GridState) {
    LaunchedEffect(listing, state) {
        var last = 0
        val moves = { state.scrolling.isScrollInProgress || state.pinch != null }
        snapshotFlow { Triple(state.visible(), state.density, moves()) }.collect { (shown, _, moving) ->
            if (shown.isEmpty()) return@collect
            val down = shown.first >= last
            last = shown.first
            val count = shown.last - shown.first + 1
            val ahead = if (down) shown.last + 1..shown.last + count else shown.first - 1 downTo shown.first - count
            val wanted = (shown + ahead).mapNotNull(listing.cells::getOrNull)
            gallery.thumbs.aim(Aim(sharpSide(state.grid?.cell ?: 0f), wanted, moving))
            gallery.pages.want(listing, shown)
        }
    }
}

@Composable
private fun SweepSelection(state: GridState, listing: Listing, sweep: () -> Sweep?, onSelect: (Set<Long>) -> Unit) {
    val select by rememberUpdatedState(onSelect)
    val edge = with(LocalDensity.current) { 96.dp.toPx() }
    LaunchedEffect(state, listing) {
        var end = sweep()?.start ?: -1
        while (true) {
            withFrameNanos { }
            val now = sweep() ?: break
            val above = (edge * 1.5f - now.at.y).coerceAtLeast(0f)
            val below = (now.at.y - state.height + edge * 1.5f).coerceAtLeast(0f)
            val moved = now.at != Offset.Unspecified && end != state.nearestTo(now.at)
            if (moved) {
                end = state.nearestTo(now.at)
                select(selectRange(now.before, listing.cells, now.start, end))
            }
            if (end != now.start) state.scrollTo(state.offset + (below - above) * 0.12f)
        }
    }
}

private suspend fun PointerInputScope.pinches(onStart: (Offset) -> Unit, onPinch: (Float, Offset) -> Unit, onEnd: () -> Unit) = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    var started = false
    do {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        if (event.changes.count { it.pressed && it.previousPressed } >= 2) {
            if (!started) onStart(event.calculateCentroid(useCurrent = false))
            started = true
            onPinch(event.calculateZoom(), event.calculateCentroid())
        }
        if (started) event.changes.forEach { it.consume() }
    } while (event.changes.any { it.pressed })
    if (started) onEnd()
}

private suspend fun PointerInputScope.touches(
    onPress: (Offset) -> Unit,
    onTap: (Offset) -> Unit,
    onHold: (Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDone: () -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown()
    onPress(down.position)
    var decided = false
    val lifted = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation().also { decided = true } }
    if (lifted != null) {
        lifted.consume()
        onTap(lifted.position)
    }
    if (decided) return@awaitEachGesture
    onHold(down.position)
    try {
        do {
            val event = awaitPointerEvent()
            event.changes.firstOrNull { it.id == down.id }?.let { onDrag(it.position) }
            event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    } finally {
        onDone()
    }
}
