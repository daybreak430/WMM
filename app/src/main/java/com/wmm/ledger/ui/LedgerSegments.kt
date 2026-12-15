package com.wmm.ledger.ui

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun <T> LedgerSegments(
    options: List<T>, selected: T, title: (T) -> String, onSelect: (T) -> Unit,
) {
    if (options.isEmpty()) return
    val count = options.size
    val index = options.indexOf(selected)
    val dark = LocalLedgerDark.current
    val motion = LocalLedgerMotionEnabled.current
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val select by rememberUpdatedState(onSelect)
    var drag by remember(options) { mutableStateOf<Float?>(null) }
    val target = drag ?: index.coerceAtLeast(0).toFloat()
    val slide = animateFloatAsState(target, if (drag != null || !motion) snap() else ledgerSpring(), label = "分段吸附")
    val position = { drag ?: if (motion) slide.value else target }
    val lift = animateFloatAsState(
        if (motion && (pressed || drag != null || abs(slide.value - target) > .02f)) 1f else 0f,
        ledgerSpring(), label = "分段浮起",
    )
    val progress = { lift.value.coerceIn(0f, 1f) }
    // 分段栏可能位于弹窗、卡片或底栏自身的采样范围中，只采集本地内容，避免循环采样。
    val surface = MaterialTheme.colorScheme.surface
    val base = rememberCanvasBackdrop { drawRect(surface) }
    val sample = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) rememberLayerBackdrop() else null
    val labels = options.map(title)
    val active = if (dark) Color(0xFFC9E6FF) else Color(0xFF1556C5)
    val idle = if (dark) Color(0xFFBDCEE4) else Color(0xFF273143)
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.matchParentSize().navigationGlass(base, dark, progress, position, direction, count))
        var trackWidth by remember { mutableStateOf(0) }
        val track = Modifier.matchParentSize().padding(3.dp).onSizeChanged { trackWidth = it.width }
        val lens = Modifier.fillMaxWidth(1f / count).fillMaxHeight()
            .offset { IntOffset((position() * trackWidth / count).roundToInt(), 0) }
        if (sample == null && index >= 0) {
            Box(track) { Box(lens.background(selectionTint(dark), CircleShape)) }
        }
        SegmentLabels(
            labels, idle, Modifier.fillMaxWidth().padding(3.dp).selectableGroup()
                .pointerInput(options, index, direction) {
                    // 只在横向手势胜出后接管，松手才切换，避免经过中间选项时重置表单。
                    val step = size.width.toFloat() / count
                    try {
                        detectHorizontalDragGestures(
                            onDragStart = { drag = position() },
                            onHorizontalDrag = { _, delta ->
                                drag = (position() + direction * delta / step).coerceIn(0f, count - 1f)
                            },
                            onDragEnd = {
                                val next = position().roundToInt()
                                drag = null
                                if (next != index) select(options[next])
                            },
                            onDragCancel = { drag = null },
                        )
                    } finally {
                        drag = null
                    }
                },
            selectedIndex = index, selectedColor = if (sample == null) active else idle,
            interaction = interaction, onClick = { onSelect(options[it]) },
        )
        // 待核对流水允许尚未选择收支方向，此时不画默认选中项。
        if (sample != null && (index >= 0 || drag != null)) {
            SegmentLabels(
                labels, active,
                Modifier.matchParentSize().clearAndSetSemantics {}.alpha(0f).layerBackdrop(sample)
                    .navigationSample(base, dark, progress).padding(3.dp),
                progress = progress,
            )
            Box(track) {
                Box(lens.navigationLens(rememberCombinedBackdrop(base, sample), progress) { 0f })
            }
        }
    }
}

@Composable
private fun SegmentLabels(
    labels: List<String>, color: Color, modifier: Modifier,
    selectedIndex: Int = -1, selectedColor: Color = color,
    interaction: MutableInteractionSource? = null, onClick: ((Int) -> Unit)? = null,
    progress: () -> Float = { 0f },
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val action = if (onClick == null) Modifier else Modifier.selectable(
                selected, interactionSource = interaction, indication = null,
                role = Role.RadioButton, onClick = { onClick(index) },
            )
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape).then(action)
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (selected) selectedColor else color,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.graphicsLayer {
                        scaleX = 1f + .1f * progress()
                        scaleY = scaleX
                    })
            }
        }
    }
}
