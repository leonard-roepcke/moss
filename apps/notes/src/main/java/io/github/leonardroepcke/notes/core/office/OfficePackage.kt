package io.github.leonardroepcke.notes.core.office

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

private const val CONTENT_TYPES = "[Content_Types].xml"
private const val MAX_PART_BYTES = 200L * 1024 * 1024

class OfficePackage private constructor(private val zip: ZipFile, private val changes: Map<String, ByteArray?>) : Closeable by zip {
    constructor(file: File) : this(ZipFile(file), emptyMap())

    val names: List<String>
        get() = (zip.entries().asSequence().map { it.name }.toList() + changes.keys).distinct().filter { it !in changes || changes[it] != null }

    fun has(name: String): Boolean = if (name in changes) changes[name] != null else zip.getEntry(name) != null

    fun bytes(name: String): ByteArray? {
        if (name in changes) return changes[name]
        val entry = zip.getEntry(name) ?: return null
        if (entry.size > MAX_PART_BYTES) throw IOException("$name is too large")
        return zip.getInputStream(entry).use { it.readBytes() }
    }

    fun xml(name: String): XmlDocument? = bytes(name)?.let(::parseXml)

    fun with(name: String, content: ByteArray?): OfficePackage = OfficePackage(zip, changes + (name to content))

    fun with(name: String, content: XmlDocument): OfficePackage = with(name, content.toBytes())

    fun writeTo(target: File) {
        ZipOutputStream(target.outputStream().buffered()).use { out ->
            zip.entries().asSequence().filterNot { it.isDirectory }.distinctBy { it.name }.forEach { entry -> copyEntry(entry, out) }
            changes.filter { (name, content) -> content != null && zip.getEntry(name) == null }.forEach { (name, content) ->
                out.putNextEntry(ZipEntry(name))
                out.write(content)
                out.closeEntry()
            }
        }
    }

    private fun copyEntry(entry: ZipEntry, out: ZipOutputStream) {
        val changed = entry.name in changes
        val content = changes[entry.name]
        if (changed && content == null) return
        val copy = ZipEntry(entry.name)
        if (entry.time >= 0) copy.time = entry.time
        if (!changed && entry.method == ZipEntry.STORED) {
            copy.method = ZipEntry.STORED
            copy.size = entry.size
            copy.crc = entry.crc
        }
        out.putNextEntry(copy)
        if (content != null) out.write(content) else zip.getInputStream(entry).use { it.copyTo(out) }
        out.closeEntry()
    }

    fun verify(written: File) {
        OfficePackage(written).use { copy ->
            if (copy.names.toSet() != names.filterNot { it.endsWith("/") }.toSet()) throw IOException("Parts are missing after saving")
            copy.names.forEach { name -> checkPart(copy, name) }
        }
    }

    private fun checkPart(copy: OfficePackage, name: String) {
        val expected = changes[name]
        val entry = zip.getEntry(name)
        val source = expected?.inputStream() ?: zip.getInputStream(entry)
        val same =
            source.use { first ->
                copy.zip.getInputStream(copy.zip.getEntry(name)).use { second -> sameContent(first.buffered(), second.buffered()) }
            }
        if (!same) throw IOException("$name changed while saving")
    }

    fun withContentType(partName: String, type: String): OfficePackage {
        val types = xml(CONTENT_TYPES) ?: throw IOException("$CONTENT_TYPES is missing")
        val entry = element(types.root.sibling("Override"), "PartName" to "/$partName", "ContentType" to type)
        return with(CONTENT_TYPES, types.withRoot(types.root.withChildren(types.root.children + entry)))
    }

    fun withRelation(owner: String, type: String, target: String): OfficePackage {
        val path = relationsPath(owner)
        val relations =
            xml(path) ?: parseXml("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"></Relationships>""")
        val used = relations.root.elements.mapNotNull { it.attr("Id") }.toSet()
        val id = generateSequence(1) { it + 1 }.map { "rIdMoss$it" }.first { it !in used }
        val entry = element(relations.root.sibling("Relationship"), "Id" to id, "Type" to type, "Target" to target)
        return with(path, relations.withRoot(relations.root.withChildren(relations.root.children + entry)))
    }

    fun withoutPart(owner: String, partName: String): OfficePackage {
        if (!has(partName)) return this
        val removed = with(partName, null as ByteArray?)
        val withoutType = removed.xml(CONTENT_TYPES)?.let { types ->
            removed.with(CONTENT_TYPES, types.withRoot(types.root.dropping { it.attr("PartName") == "/$partName" }))
        } ?: removed
        val path = relationsPath(owner)
        val relations = withoutType.xml(path) ?: return withoutType
        val next = relations.root.dropping { resolvePart(owner, it.attr("Target").orEmpty()) == partName }
        return withoutType.with(path, relations.withRoot(next))
    }

    fun relations(owner: String): Map<String, Relation> = xml(relationsPath(owner))?.root?.elements.orEmpty().associate { entry ->
        val external = entry.attr("TargetMode") == "External"
        val target = entry.attr("Target").orEmpty()
        entry.attr("Id").orEmpty() to
            Relation(entry.attr("Type").orEmpty().substringAfterLast('/'), if (external) target else resolvePart(owner, target))
    }

    fun mainPart(fallback: String): String = relations("").values.firstOrNull { it.type == "officeDocument" }?.target ?: fallback
}

class Relation(val type: String, val target: String)

private fun <T> Sequence<T>?.orEmpty(): Sequence<T> = this ?: emptySequence()

private fun XmlElement.dropping(unwanted: (XmlElement) -> Boolean): XmlElement =
    withChildren(children.filterNot { it is XmlElement && unwanted(it) })

private fun relationsPath(owner: String): String {
    val folder = owner.substringBeforeLast('/', "")
    return "${if (folder.isEmpty()) "" else "$folder/"}_rels/${owner.substringAfterLast('/')}.rels"
}

fun resolvePart(owner: String, target: String): String {
    if (target.startsWith("/")) return target.drop(1)
    val steps = owner.substringBeforeLast('/', "").split('/').filter { it.isNotEmpty() } + target.split('/')
    return steps.fold(emptyList<String>()) { path, step ->
        when (step) {
            ".", "" -> path
            ".." -> path.dropLast(1)
            else -> path + step
        }
    }.joinToString("/")
}

private fun sameContent(first: InputStream, second: InputStream): Boolean {
    while (true) {
        val left = first.read()
        if (left != second.read()) return false
        if (left < 0) return true
    }
}
