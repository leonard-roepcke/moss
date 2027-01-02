package io.github.leonardroepcke.files

import io.github.leonardroepcke.files.core.Entry
import io.github.leonardroepcke.files.core.Folder
import io.github.leonardroepcke.files.core.Item
import io.github.leonardroepcke.files.core.PART_PREFIX
import io.github.leonardroepcke.files.core.SearchTable
import io.github.leonardroepcke.files.core.Step
import io.github.leonardroepcke.files.disk.FolderIndex
import io.github.leonardroepcke.files.disk.Incoming
import io.github.leonardroepcke.files.disk.Meter
import io.github.leonardroepcke.files.disk.PartJournal
import io.github.leonardroepcke.files.disk.Reason
import io.github.leonardroepcke.files.disk.SourceChanged
import io.github.leonardroepcke.files.disk.Stopped
import io.github.leonardroepcke.files.disk.Transfer
import io.github.leonardroepcke.files.disk.Trash
import io.github.leonardroepcke.files.disk.copyTree
import io.github.leonardroepcke.files.disk.deleteCopied
import io.github.leonardroepcke.files.disk.deleteTree
import io.github.leonardroepcke.files.disk.indexOf
import io.github.leonardroepcke.files.disk.readFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private class MemoryJournal : PartJournal {
    val open = mutableSetOf<String>()

    override fun add(path: String) {
        open += path
    }

    override fun remove(path: String) {
        open -= path
    }
}

class DiskTest {
    @get:Rule
    val temporary = TemporaryFolder()
    private lateinit var root: File
    private lateinit var trash: Trash
    private val journal = MemoryJournal()

    @Before
    fun prepare() {
        root = temporary.root
        trash = Trash { root.path }
    }

    private fun transfer(space: Long = Long.MAX_VALUE) = Transfer(trash, journal, { space }, { 5 })

    private fun write(path: String, text: String = path): File = File(root, path).apply {
        parentFile?.mkdirs()
        writeText(text)
        setLastModified(1_000_000)
    }

    private fun step(from: String, to: String, replace: Boolean = false) = Step(File(root, from).path, File(root, to).path, replace)

    private fun leftovers() = root.walk().filter { it.name.startsWith(PART_PREFIX) }.toList() + journal.open

    private fun failing(after: Long, error: Exception) = Meter { done, _ -> if (done > after) throw error }

    private fun zip(name: String, vararg entries: Pair<String, String>): File = File(root, name).apply {
        ZipOutputStream(outputStream()).use { output ->
            entries.forEach { (path, text) ->
                output.putNextEntry(ZipEntry(path))
                output.write(text.encodeToByteArray())
                output.closeEntry()
            }
        }
    }

    @Test
    fun copiesAFolderWithItsTimes() {
        write("a/deep/x.txt")
        File(root, "a/empty").mkdir()
        File(root, "t").mkdir()
        assertEquals(1, transfer().copy(listOf(step("a", "t/a")), Meter()).done)
        assertEquals("a/deep/x.txt", File(root, "t/a/deep/x.txt").readText())
        assertEquals(1_000_000, File(root, "t/a/deep/x.txt").lastModified())
        assertTrue(File(root, "t/a/empty").isDirectory && File(root, "a/deep/x.txt").exists())
    }

    @Test
    fun aFullDiskLosesNothing() {
        write("a/x.txt", "x".repeat(5000))
        File(root, "t").mkdir()
        val early = transfer(space = 2000).copy(listOf(step("a", "t/a")), Meter())
        val late = transfer().copy(listOf(step("a", "t/a")), failing(100, IOException("write failed: ENOSPC (No space left on device)")))
        assertEquals(listOf(Reason.FULL, Reason.FULL), (early.failures + late.failures).map { it.reason })
        assertEquals(5000, File(root, "a/x.txt").length())
        assertEquals(emptyList<String>(), File(root, "t").list()!!.toList())
        assertEquals(emptyList<Any>(), leftovers())
    }

