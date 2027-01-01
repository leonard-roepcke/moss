package io.github.leonardroepcke.notes.core

data class TextChange(val start: Int, val end: Int, val insert: String)

fun changeBetween(old: String, new: String, cursor: Int): TextChange? {
    if (old == new) return null
    val shorter = minOf(old.length, new.length)
    val afterCursor = (new.length - cursor.coerceIn(0, new.length)).coerceAtMost(shorter)
    val untouched = old.regionMatches(old.length - afterCursor, new, new.length - afterCursor, afterCursor)
    val tail = if (untouched) afterCursor else old.commonSuffixWith(new).length
    val head = old.commonPrefixWith(new).length.coerceAtMost(shorter - tail)
    return TextChange(head, old.length - tail, new.substring(head, new.length - tail))
}
