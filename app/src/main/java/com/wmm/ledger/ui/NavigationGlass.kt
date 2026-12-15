package com.wmm.ledger.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow

// 参考 Kyant0/AndroidLiquidGlass 的 LiquidBottomTabs，适配双标签、中间记账按钮和冰蓝主题。
internal fun selectionTint(dark: Boolean) =
    if (dark) Color(0xFF344B67) else Color(0xFFE6F0FF)

internal fun Modifier.navigationGlass(
    backdrop: Backdrop,
    dark: Boolean,
    progress: () -> Float,
    position: () -> Float,
    direction: Float,
    segments: Int? = null,
): Modifier {
    val tint = if (dark) Color(0xFF243D5D) else Color.White
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        return shadow(5.dp, CircleShape)
            .background(tint.copy(alpha = if (dark) .83f else .94f), CircleShape)
            .border(1.dp, Color.White.copy(alpha = .5f), CircleShape)
    }
    return drawBackdrop(
        backdrop = backdrop,
        shape = { CircleShape },
        effects = {
            vibrancy()
            blur(8.dp.toPx())
            lens(24.dp.toPx(), 24.dp.toPx())
        },
        layerBlock = {
            scaleX = 1f + 12.dp.toPx() / size.width.coerceAtLeast(1f) * progress()
            scaleY = scaleX
        },
        highlight = { Highlight(width = .65.dp, alpha = .72f + .28f * progress()) },
        shadow = {
            if (segments == null) Shadow(radius = 9.dp, offset = DpOffset(0.dp, 3.dp), color = Color(0x29202836))
            else Shadow(radius = 5.dp, offset = DpOffset(0.dp, 2.dp), color = Color(0x18202836))
        },
        onDrawSurface = {
            val amount = progress()
            // 静止时压低流水文字透印，按住后让透镜边缘和跟随光斑显现。
            drawRect(tint.copy(alpha = if (dark) .34f else .74f - .34f * amount))
            if (amount > 0f) {
                val delta = if (segments == null) {
                    (position() - .5f) * (size.width / 2 + 22.dp.toPx())
                } else {
                    ((position() + .5f) / segments - .5f) * (size.width - 6.dp.toPx())
                }
                val center = size.width / 2 + direction * delta
                drawRect(Brush.radialGradient(
                    listOf(Color.White.copy(alpha = .24f * amount), Color.Transparent),
                    Offset(center, size.height / 2), size.height * 1.5f,
                ))
            }
        },
    )
}

internal fun Modifier.navigationSample(backdrop: Backdrop, dark: Boolean, progress: () -> Float) =
    drawBackdrop(
        backdrop = backdrop,
        shape = { CircleShape },
        effects = {
            vibrancy()
            blur(8.dp.toPx())
            val radius = 24.dp.toPx() * progress()
            lens(radius, radius)
        },
        shadow = null,
        highlight = { Highlight(alpha = progress()) },
        onDrawSurface = {
            drawRect(selectionTint(dark).copy(alpha = if (dark) .68f - .32f * progress() else .9f - .5f * progress()))
        },
    )

internal fun Modifier.navigationLens(backdrop: Backdrop, progress: () -> Float, speed: () -> Float) =
    drawBackdrop(
        backdrop = backdrop,
        shape = { CircleShape },
        effects = {
            lens(6.dp.toPx() * progress(), 6.dp.toPx() * progress(), chromaticAberration = true)
        },
        highlight = { Highlight(alpha = progress()) },
        shadow = { Shadow(alpha = progress()) },
        innerShadow = { InnerShadow(radius = 8.dp * progress(), alpha = progress()) },
        layerBlock = {
            // 透镜可以越过外壳，但不扩大触摸区域，避免抢占记账按钮。
            val width = size.width.coerceAtLeast(1f)
            scaleX = 1f + minOf(.22f, 18.dp.toPx() / width) * progress() +
                minOf(.12f, 10.dp.toPx() / width) * speed()
            scaleY = 1f + .32f * progress() - .06f * speed()
        },
    )
