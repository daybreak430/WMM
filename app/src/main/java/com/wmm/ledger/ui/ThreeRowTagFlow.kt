package com.wmm.ledger.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp

@Composable
internal fun ThreeRowTagFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val children = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val gap = 8.dp.roundToPx()
        val rowWidths = IntArray(3)
        // 不为尚无标签的行预留高度，满三行后仍按原顺序横向滚动。
        val rowHeights = IntArray(3)
        val positions = children.mapIndexed { index, child ->
            // 沿用先上后下的排序顺序，但每排独立累积宽度，不再按列中最长标签对齐。
            val row = index % 3
            val left = rowWidths[row]
            rowWidths[row] += child.width + gap
            rowHeights[row] = maxOf(rowHeights[row], child.height)
            left
        }
        val width = constraints.constrainWidth((rowWidths.max() - gap).coerceAtLeast(0))
        val height = constraints.constrainHeight(rowHeights.sum())
        layout(width, height) {
            children.forEachIndexed { index, child ->
                val row = index % 3
                val top = (0 until row).sumOf { rowHeights[it] }
                child.placeRelative(positions[index], top + (rowHeights[row] - child.height) / 2)
            }
        }
    }
}
