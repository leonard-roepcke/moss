package io.github.leonardroepcke.gallery.core

fun kindsWanted(types: List<String>): (Media) -> Boolean {
    val directories = mapOf("vnd.android.cursor.dir/image" to "image/*", "vnd.android.cursor.dir/video" to "video/*")
    val plain = types.map { directories[it] ?: it.lowercase() }
    if (plain.isEmpty() || "*/*" in plain) return { true }
    return { media -> plain.any { type -> if (type.endsWith("/*")) media.mime.startsWith(type.dropLast(1)) else media.mime == type } }
}
