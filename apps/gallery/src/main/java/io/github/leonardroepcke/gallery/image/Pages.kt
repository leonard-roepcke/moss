package io.github.leonardroepcke.gallery.image

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import io.github.leonardroepcke.gallery.core.Listing
import io.github.leonardroepcke.gallery.data.TINY_SIDE
import io.github.leonardroepcke.gallery.data.TinyStore
import java.nio.ShortBuffer
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread

const val PAGE_COLUMNS = 16
private const val PAGE_SIDE = PAGE_COLUMNS * TINY_SIDE
private const val PAGES_KEPT = 20
private const val REBUILD_NANOS = 250_000_000L

class Page(val bitmap: Bitmap, val present: BooleanArray, val complete: Boolean, val tinyVersion: Int, val builtAt: Long)

private class Wish(val listing: Listing, val pages: IntRange)

class Pages(private val tiny: TinyStore) {
    private val kept = LruCache<Long, Page>(PAGES_KEPT)
    private val wish = AtomicReference<Wish?>(null)
    private val pixels = ShortArray(PAGE_SIDE * PAGE_SIDE)
    private val staging = Bitmap.createBitmap(PAGE_SIDE, PAGE_SIDE, Bitmap.Config.RGB_565)
    private val builder = thread(name = "pages", isDaemon = true, block = ::work)

    var version by mutableIntStateOf(0)
        private set

    fun page(listing: Listing, number: Int): Page? = kept[listing.pageKeys[number]]

    fun want(listing: Listing, cells: IntRange) {
        if (cells.isEmpty()) return
        wish.set(Wish(listing, listing.pageOf(cells.last)..listing.pageOf(cells.first)))
        LockSupport.unpark(builder)
    }

    fun warm(listing: Listing, cells: IntRange) {
        val last = minOf(cells.last, listing.cells.lastIndex)
        if (last < 0) return
        for (number in listing.pageOf(last)..listing.pageOf(minOf(cells.first, last))) if (page(listing, number) == null) build(listing, number)
    }

    fun nudge() = LockSupport.unpark(builder)

    fun trim() = kept.trimToSize(PAGES_KEPT / 4)

    private fun work() {
        while (true) {
            val current = wish.get()
            val number = current?.let(::nextOf)
            when {
                current == null -> LockSupport.park()
                number != null -> build(current.listing, number)
                current.pages.any { outdated(page(current.listing, it)) } -> LockSupport.parkNanos(REBUILD_NANOS)
                else -> LockSupport.park()
            }
        }
    }

    private fun nextOf(current: Wish): Int? {
        val listing = current.listing
        current.pages.firstOrNull { page(listing, it) == null }?.let { return it }
        val now = System.nanoTime()
        current.pages.firstOrNull { number ->
            val page = page(listing, number)
            page != null && outdated(page) && now - page.builtAt > REBUILD_NANOS
        }?.let { return it }
        val around = listOf(current.pages.first - 1, current.pages.last + 1, current.pages.first - 2, current.pages.last + 2)
        return around.firstOrNull { it in listing.pageKeys.indices && page(listing, it) == null }
    }

    private fun outdated(page: Page?): Boolean = page != null && !page.complete && page.tinyVersion != tiny.version.get()

    @Synchronized
    private fun build(listing: Listing, number: Int) {
        val tinyVersion = tiny.version.get()
        pixels.fill(0)
        val items = listing.itemsOf(number)
        val present = BooleanArray(items.size) { place ->
            val offset = place / PAGE_COLUMNS * TINY_SIDE * PAGE_SIDE + place % PAGE_COLUMNS * TINY_SIDE
            tiny.read(items[place], pixels, offset, PAGE_SIDE)
        }
        staging.copyPixelsFromBuffer(ShortBuffer.wrap(pixels))
        val bitmap = staging.copy(Bitmap.Config.HARDWARE, false) ?: staging.copy(Bitmap.Config.RGB_565, false)
        kept.put(listing.pageKeys[number], Page(bitmap, present, items.all(tiny::has), tinyVersion, System.nanoTime()))
        version++
    }
}
