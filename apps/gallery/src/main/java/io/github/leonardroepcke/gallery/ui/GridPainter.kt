package io.github.leonardroepcke.gallery.ui

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.gallery.Gallery
import io.github.leonardroepcke.gallery.core.GridGeometry
import io.github.leonardroepcke.gallery.core.Grouping
import io.github.leonardroepcke.gallery.core.Listing
import io.github.leonardroepcke.gallery.core.Media
import io.github.leonardroepcke.gallery.core.Placement
import io.github.leonardroepcke.gallery.core.blend
import io.github.leonardroepcke.gallery.core.densities
import io.github.leonardroepcke.gallery.core.durationText
import io.github.leonardroepcke.gallery.core.place
import io.github.leonardroepcke.gallery.data.TINY_SIDE
import io.github.leonardroepcke.gallery.image.PAGE_COLUMNS
import io.github.leonardroepcke.gallery.image.Page
import io.github.leonardroepcke.gallery.image.sharpSide
import io.github.leonardroepcke.moss.ui.MossColors
import java.time.LocalDate

private const val BADGE_CELL = 200f
private const val MARK_CELL = 56f

data class Marks(
    val selected: Set<Long> = emptySet(),
    val selecting: Boolean = false,
    val favourites: Set<Long> = emptySet(),
    val absent: Long? = null,
)

