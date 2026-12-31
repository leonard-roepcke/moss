package io.github.leonardroepcke.files.core

private const val MAX_NAME_BYTES = 255
private const val FORBIDDEN = "/\\:*?\"<>|"

fun isValidName(name: String): Boolean =
    name.isNotBlank() && name != "." && name != ".." && !isInternal(name) &&
        name.none { it in FORBIDDEN || it.isISOControl() } && name.encodeToByteArray().size <= MAX_NAME_BYTES

fun cleanName(name: String, fallback: String): String {
    val cleaned = name.substringAfterLast('/').map { if (it in FORBIDDEN || it.isISOControl()) '_' else it }.joinToString("").trim()
    return if (isValidName(cleaned)) cleaned else fallback
}

fun stemOf(name: String): String {
    val dot = name.lastIndexOf('.')
    if (dot <= 0) return name
    val stem = name.substring(0, dot)
    return if (stem.endsWith(".tar", ignoreCase = true) && stem.length > 4) stem.dropLast(4) else stem
}

fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase().takeIf { name.lastIndexOf('.') > 0 }.orEmpty()

fun freeName(name: String, folder: Boolean, taken: (String) -> Boolean): String {
    if (!taken(name)) return name
    val stem = if (folder) name else stemOf(name)
    val ending = name.removePrefix(stem)
    return generateSequence(2) { it + 1 }.map { "$stem ($it)$ending" }.first { !taken(it) }
}
