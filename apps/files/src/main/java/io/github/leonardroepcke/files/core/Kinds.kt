package io.github.leonardroepcke.files.core

enum class Kind { FOLDER, IMAGE, VIDEO, AUDIO, DOCUMENT, ARCHIVE, OTHER }

const val NOTES_PACKAGE = "io.github.leonardroepcke.notes"
const val GALLERY_PACKAGE = "io.github.leonardroepcke.gallery"
const val ANY_TYPE = "application/octet-stream"
const val APP_TYPE = "application/vnd.android.package-archive"

private const val OFFICE = "application/vnd.openxmlformats-officedocument"
private val notesEndings = setOf("pdf", "docx", "xlsx", "md", "markdown")
private val textEndings = setOf("kt", "py", "cpp", "h", "hpp", "c", "java", "rs", "sh", "toml", "yaml", "yml", "ini", "conf", "log", "lua", "tex")

private val types = mapOf(
    "pdf" to "application/pdf",
    "docx" to "$OFFICE.wordprocessingml.document",
    "xlsx" to "$OFFICE.spreadsheetml.sheet",
    "pptx" to "$OFFICE.presentationml.presentation",
    "doc" to "application/msword",
    "xls" to "application/vnd.ms-excel",
    "odt" to "application/vnd.oasis.opendocument.text",
    "ods" to "application/vnd.oasis.opendocument.spreadsheet",
    "epub" to "application/epub+zip",
    "md" to "text/markdown",
    "markdown" to "text/markdown",
    "txt" to "text/plain",
    "csv" to "text/csv",
    "html" to "text/html",
    "json" to "application/json",
    "xml" to "text/xml",
    "jpg" to "image/jpeg",
    "jpeg" to "image/jpeg",
    "png" to "image/png",
    "gif" to "image/gif",
    "webp" to "image/webp",
    "heic" to "image/heic",
    "heif" to "image/heif",
    "avif" to "image/avif",
    "bmp" to "image/bmp",
    "svg" to "image/svg+xml",
    "dng" to "image/x-adobe-dng",
    "mp4" to "video/mp4",
    "mkv" to "video/x-matroska",
    "webm" to "video/webm",
    "mov" to "video/quicktime",
    "3gp" to "video/3gpp",
    "avi" to "video/x-msvideo",
    "mp3" to "audio/mpeg",
    "m4a" to "audio/mp4",
    "flac" to "audio/flac",
    "ogg" to "audio/ogg",
    "opus" to "audio/ogg",
    "wav" to "audio/x-wav",
    "zip" to "application/zip",
    "7z" to "application/x-7z-compressed",
    "rar" to "application/vnd.rar",
    "tar" to "application/x-tar",
    "gz" to "application/gzip",
    "apk" to APP_TYPE,
)

private val archives = setOf("zip", "7z", "rar", "tar", "gz")

fun typeOf(name: String): String? {
    val ending = extensionOf(name)
    return types[ending] ?: if (ending in textEndings) "text/plain" else null
}

fun kindOf(entry: Entry): Kind {
    if (entry.folder) return Kind.FOLDER
    val type = typeOf(entry.name) ?: return Kind.OTHER
    return when {
        type.startsWith("image/") -> Kind.IMAGE
        type.startsWith("video/") -> Kind.VIDEO
        type.startsWith("audio/") -> Kind.AUDIO
        extensionOf(entry.name) in archives -> Kind.ARCHIVE
        type == APP_TYPE -> Kind.OTHER
        else -> Kind.DOCUMENT
    }
}

fun isZip(name: String): Boolean = extensionOf(name) == "zip"

fun preferredApp(name: String): String? {
    val type = typeOf(name).orEmpty()
    return when {
        extensionOf(name) in notesEndings -> NOTES_PACKAGE
        type.startsWith("image/") || type.startsWith("video/") -> GALLERY_PACKAGE
        else -> null
    }
}

fun isEditable(name: String): Boolean {
    val type = typeOf(name) ?: return false
    return type.startsWith("text/") || type.startsWith("image/") || kindOf(Entry(name, false, 0, 0)) == Kind.DOCUMENT
}

fun commonType(names: List<String>): String {
    val all = names.map { typeOf(it) ?: ANY_TYPE }.distinct()
    if (all.size == 1) return all.single()
    val group = all.map { it.substringBefore('/') }.distinct().singleOrNull() ?: return "*/*"
    return "$group/*"
}
