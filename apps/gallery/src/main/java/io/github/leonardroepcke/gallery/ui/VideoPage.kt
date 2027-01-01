package io.github.leonardroepcke.gallery.ui

import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import io.github.leonardroepcke.gallery.Gallery
import io.github.leonardroepcke.gallery.R
import io.github.leonardroepcke.gallery.core.Media
import io.github.leonardroepcke.gallery.core.durationText
import io.github.leonardroepcke.gallery.data.uri
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import kotlinx.coroutines.delay

@Stable
class VideoState {
    var started by mutableStateOf(false)
    var playing by mutableStateOf(false)
    var drawn by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var position by mutableLongStateOf(0)
    var duration by mutableLongStateOf(0)
    var player: MediaPlayer? = null

    fun toggle() {
        val current = player
        when {
            failed -> return
            current == null -> started = true
            playing -> current.pause()
            else -> current.start()
        }
        if (current != null) playing = !playing
    }

    fun pause() {
        if (playing) toggle()
    }

    fun seek(target: Long) {
        position = target
        player?.seekTo(target, MediaPlayer.SEEK_CLOSEST)
    }

    fun release() {
        player?.release()
        player = null
        started = false
        playing = false
        drawn = false
        position = 0
    }
}

@Composable
fun VideoPage(
    gallery: Gallery,
    media: Media,
    state: VideoState,
    zoom: ZoomState,
    active: Boolean,
    width: Float,
    height: Float,
    onTap: () -> Unit,
    onPulledAway: () -> Unit,
) {
    val still = remember(media) { Still(gallery, media) }
    val view = LocalView.current
    DisposableEffect(media) { onDispose(state::release) }
    LaunchedEffect(active) { if (!active) state.release() }
    LaunchedEffect(state.playing) {
        view.keepScreenOn = state.playing
        while (state.playing) {
            state.position = state.player?.currentPosition?.toLong() ?: 0
            delay(100)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { state.pause() }
    ZoomPage(gallery, media, zoom, false, width, height, onTap, onPulledAway)
    if (state.started) {
        val box = zoom.box(still.fitted(width, height), width, height)
        val density = LocalDensity.current
        Screen(
            media,
            state,
            with(density) { Modifier.offset { IntOffset(box.left.toInt(), box.top.toInt()) }.size(box.width.toDp(), box.height.toDp()) },
        )
        if (!state.drawn) Canvas(Modifier.fillMaxSize()) { still.draw(this, box) }
    }
}

@Composable
private fun Screen(media: Media, state: VideoState, modifier: Modifier) {
    val context = LocalContext.current
    AndroidView({ viewContext ->
        TextureView(viewContext).apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                    val player = MediaPlayer()
                    state.player = player
                    player.setSurface(Surface(texture))
                    player.setOnPreparedListener {
                        state.duration = it.duration.toLong()
                        it.start()
                        state.playing = true
                    }
                    player.setOnCompletionListener {
                        state.playing = false
                        state.seek(0)
                    }
                    player.setOnErrorListener { _, _, _ ->
                        state.failed = true
                        state.playing = false
                        true
                    }
                    runCatching {
                        player.setDataSource(context, media.uri)
                        player.prepareAsync()
                    }.onFailure { state.failed = true }
                }

                override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
                    state.drawn = true
                }

                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                    state.release()
                    return true
                }
            }
        }
    }, modifier)
}

@Composable
fun VideoControls(media: Media, state: VideoState, modifier: Modifier = Modifier) {
    val total = maxOf(if (state.duration > 0) state.duration else media.duration, 1)
    Row(modifier.fillMaxWidth().padding(horizontal = Space.lg), Arrangement.spacedBy(Space.md), Alignment.CenterVertically) {
        val title = stringResource(if (state.playing) R.string.pause else R.string.play)
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Moss.colors.accent).clickable(onClickLabel = title, onClick = state::toggle)
                .testTag("play"),
            Alignment.Center,
        ) { Icon(if (state.playing) Icons.pause else Icons.play, title, tint = Moss.colors.onAccent) }
        if (state.failed) {
            Text(stringResource(R.string.cannot_play), color = Moss.colors.danger, style = Moss.type.bodyMedium)
        } else {
            Slider(
                state.position / total.toFloat(),
                { part -> if (state.player != null) state.seek((part * total).toLong()) },
                Modifier.weight(1f),
            )
            Text("${durationText(state.position)} / ${durationText(total)}", color = Moss.colors.muted, style = Moss.type.labelMedium)
        }
    }
}
