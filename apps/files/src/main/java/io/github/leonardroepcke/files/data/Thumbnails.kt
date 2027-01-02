package io.github.leonardroepcke.files.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ThumbnailUtils
import android.util.LruCache
import android.util.Size
import io.github.leonardroepcke.files.core.Item
import io.github.leonardroepcke.files.core.Kind
import io.github.leonardroepcke.files.core.kindOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

private const val EDGE = 144
private const val KEPT_FILES = 4000

class Thumbnails(context: Context) {
    private val folder = File(context.cacheDir, "thumbs").apply { mkdirs() }
    private val workers = Semaphore(4)
    private val memory = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun ready(item: Item): Bitmap? = if (canShow(item)) memory[keyOf(item)] else null

    suspend fun load(item: Item): Bitmap? {
        if (!canShow(item)) return null
        val key = keyOf(item)
        memory[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            workers.withPermit { memory[key] ?: (stored(key) ?: create(item, key))?.also { memory.put(key, it) } }
        }
    }

    fun trim() {
        val files = folder.listFiles().orEmpty()
        if (files.size > KEPT_FILES) files.sortedBy { it.lastModified() }.take(files.size - KEPT_FILES / 2).forEach { it.delete() }
    }

    private fun canShow(item: Item) = item.entry.size > 0 && kindOf(item.entry) in setOf(Kind.IMAGE, Kind.VIDEO)

    private fun keyOf(item: Item) = "${item.path}|${item.entry.modified}|${item.entry.size}"

    private fun fileOf(key: String): File {
        val hash = MessageDigest.getInstance("SHA-1").digest(key.encodeToByteArray())
        return File(folder, hash.joinToString("") { "%02x".format(it) })
    }

    private fun stored(key: String): Bitmap? = fileOf(key).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    private fun create(item: Item, key: String): Bitmap? = try {
        val size = Size(EDGE, EDGE)
        val source = File(item.path)
        val full = if (kindOf(item.entry) == Kind.VIDEO) ThumbnailUtils.createVideoThumbnail(source, size, null)
        else ThumbnailUtils.createImageThumbnail(source, size, null)
        val small = ThumbnailUtils.extractThumbnail(full, EDGE, EDGE)
        val format = if (small.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        fileOf(key).outputStream().use { small.compress(format, 80, it) }
        small
    } catch (_: IOException) {
        null
    }
}
