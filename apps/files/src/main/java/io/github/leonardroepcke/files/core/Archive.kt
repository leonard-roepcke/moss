package io.github.leonardroepcke.files.core

class UnsafeArchive(name: String) : Exception("Unsafe path in archive: $name")

fun safeParts(name: String): List<String> {
    val drive = name.length > 1 && name[1] == ':'
    val parts = name.replace('\\', '/').removeSuffix("/").split('/').filter { it != "." }
    val broken = parts.isEmpty() || parts.any { it.isEmpty() || it == ".." || '\u0000' in it }
    if (drive || broken) throw UnsafeArchive(name)
    return parts
}
