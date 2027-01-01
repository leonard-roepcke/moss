package io.github.leonardroepcke.notes.core.sheet

class UnsupportedFormula(reason: String) : Exception(reason)

sealed interface Term {
    data class Literal(val value: Value) : Term

    data class Range(val sheet: String?, val area: Area, val single: Boolean) : Term

    data class Unary(val sign: String, val inner: Term) : Term

    data class Binary(val sign: String, val left: Term, val right: Term) : Term

    data class Call(val name: String, val arguments: List<Term?>) : Term
}

enum class TokenKind { NUMBER, TEXT, REFERENCE, NAME, SIGN, SPACE, ERROR }

data class Token(val kind: TokenKind, val text: String)

private const val SHEET = """(?:'(?:[^']|'')+'|[\p{L}_][\p{L}\p{N}_.]*)!"""
private const val CELL = """\$?[A-Za-z]{1,3}\$?[0-9]{1,7}"""
private const val COLUMNS = """\$?[A-Za-z]{1,3}:\$?[A-Za-z]{1,3}"""
private const val ROWS = """\$?[0-9]{1,7}:\$?[0-9]{1,7}"""

private val patterns = listOf(
    TokenKind.SPACE to Regex("\\s+"),
    TokenKind.TEXT to Regex("""(?:["][^"]*["])+"""),
    TokenKind.ERROR to Regex("#(?:N/A|REF!|VALUE!|DIV/0!|NAME\\?|NUM!|NULL!)"),
    TokenKind.REFERENCE to Regex("""(?:$SHEET)?(?:$CELL:$CELL|$COLUMNS|$ROWS|$CELL)(?![\p{L}\p{N}_.(!])"""),
    TokenKind.NUMBER to Regex("""(?:[0-9]+\.?[0-9]*|\.[0-9]+)(?:[eE][+-]?[0-9]+)?"""),
    TokenKind.NAME to Regex("""[\p{L}_\\][\p{L}\p{N}_.]*"""),
    TokenKind.SIGN to Regex("""<=|>=|<>|[\-+*/^&=<>%(),;:\{\}!\[\]@#]""")
)

fun tokenize(formula: String): List<Token> {
    val tokens = mutableListOf<Token>()
    var at = 0
    while (at < formula.length) {
        val (kind, match) = patterns.firstNotNullOfOrNull { (kind, pattern) ->
            pattern.find(formula, at)?.takeIf { it.range.first == at }?.let { kind to it }
        }
            ?: throw UnsupportedFormula("Unknown sign ${formula[at]}")
        tokens += Token(kind, match.value)
        at = match.range.last + 1
    }
    return tokens
}

fun parseFormula(formula: String): Term = FormulaParser(tokenize(formula).filter { it.kind != TokenKind.SPACE }).parse()

private class FormulaParser(private val tokens: List<Token>) {
    private var at = 0
    private var depth = 0

    fun parse(): Term {
        val term = comparison()
        if (at < tokens.size) throw UnsupportedFormula("Unexpected ${tokens[at].text}")
        return term
    }

    private fun sign(vararg wanted: String): String? =
        tokens.getOrNull(at)?.takeIf { it.kind == TokenKind.SIGN && it.text in wanted }?.text?.also { at++ }

    private fun chain(next: () -> Term, vararg signs: String): Term {
        var left = next()
        while (true) {
            val found = sign(*signs) ?: return left
            left = Term.Binary(found, left, next())
        }
    }

    private fun comparison(): Term {
        if (++depth > 64) throw UnsupportedFormula("Too deeply nested")
        return chain(::joining, "=", "<>", "<=", ">=", "<", ">").also { depth-- }
    }

    private fun joining(): Term = chain(::sum, "&")

    private fun sum(): Term = chain(::product, "+", "-")

    private fun product(): Term = chain(::power, "*", "/")

    private fun power(): Term = chain(::prefixed, "^")

    private fun prefixed(): Term {
        val found = sign("-", "+") ?: return percent()
        return Term.Unary(found, prefixed())
    }

    private fun percent(): Term {
        var inner = primary()
        while (sign("%") != null) inner = Term.Unary("%", inner)
        return inner
    }

    private fun primary(): Term {
        val token = tokens.getOrNull(at++) ?: throw UnsupportedFormula("The formula is not finished")
        return when (token.kind) {
            TokenKind.NUMBER -> Term.Literal(Value.Number(token.text.toDouble()))
            TokenKind.TEXT -> Term.Literal(Value.Text(token.text.removeSurrounding("\"").replace("\"\"", "\"")))
            TokenKind.ERROR -> Term.Literal(Value.Error(token.text))
            TokenKind.REFERENCE -> reference(token.text)
            TokenKind.NAME -> named(token.text)
            else -> if (token.text == "(") comparison().also { close() } else throw UnsupportedFormula("Unexpected ${token.text}")
        }
    }

    private fun close() {
        if (sign(")") == null) throw UnsupportedFormula("A bracket is not closed")
    }

