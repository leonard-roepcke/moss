package io.github.leonardroepcke.files.core

const val PART_PREFIX = ".moss-part-"
const val TRASH_FOLDER = ".moss-trash"
const val UNKNOWN_SIZE = -1L

data class Entry(val name: String, val folder: Boolean, val size: Long, val modified: Long) {
    val hidden: Boolean get() = name.startsWith(".")
}

data class Item(val parent: String, val entry: Entry) {
    val path: String get() = child(parent, entry.name)
}

class Folder(val modified: Long, val entries: List<Entry>, val readable: Boolean = true)

fun child(parent: String, name: String): String = if (parent.endsWith("/")) parent + name else "$parent/$name"

fun parentOf(path: String): String = path.substringBeforeLast('/').ifEmpty { "/" }

fun nameOf(path: String): String = path.substringAfterLast('/')

fun isInside(path: String, folder: String): Boolean = path == folder || path.startsWith(child(folder, ""))

fun isInternal(name: String): Boolean = name == TRASH_FOLDER || name.startsWith(PART_PREFIX)

fun guessEntry(name: String): Entry = Entry(name, folder = !name.trimStart('.').contains('.'), size = UNKNOWN_SIZE, modified = 0)