    @Test
    fun stoppingRemovesTheUnfinishedPart() {
        write("a.txt", "x".repeat(5000))
        File(root, "t").mkdir()
        val outcome = transfer().copy(listOf(step("a.txt", "t/a.txt")), failing(100, Stopped()))
        assertTrue(outcome.stopped)
        assertEquals(emptyList<Any>(), leftovers() + File(root, "t").list()!!)
    }

    @Test
    fun neverOverwritesWithoutBeingAsked() {
        write("a.txt", "new")
        write("t/a.txt", "old")
        transfer().move(listOf(step("a.txt", "t/a.txt")), Meter())
        assertEquals("old", File(root, "t/a.txt").readText())
        assertEquals("new", File(root, "t/a (2).txt").readText())
    }

    @Test
    fun replacingKeepsTheOldFileInTheTrash() {
        write("a.txt", "new")
        write("t/a.txt", "old")
        transfer().copy(listOf(step("a.txt", "t/a.txt", replace = true)), Meter())
        assertEquals("new", File(root, "t/a.txt").readText())
        assertEquals("old", trash.list(listOf(root.path)).single().file.readText())
    }

    @Test
    fun aSourceThatChangedWhileMovingIsKept() {
        write("a/x.txt")
        write("a/y.txt")
        val changed = copyTree(File(root, "a"), File(root, "b"), Meter(), check = true)
        write("a/y.txt", "edited in the meantime")
        assertThrows(SourceChanged::class.java) { deleteCopied(changed) }
        assertTrue(File(root, "a/x.txt").exists() && File(root, "a/y.txt").exists())
        val grown = copyTree(File(root, "a"), File(root, "c"), Meter(), check = true)
        write("a/z.txt")
        assertThrows(SourceChanged::class.java) { deleteCopied(grown) }
        assertTrue(File(root, "a/z.txt").exists())
    }

    @Test
    fun deletingNeverFollowsLinks() {
        write("precious/x.txt")
        write("a/y.txt")
        Files.createSymbolicLink(File(root, "a/link").toPath(), File(root, "precious").toPath())
        deleteTree(File(root, "a"))
        assertFalse(File(root, "a").exists())
        assertTrue(File(root, "precious/x.txt").exists())
        Files.createSymbolicLink(File(root, "link").toPath(), File(root, "precious").toPath())
        deleteTree(File(root, "link"))
        assertTrue(File(root, "precious/x.txt").exists())
    }

    @Test
    fun theTrashGivesEverythingBack() {
        write("a/x.txt")
        write("b/x.txt")
        val paths = listOf("a/x.txt", "b").map { File(root, it).path }
        val first = trash.put(paths, 7)
        val second = trash.put(listOf(write("a/x.txt", "second").path), 7)
        assertEquals(emptyList<Any>(), first.failures + second.failures)
        assertEquals(3, trash.list(listOf(root.path)).size)
        File(root, "a").deleteRecursively()
        first.trashed.forEach(trash::restore)
        assertEquals("a/x.txt", File(root, "a/x.txt").readText())
        assertEquals("b/x.txt", File(root, "b/x.txt").readText())
        assertTrue(trash.restore(second.trashed.single()).endsWith("a/x (2).txt"))
        assertEquals(emptyList<Any>(), trash.list(listOf(root.path)))
    }

    @Test
    fun oldTrashIsRemoved() {
        trash.put(listOf(write("a").path), 10)
        trash.put(listOf(write("b").path), 20)
        trash.eraseOlderThan(listOf(root.path), 15)
        assertEquals(listOf("b"), trash.list(listOf(root.path)).map { File(it.original).name })
    }

