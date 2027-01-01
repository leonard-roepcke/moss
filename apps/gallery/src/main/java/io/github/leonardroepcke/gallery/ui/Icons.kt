package io.github.leonardroepcke.gallery.ui

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.moss.ui.Moss

private fun icon(path: String, filled: Boolean = false): ImageVector {
    val ink = SolidColor(Color.Black)
    return ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).addPath(
        PathParser().parsePathString(path).toNodes(),
        fill = if (filled) ink else null,
        stroke = ink,
        strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ).build()
}

const val HEART = "M12,20 C7,16.5 3.5,13 3.5,9 A4.3,4.3 0 0 1 12,7.5 A4.3,4.3 0 0 1 20.5,9 C20.5,13 17,16.5 12,20 Z"

object Icons {
    val back = icon("M20,12 H4 M10,6 L4,12 L10,18")
    val close = icon("M6,6 L18,18 M18,6 L6,18")
    val search = icon("M4,10.5 A6.5,6.5 0 1 0 17,10.5 A6.5,6.5 0 1 0 4,10.5 M15.5,15.5 L20,20")
    val more = icon("M12,5 V5.01 M12,12 V12.01 M12,19 V19.01")
    val share = icon("M12,15 V3.5 M8,7 L12,3.5 L16,7 M6,11 H5 V20 H19 V11 H18")
    val heart = icon(HEART)
    val heartFull = icon(HEART, filled = true)
    val album = icon("M4,7 H20 V20 H4 Z M7,3.5 H17 M12,10.5 V16.5 M9,13.5 H15")
    val remove = icon("M4,7 H20 V20 H4 Z M7,3.5 H17 M9,13.5 H15")
    val group = icon("M4,9 H15 V20 H4 Z M9,9 V4 H20 V15 H15")
    val hide = icon("M4,4 L20,20 M9.5,6.3 A9,9 0 0 1 21,12 A12,12 0 0 1 18.3,15.3 M6,8 A12,12 0 0 0 3,12 A9.5,9.5 0 0 0 15,17.3")
    val show = icon("M3,12 A9.8,9.8 0 0 1 21,12 A9.8,9.8 0 0 1 3,12 Z M9.5,12 A2.5,2.5 0 1 0 14.5,12 A2.5,2.5 0 1 0 9.5,12")
    val trash = icon("M4,6.5 H20 M9,6.5 V4 H15 V6.5 M6,6.5 L7,20 H17 L18,6.5 M10,10.5 V16 M14,10.5 V16")
    val restore = icon("M4,5 V10 H9 M4.5,10 A8,8 0 1 1 4,13.5")
    val play = icon("M8,5 L18.5,12 L8,19 Z", filled = true)
    val pause = icon("M8.5,5.5 V18.5 M15.5,5.5 V18.5")
    val plus = icon("M12,5 V19 M5,12 H19")
}

@Composable
fun IconAction(image: ImageVector, title: Int, tag: String, modifier: Modifier = Modifier, tint: Color = Moss.colors.ink, onClick: () -> Unit) {
    IconButton(onClick, modifier.testTag(tag)) { Icon(image, stringResource(title), tint = tint) }
}
