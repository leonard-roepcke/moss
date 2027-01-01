package io.github.leonardroepcke.notes.data

import io.github.leonardroepcke.notes.core.FileKind
import io.github.leonardroepcke.notes.core.Note
import io.github.leonardroepcke.notes.core.OpenedFile
import io.github.leonardroepcke.notes.core.Shelf
import org.json.JSONArray
import org.json.JSONObject

fun encodeShelf(shelf: Shelf): String = JSONObject()
    .put("nextId", shelf.nextId)
    .put("notes", JSONArray(shelf.notes.map(::encodeNote)))
    .put("files", JSONArray(shelf.files.map(::encodeFile)))
    .toString()

fun decodeShelf(text: String): Shelf {
    val root = JSONObject(text)
    return Shelf(root.getJSONArray("notes").map(::decodeNote), root.getJSONArray("files").map(::decodeFile), root.getLong("nextId"))
}

private fun encodeNote(note: Note) = JSONObject().put("id", note.id).put("file", note.file).put("title", note.title).put("preview", note.preview)
    .put("modified", note.modified).put("pinned", note.pinned).put("size", note.size)

private fun decodeNote(node: JSONObject) = Note(
    node.getLong("id"),
    node.getString("file"),
    node.getString("title"),
    node.getString("preview"),
    node.getLong("modified"),
    node.getBoolean("pinned"),
    node.getLong("size")
)

private fun encodeFile(file: OpenedFile) = JSONObject().put("id", file.id).put("name", file.name).put("kind", file.kind.name)
    .put("modified", file.modified).put("pinned", file.pinned).put("source", file.source).put("sourceHash", file.sourceHash).put(
        "workHash",
        file.workHash
    )
    .put("stamp", file.stamp)

private fun decodeFile(node: JSONObject) = OpenedFile(
    node.getLong("id"), node.getString("name"), FileKind.valueOf(node.getString("kind")), node.getLong("modified"), node.getBoolean("pinned"),
    node.optString("source").ifEmpty { null }, node.getString("sourceHash"), node.getString("workHash"), node.optString("stamp")
)

private fun <T> JSONArray.map(read: (JSONObject) -> T): List<T> = (0 until length()).map { read(getJSONObject(it)) }
