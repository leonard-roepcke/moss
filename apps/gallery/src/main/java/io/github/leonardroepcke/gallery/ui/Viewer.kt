package io.github.leonardroepcke.gallery.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.leonardroepcke.gallery.Gallery
import io.github.leonardroepcke.gallery.R
import io.github.leonardroepcke.gallery.core.Box
import io.github.leonardroepcke.gallery.core.Media
import io.github.leonardroepcke.gallery.core.between
import io.github.leonardroepcke.gallery.core.cover
import io.github.leonardroepcke.moss.ui.Moss
import kotlinx.coroutines.launch
import kotlin.math.abs

private data class Flight(val still: Still, val full: Box, val clip: Box, val toFull: Box, val toClip: Box, val closing: Boolean)

private class PageStates {
    val zooms = HashMap<Long, ZoomState>()
    val videos = HashMap<Long, VideoState>()

    fun zoom(media: Media): ZoomState = zooms.getOrPut(media.id) { ZoomState() }

    fun video(media: Media): VideoState = videos.getOrPut(media.id) { VideoState() }
}

@Composable
fun Viewer(
    gallery: Gallery,
    photos: List<Media>,
    start: Int,
    boxOf: (Media) -> Box?,
    onFlying: (Media?) -> Unit,
    onClose: () -> Unit,
    top: @Composable (Media, () -> Unit) -> Unit,
    bottom: @Composable (Media) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val width = constraints.maxWidth.toFloat()
    val height = constraints.maxHeight.toFloat()
    val pager = rememberPagerState(start) { photos.size }
    val states = remember { PageStates() }
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    var controls by remember { mutableStateOf(true) }
    val first = remember { photos[start] }
    val close by rememberUpdatedState(onClose)
    var flight by remember {
        val still = Still(gallery, first)
        val fitted = still.fitted(width, height)
        val cell = boxOf(first) ?: fitted
        mutableStateOf<Flight?>(Flight(still, cover(cell, fitted.width, fitted.height), cell, fitted, fitted, false))
    }
    val current = photos.getOrNull(pager.currentPage)
    val leave = leave@{
        val media = photos.getOrNull(pager.currentPage)
        if (flight?.closing == true) return@leave
        val cell = media?.let(boxOf)
        if (media == null || cell == null) return@leave close()
        val still = Still(gallery, media)
        val fitted = still.fitted(width, height)
        val from = states.zoom(media).box(fitted, width, height)
        states.video(media).release()
        flight = Flight(still, from, from, cover(cell, fitted.width, fitted.height), cell, true)
        onFlying(media)
        scope.launch {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
            onFlying(null)
            close()
        }
    }
    LaunchedEffect(Unit) {
        gallery.screens.prepare(listOf(first))
        onFlying(first)
        progress.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
        flight = null
        onFlying(null)
    }
    LaunchedEffect(photos.isEmpty()) { if (photos.isEmpty()) close() }
    LaunchedEffect(photos, flight == null) {
        if (flight != null) return@LaunchedEffect
        var last = pager.currentPage
        snapshotFlow { pager.targetPage }.collect { page ->
            val order = if (page >= last) listOf(page, page + 1, page - 1, page + 2) else listOf(page, page - 1, page + 1, page - 2)
            last = page
            gallery.screens.prepare(order.mapNotNull(photos::getOrNull))
        }
    }
    BackHandler { leave() }
    SystemBars(controls || flight?.closing == true)

    val flying = flight
    val backdrop = Moss.colors.background
    val depth = {
        val pull = current?.let { states.zoom(it).pull.y } ?: 0f
        when {
            flying == null -> 1 - (abs(pull) / height * 1.5f).coerceIn(0f, 0.7f)
            flying.closing -> 1 - progress.value
            else -> progress.value
        }
    }
    val pulled by remember(current) { derivedStateOf { current != null && states.zoom(current).pull.y != 0f } }
    Box(Modifier.fillMaxSize().drawBehind { drawRect(backdrop, alpha = depth()) })
    if (flying != null) {
        Canvas(Modifier.fillMaxSize().pointerInput(Unit) { }) {
            val part = progress.value
            val clip = between(flying.clip, flying.toClip, part)
            clipRect(clip.left, clip.top, clip.right, clip.bottom) { flying.still.draw(this, between(flying.full, flying.toFull, part)) }
        }
    }
    if (flying == null) {
        HorizontalPager(
            pager,
            Modifier.fillMaxSize().testTag("viewer"),
            beyondViewportPageCount = 1,
            key = { photos.getOrNull(it)?.id ?: -it },
        ) { page ->
            val media = photos.getOrNull(page) ?: return@HorizontalPager
            val active = page == pager.settledPage
            val tap = { controls = !controls }
            if (media.video) {
                VideoPage(gallery, media, states.video(media), states.zoom(media), active, width, height, tap, leave)
            } else {
                ZoomPage(gallery, media, states.zoom(media), active, width, height, tap, leave)
            }
        }
    }
    AnimatedVisibility(controls && flying?.closing != true && !pulled && current != null, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize()) {
            if (current != null) {
                val bar = Moss.colors.background
                Box(Modifier.fillMaxWidth().background(bar).statusBarsPadding()) { top(current, leave) }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(bar).navigationBarsPadding()) {
                    if (current.video) VideoControls(current, states.video(current))
                    bottom(current)
                }
            }
        }
    }
}

@Composable
private fun SystemBars(shown: Boolean) {
    val activity: Activity? = LocalActivity.current
    DisposableEffect(shown, activity) {
        val window = activity?.window
        val bars = window?.let { WindowInsetsControllerCompat(it, it.decorView) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (shown) bars?.show(WindowInsetsCompat.Type.systemBars()) else bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

data class MenuEntry(val title: Int, val tag: String, val run: () -> Unit)

@Composable
fun MoreMenu(entries: List<MenuEntry>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(Icons.more, R.string.more, "more") { open = true }
        DropdownMenu(open, { open = false }, Modifier.semantics { testTagsAsResourceId = true }, containerColor = Moss.colors.surface) {
            entries.forEach { entry ->
                DropdownMenuItem(
                    { Text(stringResource(entry.title), color = Moss.colors.ink) },
                    {
                        open = false
                        entry.run()
                    },
                    Modifier.testTag(entry.tag),
                )
            }
        }
    }
}

@Composable
fun ViewerTop(media: Media, note: String?, onBack: () -> Unit, entries: List<MenuEntry>) {
    Row(Modifier.fillMaxWidth().height(56.dp), Arrangement.Start, Alignment.CenterVertically) {
        IconAction(Icons.back, R.string.back, "back", onClick = onBack)
        Column(Modifier.weight(1f)) {
            Text(momentLabel(media.taken), color = Moss.colors.ink, style = Moss.type.titleSmall)
            if (note != null) Text(note, color = Moss.colors.muted, style = Moss.type.labelMedium)
        }
        MoreMenu(entries)
    }
}

fun outsideEntries(media: Media, actions: Actions, onDetails: () -> Unit): List<MenuEntry> = listOf(
    MenuEntry(R.string.details, "details-entry", onDetails),
    MenuEntry(R.string.open_with, "open-with") { actions.openWith(media, Intent.ACTION_VIEW) },
    MenuEntry(R.string.edit_with, "edit-with") { actions.openWith(media, Intent.ACTION_EDIT) },
)
