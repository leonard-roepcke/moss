package io.github.leonardroepcke.gallery.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.widget.ImageView
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable2
import android.graphics.drawable.Drawable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.AnimationState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import io.github.leonardroepcke.gallery.Gallery
import io.github.leonardroepcke.gallery.core.Box
import io.github.leonardroepcke.gallery.core.Media
import io.github.leonardroepcke.gallery.core.Tile
import io.github.leonardroepcke.gallery.core.Zoom
import io.github.leonardroepcke.gallery.core.around
import io.github.leonardroepcke.gallery.core.centreSquare
import io.github.leonardroepcke.gallery.core.fit
import io.github.leonardroepcke.gallery.core.kept
import io.github.leonardroepcke.gallery.core.region
import io.github.leonardroepcke.gallery.core.stored
import io.github.leonardroepcke.gallery.core.tilesFor
import io.github.leonardroepcke.gallery.core.zoomed
import io.github.leonardroepcke.gallery.data.uri
import io.github.leonardroepcke.gallery.image.Regions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
private const val DOUBLE_TAP_SCALE = 2.5f
private val regionThread = Dispatchers.Default.limitedParallelism(1)

class Still(private val gallery: Gallery, val media: Media) {
    private val rough: Bitmap? by lazy { gallery.thumbs.anySharp(media) ?: gallery.thumbs.tiny.bitmap(media) }

    fun fitted(width: Float, height: Float): Box {
        val screen = gallery.screens.get(media)
        val wide = screen?.width ?: media.shownWidth
        val high = screen?.height ?: media.shownHeight
        return fit(wide.toFloat(), high.toFloat(), width, height)
    }

    fun draw(scope: DrawScope, full: Box) {
        val canvas = scope.drawContext.canvas.nativeCanvas
        val screen = if (gallery.screens.version >= 0) gallery.screens.get(media) else null
        val picture = screen ?: rough ?: return
        val box = if (screen != null) full else centreSquare(full)
        canvas.drawBitmap(picture, null, RectF(box.left, box.top, box.right, box.bottom), smooth)
    }
}

class ZoomState {
    var zoom by mutableStateOf(Zoom())
    var pull by mutableStateOf(Offset.Zero)

    fun box(fitted: Box, width: Float, height: Float): Box {
        val shrink = 1 - (abs(pull.y) / height).coerceIn(0f, 0.4f)
        val current = if (pull == Offset.Zero) zoom else Zoom(shrink, pull.x, pull.y)
        return zoomed(fitted, current, width, height)
    }
}

@Composable
fun ZoomPage(
    gallery: Gallery,
    media: Media,
    state: ZoomState,
    active: Boolean,
    width: Float,
    height: Float,
    onTap: () -> Unit,
    onPulledAway: () -> Unit,
) {
    val still = remember(media) { Still(gallery, media) }
    val scope = rememberCoroutineScope()
    val glide = remember { arrayOfNulls<Job>(1) }
    val tiles = rememberTiles(media, state, active, { still.fitted(width, height) }, width, height)
    val zoomTo = { from: Zoom, target: Zoom ->
        glide[0] = scope.launch {
            Animatable(0f).animateTo(1f, tween(220)) {
                val scale = from.scale + (target.scale - from.scale) * value
                state.zoom = Zoom(scale, from.panX + (target.panX - from.panX) * value, from.panY + (target.panY - from.panY) * value)
            }
        }
    }
    val closer = { from: Zoom, spot: Offset -> from.around(spot.x, spot.y, DOUBLE_TAP_SCALE, width, height) }
    LaunchedEffect(active) { if (!active) state.zoom = Zoom() }
    if (media.animated && active) MovingPicture(media)
    Canvas(
        Modifier.fillMaxSize()
            .pointerInput(media, width, height) {
                detectTapGestures(
                    onDoubleTap = { spot ->
                        val now = state.zoom
                        val fitted = still.fitted(width, height)
                        val target = if (now.scale > 1.05f) Zoom() else closer(now, spot).kept(fitted, width, height)
                        zoomTo(now, target)
                    },
                    onTap = { onTap() },
                )
            }
            .pointerInput(media, width, height) {
                zoomGestures(
                    state,
                    { still.fitted(width, height) },
                    maxScale = { maxOf(4f, media.shownWidth / still.fitted(width, height).width * 2) },
                    onStart = { glide[0]?.cancel() },
                    onEnd = { speed ->
                        val now = state.zoom
                        when {
                            state.pull != Offset.Zero && (abs(state.pull.y) > height * 0.12f || abs(speed.y) > 1800f) -> onPulledAway()
                            state.pull != Offset.Zero -> scope.launch {
                                val from = state.pull
                                Animatable(1f).animateTo(0f, tween(180)) { state.pull = from * value }
                            }
                            now.scale < 1f -> zoomTo(now, Zoom())
                            now.scale > 1f && speed != Offset.Zero -> glide[0] = scope.launch {
                                fling(state, speed, { still.fitted(width, height) }, width, height)
                            }
                        }
                    },
                )
            },
    ) {
        if (media.animated && active) return@Canvas
        val full = state.box(still.fitted(width, height), width, height)
        still.draw(this, full)
        tiles?.draw(this, full)
    }
}

private suspend fun fling(state: ZoomState, speed: Offset, fitted: () -> Box, width: Float, height: Float) {
    val start = state.zoom
    val total = speed.getDistance()
    AnimationState(0f, total).animateDecay(exponentialDecay(1.6f)) {
        val way = speed / total * value
        state.zoom = start.copy(panX = start.panX + way.x, panY = start.panY + way.y).kept(fitted(), width, height)
    }
}

