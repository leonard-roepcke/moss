package io.github.leonardroepcke.maps.data

import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.leonardroepcke.maps.BuildConfig
import io.github.leonardroepcke.maps.core.Region
import io.github.leonardroepcke.maps.core.RegionFile
import io.github.leonardroepcke.maps.core.Tile
import io.github.leonardroepcke.maps.core.corridor
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request

private const val PARALLEL = 4
private const val MAX_BYTES = 50_000_000L
private const val BUFFER_BYTES = 1 shl 16

data class Download(val key: String, val name: String, val share: Float = 0f, val failed: Boolean = false)

class Downloads(
    private val context: Context,
    private val scope: CoroutineScope,
    private val regions: Regions,
    private val trips: Trips,
    private val online: Online,
) {
    private val state = MutableStateFlow<Map<String, Download>>(emptyMap())
    private val jobs = mutableMapOf<String, Job>()
    private val turn = Mutex()
    val all: StateFlow<Map<String, Download>> = state.asStateFlow()

    fun region(region: Region) = start("region-${region.id}", region.name) { report -> loadRegion(region, report) }

    fun trip(trip: Trip) = start("trip-${trip.id}", trip.to.name) { report -> loadTrip(trip, report) }

    fun cancel(key: String) {
        jobs.remove(key)?.cancel()
        state.update { it - key }
    }

    private fun start(key: String, name: String, work: suspend ((Float) -> Unit) -> Unit) {
        if (state.value[key]?.failed == false) return
        state.update { it + (key to Download(key, name)) }
        context.startForegroundService(Intent(context, DownloadService::class.java))
        jobs[key] = scope.launch(Dispatchers.IO) {
            try {
                turn.withLock { work { share -> state.update { old -> if (key in old) old + (key to Download(key, name, share)) else old } } }
                state.update { it - key }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("Maps", "Download failed", error)
                state.update { if (key in it) it + (key to Download(key, name, failed = true)) else it }
            }
        }
    }

    private suspend fun loadRegion(region: Region, report: (Float) -> Unit) {
        val folder = File(context.cacheDir, "download-${region.id}-${region.version}").apply { mkdirs() }
        if (folder.usableSpace < region.size + region.files.sumOf { it.unpacked }) throw IOException("Not enough space")
        var before = 0L
        val names = listOf("map", "search", "routing")
        region.files.zip(names).forEach { (file, name) ->
            val raw = File(folder, file.file)
            fetch(file, raw) { done -> report((before + done).toFloat() / region.size) }
            before += file.size
            unpack(raw, File(folder, name))
        }
        val prepared = File(regions.home.parentFile, "prepared-${region.id}").apply { deleteRecursively() }.apply { mkdirs() }
        names.forEach { name -> move(File(folder, name), File(prepared, name)) }
        folder.deleteRecursively()
        regions.install(region, prepared)
    }

    private suspend fun fetch(file: RegionFile, target: File, report: (Long) -> Unit) {
        if (target.length() < file.size) receive(file, target, report)
        if (sha256(target) != file.sha256) {
            target.delete()
            throw IOException("${file.file} arrived damaged")
        }
    }

    private suspend fun receive(file: RegionFile, target: File, report: (Long) -> Unit) {
        val request = Request.Builder().url(BuildConfig.CATALOGUE.substringBeforeLast('/') + "/" + file.file)
        if (target.length() > 0) request.header("Range", "bytes=${target.length()}-")
        online.client.newCall(request.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("The server answered ${response.code}")
            val resumed = response.code == 206
            val start = if (resumed) target.length() else 0L
            val source = response.body?.byteStream() ?: throw IOException("Empty answer")
            FileOutputStream(target, resumed).use { sink -> copy(source, sink) { report(start + it) } }
        }
    }

    private suspend fun copy(source: InputStream, sink: FileOutputStream, report: (Long) -> Unit) {
        val buffer = ByteArray(BUFFER_BYTES)
        var done = 0L
        var count = source.read(buffer)
        while (count >= 0) {
            coroutineContext.ensureActive()
            sink.write(buffer, 0, count)
            done += count
            report(done)
            count = source.read(buffer)
        }
    }

    private fun unpack(raw: File, target: File) {
        if (!raw.name.endsWith(".gz")) {
            move(raw, target)
            return
        }
        GZIPInputStream(FileInputStream(raw), BUFFER_BYTES).use { source -> target.outputStream().use { source.copyTo(it, BUFFER_BYTES) } }
        raw.delete()
    }

    private fun move(from: File, to: File) {
        if (!from.renameTo(to)) throw IOException("${from.name} could not be moved")
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_BYTES)
        file.inputStream().use { source -> generateSequence { source.read(buffer).takeIf { it >= 0 } }.forEach { digest.update(buffer, 0, it) } }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private suspend fun loadTrip(trip: Trip, report: (Float) -> Unit) {
        val tiles = corridor(trip.route.points)
        var bytes = 0L
        tiles.chunked(PARALLEL).forEachIndexed { i, group ->
            val loaded = coroutineScope { group.map { tile -> async(Dispatchers.IO) { tile to tileData(tile) } }.awaitAll() }
            loaded.forEach { (tile, data) ->
                trips.keep(trip.id, tile, data)
                bytes += data?.size ?: 0
            }
            if (bytes > MAX_BYTES) throw IOException("The route is too long for one download")
            report((i + 1f) * PARALLEL / tiles.size)
        }
        trips.finish(trip.id)
    }

    private fun tileData(tile: Tile): ByteArray? = trips.tile(tile) ?: online.tile(tile).use { response ->
        when {
            response.isSuccessful -> response.body?.bytes()
            response.code == 404 -> null
            else -> throw IOException("The map server answered ${response.code}")
        }
    }
}
