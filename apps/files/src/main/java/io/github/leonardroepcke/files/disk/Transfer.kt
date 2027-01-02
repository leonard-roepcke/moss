package io.github.leonardroepcke.files.disk

import io.github.leonardroepcke.files.core.PART_PREFIX
import io.github.leonardroepcke.files.core.Step
import io.github.leonardroepcke.files.core.cleanName
import io.github.leonardroepcke.files.core.freeName
import io.github.leonardroepcke.files.core.isValidName
import io.github.leonardroepcke.files.core.safeParts
import io.github.leonardroepcke.files.core.stemOf
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

private const val RESERVE = 1024L * 1024

class Incoming(val name: String, val open: () -> InputStream)

class Transfer(
    private val trash: Trash,
    private val journal: PartJournal,
    private val freeSpace: (File) -> Long = { it.usableSpace },
    private val now: () -> Long = System::currentTimeMillis,
    private val canRename: (Step) -> Boolean = { true },
) {
    fun copy(steps: List<Step>, meter: Meter): Outcome = each(steps, { it.source }) { step ->
        copyStep(step, meter, check = false)
    }

    fun move(steps: List<Step>, meter: Meter): Outcome = each(steps, { it.source }) { step ->
        meter.begin(File(step.source).name)
        if (!canRename(step) || !moveByRename(step)) deleteCopied(copyStep(step, meter, check = true))
    }

    fun save(items: List<Incoming>, folder: File, meter: Meter): Outcome = each(items, { it.name }) { item ->
        meter.begin(item.name)
        withPart(folder) { part ->
            item.open().use { writeStream(it, part, meter, keepSafe = true, limit = room(folder)) }
            place(part, File(folder, cleanName(item.name, "file")), replace = false)
        }
    }

    fun erase(items: List<Trashed>, meter: Meter): Outcome = each(items, { it.original }) { item ->
        meter.begin(File(item.original).name)
        trash.erase(item, meter)
    }

    fun zip(sources: List<String>, target: File, meter: Meter): Outcome = each(listOf(target), { it.path }) {
        val folder = folderOf(target)
        withPart(folder) { part ->
            ZipOutputStream(FileOutputStream(part).buffered()).use { output -> sources.forEach { addToZip(output, File(it), meter) } }
            place(part, target, replace = false)
        }
    }

    fun unzip(archive: File, folder: File, meter: Meter): Outcome = each(listOf(archive), { it.path }) {
        openZip(archive).use { zip ->
            val entries = zip.entries().toList().map { it to safeParts(it.name) }
            if (entries.sumOf { (entry, _) -> maxOf(entry.size, 0) } > room(folder)) throw NoSpace()
            withPart(folder) { part ->
                extract(zip, entries, part, meter, room(folder))
                val single = part.listFiles()?.singleOrNull()?.takeIf { isValidName(it.name) }
                place(single ?: part, File(folder, single?.name ?: stemOf(archive.name)), replace = false)
            }
        }
    }

    private fun extract(zip: ZipFile, entries: List<Pair<ZipEntry, List<String>>>, part: File, meter: Meter, limit: Long) {
        var left = limit
        makeFolder(part)
        entries.forEach { (entry, parts) ->
            val target = parts.fold(part) { parent, name -> File(parent, name) }
            meter.begin(target.name)
            if (entry.isDirectory) {
                makeFolder(target)
            } else {
                makeFolder(folderOf(target))
                val free = File(target.parentFile, freeName(target.name, folder = false) { existsHere(File(target.parentFile, it)) })
                left -= zip.getInputStream(entry).use { writeStream(it, free, meter, keepSafe = false, limit = left).size }
                if (entry.time > 0) free.setLastModified(entry.time)
            }
        }
    }

    private fun openZip(archive: File): ZipFile = try {
        ZipFile(archive).also { zip -> zip.entries().asSequence().forEach { it.name } }
    } catch (error: IllegalArgumentException) {
        if (!Charset.isSupported("IBM437")) throw ZipException(error.message).initCause(error)
        ZipFile(archive, Charset.forName("IBM437"))
    }

    private fun addToZip(output: ZipOutputStream, source: File, meter: Meter) {
        val base = source.parentFile?.toPath() ?: return
        Files.walkFileTree(source.toPath(), object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(folder: Path, attributes: BasicFileAttributes): FileVisitResult {
                output.putNextEntry(entryOf(base.relativize(folder).toString() + "/", attributes))
                output.closeEntry()
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                if (!attributes.isRegularFile) return FileVisitResult.CONTINUE
                meter.begin(file.fileName.toString())
                output.putNextEntry(entryOf(base.relativize(file).toString(), attributes))
                file.toFile().inputStream().use { input -> pump(input, output, meter) }
                output.closeEntry()
                return FileVisitResult.CONTINUE
            }
        })
    }

    private fun entryOf(name: String, attributes: BasicFileAttributes) =
        ZipEntry(name).apply { time = attributes.lastModifiedTime().toMillis() }

    private fun pump(input: InputStream, output: ZipOutputStream, meter: Meter) {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return
            output.write(buffer, 0, count)
            meter.add(count.toLong())
        }
    }

    private fun copyStep(step: Step, meter: Meter, check: Boolean): List<Copied> {
        val target = File(step.target)
        val folder = folderOf(target)
        if (measure(listOf(step.source), meter).bytes > room(folder)) throw NoSpace()
        return withPart(folder) { part ->
            copyTree(File(step.source), part, meter, check).also {
                val placed = place(part, target, step.replace)
                if (check) syncFolders(placed)
            }
        }
    }

    private fun moveByRename(step: Step): Boolean = try {
        place(File(step.source), File(step.target), step.replace)
        true
    } catch (error: IOException) {
        if (!existsHere(File(step.source))) throw error
        false
    }

    private fun place(part: File, target: File, replace: Boolean): File {
        val folder = folderOf(target)
        val old = if (replace && existsHere(target)) trash.put(listOf(target.path), now()) else null
        old?.failures?.firstOrNull()?.let { throw IOException("EACCES: ${it.path}") }
        try {
            return moveToFree(part, folder, target.name)
        } catch (error: IOException) {
            old?.trashed?.forEach { trash.restore(it) }
            throw error
        }
    }

    private fun <Result> withPart(folder: File, work: (File) -> Result): Result {
        val part = File(folder, PART_PREFIX + UUID.randomUUID())
        journal.add(part.path)
        try {
            return work(part)
        } finally {
            deleteTree(part)
            journal.remove(part.path)
        }
    }

    private fun room(folder: File): Long = freeSpace(folder) - RESERVE

    private fun <Work> each(items: List<Work>, pathOf: (Work) -> String, work: (Work) -> Unit): Outcome {
        var done = 0
        val failures = mutableListOf<Failure>()
        items.forEach { item ->
            try {
                work(item)
                done++
            } catch (_: Stopped) {
                return Outcome(done, failures, stopped = true)
            } catch (error: Exception) {
                failures += Failure(pathOf(item), reasonOf(error))
            }
        }
        return Outcome(done, failures)
    }
}
