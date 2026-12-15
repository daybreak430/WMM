package com.wmm.ledger.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.wmm.ledger.R

val PagePadding = 20.dp
val CardShape: RoundedCornerShape
    @Composable get() = RoundedCornerShape(if (LocalLedgerDark.current) 22.dp else 17.dp)
val FieldShape = RoundedCornerShape(14.dp)
private val ActionShape = RoundedCornerShape(17.dp)
private val SummaryShape = RoundedCornerShape(27.dp)

@Composable
internal fun LedgerScreenFrame(refined: Boolean, tab: Tab, showHeaderArtwork: Boolean, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        // 底栏切换时背景和内容同一帧更新，同一标签内的详情仍可过渡。
        key(tab) { LedgerBackdrop(refined, tab, showHeaderArtwork) }
        content()
    }
}

@Composable
private fun LedgerBackdrop(refined: Boolean, tab: Tab, showHeaderArtwork: Boolean) {
    val dark = LocalLedgerDark.current
    val animation = tween<Color>(PAGE_TRANSITION_MS)
    val top = animateColorAsState(when {
        refined && dark -> Color(0xFF1C3654)
        dark -> Color(0xFF1C304A)
        else -> MaterialTheme.colorScheme.background
    }, animation, label = "背景顶部")
    val middle = animateColorAsState(when {
        refined && dark -> Color(0xFF18273F)
        dark -> Color(0xFF162236)
        else -> MaterialTheme.colorScheme.background
    }, animation, label = "背景渐变")
    val base = animateColorAsState(when {
        refined && dark -> Color(0xFF111A29)
        else -> MaterialTheme.colorScheme.background
    }, animation, label = "背景底色")
    val glow = animateColorAsState(when {
        refined && dark -> Color(0xFF314860).copy(alpha = .50f)
        dark -> Color(0xFF7BABED).copy(alpha = .10f)
        else -> Color.Transparent
    }, animation, label = "背景亮部")
    val distance = animateDpAsState(if (refined) 280.dp else 330.dp, tween(PAGE_TRANSITION_MS), label = "背景渐变高度")
    val artwork = if (showHeaderArtwork) ImageBitmap.imageResource(
        when (tab) {
            Tab.LEDGER -> R.drawable.header_balance_artwork
            Tab.STATS -> R.drawable.header_stats_artwork
        },
    ) else null
    Canvas(Modifier.fillMaxSize()) {
        // 浅色稳定后直接绘制纯色，主题过渡时保留原有渐变动画。
        if (top.value == base.value && middle.value == base.value && glow.value.alpha == 0f) {
            drawRect(base.value)
        } else {
            drawRect(Brush.verticalGradient(0f to top.value, .52f to middle.value, 1f to base.value, endY = distance.value.toPx()))
            drawRect(Brush.radialGradient(
                colors = listOf(glow.value, Color.Transparent),
                center = Offset(size.width * .83f, 4.dp.toPx()),
                radius = 218.dp.toPx(),
            ))
        }
        if (artwork != null) drawPageHeaderArtwork(artwork, tab, dark)
    }
}

@Composable
fun BalancePanel(showHeaderArtwork: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalLedgerDark.current
    val refined = LocalLedgerRefinement.current
    val artwork = if (showHeaderArtwork) ImageBitmap.imageResource(R.drawable.header_balance_artwork) else null
    val shape = when {
        !dark -> RoundedCornerShape(21.dp)
        refined -> RoundedCornerShape(24.dp)
        else -> SummaryShape
    }
    Surface(
        modifier = Modifier.fillMaxWidth().cardDepth(shape, CardDepth.SUMMARY),
        shape = shape,
        color = if (dark) Color(0xFF1E2E45) else colors.surface,
        contentColor = colors.onSurface,
        shadowElevation = if (!dark) 0.dp else if (refined) 2.dp else 1.dp,
    ) {
        Box {
            if (dark) Canvas(Modifier.matchParentSize()) {
                val start = Color(if (refined) 0xFF233850 else 0xFF263C58)
                val end = Color(if (refined) 0xFF1B2B41 else 0xFF1A273B)
                val endPoint = Offset(size.width, size.height)
                drawRect(if (refined) Brush.linearGradient(.28f to start, 1f to end, end = endPoint)
                    else Brush.linearGradient(listOf(start, end), end = endPoint))
                drawRect(Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF709AD7).copy(alpha = .17f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * .89f, size.height * .14f),
                    radius = size.width * .48f,
                ))
            }
            if (artwork != null) Canvas(Modifier.matchParentSize()) { drawBalanceArtwork(artwork, dark) }
            Column(Modifier.padding(20.dp), content = content)
        }
    }
}

@Composable
fun GroupCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val refined = LocalLedgerRefinement.current
    val shape = if (refined) RoundedCornerShape(18.dp) else CardShape
    Surface(
        modifier = modifier.fillMaxWidth().cardDepth(shape),
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(content = content)
    }
}

@Composable
fun PrimaryAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    glyph: Glyph? = null, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val refined = LocalLedgerRefinement.current
    val dark = LocalLedgerDark.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Button(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier.heightIn(min = if (refined) 50.dp else 53.dp),
        enabled = enabled,
        shape = if (refined) FieldShape else ActionShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = ledgerColor(if (refined && pressed) Color(if (dark) 0xFF71A6F5 else 0xFF1956B8) else colors.primary),
            contentColor = colors.onPrimary,
            disabledContainerColor = colors.surfaceContainerHighest,
            disabledContentColor = colors.onSurfaceVariant,
        ),
    ) {
        Row(Modifier.ledgerPress(interaction), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (glyph != null) LucideIcon(glyph, if (enabled) colors.onPrimary else colors.onSurfaceVariant, size = 20)
            Text(text, modifier = Modifier.ledgerContentChange(text), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun <T> LedgerSegments(options: List<T>, selected: T, title: (T) -> String,
    onSelect: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val refined = LocalLedgerRefinement.current
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0).toFloat()
    val motionEnabled = LocalLedgerMotionEnabled.current
    val position = animateFloatAsState(selectedIndex, ledgerSpring(), label = "分段选择位置")
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = FieldShape,
        color = if (LocalLedgerDark.current) colors.surfaceContainerHigh else Color.White,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .55f)),
    ) {
        Row(
            Modifier.padding(3.dp).selectableGroup().drawBehind {
                if (options.isNotEmpty()) {
                    val gap = 3.dp.toPx()
                    val width = (size.width - gap * (options.size - 1)) / options.size
                    val index = if (motionEnabled) position.value else selectedIndex
                    val logical = index * (width + gap)
                    val left = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr) logical else size.width - width - logical
                    drawRoundRect(colors.primaryContainer, Offset(left, 0f), Size(width, size.height), CornerRadius(11.dp.toPx()))
                }
            },
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            for (option in options) {
                val active = selected == option
                val shape = RoundedCornerShape(11.dp)
                val interaction = remember(option) { MutableInteractionSource() }
                val tint = ledgerColor(if (active) colors.primary else colors.onSurfaceVariant)
                Box(
                    Modifier.weight(1f).heightIn(min = if (refined) 44.dp else 48.dp).clip(shape)
                        .selectable(
                            selected = active, interactionSource = interaction, indication = null,
                            role = Role.RadioButton, onClick = { onSelect(option) },
                        )
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(title(option), modifier = Modifier.ledgerPress(interaction), color = tint,
                        style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