private suspend fun PointerInputScope.zoomGestures(
    state: ZoomState,
    fitted: () -> Box,
    maxScale: () -> Float,
    onStart: () -> Unit,
    onEnd: (Offset) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val tracker = VelocityTracker()
    val wide = size.width.toFloat()
    val high = size.height.toFloat()
    var travelled = Offset.Zero
    var mode = Mode.UNDECIDED
    onStart()
    do {
        val event = awaitPointerEvent()
        travelled += event.calculatePan()
        mode = nextMode(mode, event, travelled, state.zoom, fitted(), wide, viewConfiguration.touchSlop)
        event.changes.firstOrNull { it.id == down.id }?.let { tracker.addPosition(it.uptimeMillis, it.position) }
        if (mode == Mode.PULL) state.pull += event.calculatePan()
        if (mode == Mode.ZOOM) state.zoom = moved(state.zoom, event, maxScale(), fitted(), wide, high)
        if (mode == Mode.PULL || mode == Mode.ZOOM) event.changes.forEach { it.consume() }
    } while (event.changes.any { it.pressed })
    if (mode == Mode.PULL || mode == Mode.ZOOM) onEnd(tracker.calculateVelocity().let { Offset(it.x, it.y) })
}

private enum class Mode { UNDECIDED, ZOOM, PULL, SWIPE }

private fun nextMode(mode: Mode, event: PointerEvent, travelled: Offset, zoom: Zoom, fitted: Box, width: Float, slop: Float): Mode {
    val fingers = event.changes.count { it.pressed }
    if (fingers >= 2 && mode != Mode.PULL && mode != Mode.SWIPE) return Mode.ZOOM
    if (mode != Mode.UNDECIDED || travelled.getDistance() < slop) return mode
    val sideways = abs(travelled.x) > abs(travelled.y)
    if (zoom.scale <= 1.01f) return if (sideways) Mode.SWIPE else Mode.PULL
    val room = maxOf((fitted.width * zoom.scale - width) / 2, 0f)
    val atEdge = if (travelled.x > 0) zoom.panX >= room - 1 else zoom.panX <= 1 - room
    return if (sideways && atEdge) Mode.SWIPE else Mode.ZOOM
}

private fun moved(zoom: Zoom, event: PointerEvent, maxScale: Float, fitted: Box, width: Float, height: Float): Zoom {
    val pan = event.calculatePan()
    val centre = event.calculateCentroid(useCurrent = true)
    val scale = (zoom.scale * event.calculateZoom()).coerceIn(0.7f, maxScale)
    val next = if (centre == Offset.Unspecified) zoom else zoom.around(centre.x, centre.y, scale, width, height)
    return next.copy(panX = next.panX + pan.x, panY = next.panY + pan.y).kept(fitted, width, height)
}

private class ShownTiles(private val regions: Regions, private val wanted: () -> List<Tile>, private val arrivals: () -> Int) {
    fun draw(scope: DrawScope, full: Box) {
        if (arrivals() < 0) return
        val canvas = scope.drawContext.canvas.nativeCanvas
        val perPixel = full.width / regions.width
        wanted().forEach { tile ->
            val bitmap = regions.ready(tile) ?: return@forEach
            val part = tile.region(regions.width, regions.height)
            val raw = part.stored(regions.turn, regions.width, regions.height)
            val source = Rect(0, 0, (raw.right - raw.left) / tile.sample, (raw.bottom - raw.top) / tile.sample)
            val left = (full.left + part.left * perPixel).roundToInt().toFloat()
            val top = (full.top + part.top * perPixel).roundToInt().toFloat()
            val right = (full.left + part.right * perPixel).roundToInt().toFloat()
            val bottom = (full.top + part.bottom * perPixel).roundToInt().toFloat()
            canvas.save()
            canvas.translate(if (regions.turn == 90 || regions.turn == 180) right else left, if (regions.turn >= 180) bottom else top)
            canvas.rotate(regions.turn.toFloat())
            val upright = regions.turn % 180 == 0
            canvas.drawBitmap(
                bitmap,
                source,
                RectF(0f, 0f, if (upright) right - left else bottom - top, if (upright) bottom - top else right - left),
                smooth,
            )
            canvas.restore()
        }
    }
}

@Composable
private fun rememberTiles(media: Media, state: ZoomState, active: Boolean, fitted: () -> Box, width: Float, height: Float): ShownTiles? {
    val context = LocalContext.current
    var arrivals by remember(media) { mutableIntStateOf(0) }
    val regions by produceState<Regions?>(null, media, active) {
        if (!active || media.animated) return@produceState
        delay(200)
        value = withContext(Dispatchers.IO) { Regions.open(context, media) }
    }
    val open = regions ?: return null
    val wanted = {
        if (state.zoom.scale <= 1.05f) emptyList() else tilesFor(open.width, open.height, state.box(fitted(), width, height), width, height)
    }
    LaunchedEffect(open, width, height) {
        snapshotFlow(wanted).collectLatest { tiles ->
            val visible = tiles.toSet()
            withContext(regionThread) {
                for (tile in tiles) {
                    if (!isActive) break
                    if (open.ready(tile) == null && open.load(tile, visible)) arrivals++
                }
            }
        }
    }
    return remember(open, width, height) { ShownTiles(open, wanted) { arrivals } }
}

@Composable
private fun MovingPicture(media: Media) {
    val context = LocalContext.current
    val drawable by produceState<Drawable?>(null, media) {
        value = withContext(Dispatchers.IO) {
            runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.contentResolver, media.uri)) }.getOrNull()
        }
    }
    AndroidView({ ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } }, Modifier.fillMaxSize()) { view ->
        if (view.drawable !== drawable) view.setImageDrawable(drawable)
        (drawable as? Animatable2)?.start()
    }
}
