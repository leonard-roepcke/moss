package io.github.leonardroepcke.files

import io.github.leonardroepcke.files.core.Choice
import io.github.leonardroepcke.files.core.Entry
import io.github.leonardroepcke.files.core.Folder
import io.github.leonardroepcke.files.core.GALLERY_PACKAGE
import io.github.leonardroepcke.files.core.NOTES_PACKAGE
import io.github.leonardroepcke.files.core.Order
import io.github.leonardroepcke.files.core.Screen
import io.github.leonardroepcke.files.core.SearchTable
import io.github.leonardroepcke.files.core.SortBy
import io.github.leonardroepcke.files.core.Step
import io.github.leonardroepcke.files.core.UnsafeArchive
import io.github.leonardroepcke.files.core.arrange
import io.github.leonardroepcke.files.core.checkPlan
import io.github.leonardroepcke.files.core.cleanName
import io.github.leonardroepcke.files.core.commonType
import io.github.leonardroepcke.files.core.decodeScreen
import io.github.leonardroepcke.files.core.encodeScreen
import io.github.leonardroepcke.files.core.formatDate
import io.github.leonardroepcke.files.core.formatSize
import io.github.leonardroepcke.files.core.freeName
import io.github.leonardroepcke.files.core.isInside
import io.github.leonardroepcke.files.core.isValidName
import io.github.leonardroepcke.files.core.preferredApp
import io.github.leonardroepcke.files.core.safeParts
import io.github.leonardroepcke.files.core.stackFor
import io.github.leonardroepcke.files.core.stemOf
import io.github.leonardroepcke.files.core.steps
import io.github.leonardroepcke.files.core.unfinishedPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

private fun file(name: String, size: Long = 1, modified: Long = 1) = Entry(name, false, size, modified)
private fun folder(name: String) = Entry(name, true, 0, 1)

class CoreTest {
    private fun names(entries: List<Entry>, order: Order = Order()) = arrange(entries, order).map { it.name }

    @Test
    fun foldersComeFirstAndNumbersSortNaturally() {
        val entries = listOf(file("page 10.txt"), file("Page 2.txt"), folder("zoo"), file(".secret"), file("page 1.txt"))
        assertEquals(listOf("zoo", "page 1.txt", "Page 2.txt", "page 10.txt"), names(entries))
        assertTrue(".secret" in names(entries, Order(showHidden = true)))
    }

    @Test
    fun choosingTheSameSortTwiceReversesIt() {
        val entries = listOf(file("a", 1, 3), file("b", 2, 2), file("c", 3, 1), folder("d"))
        val newest = Order().choose(SortBy.DATE)
        assertEquals(listOf("d", "a", "b", "c"), names(entries, newest))
        assertEquals(listOf("d", "c", "b", "a"), names(entries, newest.choose(SortBy.DATE)))
        assertEquals(listOf("d", "c", "b", "a"), names(entries, newest.choose(SortBy.SIZE)))
    }

    @Test
    fun badNamesAreRefused() {
        val bad = listOf("", " ", ".", "..", "a/b", "a\u0000", "a:b", ".moss-trash", ".moss-part-1", "ä".repeat(128))
        bad.forEach { assertFalse(it, isValidName(it)) }
        listOf("a", ".hidden", "Übung 1.pdf", "ä".repeat(127)).forEach { assertTrue(it, isValidName(it)) }
        assertEquals("passwd", cleanName("../../etc/passwd", "file"))
        assertEquals("file", cleanName("..", "file"))
    }

    @Test
    fun freeNamesKeepTheEnding() {
        val taken = setOf("a.txt", "a (2).txt", "b.tar.gz", "v1.2", ".env")
        assertEquals("a (3).txt", freeName("a.txt", false) { it in taken })
        assertEquals("b (2).tar.gz", freeName("b.tar.gz", false) { it in taken })
        assertEquals("v1.2 (2)", freeName("v1.2", true) { it in taken })
        assertEquals(".env (2)", freeName(".env", false) { it in taken })
        assertEquals("new", freeName("new", false) { it in taken })
        assertEquals("a", stemOf("a.txt"))
    }

    @Test
    fun aFolderCannotGoIntoItself() {
        val plan = checkPlan(listOf("/s/a", "/s/b"), "/s/a/deep", move = true) { false }
        assertEquals(listOf("/s/a"), plan.impossible)
        assertEquals(listOf(Step("/s/b", "/s/a/deep/b")), steps(listOf("/s/a", "/s/b"), "/s/a/deep", plan, emptyMap()))
        assertFalse(isInside("/s/ab", "/s/a"))
    }

    @Test
    fun conflictsFollowTheAnswer() {
        val sources = listOf("/s/a", "/s/b", "/s/c", "/s/d")
        val plan = checkPlan(sources, "/t", move = false) { it != "/t/d" }
        assertEquals(listOf("/s/a", "/s/b", "/s/c"), plan.conflicts)
        val choices = mapOf("/s/a" to Choice.SKIP, "/s/b" to Choice.REPLACE, "/s/c" to Choice.KEEP_BOTH)
        assertEquals(listOf(Step("/s/b", "/t/b", true), Step("/s/c", "/t/c"), Step("/s/d", "/t/d")), steps(sources, "/t", plan, choices))
    }

