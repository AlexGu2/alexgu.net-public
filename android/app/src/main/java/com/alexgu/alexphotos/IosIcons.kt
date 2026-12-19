package com.alexgu.alexphotos

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * Small line icons drawn by hand, in the style of Apple's symbols: thin, rounded, one colour. Each is drawn on a
 * 24 x 24 grid that is scaled to the size asked for.
 */

private fun DrawScope.grid(units: Float) = size.minDimension / 24f * units

private fun DrawScope.line(color: Color, width: Float = 1.7f) = Stroke(width = grid(width), cap = StrokeCap.Round, join = StrokeJoin.Round)

/** An eye, crossed out when [slashed]: for showing and hiding a password. */
@Composable
fun EyeIcon(color: Color, slashed: Boolean, size: Dp = 26.dp) {
    Canvas(Modifier.size(size)) {
        val unit = grid(1f)
        val outline = Path().apply {
            moveTo(unit * 2.5f, unit * 12f)
            quadraticTo(unit * 12f, unit * 3f, unit * 21.5f, unit * 12f)
            quadraticTo(unit * 12f, unit * 21f, unit * 2.5f, unit * 12f)
            close()
        }
        drawPath(outline, color, style = line(color))
        drawCircle(color, radius = unit * 3f, center = Offset(unit * 12f, unit * 12f), style = line(color))
        if (slashed) drawLine(color, Offset(unit * 4f, unit * 20f), Offset(unit * 20f, unit * 4f), grid(1.7f), StrokeCap.Round)
    }
}

/** A cog: settings. */
@Composable
fun GearIcon(color: Color, size: Dp = 26.dp) {
    Canvas(Modifier.size(size)) {
        val unit = grid(1f)
        val center = Offset(unit * 12f, unit * 12f)
        // The cog's outline: eight flat-topped teeth, each wider at its root than at its tip.
        val outline = Path()
        for (tooth in 0 until GEAR_TEETH) {
            val middle = tooth * 2 * PI.toFloat() / GEAR_TEETH
            val corners = listOf(
                GEAR_ROOT_RADIUS to middle - GEAR_ROOT_HALF_WIDTH,
                GEAR_TIP_RADIUS to middle - GEAR_TIP_HALF_WIDTH,
                GEAR_TIP_RADIUS to middle + GEAR_TIP_HALF_WIDTH,
                GEAR_ROOT_RADIUS to middle + GEAR_ROOT_HALF_WIDTH,
            )
            for ((index, corner) in corners.withIndex()) {
                val point = Offset(center.x + unit * corner.first * cos(corner.second), center.y + unit * corner.first * sin(corner.second))
                if (tooth == 0 && index == 0) outline.moveTo(point.x, point.y) else outline.lineTo(point.x, point.y)
            }
        }
        outline.close()
        drawPath(outline, color, style = line(color))
        drawCircle(color, radius = unit * 3.2f, center = center, style = line(color))
    }
}

private const val GEAR_TEETH = 8
private const val GEAR_ROOT_RADIUS = 7.4f
private const val GEAR_TIP_RADIUS = 10.2f
private const val GEAR_ROOT_HALF_WIDTH = 0.30f
private const val GEAR_TIP_HALF_WIDTH = 0.19f

private fun DrawScope.drawCloud(color: Color, style: Stroke) {
    val unit = grid(1f)
    val path = Path().apply {
        moveTo(unit * 7f, unit * 18f)
        cubicTo(unit * 3.5f, unit * 18f, unit * 2f, unit * 15.5f, unit * 2.6f, unit * 13.4f)
        cubicTo(unit * 3.2f, unit * 11.4f, unit * 4.8f, unit * 10.6f, unit * 6.2f, unit * 10.8f)
        cubicTo(unit * 6.6f, unit * 7.6f, unit * 9.4f, unit * 5.6f, unit * 12.2f, unit * 6.2f)
        cubicTo(unit * 14.6f, unit * 6.7f, unit * 15.8f, unit * 8.4f, unit * 16.2f, unit * 10f)
        cubicTo(unit * 19.4f, unit * 9.8f, unit * 21.4f, unit * 12.2f, unit * 21f, unit * 14.6f)
        cubicTo(unit * 20.7f, unit * 16.6f, unit * 19.2f, unit * 18f, unit * 17f, unit * 18f)
        close()
    }
    drawPath(path, color, style = style)
}

/** A cloud with an arrow pointing up into it: "back up". */
@Composable
fun CloudUploadIcon(color: Color, size: Dp = 26.dp) {
    Canvas(Modifier.size(size)) {
        drawCloud(color, line(color))
        val unit = grid(1f)
        drawLine(color, Offset(unit * 12f, unit * 17.5f), Offset(unit * 12f, unit * 11f), grid(1.7f), StrokeCap.Round)
        val arrow = Path().apply {
            moveTo(unit * 9.4f, unit * 13.4f)
            lineTo(unit * 12f, unit * 10.8f)
            lineTo(unit * 14.6f, unit * 13.4f)
        }
        drawPath(arrow, color, style = line(color))
    }
}

