package io.github.leonardroepcke.gallery.core

data class Media(
    val id: Long,
    val name: String,
    val folder: String,
    val mime: String,
    val taken: Long,
    val modified: Long,
    val size: Long,
    val width: Int,
    val height: Int,
    val turn: Int,
    val duration: Long,
    val source: String? = null,
) {
    val video: Boolean get() = mime.startsWith("video/")
    val animated: Boolean get() = mime == "image/gif"
    val stamp: Long get() = modified * 31 + size
    val shownWidth: Int get() = if (turn % 180 == 0) width else height
    val shownHeight: Int get() = if (turn % 180 == 0) height else width
}

data class PhotoKey(val id: Long, val name: String, val size: Long, val taken: Long)

fun Media.key() = PhotoKey(id, name, size, taken)

fun durationText(millis: Long): String {
    val seconds = millis / 1000
    val hours = seconds / 3600
    val rest = "%02d".format(seconds % 60)
    return if (hours > 0) "$hours:${"%02d".format(seconds / 60 % 60)}:$rest" else "${seconds / 60}:$rest"
}

fun sizeText(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1e6)
    else -> "${(bytes + 999) / 1000} KB"
}
