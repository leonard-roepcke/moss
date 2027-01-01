package io.github.leonardroepcke.write.data

import io.github.leonardroepcke.write.core.Answer
import io.github.leonardroepcke.write.core.Entry
import io.github.leonardroepcke.write.core.Mode
import io.github.leonardroepcke.write.core.Note
import io.github.leonardroepcke.write.core.Request
import io.github.leonardroepcke.write.core.Target
import io.github.leonardroepcke.write.core.Tone
import org.json.JSONArray
import org.json.JSONObject

fun encodeHistory(entries: List<Entry>): String = JSONArray(entries.map(::encodeEntry)).toString()

fun decodeHistory(text: String): List<Entry> = JSONArray(text).objects().map(::decodeEntry)

private fun encodeEntry(entry: Entry): JSONObject = JSONObject()
    .put("id", entry.id)
    .put("time", entry.time)
    .put("text", entry.request.text)
    .put("mode", entry.request.mode.name)
    .put("tone", entry.request.tone.name)
    .put("target", entry.request.target.name)
    .put("answer", entry.answer.text)
    .put("doubtful", entry.answer.doubtful)
    .put("notes", JSONArray(entry.answer.notes.map(::encodeNote)))

private fun encodeNote(note: Note): JSONObject = JSONObject()
    .put("from", note.from)
    .put("to", note.to)
    .put("why", note.why)
    .put("alternatives", JSONArray(note.alternatives))

private fun decodeEntry(json: JSONObject) = Entry(
    id = json.getLong("id"),
    time = json.getLong("time"),
    request = Request(
        json.getString("text"),
        named(json.getString("mode"), Mode.IMPROVE),
        named(json.getString("tone"), Tone.NEUTRAL),
        named(json.getString("target"), Target.AUTO),
    ),
    answer = Answer(json.getString("answer"), json.getJSONArray("notes").objects().map(::decodeNote), json.getBoolean("doubtful")),
)

private fun decodeNote(json: JSONObject): Note {
    val alternatives = json.getJSONArray("alternatives")
    return Note(json.getString("from"), json.getString("to"), json.getString("why"), List(alternatives.length(), alternatives::getString))
}

private fun JSONArray.objects(): List<JSONObject> = List(length(), ::getJSONObject)

inline fun <reified T : Enum<T>> named(name: String?, otherwise: T): T = enumValues<T>().firstOrNull { it.name == name } ?: otherwise
