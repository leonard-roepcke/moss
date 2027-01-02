package io.github.leonardroepcke.files.disk

import io.github.leonardroepcke.files.core.unfinishedPart
import java.io.File
import java.io.IOException

interface PartJournal {
    fun add(path: String)
    fun remove(path: String)
}

class Journal(private val folder: File) : PartJournal {
    override fun add(path: String) {
        makeFolder(folder)
        record(path).writeText(path)
    }

    override fun remove(path: String) {
        record(path).delete()
    }

    fun cleanUp(onFailure: (IOException) -> Unit = {}) = folder.listFiles().orEmpty().forEach { record ->
        try {
            unfinishedPart(record.name, record.readText())?.let { deleteTree(File(it)) }
            record.delete()
        } catch (error: IOException) {
            onFailure(error)
        }
    }

    private fun record(path: String) = File(folder, File(path).name)
}
