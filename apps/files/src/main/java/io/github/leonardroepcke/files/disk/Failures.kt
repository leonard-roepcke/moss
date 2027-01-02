package io.github.leonardroepcke.files.disk

import io.github.leonardroepcke.files.core.UnsafeArchive
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.NoSuchFileException
import java.util.zip.ZipException

fun folderOf(file: File): File = file.parentFile ?: throw IOException("No parent: ${file.path}")

fun makeFolder(folder: File) {
    if (!folder.isDirectory && !folder.mkdirs()) throw IOException("EACCES: ${folder.path}")
}

enum class Reason { FULL, GONE, DENIED, CHANGED, DAMAGED_COPY, BAD_ARCHIVE, UNSAFE_ARCHIVE, INTO_ITSELF, OTHER }

data class Failure(val path: String, val reason: Reason)

data class Outcome(val done: Int = 0, val failures: List<Failure> = emptyList(), val stopped: Boolean = false)

class Stopped : Exception("Stopped by the user")
class NoSpace : Exception("Not enough space")
class SourceChanged(path: String) : Exception("Changed while moving: $path")
class DamagedCopy(path: String) : Exception("The copy differs: $path")

fun reasonOf(error: Exception): Reason {
    val text = error.message.orEmpty()
    return when {
        error is NoSpace || "ENOSPC" in text || "No space left" in text -> Reason.FULL
        error is SourceChanged -> Reason.CHANGED
        error is DamagedCopy -> Reason.DAMAGED_COPY
        error is UnsafeArchive || "Invalid zip entry path" in text -> Reason.UNSAFE_ARCHIVE
        error is ZipException -> Reason.BAD_ARCHIVE
        error is AccessDeniedException || listOf("EACCES", "EPERM", "EROFS", "Read-only").any { it in text } -> Reason.DENIED
        error is NoSuchFileException || error is FileNotFoundException -> Reason.GONE
        else -> Reason.OTHER
    }
}

class Meter(private val stopped: () -> Boolean = { false }, private val onProgress: (Long, String) -> Unit = { _, _ -> }) {
    private var done = 0L
    private var name = ""

    fun begin(next: String) {
        name = next
        add(0)
    }

    fun add(bytes: Long) {
        if (stopped()) throw Stopped()
        done += bytes
        onProgress(done, name)
    }
}
