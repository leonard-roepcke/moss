package io.github.leonardroepcke.files.disk

import io.github.leonardroepcke.files.core.freeName
import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes

data class Size(val bytes: Long, val items: Int)

fun existsHere(file: File): Boolean = Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)

fun attributesOf(path: Path): BasicFileAttributes = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)

fun isRealFolder(file: File): Boolean = Files.isDirectory(file.toPath(), LinkOption.NOFOLLOW_LINKS)

fun renameTo(source: File, target: File) {
    Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
}

private val naming = Any()

fun moveToFree(source: File, folder: File, wanted: String): File = synchronized(naming) {
    val name = freeName(wanted, isRealFolder(source)) { existsHere(File(folder, it)) }
    File(folder, name).also { renameTo(source, it) }
}

fun renameIfFree(source: File, target: File): Boolean = synchronized(naming) {
    if (!existsHere(target)) return true.also { renameTo(source, target) }
    if (source.name == target.name || !Files.isSameFile(source.toPath(), target.toPath())) return source.name == target.name
    changeCase(source, target)
    return true
}

fun changeCase(source: File, target: File) {
    val middle = moveToFree(source, folderOf(source), target.name + " (2)")
    try {
        renameTo(middle, target)
    } catch (error: IOException) {
        renameTo(middle, source)
        throw error
    }
}

fun syncFolders(root: File) {
    val folders = if (isRealFolder(root)) root.walk().onEnter(::isRealFolder).filter(::isRealFolder).toList() else emptyList()
    (folders + folderOf(root)).forEach { folder ->
        try {
            FileChannel.open(folder.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } catch (_: IOException) {
            return
        }
    }
}

fun measure(paths: List<String>, meter: Meter = Meter()): Size {
    var bytes = 0L
    var items = 0
    val visitor = object : SimpleFileVisitor<Path>() {
        override fun preVisitDirectory(folder: Path, attributes: BasicFileAttributes) = count(0)

        override fun visitFile(file: Path, attributes: BasicFileAttributes) = count(attributes.size())

        override fun visitFileFailed(file: Path, error: IOException) = FileVisitResult.CONTINUE

        private fun count(size: Long): FileVisitResult {
            meter.add(0)
            bytes += size
            items++
            return FileVisitResult.CONTINUE
        }
    }
    paths.forEach { Files.walkFileTree(File(it).toPath(), visitor) }
    return Size(bytes, items)
}

fun deleteTree(root: File, meter: Meter = Meter()) {
    if (!existsHere(root)) return
    Files.walkFileTree(root.toPath(), object : SimpleFileVisitor<Path>() {
        override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
            meter.add(attributes.size())
            Files.deleteIfExists(file)
            return FileVisitResult.CONTINUE
        }

        override fun visitFileFailed(file: Path, error: IOException): FileVisitResult {
            if (error !is NoSuchFileException) throw error
            return FileVisitResult.CONTINUE
        }

        override fun postVisitDirectory(folder: Path, error: IOException?): FileVisitResult {
            if (error != null) throw error
            Files.deleteIfExists(folder)
            return FileVisitResult.CONTINUE
        }
    })
}
