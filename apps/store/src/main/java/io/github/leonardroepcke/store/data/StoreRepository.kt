package io.github.leonardroepcke.store.data

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import io.github.leonardroepcke.moss.net.Http
import io.github.leonardroepcke.moss.net.Reply
import io.github.leonardroepcke.store.core.Entry
import io.github.leonardroepcke.store.core.Listing
import io.github.leonardroepcke.store.core.Release
import io.github.leonardroepcke.store.core.Work
import io.github.leonardroepcke.store.core.newestRelease
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

class StoreRepository(private val context: Context) {
    private val listings = parseCatalog(context.assets.open("apps.json").use { it.readBytes().decodeToString() })
    private val etags = context.getSharedPreferences("etags", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(listings.map { Entry(it, installedVersion(it), cachedRelease(it)) })

    val entries: StateFlow<List<Entry>> = current.asStateFlow()

    fun entry(packageName: String): Entry? = current.value.firstOrNull { it.listing.packageName == packageName }

    fun setWork(packageName: String, work: Work?) = change { if (it.listing.packageName == packageName) it.copy(work = work) else it }

    fun readInstalled() = change { it.copy(installed = installedVersion(it.listing)) }

    suspend fun refresh(): Boolean = withContext(Dispatchers.IO) {
        val answered = coroutineScope { listings.map { it.repo }.distinct().map { repo -> async { fetch(repo) } }.awaitAll() }
        val releases = listings.associateWith(::cachedRelease)
        change { it.copy(release = releases[it.listing], installed = installedVersion(it.listing)) }
        answered.all { it }
    }

    private fun change(transform: (Entry) -> Entry) = current.update { entries -> entries.map(transform) }

    private fun fetch(repo: String): Boolean = try {
        val file = cacheFile(repo)
        val reply = Http.text("https://api.github.com/repos/$repo/releases?per_page=50", etags.getString(repo, null)?.takeIf { file.exists() })
        if (reply is Reply.Fresh) {
            file.writeText(reply.text)
            etags.edit().putString(repo, reply.etag).apply()
        }
        true
    } catch (error: IOException) {
        Log.w("Store", "Could not read the releases of $repo", error)
        false
    }

    private fun cachedRelease(listing: Listing): Release? {
        val file = cacheFile(listing.repo)
        return if (file.exists()) newestRelease(parseReleases(file.readText()), listing.tagPrefix) else null
    }

    private fun cacheFile(repo: String) = File(context.filesDir, "${repo.replace('/', '_')}.json")

    private fun installedVersion(listing: Listing): String? = try {
        context.packageManager.getPackageInfo(listing.packageName, 0).versionName
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}
