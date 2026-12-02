package com.wmm.ledger.ui

import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private val BalanceArtworkHeight = 158.dp
private val StatsArtworkHeight = 88.dp

internal fun DrawScope.drawBalanceArtwork(artwork: ImageBitmap, dark: Boolean) {
    drawHeaderArtwork(
        artwork,
        maxWidth = minOf(size.width * .56f, 238.dp.toPx()),
        maxHeight = minOf(size.height, BalanceArtworkHeight.toPx()),
        top = 0,
        rightBleed = 12.dp.toPx(),
        alpha = if (dark) .53f else .72f,
    )
}

internal fun DrawScope.drawStatsArtwork(artwork: ImageBitmap, dark: Boolean, statusBarHeight: Dp) {
    drawHeaderArtwork(
        artwork,
        maxWidth = size.width * .46f,
        maxHeight = minOf(size.height, StatsArtworkHeight.toPx()),
        top = statusBarHeight.roundToPx(),
        rightBleed = 5.dp.toPx(),
        alpha = if (dark) .55f else .74f,
    )
}

private fun DrawScope.drawHeaderArtwork(
    artwork: ImageBitmap,
    maxWidth: Float,
    maxHeight: Float,
    top: Int,
    rightBleed: Float,
    alpha: Float,
) {
    // 保持原图比例，限制纹样所占宽度，给标题和金额保留可读空间。
    val scale = minOf(maxWidth / artwork.width, maxHeight / artwork.height)
    val width = (artwork.width * scale).roundToInt()
    val height = (artwork.height * scale).roundToInt()
    if (width < 1 || height < 1) return
    drawImage(
        image = artwork,
        dstOffset = IntOffset((size.width - width + rightBleed).roundToInt(), top),
        dstSize = IntSize(width, height),
        alpha = alpha,
        filterQuality = FilterQuality.Medium,
    )
}
