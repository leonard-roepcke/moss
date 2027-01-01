package io.github.leonardroepcke.notes.pdf

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.leonardroepcke.notes.core.pdf.PdfPage
import io.github.leonardroepcke.notes.session.PdfView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val PREVIEW_SHARE = 4
private const val PREVIEW_RANGE = 24
private const val SHARP_RANGE = 2
private const val SETTLE_MILLIS = 120L

class PageImage(val image: ImageBitmap, val width: Int, val version: Int)

class Detail(val page: PdfPage, val cut: Cut, val image: ImageBitmap, val version: Int)

data class Wanted(val pages: List<PdfPage>, val visible: IntRange, val width: Int, val zoom: Float, val cuts: Map<PdfPage, Cut>)

class PageImages {
    private val previews = mutableStateMapOf<PdfPage, PageImage>()
    private val sharp = mutableStateMapOf<PdfPage, PageImage>()
    var details by mutableStateOf(emptyList<Detail>())
        private set

    fun best(page: PdfPage): ImageBitmap? = (sharp[page] ?: previews[page])?.image

    suspend fun prepare(view: PdfView, wanted: Wanted) {
        if (wanted.width <= 0 || wanted.visible.isEmpty()) return
        val near = near(wanted, SHARP_RANGE)
        val far = near(wanted, PREVIEW_RANGE)
        sharp.keys.filter { it !in near }.forEach(sharp::remove)
        previews.keys.filter { it !in far }.forEach(previews::remove)
        val shown = wanted.pages.slice(wanted.visible)
        shown.forEach { load(view, it, wanted.width / PREVIEW_SHARE, previews) }
        shown.forEach { load(view, it, wanted.width, sharp) }
        if (wanted.zoom <= 1.05f) details = emptyList()
        near.filter { it !in shown }.forEach { load(view, it, wanted.width, sharp) }
        if (wanted.zoom > 1.05f) magnify(view, wanted, shown)
        far.filter { it !in near }.forEach { load(view, it, wanted.width / PREVIEW_SHARE, previews) }
    }

    private fun near(wanted: Wanted, range: Int): List<PdfPage> =
        wanted.pages.indices.filter {
            it in wanted.visible.first - range..wanted.visible.last + range
        }.sortedBy { distance(it, wanted.visible) }.map(wanted.pages::get)

    private fun distance(index: Int, visible: IntRange): Int = if (index < visible.first) visible.first - index else index - visible.last

    private suspend fun load(view: PdfView, page: PdfPage, width: Int, target: MutableMap<PdfPage, PageImage>) {
        val known = target[page]
        if (known != null && known.width == width && known.version == view.version) return
        render(view, page, width, Cut(0f, 0f, 1f, 1f))?.let { target[page] = PageImage(it, width, view.version) }
    }

    private suspend fun magnify(view: PdfView, wanted: Wanted, shown: List<PdfPage>) {
        delay(SETTLE_MILLIS)
        val width = (wanted.width * wanted.zoom).toInt()
        details = shown.mapNotNull { page ->
            val cut = wanted.cuts[page] ?: return@mapNotNull null
            render(view, page, width, cut)?.let { Detail(page, cut, it, view.version) }
        }
    }

    private suspend fun render(view: PdfView, page: PdfPage, width: Int, cut: Cut): ImageBitmap? = withContext(Dispatchers.IO) {
        try {
            view.renderer.render(page.index, page.turn, width.coerceAtLeast(1), cut)?.asImageBitmap()
        } catch (error: IllegalStateException) {
            Log.w("Notes", "A page could not be drawn", error)
            null
        } catch (error: OutOfMemoryError) {
            Log.w("Notes", "A page is too large to draw", error)
            null
        }
    }
}
