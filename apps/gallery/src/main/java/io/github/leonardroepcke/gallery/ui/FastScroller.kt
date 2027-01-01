package io.github.leonardroepcke.gallery.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.gallery.core.Listing
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import kotlinx.coroutines.delay

private val thumbHeight = 48.dp

@Composable
fun BoxScope.FastScroller(listing: Listing, state: GridState, before: Dp, after: Dp) {
    var dragged by remember { mutableStateOf(false) }
    var awake by remember { mutableStateOf(false) }
    val moving by remember(state) { derivedStateOf { state.scrolling.isScrollInProgress } }
    LaunchedEffect(moving, dragged) {
        if (moving || dragged) {
            awake = true
        } else {
            delay(1_200)
            awake = false
        }
    }
    val long by remember(state) { derivedStateOf { state.maxOffset > state.height } }
    val density = LocalDensity.current
    val start = with(density) { before.toPx() + 8.dp.toPx() }
    val room = with(density) { state.height - start - after.toPx() - thumbHeight.toPx() - 8.dp.toPx() }
    AnimatedVisibility(
        awake && long,
        Modifier.align(Alignment.TopEnd).offset { IntOffset(0, (start + room * state.offset / maxOf(state.maxOffset, 1f)).toInt()) },
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (dragged) DateBubble(listing, state)
            Box(
                Modifier.size(36.dp, thumbHeight).testTag("scroller").pointerInput(state, room) {
                    detectVerticalDragGestures({ dragged = true }, { dragged = false }, { dragged = false }) { change, amount ->
                        change.consume()
                        state.scrollTo(state.offset + amount / room * state.maxOffset)
                    }
                },
                Alignment.CenterEnd,
            ) { Box(Modifier.padding(end = Space.xs).size(6.dp, 40.dp).background(Moss.colors.lineStrong, CircleShape)) }
        }
    }
}

@Composable
private fun DateBubble(listing: Listing, state: GridState) {
    val label by remember(listing, state) {
        derivedStateOf {
            val cell = state.grid?.let { it.nearest(0f, state.offset + it.before) } ?: -1
            if (cell in listing.cells.indices) monthLabel(listing.dayOf(cell)) else ""
        }
    }
    Text(
        label,
        Modifier.padding(end = Space.sm).background(Moss.colors.surface, MaterialTheme.shapes.medium).padding(Space.md, Space.sm),
        color = Moss.colors.ink,
        style = Moss.type.titleSmall,
    )
}
