package io.github.leonardroepcke.gallery.data

import io.github.leonardroepcke.gallery.core.Album
import io.github.leonardroepcke.gallery.core.Library
import io.github.leonardroepcke.gallery.core.PhotoKey
import org.json.JSONArray
import org.json.JSONObject

fun encodeLibrary(library: Library): String = JSONObject()
    .put("version", 1)
    .put("photos", JSONArray(library.keys.values.map { JSONArray(listOf(it.id, it.name, it.size, it.taken)) }))
    .put("albums", JSONArray(library.albums.map { JSONObject().put("id", it.id).put("name", it.name).put("photos", JSONArray(it.photos)) }))
    .put("favourites", JSONArray(library.favourites))
    .put("hidden", JSONArray(library.hidden))
    .put("stacks", JSONArray(library.stacks.map { JSONArray(it) }))
    .put("apart", JSONArray(library.apart))
    .toString()

fun decodeLibrary(text: String): Library {
    val json = JSONObject(text)
    val keys = json.getJSONArray("photos").arrays().map { PhotoKey(it.getLong(0), it.getString(1), it.getLong(2), it.getLong(3)) }
    val albums = json.getJSONArray("albums")
    return Library(
        keys.associateBy { it.id },
        List(albums.length()) { albums.getJSONObject(it) }.map { Album(it.getLong("id"), it.getString("name"), it.getJSONArray("photos").longs()) },
        json.getJSONArray("favourites").longs().toSet(),
        json.getJSONArray("hidden").longs().toSet(),
        json.getJSONArray("stacks").arrays().map { it.longs() },
        json.getJSONArray("apart").longs().toSet(),
    )
}

private fun JSONArray.longs(): List<Long> = List(length()) { getLong(it) }

private fun JSONArray.arrays(): List<JSONArray> = List(length()) { getJSONArray(it) }
