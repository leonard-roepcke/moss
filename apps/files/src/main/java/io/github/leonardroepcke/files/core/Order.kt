package io.github.leonardroepcke.files.core

enum class SortBy { NAME, DATE, SIZE, TYPE }

data class Order(val by: SortBy = SortBy.NAME, val reversed: Boolean = false, val showHidden: Boolean = false) {
    fun choose(next: SortBy): Order = if (next == by) copy(reversed = !reversed) else copy(by = next, reversed = false)
}

fun arrange(entries: List<Entry>, order: Order): List<Entry> {
    val shown = if (order.showHidden) entries else entries.filterNot { it.hidden }
    val byName = Comparator<Entry> { left, right -> compareNames(left.name, right.name) }
    val main = when (order.by) {
        SortBy.NAME -> byName
        SortBy.DATE -> compareByDescending<Entry> { it.modified }.then(byName)
        SortBy.SIZE -> compareByDescending<Entry> { it.size }.then(byName)
        SortBy.TYPE -> compareBy<Entry> { extensionOf(it.name) }.then(byName)
    }
    val directed = if (order.reversed) main.reversed() else main
    return shown.sortedWith(compareByDescending<Entry> { it.folder }.then(directed))
}

fun compareNames(left: String, right: String): Int {
    var leftAt = 0
    var rightAt = 0
    while (leftAt < left.length && rightAt < right.length) {
        if (left[leftAt].isAsciiDigit() && right[rightAt].isAsciiDigit()) {
            val leftEnd = numberEnd(left, leftAt)
            val rightEnd = numberEnd(right, rightAt)
            val difference = compareNumbers(left, leftAt, leftEnd, right, rightAt, rightEnd)
            if (difference != 0) return difference
            leftAt = leftEnd
            rightAt = rightEnd
        } else {
            val difference = left[leftAt].lowercaseChar().compareTo(right[rightAt].lowercaseChar())
            if (difference != 0) return difference
            leftAt++
            rightAt++
        }
    }
    val rest = (left.length - leftAt) - (right.length - rightAt)
    return if (rest != 0) rest else left.compareTo(right)
}

private fun Char.isAsciiDigit() = this in '0'..'9'

private fun numberEnd(text: String, start: Int): Int {
    var end = start
    while (end < text.length && text[end].isAsciiDigit()) end++
    return end
}

private fun compareNumbers(left: String, leftFrom: Int, leftEnd: Int, right: String, rightFrom: Int, rightEnd: Int): Int {
    var leftAt = leftFrom
    var rightAt = rightFrom
    while (leftAt < leftEnd - 1 && left[leftAt] == '0') leftAt++
    while (rightAt < rightEnd - 1 && right[rightAt] == '0') rightAt++
    val lengths = (leftEnd - leftAt) - (rightEnd - rightAt)
    if (lengths != 0) return lengths
    while (leftAt < leftEnd) {
        val difference = left[leftAt].compareTo(right[rightAt])
        if (difference != 0) return difference
        leftAt++
        rightAt++
    }
    return 0
}
