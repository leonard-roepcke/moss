package io.github.leonardroepcke.notes.core.office

class XmlException(message: String) : Exception(message)

class XmlName(val full: String) {
    val prefix: String = full.substringBefore(':', "")
    val local: String = full.substringAfter(':')
}

class Slice(private val source: String, private val start: Int, private val end: Int) {
    constructor(text: String) : this(text, 0, text.length)

    fun appendTo(out: StringBuilder) {
        out.append(source, start, end)
    }

    override fun toString(): String = source.substring(start, end)
}

sealed interface XmlNode {
    fun appendTo(out: StringBuilder)
}

class XmlText(private val raw: Slice) : XmlNode {
    val text: String get() = unescapeXml(raw.toString())

    override fun appendTo(out: StringBuilder) = raw.appendTo(out)
}

class XmlOther(private val raw: Slice) : XmlNode {
    val text: String get() = raw.toString().takeIf { it.startsWith(CDATA_START) }?.removePrefix(CDATA_START)?.removeSuffix(CDATA_END).orEmpty()

    override fun appendTo(out: StringBuilder) = raw.appendTo(out)
}

class XmlElement(val name: XmlName, private val tag: Slice, val children: List<XmlNode>, private val whole: Slice? = null) : XmlNode {
    val local: String get() = name.local
    val prefix: String get() = name.prefix
    val elements: Sequence<XmlElement> get() = children.asSequence().filterIsInstance<XmlElement>()

    val text: String
        get() = buildString {
            children.forEach { node ->
                when (node) {
                    is XmlText -> append(node.text)
                    is XmlOther -> append(node.text)
                    is XmlElement -> append(node.text)
                }
            }
        }

    fun child(local: String): XmlElement? = elements.firstOrNull { it.local == local }

    fun all(local: String): Sequence<XmlElement> = elements.filter { it.local == local }

    fun attr(name: String): String? {
        val loose = ':' !in name
        return attributes().firstOrNull { (key, _) -> key == name || (loose && key.substringAfter(':') == name) }?.second
    }

    fun attributes(): List<Pair<String, String>> = readAttributes(tag.toString())

    fun withChildren(nodes: List<XmlNode>): XmlElement = XmlElement(name, tag, nodes)

    fun withAttr(key: String, value: String?): XmlElement {
        val kept = attributes()
        val at = kept.indexOfFirst { it.first == key }
        val next = when {
            value == null -> kept.filterIndexed { i, _ -> i != at }
            at < 0 -> kept + (key to value)
            else -> kept.mapIndexed { i, pair -> if (i == at) key to value else pair }
        }
        return XmlElement(name, Slice(openTag(name.full, next)), children)
    }

    fun sibling(local: String): String = if (prefix.isEmpty()) local else "$prefix:$local"

    fun descendants(): Sequence<XmlElement> = sequence {
        val waiting = ArrayDeque<XmlElement>()
        waiting.add(this@XmlElement)
        while (waiting.isNotEmpty()) {
            val next = waiting.removeFirst()
            yield(next)
            waiting.addAll(0, next.elements.toList())
        }
    }

    override fun appendTo(out: StringBuilder) {
        if (whole != null) return whole.appendTo(out)
        tag.appendTo(out)
        if (children.isEmpty()) {
            if (!out.endsWith("/>")) out.append("</").append(name.full).append('>')
            return
        }
        if (out.endsWith("/>")) out.setLength(out.length - 2).also { out.append('>') }
        children.forEach { it.appendTo(out) }
        out.append("</").append(name.full).append('>')
    }

    override fun toString(): String = buildString { appendTo(this) }
}

class XmlDocument(val before: String, val root: XmlElement, val after: String) {
    fun withRoot(next: XmlElement) = XmlDocument(before, next, after)

    override fun toString(): String = buildString {
        append(before)
        root.appendTo(this)
        append(after)
    }

    fun toBytes(): ByteArray = toString().encodeToByteArray()
}

fun element(name: String, vararg attributes: Pair<String, String>, children: List<XmlNode> = emptyList()): XmlElement =
    XmlElement(XmlName(name), Slice(openTag(name, attributes.toList())), children)

fun textNode(text: String): XmlText = XmlText(Slice(escapeXml(text)))

fun parseXml(bytes: ByteArray): XmlDocument {
    val wide = bytes.size > 1 && (bytes[0].toInt() and 0xFF) + (bytes[1].toInt() and 0xFF) == 0x1FD
    val text = if (wide) bytes.toString(Charsets.UTF_16) else bytes.decodeToString().removePrefix("\uFEFF")
    return XmlParser(if (wide) text.replaceFirst(Regex("""encoding=["'][^"']*["']"""), "encoding=\"UTF-8\"") else text).parse()
}

fun parseXml(text: String): XmlDocument = XmlParser(text).parse()

private const val CDATA_START = "<![CDATA["
private const val CDATA_END = "]]>"

private fun openTag(name: String, attributes: List<Pair<String, String>>): String = buildString {
    append('<').append(name)
    attributes.forEach { (key, value) -> append(' ').append(key).append("=\"").append(escapeXml(value)).append('"') }
    append("/>")
}

