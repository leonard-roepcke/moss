package io.github.leonardroepcke.notes.core.sheet

const val MAX_COLUMNS = 16384
const val MAX_ROWS = 1048576

data class Spot(val row: Int, val column: Int)

data class Address(val sheet: Int, val spot: Spot)

data class Area(val top: Int, val left: Int, val bottom: Int, val right: Int) {
    val rows: Int get() = bottom - top + 1
    val columns: Int get() = right - left + 1

    operator fun contains(spot: Spot): Boolean = spot.row in top..bottom && spot.column in left..right
}

sealed interface Value {
    data object Empty : Value

    data class Number(val number: Double) : Value

    data class Text(val text: String) : Value

    data class Bool(val value: Boolean) : Value

    data class Error(val code: String) : Value
}

data class Cell(val value: Value, val formula: String? = null, val style: Int = 0, val stale: Boolean = false)

fun columnName(column: Int): String {
    var rest = column + 1
    return buildString {
        while (rest > 0) {
            insert(0, 'A' + (rest - 1) % 26)
            rest = (rest - 1) / 26
        }
    }
}

fun spotName(spot: Spot): String = columnName(spot.column) + (spot.row + 1)

fun columnIndex(name: String): Int = name.fold(0) { total, char -> total * 26 + (char.uppercaseChar() - 'A' + 1) } - 1

fun parseSpot(name: String): Spot? {
    val letters = name.takeWhile { it in 'A'..'Z' || it in 'a'..'z' }
    val row = name.drop(letters.length).toIntOrNull() ?: return null
    if (letters.isEmpty() || letters.length > 3 || row !in 1..MAX_ROWS) return null
    return Spot(row - 1, columnIndex(letters))
}

fun parseArea(name: String): Area? {
    val first = parseSpot(name.substringBefore(':')) ?: return null
    val last = parseSpot(name.substringAfter(':')) ?: return null
    return Area(minOf(first.row, last.row), minOf(first.column, last.column), maxOf(first.row, last.row), maxOf(first.column, last.column))
}

fun numberText(number: Double): String {
    if (number == Math.rint(number) && kotlin.math.abs(number) < 1e15) return number.toLong().toString()
    return java.math.BigDecimal(number.toString()).let {
        if (kotlin.math.abs(it.scale()) > 20) number.toString() else it.stripTrailingZeros().toPlainString()
    }
}
