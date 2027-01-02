package io.github.leonardroepcke.moss.link

import java.net.URLDecoder
import java.net.URLEncoder

private const val SCHEME = "moss://"
private const val LONGEST_LINK = 200_000
private val namePattern = Regex("[a-z][a-z0-9-]{0,39}")

data class MossLink(val app: String, val action: String, val values: Map<String, String> = emptyMap()) {
    init {
        require(namePattern.matches(app) && namePattern.matches(action)) { "Bad link target $app/$action" }
    }

    operator fun get(key: String): String? = values[key]

    fun number(key: String): Double? = values[key]?.trim()?.toDoubleOrNull()?.takeIf(Double::isFinite)

    override fun toString(): String {
        val query = values.map { (key, value) -> "${encode(key)}=${encode(value)}" }.joinToString("&")
        return "$SCHEME$app/$action" + if (query.isEmpty()) "" else "?$query"
    }
}

fun mossLink(app: String, action: String, vararg values: Pair<String, String?>): MossLink =
    MossLink(app, action, values.mapNotNull { (key, value) -> value?.let { key to it } }.toMap())

fun parseMossLink(text: String?): MossLink? {
    if (text == null || text.length > LONGEST_LINK || !text.startsWith(SCHEME, ignoreCase = true)) return null
    val address = text.drop(SCHEME.length).substringBefore('#')
    val names = address.substringBefore('?').removeSuffix("/").split('/')
    if (names.size != 2 || !names.all(namePattern::matches)) return null
    val values = parseQuery(address.substringAfter('?', "")) ?: return null
    return MossLink(names[0], names[1], values)
}

private fun parseQuery(query: String): Map<String, String>? = try {
    query.split('&').filter(String::isNotEmpty).asReversed()
        .associate { decode(it.substringBefore('=')) to decode(it.substringAfter('=', "")) }
} catch (_: IllegalArgumentException) {
    null
}

private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

private fun decode(text: String): String = URLDecoder.decode(text, "UTF-8")
