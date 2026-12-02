package com.wmm.ledger.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp

internal fun DrawScope.drawLedgerContours(dark: Boolean, onBalanceCard: Boolean = false) {
    val right = size.width
    // 从右侧定位并限制宽度，横屏时纹样也不会铺过金额或工具栏左侧。
    val width = minOf(right * if (onBalanceCard) .52f else .68f, 330.dp.toPx())
    val height = minOf(size.height, if (onBalanceCard) 100.dp.toPx() else 155.dp.toPx())
    val left = right - width
    val ink = headerInk(dark)
    val alpha = if (onBalanceCard) .11f else .29f
    val brush = Brush.linearGradient(
        0f to Color.Transparent,
        .42f to ink.copy(alpha = alpha * .42f),
        1f to ink.copy(alpha = alpha),
        start = Offset(left, height),
        end = Offset(right, 0f),
    )
    val stroke = Stroke(width = .8.dp.toPx())
    clipRect(left = left, bottom = height) {
        repeat(8) { index ->
            val shift = index * (height * .064f)
            val contour = Path().apply {
                moveTo(left, height * .81f + shift)
                cubicTo(
                    left + width * .36f, height * .76f + shift,
                    left + width * .56f, height * .10f + shift,
                    right + width * .05f, -height * .20f + shift,
                )
            }
            drawPath(contour, brush, style = stroke)
        }
    }
}

internal fun DrawScope.drawStatsHeaderPattern(dark: Boolean) {
    val right = size.width
    val extent = minOf(right * .48f, 198.dp.toPx())
    val height = minOf(size.height, 116.dp.toPx())
    val center = Offset(right - extent * .07f, -height * .15f)
    val ink = headerInk(dark)
    val brush = Brush.linearGradient(
        0f to Color.Transparent,
        .5f to ink.copy(alpha = .17f),
        1f to ink.copy(alpha = .30f),
        start = Offset(right - extent, height),
        end = Offset(right, 0f),
    )
    val stroke = Stroke(width = .8.dp.toPx())
    clipRect(left = right - extent, bottom = height) {
        repeat(8) { index ->
            val radius = extent * (.40f + index * .029f)
            val verticalRadius = radius * .77f
            drawArc(
                brush = brush,
                startAngle = 10f,
                sweepAngle = 202f,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - verticalRadius),
                size = Size(radius * 2, verticalRadius * 2),
                style = stroke,
            )
        }
        // 点阵放在圆弧内侧，靠左逐步淡出，避免与日期和周期选项混淆。
        val spacing = 6.dp.toPx()
        repeat(3) { row ->
            repeat(5) { column ->
                drawCircle(
                    color = ink.copy(alpha = .12f + column * .035f),
                    radius = .8.dp.toPx(),
                    center = Offset(right - 42.dp.toPx() + column * spacing, height * .44f + row * spacing),
                )
            }
        }
    }
}

private fun headerInk(dark: Boolean) = if (dark) Color(0xFF91C1FF) else Color(0xFF4B80BE)
