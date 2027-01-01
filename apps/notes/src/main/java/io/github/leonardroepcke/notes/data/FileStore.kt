package io.github.leonardroepcke.notes.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import io.github.leonardroepcke.notes.core.OpenedFile
import io.github.leonardroepcke.notes.core.office.FileProblem
import io.github.leonardroepcke.notes.core.office.Problem
import io.github.leonardroepcke.notes.core.office.kindOf
import io.github.leonardroepcke.notes.core.office.nameWithExtension
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Saved { TO_SOURCE, AS_COPY }

class FileStore(private val context: Context, private val notes: NotesRepository) {
    private val resolver: ContentResolver = context.contentResolver
    private val folder = File(context.filesDir, "files").apply { mkdirs() }
    private val inbox = File(context.cacheDir, "inbox").apply { mkdirs() }

    fun work(id: Long) = File(folder, "$id/work")

    fun first(id: Long) = File(folder, "$id/first")

    suspend fun open(uri: Uri): OpenedFile = withContext(notes.disk) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority == "${context.packageName}.files") throw FileProblem(Problem.UNREADABLE)
        val arrived = File(inbox, UUID.randomUUID().toString())
        try {
            val hash = receive(uri, arrived)
            register(uri, arrived, hash)
        } finally {
            arrived.delete()
        }
    }

    private fun receive(uri: Uri, target: File): String = try {
        val stream = resolver.openInputStream(uri) ?: throw FileProblem(Problem.UNREADABLE)
        stream.use { input -> target.outputStream().use { copyHashed(input, it) } }
    } catch (error: SecurityException) {
        Log.w("Notes", "No access to the file", error)
        throw FileProblem(Problem.UNREADABLE)
    } catch (error: IllegalStateException) {
        Log.w("Notes", "The other app did not answer", error)
        throw FileProblem(Problem.UNREADABLE)
    }

    private fun register(uri: Uri, arrived: File, hash: String): OpenedFile {
        val kind = kindOf(arrived)
        val source = uri.toString()
        keepAccess(uri)
        val known = notes.shelf.value.files.firstOrNull { it.sourceHash == hash && (it.source == source || it.source == null) }
            ?: notes.shelf.value.files.firstOrNull { it.source == source }
        if (known != null &&
            known.sourceHash == hash
        ) {
            return known.copy(modified = System.currentTimeMillis(), source = source).also { file -> notes.change { it.with(file) } }
        }
        if (known != null && known.isEdited) notes.change { it.with(known.copy(source = null)) }
        val id = if (known != null && !known.isEdited) known.id else notes.newId()
        val target = work(id)
        target.parentFile?.mkdirs()
        if (first(id).exists()) first(id).delete()
        arrived.copyTo(first(id))
        moveOver(arrived, target)
        val name = nameWithExtension(nameOf(uri), kind)
        val file = OpenedFile(id, name, kind, System.currentTimeMillis(), known?.pinned ?: false, source, hash, hash, stampOf(uri))
        notes.change { it.with(file) }
        return file
    }

    private fun keepAccess(uri: Uri) {
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        if (!keepAccess(uri, read or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)) keepAccess(uri, read)
    }

    private fun keepAccess(uri: Uri, access: Int): Boolean = try {
        resolver.takePersistableUriPermission(uri, access)
        true
    } catch (_: SecurityException) {
        false
    }

    private fun nameOf(uri: Uri): String {
        val found = try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (error: IllegalArgumentException) {
            Log.w("Notes", "The file has no name", error)
            null
        }
        return found ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty()
    }

    private fun stampOf(uri: Uri): String = try {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use {
            if (it.moveToFirst()) "${it.getString(0)}-${it.getString(1)}" else null
        }.orEmpty()
    } catch (_: SecurityException) {
        ""
    } catch (_: IllegalArgumentException) {
        ""
    }

    suspend fun refresh(id: Long): OpenedFile? = withContext(notes.disk) {
        val file = notes.shelf.value.file(id)
        val uri = file?.source?.let(Uri::parse)
        val stamp = uri?.let(::stampOf).orEmpty()
        if (file == null || uri == null || stamp.isEmpty() || stamp == file.stamp) return@withContext file
        val arrived = File(inbox, UUID.randomUUID().toString())
        try {
            val hash = receive(uri, arrived)
            when {
                hash == file.sourceHash -> file.copy(stamp = stamp).also { next -> notes.change { it.with(next) } }
                file.isEdited -> file.copy(source = null).also { next -> notes.change { it.with(next) } }
                else -> register(uri, arrived, hash)
            }
        } catch (error: IOException) {
            Log.w("Notes", "The original could not be compared", error)
            file
        } finally {
            arrived.delete()
        }
    }

    suspend fun restoreFirst(id: Long) = withContext(notes.disk) { commit(id, first(id).copyTo(fresh(id), overwrite = true)) }

    fun fresh(id: Long): File = File(folder, "$id/fresh").also { it.delete() }

    fun commit(id: Long, fresh: File) {
        FileOutputStream(fresh, true).use { it.fd.sync() }
        val hash = hashOf(fresh)
        moveOver(fresh, work(id))
        notes.change { shelf -> shelf.file(id)?.let { shelf.with(it.copy(workHash = hash, modified = System.currentTimeMillis())) } ?: shelf }
    }

    fun canWriteSource(file: OpenedFile): Boolean {
        val uri = file.source?.let(Uri::parse) ?: return false
        val granted =
            context.checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_WRITE_URI_PERMISSION) ==
                PackageManager.PERMISSION_GRANTED
        return granted && (!DocumentsContract.isDocumentUri(context, uri) || supportsWriting(uri))
    }

    private fun supportsWriting(uri: Uri): Boolean = try {
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use {
            it.moveToFirst() && it.getInt(0) and DocumentsContract.Document.FLAG_SUPPORTS_WRITE != 0
        } ?: false
    } catch (error: SecurityException) {
        Log.w("Notes", "The original is not reachable", error)
        false
    } catch (error: IllegalArgumentException) {
        Log.w("Notes", "The original is gone", error)
        false
    }

    fun pushToSource(id: Long): Saved {
        val file = notes.shelf.value.file(id) ?: return Saved.AS_COPY
        if (!file.isEdited) return if (canWriteSource(file)) Saved.TO_SOURCE else Saved.AS_COPY
        if (!canWriteSource(file)) return Saved.AS_COPY
        val uri = Uri.parse(file.source)
        val before = File(folder, "$id/before")
        return try {
            if (receive(uri, before) != file.sourceHash) throw IOException("The original was changed by another app")
            overwrite(uri, work(id), file.workHash, before)
            notes.change { shelf -> shelf.file(id)?.let { shelf.with(it.copy(sourceHash = file.workHash, stamp = stampOf(uri))) } ?: shelf }
            Saved.TO_SOURCE
        } catch (error: IOException) {
            Log.w("Notes", "Changes stay in the copy", error)
            notes.change { shelf -> shelf.file(id)?.let { shelf.with(it.copy(source = null)) } ?: shelf }
            Saved.AS_COPY
        } finally {
            before.delete()
        }
    }

    private fun overwrite(uri: Uri, content: File, hash: String, before: File) {
        try {
            writeTo(uri, content)
            if (receive(uri, File(inbox, "check")) != hash) throw IOException("The original was not written completely")
        } catch (error: IOException) {
            writeTo(uri, before)
            throw error
        }
    }

    private fun writeTo(uri: Uri, content: File) {
        val stream = try {
            resolver.openOutputStream(uri, "wt")
        } catch (error: SecurityException) {
            throw IOException("The original is read-only", error)
        }
        (stream ?: throw IOException("The original cannot be written")).use { out -> content.inputStream().use { it.copyTo(out) } }
    }

    suspend fun export(id: Long, target: Uri) = withContext(notes.disk) { writeTo(target, work(id)) }

    fun shareCopy(file: OpenedFile): File {
        val target = File(context.cacheDir, "share/${file.id}/${file.name}")
        target.parentFile?.mkdirs()
        return work(file.id).copyTo(target, overwrite = true)
    }

    fun remove(file: OpenedFile) = notes.change { it.without(file.id) }

    fun restore(file: OpenedFile) = notes.change { it.with(file) }

    fun cleanUp() {
        notes.scope.launch {
            val used = notes.shelf.value.files.mapTo(HashSet()) { "${it.id}" }
            folder.listFiles().orEmpty().filter { it.name !in used }.forEach { it.deleteRecursively() }
            inbox.listFiles().orEmpty().forEach { it.delete() }
            File(context.cacheDir, "share").deleteRecursively()
        }
    }
}
