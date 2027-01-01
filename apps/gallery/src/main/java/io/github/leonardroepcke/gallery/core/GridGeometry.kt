package io.github.leonardroepcke.gallery.core

data class Box(val left: Float, val top: Float, val width: Float, val height: Float) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
}

class GridGeometry(
    val counts: IntArray,
    val columns: Int,
    val width: Float,
    val gap: Float,
    val header: Float,
    val before: Float = 0f,
    after: Float = 0f,
) {
    val cell: Float = (width - gap * (columns - 1)) / columns
    val pitch: Float = cell + gap
    val firsts = IntArray(counts.size + 1)
    val tops = FloatArray(counts.size + 1)
    val size: Int get() = firsts.last()
    val height: Float

    init {
        tops[0] = before
        counts.forEachIndexed { i, count ->
            firsts[i + 1] = firsts[i] + count
            tops[i + 1] = tops[i] + header + rows(count) * pitch
        }
        height = tops.last() + after
    }

    private fun rows(count: Int): Int = (count + columns - 1) / columns

    fun sectionOf(index: Int): Int {
        val found = firsts.binarySearch(index)
        return (if (found >= 0) found else -found - 2).coerceIn(0, maxOf(counts.size - 1, 0))
    }

    fun sectionAt(top: Float): Int {
        val found = tops.binarySearch(top)
        return (if (found >= 0) found else -found - 2).coerceIn(0, maxOf(counts.size - 1, 0))
    }

    fun left(index: Int): Float = (index - firsts[sectionOf(index)]) % columns * pitch

    fun top(index: Int): Float {
        val section = sectionOf(index)
        return tops[section] + header + (index - firsts[section]) / columns * pitch
    }

    fun itemAt(left: Float, top: Float): Int {
        if (size == 0 || top < before || top >= tops.last()) return -1
        val section = sectionAt(top)
        val inside = top - tops[section] - header
        if (inside < 0) return -1
        val column = (left / pitch).toInt().coerceIn(0, columns - 1)
        val index = firsts[section] + (inside / pitch).toInt() * columns + column
        return if (index < firsts[section + 1]) index else -1
    }

    fun headerAt(top: Float): Int {
        if (size == 0 || top < before || top >= tops.last()) return -1
        val section = sectionAt(top)
        return if (top - tops[section] < header) section else -1
    }

    fun nearest(left: Float, top: Float): Int {
        if (size == 0) return -1
        val section = sectionAt(top)
        val row = ((top - tops[section] - header) / pitch).toInt().coerceIn(0, rows(counts[section]) - 1)
        val column = (left / pitch).toInt().coerceIn(0, columns - 1)
        return minOf(firsts[section] + row * columns + column, firsts[section + 1] - 1)
    }

    fun visible(top: Float, bottom: Float): IntRange {
        if (size == 0) return IntRange.EMPTY
        val first = sectionAt(top)
        val rowFrom = ((top - tops[first] - header) / pitch).toInt().coerceAtLeast(0)
        val from = minOf(firsts[first] + rowFrom * columns, firsts[first + 1])
        val last = sectionAt(bottom)
        val rowTo = ((bottom - tops[last] - header) / pitch).toInt()
        val until = if (bottom < tops[last] + header) firsts[last] else minOf(firsts[last] + (rowTo + 1) * columns, firsts[last + 1])
        return from until until
    }

    inline fun forEachCell(top: Float, bottom: Float, onHeader: (Int, Float) -> Unit, onCell: (Int, Float, Float) -> Unit) {
        if (size == 0) return
        var section = sectionAt(top)
        while (section < counts.size && tops[section] < bottom) {
            onHeader(section, tops[section])
            val start = tops[section] + header
            val rowFrom = ((top - start) / pitch).toInt().coerceAtLeast(0)
            for (index in firsts[section] + rowFrom * columns until firsts[section + 1]) {
                val place = index - firsts[section]
                val cellTop = start + place / columns * pitch
                if (cellTop >= bottom) break
                onCell(index, place % columns * pitch, cellTop)
            }
            section++
        }
    }
}
