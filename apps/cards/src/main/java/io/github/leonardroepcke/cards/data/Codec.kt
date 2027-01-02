package io.github.leonardroepcke.cards.data

import io.github.leonardroepcke.cards.core.AddEvent
import io.github.leonardroepcke.cards.core.Event
import io.github.leonardroepcke.cards.core.Held
import io.github.leonardroepcke.cards.core.ReviewEvent
import io.github.leonardroepcke.cards.core.jsonOf
import io.github.leonardroepcke.cards.core.maybeText
import io.github.leonardroepcke.cards.core.number
import io.github.leonardroepcke.cards.core.objects
import io.github.leonardroepcke.cards.core.parseObject
import io.github.leonardroepcke.cards.core.parseReview
import io.github.leonardroepcke.cards.core.printReview
import io.github.leonardroepcke.cards.core.text
import io.github.leonardroepcke.cards.core.textArray
import io.github.leonardroepcke.cards.core.texts
import io.github.leonardroepcke.cards.sync.Attempt
import io.github.leonardroepcke.cards.sync.Blob
import io.github.leonardroepcke.cards.sync.RemoteCopy
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class Work(val events: List<Event> = emptyList(), val attempt: Attempt? = null, val held: Held = Held())

fun printCopy(copy: RemoteCopy): String = jsonOf(
    "head" to JsonPrimitive(copy.head),
    "blobs" to JsonObject(copy.blobs.mapValues { jsonOf("sha" to JsonPrimitive(it.value.sha), "text" to JsonPrimitive(it.value.text)) }),
).toString()

fun parseCopy(text: String): RemoteCopy = parseObject(text).let { root ->
    RemoteCopy(root.text("head"), root.getValue("blobs").jsonObject.mapValues { parseBlob(it.value.jsonObject) })
}

private fun parseBlob(row: JsonObject) = Blob(row.text("sha"), row.text("text"))

fun printWork(work: Work): String = jsonOf(
    "events" to JsonArray(work.events.map(::printEvent)),
    "attempt" to work.attempt?.let {
        val moved = JsonObject(it.moved.mapValues { to -> JsonPrimitive(to.value) })
        jsonOf("commit" to JsonPrimitive(it.commit), "events" to textArray(it.events), "moved" to moved)
    },
    "held" to jsonOf("date" to JsonPrimitive(work.held.date), "subjects" to textArray(work.held.subjects)),
).toString()

fun parseWork(text: String): Work {
    val root = parseObject(text)
    val attempt = root["attempt"]?.jsonObject
    val held = root.getValue("held").jsonObject
    return Work(
        events = root.objects("events").map(::parseEvent),
        attempt = attempt?.let {
            Attempt(it.text("commit"), it.texts("events").toSet(), it.getValue("moved").jsonObject.mapValues { to -> to.value.jsonPrimitive.content })
        },
        held = Held(held.text("date"), held.texts("subjects").toSet()),
    )
}

private fun printEvent(event: Event): JsonObject = when (event) {
    is AddEvent -> jsonOf(
        "id" to JsonPrimitive(event.id),
        "key" to JsonPrimitive(event.key),
        "text" to JsonPrimitive(event.text),
        "front" to JsonPrimitive(event.front),
        "back" to JsonPrimitive(event.back),
    )
    is ReviewEvent -> jsonOf(
        "id" to JsonPrimitive(event.id),
        "key" to JsonPrimitive(event.key),
        "date" to JsonPrimitive(event.date),
        "grade" to JsonPrimitive(event.grade),
        "task" to JsonPrimitive(event.task),
        "notes" to textArray(event.notes),
        "seen" to event.seen?.let(::printReview),
    )
}

private fun parseEvent(row: JsonObject): Event {
    val text = row.maybeText("text")
    if (text != null) return AddEvent(row.text("id"), row.text("key"), text, row.text("front"), row.text("back"))
    return ReviewEvent(
        id = row.text("id"),
        key = row.text("key"),
        date = row.text("date"),
        grade = row.number("grade"),
        task = row.text("task"),
        notes = row.texts("notes"),
        seen = row["seen"]?.jsonObject?.let(::parseReview),
    )
}
