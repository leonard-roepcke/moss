package io.github.leonardroepcke.notes.core

enum class FileKind(val extension: String, val mime: String) {
    PDF("pdf", "application/pdf"),
    WORD("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    SHEET("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
}

sealed interface Item {
    val id: Long
    val title: String
    val modified: Long
    val pinned: Boolean
}

data class Note(
    override val id: Long,
    val file: String,
    override val title: String,
    val preview: String,
    override val modified: Long,
    override val pinned: Boolean = false,
    val size: Long = 0
) : Item

data class OpenedFile(
    override val id: Long,
    val name: String,
    val kind: FileKind,
    override val modified: Long,
    override val pinned: Boolean = false,
    val source: String? = null,
    val sourceHash: String = "",
    val workHash: String = "",
    val stamp: String = ""
) : Item {
    override val title: String get() = name.substringBeforeLast('.')
    val isEdited: Boolean get() = workHash != sourceHash
}

data class Shelf(val notes: List<Note> = emptyList(), val files: List<OpenedFile> = emptyList(), val nextId: Long = 1) {
    val items: List<Item> by lazy { (notes + files).sortedWith(compareByDescending(Item::pinned).thenByDescending(Item::modified)) }

    fun note(id: Long): Note? = notes.firstOrNull { it.id == id }

    fun file(id: Long): OpenedFile? = files.firstOrNull { it.id == id }

    fun with(note: Note): Shelf = copy(
        notes = if (note(note.id) == null) notes + note else notes.map { if (it.id == note.id) note else it },
        nextId = maxOf(nextId, note.id + 1)
    )

    fun with(file: OpenedFile): Shelf = copy(
        files = if (file(file.id) == null) files + file else files.map { if (it.id == file.id) file else it },
        nextId = maxOf(nextId, file.id + 1)
    )

    fun without(id: Long): Shelf = copy(notes = notes.filterNot { it.id == id }, files = files.filterNot { it.id == id })

    fun withPin(id: Long): Shelf = copy(
        notes = notes.map { if (it.id == id) it.copy(pinned = !it.pinned) else it },
        files = files.map { if (it.id == id) it.copy(pinned = !it.pinned) else it }
    )
}

fun find(items: List<Item>, query: String, body: (Long) -> String): List<Item> {
    val words = query.lowercase().split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return items
    return items.filter { item ->
        words.all { word -> item.title.contains(word, ignoreCase = true) || (item is Note && body(item.id).contains(word, ignoreCase = true)) }
    }
}

private val marker = Regex("""^\s*(?:#{1,6}\s+|>\s?|[-*+]\s\[[ xX]\]\s?|[-*+]\s+|\d+[.)]\s+)""")
private val emphasis = Regex("""\*\*|~~|`|(?<![\p{L}\p{N}])[*_](?=\S)|(?<=\S)[*_](?![\p{L}\p{N}])""")
private const val MAX_TITLE = 80
private const val MAX_PREVIEW = 160

fun plainLine(line: String): String = emphasis.replace(marker.replace(line, ""), "").trim()

private fun plainLines(text: String): Sequence<String> = text.lineSequence().map(::plainLine).filter { it.isNotEmpty() }

fun titleOf(text: String): String = plainLines(text).firstOrNull()?.take(MAX_TITLE)?.trim().orEmpty()

fun previewOf(text: String): String = plainLines(text).drop(1).take(4).joinToString(" ").take(MAX_PREVIEW)

fun describe(note: Note, text: String, modified: Long): Note =
    note.copy(title = titleOf(text), preview = previewOf(text), modified = modified, size = text.encodeToByteArray().size.toLong())

private val forbidden = Regex("""[\\/:*?"<>|\p{Cntrl}]+""")
private const val MAX_NAME = 60

fun fileNameFor(title: String, taken: Set<String>): String {
    val base = forbidden.replace(title, " ").replace(Regex("\\s+"), " ").trim().trimStart('.').take(MAX_NAME).trim().trimEnd('.').ifEmpty { "Note" }
    val lower = taken.mapTo(HashSet()) { it.lowercase() }
    return generateSequence(1) { it + 1 }.map { if (it == 1) "$base.md" else "$base $it.md" }.first { it.lowercase() !in lower }
}

fun isNamedAfter(file: String, title: String): Boolean {
    val wanted = fileNameFor(title, emptySet()).removeSuffix(".md")
    return Regex(Regex.escape(wanted) + """( \d+)?\.md""").matches(file)
}
