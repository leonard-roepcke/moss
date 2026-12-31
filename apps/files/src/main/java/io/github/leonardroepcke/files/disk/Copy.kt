package io.github.leonardroepcke.files.disk

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.zip.CRC32

private const val BUFFER = 256 * 1024

class Copied(val source: Path, val size: Long, val modified: Long, val folder: Boolean)

fun copyTree(source: File, target: File, meter: Meter, check: Boolean): List<Copied> {
    val copied = mutableListOf<Copied>()
    val from = source.toPath()
    fun place(path: Path): File = if (path == from) target else File(target, from.relativize(path).toString())
    Files.walkFileTree(from, object : SimpleFileVisitor<Path>() {
        override fun preVisitDirectory(folder: Path, attributes: BasicFileAttributes): FileVisitResult {
            Files.createDirectory(place(folder).toPath())
            copied += Copied(folder, 0, 0, folder = true)
            return FileVisitResult.CONTINUE
        }

        override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
            meter.begin(file.fileName.toString())
            if (attributes.isRegularFile) copyFile(file.toFile(), place(file), attributes, meter, check)
            else Files.copy(file, place(file).toPath(), LinkOption.NOFOLLOW_LINKS)
            copied += Copied(file, attributes.size(), attributes.lastModifiedTime().toMillis(), folder = false)
            return FileVisitResult.CONTINUE
        }
    })
    return copied
}

private fun copyFile(source: File, target: File, attributes: BasicFileAttributes, meter: Meter, check: Boolean) {
    val written = FileInputStream(source).use { writeStream(it, target, meter, keepSafe = check) }
    if (written.size != attributes.size()) throw SourceChanged(source.path)
    val intact = target.length() == written.size && (!check || checksum(target, meter) == written.checksum)
    if (!intact) throw DamagedCopy(source.path)
    target.setLastModified(attributes.lastModifiedTime().toMillis())
}

class Written(val size: Long, val checksum: Long)

fun writeStream(input: InputStream, target: File, meter: Meter, keepSafe: Boolean, limit: Long = Long.MAX_VALUE): Written {
    val sum = CRC32()
    var size = 0L
    FileOutputStream(target).use { output ->
        val buffer = ByteArray(BUFFER)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            size += count
            if (size > limit) throw NoSpace()
            output.write(buffer, 0, count)
            sum.update(buffer, 0, count)
            meter.add(count.toLong())
        }
        if (keepSafe) output.fd.sync()
    }
    return Written(size, sum.value)
}

private fun checksum(file: File, meter: Meter): Long {
    val sum = CRC32()
    val buffer = ByteArray(BUFFER)
    FileInputStream(file).use { input ->
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            sum.update(buffer, 0, count)
            meter.add(0)
        }
    }
    return sum.value
}

fun deleteCopied(copied: List<Copied>) {
    val changed = copied.firstOrNull { !it.folder && !isUnchanged(it) }
    if (changed != null) throw SourceChanged(changed.source.toString())
    copied.asReversed().forEach {
        try {
            Files.deleteIfExists(it.source)
        } catch (_: DirectoryNotEmptyException) {
            throw SourceChanged(it.source.toString())
        }
    }
}

private fun isUnchanged(copied: Copied): Boolean {
    val now = attributesOf(copied.source)
    return now.size() == copied.size && now.lastModifiedTime().toMillis() == copied.modified
}
