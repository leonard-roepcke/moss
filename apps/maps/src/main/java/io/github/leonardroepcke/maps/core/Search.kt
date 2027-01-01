package io.github.leonardroepcke.maps.core

import java.text.Normalizer
import kotlin.math.log10

data class Found(val spot: Spot, val kind: String, val rank: Int)

private val umlauts = mapOf('ä' to "ae", 'ö' to "oe", 'ü' to "ue", 'ß' to "ss", 'æ' to "ae", 'ø' to "o", 'œ' to "oe")
private val marks = Regex("\\p{Mn}+")
private val gaps = Regex("[^a-z0-9]+")

fun fold(text: String): String {
    val lower = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase()
    val spelled = buildString { lower.forEach { char -> append(umlauts[char] ?: char) } }
    val plain = Normalizer.normalize(spelled, Normalizer.Form.NFKD).replace(marks, "").replace(gaps, " ").trim()
    return plain.split(' ').joinToString(" ") { if (it.endsWith("str")) it + "asse" else it }
}

fun matchExpression(query: String, whole: Boolean = false): String? {
    val tokens = fold(query).split(' ').filter(String::isNotBlank)
    if (tokens.isEmpty()) return null
    return tokens.withIndex().joinToString(" ") { (i, token) -> if (!whole && i == tokens.lastIndex) "$token*" else token }
}

fun rankFound(found: List<Found>, query: String, near: LatLon?): List<Found> {
    val wanted = fold(query)
    fun score(item: Found): Double {
        val name = fold(item.spot.name)
        val match = when {
            name == wanted -> -6.0
            wanted.startsWith("$name ") -> -4.0
            name.startsWith("$wanted ") -> -2.5
            name.startsWith(wanted) -> -2.0
            else -> 0.0
        }
        val far = near?.let { log10(1 + metersBetween(it, item.spot.point) / 100) } ?: 0.0
        return item.rank * 0.6 + match + far * 1.5
    }
    return found.distinctBy { Triple(it.spot.name, it.spot.detail, it.kind) }.map { it to score(it) }.sortedBy { it.second }.map { it.first }
}
