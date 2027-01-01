package io.github.leonardroepcke.notes.core.sheet

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sqrt

class FormulaError(val code: String) : Exception(code)

class Grid(val area: Area, private val filled: List<Pair<Spot, Value>>, private val lookup: (Spot) -> Value) {
    val values: List<Value> get() = filled.map { it.second }
    val spots: List<Pair<Spot, Value>> get() = filled

    fun at(row: Int, column: Int): Value = lookup(Spot(area.top + row, area.left + column))
}

sealed interface Argument {
    class Single(val value: Value) : Argument

    class Many(val grid: Grid) : Argument

    data object Missing : Argument
}

private typealias Arguments = List<Argument>

val supportedFunctions: Set<String> by lazy { lazyFunctions + functions.keys }

private val lazyFunctions = setOf("IF", "IFERROR", "IFNA", "AND", "OR")

private val epoch = LocalDate.of(1899, 12, 30)

fun dateToSerial(date: LocalDate): Double = ChronoUnit.DAYS.between(epoch, date).toDouble()

fun serialToDate(serial: Double): LocalDateTime {
    val days = floor(serial)
    val seconds = Math.round((serial - days) * 86400)
    return epoch.atStartOfDay().plusDays(days.toLong()).plusSeconds(seconds)
}

fun number(value: Value): Double = when (value) {
    is Value.Number -> value.number
    is Value.Bool -> if (value.value) 1.0 else 0.0
    is Value.Text -> value.text.trim().toDoubleOrNull() ?: throw FormulaError("#VALUE!")
    is Value.Error -> throw FormulaError(value.code)
    Value.Empty -> 0.0
}

fun text(value: Value): String = when (value) {
    is Value.Number -> numberText(value.number)
    is Value.Bool -> if (value.value) "TRUE" else "FALSE"
    is Value.Text -> value.text
    is Value.Error -> throw FormulaError(value.code)
    Value.Empty -> ""
}

fun truth(value: Value): Boolean = when (value) {
    is Value.Text -> if (value.text.equals("true", true)) {
        true
    } else if (value.text.equals("false", true)) {
        false
    } else {
        throw FormulaError("#VALUE!")
    }
    else -> number(value) != 0.0
}

private fun single(argument: Argument?): Value = when (argument) {
    is Argument.Single -> argument.value
    is Argument.Many -> if (argument.grid.area.rows == 1 &&
        argument.grid.area.columns == 1
    ) {
        argument.grid.at(0, 0)
    } else {
        throw UnsupportedFormula("Array formula")
    }
    else -> Value.Empty
}

private fun Arguments.number(at: Int, otherwise: Double? = null): Double {
    val argument = getOrNull(at)
    if (argument == null || argument is Argument.Missing) return otherwise ?: if (argument == null) throw FormulaError("#VALUE!") else 0.0
    return number(single(argument))
}

private fun Arguments.text(at: Int): String = text(single(getOrNull(at)))

private fun Arguments.grid(at: Int): Grid = (getOrNull(at) as? Argument.Many)?.grid ?: throw FormulaError("#VALUE!")

private fun Arguments.numbers(): List<Double> = flatMap { argument ->
    when (argument) {
        is Argument.Single -> listOf(number(argument.value))
        is Argument.Many -> gridNumbers(argument.grid.values)
        Argument.Missing -> listOf(0.0)
    }
}

private fun gridNumbers(values: List<Value>): List<Double> = values.mapNotNull { value ->
    if (value is Value.Error) throw FormulaError(value.code)
    (value as? Value.Number)?.number
}

private fun Arguments.values(): List<Value> = flatMap { argument ->
    when (argument) {
        is Argument.Single -> listOf(argument.value)
        is Argument.Many -> argument.grid.values
        Argument.Missing -> listOf(Value.Empty)
    }
}

private fun average(numbers: List<Double>): Double = if (numbers.isEmpty()) throw FormulaError("#DIV/0!") else numbers.sum() / numbers.size

