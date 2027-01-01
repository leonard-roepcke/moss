package io.github.leonardroepcke.gallery.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Process
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import io.github.leonardroepcke.gallery.core.Media
import io.github.leonardroepcke.gallery.data.TINY_SIDE
import io.github.leonardroepcke.gallery.data.TinyStore
import io.github.leonardroepcke.gallery.data.uri
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

private const val WORKERS = 4
private const val SHARP_BYTES = 72 * 1024 * 1024
private val source = Size(512, 512)

data class SharpKey(val id: Long, val stamp: Long, val side: Int)

class Aim(val side: Int, val wanted: List<Media>, val moving: Boolean)

private class Job(val media: Media, val side: Int, val background: Boolean)

fun sharpSide(cell: Float): Int = when {
    cell <= 96f -> 0
    cell <= 150f -> 128
    cell <= 280f -> 256
    else -> 384
}

class Thumbs(private val context: Context, val tiny: TinyStore, private val onTiny: () -> Unit) {
    private val sharp = object : LruCache<SharpKey, Bitmap>(SHARP_BYTES) {
        override fun sizeOf(key: SharpKey, value: Bitmap): Int = key.side * key.side * 4
    }
    private val lock = Object()
    private var aim = Aim(0, emptyList(), false)
    private var cursor = 0
    private var backlog: List<Media> = emptyList()
    private var backlogCursor = 0
    private var backlogRunning = 0
    private val busy = HashSet<Long>()
    private val failed = HashSet<Long>()
    private val arrivals = AtomicInteger()

    var version by mutableIntStateOf(0)
        private set

    init {
        repeat(WORKERS) { i -> thread(name = "thumbs-$i", isDaemon = true, block = ::work) }
    }

    fun sharp(media: Media, side: Int): Bitmap? = sharp[SharpKey(media.id, media.stamp, side)]

    fun anySharp(media: Media): Bitmap? = listOf(384, 256, 128).firstNotNullOfOrNull { sharp(media, it) }

    fun aim(next: Aim) = synchronized(lock) {
        aim = next
        cursor = 0
        lock.notifyAll()
    }

    fun fill(media: List<Media>) = synchronized(lock) {
        backlog = media
        backlogCursor = 0
        lock.notifyAll()
    }

    fun trim() = sharp.trimToSize(SHARP_BYTES / 4)

    fun make(media: Media, side: Int, scratch: Scratch = Scratch()): Boolean {
        val loaded = runCatching { context.contentResolver.loadThumbnail(media.uri, source, null) }.getOrNull() ?: return false
        if (!tiny.has(media)) {
            tiny.put(media, scratch.square(loaded, TINY_SIDE, Bitmap.Config.RGB_565))
            onTiny()
        }
        if (side > 0) {
            val still = scratch.square(loaded, side, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.HARDWARE, false)
            if (still != null) sharp.put(SharpKey(media.id, media.stamp, side), still)
        }
        loaded.recycle()
        return true
    }

    private fun work() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_LESS_FAVORABLE + Process.THREAD_PRIORITY_DEFAULT)
        val scratch = Scratch()
        while (true) {
            val job = take()
            val made = make(job.media, job.side, scratch)
            synchronized(lock) {
                busy -= job.media.id
                if (!made) failed += job.media.id
                if (job.background) backlogRunning--
            }
            if (made) version = arrivals.incrementAndGet()
        }
    }

    private fun take(): Job = synchronized(lock) {
        var job = next()
        while (job == null) {
            lock.wait()
            job = next()
        }
        busy += job.media.id
        if (job.background) backlogRunning++
        job
    }

    private fun next(): Job? {
        while (cursor < aim.wanted.size) {
            val media = aim.wanted[cursor++]
            if (open(media) && needs(media, aim.side)) return Job(media, aim.side, false)
        }
        if (aim.moving || backlogRunning > 0) return null
        while (backlogCursor < backlog.size) {
            val media = backlog[backlogCursor++]
            if (open(media) && !tiny.has(media)) return Job(media, 0, true)
        }
        return null
    }

    private fun open(media: Media): Boolean = media.id !in busy && media.id !in failed

    private fun needs(media: Media, side: Int): Boolean = !tiny.has(media) || side > 0 && sharp(media, side) == null
}

class Scratch {
    private val bitmaps = HashMap<Int, Bitmap>()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    fun square(from: Bitmap, side: Int, config: Bitmap.Config): Bitmap {
        val target = bitmaps.getOrPut(side) { Bitmap.createBitmap(side, side, config) }
        val short = minOf(from.width, from.height)
        val left = (from.width - short) / 2
        val top = (from.height - short) / 2
        val halved = halve(from, Rect(left, top, left + short, top + short), side)
        target.eraseColor(0)
        Canvas(target).drawBitmap(halved.first, halved.second, Rect(0, 0, side, side), paint)
        return target
    }

    private fun halve(from: Bitmap, region: Rect, side: Int): Pair<Bitmap, Rect> {
        var bitmap = from
        var part = region
        while (part.width() >= side * 2) {
            val half = part.width() / 2
            val smaller = bitmaps.getOrPut(-half) { Bitmap.createBitmap(half, half, Bitmap.Config.ARGB_8888) }
            smaller.eraseColor(0)
            Canvas(smaller).drawBitmap(bitmap, part, Rect(0, 0, half, half), paint)
            bitmap = smaller
            part = Rect(0, 0, half, half)
        }
        return bitmap to part
    }
}
