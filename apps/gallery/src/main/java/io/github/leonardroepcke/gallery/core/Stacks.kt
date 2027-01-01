package io.github.leonardroepcke.gallery.core

import kotlin.math.abs

private const val SERIES_MILLIS = 60_000L
private const val SIMILAR_BITS = 10

fun differenceHash(pixels: ShortArray, side: Int): Long {
    val grey = Array(8) { row -> IntArray(9) { column -> averageGrey(pixels, side, column, row) } }
    var hash = 0L
    for (row in 0 until 8) for (column in 0 until 8) {
        hash = hash shl 1 or (if (grey[row][column] > grey[row][column + 1]) 1L else 0L)
    }
    return hash
}

private fun averageGrey(pixels: ShortArray, side: Int, column: Int, row: Int): Int {
    var sum = 0
    var count = 0
    for (top in row * side / 8 until (row + 1) * side / 8) {
        for (left in column * side / 9 until (column + 1) * side / 9) {
            val pixel = pixels[top * side + left].toInt()
            sum += (pixel shr 11 and 31) * 2 * 3 + (pixel shr 5 and 63) * 6 + (pixel and 31) * 2
            count++
        }
    }
    return sum / count
}

fun similar(first: Long, second: Long): Boolean = java.lang.Long.bitCount(first xor second) <= SIMILAR_BITS

fun series(items: List<Media>, hash: (Media) -> Long?): List<List<Long>> {
    val found = ArrayList<List<Long>>()
    var current = ArrayList<Media>()
    val close = {
        if (current.size > 1) found += current.map { it.id }
        current = ArrayList()
    }
    items.forEach { item ->
        val previous = current.lastOrNull()
        val belongs = previous != null && !item.video && abs(previous.taken - item.taken) <= SERIES_MILLIS && alike(previous, item, hash)
        if (!belongs) close()
        if (!item.video) current += item
    }
    close()
    return found
}

private fun alike(first: Media, second: Media, hash: (Media) -> Long?): Boolean {
    val one = hash(first) ?: return false
    val two = hash(second) ?: return false
    return similar(one, two)
}

fun allStacks(items: List<Media>, library: Library, findSeries: Boolean, hash: (Media) -> Long?): List<List<Long>> {
    if (!findSeries) return library.stacks
    val taken = library.stacks.flatten().toSet() + library.apart
    return library.stacks + series(items.filter { it.id !in taken }, hash)
}
