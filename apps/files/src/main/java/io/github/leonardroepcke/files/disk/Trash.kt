package io.github.leonardroepcke.files.disk

import io.github.leonardroepcke.files.core.TRASH_FOLDER
import io.github.leonardroepcke.files.core.freeName
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files

data class Trashed(val batch: String, val number: Int, val original: String, val deletedAt: Long, val folder: Boolean, val size: Long) {
    val file: File get() = File(batch, number.toString())
}

data class Emptied(val trashed: List<Trashed>, val failures: List<Failure>)

class Trash(private val rootOf: (String) -> String?) {
    fun put(paths: List<String>, now: Long): Emptied {
        val results = paths.groupBy(rootOf).map { (root, group) ->
            if (root == null) Emptied(emptyList(), group.map { Failure(it, Reason.DENIED) }) else putBatch(root, group, now)
        }
        return Emptied(results.flatMap { it.trashed }, results.flatMap { it.failures })
    }

    private fun putBatch(root: String, paths: List<String>, now: Long): Emptied {
        val batch = try {
            newBatch(root, paths, now)
        } catch (error: IOException) {
            return Emptied(emptyList(), paths.map { Failure(it, reasonOf(error)) })
        }
        val failures = mutableListOf<Failure>()
        val trashed = paths.mapIndexedNotNull { i, path ->
            try {
                val folder = isRealFolder(File(path))
                renameTo(File(path), File(batch, i.toString()))
                Trashed(batch.path, i, path, now, folder, UNMEASURED)
            } catch (error: IOException) {
                failures += Failure(path, reasonOf(error))
                null
            }
        }
        if (trashed.isEmpty()) deleteTree(batch)
        return Emptied(trashed, failures)
    }

    private fun newBatch(root: String, paths: List<String>, now: Long): File {
        val home = File(root, TRASH_FOLDER)
        if (!isRealFolder(home)) Files.createDirectory(home.toPath())
        File(home, ".nomedia").createNewFile()
        val name = freeName(now.toString(), folder = true) { existsHere(File(home, it)) }
        val batch = File(home, name)
        Files.createDirectory(batch.toPath())
        try {
            FileOutputStream(File(batch, RECORD)).use { stream ->
                val output = DataOutputStream(stream.buffered())
                output.writeLong(now)
                output.writeInt(paths.size)
                paths.forEach(output::writeUTF)
                output.flush()
                stream.fd.sync()
            }
        } catch (error: IOException) {
            deleteTree(batch)
            throw error
        }
        return batch
    }

    fun list(roots: List<String>): List<Trashed> = roots
        .flatMap { File(it, TRASH_FOLDER).listFiles().orEmpty().toList() }
        .filter(::isRealFolder)
        .flatMap(::read)
        .sortedWith(compareByDescending<Trashed> { it.deletedAt }.thenBy { it.original })

    private fun read(batch: File): List<Trashed> = try {
        DataInputStream(File(batch, RECORD).inputStream().buffered()).use { input ->
            val time = input.readLong()
            val paths = List(input.readInt()) { input.readUTF() }
            paths.mapIndexedNotNull { i, path -> trashedAt(batch, i, path, time) }
        }
    } catch (_: IOException) {
        emptyList()
    }

    private fun trashedAt(batch: File, number: Int, path: String, time: Long): Trashed? {
        val file = File(batch, number.toString())
        if (!existsHere(file)) return null
        val attributes = attributesOf(file.toPath())
        return Trashed(batch.path, number, path, time, attributes.isDirectory, if (attributes.isDirectory) UNMEASURED else attributes.size())
    }

    fun restore(trashed: Trashed): String {
        val original = File(trashed.original)
        val folder = folderOf(original)
        makeFolder(folder)
        val target = File(folder, freeName(original.name, trashed.folder) { existsHere(File(folder, it)) })
        renameTo(trashed.file, target)
        dropIfEmpty(File(trashed.batch))
        return target.path
    }

    fun erase(trashed: Trashed, meter: Meter = Meter()) {
        deleteTree(trashed.file, meter)
        dropIfEmpty(File(trashed.batch))
    }

    fun eraseOlderThan(roots: List<String>, time: Long) = list(roots).filter { it.deletedAt < time }.forEach { erase(it) }

    private fun dropIfEmpty(batch: File) {
        if (batch.list().orEmpty().all { it == RECORD }) deleteTree(batch)
    }

    private companion object {
        const val RECORD = "record"
        const val UNMEASURED = -1L
    }
}
