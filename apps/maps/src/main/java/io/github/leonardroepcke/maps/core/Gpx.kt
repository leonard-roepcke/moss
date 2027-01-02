package io.github.leonardroepcke.maps.core

import java.io.InputStream
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

private fun escape(text: String): String = text.filter { it >= ' ' }
    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

fun writeGpx(pins: List<Pin>): String = buildString {
    appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
    appendLine("""<gpx version="1.1" creator="Moss Maps" xmlns="http://www.topografix.com/GPX/1/1">""")
    pins.forEach { pin ->
        append("""<wpt lat="${pin.point.lat}" lon="${pin.point.lon}"><name>${escape(pin.name)}</name>""")
        if (pin.group.isNotBlank()) append("<type>${escape(pin.group)}</type>")
        appendLine("</wpt>")
    }
    appendLine("</gpx>")
}

fun readGpx(source: InputStream): List<Pin> {
    val handler = GpxHandler()
    SAXParserFactory.newInstance().newSAXParser().parse(source, handler)
    return handler.pins
}

private class GpxHandler : DefaultHandler() {
    val pins = mutableListOf<Pin>()
    private var point: LatLon? = null
    private var name = ""
    private var group = ""
    private val text = StringBuilder()

    override fun resolveEntity(publicId: String?, systemId: String?): InputSource = InputSource(StringReader(""))

    override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
        text.clear()
        if (qName.substringAfter(':') != "wpt") return
        name = ""
        group = ""
        val lat = attributes.getValue("lat")?.toDoubleOrNull()
        val lon = attributes.getValue("lon")?.toDoubleOrNull()
        point = if (lat != null && lon != null) validPoint(lat, lon) else null
    }

    override fun characters(chars: CharArray, start: Int, length: Int) {
        text.append(chars, start, length)
    }

    override fun endElement(uri: String?, localName: String?, qName: String) {
        when (qName.substringAfter(':')) {
            "name" -> name = text.trim().toString()
            "type" -> group = text.trim().toString()
            "wpt" -> point?.let { pins += Pin(0, name.ifBlank { "Pin" }, group, it) }.also { point = null }
        }
    }
}
