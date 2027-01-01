package io.github.leonardroepcke.gallery.core

fun toggle(selected: Set<Long>, id: Long): Set<Long> = if (id in selected) selected - id else selected + id

fun toggleAll(selected: Set<Long>, ids: Collection<Long>): Set<Long> = if (selected.containsAll(ids)) selected - ids.toSet() else selected + ids

fun selectRange(before: Set<Long>, cells: List<Media>, from: Int, to: Int): Set<Long> {
    val range = cells.subList(minOf(from, to), maxOf(from, to) + 1)
    return HashSet<Long>(before.size + range.size).apply {
        addAll(before)
        range.forEach { add(it.id) }
    }
}

fun Listing.selectedMedia(selected: Set<Long>): List<Media> =
    if (selected.isEmpty()) emptyList() else cells.indices.filter { cells[it].id in selected }.flatMap(::membersOf)
