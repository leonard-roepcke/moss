package io.github.leonardroepcke.store.data

import io.github.leonardroepcke.store.core.Listing
import io.github.leonardroepcke.store.core.Published
import io.github.leonardroepcke.store.core.PublishedFile
import org.json.JSONArray
import org.json.JSONObject

private fun JSONArray.objects(): List<JSONObject> = List(length(), ::getJSONObject)

fun parseCatalog(text: String): List<Listing> = JSONArray(text).objects().map { row ->
    Listing(
        name = row.getString("name"),
        summary = row.getString("summary"),
        packageName = row.getString("package"),
        repo = row.getString("repo"),
        signer = row.getString("signer"),
        tagPrefix = row.optString("tagPrefix", "v"),
    )
}

fun parseReleases(text: String): List<Published> = JSONArray(text).objects().map { row ->
    Published(
        tag = row.getString("tag_name"),
        draft = row.getBoolean("draft"),
        prerelease = row.getBoolean("prerelease"),
        notes = if (row.isNull("body")) "" else row.getString("body"),
        files = row.getJSONArray("assets").objects().map(::parseFile),
    )
}

private fun parseFile(row: JSONObject) = PublishedFile(
    name = row.getString("name"),
    url = row.getString("browser_download_url"),
    sha256 = if (row.isNull("digest")) null else row.getString("digest").removePrefix("sha256:"),
    bytes = row.getLong("size"),
)