    private fun named(name: String): Term {
        if (sign("(") == null) {
            return when (name.uppercase()) {
                "TRUE" -> Term.Literal(Value.Bool(true))
                "FALSE" -> Term.Literal(Value.Bool(false))
                else -> throw UnsupportedFormula("Unknown name $name")
            }
        }
        val function = name.uppercase().removePrefix("_XLFN.")
        if (function !in supportedFunctions) throw UnsupportedFormula("$function is not supported")
        val arguments = mutableListOf<Term?>()
        if (sign(")") != null) return Term.Call(function, arguments)
        while (true) {
            val empty = tokens.getOrNull(at)?.text.let { it == "," || it == ")" }
            arguments += if (empty) null else comparison()
            if (sign(",") == null) break
        }
        close()
        return Term.Call(function, arguments)
    }

    private fun reference(text: String): Term {
        val sheet = text.substringBeforeLast('!', "").takeIf { it.isNotEmpty() }?.removeSurrounding("'")?.replace("''", "'")
        val name = text.substringAfterLast('!').replace("$", "")
        val first = name.substringBefore(':')
        val last = name.substringAfter(':')
        val area = when {
            first.all(Char::isDigit) -> Area(first.toInt() - 1, 0, last.toInt() - 1, MAX_COLUMNS - 1)
            last.none(Char::isDigit) -> Area(0, columnIndex(first), MAX_ROWS - 1, columnIndex(last))
            else -> parseArea(name) ?: throw UnsupportedFormula("Unknown cell $name")
        }
        return Term.Range(sheet, area, ':' !in name)
    }
}

fun references(term: Term?): List<Term.Range> = when (term) {
    is Term.Range -> listOf(term)
    is Term.Unary -> references(term.inner)
    is Term.Binary -> references(term.left) + references(term.right)
    is Term.Call -> term.arguments.flatMap(::references)
    is Term.Literal, null -> emptyList()
}

fun moveFormula(formula: String, rows: Int, columns: Int): String = tokenize(formula).joinToString("") { token ->
    if (token.kind == TokenKind.REFERENCE) moveReference(token.text, rows, columns) else token.text
}

private val referencePart = Regex("""(\$?)([A-Za-z]{1,3})(?=[\$:0-9]|$)|(\$?)([0-9]{1,7})""")

private fun moveReference(text: String, rows: Int, columns: Int): String {
    val sheet = text.substringBeforeLast('!', "")
    val moved = referencePart.replace(text.substringAfterLast('!')) { match ->
        val (columnLock, column, rowLock, row) = match.destructured
        when {
            column.isNotEmpty() -> if (columnLock.isEmpty()) columnName((columnIndex(column) + columns).mod(MAX_COLUMNS)) else match.value
            rowLock.isEmpty() -> ((row.toInt() - 1 + rows).mod(MAX_ROWS) + 1).toString()
            else -> match.value
        }
    }
    return if (sheet.isEmpty()) moved else "$sheet!$moved"
}

private val newerFunction = Regex("""(?<![\p{L}\p{N}_.])(?:STDEV\.[SP]|CONCAT|IFNA)(?=\()""", RegexOption.IGNORE_CASE)

private val germanNames = mapOf(
    "SUMME" to "SUM", "MITTELWERT" to "AVERAGE", "WENN" to "IF", "ANZAHL" to "COUNT", "ANZAHL2" to "COUNTA", "UND" to "AND", "ODER" to "OR",
    "NICHT" to "NOT", "RUNDEN" to "ROUND", "AUFRUNDEN" to "ROUNDUP", "ABRUNDEN" to "ROUNDDOWN", "WURZEL" to "SQRT", "REST" to "MOD",
    "SUMMEWENN" to "SUMIF", "SUMMEWENNS" to "SUMIFS", "ZÄHLENWENNS" to "COUNTIFS",
    "ZÄHLENWENN" to "COUNTIF", "MITTELWERTWENN" to "AVERAGEIF", "SVERWEIS" to "VLOOKUP", "WENNFEHLER" to "IFERROR",
    "HEUTE" to "TODAY", "JETZT" to "NOW", "DATUM" to "DATE", "JAHR" to "YEAR", "MONAT" to "MONTH", "TAG" to "DAY", "VERKETTEN" to "CONCATENATE",
    "LÄNGE" to "LEN", "LINKS" to "LEFT", "RECHTS" to "RIGHT", "TEIL" to "MID", "GROSS" to "UPPER", "KLEIN" to "LOWER", "VERGLEICH" to "MATCH",
    "PRODUKT" to "PRODUCT", "POTENZ" to "POWER", "GANZZAHL" to "INT", "WAHR" to "TRUE", "FALSCH" to "FALSE", "SUMMENPRODUKT" to "SUMPRODUCT"
)

fun normalizeTyped(formula: String): String {
    val parts = Regex(""""(?:[^"]|"")*"|'(?:[^']|'')*'!|[^"']+|.""").findAll(formula).map { it.value }.toList()
    val quoted = { part: String -> part.startsWith("\"") || part.startsWith("'") }
    val semicolons = parts.any { !quoted(it) && ';' in it }
    return parts.joinToString("") { part ->
        when {
            quoted(part) -> part
            semicolons -> translate(part.replace(Regex("(?<=[0-9]),(?=[0-9])"), ".").replace(';', ','))
            else -> translate(part)
        }
    }
}

fun shownFormula(formula: String): String = "=" + formula.replace("_xlfn.", "")

private fun translate(part: String): String =
    Regex("""(?<![\p{L}\p{N}_.])[\p{L}][\p{L}\p{N}]*""").replace(part) { match ->
        germanNames[match.value.uppercase()] ?: match.value
    }.replace(newerFunction) { "_xlfn." + it.value }
