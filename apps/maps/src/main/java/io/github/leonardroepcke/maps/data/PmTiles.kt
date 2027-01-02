package io.github.leonardroepcke.maps.data

import io.github.leonardroepcke.maps.core.Tile
import io.github.leonardroepcke.maps.core.hilbertId
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.zip.GZIPInputStream

private const val HEADER_BYTES = 127
private const val GZIP = 2
private const val KEPT_FOLDERS = 64

private class Folder(val ids: LongArray, val runs: LongArray, val lengths: LongArray, val offsets: LongArray)

class PmTiles(file: File) : Closeable {
    private val source = RandomAccessFile(file, "r")
    private val channel: FileChannel = source.channel
    private val header = read(0, HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
    private val leafOffset: Long
    private val tileOffset: Long
    private val foldersPacked: Boolean
    private val tilesPacked: Boolean
    private val root: Folder
    private val leaves = object : LinkedHashMap<Long, Folder>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Long, Folder>) = size > KEPT_FOLDERS
    }

    init {
        if (header.getLong(0) and 0x00FFFFFFFFFFFFFF != 0x73656C69544D50 || header.get(7).toInt() != 3) throw IOException("Not a map file")
        leafOffset = header.getLong(40)
        tileOffset = header.getLong(56)
        foldersPacked = header.get(97).toInt() == GZIP
        tilesPacked = header.get(98).toInt() == GZIP
        root = parse(load(header.getLong(8), header.getLong(16).toInt(), foldersPacked))
    }

    fun tile(tile: Tile): ByteArray? {
        val id = hilbertId(tile)
        var folder = root
        repeat(4) {
            val entry = entryFor(folder, id)
            if (entry < 0) return null
            if (folder.runs[entry] > 0) {
                if (id >= folder.ids[entry] + folder.runs[entry]) return null
                return load(tileOffset + folder.offsets[entry], folder.lengths[entry].toInt(), tilesPacked)
            }
            folder = leaf(folder.offsets[entry], folder.lengths[entry].toInt())
        }
        return null
    }

    override fun close() = source.close()

    private fun entryFor(folder: Folder, id: Long): Int {
        val found = folder.ids.binarySearch(id)
        return if (found >= 0) found else -found - 2
    }

    private fun leaf(offset: Long, length: Int): Folder =
        synchronized(leaves) { leaves[offset] } ?: parse(
            load(leafOffset + offset, length, foldersPacked),
        ).also { synchronized(leaves) { leaves[offset] = it } }

    private fun load(offset: Long, length: Int, packed: Boolean): ByteArray {
        val raw = read(offset, length).array()
        return if (packed) GZIPInputStream(ByteArrayInputStream(raw)).use { it.readBytes() } else raw
    }

    private fun read(offset: Long, length: Int): ByteBuffer {
        val buffer = ByteBuffer.allocate(length)
        while (buffer.hasRemaining()) {
            if (channel.read(buffer, offset + buffer.position()) < 0) throw IOException("The map file is cut off")
        }
        buffer.flip()
        return buffer
    }

    private fun parse(bytes: ByteArray): Folder {
        var position = 0
        fun next(): Long {
            var value = 0L
            var shift = 0
            while (true) {
                val part = bytes[position++].toLong()
                value = value or ((part and 0x7f) shl shift)
                if (part >= 0) return value
                shift += 7
            }
        }
        val count = next().toInt()
        val ids = LongArray(count)
        for (i in 0 until count) ids[i] = next() + if (i > 0) ids[i - 1] else 0
        val runs = LongArray(count) { next() }
        val lengths = LongArray(count) { next() }
        val offsets = LongArray(count)
        for (i in 0 until count) {
            val value = next()
            offsets[i] = if (value == 0L && i > 0) offsets[i - 1] + lengths[i - 1] else value - 1
        }
        return Folder(ids, runs, lengths, offsets)
    }
}