    @Test
    fun zipAndUnzipGiveTheSameFiles() {
        write("a/deep/ü.txt")
        File(root, "a/empty").mkdir()
        write("b.txt")
        transfer().zip(listOf(File(root, "a").path, File(root, "b.txt").path), File(root, "all.zip"), Meter())
        assertEquals(1, transfer().unzip(File(root, "all.zip"), root, Meter()).done)
        assertEquals("a/deep/ü.txt", File(root, "all/a/deep/ü.txt").readText())
        assertTrue(File(root, "all/a/empty").isDirectory && File(root, "all/b.txt").exists())
        assertEquals(emptyList<Any>(), leftovers())
    }

    @Test
    fun aZipWithOneFolderIsNotNestedTwice() {
        transfer().unzip(zip("p.zip", "project/x.txt" to "x"), root, Meter())
        assertTrue(File(root, "project/x.txt").exists())
        assertFalse(File(root, "p").exists())
    }

    @Test
    fun aZipCannotWriteOutside() {
        val target = File(root, "in/side").apply { mkdirs() }
        val outcome = transfer().unzip(zip("evil.zip", "ok.txt" to "ok", "../../evil.txt" to "evil"), target, Meter())
        assertEquals(Reason.UNSAFE_ARCHIVE, outcome.failures.single().reason)
        assertFalse(File(root, "evil.txt").exists())
        assertEquals(0, target.list()!!.size)
    }

    @Test
    fun aZipLargerThanTheDiskIsRefused() {
        val outcome = transfer(space = 1024 * 1024 + 100).unzip(zip("big.zip", "x" to "x".repeat(5000)), root, Meter())
        assertEquals(Reason.FULL, outcome.failures.single().reason)
        assertEquals(emptyList<Any>(), leftovers())
    }

    @Test
    fun aBrokenZipIsReported() {
        val outcome = transfer().unzip(write("bad.zip", "no zip"), root, Meter())
        assertEquals(Reason.BAD_ARCHIVE, outcome.failures.single().reason)
    }

    @Test
    fun receivedFilesCannotChooseTheirFolder() {
        val target = File(root, "t").apply { mkdir() }
        val items = listOf(Incoming("../evil.txt") { ByteArrayInputStream("x".toByteArray()) })
        transfer().save(items, target, Meter())
        assertEquals(listOf("evil.txt"), target.list()!!.toList())
    }

    @Test
    fun theIndexFollowsChangesAndSurvivesARestart() {
        write("a/x.txt")
        write("b/y.txt")
        trash.put(listOf(write("gone.txt").path), 1)
        val index = FolderIndex().apply { scan(listOf(root.path)) }
        assertEquals(setOf("a", "b"), index[root.path]!!.entries.map { it.name }.toSet())
        File(root, "b").deleteRecursively()
        index[root.path] = readFolder(root.path)
        assertNull(index[File(root, "b").path])
        val bytes = ByteArrayOutputStream().also(index::write).toByteArray()
        val again = FolderIndex().apply { read(ByteArrayInputStream(bytes)) }
        assertEquals(index[File(root, "a").path]!!.entries, again[File(root, "a").path]!!.entries)
        again.drop(listOf(File(root, "a").path))
        assertNull(again[File(root, "a").path])
        assertEquals(0, again[root.path]!!.entries.size)
    }

    @Test
    fun recentFilesAreStoredOnTheirOwn() {
        val items = listOf(Item("/s/a", Entry("x", false, 1, 5)), Item("/s", Entry("y", false, 1, 3)))
        val bytes = ByteArrayOutputStream().also(indexOf(items)::write).toByteArray()
        val again = FolderIndex().apply { read(ByteArrayInputStream(bytes)) }
        assertEquals(items, SearchTable(again.snapshot()).recent(5))
    }

    @Test
    fun aGuessedFolderIsReadAgainByTheScan() {
        write("x.txt")
        val index = FolderIndex()
        index[root.path] = Folder(-1, emptyList())
        index.scan(listOf(root.path))
        assertEquals(1, index[root.path]!!.entries.size)
    }

    @Test
    fun tenThousandFilesAreReadCompletely() {
        repeat(10_000) { File(root, "f$it.txt").createNewFile() }
        assertEquals(10_000, readFolder(root.path).entries.size)
    }
}
