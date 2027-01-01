package io.github.leonardroepcke.notes.core.sheet

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormatSymbols
import java.time.DateTimeException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

const val DATE_FORMAT = 14
const val PERCENT_FORMAT = 9
const val PERCENT_DECIMAL_FORMAT = 10

private val builtIn = mapOf(
    0 to "General", 1 to "0", 2 to "0.00", 3 to "#,##0", 4 to "#,##0.00", 9 to "0%", 10 to "0.00%", 11 to "0.00E+00", 14 to "dd/mm/yyyy",
    15 to "d-mmm-yy", 16 to "d-mmm", 17 to "mmm-yy", 18 to "h:mm AM/PM", 19 to "h:mm:ss AM/PM", 20 to "h:mm", 21 to "h:mm:ss",
    22 to "dd/mm/yyyy h:mm",
    37 to "#,##0", 38 to "#,##0", 39 to "#,##0.00", 40 to "#,##0.00", 44 to "#,##0.00", 45 to "mm:ss", 46 to "[h]:mm:ss", 47 to "mm:ss.0", 49 to "@"
)

fun builtInFormat(id: Int): String = builtIn[id] ?: "General"

private val quotedOrColor = Regex(""""[^"]*"|\\.|\[[^\]]*\]|_.|\*.""")

fun isDateFormat(format: String): Boolean {
    val section = format.substringBefore(';')
    if (Regex("\\[(h+|m+|s+)\\]", RegexOption.IGNORE_CASE).containsMatchIn(section)) return true
    return quotedOrColor.replace(section, "").any { it.lowercaseChar() in "ymdhs" } && !section.equals("General", true)
}

class NumberPrinter(private val locale: Locale, private val date1904: Boolean = false) {
    private val symbols = DecimalFormatSymbols.getInstance(locale)

    fun show(value: Value, format: String): String = when (value) {
        Value.Empty -> ""
        is Value.Text -> value.text
        is Value.Bool -> if (value.value) "TRUE" else "FALSE"
        is Value.Error -> value.code
        is Value.Number -> showNumber(value.number, format)
    }

    fun editable(value: Value, format: String): String {
        if (value !is Value.Number) return show(value, format)
        if (isDateFormat(format)) return showNumber(value.number, format)
        val percent = '%' in quotedOrColor.replace(format, "")
        val plain = numberText(if (percent) BigDecimal(value.number.toString()).movePointRight(2).toDouble() else value.number)
        return plain.replace('.', symbols.decimalSeparator) + if (percent) "%" else ""
    }

    private fun showNumber(number: Double, format: String): String {
        val sections = splitSections(format)
        val section = when {
            number < 0 && sections.size > 1 -> sections[1]
            number == 0.0 && sections.size > 2 -> sections[2]
            else -> sections[0]
        }
        val shown = if (number < 0 && sections.size > 1) -number else number
        return when {
            isDateFormat(section) -> showDate(number, section)
            section.isBlank() && sections.size > 1 -> ""
            else -> showPlain(shown, section)
        }
    }

    private fun general(number: Double): String {
        val size = abs(number)
        if (size != 0.0 && (size >= 1e15 || size < 1e-9)) return String.format(locale, "%.5E", number)
        val exact = BigDecimal(number.toString())
        val digits = (11 - (exact.precision() - exact.scale())).coerceIn(0, 10)
        val rounded = exact.setScale(minOf(digits, exact.scale().coerceAtLeast(0)), RoundingMode.HALF_UP)
        return numberText(rounded.toDouble()).replace('.', symbols.decimalSeparator)
    }

