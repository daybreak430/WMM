package com.wmm.ledger.ui

import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal fun DrawScope.drawBalanceArtwork(artwork: ImageBitmap, dark: Boolean) {
    drawHeaderArtwork(
        artwork,
        maxWidth = minOf(size.width * .63f, 270.dp.toPx()),
        maxHeight = minOf(size.height, 126.dp.toPx()),
        top = -28.dp.roundToPx(),
        rightBleed = 3.dp.toPx(),
        alpha = if (dark) .16f else .28f,
    )
}

internal fun DrawScope.drawPageHeaderArtwork(artwork: ImageBitmap, tab: Tab, dark: Boolean) {
    val ledger = tab == Tab.LEDGER
    drawHeaderArtwork(
        artwork,
        maxWidth = minOf(size.width * if (ledger) .70f else .75f, 305.dp.toPx()),
        maxHeight = minOf(size.height, if (ledger) 168.dp.toPx() else 193.dp.toPx()),
        top = 0,
        rightBleed = 1.dp.toPx(),
        alpha = if (dark) .27f else .60f,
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