    @Test
    fun copyingIntoTheSameFolderIsNoConflictAndMovingThereDoesNothing() {
        assertEquals(emptyList<String>(), checkPlan(listOf("/s/a"), "/s", move = false) { true }.conflicts)
        assertEquals(listOf("/s/a"), checkPlan(listOf("/s/a"), "/s", move = true) { true }.impossible)
    }

    @Test
    fun aParentIsNeverReplacedByItsOwnChild() {
        val plan = checkPlan(listOf("/s/b/b"), "/s", move = true) { true }
        assertFalse(steps(listOf("/s/b/b"), "/s", plan, mapOf("/s/b/b" to Choice.REPLACE)).single().replace)
    }

    @Test
    fun onlyARecordedPartIsEverCleanedUp() {
        assertEquals("/s/.moss-part-1", unfinishedPart(".moss-part-1", "/s/.moss-part-1"))
        listOf("", "/", "/s", "/s/photos", "/s/.moss-par", "/s/.moss-part-12", ".moss-part-1").forEach { path ->
            assertNull(path, unfinishedPart(".moss-part-1", path))
        }
        assertNull(unfinishedPart("photos", "/s/photos"))
    }

    @Test
    fun archivePathsStayInside() {
        assertEquals(listOf("a", "b.txt"), safeParts("./a/b.txt"))
        assertEquals(listOf("a", "b"), safeParts("a\\b/"))
        listOf("../x", "a/../../x", "/etc/x", "a//b", "C:\\x", "..\\x", "", "a\u0000").forEach { name ->
            assertThrows(name, UnsafeArchive::class.java) { safeParts(name) }
        }
    }

    @Test
    fun searchFindsAllWordsAndIgnoresAccents() {
        val table = SearchTable(
            mapOf(
                "/s" to Folder(1, listOf(folder("Uni"), file("Übung Analysis.pdf", modified = 5), file(".hidden analysis"))),
                "/s/Uni" to Folder(1, listOf(file("analysis.pdf", modified = 1), file("paranalysis.txt"), file("other.txt", modified = 9))),
                "/s/.git" to Folder(1, listOf(file("analysis"))),
            ),
        )
        assertEquals(listOf("analysis.pdf", "Übung Analysis.pdf", "paranalysis.txt"), table.search("analysis", null, false).map { it.entry.name })
        assertEquals(listOf("Übung Analysis.pdf"), table.search("ana ubung", null, false).map { it.entry.name })
        assertEquals(2, table.search("analysis", "/s/Uni", false).size)
        assertEquals(5, table.search("analysis", null, true).size)
        assertEquals(listOf("other.txt", "Übung Analysis.pdf"), table.recent(2).map { it.entry.name })
    }

    @Test
    fun knownFilesGoToTheRightApp() {
        assertEquals(NOTES_PACKAGE, preferredApp("a.PDF"))
        assertEquals(NOTES_PACKAGE, preferredApp("a.md"))
        assertEquals(GALLERY_PACKAGE, preferredApp("a.heic"))
        assertNull(preferredApp("a.mp3"))
        assertEquals("image/*", commonType(listOf("a.png", "b.jpg")))
        assertEquals("*/*", commonType(listOf("a.png", "b.pdf")))
    }

    @Test
    fun sizesAndDatesAreShort() {
        assertEquals("999 B", formatSize(999, Locale.ENGLISH))
        assertEquals("1.5 MB", formatSize(1_500_000, Locale.ENGLISH))
        assertEquals("1.0 MB", formatSize(999_999, Locale.ENGLISH))
        val zone = ZoneId.of("UTC")
        val day = LocalDate.of(2026, 12, 31)
        val noon = day.atTime(12, 5).atZone(zone).toInstant().toEpochMilli()
        assertEquals("12:05", formatDate(noon, day, zone, Locale.ENGLISH))
        assertEquals("31 Dec", formatDate(noon, day.minusDays(1), zone, Locale.ENGLISH))
        assertEquals("31 Dec 2026", formatDate(noon, day.plusDays(1), zone, Locale.ENGLISH))
    }

    @Test
    fun screensSurviveARestart() {
        val searches = listOf(Screen.Search(null), Screen.Search("/s"))
        val screens = listOf(Screen.Home, Screen.Trash, Screen.Folder("/s/a:b"), Screen.Picked("t", "d", "n")) + searches
        assertEquals(screens, screens.map { decodeScreen(encodeScreen(it)) })
    }

    @Test
    fun linksOnlyOpenFoldersOnKnownStorage() {
        assertEquals(listOf(Screen.Home), stackFor("/data/x", listOf("/s")))
        assertEquals(listOf(Screen.Home, Screen.Folder("/s"), Screen.Folder("/s/a")), stackFor("/s/a", listOf("/s")))
    }
}