    private fun showPlain(number: Double, section: String): String {
        if (section.contains("General", true)) {
            return section.replace(Regex("General", RegexOption.IGNORE_CASE), "\u0000").let(::literal).replace(
                "\u0000",
                general(number)
            )
        }
        val bare = quotedOrColor.replace(section) { match -> "\u0001".repeat(match.value.length) }
        val places = bare.indices.filter { bare[it] in "0#?" }
        if (places.isEmpty()) return if ('@' in bare) general(number) else literal(section)
        if ('/' in bare || 'E' in bare) return if ('E' in bare) String.format(locale, "%.2E", number) else general(number)
        val pattern = bare.substring(places.first(), places.last() + 1)
        val decimals = pattern.substringAfter('.', "").count { it in "0#?" }
        val needed = pattern.substringAfter('.', "").count { it == '0' }
        val thousands = bare.substring(places.last() + 1).takeWhile { it == ',' }.length
        val shift = (if ('%' in bare) 2 else 0) - thousands * 3
        val value = BigDecimal(number.toString()).movePointRight(shift).setScale(decimals, RoundingMode.HALF_UP)
        val whole = pattern.substringBefore('.')
        val digits = digits(value.abs(), ',' in whole, needed, whole.count { it == '0' })
        val sign = if (value.signum() < 0) "-" else ""
        return sign + literal(section.substring(0, places.first())) + digits + literal(section.substring(places.last() + 1 + thousands))
    }

    private fun digits(value: BigDecimal, grouped: Boolean, neededDecimals: Int, neededWhole: Int): String {
        val plain = value.toPlainString()
        val whole = plain.substringBefore('.').trimStart('0').padStart(neededWhole, '0')
        val shown = if (grouped) whole.reversed().chunked(3).joinToString(symbols.groupingSeparator.toString()).reversed() else whole
        val decimals = plain.substringAfter('.', "").let { it.take(neededDecimals) + it.drop(neededDecimals).trimEnd('0') }
        return if (decimals.isEmpty()) shown else shown + symbols.decimalSeparator + decimals
    }

    private fun literal(text: String): String = Regex(""""([^"]*)"|\\(.)|\[\$([^\]\-]*)[^\]]*\]|\[[^\]]*\]|_(.)|\*.""").replace(text) { match ->
        val (quoted, escaped, currency, space) = match.destructured
        quoted + escaped + currency + if (space.isEmpty()) "" else " "
    }

    private fun showDate(serial: Double, section: String): String {
        val moved = serial + if (date1904) 1462 else 0
        if (moved < 0 || moved > 2958466) return general(serial)
        val elapsed = Regex("\\[(h+)\\](.*)", RegexOption.IGNORE_CASE).find(section)
        if (elapsed != null) return showElapsed(serial, elapsed.groupValues[2])
        return serialToDate(moved).format(DateTimeFormatter.ofPattern(javaPattern(section), locale))
    }

    private fun showElapsed(serial: Double, rest: String): String {
        val seconds = Math.round(serial * 86400)
        val base = "%d:%02d".format(seconds / 3600, seconds / 60 % 60)
        return if ('s' in rest.lowercase()) base + ":%02d".format(seconds % 60) else base
    }
}

private fun splitSections(format: String): List<String> {
    val sections = mutableListOf(StringBuilder())
    var quoted = false
    format.forEach { char ->
        if (char == '"') quoted = !quoted
        if (char == ';' && !quoted) sections += StringBuilder() else sections.last().append(char)
    }
    return sections.map { it.toString() }
}

private val datePart = Regex(""""[^"]*"|\\.|\[[^\]]*\]|AM/PM|A/P|y+|m+|d+|h+|s+|\.0+|.""", RegexOption.IGNORE_CASE)

private fun javaPattern(section: String): String {
    val parts = datePart.findAll(section).map { it.value }.toList()
    val halfDay = parts.any { it.equals("AM/PM", true) || it.equals("A/P", true) }
    return parts.mapIndexed { i, part ->
        val kind = part.first().lowercaseChar()
        when {
            part.equals("AM/PM", true) || part.equals("A/P", true) -> "a"
            kind in DATE_LETTERS -> javaLetters(kind, part.length, halfDay, kind == 'm' && isMinute(parts, i))
            part.startsWith("[") -> ""
            part.startsWith("\"") -> quoted(part.trim('"'))
            part.startsWith("\\") -> quoted(part.drop(1))
            part.startsWith(".0") -> "." + "S".repeat(part.length - 1)
            part.first().isLetter() || part.first() in "'#{}[]" -> quoted(part)
            else -> part
        }
    }.joinToString("")
}