/** A tiny cloud with a tick, shown on pictures that are backed up. */
@Composable
fun CloudCheckBadge(color: Color, size: Dp = 16.dp) {
    Canvas(Modifier.size(size)) {
        drawCloud(color, line(color, 2.2f))
        val unit = grid(1f)
        val tick = Path().apply {
            moveTo(unit * 8.6f, unit * 13.2f)
            lineTo(unit * 11f, unit * 15.4f)
            lineTo(unit * 15.2f, unit * 11f)
        }
        drawPath(tick, color, style = line(color, 2.2f))
    }
}

/** Android's share symbol: three dots joined by two lines. */
@Composable
fun ShareIcon(color: Color, size: Dp = 26.dp) {
    Canvas(Modifier.size(size)) {
        val unit = grid(1f)
        val top = Offset(unit * 18f, unit * 5f)
        val middle = Offset(unit * 6f, unit * 12f)
        val bottom = Offset(unit * 18f, unit * 19f)
        drawLine(color, Offset(unit * 8.2f, unit * 10.8f), Offset(unit * 15.8f, unit * 6.2f), grid(1.7f), StrokeCap.Round)
        drawLine(color, Offset(unit * 8.2f, unit * 13.2f), Offset(unit * 15.8f, unit * 17.8f), grid(1.7f), StrokeCap.Round)
        for (dot in listOf(top, middle, bottom)) drawCircle(color, radius = unit * 3.2f, center = dot)
    }
}

@Composable
fun HeartIcon(color: Color, filled: Boolean, size: Dp = 26.dp) {
    Canvas(Modifier.size(size)) {
        val unit = grid(1f)
        val path = Path().apply {
            moveTo(unit * 12f, unit * 20f)
            cubicTo(unit * 5f, unit * 15.2f, unit * 2.6f, unit * 11.6f, unit * 3.2f, unit * 8.6f)
            cubicTo(unit * 3.8f, unit * 5.4f, unit * 8.2f, unit * 4.2f, unit * 12f, unit * 8f)
            cubicTo(unit * 15.8f, unit * 4.2f, unit * 20.2f, unit * 5.4f, unit * 20.8f, unit * 8.6f)
            cubicTo(unit * 21.4f, unit * 11.6f, unit * 19f, unit * 15.2f, unit * 12f, unit * 20f)
            close()
        }
        if (filled) drawPath(path, color, style = Fill) else drawPath(path, color, style = line(color))
    }
}

@Composable
fun InfoIcon(color: Color, size: Dp = 26.dp) {
    Canvas(Modifier.size(size)) {
        val unit = grid(1f)
        drawCircle(color, radius = unit * 9f, center = Offset(unit * 12f, unit * 12f), style = line(color))
        drawLine(color, Offset(unit * 12f, unit * 11f), Offset(unit * 12f, unit * 16.4f), grid(1.9f), StrokeCap.Round)
        drawCircle(color, radius = unit * 1.1f, center = Offset(unit * 12f, unit * 7.8f))
    }
}

@Composable
fun ChevronLeftIcon(color: Color, size: Dp = 26.dp) {
    Canvas(Modifier.size(size)) {
        val unit = grid(1f)
        val path = Path().apply {
            moveTo(unit * 15f, unit * 4.5f)
            lineTo(unit * 7.5f, unit * 12f)
            lineTo(unit * 15f, unit * 19.5f)
        }
        drawPath(path, color, style = line(color, 2.4f))
    }
}

/** The round selection marker: an empty ring, or a filled disc with a tick when selected. */
@Composable
fun SelectionCircle(selected: Boolean, blue: Color, size: Dp = 24.dp) {
    Canvas(Modifier.size(size)) {
        val unit = grid(1f)
        val center = Offset(unit * 12f, unit * 12f)
        if (selected) {
            drawCircle(Color.White, radius = unit * 11.4f, center = center)
            drawCircle(blue, radius = unit * 9.6f, center = center)
            val tick = Path().apply {
                moveTo(unit * 7.6f, unit * 12.4f)
                lineTo(unit * 10.7f, unit * 15.4f)
                lineTo(unit * 16.6f, unit * 9.2f)
            }
            drawPath(tick, Color.White, style = line(Color.White, 2.2f))
        } else {
            drawCircle(Color(0x33000000), radius = unit * 10f, center = center)
            drawCircle(Color.White, radius = unit * 10f, center = center, style = Stroke(width = grid(1.8f)))
        }
    }
}