class GridPainter(
    private val gallery: Gallery,
    private val listing: Listing,
    private val colors: MossColors,
    private val measurer: TextMeasurer,
    private val headline: TextStyle,
    private val badge: TextStyle,
    private val resources: Resources,
) {
    private val image = Paint(Paint.FILTER_BITMAP_FLAG)
    private val blank = Paint().apply { color = colors.surfaceMuted.toArgb() }
    private val blankAlpha = blank.alpha
    private val from = Rect()
    private val to = RectF()
    private val labels = HashMap<Pair<Long, Grouping>, TextLayoutResult>()
    private val badges = HashMap<String, TextLayoutResult>()
    private val pages = arrayOfNulls<Page>(listing.pageKeys.size)
    private val asked = BooleanArray(listing.pageKeys.size)
    private val loved = PathParser().parsePathString(HEART).toPath()
    private val today = LocalDate.now()

    fun draw(scope: DrawScope, state: GridState, marks: Marks) {
        if (gallery.thumbs.version + gallery.pages.version < 0) return
        asked.fill(false)
        val pinch = state.pinch
        val current = state.grid ?: return
        if (pinch == null) return level(scope, state.density, current, Placement(1f, 0f, -state.offset), 1f, marks)
        val mix = blend(state.grids.map { it.cell }, pinch.cell)
        val placed = { index: Int, closeness: Float ->
            place(state.grids[index], pinch.anchor, pinch.focal.x, pinch.focal.y, pinch.cell, closeness, state.height)
        }
        level(scope, mix.near, state.grids[mix.near], placed(mix.near, 1 - mix.part), minOf(1f, (1 - mix.part) * 2), marks)
        if (mix.far != mix.near) level(scope, mix.far, state.grids[mix.far], placed(mix.far, mix.part), minOf(1f, mix.part * 2), marks)
    }

    private fun level(scope: DrawScope, density: Int, grid: GridGeometry, placement: Placement, alpha: Float, marks: Marks) {
        val canvas = scope.drawContext.canvas.nativeCanvas
        val grouping = densities[density].grouping
        val cell = grid.cell * placement.scale
        image.alpha = (alpha * 255).toInt()
        blank.alpha = (alpha * blankAlpha).toInt()
        val top = maxOf(-placement.top / placement.scale, 0f)
        val bottom = (scope.size.height - placement.top) / placement.scale
        grid.forEachCell(
            top,
            bottom,
            { section, sectionTop -> header(scope, section, grouping, sectionTop * placement.scale + placement.top, alpha, grid.header) },
        ) { index, cellLeft, cellTop ->
            val left = cellLeft * placement.scale + placement.left
            val itemTop = cellTop * placement.scale + placement.top
            val media = listing.cells[index]
            if (media.id != marks.absent) {
                val inset = if (media.id in marks.selected) cell * 0.09f else 0f
                to.set(left + inset, itemTop + inset, left + cell - inset, itemTop + cell - inset)
                cell(canvas, index, media, sharpSide(grid.cell))
                if (cell > BADGE_CELL) badges(scope, index, media, marks, alpha)
                if (marks.selecting && cell > MARK_CELL) mark(scope, media.id in marks.selected)
            }
        }
    }

    private fun cell(canvas: Canvas, index: Int, media: Media, side: Int) {
        val sharp = if (side == 0) null else gallery.thumbs.sharp(media, side) ?: gallery.thumbs.anySharp(media)
        if (sharp != null) return canvas.drawBitmap(sharp, null, to, image)
        val place = listing.placeOf(index)
        val page = pageFor(listing.pageOf(index))
        if (page == null || !page.present[place]) return canvas.drawRect(to, blank)
        val left = place % PAGE_COLUMNS * TINY_SIDE
        val top = place / PAGE_COLUMNS * TINY_SIDE
        from.set(left, top, left + TINY_SIDE, top + TINY_SIDE)
        canvas.drawBitmap(page.bitmap, from, to, image)
    }

    private fun pageFor(number: Int): Page? {
        if (!asked[number]) {
            asked[number] = true
            pages[number] = gallery.pages.page(listing, number)
        }
        return pages[number]
    }

    private fun header(scope: DrawScope, section: Int, grouping: Grouping, top: Float, alpha: Float, height: Float) {
        val day = listing.sections(grouping).days[section]
        val label = labels.getOrPut(day to grouping) { measurer.measure(sectionLabel(resources, day, grouping, today), headline) }
        with(scope) {
            drawText(label, topLeft = Offset(16.dp.toPx(), top + height - label.size.height - 8.dp.toPx()), alpha = alpha)
        }
    }

    private fun badges(scope: DrawScope, index: Int, media: Media, marks: Marks, alpha: Float) = with(scope) {
        val edge = 5.dp.toPx()
        if (media.video) pill(durationText(media.duration), to.right - edge, to.bottom - edge, alpha)
        val members = listing.stackSizes[index]
        if (members > 1) pill("$members", to.right - edge, to.top + edge + 18.dp.toPx(), alpha)
        if (media.id in marks.favourites) heart(to.left + edge, to.bottom - edge - 18.dp.toPx(), alpha)
    }

    private fun DrawScope.heart(left: Float, top: Float, alpha: Float) {
        val side = 18.dp.toPx()
        drawCircle(colors.surface, side / 2, Offset(left + side / 2, top + side / 2), alpha = 0.88f * alpha)
        withTransform({
            translate(left + side * 0.2f, top + side * 0.2f)
            scale(side * 0.6f / 24, side * 0.6f / 24, Offset.Zero)
        }) { drawPath(loved, colors.accent, alpha) }
    }

    private fun DrawScope.pill(text: String, right: Float, bottom: Float, alpha: Float) {
        val label = badges.getOrPut(text) { measurer.measure(text, badge) }
        val size = Size(maxOf(label.size.width + 10.dp.toPx(), 20.dp.toPx()), 18.dp.toPx())
        val corner = Offset(right - size.width, bottom - size.height)
        drawRoundRect(colors.surface, corner, size, CornerRadius(size.height / 2), alpha = 0.88f * alpha)
        drawText(label, topLeft = corner + Offset((size.width - label.size.width) / 2, (size.height - label.size.height) / 2), alpha = alpha)
    }

    private fun mark(scope: DrawScope, selected: Boolean) = with(scope) {
        val radius = minOf(10.dp.toPx(), to.width() * 0.16f)
        val centre = Offset(to.left + radius * 1.5f, to.top + radius * 1.5f)
        drawCircle(if (selected) colors.accent else colors.surface.copy(alpha = 0.5f), radius, centre)
        drawCircle(colors.surface, radius, centre, style = Stroke(1.5.dp.toPx()))
        if (selected) {
            val corner = centre + Offset(-radius * 0.1f, radius * 0.38f)
            drawLine(colors.onAccent, centre + Offset(-radius * 0.45f, 0f), corner, 2.dp.toPx())
            drawLine(colors.onAccent, corner, centre + Offset(radius * 0.48f, -radius * 0.35f), 2.dp.toPx())
        }
    }

}
