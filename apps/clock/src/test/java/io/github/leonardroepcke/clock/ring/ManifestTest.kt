package io.github.leonardroepcke.clock.ring

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ManifestTest {
    @Test
    fun everythingAnAlarmNeedsRunsBeforeTheFirstUnlock() {
        val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val ready = listOf("activity", "service", "receiver")
            .flatMap { tag -> manifest.getElementsByTagName(tag).let { found -> List(found.length) { found.item(it) as Element } } }
            .filter { it.getAttribute("android:name").startsWith(".ring.") }
            .associate { it.getAttribute("android:name") to it.getAttribute("android:directBootAware") }
        val needed = listOf(".ring.RingActivity", ".ring.RingService", ".ring.RingReceiver", ".ring.SystemReceiver")
        assertEquals(needed.associateWith { "true" }, ready)
    }
}
