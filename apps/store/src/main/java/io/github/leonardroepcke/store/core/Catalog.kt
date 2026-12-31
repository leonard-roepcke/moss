package io.github.leonardroepcke.store.core

data class Listing(
    val name: String,
    val summary: String,
    val packageName: String,
    val repo: String,
    val signer: String,
    val tagPrefix: String = "v",
)

data class Release(val version: String, val apkUrl: String, val sha256: String?, val bytes: Long, val notes: String)

data class Published(val tag: String, val draft: Boolean, val prerelease: Boolean, val notes: String, val files: List<PublishedFile>)

data class PublishedFile(val name: String, val url: String, val sha256: String?, val bytes: Long)

sealed interface Work {
    data class Loading(val part: Float) : Work

    data object Installing : Work

    data class Failed(val reason: String) : Work
}

data class Entry(val listing: Listing, val installed: String? = null, val release: Release? = null, val work: Work? = null) {
    val updatable: Boolean get() = installed != null && release != null && isNewer(release.version, installed)
    val busy: Boolean get() = work is Work.Loading || work is Work.Installing
}

private fun parts(version: String): List<Int> = version.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

private val byVersion = Comparator<String> { left, right ->
    val (first, second) = parts(left) to parts(right)
    (0 until maxOf(first.size, second.size))
        .map { first.getOrElse(it) { 0 }.compareTo(second.getOrElse(it) { 0 }) }
        .firstOrNull { it != 0 } ?: 0
}

fun isNewer(candidate: String, installed: String): Boolean = byVersion.compare(candidate, installed) > 0

fun newestRelease(published: List<Published>, tagPrefix: String): Release? = published
    .filter { !it.draft && !it.prerelease && it.tag.startsWith(tagPrefix) }
    .filter { it.tag.removePrefix(tagPrefix).firstOrNull()?.isDigit() == true }
    .mapNotNull { release ->
        release.files.firstOrNull { it.name.endsWith(".apk") }
            ?.let { Release(release.tag.removePrefix(tagPrefix), it.url, it.sha256, it.bytes, release.notes) }
    }
    .maxWithOrNull { left, right -> byVersion.compare(left.version, right.version) }

fun sorted(entries: List<Entry>): List<Entry> =
    entries.sortedWith(compareBy({ !it.updatable }, { it.installed == null }, { it.listing.name.lowercase() }))
