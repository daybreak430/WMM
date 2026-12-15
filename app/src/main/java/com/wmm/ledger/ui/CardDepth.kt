package com.wmm.ledger.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

internal enum class CardDepth(val ambient: Shadow, val contact: Shadow) {
    GROUP(
        Shadow(9.dp, Color(0x0D202836), offset = DpOffset(0.dp, 3.dp)),
        Shadow(2.dp, Color(0x09202836), offset = DpOffset(0.dp, 1.dp)),
    ),
    SUMMARY(
        Shadow(15.dp, Color(0x14202836), offset = DpOffset(0.dp, 6.dp)),
        Shadow(3.dp, Color(0x0A202836), offset = DpOffset(0.dp, 1.dp)),
    ),
    KEYPAD(
        Shadow(14.dp, Color(0x11202836), offset = DpOffset(0.dp, (-4).dp)),
        Shadow(2.dp, Color(0x08202836), offset = DpOffset(0.dp, (-1).dp)),
    ),
}

@Composable
internal fun Modifier.cardDepth(
    shape: Shape,
    depth: CardDepth = CardDepth.GROUP,
    first: Boolean = true,
    last: Boolean = true,
): Modifier {
    if (LocalLedgerDark.current) return this
    // 流水和图表按行延迟加载，裁掉相邻行间的阴影，避免内部出现灰缝。
    val boundary = if (first && last) this else drawWithContent {
        val margin = 24.dp.toPx()
        clipRect(-margin, if (first) -margin else 0f, size.width + margin,
            if (last) size.height + margin else size.height) {
            this@drawWithContent.drawContent()
        }
    }
    return boundary.dropShadow(shape, depth.ambient).dropShadow(shape, depth.contact)
}
