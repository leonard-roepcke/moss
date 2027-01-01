package io.github.leonardroepcke.notes.pdf

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream
import com.tom_roush.pdfbox.util.Matrix
import io.github.leonardroepcke.notes.core.pdf.Box
import io.github.leonardroepcke.notes.core.pdf.PdfMark
import io.github.leonardroepcke.notes.core.pdf.Pen
import io.github.leonardroepcke.notes.core.pdf.Point
import io.github.leonardroepcke.notes.core.pdf.REMARK_LINE
import io.github.leonardroepcke.notes.core.pdf.Remark
import io.github.leonardroepcke.notes.core.pdf.Stroke
import io.github.leonardroepcke.notes.core.pdf.boundsOf
import io.github.leonardroepcke.notes.core.pdf.remarkBox
import java.io.File
import java.io.IOException

const val HIGHLIGHT_ALPHA = 0.4f
private const val PREFIX = "moss-"
private const val PRINTED = 4
private const val HIDDEN_FLAGS = 2 or 32
private const val ASCENT = 0.95f
private val INK_LIST = COSName.getPDFName("InkList")
private val PLACE = COSName.getPDFName("MossPlace")
private val SIZE = COSName.getPDFName("MossSize")

class PdfFonts(private val fallback: File?) {
    fun fontFor(document: PDDocument, text: String): PDFont {
        if (canWrite(PDType1Font.HELVETICA, text)) return PDType1Font.HELVETICA
        return fallback?.takeIf(File::exists)?.let { PDType0Font.load(document, it) } ?: PDType1Font.HELVETICA
    }

    fun writable(font: PDFont, text: String): String = text.codePoints().toArray().joinToString("") { code ->
        val char = String(Character.toChars(code))
        if (canWrite(font, char)) char else "?"
    }

    private fun canWrite(font: PDFont, text: String): Boolean = try {
        text.lines().forEach(font::encode)
        true
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: IOException) {
        false
    }
}

fun newMarkId(): String = PREFIX + java.util.UUID.randomUUID()

private fun isOwn(annotation: COSDictionary): Boolean = annotation.getString(COSName.NM).orEmpty().startsWith(PREFIX)

private fun floats(node: COSBase?): List<Float> = (node as? COSArray)?.let { list ->
    (0 until list.size()).mapNotNull { (list.getObject(it) as? COSNumber)?.floatValue() }
}.orEmpty()

private fun points(numbers: List<Float>): List<Point> = numbers.chunked(2).filter { it.size == 2 }.map { (across, up) -> Point(across, up) }

fun readMarks(page: Int, source: PDPage): List<PdfMark> = annotations(source).filter(::isOwn).mapNotNull { node ->
    val id = node.getString(COSName.NM)
    val color =
        floats(node.getDictionaryObject(COSName.C)).takeIf { it.size == 3 }?.fold(0) { total, part -> total * 256 + Math.round(part * 255) } ?: 0
    if (node.getNameAsString(COSName.SUBTYPE) == "Ink") readStroke(id, page, node, color) else readRemark(id, page, node, color)
}

private fun readStroke(id: String, page: Int, node: COSDictionary, color: Int): Stroke? {
    val line = points(floats((node.getDictionaryObject(INK_LIST) as? COSArray)?.getObject(0)))
    val width = (node.getDictionaryObject(COSName.BS) as? COSDictionary)?.getFloat(COSName.W, 1f) ?: 1f
    val pen = if (node.getFloat(COSName.CA, 1f) < 1f) Pen.HIGHLIGHT else Pen.INK
    return if (line.isEmpty()) null else Stroke(id, page, line, color, width, pen)
}

private fun readRemark(id: String, page: Int, node: COSDictionary, color: Int): Remark? {
    val place = points(floats(node.getDictionaryObject(PLACE))).firstOrNull() ?: return null
    return Remark(id, page, place, node.getString(COSName.CONTENTS).orEmpty(), color, node.getFloat(SIZE, 12f))
}

fun replaceMarks(document: PDDocument, page: PDPage, marks: List<PdfMark>, fonts: PdfFonts) {
    val old = annotations(page)
    if (marks.isEmpty() && old.none(::isOwn)) return
    val next = COSArray()
    old.filterNot(::isOwn).forEach(next::add)
    marks.forEach { mark -> next.add(if (mark is Stroke) strokeNode(document, page, mark) else remarkNode(document, page, mark as Remark, fonts)) }
    page.cosObject.setItem(COSName.ANNOTS, next)
}

private fun numbers(values: List<Float>): COSArray = COSArray().also { list -> values.forEach { list.add(COSFloat(it)) } }

private fun channels(color: Int): List<Float> = listOf(color shr 16 and 0xFF, color shr 8 and 0xFF, color and 0xFF).map { it / 255f }

private fun rectangle(box: Box) = PDRectangle(box.left, box.bottom, box.right - box.left, box.top - box.bottom)

private fun baseNode(page: PDPage, mark: PdfMark, kind: String, box: Box, color: Int, look: PDAppearanceStream) = COSDictionary().apply {
    setItem(COSName.TYPE, COSName.ANNOT)
    setName(COSName.SUBTYPE, kind)
    setString(COSName.NM, mark.id)
    setInt(COSName.F, PRINTED)
    setItem(COSName.P, page.cosObject)
    setItem(COSName.RECT, numbers(listOf(box.left, box.bottom, box.right, box.top)))
    setItem(COSName.C, numbers(channels(color)))
    setItem(COSName.AP, COSDictionary().also { it.setItem(COSName.N, look) })
}

