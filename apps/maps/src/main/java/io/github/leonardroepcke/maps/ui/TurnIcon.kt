package io.github.leonardroepcke.maps.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import io.github.leonardroepcke.maps.core.Turn
import io.github.leonardroepcke.maps.core.TurnKind
import kotlin.math.cos
import kotlin.math.sin

private fun Offset.towards(angle: Int, length: Float): Offset {
    val turn = Math.toRadians(angle.toDouble())
    return Offset(x + (sin(turn) * length).toFloat(), y - (cos(turn) * length).toFloat())
}

@Composable
fun TurnIcon(turn: Turn, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        when (turn.kind) {
            TurnKind.ARRIVE -> drawTarget(color)
            TurnKind.ROUNDABOUT -> drawRoundabout(color)
            TurnKind.TURN -> if (turn.angle in listOf(180, -180)) drawReturn(color, turn.angle > 0) else drawArrow(color, turn.angle)
            else -> drawArrow(color, 0)
        }
    }
}

private fun DrawScope.line() = Stroke(size.minDimension * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun DrawScope.drawHead(tip: Offset, angle: Int, color: Color) {
    val wing = size.minDimension * 0.22f
    val head = Path().apply {
        val left = tip.towards(angle + 140, wing)
        val right = tip.towards(angle - 140, wing)
        moveTo(left.x, left.y)
        lineTo(tip.x, tip.y)
        lineTo(right.x, right.y)
    }
    drawPath(head, color, style = line())
}

private fun DrawScope.drawArrow(color: Color, angle: Int) {
    val unit = size.minDimension
    val lean = if (angle == 0) 0f else -0.16f * (if (angle > 0) 1 else -1)
    val bend = Offset(unit * (0.5f + lean), unit * if (angle == 0) 0.5f else 0.46f)
    val tip = bend.towards(angle, unit * if (angle == 0) 0.38f else 0.42f)
    val path = Path().apply {
        moveTo(bend.x, unit * 0.9f)
        lineTo(bend.x, bend.y)
        lineTo(tip.x, tip.y)
    }
    drawPath(path, color, style = line())
    drawHead(tip, angle, color)
}

private fun DrawScope.drawReturn(color: Color, right: Boolean) {
    val unit = size.minDimension
    val start = if (right) 0.3f else 0.7f
    val end = 1 - start
    val path = Path().apply {
        moveTo(unit * start, unit * 0.9f)
        lineTo(unit * start, unit * 0.4f)
        cubicTo(unit * start, unit * 0.08f, unit * end, unit * 0.08f, unit * end, unit * 0.4f)
        lineTo(unit * end, unit * 0.68f)
    }
    drawPath(path, color, style = line())
    drawHead(Offset(unit * end, unit * 0.7f), 180, color)
}

private fun DrawScope.drawRoundabout(color: Color) {
    val unit = size.minDimension
    drawCircle(color, unit * 0.17f, Offset(unit * 0.5f, unit * 0.48f), style = line())
    drawLine(color, Offset(unit * 0.5f, unit * 0.65f), Offset(unit * 0.5f, unit * 0.92f), unit * 0.11f, StrokeCap.Round)
    val edge = Offset(unit * 0.5f, unit * 0.48f).towards(50, unit * 0.17f)
    val tip = edge.towards(50, unit * 0.26f)
    drawLine(color, edge, tip, unit * 0.11f, StrokeCap.Round)
    drawHead(tip, 50, color)
}

private fun DrawScope.drawTarget(color: Color) {
    drawCircle(color, size.minDimension * 0.34f, style = line())
    drawCircle(color, size.minDimension * 0.12f)
}
