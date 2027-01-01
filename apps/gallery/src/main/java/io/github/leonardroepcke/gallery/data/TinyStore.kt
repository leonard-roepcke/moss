package io.github.leonardroepcke.gallery.data

import android.graphics.Bitmap
import io.github.leonardroepcke.gallery.core.Media
import io.github.leonardroepcke.gallery.core.differenceHash
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.ShortBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

const val TINY_SIDE = 64
private const val TINY_PIXELS = TINY_SIDE * TINY_SIDE
private const val TINY_BYTES = TINY_PIXELS * 2
private const val CHUNK_SLOTS = 1024
private const val RECORD_BYTES = 28

private class TinyEntry(val stamp: Long, val hash: Long, val slot: Int)

class TinyStore(folder: File) {
    private val pixels = RandomAccessFile(File(folder, "tiny.pixels"), "rw").channel
    private val logFile = File(folder, "tiny.log")
    private val entries = ConcurrentHashMap<Long, TinyEntry>()
    private val chunks = ConcurrentHashMap<Int, MappedByteBuffer>()
    private val free = ArrayDeque<Int>()
    private var nextSlot = 0
    private val opened = CountDownLatch(1)
    private lateinit var log: RandomAccessFile
    val version = AtomicInteger()

    fun open() {
        load()
        log = RandomAccessFile(logFile, "rw").apply { seek(length() / RECORD_BYTES * RECORD_BYTES) }
        opened.countDown()
    }

    fun has(media: Media): Boolean = entries[media.id]?.stamp == media.stamp

    fun hash(media: Media): Long? = entries[media.id]?.hash

    fun put(media: Media, bitmap: Bitmap) {
        opened.await()
        val buffer = ByteBuffer.allocate(TINY_BYTES).order(ByteOrder.nativeOrder())
        bitmap.copyPixelsToBuffer(buffer)
        buffer.rewind()
        val shorts = ShortArray(TINY_PIXELS)
        buffer.asShortBuffer().get(shorts)
        val slot = takeSlot()
        at(slot).put(buffer)
        val entry = TinyEntry(media.stamp, differenceHash(shorts, TINY_SIDE), slot)
        val old = entries.put(media.id, entry)
        synchronized(this) {
            log.write(record(media.id, entry))
            if (old != null) free += old.slot
        }
        version.incrementAndGet()
    }

    fun read(media: Media, target: ShortArray, offset: Int, stride: Int): Boolean {
        val slot = entries[media.id]?.slot ?: return false
        val source = at(slot).asShortBuffer()
        for (row in 0 until TINY_SIDE) source.get(target, offset + row * stride, TINY_SIDE)
        return true
    }

    fun bitmap(media: Media): Bitmap? {
        val shorts = ShortArray(TINY_PIXELS)
        if (!read(media, shorts, 0, TINY_SIDE)) return null
        return Bitmap.createBitmap(TINY_SIDE, TINY_SIDE, Bitmap.Config.RGB_565).apply { copyPixelsFromBuffer(ShortBuffer.wrap(shorts)) }
    }

    fun keepOnly(ids: Set<Long>) {
        val gone = entries.keys.filter { it !in ids }
        synchronized(this) {
            gone.forEach { id ->
                val entry = entries.remove(id) ?: return@forEach
                log.write(record(id, TinyEntry(0, 0, -1)))
                free += entry.slot
            }
        }
    }

    private fun takeSlot(): Int = synchronized(this) { free.removeFirstOrNull() ?: nextSlot++ }

    private fun at(slot: Int): ByteBuffer {
        val chunk = chunks.getOrPut(slot / CHUNK_SLOTS) {
            val size = CHUNK_SLOTS.toLong() * TINY_BYTES
            pixels.map(FileChannel.MapMode.READ_WRITE, slot / CHUNK_SLOTS * size, size)
        }
        val view = chunk.duplicate().order(ByteOrder.nativeOrder())
        view.position(slot % CHUNK_SLOTS * TINY_BYTES)
        return view.slice().order(ByteOrder.nativeOrder())
    }

    private fun record(id: Long, entry: TinyEntry): ByteArray =
        ByteBuffer.allocate(RECORD_BYTES).putLong(id).putLong(entry.stamp).putLong(entry.hash).putInt(entry.slot).array()

    private fun load() {
        if (!logFile.exists()) return
        var records = 0
        DataInputStream(logFile.inputStream().buffered(1 shl 16)).use { input ->
            try {
                while (true) {
                    val id = input.readLong()
                    val entry = TinyEntry(input.readLong(), input.readLong(), input.readInt())
                    if (entry.slot < 0) entries.remove(id) else entries[id] = entry
                    records++
                }
            } catch (_: EOFException) {
                nextSlot = (entries.values.maxOfOrNull { it.slot } ?: -1) + 1
            }
        }
        val used = entries.values.mapTo(HashSet()) { it.slot }
        (0 until nextSlot).filterTo(free) { it !in used }
        if (records > entries.size * 2 + 1000) compact()
    }

    private fun compact() {
        val fresh = File(logFile.path + ".new")
        fresh.outputStream().buffered(1 shl 16).use { output -> entries.forEach { (id, entry) -> output.write(record(id, entry)) } }
        fresh.renameTo(logFile)
    }
}