private fun appearance(document: PDDocument, box: PDRectangle, draw: (PDPageContentStream) -> Unit): PDAppearanceStream {
    val look = PDAppearanceStream(document)
    look.resources = PDResources()
    look.bBox = box
    PDPageContentStream(document, look).use(draw)
    return look
}

private fun strokeNode(document: PDDocument, page: PDPage, stroke: Stroke): COSDictionary {
    val box = boundsOf(stroke.points).grown(stroke.width / 2 + 1)
    val look = appearance(document, rectangle(box)) { out -> drawStroke(out, stroke) }
    return baseNode(page, stroke, "Ink", box, stroke.color, look).apply {
        setItem(INK_LIST, COSArray().also { it.add(numbers(stroke.points.flatMap { point -> listOf(point.across, point.up) })) })
        setItem(COSName.BS, COSDictionary().also { it.setFloat(COSName.W, stroke.width) })
        if (stroke.pen == Pen.HIGHLIGHT) setFloat(COSName.CA, HIGHLIGHT_ALPHA)
    }
}

private fun drawStroke(out: PDPageContentStream, stroke: Stroke) {
    if (stroke.pen == Pen.HIGHLIGHT) {
        val state = PDExtendedGraphicsState()
        state.strokingAlphaConstant = HIGHLIGHT_ALPHA
        state.blendMode = BlendMode.MULTIPLY
        out.setGraphicsStateParameters(state)
    }
    val (red, green, blue) = channels(stroke.color)
    out.setStrokingColor(red, green, blue)
    out.setLineWidth(stroke.width)
    out.setLineCapStyle(1)
    out.setLineJoinStyle(1)
    val first = stroke.points.first()
    out.moveTo(first.across, first.up)
    if (stroke.points.size == 1) out.lineTo(first.across + 0.01f, first.up)
    stroke.points.drop(1).forEach { out.lineTo(it.across, it.up) }
    out.stroke()
}

private fun remarkNode(document: PDDocument, page: PDPage, remark: Remark, fonts: PdfFonts): COSDictionary {
    val font = fonts.fontFor(document, remark.text)
    val lines = remark.text.lines().map { fonts.writable(font, it) }
    val width = (lines.maxOf { font.getStringWidth(it) } / 1000 * remark.size).coerceAtLeast(1f)
    val height = lines.size * remark.size * REMARK_LINE
    val look = appearance(document, PDRectangle(width, height)) { out ->
        val (red, green, blue) = channels(remark.color)
        out.beginText()
        out.setFont(font, remark.size)
        out.setNonStrokingColor(red, green, blue)
        out.setLeading((remark.size * REMARK_LINE).toDouble())
        out.newLineAtOffset(0f, height - remark.size * ASCENT)
        lines.forEach { line ->
            out.showText(line)
            out.newLine()
        }
        out.endText()
    }
    val rotation = page.rotation.mod(360)
    look.setMatrix(Matrix.getRotateInstance(Math.toRadians(rotation.toDouble()), 0f, 0f).createAffineTransform())
    return baseNode(page, remark, "FreeText", remarkBox(remark, rotation, width), remark.color, look).apply {
        setString(COSName.CONTENTS, remark.text)
        setString(COSName.DA, channels(remark.color).joinToString(" ", postfix = " rg /Helv ${remark.size} Tf"))
        setItem(PLACE, numbers(listOf(remark.at.across, remark.at.up)))
        setFloat(SIZE, remark.size)
        setItem(COSName.getPDFName("Border"), COSArray().also { list -> repeat(3) { list.add(COSInteger.ZERO) } })
    }
}

fun flatten(document: PDDocument, page: PDPage) {
    val all = annotations(page)
    val shown =
        all.filterNot(::isOwn).filter { it.getInt(COSName.F, 0) and HIDDEN_FLAGS == 0 }.mapNotNull { node -> normalLook(node)?.let { node to it } }
    if (shown.isNotEmpty()) {
        PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { out ->
            shown.forEach { (node, look) -> drawLook(out, node, look) }
        }
    }
    page.cosObject.removeItem(COSName.ANNOTS)
}

private fun normalLook(node: COSDictionary): PDFormXObject? {
    val normal = (node.getDictionaryObject(COSName.AP) as? COSDictionary)?.getDictionaryObject(COSName.N)
    val stream = normal as? COSStream ?: (normal as? COSDictionary)?.getDictionaryObject(node.getNameAsString(COSName.AS) ?: "Off") as? COSStream
    return stream?.let(::PDFormXObject)
}

private fun drawLook(out: PDPageContentStream, node: COSDictionary, look: PDFormXObject) {
    val target = floats(node.getDictionaryObject(COSName.RECT)).takeIf { it.size == 4 } ?: return
    val box = look.bBox ?: return
    val corners =
        listOf(box.lowerLeftX, box.upperRightX).flatMap { across ->
            listOf(box.lowerLeftY, box.upperRightY).map { up -> look.matrix.transformPoint(across, up) }
        }
    val left = corners.minOf { it.x }
    val bottom = corners.minOf { it.y }
    val width = corners.maxOf { it.x } - left
    val height = corners.maxOf { it.y } - bottom
    if (width == 0f || height == 0f) return
    val scaleX = kotlin.math.abs(target[2] - target[0]) / width
    val scaleY = kotlin.math.abs(target[3] - target[1]) / height
    out.saveGraphicsState()
    out.transform(Matrix(scaleX, 0f, 0f, scaleY, minOf(target[0], target[2]) - left * scaleX, minOf(target[1], target[3]) - bottom * scaleY))
    out.drawForm(look)
    out.restoreGraphicsState()
}
