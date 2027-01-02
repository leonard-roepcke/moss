package io.github.leonardroepcke.gallery.core

import kotlin.math.abs
import kotlin.math.hypot

enum class Mode { UNDECIDED, ZOOM, PULL, SWIPE }

data class Travel(val fingers: Int, val sideways: Float, val down: Float)

fun nextMode(mode: Mode, travel: Travel, zoom: Zoom, fitted: Box, width: Float, slop: Float): Mode {
    if (travel.fingers >= 2 && mode != Mode.PULL && mode != Mode.SWIPE) return Mode.ZOOM
    if (mode != Mode.UNDECIDED || hypot(travel.sideways, travel.down) < slop) return mode
    val sideways = abs(travel.sideways) > abs(travel.down)
    if (zoom.scale <= 1.01f) return if (sideways) Mode.SWIPE else Mode.PULL
    val room = maxOf((fitted.width * zoom.scale - width) / 2, 0f)
    val atEdge = if (travel.sideways > 0) zoom.panX >= room - 1 else zoom.panX <= 1 - room
    return if (sideways && atEdge) Mode.SWIPE else Mode.ZOOM
}
