package io.github.leonardroepcke.files.disk

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes

data class Size(val bytes: Long, val items: Int)

fun existsHere(file: File): Boolean = Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)

fun attributesOf(path: Path): BasicFileAttributes = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)

fun isRealFolder(file: File): Boolean = Files.isDirectory(file.toPath(), LinkOption.NOFOLLOW_LINKS)

fun renameTo(source: File, target: File) {
    Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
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
