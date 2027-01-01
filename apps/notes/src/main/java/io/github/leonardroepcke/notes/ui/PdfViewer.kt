package io.github.leonardroepcke.notes.ui

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.Density
import io.github.leonardroepcke.notes.core.pdf.Camera
import io.github.leonardroepcke.notes.core.pdf.PageLayout
import io.github.leonardroepcke.notes.core.pdf.PdfPage
import io.github.leonardroepcke.notes.core.pdf.Point
import io.github.leonardroepcke.notes.pdf.Cut
import io.github.leonardroepcke.notes.pdf.PageSize
import io.github.leonardroepcke.notes.pdf.Wanted
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class Touch(val page: PdfPage, val point: Point)

class PdfViewer(private val scope: CoroutineScope, private val density: Density) {
    var camera by mutableStateOf(Camera())
        private set
    var layout by mutableStateOf(PageLayout(emptyList(), 1f, 0f, 0f))
        private set
    var pages by mutableStateOf(emptyList<PdfPage>())
        private set
    var size by mutableStateOf(Size.Zero)
        private set
    private var motion: Job? = null

    val visible: IntRange get() = layout.visible(camera.top / camera.zoom, (camera.top + size.height) / camera.zoom)
    val current: Int get() = layout.visible((camera.top + size.height * 0.4f) / camera.zoom, (camera.top + size.height * 0.4f) / camera.zoom).first

    fun arrange(nextPages: List<PdfPage>, sizes: List<PageSize>, view: Size, margin: Float) {
        pages = nextPages
        size = view
        val aspects =
            nextPages.map { page -> (sizes.getOrNull(page.index) ?: PageSize(1, 1)).turned(page.turn).let { it.height / it.width.toFloat() } }
        layout = PageLayout.of(aspects, view.width, margin)
        camera = bounded(camera)
    }

    private fun bounded(next: Camera) = next.clamped(layout, size.width, size.height, 72f * density.density)

    fun place(index: Int): Rect {
        val slot = layout.slots[index]
        val zoom = camera.zoom
        return Rect(Offset(layout.margin * zoom - camera.left, slot.top * zoom - camera.top), Size(layout.pageWidth * zoom, slot.height * zoom))
    }

    fun touch(position: Offset): Touch? = visible.firstOrNull { place(it).contains(position) }?.let { index -> touchOn(index, position) }

    private fun touchOn(index: Int, position: Offset): Touch = place(index).let { area ->
        Touch(pages[index], Point((position.x - area.left) / area.width, (position.y - area.top) / area.height))
    }

    fun touchOn(page: PdfPage, position: Offset): Touch? = pages.indexOf(page).takeIf { it >= 0 }?.let { touchOn(it, position) }

    fun wanted(): Wanted {
        val shown = visible
        val screen = Rect(Offset.Zero, size)
        val cuts = if (camera.zoom <= 1.05f || layout.slots.isEmpty()) {
            emptyMap()
        } else {
            shown.associate { index ->
                val area = place(index)
                val part = area.intersect(screen)
                pages[index] to Cut(
                    ((part.left - area.left) / area.width).coerceIn(0f, 1f),
                    ((part.top - area.top) / area.height).coerceIn(0f, 1f),
                    ((part.right - area.left) / area.width).coerceIn(0f, 1f),
                    ((part.bottom - area.top) / area.height).coerceIn(0f, 1f)
                )
            }
        }
        return Wanted(
            pages,
            if (layout.slots.isEmpty()) IntRange.EMPTY else shown,
            layout.pageWidth.toInt(),
            camera.zoom,
            cuts.filterValues { it.right > it.left && it.bottom > it.top }
        )
    }

    fun stop() {
        motion?.cancel()
    }

    fun drag(changes: List<PointerInputChange>, pan: Offset, zoom: Float, focus: Offset) {
        camera = bounded(camera.zoomed(zoom, focus.x, focus.y).moved(pan.x, pan.y))
        changes.forEach { if (it.positionChanged()) it.consume() }
    }

    fun fling(velocityX: Float, velocityY: Float) {
        motion = scope.launch {
            val decay = splineBasedDecay<Float>(density)
            launch { slide(velocityY, decay) { moved -> camera.moved(0f, moved) } }
            if (camera.zoom > 1f) launch { slide(velocityX, decay) { moved -> camera.moved(moved, 0f) } }
        }
    }

    private suspend fun slide(velocity: Float, decay: DecayAnimationSpec<Float>, move: (Float) -> Camera) {
        if (abs(velocity) < 50f) return
        var last = 0f
        AnimationState(0f, velocity).animateDecay(decay) {
            val next = bounded(move(value - last))
            last = value
            if (next == camera) cancelAnimation() else camera = next
        }
    }

    fun toggleZoom(position: Offset) {
        motion?.cancel()
        val from = camera.zoom
        val target = if (from > 1.05f) 1f else 2.5f
        motion = scope.launch {
            animate(from, target) { value, _ -> camera = bounded(camera.zoomed(value / camera.zoom, position.x, position.y)) }
        }
    }
}

class DrawActions(val start: (Offset) -> Boolean, val move: (Offset) -> Unit, val end: () -> Unit, val cancel: () -> Unit)

private const val DOUBLE_TAP_MILLIS = 260L

suspend fun PointerInputScope.watchPdf(viewer: PdfViewer, drawing: () -> DrawActions?, onTap: (Offset) -> Boolean) {
    var lastTap = 0L
    awaitEachGesture {
        val down = awaitFirstDown()
        viewer.stop()
        val draw = drawing()?.takeIf { it.start(down.position) }
        val tapped = if (draw != null) followDrawing(viewer, draw, down) else followMoving(viewer, down, false)
        if (!tapped || draw != null) return@awaitEachGesture
        if (onTap(down.position)) return@awaitEachGesture
        val double = down.uptimeMillis - lastTap < DOUBLE_TAP_MILLIS
        lastTap = if (double) 0 else down.uptimeMillis
        if (double) viewer.toggleZoom(down.position)
    }
}

private suspend fun AwaitPointerEventScope.followDrawing(viewer: PdfViewer, draw: DrawActions, down: PointerInputChange): Boolean {
    down.consume()
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.count { it.pressed } > 1) {
            draw.cancel()
            return followMoving(viewer, down, true)
        }
        val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.first()
        change.historical.forEach { draw.move(it.position) }
        draw.move(change.position)
        change.consume()
        if (event.changes.none { it.pressed }) {
            draw.end()
            return true
        }
    }
}

private suspend fun AwaitPointerEventScope.followMoving(viewer: PdfViewer, down: PointerInputChange, started: Boolean): Boolean {
    val tracker = VelocityTracker()
    tracker.addPointerInputChange(down)
    var moving = started
    var travelled = Offset.Zero
    var fingers = 1
    while (true) {
        val event = awaitPointerEvent()
        val pressed = event.changes.count { it.pressed }
        if (pressed == 0) break
        if (pressed != fingers) tracker.resetTracking()
        fingers = pressed
        val pan = event.calculatePan()
        travelled += pan
        if (!moving && (pressed > 1 || travelled.getDistance() > viewConfiguration.touchSlop)) moving = true
        if (moving) {
            viewer.drag(event.changes, pan, event.calculateZoom(), event.calculateCentroid(useCurrent = true))
            event.changes.firstOrNull { it.pressed }?.let(tracker::addPointerInputChange)
        }
    }
    if (moving) tracker.calculateVelocity().let { viewer.fling(it.x, it.y) }
    return !moving
}
