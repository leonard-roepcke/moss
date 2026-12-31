package io.github.leonardroepcke.store

import io.github.leonardroepcke.store.core.Entry
import io.github.leonardroepcke.store.core.Listing
import io.github.leonardroepcke.store.core.Published
import io.github.leonardroepcke.store.core.PublishedFile
import io.github.leonardroepcke.store.core.Release
import io.github.leonardroepcke.store.core.isNewer
import io.github.leonardroepcke.store.core.newestRelease
import io.github.leonardroepcke.store.core.sorted
import io.github.leonardroepcke.store.data.parseCatalog
import io.github.leonardroepcke.store.data.parseReleases
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StoreTest {
    private fun published(tag: String, prerelease: Boolean = false, file: String = "app.apk") =
        Published(tag, false, prerelease, "", listOf(PublishedFile(file, "https://example.org/$tag", null, 1)))

    private fun entry(name: String, installed: String?, newest: String) =
        Entry(Listing(name, "", name, "", ""), installed, Release(newest, "", null, 1, ""))

    @Test
    fun versionsAreComparedAsNumbers() {
        assertTrue(isNewer("0.13.0", "0.9.2"))
        assertTrue(isNewer("1.0.1", "1.0"))
        assertFalse(isNewer("1.0.0", "1.0"))
    }

    @Test
    fun theHighestVersionWinsNotTheLatestUpload() {
        assertEquals("0.13.0", newestRelease(listOf(published("v0.9.0"), published("v0.13.0"), published("v0.12.0")), "v")?.version)
    }

    @Test
    fun appsInOneRepoAreSeparatedByTag() {
        val releases = listOf(published("clock-v1.0.0"), published("notes-v3.0.0"))
        assertEquals("1.0.0", newestRelease(releases, "clock-v")?.version)
        assertNull(newestRelease(releases, "v"))
    }

    @Test
    fun prereleasesAndReleasesWithoutApkAreSkipped() {
        assertNull(newestRelease(listOf(published("v2.0.0", prerelease = true), published("v1.0.0", file = "notes.txt")), "v"))
    }

    @Test
    fun updatesComeFirstThenInstalledApps() {
        val entries = listOf(entry("Absent", null, "1.0"), entry("Current", "1.0", "1.0"), entry("Old", "1.0", "1.1"))
        assertEquals(listOf("Old", "Current", "Absent"), sorted(entries).map { it.listing.name })
    }

    @Test
    fun gitHubAnswersAreRead() {
        val text = """[{"tag_name":"v1.0.0","draft":false,"prerelease":false,"body":null,"assets":[
            {"name":"a.apk","browser_download_url":"https://example.org/a.apk","digest":"sha256:ab","size":5}]}]"""
        assertEquals(Release("1.0.0", "https://example.org/a.apk", "ab", 5, ""), newestRelease(parseReleases(text), "v"))
    }

    @Test
    fun theCatalogIsValid() {
        val listings = parseCatalog(File("src/main/assets/apps.json").readText())
        assertEquals(listings.size, listings.map { it.packageName }.distinct().size)
        assertTrue(listings.all { it.signer.matches(Regex("[0-9a-f]{64}")) })
    }
}
