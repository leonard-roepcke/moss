package io.github.leonardroepcke.gallery

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import io.github.leonardroepcke.gallery.core.Library
import io.github.leonardroepcke.gallery.core.Listing
import io.github.leonardroepcke.gallery.core.Media
import io.github.leonardroepcke.gallery.core.START_DENSITY
import io.github.leonardroepcke.gallery.core.allStacks
import io.github.leonardroepcke.gallery.core.listingOf
import io.github.leonardroepcke.gallery.core.relink
import io.github.leonardroepcke.gallery.core.search
import io.github.leonardroepcke.gallery.data.Access
import io.github.leonardroepcke.gallery.data.LibraryStore
import io.github.leonardroepcke.gallery.data.MediaSource
import io.github.leonardroepcke.gallery.data.TinyStore
import io.github.leonardroepcke.gallery.data.photoAccess
import io.github.leonardroepcke.gallery.image.Pages
import io.github.leonardroepcke.gallery.image.Screens
import io.github.leonardroepcke.gallery.image.Thumbs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

sealed interface Shelf {
    data object Favourites : Shelf
    data object Hidden : Shelf
    data object Trash : Shelf
    data class Own(val id: Long) : Shelf
    data class Folder(val name: String) : Shelf
    data class Search(val text: String) : Shelf
    data class Kinds(val wanted: (Media) -> Boolean) : Shelf
}

data class Cover(val shelf: Shelf, val name: String, val count: Int, val first: Media?)

data class Overview(val favourites: Cover, val own: List<Cover>, val folders: List<Cover>, val hidden: Int, val trash: Int)

private const val WARM_CELLS = 512

@OptIn(FlowPreview::class)
class Gallery(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val source = MediaSource(context)
    private val store = LibraryStore(context)
    private val tiny = TinyStore(context.filesDir)
    private val signals = Channel<Unit>(Channel.CONFLATED)
    private val found = MutableStateFlow<List<Media>?>(null)
    private val gone = MutableStateFlow<Set<Long>>(emptySet())
    private val trash = MutableStateFlow<List<Media>>(emptyList())
    private val grouping = MutableStateFlow(settings.getBoolean("series", false))

    val pages = Pages(tiny)
    val thumbs = Thumbs(context, tiny, pages::nudge)
    val screens = Screens(context, scope)
    val library: StateFlow<Library> = store.state
    val groupsSeries: StateFlow<Boolean> = grouping
    val access = MutableStateFlow(context.photoAccess())
    val media: StateFlow<List<Media>?> = combine(found, gone) { all, hiddenNow ->
        if (hiddenNow.isEmpty()) all else all?.filter { it.id !in hiddenNow }
    }.stateIn(scope, SharingStarted.Eagerly, null)
    val main: StateFlow<Listing?> = combine(media.filterNotNull(), library, grouping) { all, own, series ->
        val shown = if (own.hidden.isEmpty()) all else all.filter { it.id !in own.hidden }
        listingOf(shown, allStacks(shown, own, series, tiny::hash), zone())
    }.conflate().map { listing -> listing.also { pages.warm(it, 0 until WARM_CELLS) } }.stateIn(scope, SharingStarted.Eagerly, null)

    val overview: StateFlow<Overview?> = combine(media.filterNotNull(), library, trash, ::overviewOf).conflate()
        .stateIn(scope, SharingStarted.Eagerly, null)

    var density: Int
        get() = settings.getInt("density", START_DENSITY)
        set(value) = settings.edit().putInt("density", value).apply()

    init {
        scope.launch(Dispatchers.IO) {
            store.open()
            tiny.open()
            source.loadCached()?.let { found.value = it }
            signals.receiveAsFlow().debounce(150).collect { reload() }
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = refresh()
        }
        context.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        context.contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        refresh()
    }

    private fun zone(): ZoneId = ZoneId.systemDefault()

    fun refresh() {
        access.value = context.photoAccess()
        signals.trySend(Unit)
    }

    private fun reload() {
        if (context.photoAccess() == Access.NONE) {
            found.value = emptyList()
            return
        }
        val latest = runCatching { source.query() }.getOrNull() ?: return
        trash.value = runCatching { source.query(trashed = true) }.getOrDefault(emptyList())
        thumbs.fill(latest)
        val changed = latest != found.value
        found.value = latest
        gone.update { ids -> ids - trash.value.map { it.id }.toSet() }
        if (!changed) return
        store.update { it.relink(latest + trash.value) }
        source.saveCached(latest)
        if (context.photoAccess() == Access.FULL) tiny.keepOnly((latest + trash.value).mapTo(HashSet()) { it.id })
    }

    fun change(edit: (Library) -> Library) = store.update(edit)

    fun groupSeries(on: Boolean) {
        settings.edit().putBoolean("series", on).apply()
        grouping.value = on
    }

    fun expectGone(ids: Set<Long>) = gone.update { it + ids }

    fun expectBack(ids: Set<Long>) = gone.update { it - ids }

    fun listing(shelf: Shelf): Flow<Listing> = combine(media.filterNotNull(), library, trash) { all, own, deleted ->
        listingOf(itemsOn(shelf, all, own, deleted), emptyList(), zone())
    }.conflate().map { listing -> listing.also { pages.warm(it, 0 until WARM_CELLS) } }.flowOn(Dispatchers.Default)

    private fun itemsOn(shelf: Shelf, all: List<Media>, own: Library, deleted: List<Media>): List<Media> = when (shelf) {
        Shelf.Favourites -> all.filter { it.id in own.favourites }
        Shelf.Hidden -> all.filter { it.id in own.hidden }
        Shelf.Trash -> deleted
        is Shelf.Own -> own.albums.firstOrNull { it.id == shelf.id }?.photos?.toSet().orEmpty().let { ids -> all.filter { it.id in ids } }
        is Shelf.Folder -> all.filter { it.folder == shelf.name && it.id !in own.hidden }
        is Shelf.Kinds -> all.filter { it.id !in own.hidden && shelf.wanted(it) }
        is Shelf.Search -> search(shelf.text, all.filter { it.id !in own.hidden }, own, LocalDate.now(), zone())
    }

    private fun overviewOf(all: List<Media>, own: Library, deleted: List<Media>): Overview {
        val present = all.associateBy { it.id }
        val favourites = all.filter { it.id in own.favourites }
        val albums = own.albums.map { album ->
            val photos = album.photos.mapNotNull(present::get)
            Cover(Shelf.Own(album.id), album.name, photos.size, photos.maxByOrNull { it.taken })
        }
        val folders = all.filter { it.id !in own.hidden }.groupBy { it.folder }
            .map { (name, items) -> Cover(Shelf.Folder(name), name, items.size, items.first()) }.sortedByDescending { it.count }
        return Overview(
            Cover(Shelf.Favourites, "", favourites.size, favourites.firstOrNull()),
            albums, folders, own.hidden.count { it in present }, deleted.size,
        )
    }

    fun trim() {
        thumbs.trim()
        pages.trim()
        screens.trim()
    }

    fun missing(): List<Media> = if (context.photoAccess() == Access.NONE) emptyList() else source.query().filterNot(tiny::has)
}
