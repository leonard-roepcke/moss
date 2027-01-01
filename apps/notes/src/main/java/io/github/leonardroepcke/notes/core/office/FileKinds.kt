package io.github.leonardroepcke.notes.core.office

import io.github.leonardroepcke.notes.core.FileKind
import java.io.File
import java.io.IOException
import java.util.zip.ZipException

enum class Problem { UNKNOWN_KIND, OLD_OR_LOCKED, UNREADABLE, TOO_LARGE }

class FileProblem(val problem: Problem) : IOException(problem.name)

private const val HEADER_BYTES = 1024
private val oldOffice = listOf(0xD0, 0xCF, 0x11, 0xE0).map(Int::toByte)

fun kindOf(file: File): FileKind {
    val header = file.inputStream().use { input -> ByteArray(HEADER_BYTES).let { it.copyOf(input.read(it).coerceAtLeast(0)) } }
    if (header.take(4) == oldOffice) throw FileProblem(Problem.OLD_OR_LOCKED)
    if ("%PDF-" in header.toString(Charsets.ISO_8859_1)) return FileKind.PDF
    if (header.size < 4 || header[0] != 'P'.code.toByte() || header[1] != 'K'.code.toByte()) throw FileProblem(Problem.UNKNOWN_KIND)
    return zippedKind(file)
}

private fun zippedKind(file: File): FileKind = try {
    OfficePackage(file).use(::officeKind)
} catch (_: ZipException) {
    throw FileProblem(Problem.UNREADABLE)
}

private fun officeKind(source: OfficePackage): FileKind {
    val main = source.mainPart("")
    return when {
        main.startsWith("word/") || source.has("word/document.xml") -> FileKind.WORD
        main.startsWith("xl/") && !main.endsWith(".bin") -> FileKind.SHEET
        else -> throw FileProblem(Problem.UNKNOWN_KIND)
    }
}

fun nameWithExtension(name: String, kind: FileKind): String {
    val clean = name.replace(Regex("""[\\/\p{Cntrl}]"""), " ").trim().ifEmpty { "File" }
    val known = clean.substringAfterLast('.', "").lowercase()
    val allowed = when (kind) {
        FileKind.PDF -> setOf("pdf")
        FileKind.WORD -> setOf("docx", "docm", "dotx", "dotm")
        FileKind.SHEET -> setOf("xlsx", "xlsm", "xltx", "xltm")
    }
    return if (known in allowed) clean else "$clean.${kind.extension}"
}
