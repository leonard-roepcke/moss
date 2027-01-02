package io.github.leonardroepcke.files.disk

import io.github.leonardroepcke.files.core.Entry
import io.github.leonardroepcke.files.core.Folder
import io.github.leonardroepcke.files.core.Item
import io.github.leonardroepcke.files.core.child
import io.github.leonardroepcke.files.core.isInside
import io.github.leonardroepcke.files.core.isInternal
import io.github.leonardroepcke.files.core.nameOf
import io.github.leonardroepcke.files.core.parentOf
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

private const val FORMAT = 1
private const val PARALLEL_FROM = 400
private const val READERS = 4

private val readers = Executors.newFixedThreadPool(READERS) { work -> Thread(work, "folder-reader").apply { isDaemon = true } }

fun readFolder(path: String): Folder {
    val folder = File(path)
    val modified = folder.lastModified()
    val names = folder.list()?.filterNot(::isInternal) ?: return Folder(modified, emptyList(), readable = false)
    if (names.size < PARALLEL_FROM) return Folder(modified, names.mapNotNull { readEntry(path, it) })
    val tasks = names.chunked(names.size / READERS + 1).map { part -> Callable { part.mapNotNull { readEntry(path, it) } } }
    return Folder(modified, readers.invokeAll(tasks).flatMap { it.get() })
}

fun readEntry(parent: String, name: String): Entry? = try {
    val attributes = attributesOf(File(child(parent, name)).toPath())
    Entry(name, attributes.isDirectory, if (attributes.isDirectory) 0 else attributes.size(), attributes.lastModifiedTime().toMillis())
} catch (_: IOException) {
    null
}

fun indexOf(items: List<Item>): FolderIndex = FolderIndex().also { index ->
    items.groupBy { it.parent }.forEach { (parent, group) -> index[parent] = Folder(0, group.map { it.entry }) }
}

class FolderIndex {
    private val folders = ConcurrentHashMap<String, Folder>()

    val size: Int get() = folders.size

    operator fun get(path: String): Folder? = folders[path]

    operator fun set(path: String, folder: Folder) {
        val gone = folders[path]?.entries.orEmpty().filter { it.folder }.map { it.name }.toSet() -
            folder.entries.filter { it.folder }.map { it.name }.toSet()
        folders[path] = folder
        gone.forEach { forget(child(path, it)) }
    }

    fun snapshot(): Map<String, Folder> = HashMap(folders)

    fun forget(root: String) {
        folders.keys.removeIf { isInside(it, root) }
    }

    fun drop(paths: Collection<String>) {
        paths.groupBy(::parentOf).forEach { (parent, group) ->
            val names = group.map(::nameOf).toSet()
            folders.computeIfPresent(parent) { _, old -> Folder(old.modified, old.entries.filterNot { it.name in names }, old.readable) }
        }
        val dropped = paths.filter(folders::containsKey)
        dropped.forEach(::forget)
    }

    fun scan(roots: List<String>, stillWanted: () -> Boolean = { true }, onChange: () -> Unit = {}) {
        val waiting = ArrayDeque(roots)
        while (waiting.isNotEmpty() && stillWanted()) {
            val path = waiting.removeLast()
            val known = folders[path]
            val current = if (known != null && known.readable && known.modified == File(path).lastModified()) known else readFolder(path)
            if (current !== known) {
                set(path, current)
                onChange()
            }
            current.entries.filter { it.folder }.forEach { waiting += child(path, it.name) }
        }
    }

    fun write(stream: OutputStream) {
        val output = DataOutputStream(stream)
        val all = snapshot().filterValues { it.readable }
        output.writeInt(FORMAT)
        output.writeInt(all.size)
        all.forEach { (path, folder) ->
            output.writeUTF(path)
            output.writeLong(folder.modified)
            output.writeInt(folder.entries.size)
            folder.entries.forEach { entry ->
                output.writeUTF(entry.name)
                output.writeBoolean(entry.folder)
                output.writeLong(entry.size)
                output.writeLong(entry.modified)
            }
        }
        output.flush()
    }

    fun read(stream: InputStream) {
        val input = DataInputStream(stream)
        if (input.readInt() != FORMAT) return
        repeat(input.readInt()) {
            val path = input.readUTF()
            val modified = input.readLong()
            val entries = List(input.readInt()) { Entry(input.readUTF(), input.readBoolean(), input.readLong(), input.readLong()) }
            folders.putIfAbsent(path, Folder(modified, entries))
        }
    }
}
