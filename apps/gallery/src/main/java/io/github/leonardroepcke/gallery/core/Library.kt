package io.github.leonardroepcke.gallery.core

data class Album(val id: Long, val name: String, val photos: List<Long>)

data class Library(
    val keys: Map<Long, PhotoKey> = emptyMap(),
    val albums: List<Album> = emptyList(),
    val favourites: Set<Long> = emptySet(),
    val hidden: Set<Long> = emptySet(),
    val stacks: List<List<Long>> = emptyList(),
    val apart: Set<Long> = emptySet(),
)

private fun Library.used(): Set<Long> = buildSet {
    albums.forEach { addAll(it.photos) }
    addAll(favourites)
    addAll(hidden)
    stacks.forEach { addAll(it) }
    addAll(apart)
}

private fun Library.tidy(): Library {
    val used = used()
    return copy(keys = keys.filterKeys { it in used })
}

private fun Library.knowing(media: Collection<Media>): Library = copy(keys = keys + media.associate { it.id to it.key() })

private fun Collection<Media>.ids(): Set<Long> = mapTo(LinkedHashSet()) { it.id }

fun Library.favourite(media: Collection<Media>, on: Boolean): Library =
    knowing(media).copy(favourites = if (on) favourites + media.ids() else favourites - media.ids()).tidy()

fun Library.hide(media: Collection<Media>, on: Boolean): Library =
    knowing(media).copy(hidden = if (on) hidden + media.ids() else hidden - media.ids()).tidy()

fun Library.createAlbum(name: String, media: Collection<Media>): Library {
    val album = Album((albums.maxOfOrNull { it.id } ?: 0) + 1, name.trim(), media.ids().toList())
    return knowing(media).copy(albums = albums + album).tidy()
}

fun Library.renameAlbum(id: Long, name: String): Library = changeAlbum(id) { it.copy(name = name.trim()) }

fun Library.deleteAlbum(id: Long): Library = copy(albums = albums.filter { it.id != id }).tidy()

fun Library.addTo(albumId: Long, media: Collection<Media>): Library =
    knowing(media).changeAlbum(albumId) { it.copy(photos = (it.photos + media.ids()).distinct()) }.tidy()

fun Library.removeFrom(albumId: Long, media: Collection<Media>): Library {
    val ids = media.ids()
    return changeAlbum(albumId) { it.copy(photos = it.photos - ids) }.tidy()
}

private fun Library.changeAlbum(id: Long, change: (Album) -> Album): Library =
    copy(albums = albums.map { if (it.id == id) change(it) else it })

fun Library.stack(media: Collection<Media>): Library {
    val ids = media.ids()
    if (ids.size < 2) return this
    val rest = stacks.map { it - ids }.filter { it.size > 1 }
    return knowing(media).copy(stacks = rest + listOf(ids.toList()), apart = apart - ids).tidy()
}

fun Library.unstack(media: Collection<Media>): Library {
    val ids = media.ids()
    return knowing(media).copy(stacks = stacks.filter { stack -> stack.none { it in ids } }, apart = apart + ids).tidy()
}

fun Library.cover(members: List<Media>, cover: Media): Library = stack(listOf(cover) + members.filter { it.id != cover.id })

private fun Library.renumber(moved: Map<Long, Long>): Library {
    if (moved.isEmpty()) return this
    val now = { id: Long -> moved[id] ?: id }
    return Library(
        keys.values.associate { key -> now(key.id).let { it to key.copy(id = it) } },
        albums.map { album -> album.copy(photos = album.photos.map(now).distinct()) },
        favourites.mapTo(LinkedHashSet(), now),
        hidden.mapTo(LinkedHashSet(), now),
        stacks.map { stack -> stack.map(now).distinct() }.filter { it.size > 1 },
        apart.mapTo(LinkedHashSet(), now),
    )
}

private fun PhotoKey.couldBe(media: Media): Boolean = name == media.name || size == media.size || taken == media.taken

private class Finder(media: List<Media>) {
    private val bySizeAndTime = media.groupBy { it.size to it.taken }
    private val byNameAndSize = media.groupBy { it.name to it.size }
    private val byNameAndTime = media.groupBy { it.name to it.taken }

    fun find(key: PhotoKey, claimed: Set<Long>): Media? {
        val candidates = bySizeAndTime[key.size to key.taken].orEmpty().sortedByDescending { it.name == key.name } +
            byNameAndSize[key.name to key.size].orEmpty() + byNameAndTime[key.name to key.taken].orEmpty()
        return candidates.firstOrNull { it.id !in claimed }
    }
}

fun Library.relink(media: List<Media>, foreign: Boolean = false): Library {
    if (keys.isEmpty()) return this
    val byId = media.associateBy { it.id }
    val trusted = { key: PhotoKey -> !foreign && byId[key.id]?.let(key::couldBe) == true }
    val lost = keys.values.filterNot(trusted)
    val refreshed = keys.mapValues { (id, key) -> if (trusted(key)) byId.getValue(id).key() else key }
    if (lost.isEmpty()) return if (refreshed == keys) this else copy(keys = refreshed)
    val finder = Finder(media)
    val claimed = keys.values.filter(trusted).mapTo(HashSet()) { it.id }
    val moved = HashMap<Long, Long>()
    var free = minOf(keys.keys.min(), 0L) - 1
    lost.forEach { key ->
        val match = finder.find(key, claimed)
        if (match != null) claimed += match.id
        val clash = foreign || key.id in byId
        when {
            match != null -> moved[key.id] = match.id
            clash -> moved[key.id] = free--
        }
    }
    val linked = copy(keys = refreshed).renumber(moved.filter { (from, to) -> from != to })
    return linked.copy(keys = linked.keys.mapValues { (id, key) -> if (id in claimed) byId.getValue(id).key() else key })
}

fun Library.merge(other: Library): Library {
    val shift = minOf(keys.keys.minOrNull() ?: 0L, 0L)
    val added = other.renumber(other.keys.keys.filter { it < 0 && shift < 0 }.associateWith { it + shift })
    val names = albums.associateBy { it.name }
    val grown = albums.map { album ->
        val twin = added.albums.firstOrNull { it.name == album.name } ?: return@map album
        album.copy(photos = (album.photos + twin.photos).distinct())
    }
    val highest = albums.maxOfOrNull { it.id } ?: 0
    val fresh = added.albums.filter { it.name !in names }.mapIndexed { i, album -> album.copy(id = highest + 1 + i) }
    val stacked = stacks.flatten().toSet()
    return Library(
        added.keys + keys,
        grown + fresh,
        favourites + added.favourites,
        hidden + added.hidden,
        stacks + added.stacks.filter { stack -> stack.none { it in stacked } },
        apart + added.apart,
    )
}
