package io.github.leonardroepcke.gallery.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.media.ExifInterface
import android.os.Build
import io.github.leonardroepcke.gallery.core.Media
import io.github.leonardroepcke.gallery.core.TILE
import io.github.leonardroepcke.gallery.core.Tile
import io.github.leonardroepcke.gallery.core.region
import io.github.leonardroepcke.gallery.core.stored
import io.github.leonardroepcke.gallery.data.uri
import java.io.InputStream

private const val TILES_KEPT = 48

class Regions private constructor(private val decoder: BitmapRegionDecoder, val turn: Int) {
    val width: Int = if (turn % 180 == 0) decoder.width else decoder.height
    val height: Int = if (turn % 180 == 0) decoder.height else decoder.width
    private val tiles = LinkedHashMap<Tile, Bitmap>(TILES_KEPT, 0.75f, true)

    @Synchronized
    fun ready(tile: Tile): Bitmap? = tiles[tile]

    fun load(tile: Tile, visible: Set<Tile>): Boolean {
        val part = tile.region(width, height).stored(turn, width, height)
        val options = BitmapFactory.Options().apply {
            inSampleSize = tile.sample
            inMutable = true
            inBitmap = reusable(visible)
        }
        val area = Rect(part.left, part.top, part.right, part.bottom)
        val bitmap = runCatching { decoder.decodeRegion(area, options) }.getOrNull() ?: return false
        bitmap.prepareToDraw()
        synchronized(this) { tiles[tile] = bitmap }
        return true
    }

    @Synchronized
    private fun reusable(visible: Set<Tile>): Bitmap {
        val oldest = if (tiles.size < TILES_KEPT) null else tiles.keys.firstOrNull { it !in visible }
        return oldest?.let(tiles::remove) ?: Bitmap.createBitmap(TILE, TILE, Bitmap.Config.ARGB_8888)
    }

    companion object {
        fun open(context: Context, media: Media): Regions? = runCatching {
            val resolver = context.contentResolver
            val turn = resolver.openInputStream(media.uri)?.use { turnOf(it, media.mime) } ?: return null
            resolver.openInputStream(media.uri)?.use(::decoderFor)?.let { Regions(it, turn) }
        }.getOrNull()

        private fun decoderFor(input: InputStream): BitmapRegionDecoder? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) BitmapRegionDecoder.newInstance(input) else olderDecoder(input)

        @Suppress("DEPRECATION")
        private fun olderDecoder(input: InputStream): BitmapRegionDecoder? = BitmapRegionDecoder.newInstance(input, false)

        private fun turnOf(input: InputStream, mime: String): Int? {
            if (mime == "image/heic" || mime == "image/heif" || mime == "image/avif") return 0
            return when (ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_UNDEFINED, ExifInterface.ORIENTATION_NORMAL -> 0
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> null
            }
        }
    }
}
