package io.github.leonardroepcke.files.data

import android.content.Context
import android.os.Build
import android.os.FileObserver
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.MediaStore
import android.util.AtomicFile
import android.util.Log
import io.github.leonardroepcke.files.core.Entry
import io.github.leonardroepcke.files.core.Folder
import io.github.leonardroepcke.files.core.Item
import io.github.leonardroepcke.files.core.Order
import io.github.leonardroepcke.files.core.SearchTable
import io.github.leonardroepcke.files.core.SortBy
import io.github.leonardroepcke.files.core.arrange
import io.github.leonardroepcke.files.core.guessEntry
import io.github.leonardroepcke.files.core.isInside
import io.github.leonardroepcke.files.core.isInternal
import io.github.leonardroepcke.files.core.parentOf
import io.github.leonardroepcke.files.disk.FolderIndex
import io.github.leonardroepcke.files.disk.Trash
import io.github.leonardroepcke.files.disk.indexOf
import io.github.leonardroepcke.files.disk.readFolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val LOG = "Files"
private const val GUESS_FROM = 500
private const val ARRANGE_AT_ONCE = 400
private const val RECENT = 30
private const val WATCHED = FileObserver.CREATE or FileObserver.DELETE or FileObserver.MOVED_FROM or
    FileObserver.MOVED_TO or FileObserver.CLOSE_WRITE

class Arranged(val source: Folder, val order: Order, val entries: List<Entry>)

@OptIn(FlowPreview::class)
class Library(private val context: Context, private val scope: CoroutineScope) {
    private val index = FolderIndex()
    private val file = AtomicFile(File(context.noBackupFilesDir, "index.bin"))
    private val recentFile = AtomicFile(File(context.noBackupFilesDir, "recent.bin"))
    private val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val version = MutableStateFlow(0L)
    private val arranged = ConcurrentHashMap<String, Arranged>()
    private val scanning = Mutex()
    private val loading: Job
    private val currentOrder = MutableStateFlow(readOrder())
    private val currentVolumes = MutableStateFlow(emptyList<Volume>())
    private val currentTable = MutableStateFlow<SearchTable?>(null)
    private val currentRecent = MutableStateFlow<List<Item>?>(null)

    val order: StateFlow<Order> = currentOrder.asStateFlow()
    val volumes: StateFlow<List<Volume>> = currentVolumes.asStateFlow()
    val recent: StateFlow<List<Item>?> = currentRecent.asStateFlow()
    val table: StateFlow<SearchTable?> = currentTable.asStateFlow()
    val trash = Trash { path -> currentVolumes.value.map { it.path }.filter { path != it && isInside(path, it) }.maxByOrNull { it.length } }

    init {
        loading = scope.launch(Dispatchers.IO) { load() }
        scope.launch(Dispatchers.Default) {
            loading.join()
            version.collect {
                if (index.size > 0) derive()
                delay(400)
            }
        }
        scope.launch(Dispatchers.IO) { version.drop(1).debounce(3000).collectLatest { save() } }
        watchVolumes()
    }

    fun start() {
        scope.launch(Dispatchers.IO) { update() }
    }

    suspend fun update() = scanning.withLock {
        if (!hasFullAccess(context)) return@withLock
        loading.join()
        readVolumeList()
        val before = System.currentTimeMillis()
        editedFolders().forEach { refresh(it) }
        val roots = currentVolumes.value.map { it.path }
        index.scan(roots) { version.update { it + 1 } }
        version.update { it + 1 }
        settings.edit().putLong("scanned", before).apply()
        trash.eraseOlderThan(roots, before - TimeUnit.DAYS.toMillis(TRASH_DAYS))
    }

    suspend fun updateAndSave() {
        update()
        save()
    }

    fun setOrder(next: Order) {
        currentOrder.value = next
        settings.edit().putString("sort", next.by.name).putBoolean("reversed", next.reversed).putBoolean("hidden", next.showHidden).apply()
    }

    private fun readOrder() = Order(
        SortBy.entries.firstOrNull { it.name == settings.getString("sort", null) } ?: SortBy.NAME,
        settings.getBoolean("reversed", false),
        settings.getBoolean("hidden", false),
    )

    fun arrangedNow(path: String): Arranged? {
        val folder = index[path] ?: return null
        val order = currentOrder.value
        val known = arranged[path]
        if (known != null && known.source === folder && known.order == order) return known
        return if (folder.entries.size <= ARRANGE_AT_ONCE) arrangeFolder(path, folder, order) else null
    }

    fun shownIn(path: String): List<Item> = arranged[path]?.entries.orEmpty().map { Item(path, it) }

    fun observe(path: String): Flow<Arranged> = combine(version, currentOrder) { _, order -> index[path] to order }
        .distinctUntilChanged { old, new -> old.first === new.first && old.second == new.second }
        .conflate()
        .map { (folder, order) -> folder?.let { arrangedNow(path) ?: arrangeFolder(path, it, order) } }
        .filterNotNull()
        .flowOn(Dispatchers.Default)