private fun median(numbers: List<Double>): Double {
    if (numbers.isEmpty()) throw FormulaError("#NUM!")
    val sorted = numbers.sorted()
    return (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
}

private fun deviation(numbers: List<Double>, divisor: Int): Double {
    if (divisor < 1) throw FormulaError("#DIV/0!")
    val middle = average(numbers)
    return sqrt(numbers.sumOf { (it - middle).pow(2) } / divisor)
}

private fun rounded(number: Double, digits: Double, mode: java.math.RoundingMode): Double {
    if (!number.isFinite()) throw FormulaError("#NUM!")
    val exact = java.math.BigDecimal(number.toString())
    return exact.setScale(digits.toInt().coerceIn(-300, 300), mode).toDouble()
}

private fun matches(rule: Value): (Value) -> Boolean {
    val typed = (rule as? Value.Text)?.text ?: return { value -> sameValue(value, rule) }
    val sign = listOf("<=", ">=", "<>", "=", "<", ">").firstOrNull(typed::startsWith).orEmpty()
    val wanted = typed.removePrefix(sign)
    val limit = wanted.toDoubleOrNull()
    if (limit !=
        null
    ) {
        return { value -> if (value is Value.Number) compareSign(sign.ifEmpty { "=" }, value.number.compareTo(limit)) else sign == "<>" }
    }
    if (sign.isNotEmpty() && sign != "=" && sign != "<>") {
        return { value -> value is Value.Text && compareSign(sign, value.text.lowercase().compareTo(wanted.lowercase())) }
    }
    val pattern =
        Regex(
            wanted.map {
                if (it == '*') {
                    ".*"
                } else if (it == '?') {
                    "."
                } else {
                    Regex.escape(it.toString())
                }
            }.joinToString(""),
            RegexOption.IGNORE_CASE
        )
    val hit = { value: Value -> if (value is Value.Empty) wanted.isEmpty() else value is Value.Text && pattern.matches(value.text) }
    return if (sign == "<>") { value -> !hit(value) } else hit
}

fun compareSign(sign: String, order: Int): Boolean = when (sign) {
    "=" -> order == 0
    "<>" -> order != 0
    "<" -> order < 0
    ">" -> order > 0
    "<=" -> order <= 0
    else -> order >= 0
}

private fun sameValue(first: Value, second: Value): Boolean = compareValues(first, second) == 0 && (first is Value.Empty) == (second is Value.Empty)

fun compareValues(first: Value, second: Value): Int {
    if (first is Value.Error) throw FormulaError(first.code)
    if (second is Value.Error) throw FormulaError(second.code)
    val left = if (first is Value.Empty) emptyLike(second) else first
    val right = if (second is Value.Empty) emptyLike(first) else second
    val rank = { value: Value ->
        if (value is Value.Number) {
            0
        } else if (value is Value.Text) {
            1
        } else {
            2
        }
    }
    return when {
        rank(left) != rank(right) -> rank(left).compareTo(rank(right))
        left is Value.Text -> left.text.lowercase().compareTo((right as Value.Text).text.lowercase())
        else -> number(left).compareTo(number(right))
    }
}

private fun emptyLike(other: Value): Value = if (other is Value.Text) {
    Value.Text("")
} else if (other is Value.Bool) {
    Value.Bool(false)
} else {
    Value.Number(0.0)
}

private fun matching(arguments: Arguments, resultAt: Int): List<Value> {
    val tested = arguments.grid(0)
    val rule = matches(single(arguments[1]))
    val results = if (arguments.size > resultAt) arguments.grid(resultAt) else tested
    if (rule(Value.Empty) && tested.area.rows > 100_000) throw UnsupportedFormula("Counts empty cells")
    val hits = if (rule(Value.Empty)) allSpots(tested) else tested.spots
    return hits.filter { rule(it.second) }.map { (spot, _) -> results.at(spot.row - tested.area.top, spot.column - tested.area.left) }
}

private fun matchingAll(arguments: Arguments, firstRule: Int): List<Pair<Int, Int>> {
    val rules = (firstRule until arguments.size - 1 step 2).map { arguments.grid(it) to matches(single(arguments[it + 1])) }
    val (first, rule) = rules.firstOrNull() ?: throw FormulaError("#VALUE!")
    if (rule(Value.Empty)) throw UnsupportedFormula("Counts empty cells")
    return first.spots.filter { rule(it.second) }.map { (spot, _) -> spot.row - first.area.top to spot.column - first.area.left }
        .filter { (row, column) -> rules.drop(1).all { (grid, test) -> test(grid.at(row, column)) } }
}

private fun sumIfs(arguments: Arguments): Double {
    val results = arguments.grid(0)
    return gridNumbers(matchingAll(arguments, 1).map { (row, column) -> results.at(row, column) }).sum()
}

private fun allSpots(grid: Grid): List<Pair<Spot, Value>> = (0 until grid.area.rows).flatMap { row ->
    (0 until grid.area.columns).map { column -> Spot(grid.area.top + row, grid.area.left + column) to grid.at(row, column) }
}

private fun find(wanted: Value, count: Int, sorted: Boolean, at: (Int) -> Value): Int {
    if (!sorted) return (0 until count).firstOrNull { sameValue(at(it), wanted) } ?: throw FormulaError("#N/A")
    val last = (0 until count).lastOrNull { i -> at(i).let { it::class == wanted::class && compareValues(it, wanted) <= 0 } }
    return last ?: throw FormulaError("#N/A")
}

private fun usedRows(grid: Grid): Int = minOf(grid.area.rows, (grid.spots.maxOfOrNull { it.first.row } ?: grid.area.top) - grid.area.top + 1)

private fun lookupVertical(arguments: Arguments): Value {
    val grid = arguments.grid(1)
    val column = arguments.number(2).toInt()
    if (column !in 1..grid.area.columns) throw FormulaError("#REF!")
    val sorted = arguments.number(3, 1.0) != 0.0
    return grid.at(find(single(arguments[0]), usedRows(grid), sorted) { grid.at(it, 0) }, column - 1)
}

private fun matchPosition(arguments: Arguments): Double {
    val grid = arguments.grid(1)
    val kind = arguments.number(2, 1.0)
    if (kind < 0) throw UnsupportedFormula("Descending match")
    val vertical = grid.area.rows > 1
    val count = if (vertical) usedRows(grid) else grid.area.columns
    return find(single(arguments[0]), count, kind > 0) { if (vertical) grid.at(it, 0) else grid.at(0, it) } + 1.0
}

private fun indexed(arguments: Arguments): Value {
    val grid = arguments.grid(0)
    val first = arguments.number(1).toInt()
    val single = arguments.size < 3 && grid.area.rows == 1
    val row = if (single) 1 else first
    val column = if (single) first else arguments.number(2, 1.0).toInt()
    if (row !in 1..grid.area.rows || column !in 1..grid.area.columns) throw FormulaError("#REF!")
    return grid.at(row - 1, column - 1)
}

private fun sumProduct(arguments: Arguments): Double {
    val grids = arguments.indices.map(arguments::grid)
    val first = grids.first()
    if (grids.any { it.area.rows != first.area.rows || it.area.columns != first.area.columns }) throw FormulaError("#VALUE!")
    return first.spots.sumOf { (spot, _) ->
        grids.fold(1.0) { total, grid ->
            total * ((grid.at(spot.row - first.area.top, spot.column - first.area.left) as? Value.Number)?.number ?: 0.0)
        }
    }
}

private fun checkedDate(year: Double, month: Double, day: Double): Double {
    val base = if (year < 1900) year + 1900 else year
    return dateToSerial(LocalDate.of(base.toInt(), 1, 1).plusMonths(month.toLong() - 1).plusDays(day.toLong() - 1))
}

private fun modulo(number: Double, divisor: Double): Double = if (divisor ==
    0.0
) {
    throw FormulaError("#DIV/0!")
} else {
    number - divisor * floor(number / divisor)
}

private fun numeric(compute: (Arguments) -> Double): (Arguments) -> Value = { arguments ->
    val result = compute(arguments)
    if (result.isFinite()) Value.Number(result) else throw FormulaError("#NUM!")
}

private fun textual(compute: (Arguments) -> String): (Arguments) -> Value = { Value.Text(compute(it)) }

private fun positiveLength(length: Double): Int = if (length < 0) throw FormulaError("#VALUE!") else length.toInt()

private val statistics: Map<String, (Arguments) -> Value> = mapOf(
    "SUM" to numeric { it.numbers().sum() },
    "AVERAGE" to numeric { average(it.numbers()) },
    "MIN" to numeric { it.numbers().minOrNull() ?: 0.0 },
    "MAX" to numeric { it.numbers().maxOrNull() ?: 0.0 },
    "PRODUCT" to numeric { it.numbers().fold(1.0, Double::times) },
    "MEDIAN" to numeric { median(it.numbers()) },
    "STDEV" to numeric { arguments -> arguments.numbers().let { deviation(it, it.size - 1) } },
    "STDEV.S" to numeric { arguments -> arguments.numbers().let { deviation(it, it.size - 1) } },
    "STDEV.P" to numeric { arguments -> arguments.numbers().let { deviation(it, it.size) } },
    "COUNT" to numeric { arguments -> arguments.values().count { it is Value.Number }.toDouble() },
    "COUNTA" to numeric { arguments -> arguments.values().count { it !is Value.Empty }.toDouble() },
    "SUMIF" to numeric { gridNumbers(matching(it, 2)).sum() },
    "AVERAGEIF" to numeric { average(gridNumbers(matching(it, 2))) },
    "COUNTIF" to numeric { matching(it, 0).size.toDouble() },
    "SUMIFS" to numeric(::sumIfs),
    "COUNTIFS" to numeric { matchingAll(it, 0).size.toDouble() },
    "SUMPRODUCT" to numeric(::sumProduct)
)

private val mathematics: Map<String, (Arguments) -> Value> = mapOf(
    "ABS" to numeric { abs(it.number(0)) },
    "SQRT" to numeric { sqrt(it.number(0)) },
    "POWER" to numeric { it.number(0).pow(it.number(1)) },
    "PI" to numeric { Math.PI },
    "EXP" to numeric { kotlin.math.exp(it.number(0)) },
    "LN" to numeric { kotlin.math.ln(it.number(0)) },
    "LOG10" to numeric { kotlin.math.log10(it.number(0)) },
    "INT" to numeric { floor(it.number(0)) },
    "MOD" to numeric { modulo(it.number(0), it.number(1)) },
    "ROUND" to numeric { rounded(it.number(0), it.number(1, 0.0), java.math.RoundingMode.HALF_UP) },
    "ROUNDUP" to numeric { rounded(it.number(0), it.number(1, 0.0), java.math.RoundingMode.UP) },
    "ROUNDDOWN" to numeric { rounded(it.number(0), it.number(1, 0.0), java.math.RoundingMode.DOWN) },
    "CEILING" to numeric { arguments -> arguments.number(1, 1.0).let { step -> if (step == 0.0) 0.0 else ceil(arguments.number(0) / step) * step } },
    "FLOOR" to numeric { arguments -> arguments.number(1, 1.0).let { step -> if (step == 0.0) 0.0 else floor(arguments.number(0) / step) * step } }
)

private val texts: Map<String, (Arguments) -> Value> = mapOf(
    "CONCATENATE" to textual { arguments -> arguments.indices.joinToString("") { arguments.text(it) } },
    "CONCAT" to textual { arguments -> arguments.values().joinToString("", transform = ::text) },
    "LEN" to numeric { it.text(0).length.toDouble() },
    "LEFT" to textual { it.text(0).take(positiveLength(it.number(1, 1.0))) },
    "RIGHT" to textual { it.text(0).takeLast(positiveLength(it.number(1, 1.0))) },
    "MID" to textual { it.text(0).drop(positiveLength(it.number(1) - 1)).take(positiveLength(it.number(2))) },
    "UPPER" to textual { it.text(0).uppercase() },
    "LOWER" to textual { it.text(0).lowercase() },
    "TRIM" to textual { it.text(0).trim().replace(Regex(" +"), " ") }
)

private val others: Map<String, (Arguments) -> Value> = mapOf(
    "NOT" to { arguments -> Value.Bool(!truth(single(arguments.firstOrNull()))) },
    "ISBLANK" to { arguments -> Value.Bool(single(arguments.firstOrNull()) is Value.Empty) },
    "ISNUMBER" to { arguments -> Value.Bool(single(arguments.firstOrNull()) is Value.Number) },
    "ISTEXT" to { arguments -> Value.Bool(single(arguments.firstOrNull()) is Value.Text) },
    "VLOOKUP" to ::lookupVertical,
    "INDEX" to ::indexed,
    "MATCH" to numeric(::matchPosition),
    "DATE" to numeric { checkedDate(it.number(0), it.number(1), it.number(2)) },
    "YEAR" to numeric { serialToDate(it.number(0)).year.toDouble() },
    "MONTH" to numeric { serialToDate(it.number(0)).monthValue.toDouble() },
    "DAY" to numeric { serialToDate(it.number(0)).dayOfMonth.toDouble() },
    "TODAY" to numeric { dateToSerial(LocalDate.now()) },
    "NOW" to numeric { LocalDateTime.now().let { dateToSerial(it.toLocalDate()) + it.toLocalTime().toSecondOfDay() / 86400.0 } }
)

private val functions = statistics + mathematics + texts + others

fun evaluate(term: Term, resolve: (Term.Range) -> Grid): Value = try {
    scalar(Evaluator(resolve).argument(term))
} catch (error: FormulaError) {
    Value.Error(error.code)
}

private fun scalar(argument: Argument): Value = single(argument).let { if (it is Value.Empty) Value.Number(0.0) else it }

private class Evaluator(private val resolve: (Term.Range) -> Grid) {
    fun argument(term: Term?): Argument = when (term) {
        null -> Argument.Missing
        is Term.Literal -> Argument.Single(term.value)
        is Term.Range -> Argument.Many(resolve(term))
        is Term.Unary -> Argument.Single(unary(term))
        is Term.Binary -> Argument.Single(binary(term))
        is Term.Call -> Argument.Single(call(term))
    }

    private fun value(term: Term?): Value = single(argument(term))

    private fun unary(term: Term.Unary): Value {
        val inner = number(value(term.inner))
        return Value.Number(
            if (term.sign == "-") {
                -inner
            } else if (term.sign == "%") {
                inner / 100
            } else {
                inner
            }
        )
    }

    private fun binary(term: Term.Binary): Value {
        val left = value(term.left)
        val right = value(term.right)
        val result = when (term.sign) {
            "&" -> return Value.Text(text(left) + text(right))
            "+" -> number(left) + number(right)
            "-" -> number(left) - number(right)
            "*" -> number(left) * number(right)
            "/" -> number(left) / number(right).also { if (it == 0.0) throw FormulaError("#DIV/0!") }
            "^" -> number(left).pow(number(right))
            else -> return Value.Bool(compareSign(term.sign, compareValues(left, right)))
        }
        return if (result.isFinite()) Value.Number(result) else throw FormulaError("#NUM!")
    }

    private fun call(term: Term.Call): Value = when (term.name) {
        "IF" -> choose(term)
        "IFERROR" -> guarded(term) { true }
        "IFNA" -> guarded(term) { it == "#N/A" }
        "AND" -> Value.Bool(truths(term).all { it })
        "OR" -> Value.Bool(truths(term).any { it })
        else -> functions.getValue(term.name)(term.arguments.map(::argument))
    }

    private fun choose(term: Term.Call): Value {
        if (truth(value(term.arguments.firstOrNull()))) return value(term.arguments.getOrNull(1))
        return if (term.arguments.size > 2) value(term.arguments[2]) else Value.Bool(false)
    }

    private fun guarded(term: Term.Call, catches: (String) -> Boolean): Value {
        val code = try {
            val found = value(term.arguments.firstOrNull())
            if (found !is Value.Error) return found
            found.code
        } catch (error: FormulaError) {
            error.code
        }
        return if (catches(code)) value(term.arguments.getOrNull(1)) else throw FormulaError(code)
    }

    private fun truths(term: Term.Call): List<Boolean> = listOf(term).flatMap { it.arguments }.map(::argument).let { arguments ->
        arguments.flatMap { argument ->
            if (argument is Argument.Many) {
                argument.grid.values.filter { it is Value.Number || it is Value.Bool || it is Value.Error }.map(::truth)
            } else {
                listOf(truth(single(argument)))
            }
        }
    }
}
