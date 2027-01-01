package io.github.leonardroepcke.write.core

import org.json.JSONException
import org.json.JSONObject

private const val MAX_NOTES = 20
private const val MAX_WHY = 160
private const val MAX_ALTERNATIVE = 100
private const val MIN_WORDS_TO_JUDGE = 6
private const val MIN_CHARS_TO_JUDGE = 40
private const val MIN_SHARED = 0.2

private val wordPattern = Regex("""[\p{L}\p{N}]+""")

fun visibleText(raw: String, nonce: String): String {
    val mark = marker(nonce)
    val end = raw.indexOf(mark)
    if (end >= 0) return raw.substring(0, end).trim()
    val held = (mark.length - 1 downTo 1).firstOrNull { raw.endsWith(mark.take(it)) } ?: 0
    return raw.dropLast(held).trim()
}

fun parseAnswer(raw: String, request: Request, nonce: String): Answer? {
    val text = visibleText(raw, nonce).withoutWrapping(request.text, nonce)
    if (text.isBlank()) return null
    val notes = raw.substringAfter(marker(nonce), "").lineSequence().mapNotNull(::parseNote).take(MAX_NOTES).toList()
    return Answer(withOuterSpace(request.text, text), notes, isDoubtful(request, text))
}

fun isDoubtful(request: Request, answer: String): Boolean {
    val before = request.text.trim()
    val ratio = answer.length.toDouble() / before.length.coerceAtLeast(1)
    val expected = if (request.mode == Mode.IMPROVE) 0.3..2.5 else 0.25..4.0
    if (before.length >= MIN_CHARS_TO_JUDGE && ratio !in expected) return true
    val from = detectLanguage(before)
    val into = detectLanguage(answer)
    if (from != null && into != null) {
        if (request.mode == Mode.IMPROVE && from != into) return true
        if (request.mode == Mode.TRANSLATE && request.target == Target.AUTO && from == into) return true
    }
    return request.mode == Mode.IMPROVE && sharesTooLittle(before, answer)
}

private fun sharesTooLittle(before: String, after: String): Boolean {
    val old = words(before)
    val new = words(after)
    val smaller = minOf(old.size, new.size)
    return old.size >= MIN_WORDS_TO_JUDGE && (smaller == 0 || old.intersect(new).size < smaller * MIN_SHARED)
}

private fun words(text: String): Set<String> = wordPattern.findAll(text.lowercase()).map { it.value }.toSet()

private fun String.withoutWrapping(source: String, nonce: String): String {
    val plain = removePrefix("<text-$nonce>").removeSuffix("</text-$nonce>").trim()
    val fenced = plain.startsWith("```") && plain.endsWith("```") && plain.contains('\n') && !source.trimStart().startsWith("```")
    return if (fenced) plain.substringAfter('\n').removeSuffix("```").trim() else plain
}

private fun withOuterSpace(source: String, text: String): String =
    source.takeWhile { it.isWhitespace() } + text + source.takeLastWhile { it.isWhitespace() }

private fun parseNote(line: String): Note? {
    val body = line.trim().trimStart('[').trimEnd(',', ']').let { if (it.startsWith("{") && !it.endsWith("}")) "$it]}" else it }
    if (!body.startsWith("{")) return null
    return try {
        val json = JSONObject(body)
        val note = Note(json.optString("from").trim(), json.optString("to").trim(), json.optString("why").trim().take(MAX_WHY), json.alternatives())
        note.takeIf { it.from != it.to }
    } catch (_: JSONException) {
        null
    }
}

private fun JSONObject.alternatives(): List<String> {
    val list = optJSONArray("alternatives") ?: return emptyList()
    val used = setOf("", optString("to").trim(), optString("from").trim())
    return List(list.length()) { list.optString(it).trim() }.filter { it !in used && it.length <= MAX_ALTERNATIVE }.distinct().take(3)
}
