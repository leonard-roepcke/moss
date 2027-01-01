package io.github.leonardroepcke.cards.core

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@OptIn(ExperimentalSerializationApi::class)
private val pretty = Json {
    prettyPrint = true
    prettyPrintIndent = "  "
}
private val entryFields = setOf("level", "due", "introduced", "history", "notes")

fun parseObject(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

fun JsonObject.text(name: String): String = getValue(name).jsonPrimitive.content

fun JsonObject.maybeText(name: String): String? = this[name]?.jsonPrimitive?.contentOrNull

fun JsonObject.number(name: String): Int = getValue(name).jsonPrimitive.int

fun JsonObject.objects(name: String): List<JsonObject> = this[name]?.jsonArray.orEmpty().map(JsonElement::jsonObject)

fun JsonObject.texts(name: String): List<String> = this[name]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }

fun textArray(values: Iterable<String>): JsonArray = JsonArray(values.map(::JsonPrimitive))

fun jsonOf(vararg pairs: Pair<String, JsonElement?>): JsonObject =
    JsonObject(pairs.mapNotNull { (name, value) -> value?.let { name to it } }.toMap(LinkedHashMap()))

fun parseProgress(text: String): Progress {
    val root = parseObject(text)
    val cards = root["cards"]?.jsonObject.orEmpty().mapValues { (_, value) -> parseEntry(value.jsonObject) }
    return Progress(cards, root.filterKeys { it != "cards" })
}

fun printProgress(progress: Progress): String {
    val root = JsonObject(mapOf<String, JsonElement>("cards" to JsonObject(progress.cards.mapValues { printEntry(it.value) })) + progress.rest)
    return pretty.encodeToString(JsonElement.serializer(), root) + "\n"
}

fun parseReview(row: JsonObject) = Review(row.text("date"), row.number("grade"), row.maybeText("task"), row["from"]?.jsonPrimitive?.int)

fun printReview(review: Review): JsonObject = jsonOf(
    "date" to JsonPrimitive(review.date),
    "grade" to JsonPrimitive(review.grade),
    "task" to review.task?.let(::JsonPrimitive),
    "from" to review.from?.let(::JsonPrimitive),
)

private fun parseEntry(row: JsonObject) = Entry(
    level = row.number("level"),
    due = row.text("due"),
    introduced = row.text("introduced"),
    history = row.objects("history").map(::parseReview),
    notes = row.texts("notes"),
    rest = row.filterKeys { it !in entryFields },
)

private fun printEntry(entry: Entry): JsonElement = JsonObject(
    jsonOf(
        "level" to JsonPrimitive(entry.level),
        "due" to JsonPrimitive(entry.due),
        "introduced" to JsonPrimitive(entry.introduced),
        "history" to JsonArray(entry.history.map(::printReview)),
        "notes" to textArray(entry.notes),
    ) + entry.rest,
)

fun parseConfig(text: String): Config {
    val root = parseObject(text)
    val focus = root["focus"]?.takeIf { it is JsonObject }?.jsonObject?.takeIf { it.isNotEmpty() }
    return Config(
        subjects = settingsIn(root),
        focus = focus?.let { Focus(it.maybeText("name").orEmpty(), it.text("until"), settingsIn(it), it.texts("set_aside").toSet()) },
    )
}

private fun settingsIn(row: JsonObject): Map<String, Map<String, JsonElement>> =
    row["subjects"]?.jsonObject.orEmpty().mapValues { it.value.jsonObject }

fun limitsFrom(row: Map<String, JsonElement>): Limits {
    val usual = Limits()
    return Limits(
        newPerDay = row["new_per_day"]?.jsonPrimitive?.int ?: usual.newPerDay,
        maxReviews = row["max_reviews"]?.jsonPrimitive?.int ?: usual.maxReviews,
        maxInterval = row["max_interval"]?.jsonPrimitive?.int ?: usual.maxInterval,
        paused = row["paused"]?.jsonPrimitive?.boolean ?: usual.paused,
    )
}
