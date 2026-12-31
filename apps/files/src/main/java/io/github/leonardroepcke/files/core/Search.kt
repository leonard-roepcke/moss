package io.github.leonardroepcke.files.core

import java.text.Normalizer
import java.util.PriorityQueue

private val marks = Regex("\\p{M}+")
private val spaces = Regex("\\s+")
private const val CHECK_EVERY = 1024

fun fold(text: String): String {
    val lower = text.lowercase()
    if (lower.all { it.code < 128 }) return lower
    return Normalizer.normalize(lower, Normalizer.Form.NFD).replace(marks, "").replace("ß", "ss")
}

private class Found(val item: Item, val rank: Int)

private val bestFirst = compareBy<Found> { it.rank }.thenByDescending { it.item.entry.modified }.thenBy { it.item.path }

class SearchTable(folders: Map<String, Folder>) {
    private val items: List<Item> = folders.flatMap { (path, folder) -> folder.entries.map { Item(path, it) } }
    private val names: List<String> = items.map { fold(it.entry.name) }

    fun search(query: String, under: String?, showHidden: Boolean, limit: Int = 300, stillWanted: () -> Boolean = { true }): List<Item> {
        val words = fold(query.trim()).split(spaces).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val best = PriorityQueue(bestFirst.reversed())
        for (i in items.indices) {
            if (i % CHECK_EVERY == 0 && !stillWanted()) return emptyList()
            val rank = rankOf(names[i], words) ?: continue
            if (!isShown(items[i], under, showHidden)) continue
            best.add(Found(items[i], rank))
            if (best.size > limit) best.poll()
        }
        return best.sortedWith(bestFirst).map { it.item }
    }

    fun recent(limit: Int): List<Item> {
        val newest = PriorityQueue(compareBy<Item> { it.entry.modified })
        items.forEach { item ->
            val older = newest.size >= limit && item.entry.modified <= newest.peek()!!.entry.modified
            if (!item.entry.folder && !older && isShown(item, null, showHidden = false)) {
                newest.add(item)
                if (newest.size > limit) newest.poll()
            }
        }
        return newest.sortedWith(compareByDescending<Item> { it.entry.modified }.thenBy { it.path })
    }

    private fun isShown(item: Item, under: String?, showHidden: Boolean): Boolean =
        (under == null || isInside(item.parent, under)) && (showHidden || (!item.entry.hidden && !item.parent.contains("/.")))
}

private fun rankOf(name: String, words: List<String>): Int? {
    if (words.any { it !in name }) return null
    val first = words.first()
    return when {
        name == first || stemOf(name) == first -> 0
        name.startsWith(first) -> 1
        name[name.indexOf(first) - 1].isLetterOrDigit() -> 3
        else -> 2
    }
}
