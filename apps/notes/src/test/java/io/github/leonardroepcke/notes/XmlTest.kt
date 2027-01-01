@file:Suppress("StringShouldBeRawString")

package io.github.leonardroepcke.notes

import io.github.leonardroepcke.notes.core.office.XmlElement
import io.github.leonardroepcke.notes.core.office.XmlException
import io.github.leonardroepcke.notes.core.office.parseXml
import io.github.leonardroepcke.notes.core.office.resolvePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class XmlTest {
    private val sample = "<?xml version=\"1.0\"?>\n<!-- hi --><a x='1 > 0'  y=\"&amp;\"><b/><c>t &lt;<![CDATA[<raw>]]></c>\n <d ></d></a>\n"

    @Test
    fun `untouched xml is written back byte for byte`() = assertEquals(sample, parseXml(sample).toString())

    @Test
    fun `text and attributes are decoded`() {
        val root = parseXml(sample).root
        assertEquals("1 > 0", root.attr("x"))
        assertEquals("&", root.attr("y"))
        assertEquals("t <<raw>", root.child("c")?.text)
    }

    @Test
    fun `a change leaves the neighbours alone`() {
        val document = parseXml(sample)
        val next = document.root.withChildren(document.root.children.filterNot { it is XmlElement && it.local == "c" })
        assertEquals(sample.replace(Regex("<c>.*</c>"), ""), document.withRoot(next).toString())
    }

    @Test
    fun `an emptied element is closed`() = assertEquals("<a></a>", parseXml("<a><b/></a>").root.withChildren(emptyList()).toString())

    @Test
    fun `broken xml and document types are refused`() {
        listOf("<a>", "<a></b>", "<!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><a>&x;</a>", "", "<a/><b/>").forEach { broken ->
            assertThrows(broken, XmlException::class.java) { parseXml(broken) }
        }
    }

    @Test
    fun `relation targets are resolved`() {
        assertEquals("word/media/a.png", resolvePart("word/document.xml", "media/a.png"))
        assertEquals("xl/a.xml", resolvePart("xl/worksheets/sheet1.xml", "../a.xml"))
        assertEquals("xl/a.xml", resolvePart("xl/workbook.xml", "/xl/a.xml"))
    }
}
