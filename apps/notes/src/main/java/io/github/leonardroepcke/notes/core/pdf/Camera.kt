package io.github.leonardroepcke.notes.core.pdf

const val MAX_ZOOM = 6f

data class PageSlot(val top: Float, val height: Float)

data class PageLayout(val slots: List<PageSlot>, val pageWidth: Float, val margin: Float, val height: Float) {
    companion object {
        fun of(aspects: List<Float>, viewWidth: Float, margin: Float): PageLayout {
            val pageWidth = (viewWidth - margin * 2).coerceAtLeast(1f)
            var top = margin
            val slots = aspects.map { aspect -> PageSlot(top, pageWidth * aspect).also { top += it.height + margin } }
            return PageLayout(slots, pageWidth, margin, top)
        }
    }

    fun visible(from: Float, until: Float): IntRange {
        if (slots.isEmpty()) return IntRange.EMPTY
        val first = slots.binarySearch {
            if (it.top + it.height < from) {
                -1
            } else if (it.top > from) {
                1
            } else {
                0
            }
        }.let { if (it < 0) -it - 1 else it }
        val last = slots.binarySearch { if (it.top > until) 1 else -1 }.let { -it - 2 }
        return first.coerceIn(slots.indices)..last.coerceIn(slots.indices)
    }
}

data class Camera(val left: Float = 0f, val top: Float = 0f, val zoom: Float = 1f) {
    fun clamped(layout: PageLayout, width: Float, height: Float, bottomInset: Float = 0f): Camera {
        val maxX = (width * zoom - width).coerceAtLeast(0f)
        val maxY = (layout.height * zoom - height + bottomInset).coerceAtLeast(0f)
        return Camera(left.coerceIn(0f, maxX), top.coerceIn(0f, maxY), zoom)
    }

    fun moved(dx: Float, dy: Float): Camera = copy(left = left - dx, top = top - dy)

    fun zoomed(factor: Float, focusX: Float, focusY: Float): Camera {
        val next = (zoom * factor).coerceIn(1f, MAX_ZOOM)
        val scale = next / zoom
        return Camera((left + focusX) * scale - focusX, (top + focusY) * scale - focusY, next)
    }
}
