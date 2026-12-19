package com.alexgu.alexfocus

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.TextStyle

/** Focus time for each day as bars, today in solid blue, with a letter for the weekday under each bar. */
@Composable
fun FocusBars(days: List<DayTotal>, today: LocalDate, modifier: Modifier = Modifier) {
    val blue = colors.blue
    val faint = colors.blue.copy(alpha = 0.32f)
    val grid = colors.separator
    val tallest = maxOf(days.maxOfOrNull { it.seconds } ?: 0, 60)
    Column(modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(100.dp)) {
            val slot = size.width / days.size
            val barWidth = minOf(22.dp.toPx(), slot * 0.64f)
            val baseline = size.height
            drawLine(grid, Offset(0f, baseline), Offset(size.width, baseline), strokeWidth = 1.dp.toPx())
            days.forEachIndexed { index, day ->
                val height = if (day.seconds == 0) 0f else maxOf(4.dp.toPx(), day.seconds.toFloat() / tallest * (baseline - 8.dp.toPx()))
                drawRoundRect(
                    color = if (day.day == today) blue else faint,
                    topLeft = Offset(index * slot + (slot - barWidth) / 2, baseline - height),
                    size = Size(barWidth, height),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            days.forEach { day ->
                Text(
                    day.day.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.current.platformLocale),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    fontSize = 12.sp,
                    fontWeight = if (day.day == today) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (day.day == today) colors.label else colors.secondary,
                )
            }
        }
    }
}

/** A line through the values, oldest first, ending in a dot. */
@Composable
fun LineChart(values: List<Int>, height: Dp, modifier: Modifier = Modifier, tint: Boolean = false) {
    val blue = colors.blue
    val card = colors.card
    Canvas(modifier.fillMaxWidth().height(height)) {
        if (values.isEmpty()) return@Canvas
        val pad = 8.dp.toPx()
        val low = values.min()
        val span = (values.max() - low).coerceAtLeast(1)
        val points = values.mapIndexed { index, value ->
            Offset(
                if (values.size == 1) size.width / 2 else pad + index * (size.width - 2 * pad) / (values.size - 1),
                size.height - pad - (value - low).toFloat() / span * (size.height - 2 * pad),
            )
        }
        if (points.size > 1) {
            val line = Path().apply {
                moveTo(points.first().x, points.first().y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
            }
            if (tint) {
                val area = Path().apply {
                    addPath(line)
                    lineTo(points.last().x, size.height)
                    lineTo(points.first().x, size.height)
                    close()
                }
                drawPath(area, blue.copy(alpha = 0.12f))
            }
            drawPath(line, blue, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        drawCircle(card, radius = 7.dp.toPx(), center = points.last())
        drawCircle(blue, radius = 5.dp.toPx(), center = points.last())
    }
}
