package io.github.leonardroepcke.notes.pdf

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDChoice
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDPushButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTerminalField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import io.github.leonardroepcke.notes.core.pdf.Box
import io.github.leonardroepcke.notes.core.pdf.FieldKind
import io.github.leonardroepcke.notes.core.pdf.FormField
import io.github.leonardroepcke.notes.core.pdf.Frame
import io.github.leonardroepcke.notes.core.pdf.PdfEdits
import io.github.leonardroepcke.notes.core.pdf.PdfMark
import io.github.leonardroepcke.notes.core.pdf.PdfPage
import java.io.File
import java.io.IOException

private const val MEMORY_BYTES = 48L * 1024 * 1024

enum class PdfLimit { SIGNATURE, PROTECTED, SPECIAL_FORM, ATTACHMENTS }

class PdfContent(
    val frames: List<Frame>,
    val marks: List<PdfMark>,
    val fields: List<FormField>,
    val limits: Set<PdfLimit>,
    val needsCleanView: Boolean
)

fun <T> openPdf(file: File, password: String = "", use: (PDDocument) -> T): T =
    PDDocument.load(file, password, MemoryUsageSetting.setupMixed(MEMORY_BYTES)).use(use)

fun needsPassword(file: File): Boolean = try {
    openPdf(file) { false }
} catch (_: InvalidPasswordException) {
    true
}

fun unlock(file: File, password: String, target: File) = openPdf(file, password) { document ->
    document.isAllSecurityToBeRemoved = true
    document.save(target)
}

fun readPdf(file: File): PdfContent = openPdf(file) { document ->
    val pages = document.pages.toList()
    val annotated = pages.any { page -> annotations(page).any { it.isShown() } }
    PdfContent(pages.map(::frameOf), pages.flatMapIndexed(::readMarks), readFields(document, pages), limitsOf(document), annotated)
}

fun frameOf(page: PDPage): Frame = page.cropBox.let { Frame(it.lowerLeftX, it.lowerLeftY, it.width, it.height, page.rotation.mod(360)) }

fun annotations(page: PDPage): List<COSDictionary> =
    (page.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray)?.let { list ->
        (0 until list.size()).mapNotNull { list.getObject(it) as? COSDictionary }
    }.orEmpty()

private fun COSDictionary.isShown(): Boolean = getNameAsString(COSName.SUBTYPE) !in setOf("Link", "Popup")

private fun limitsOf(document: PDDocument): Set<PdfLimit> = setOfNotNull(
    PdfLimit.PROTECTED.takeIf { document.isEncrypted },
    PdfLimit.SIGNATURE.takeIf { document.signatureDictionaries.isNotEmpty() },
    PdfLimit.SPECIAL_FORM.takeIf { document.documentCatalog.acroForm?.xfa != null },
    PdfLimit.ATTACHMENTS.takeIf { document.documentCatalog.names?.embeddedFiles != null }
)

private fun readFields(document: PDDocument, pages: List<PDPage>): List<FormField> {
    val form = document.documentCatalog.acroForm ?: return emptyList()
    val owners = HashMap<COSDictionary, Int>()
    pages.forEachIndexed { i, page -> annotations(page).forEach { owners[it] = i } }
    return form.fieldTree.filterIsInstance<PDTerminalField>().filterNot { it.isReadOnly || it is PDPushButton }.flatMap { field ->
        field.widgets.mapNotNull { widget ->
            val page = owners[widget.cosObject] ?: return@mapNotNull null
            val area = widget.rectangle ?: return@mapNotNull null
            describe(field, page, Box(area.lowerLeftX, area.lowerLeftY, area.upperRightX, area.upperRightY), widget.cosObject)
        }
    }
}

private fun describe(field: PDField, page: Int, box: Box, widget: COSDictionary): FormField? {
    val name = field.fullyQualifiedName ?: return null
    return when (field) {
        is PDTextField -> FormField(name, page, box, FieldKind.TEXT, field.value.orEmpty(), emptyList(), field.isMultiline)
        is PDCheckBox -> FormField(name, page, box, FieldKind.CHECK, field.value.orEmpty(), emptyList(), false, field.onValue)
        is PDButton -> FormField(name, page, box, FieldKind.CHECK, field.value.orEmpty(), emptyList(), false, onState(widget))
        is PDChoice -> FormField(name, page, box, FieldKind.CHOICE, field.value.firstOrNull().orEmpty(), field.optionsDisplayValues, false)
        else -> null
    }
}

private fun onState(widget: COSDictionary): String {
    val states = (widget.getDictionaryObject(COSName.AP) as? COSDictionary)?.getDictionaryObject(COSName.N) as? COSDictionary
    return states?.keySet()?.map { it.name }?.firstOrNull { it != "Off" }.orEmpty()
}

private fun fill(document: PDDocument, fields: Map<String, String>) {
    val form = document.documentCatalog.acroForm ?: return
    fields.forEach { (name, value) ->
        val field = form.getField(name) ?: return@forEach
        try {
            write(field, value)
        } catch (error: IllegalArgumentException) {
            throw IOException("This text does not fit the font of the form", error)
        }
    }
}

private fun write(field: PDField, value: String) = when (field) {
    is PDButton -> field.setValue(value.ifEmpty { "Off" })
    is PDChoice -> field.setValue(field.optionsExportValues.getOrNull(field.optionsDisplayValues.indexOf(value)) ?: value)
    else -> field.setValue(value)
}

fun startEdits(content: PdfContent): PdfEdits = PdfEdits(content.frames.indices.map { PdfPage(it) }, content.marks)

fun writePdf(source: File, edits: PdfEdits, target: File, fonts: PdfFonts) {
    openPdf(source) { document ->
        fill(document, edits.fields)
        val pages = document.pages.toList()
        val kept = edits.pages.associateBy { it.index }
        pages.forEachIndexed { i, page ->
            val state = kept[i]
            if (state != null && state.turn != 0) page.rotation = (page.rotation + state.turn).mod(360)
            if (state != null) replaceMarks(document, page, edits.marks.filter { it.page == i }, fonts)
        }
        pages.filterIndexed { i, _ -> i !in kept }.forEach { document.removePage(it) }
        document.save(target)
    }
    verify(target, edits)
}

private fun verify(target: File, edits: PdfEdits) = openPdf(target) { document ->
    if (document.numberOfPages != edits.pages.size) throw IOException("Pages are missing after saving")
    val found = document.pages.flatMapIndexed(::readMarks).mapTo(HashSet()) { it.id }
    if (edits.marks.any { it.id !in found }) throw IOException("Notes are missing after saving")
}

fun writeCleanView(source: File, fields: Map<String, String>, target: File) = openPdf(source) { document ->
    fill(document, fields)
    document.documentCatalog.acroForm?.let { if (it.needAppearances) it.refreshAppearances() }
    document.pages.forEach { page -> flatten(document, page) }
    document.isAllSecurityToBeRemoved = true
    document.save(target)
}