    private fun arrangeFolder(path: String, folder: Folder, order: Order): Arranged {
        val result = Arranged(folder, order, arrange(folder.entries, order))
        if (arranged.size > 200) arranged.clear()
        arranged[path] = result
        return result
    }

    fun refresh(path: String) {
        if (index[path] == null) guess(path)
        val known = index[path]
        val started = System.nanoTime()
        val next = readFolder(path)
        if (next.entries.size > GUESS_FROM) Log.i(LOG, "Read ${next.entries.size} entries in ${(System.nanoTime() - started) / 1_000_000} ms")
        val same = known != null && known.modified == next.modified && known.readable == next.readable && known.entries == next.entries
        if (same) return
        index[path] = next
        version.update { it + 1 }
    }

    private fun guess(path: String) {
        val names = File(path).list() ?: return
        if (names.size < GUESS_FROM) return
        index[path] = Folder(-1, names.filterNot(::isInternal).map(::guessEntry))
        version.update { it + 1 }
    }

    fun prepare(paths: List<String>) {
        paths.forEach { path ->
            val folder = index[path] ?: readFolder(path).also { index[path] = it }
            val order = currentOrder.value
            val known = arranged[path]
            if (known?.source !== folder || known.order != order) arrangeFolder(path, folder, order)
        }
    }

    suspend fun follow(path: String) {
        val events = callbackFlow {
            val observer = object : FileObserver(File(path), WATCHED) {
                override fun onEvent(event: Int, name: String?) {
                    if (name == null || !isInternal(name)) trySend(Unit)
                }
            }
            observer.startWatching()
            trySend(Unit)
            awaitClose { observer.stopWatching() }
        }
        events.conflate().flowOn(Dispatchers.IO).collect {
            val started = System.nanoTime()
            withContext(Dispatchers.IO) { refresh(path) }
            delay(maxOf(200, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) * 4))
        }
    }

    fun dropNow(paths: Collection<String>) {
        index.drop(paths)
        version.update { it + 1 }
    }

    fun refreshParents(paths: Collection<String>) = paths.map(::parentOf).distinct().forEach(::refresh)

    private fun derive() {
        val table = SearchTable(index.snapshot())
        currentTable.value = table
        val next = table.recent(RECENT)
        if (next == currentRecent.value) return
        currentRecent.value = next
        write(recentFile, indexOf(next))
    }

    private fun load() {
        currentRecent.value = FolderIndex().also { read(recentFile, it) }.takeIf { it.size > 0 }?.let { SearchTable(it.snapshot()).recent(RECENT) }
        read(file, index)
        if (hasFullAccess(context)) readVolumeList()
        version.update { it + 1 }
    }

    private fun read(from: AtomicFile, into: FolderIndex) {
        try {
            from.openRead().use { into.read(it.buffered(1 shl 16)) }
        } catch (_: FileNotFoundException) {
            Log.i(LOG, "No index yet")
        } catch (error: IOException) {
            Log.w(LOG, "Index is unreadable, building a new one", error)
        }
    }

    private fun save() = write(file, index)

    @Synchronized
    private fun write(file: AtomicFile, index: FolderIndex) {
        val stream = file.startWrite()
        try {
            val buffered = stream.buffered(1 shl 16)
            index.write(buffered)
            buffered.flush()
            file.finishWrite(stream)
        } catch (error: IOException) {
            Log.w(LOG, "Index was not saved", error)
            file.failWrite(stream)
        }
    }

    private fun readVolumeList() {
        val next = readVolumes(context)
        val gone = currentVolumes.value.map { it.path } - next.map { it.path }.toSet()
        gone.forEach(index::forget)
        currentVolumes.value = next
        version.update { it + 1 }
    }

    private fun watchVolumes() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val callback = object : StorageManager.StorageVolumeCallback() {
            override fun onStateChanged(volume: StorageVolume) = start()
        }
        context.getSystemService(StorageManager::class.java).registerStorageVolumeCallback(context.mainExecutor, callback)
    }

    @Suppress("DEPRECATION")
    private fun editedFolders(): Set<String> {
        val since = settings.getLong("scanned", 0)
        if (since == 0L) return emptySet()
        val column = MediaStore.Files.FileColumns.DATA
        val condition = "${MediaStore.Files.FileColumns.DATE_MODIFIED} >= ?"
        val seconds = (since / 1000 - 5).toString()
        val source = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val found = mutableSetOf<String>()
        context.contentResolver.query(source, arrayOf(column), condition, arrayOf(seconds), null)?.use { rows ->
            while (rows.moveToNext()) rows.getString(0)?.let { found += parentOf(it) }
        }
        return found.filter { index[it] != null && !it.contains("/.moss-trash") }.toSet()
    }

    companion object {
        const val TRASH_DAYS = 30L
    }
}
