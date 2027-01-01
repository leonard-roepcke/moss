package io.github.leonardroepcke.write.core

private const val MAX_ENTRIES = 200

data class Entry(val id: Long, val time: Long, val request: Request, val answer: Answer)

fun List<Entry>.remember(request: Request, answer: Answer, now: Long): List<Entry> {
    val kept = filterNot { it.request == request }
    val previous = kept.firstOrNull()?.takeIf { it.request.isDraftOf(request) }
    val id = maxOf(now, (maxOfOrNull { it.id } ?: 0) + 1)
    return (listOf(Entry(id, now, request, answer)) + (if (previous == null) kept else kept.drop(1))).take(MAX_ENTRIES)
}

fun List<Entry>.answerTo(request: Request): Answer? = firstOrNull { it.request == request }?.answer

private fun Request.isDraftOf(later: Request): Boolean =
    copy(text = "") == later.copy(text = "") && later.text.startsWith(text.trimEnd().trimEnd('.', '!', '?'))
