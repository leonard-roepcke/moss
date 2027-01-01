package io.github.leonardroepcke.gallery.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.AtomicFile
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import io.github.leonardroepcke.gallery.core.Media
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

private const val CACHE_VERSION = 1

private val columns = arrayOf(
    MediaStore.MediaColumns._ID,
    MediaStore.MediaColumns.DISPLAY_NAME,
    MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
    MediaStore.MediaColumns.MIME_TYPE,
    MediaStore.MediaColumns.DATE_TAKEN,
    MediaStore.MediaColumns.DATE_MODIFIED,
    MediaStore.MediaColumns.SIZE,
    MediaStore.MediaColumns.WIDTH,
    MediaStore.MediaColumns.HEIGHT,
    MediaStore.MediaColumns.ORIENTATION,
    MediaStore.MediaColumns.DURATION,
)

val Media.uri: Uri
    get() = source?.toUri() ?: ContentUris.withAppendedId(
        if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        id,
    )

class MediaSource(private val context: Context) {
    private val cache = AtomicFile(File(context.filesDir, "media.index"))

    fun query(trashed: Boolean = false): List<Media> {
        val types = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}," +
            "${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO})"
        val arguments = bundleOf(ContentResolver.QUERY_ARG_SQL_SELECTION to types)
        if (trashed) onlyTrashed(arguments)
        val table = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val found = context.contentResolver.query(table, columns, arguments, null)?.use(::readAll).orEmpty()
        return found.sortedWith(compareByDescending<Media> { it.taken }.thenByDescending { it.id })
    }

    fun generation(): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) MediaStore.getGeneration(context, MediaStore.VOLUME_EXTERNAL) else -1

    private fun onlyTrashed(arguments: Bundle) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) arguments.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
    }

    private fun readAll(cursor: Cursor): List<Media> = ArrayList<Media>(cursor.count).apply {
        while (cursor.moveToNext()) add(read(cursor))
    }

    private fun read(cursor: Cursor): Media {
        val modified = cursor.getLong(5)
        val taken = cursor.getLong(4)
        return Media(
            id = cursor.getLong(0),
            name = cursor.getString(1).orEmpty(),
            folder = cursor.getString(2).orEmpty(),
            mime = cursor.getString(3).orEmpty(),
            taken = if (taken > 0) taken else modified * 1000,
            modified = modified,
            size = cursor.getLong(6),
            width = cursor.getInt(7),
            height = cursor.getInt(8),
            turn = cursor.getInt(9),
            duration = cursor.getLong(10),
        )
    }

    fun loadCached(): List<Media>? = runCatching {
        DataInputStream(cache.openRead().buffered(1 shl 16)).use { input ->
            check(input.readInt() == CACHE_VERSION)
            val words = List(input.readInt()) { input.readUTF() }
            List(input.readInt()) { readCached(input, words) }
        }
    }.getOrNull()

    private fun readCached(input: DataInputStream, words: List<String>) = Media(
        input.readLong(), input.readUTF(), words[input.readInt()], words[input.readInt()], input.readLong(), input.readLong(),
        input.readLong(), input.readInt(), input.readInt(), input.readInt(), input.readLong(),
    )

    fun saveCached(media: List<Media>) {
        val words = media.flatMapTo(LinkedHashSet()) { listOf(it.folder, it.mime) }.toList()
        val places = words.withIndex().associate { (i, word) -> word to i }
        val stream = cache.startWrite()
        val output = DataOutputStream(stream.buffered(1 shl 16))
        output.writeInt(CACHE_VERSION)
        output.writeInt(words.size)
        words.forEach(output::writeUTF)
        output.writeInt(media.size)
        media.forEach { writeCached(output, it, places) }
        output.flush()
        cache.finishWrite(stream)
    }

    private fun writeCached(output: DataOutputStream, item: Media, places: Map<String, Int>) {
        output.writeLong(item.id)
        output.writeUTF(item.name)
        output.writeInt(places.getValue(item.folder))
        output.writeInt(places.getValue(item.mime))
        output.writeLong(item.taken)
        output.writeLong(item.modified)
        output.writeLong(item.size)
        output.writeInt(item.width)
        output.writeInt(item.height)
        output.writeInt(item.turn)
        output.writeLong(item.duration)
    }
}
