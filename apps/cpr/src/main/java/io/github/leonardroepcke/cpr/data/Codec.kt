package io.github.leonardroepcke.cpr.data

import io.github.leonardroepcke.cpr.core.SessionRecord
import io.github.leonardroepcke.cpr.core.Step
import io.github.leonardroepcke.cpr.core.Totals
import io.github.leonardroepcke.cpr.core.modeOf
import org.json.JSONArray
import org.json.JSONObject

fun encodeRecords(records: List<SessionRecord>): String = JSONArray(records.map(::encodeRecord)).toString()

fun decodeRecords(text: String): List<SessionRecord> = JSONArray(text).rows().map(::decodeRecord)

private fun JSONArray.rows(): List<JSONObject> = List(length(), ::getJSONObject)

private fun encodeRecord(record: SessionRecord) = JSONObject()
    .put("startedAt", record.startedAt)
    .put("millis", record.millis)
    .put("compressions", record.totals.compressions)
    .put("breaths", record.totals.breaths)
    .put("cycles", record.totals.cycles)
    .put("finished", record.finished)
    .put("steps", JSONArray(record.steps.map { JSONObject().put("at", it.atMillis).put("mode", it.mode.key) }))

private fun decodeRecord(row: JSONObject) = SessionRecord(
    startedAt = row.getLong("startedAt"),
    millis = row.getLong("millis"),
    totals = Totals(row.getLong("compressions"), row.getLong("breaths"), row.getLong("cycles")),
    steps = row.getJSONArray("steps").rows().map { Step(it.getLong("at"), modeOf(it.getString("mode"))) },
    finished = row.getBoolean("finished"),
)
