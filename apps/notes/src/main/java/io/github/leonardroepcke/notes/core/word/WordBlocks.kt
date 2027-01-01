package io.github.leonardroepcke.notes.core.word

import io.github.leonardroepcke.notes.core.office.XmlElement
import io.github.leonardroepcke.notes.core.office.XmlNode

sealed interface Block {
    val id: Long
    val node: XmlNode
}

class Paragraph(override val id: Long, override val node: XmlElement) : Block

class Hidden(override val id: Long, override val node: XmlNode) : Block

class Container(override val id: Long, private val shell: XmlElement, val children: List<Block>, private val changed: Boolean = false) : Block {
    val kind: String get() = shell.local

    override val node: XmlElement by lazy(LazyThreadSafetyMode.PUBLICATION) { if (changed) shell.withChildren(children.map { it.node }) else shell }

    fun child(kind: String): Sequence<Container> = children.asSequence().filterIsInstance<Container>().filter { it.kind == kind }

    fun update(id: Long, change: (Paragraph) -> List<Block>): Container {
        var touched = false
        val next = children.flatMap { child ->
            val replaced = when {
                child is Paragraph && child.id == id -> change(child)
                child is Container -> listOf(child.update(id, change))
                else -> null
            }
            if (replaced != null && replaced.singleOrNull() !== child) touched = true
            replaced ?: listOf(child)
        }
        return if (touched) Container(this.id, shell, next, true) else this
    }

    fun join(id: Long): Joined? {
        val at = children.indexOfFirst { it is Paragraph && it.id == id }
        if (at < 0) {
            return children.asSequence().filterIsInstance<Container>().firstNotNullOfOrNull { child ->
                child.join(id)?.let { joined -> Joined(replacing(child, joined.container), joined.paragraph, joined.offset) }
            }
        }
        val before = children.subList(0, at).indexOfLast { it !is Hidden || it.node is XmlElement }
        val first = children.getOrNull(before) as? Paragraph ?: return null
        val second = children[at] as Paragraph
        val node = joinParagraphs(first.node, second.node) ?: return null
        val merged = Paragraph(first.id, node)
        val next = children.take(before) + merged + children.subList(before + 1, at) + children.drop(at + 1)
        return Joined(Container(this.id, shell, next, true), first.id, paragraphText(first.node).length)
    }

    private fun replacing(old: Container, new: Container) = Container(id, shell, children.map { if (it === old) new else it }, true)

    fun paragraphs(): Sequence<Paragraph> = children.asSequence().flatMap { child ->
        when (child) {
            is Paragraph -> sequenceOf(child)
            is Container -> child.paragraphs()
            is Hidden -> emptySequence()
        }
    }

    fun visible(): List<Block> = children.flatMap { child ->
        when {
            child is Container && child.kind != "tbl" -> child.visible()
            child is Hidden -> emptyList()
            else -> listOf(child)
        }
    }
}

class Joined(val container: Container, val paragraph: Long, val offset: Int)

private val containers = setOf("body", "tbl", "tr", "tc", "sdt", "sdtContent", "customXml", "ins")

class BlockReader(private var nextId: Long = 1) {
    fun read(node: XmlElement): Container = Container(nextId++, node, node.children.map(::readChild))

    private fun readChild(node: XmlNode): Block = when {
        node is XmlElement && node.local == "p" -> Paragraph(nextId++, node)
        node is XmlElement && node.local in containers -> read(node)
        else -> Hidden(nextId++, node)
    }
}