private const val DATE_LETTERS = "ymdhs"

private fun isMinute(parts: List<String>, index: Int): Boolean {
    val kinds = parts.map { it.first().lowercaseChar() }
    val before = kinds.take(index).lastOrNull { it in DATE_LETTERS }
    val after = kinds.drop(index + 1).firstOrNull { it in DATE_LETTERS }
    return parts[index].length < 3 && (before == 'h' || after == 's')
}

private fun javaLetters(kind: Char, length: Int, halfDay: Boolean, minute: Boolean): String = when (kind) {
    'y' -> if (length <= 2) "yy" else "yyyy"
    'm' -> if (minute) "m".repeat(length) else "M".repeat(length.coerceAtMost(4))
    'd' -> if (length < 3) "d".repeat(length) else "E".repeat(length.coerceAtMost(4))
    'h' -> (if (halfDay) "h" else "H").repeat(length.coerceAtMost(2))
    else -> "s".repeat(length.coerceAtMost(2))
}

private fun quoted(text: String): String = if (text.isEmpty()) "" else "'" + text.replace("'", "''") + "'"

class Typed(val value: Value, val formatId: Int? = null)

fun readTyped(text: String, locale: Locale): Typed {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return Typed(Value.Empty)
    if (trimmed.startsWith("'")) return Typed(Value.Text(trimmed.drop(1)))
    if (trimmed.startsWith("0") && trimmed.length > 1 && trimmed.all(Char::isDigit)) return Typed(Value.Text(trimmed))
    readNumber(trimmed, locale)?.let { return Typed(Value.Number(it)) }
    if (trimmed.endsWith("%")) {
        val part = readNumber(trimmed.dropLast(1).trim(), locale)
        if (part !=
            null
        ) {
            return Typed(
                Value.Number(BigDecimal(part.toString()).movePointLeft(2).toDouble()),
                if (part % 1.0 == 0.0) PERCENT_FORMAT else PERCENT_DECIMAL_FORMAT
            )
        }
    }
    if (trimmed.equals("true", true) || trimmed.equals("false", true)) return Typed(Value.Bool(trimmed.equals("true", true)))
    readDate(trimmed)?.let { return Typed(Value.Number(dateToSerial(it)), DATE_FORMAT) }
    return Typed(Value.Text(text))
}

private fun readNumber(text: String, locale: Locale): Double? {
    val symbols = DecimalFormatSymbols.getInstance(locale)
    val decimal = symbols.decimalSeparator
    val group = if (decimal == ',') '.' else ','
    if (Regex("""[+-]?\d{1,3}(\$group\d{3})+(\$decimal\d+)?""").matches(text)) {
        return text.replace(group.toString(), "").replace(decimal, '.').toDouble()
    }
    if (!Regex("""[+-]?(\d+([.,]\d*)?|[.,]\d+)([eE][+-]?\d+)?""").matches(text)) return null
    return text.replace(',', '.').toDoubleOrNull()?.takeIf(Double::isFinite)
}

private fun readDate(text: String): LocalDate? {
    val local = Regex("""(\d{1,2})[./](\d{1,2})[./](\d{4}|\d{2})""").matchEntire(text)?.groupValues
    val international = Regex("""(\d{4})-(\d{1,2})-(\d{1,2})""").matchEntire(text)?.groupValues
    val (year, month, day) = when {
        local != null -> listOf(local[3].padStart(4, '0').let { if (local[3].length == 2) "20${local[3]}" else it }, local[2], local[1])
        international != null -> international.drop(1)
        else -> return null
    }.map(String::toInt)
    return try {
        LocalDate.of(year, month, day).takeIf { it.year >= 1900 }
    } catch (_: DateTimeException) {
        null
    }
}
