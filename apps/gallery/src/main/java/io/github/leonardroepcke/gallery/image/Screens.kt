package io.github.leonardroepcke.gallery.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import io.github.leonardroepcke.gallery.core.Media
import io.github.leonardroepcke.gallery.data.uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

private const val SCREEN_BYTES = 72 * 1024 * 1024

private data class ScreenKey(val id: Long, val stamp: Long, val source: String?)

private fun Media.screenKey() = ScreenKey(id, stamp, source)

class Screens(private val context: Context, private val scope: CoroutineScope) {
    private val cache = object : LruCache<ScreenKey, Bitmap>(SCREEN_BYTES) {
        override fun sizeOf(key: ScreenKey, value: Bitmap): Int = value.allocationByteCount
    }
    private val jobs = HashMap<ScreenKey, Job>()
    private val decoding = Dispatchers.IO.limitedParallelism(2)
    private val arrivals = AtomicInteger()

    var version by mutableIntStateOf(0)
        private set

    fun get(media: Media): Bitmap? = cache[media.screenKey()]

    fun trim() = cache.trimToSize(SCREEN_BYTES / 4)

    fun prepare(wanted: List<Media>) {
        val keys = wanted.mapTo(HashSet()) { it.screenKey() }
        jobs.entries.removeAll { (key, job) ->
            if (key !in keys) job.cancel()
            key !in keys || job.isCompleted
        }
        wanted.forEach { media ->
            val key = media.screenKey()
            if (cache[key] != null || key in jobs) return@forEach
            jobs[key] = scope.launch(decoding) {
                val bitmap = runCatching { decode(media) }.getOrNull()
                ensureActive()
                if (bitmap != null) cache.put(key, bitmap)
                version = arrivals.incrementAndGet()
            }
        }
    }

    private fun decode(media: Media): Bitmap? {
        val metrics = context.resources.displayMetrics
        if (media.video) return poster(media, metrics.widthPixels, metrics.heightPixels)
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, media.uri)) { decoder, info, _ ->
            val size = info.size
            val scale = minOf(metrics.widthPixels / size.width.toFloat(), metrics.heightPixels / size.height.toFloat())
            if (scale < 1) decoder.setTargetSize(maxOf((size.width * scale).toInt(), 1), maxOf((size.height * scale).toInt(), 1))
            decoder.setOnPartialImageListener { true }
        }
    }

    private fun poster(media: Media, width: Int, height: Int): Bitmap? {
        if (media.source == null) return context.contentResolver.loadThumbnail(media.uri, Size(1024, 1024), null)
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, media.uri)
            return retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, width, height)
        } finally {
            retriever.release()
        }
    }
}
