package io.github.leonardroepcke.notes

import io.github.leonardroepcke.notes.core.office.OfficePackage
import java.io.File

fun fixture(name: String): File = File(requireNotNull(XmlTest::class.java.classLoader?.getResource(name)).toURI())

fun saved(content: OfficePackage, name: String): OfficePackage {
    val target = File("build/roundtrip").apply { mkdirs() }.resolve(name)
    content.writeTo(target)
    content.verify(target)
    return OfficePackage(target)
}

fun changedParts(before: OfficePackage, after: OfficePackage): Set<String> =
    (before.names + after.names).toSet().filterNot { before.bytes(it).contentEquals(after.bytes(it)) }.toSet()