private fun readAttributes(tag: String): List<Pair<String, String>> {
    val found = mutableListOf<Pair<String, String>>()
    var at = tag.indexOfFirst { it.isWhitespace() }
    while (at in tag.indices) {
        val equals = tag.indexOf('=', at)
        if (equals < 0) break
        val open = tag.indexOfAny(charArrayOf('"', '\''), equals)
        if (open < 0) break
        val close = tag.indexOf(tag[open], open + 1)
        if (close < 0) break
        found += tag.substring(at, equals).trim() to unescapeXml(tag.substring(open + 1, close))
        at = close + 1
    }
    return found
}

fun escapeXml(text: String): String = buildString(text.length + 8) {
    text.forEach { char ->
        when {
            char == '&' -> append("&amp;")
            char == '<' -> append("&lt;")
            char == '>' -> append("&gt;")
            char == '"' -> append("&quot;")
            char < ' ' && char != '\t' && char != '\n' && char != '\r' -> Unit
            else -> append(char)
        }
    }
}

private val entity = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|lt|gt|amp|quot|apos);")

fun unescapeXml(text: String): String {
    if ('&' !in text) return text
    return entity.replace(text) { match ->
        val code = match.groupValues[1]
        when {
            code == "lt" -> "<"
            code == "gt" -> ">"
            code == "amp" -> "&"
            code == "quot" -> "\""
            code == "apos" -> "'"
            else -> codePoint(code) ?: match.value
        }
    }
}

private fun codePoint(code: String): String? {
    val number = if (code.startsWith("#x")) code.drop(2).toIntOrNull(16) else code.drop(1).toIntOrNull()
    return number?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) }
}

private class XmlParser(private val source: String) {
    private class Open(val name: XmlName, val start: Int, val tagEnd: Int) {
        val children = ArrayList<XmlNode>(2)
    }

    private val names = HashMap<String, XmlName>()
    private val stack = ArrayDeque<Open>()
    private var root: XmlElement? = null
    private var rootStart = 0
    private var rootEnd = 0

    fun parse(): XmlDocument {
        var at = 0
        while (at < source.length) {
            at = if (source[at] == '<') readMarkup(at) else readText(at)
        }
        if (stack.isNotEmpty()) throw XmlException("The document ends inside ${stack.last().name.full}")
        val found = root ?: throw XmlException("The document has no content")
        return XmlDocument(source.substring(0, rootStart), found, source.substring(rootEnd))
    }

    private fun readText(start: Int): Int {
        val end = source.indexOf('<', start).let { if (it < 0) source.length else it }
        stack.lastOrNull()?.children?.add(XmlText(Slice(source, start, end)))
        return end
    }

    private fun readMarkup(start: Int): Int = when {
        source.startsWith("<!--", start) -> readOther(start, "-->")
        source.startsWith(CDATA_START, start) -> readOther(start, CDATA_END)
        source.startsWith("<?", start) -> readOther(start, "?>")
        source.startsWith("<!", start) -> throw XmlException("Document types are not allowed")
        source.startsWith("</", start) -> readClose(start)
        else -> readOpen(start)
    }

    private fun readOther(start: Int, mark: String): Int {
        val end = endOf(mark, start)
        stack.lastOrNull()?.children?.add(XmlOther(Slice(source, start, end)))
        return end
    }

    private fun readOpen(start: Int): Int {
        val end = tagEnd(start)
        val nameEnd = (start + 1 until end).first { source[it].isWhitespace() || source[it] == '/' || source[it] == '>' }
        val name = names.getOrPut(source.substring(start + 1, nameEnd)) { XmlName(source.substring(start + 1, nameEnd)) }
        if (source[end - 2] == '/') {
            finish(XmlElement(name, Slice(source, start, end), emptyList(), Slice(source, start, end)), start, end)
        } else {
            stack.addLast(Open(name, start, end))
        }
        return end
    }

    private fun readClose(start: Int): Int {
        val end = endOf(">", start)
        val open = stack.removeLastOrNull() ?: throw XmlException("Unexpected end tag")
        if (source.substring(start + 2, end - 1).trim() != open.name.full) throw XmlException("${open.name.full} is not closed")
        val done = XmlElement(open.name, Slice(source, open.start, open.tagEnd), open.children, Slice(source, open.start, end))
        finish(done, open.start, end)
        return end
    }

    private fun finish(done: XmlElement, start: Int, end: Int) {
        val parent = stack.lastOrNull()
        if (parent != null) {
            parent.children.add(done)
            return
        }
        if (root != null) throw XmlException("The document has two roots")
        root = done
        rootStart = start
        rootEnd = end
    }

    private fun tagEnd(start: Int): Int {
        var quote = ' '
        for (i in start until source.length) {
            val char = source[i]
            when {
                quote != ' ' -> if (char == quote) quote = ' '
                char == '"' || char == '\'' -> quote = char
                char == '>' -> return i + 1
            }
        }
        throw XmlException("A tag is not closed")
    }

    private fun endOf(mark: String, start: Int): Int {
        val found = source.indexOf(mark, start)
        if (found < 0) throw XmlException("$mark is missing")
        return found + mark.length
    }
}
