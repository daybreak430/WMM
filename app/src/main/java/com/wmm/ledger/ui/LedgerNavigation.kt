package com.wmm.ledger.ui

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal enum class Tab(val label: String, val icon: Glyph) {
    LEDGER("账本", Glyph.BOOK), STATS("统计", Glyph.CHART)
}

internal val NavigationBottomGap = 6.dp
internal val NavigationTopGap = 5.dp
private const val RECORD_DESCRIPTION = "记一笔"
private const val RECORD_ICON_SIZE = 19
private val RecordButtonWidth = 44.dp
private val RecordButtonHeight = 34.dp

@Composable
internal fun ledgerNavigationHeight(): Dp {
    val lineHeight = MaterialTheme.typography.labelMedium.lineHeight
    // 上下各留 5dp，标签的可点按高度至少为 48dp。
    return maxOf(58.dp, with(LocalDensity.current) { lineHeight.toDp() } + 38.dp)
}

@Composable
internal fun LedgerNavigation(
    selected: Tab,
    backdrop: Backdrop,
    height: Dp,
    modifier: Modifier = Modifier,
    onRecord: () -> Unit,
    onSelect: (Tab) -> Unit,
) {
    val dark = LocalLedgerDark.current
    val motionEnabled = LocalLedgerMotionEnabled.current
    val haptics = LocalHapticFeedback.current
    val activeInk = if (dark) Color(0xFFC9E6FF) else Color(0xFF1556C5)
    val idleInk = if (dark) Color(0xFFBDCEE4) else Color(0xFF273143)
    val interactions = remember { Tab.entries.associateWith { MutableInteractionSource() } }
    val ledgerPressed by interactions.getValue(Tab.LEDGER).collectIsPressedAsState()
    val statsPressed by interactions.getValue(Tab.STATS).collectIsPressedAsState()
    val currentTab by rememberUpdatedState(selected)
    val selectTab by rememberUpdatedState(onSelect)
    val scope = rememberCoroutineScope()
    var capsulePosition by remember { mutableStateOf<Float?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var dragSpeed by remember { mutableFloatStateOf(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val expansion by animateFloatAsState(
        if (motionEnabled && (dragging || ledgerPressed || statsPressed || capsulePosition != null)) 1f else 0f,
        ledgerSpring(),
        label = "玻璃触摸形变",
    )
    val stretch by animateFloatAsState(
        if (motionEnabled) dragSpeed else 0f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh),
        label = "玻璃拖动惯性",
    )
    val progress = { expansion.coerceIn(0f, 1f) }
    val glassEnabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val panelOffset by animateFloatAsState(
        if (motionEnabled && dragging) (capsulePosition ?: selected.ordinal.toFloat()) - selected.ordinal else 0f,
        ledgerSpring(), label = "底栏跟随",
    )

    fun settle(tab: Tab) {
        val start = capsulePosition ?: currentTab.ordinal.toFloat()
        dragging = false
        dragSpeed = 0f
        settleJob?.cancel()
        val end = tab.ordinal.toFloat()
        if (!motionEnabled) { capsulePosition = null; return }
        capsulePosition = start
        settleJob = scope.launch {
            animate(start, end, animationSpec = ledgerSpring()) { value, _ ->
                capsulePosition = value
            }
            capsulePosition = null
        }
    }

    BoxWithConstraints(
        modifier.widthIn(max = 224.dp).fillMaxWidth().height(height),
        contentAlignment = Alignment.CenterStart,
    ) {
        val gap = 5.dp
        val available = maxWidth - gap * 4
        val density = LocalDensity.current
        val width = (available - RecordButtonWidth) / 2
        val step = with(density) { (width + RecordButtonWidth + gap * 2).toPx().coerceAtLeast(1f) }
        val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
        val position = { capsulePosition ?: currentTab.ordinal.toFloat() }
        val panel = Modifier.matchParentSize().graphicsLayer {
            translationX = direction * panelOffset * 4.dp.toPx()
        }
        val capsule = Modifier.padding(horizontal = gap)
            .offset { IntOffset((position() * step).roundToInt(), 0) }
            .width(width).height(height - gap * 2)
        val sample = if (glassEnabled) rememberLayerBackdrop() else null
        Box(panel.navigationGlass(backdrop, dark, progress, position, direction))
        if (sample == null) {
            Box(capsule.background(selectionTint(dark), CircleShape))
        }

        // 中间预留给浮在上方的按钮。两侧等宽，拖动胶囊可以跨过按钮而不触发录入。
        Row(
            panel.padding(gap).selectableGroup().pointerInput(step, direction, motionEnabled) {
                val tracker = VelocityTracker()
                var translation = 0f
                try {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            settleJob?.cancel()
                            tracker.resetTracking()
                            translation = capsulePosition ?: currentTab.ordinal.toFloat()
                            dragging = true
                            capsulePosition = translation
                        },
                        onHorizontalDrag = { change, delta ->
                            val last = Tab.entries.lastIndex.toFloat()
                            // 超出两侧时压缩位移，胶囊只在底栏边缘轻微伸展。
                            translation = (translation + delta * direction / step).coerceIn(-.35f, last + .35f)
                            val within = translation.coerceIn(0f, last)
                            capsulePosition = within + (translation - within) * .12f
                            tracker.addPosition(change.uptimeMillis, change.position)
                            dragSpeed = (abs(tracker.calculateVelocity().x) / (step * 9f)).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            val target = Tab.entries[translation.roundToInt().coerceIn(0, Tab.entries.lastIndex)]
                            settle(target)
                            selectTab(target)
                        },
                        onDragCancel = { settle(currentTab) },
                    )
                } finally {
                    if (dragging) {
                        dragging = false
                        capsulePosition = null
                        dragSpeed = 0f
                    }
                }
            },
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            for (tab in Tab.entries) {
                if (tab == Tab.STATS) Spacer(Modifier.width(RecordButtonWidth))
                val active = tab == selected
                val tint = if (sample == null && active) activeInk else idleInk
                TabLabel(
                    tab, tint, Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                        .selectable(active, interactionSource = interactions.getValue(tab),
                            indication = null, role = Role.Tab) {
                            haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                            if (tab != currentTab) {
                                settle(tab)
                                onSelect(tab)
                            }
                        },
                )
            }
        }
        if (sample != null) {
            // 只录制强调色图文，不创建第二套点击区域或读屏节点。中间按钮始终在透镜上方。
            Row(
                panel.clearAndSetSemantics {}.alpha(0f).layerBackdrop(sample)
                    .navigationSample(backdrop, dark, progress).padding(gap),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                for (tab in Tab.entries) {
                    if (tab == Tab.STATS) Spacer(Modifier.width(RecordButtonWidth))
                    TabLabel(tab, activeInk, Modifier.weight(1f).fillMaxHeight().graphicsLayer {
                        scaleX = 1f + .14f * progress()
                        scaleY = scaleX
                    })
                }
            }
            Box(capsule.navigationLens(rememberCombinedBackdrop(backdrop, sample), progress) { stretch })
        }
        RecordNavigationButton(
            onRecord,
            Modifier.align(Alignment.Center).width(RecordButtonWidth).height(RecordButtonHeight),
        )
    }
}

@Composable
private fun TabLabel(tab: Tab, tint: Color, modifier: Modifier) {
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        LucideIcon(tab.icon, tint, size = 22)
        Text(tab.label, color = tint, style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun RecordNavigationButton(onRecord: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val gradient = if (LocalLedgerDark.current) {
        Brush.horizontalGradient(listOf(Color(0xFF81D8F5), Color(0xFF7892F7)))
    } else {
        Brush.horizontalGradient(listOf(Color(0xFF3985FF), Color(0xFF1856D7)))
    }
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.clip(CircleShape)
            .background(gradient)
            .semantics { contentDescription = RECORD_DESCRIPTION }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                onRecord()
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.ledgerPress(interaction)) {
            LucideIcon(Glyph.PLUS, colors.onPrimary, size = RECORD_ICON_SIZE)
        }
    }
}
