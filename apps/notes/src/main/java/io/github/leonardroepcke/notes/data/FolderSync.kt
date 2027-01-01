package io.github.leonardroepcke.notes.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import io.github.leonardroepcke.notes.core.SyncStep
import io.github.leonardroepcke.notes.core.conflictName
import io.github.leonardroepcke.notes.core.planSync
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class SyncState(val folder: String? = null, val failed: Boolean = false)

private class Remote(val uri: Uri, val stamp: String)

class FolderSync(private val context: Context, private val folder: File) {
    private val settings = context.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val memory = File(context.filesDir, "sync.json")

    val state = MutableStateFlow(SyncState(settings.getString("name", null)))

    private val tree: Uri? get() = settings.getString("tree", null)?.let(Uri::parse)

    fun choose(uri: String?) {
        tree?.let { old -> forget(old) }
        memory.delete()
        if (uri == null) {
            settings.edit().clear().apply()
            state.value = SyncState()
            return
        }
        val chosen = Uri.parse(uri)
        context.contentResolver.takePersistableUriPermission(chosen, ACCESS)
        val name = DocumentsContract.getTreeDocumentId(chosen).substringAfter(':').ifEmpty { "/" }
        settings.edit().putString("tree", uri).putString("name", name).apply()
        state.value = SyncState(name)
    }

    private fun forget(old: Uri) = try {
        context.contentResolver.releasePersistableUriPermission(old, ACCESS)
    } catch (error: SecurityException) {
        Log.w("Notes", "The old folder was already gone", error)
    }

    fun run(held: Set<String>): Boolean {
        val root = tree ?: return false
        return try {
            synchronize(root, held).also { state.value = state.value.copy(failed = false) }
        } catch (error: IOException) {
            fail(error)
        } catch (error: SecurityException) {
            fail(error)
        } catch (error: IllegalArgumentException) {
            fail(error)
        }
    }

    private fun fail(error: Exception): Boolean {
        Log.w("Notes", "The notes folder could not be synced", error)
        state.value = state.value.copy(failed = true)
        return false
    }

    private fun synchronize(root: Uri, held: Set<String>): Boolean {
        val remotes = list(root)
        val saved = readMemory()
        if (remotes.isEmpty() && saved.isNotEmpty()) throw IOException("The folder is suddenly empty")
        val there = remotes.mapValues { (name, remote) -> saved[name]?.takeIf { it.first == remote.stamp }?.second ?: hash(remote.uri) }
        val here = folder.listFiles { file -> file.name.endsWith(".md") && !file.name.startsWith(".") }.orEmpty().associate { it.name to hashOf(it) }
        val steps = planSync(here, there, saved.mapValues { it.value.second }).filterNot { it.name in held }
        if (steps.isEmpty()) return false
        steps.forEach { apply(it, root, remotes, here.keys + there.keys) }
        val after = list(root)
        val kept = held.mapNotNull { name -> saved[name]?.let { name to it } }
        remember(
            after.filterKeys { it !in held }.mapValues { (name, remote) ->
                remote.stamp to File(folder, name).takeIf(File::exists)?.let(::hashOf).orEmpty()
            } +
                kept
        )
        return steps.any { it is SyncStep.Pull || it is SyncStep.DeleteHere || it is SyncStep.KeepBoth }
    }

    private fun apply(step: SyncStep, root: Uri, remotes: Map<String, Remote>, taken: Set<String>) {
        val local = File(folder, step.name)
        val remote = remotes[step.name]
        when (step) {
            is SyncStep.Push -> push(local, remote?.uri ?: create(root, step.name))
            is SyncStep.Pull -> remote?.let { pull(it.uri, local) }
            is SyncStep.DeleteHere -> local.renameTo(File(folder.parentFile, "trash/${step.name}"))
            is SyncStep.DeleteThere -> remote?.let { DocumentsContract.deleteDocument(context.contentResolver, it.uri) }
            is SyncStep.KeepBoth -> remote?.let { found ->
                val other = File(folder, conflictName(step.name, taken))
                local.copyTo(other)
                push(other, create(root, other.name))
                pull(found.uri, local)
            }
            is SyncStep.Same -> Unit
        }
    }

    private fun push(local: File, target: Uri) {
        val stream = context.contentResolver.openOutputStream(target, "wt") ?: throw IOException("${local.name} cannot be written")
        stream.use { out -> local.inputStream().use { it.copyTo(out) } }
        if (hash(target) != hashOf(local)) throw IOException("${local.name} was not written completely")
    }

    private fun pull(source: Uri, local: File) {
        val stream = context.contentResolver.openInputStream(source) ?: throw IOException("${local.name} cannot be read")
        writeSafely(local, stream.use { it.readBytes() })
    }

    private fun hash(uri: Uri): String = (context.contentResolver.openInputStream(uri) ?: throw IOException("A note cannot be read")).use(::hashOf)

    private fun create(root: Uri, name: String): Uri {
        val parent = DocumentsContract.buildDocumentUriUsingTree(root, DocumentsContract.getTreeDocumentId(root))
        val created = DocumentsContract.createDocument(context.contentResolver, parent, "application/octet-stream", name)
        return created ?: throw IOException("$name cannot be created")
    }

    private fun list(root: Uri): Map<String, Remote> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(root, DocumentsContract.getTreeDocumentId(root))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_SIZE)
        val cursor = context.contentResolver.query(children, columns, null, null, null) ?: throw IOException("The folder cannot be read")
        return cursor.use {
            generateSequence { it.takeIf { row -> row.moveToNext() } }.map { row ->
                row.getString(1).orEmpty() to
                    Remote(DocumentsContract.buildDocumentUriUsingTree(root, row.getString(0)), "${row.getLong(2)}-${row.getLong(3)}")
            }.filter { (name, _) -> name.endsWith(".md") && !name.startsWith(".") && '/' !in name }.toMap()
        }
    }

    private fun readMemory(): Map<String, Pair<String, String>> {
        if (!memory.exists()) return emptyMap()
        val root = JSONObject(memory.readText())
        return root.keys().asSequence().associateWith { name -> root.getJSONArray(name).let { it.getString(0) to it.getString(1) } }
    }

    private fun remember(entries: Map<String, Pair<String, String>>) {
        val root = JSONObject()
        entries.forEach { (name, entry) -> root.put(name, JSONArray(listOf(entry.first, entry.second))) }
        writeSafely(memory, root.toString().encodeToByteArray())
    }

    private companion object {
        const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
