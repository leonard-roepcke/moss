package io.github.leonardroepcke.notes.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.File

data class PageSize(val width: Int, val height: Int) {
    fun turned(turn: Int): PageSize = if (turn % 180 == 0) this else PageSize(height, width)
}

data class Cut(val left: Float, val top: Float, val right: Float, val bottom: Float)

class PageRenderer(file: File) : Closeable {
    private val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(descriptor)
    private var closed = false

    val count: Int = renderer.pageCount

    @Synchronized
    fun size(index: Int): PageSize = if (closed) PageSize(1, 1) else renderer.openPage(index).use { PageSize(it.width, it.height) }

    @Synchronized
    fun render(index: Int, turn: Int, width: Int, cut: Cut = Cut(0f, 0f, 1f, 1f)): Bitmap? {
        if (closed || index >= count) return null
        return renderer.openPage(index).use { page ->
            val shown = PageSize(page.width, page.height).turned(turn)
            val scale = width / shown.width.toFloat()
            val height = shown.height * scale
            val bitmap = Bitmap.createBitmap(
                (width * (cut.right - cut.left)).toInt().coerceAtLeast(1),
                (height * (cut.bottom - cut.top)).toInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888
            )
            bitmap.eraseColor(Color.WHITE)
            val matrix = Matrix().apply {
                setRotate(turn.toFloat())
                when (turn) {
                    90 -> postTranslate(page.height.toFloat(), 0f)
                    180 -> postTranslate(page.width.toFloat(), page.height.toFloat())
                    270 -> postTranslate(0f, page.width.toFloat())
                }
                postScale(scale, scale)
                postTranslate(-width * cut.left, -height * cut.top)
            }
            page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        renderer.close()
        descriptor.close()
    }
}