@Composable
fun CropIcon(color: Color, size: Dp = 26.dp) {
    Canvas(Modifier.size(size)) {
        val unit = grid(1f)
        val first = Path().apply {
            moveTo(unit * 7f, unit * 2f)
            lineTo(unit * 7f, unit * 17f)
            lineTo(unit * 22f, unit * 17f)
        }
        val second = Path().apply {
            moveTo(unit * 2f, unit * 7f)
            lineTo(unit * 17f, unit * 7f)
            lineTo(unit * 17f, unit * 22f)
        }
        drawPath(first, color, style = line(color, 2f))
        drawPath(second, color, style = line(color, 2f))
    }
}

/** Three sliders, for the Adjust tool. */
@Composable
fun AdjustIcon(color: Color, size: Dp = 26.dp) {
    Canvas(Modifier.size(size)) {
        val unit = grid(1f)
        for ((row, knob) in listOf(6f to 8f, 12f to 16f, 18f to 11f)) {
            drawLine(color, Offset(unit * 3f, unit * row), Offset(unit * 21f, unit * row), grid(1.6f), StrokeCap.Round)
            drawCircle(color, radius = unit * 2.4f, center = Offset(unit * knob, unit * row))
        }
    }
}

/** Three overlapping rings, for the Filters tool. */
@Composable
fun FiltersIcon(color: Color, size: Dp = 26.dp) {
    Canvas(Modifier.size(size)) {
        val unit = grid(1f)
        for (center in listOf(Offset(unit * 9f, unit * 9f), Offset(unit * 15f, unit * 9f), Offset(unit * 12f, unit * 14.5f))) {
            drawCircle(color, radius = unit * 5.5f, center = center, style = line(color, 1.6f))
        }
    }
}

@Composable
fun MarkupIcon(color: Color, size: Dp = 26.dp) {
    Canvas(Modifier.size(size)) {
        val unit = grid(1f)
        val pencil = Path().apply {
            moveTo(unit * 3f, unit * 21f)
            lineTo(unit * 4.5f, unit * 15.5f)
            lineTo(unit * 16f, unit * 4f)
            lineTo(unit * 20f, unit * 8f)
            lineTo(unit * 8.5f, unit * 19.5f)
            close()
        }
        drawPath(pencil, color, style = line(color, 1.6f))
        drawLine(color, Offset(unit * 13.5f, unit * 6.5f), Offset(unit * 17.5f, unit * 10.5f), grid(1.6f), StrokeCap.Round)
    }
}

@Composable
fun RotateIcon(color: Color, size: Dp = 26.dp) {
    Canvas(Modifier.size(size)) {
        val unit = grid(1f)
        drawArc(
            color = color,
            startAngle = -80f,
            sweepAngle = 280f,
            useCenter = false,
            topLeft = Offset(unit * 4f, unit * 5f),
            size = Size(unit * 16f, unit * 16f),
            style = line(color, 1.8f),
        )
        val arrow = Path().apply {
            moveTo(unit * 11f, unit * 1.8f)
            lineTo(unit * 14.6f, unit * 5.2f)
            lineTo(unit * 10.6f, unit * 7.4f)
        }
        drawPath(arrow, color, style = line(color, 1.8f))
    }
}

@Composable
fun FlipIcon(color: Color, size: Dp = 26.dp) {
    Canvas(Modifier.size(size)) {
        val unit = grid(1f)
        for (top in listOf(2f, 8.5f, 15f)) {
            drawLine(color, Offset(unit * 12f, unit * top), Offset(unit * 12f, unit * (top + 3.5f)), grid(1.6f), StrokeCap.Round)
        }
        val left = Path().apply {
            moveTo(unit * 9f, unit * 5f)
            lineTo(unit * 3f, unit * 19f)
            lineTo(unit * 9f, unit * 19f)
            close()
        }
        val right = Path().apply {
            moveTo(unit * 15f, unit * 5f)
            lineTo(unit * 21f, unit * 19f)
            lineTo(unit * 15f, unit * 19f)
            close()
        }
        drawPath(left, color, style = line(color, 1.6f))
        drawPath(right, color, style = line(color, 1.6f))
    }
}

@Composable
fun UndoIcon(color: Color, size: Dp = 26.dp) {
    Canvas(Modifier.size(size)) {
        val unit = grid(1f)
        val arrowHead = Path().apply {
            moveTo(unit * 8.5f, unit * 6.5f)
            lineTo(unit * 4f, unit * 11f)
            lineTo(unit * 8.5f, unit * 15.5f)
        }
        val tail = Path().apply {
            moveTo(unit * 4.5f, unit * 11f)
            lineTo(unit * 14f, unit * 11f)
            cubicTo(unit * 18.5f, unit * 11f, unit * 20.5f, unit * 13.5f, unit * 20.5f, unit * 16.5f)
            cubicTo(unit * 20.5f, unit * 19.5f, unit * 18.5f, unit * 21f, unit * 15f, unit * 21f)
        }
        drawPath(arrowHead, color, style = line(color, 1.8f))
        drawPath(tail, color, style = line(color, 1.8f))
    }
}
