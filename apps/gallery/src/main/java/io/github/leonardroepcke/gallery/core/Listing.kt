package io.github.leonardroepcke.gallery.core

import java.time.ZoneId

const val PAGE_ITEMS = 256

class Listing(val cells: List<Media>, val stackSizes: IntArray, val flat: List<Media>, private val firstFlat: IntArray, zone: ZoneId) {
    private val sections: Map<Grouping, Sections>
    private val days = daysOf(cells, zone)
    val pageKeys: LongArray

    init {
        sections = Grouping.entries.associateWith { sectionsOf(days, it) }
        pageKeys = LongArray((cells.size + PAGE_ITEMS - 1) / PAGE_ITEMS)
        cells.indices.reversed().forEach { i ->
            val page = pageOf(i)
            pageKeys[page] = pageKeys[page] * 1_000_003 + cells[i].id * 31 + cells[i].stamp
        }
    }

    fun dayOf(cell: Int): Long = days[cell]

    fun sections(grouping: Grouping): Sections = sections.getValue(grouping)

    fun pageOf(index: Int): Int = (cells.size - 1 - index) / PAGE_ITEMS

    fun placeOf(index: Int): Int = (cells.size - 1 - index) % PAGE_ITEMS

    fun itemsOf(page: Int): List<Media> {
        val until = cells.size - page * PAGE_ITEMS
        return cells.subList(maxOf(until - PAGE_ITEMS, 0), until).asReversed()
    }

    fun flatIndex(cell: Int): Int = firstFlat[cell]

    fun cellOf(flatIndex: Int): Int {
        val found = firstFlat.binarySearch(flatIndex)
        return if (found >= 0) found else -found - 2
    }

    fun stackOf(media: Media): List<Media> {
        val place = flat.indexOfFirst { it.id == media.id }
        return if (place < 0) emptyList() else membersOf(cellOf(place))
    }

    fun membersOf(cell: Int): List<Media> = flat.subList(firstFlat[cell], firstFlat[cell] + stackSizes[cell])
}

fun listingOf(items: List<Media>, stacks: List<List<Long>>, zone: ZoneId): Listing {
    if (stacks.isEmpty()) return Listing(items, IntArray(items.size) { 1 }, items, IntArray(items.size) { it }, zone)
    val present = items.associateBy { it.id }
    val groups = stacks.map { stack -> stack.mapNotNull(present::get) }.filter { it.size > 1 }
    val byCover = groups.associateBy { it.first().id }
    val inner = groups.flatMap { it.drop(1) }.mapTo(HashSet()) { it.id }
    val cells = items.filter { it.id !in inner }
    val members = cells.map { byCover[it.id] ?: listOf(it) }
    val sizes = IntArray(cells.size) { members[it].size }
    val firsts = IntArray(cells.size)
    for (i in 1 until cells.size) firsts[i] = firsts[i - 1] + sizes[i - 1]
    return Listing(cells, sizes, members.flatten(), firsts, zone)
}
