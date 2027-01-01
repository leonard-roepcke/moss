package io.github.leonardroepcke.gallery.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import io.github.leonardroepcke.gallery.core.Anchor
import io.github.leonardroepcke.gallery.core.Box
import io.github.leonardroepcke.gallery.core.GridGeometry
import io.github.leonardroepcke.gallery.core.Listing
import io.github.leonardroepcke.gallery.core.anchorAt
import io.github.leonardroepcke.gallery.core.scrollFor
import io.github.leonardroepcke.gallery.core.settle

data class Pinch(val anchor: Anchor, val focal: Offset, val cell: Float)

@Stable
class GridState(startDensity: Int, startOffset: Float) {
    var density by mutableIntStateOf(startDensity)
        private set
    var offset by mutableFloatStateOf(startOffset)
        private set
    var pinch by mutableStateOf<Pinch?>(null)
        private set
    var grids by mutableStateOf<List<GridGeometry>>(emptyList())
        private set
    private var listing: Listing? = null
    private var viewHeight = 0f
    private var viewWidth = 0f

    val grid: GridGeometry? get() = grids.getOrNull(density)
    val maxOffset: Float get() = maxOf((grid?.height ?: 0f) - viewHeight, 0f)
    val height: Float get() = viewHeight

    val scrolling = ScrollableState { delta ->
        val before = offset
        offset = (before - delta).coerceIn(0f, maxOffset)
        before - offset
    }

    fun adopt(next: Listing, geometries: List<GridGeometry>, width: Float, height: Float) {
        val previous = listing
        val old = grid
        val moved = previous !== next || width != viewWidth
        val anchored = old != null && offset > old.before
        val first = if (previous == null || old == null || !anchored) null else previous.cells.getOrNull(old.nearest(0f, offset + old.before))
        val shift = if (first == null || old == null || previous == null) 0f else old.top(previous.cells.indexOf(first)) - offset
        grids = geometries
        listing = next
        viewWidth = width
        viewHeight = height
        val place = if (moved && first != null) next.cells.indexOfFirst { it.id == first.id } else -1
        val target = if (place >= 0) geometries[density].top(place) - shift else offset
        offset = target.coerceIn(0f, maxOffset)
    }

    fun visible(): IntRange = grid?.visible(offset, offset + viewHeight) ?: IntRange.EMPTY

    fun scrollTo(target: Float) {
        offset = target.coerceIn(0f, maxOffset)
    }

    fun cellAt(position: Offset): Int = grid?.itemAt(position.x, position.y + offset) ?: -1

    fun nearestTo(position: Offset): Int = grid?.nearest(position.x, position.y + offset) ?: -1

    fun sectionAt(position: Offset): Int = grid?.headerAt(position.y + offset) ?: -1

    fun boxOf(cell: Int): Box? {
        val current = grid ?: return null
        return Box(current.left(cell), current.top(cell) - offset, current.cell, current.cell)
    }

    fun reveal(cell: Int) {
        val current = grid ?: return
        val top = current.top(cell)
        val hiddenAbove = top < offset + current.before
        val hiddenBelow = top + current.cell > offset + viewHeight
        if (hiddenAbove || hiddenBelow) scrollTo(top - (viewHeight - current.cell) / 2)
    }

    fun beginPinch(focal: Offset) {
        val current = grid ?: return
        if (pinch != null) return
        val anchor = anchorAt(current, focal.x, focal.y + offset) ?: return
        pinch = Pinch(anchor, focal, current.cell)
    }

    fun pinchBy(zoom: Float, focal: Offset) {
        val current = pinch ?: return
        pinch = current.copy(focal = focal, cell = (current.cell * zoom).coerceIn(grids.last().cell * 0.85f, grids.first().cell * 1.15f))
    }

    suspend fun endPinch() {
        val current = pinch ?: return
        val target = settle(grids.map { it.cell }, density, current.cell)
        Animatable(current.cell).animateTo(grids[target].cell, tween(200)) { pinch = current.copy(cell = value) }
        val grid = grids[target]
        density = target
        offset = if (current.anchor.index < grid.size) scrollFor(grid, current.anchor, current.focal.y, viewHeight) else 0f
        pinch = null
    }

    companion object {
        val Saver = listSaver<GridState, Float>({ listOf(it.density.toFloat(), it.offset) }, { GridState(it[0].toInt(), it[1]) })
    }
}

@Composable
fun rememberGridState(density: Int, key: Any? = null): GridState = rememberSaveable(key, saver = GridState.Saver) { GridState(density, 0f) }
