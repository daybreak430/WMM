package com.wmm.ledger.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.wmm.ledger.data.Cashflow
import com.wmm.ledger.data.CashflowPoint
import com.wmm.ledger.data.Period
import com.wmm.ledger.data.currency
import java.time.LocalDate

@Composable
internal fun PeriodCashflowBoard(period: Period, current: Boolean, cashflow: Cashflow) {
    val colors = MaterialTheme.colorScheme
    val title = when (period) {
        Period.WEEK -> if (current) "本周收支看板" else "周度收支看板"
        Period.YEAR -> if (current) "本年收支看板" else "年度收支看板"
        else -> if (current) "本月收支看板" else "月度收支看板"
    }
    GroupCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SectionTitle(title)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                CashflowMetric("收入", cashflow.income, Modifier.weight(1f), colors.primary)
                VerticalDivider(Modifier.height(32.dp), color = colors.outlineVariant)
                CashflowMetric("支出", cashflow.expense, Modifier.weight(1f))
                VerticalDivider(Modifier.height(32.dp), color = colors.outlineVariant)
                CashflowMetric("结余", cashflow.income - cashflow.expense, Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun CashflowTrend(points: List<CashflowPoint>, anchor: LocalDate, today: LocalDate, yearly: Boolean) {
    val focus = if (yearly) anchor.withDayOfMonth(1) else anchor
    fun label(date: LocalDate) = if (yearly) "${date.monthValue}月" else date.shortDate()
    val colors = MaterialTheme.colorScheme
    val expenseColor = if (LocalLedgerDark.current) Color(0xFFA7B9D2) else Color(0xFF637895)
    val peak = points.maxOf { maxOf(it.amount.income, it.amount.expense) }
    var selected by rememberSaveable(yearly, focus.toString()) { mutableStateOf(focus.toString()) }
    val selectedPoint = points.firstOrNull { it.date.toString() == selected } ?: points.first()
    GroupCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle(if (yearly) "月度收支趋势" else "周内收支趋势")
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                TrendLegend("收入", colors.primary)
                TrendLegend("支出", expenseColor)
                Text(if (peak > 0) currency(peak) else "¥0", Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, textAlign = TextAlign.End)
            }
            Row(Modifier.fillMaxWidth().selectableGroup().drawBehind {
                // 共同的金额刻度和零基线让两组柱可以直接比较。
                val plotHeight = 108.dp.toPx()
                for (fraction in listOf(0f, .5f, 1f)) {
                    val y = (plotHeight * fraction).coerceIn(.5f, plotHeight - .5f)
                    drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                }
            }) {
                points.forEach { item ->
                    val active = selectedPoint.date == item.date
                    val future = item.date > today
                    val date = if (yearly) item.date.monthValue.toString() else label(item.date)
                    val description = if (yearly) label(item.date) else item.date.toString()
                    Column(
                        Modifier.weight(1f).clip(FieldShape)
                            .selectable(
                                selected = active, interactionSource = null, indication = null,
                                role = Role.Tab, enabled = item.date <= today, onClick = { selected = item.date.toString() },
                            )
                            .semantics {
                                contentDescription = if (future) "$description，未到" else "$description，收入 ${currency(item.amount.income)}，支出 ${currency(item.amount.expense)}"
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.fillMaxWidth().height(108.dp),
                            contentAlignment = Alignment.BottomCenter) {
                            Box(Modifier.fillMaxSize().background(ledgerColor(
                                if (active) colors.primaryContainer.copy(alpha = .36f) else Color.Transparent), FieldShape))
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                                TrendBar(item.amount.income, peak, colors.primary)
                                TrendBar(item.amount.expense, peak, expenseColor)
                            }
                        }
                        Text(date, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.labelSmall,
                            color = when {
                                active -> colors.primary
                                future -> colors.outlineVariant
                                else -> colors.onSurfaceVariant
                            }, maxLines = 1)
                    }
                }
            }
            Hairline()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(label(selectedPoint.date), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                CashflowMetric("收入", selectedPoint.amount.income, Modifier.weight(1f), colors.primary)
                CashflowMetric("支出", selectedPoint.amount.expense, Modifier.weight(1f))
                if (yearly) CashflowMetric("结余", selectedPoint.amount.income - selectedPoint.amount.expense, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun TrendLegend(label: String, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(color, RoundedCornerShape(3.dp)))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TrendBar(amount: Long, peak: Long, color: Color) {
    val fraction = animateFloatAsState(if (peak > 0) (amount.toDouble() / peak).toFloat() else 0f,
        ledgerSpring(), label = "趋势金额比例")
    // 固定绘图区，只在绘制阶段改变柱高，金额变化不会逐帧重排趋势布局。
    Box(Modifier.width(8.dp).height(108.dp).drawBehind {
        val height = (size.height * fraction.value.coerceIn(0f, 1f)).coerceAtLeast(0f)
        drawRoundRect(color, Offset(0f, size.height - height), androidx.compose.ui.geometry.Size(size.width, height),
            androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
    })
}

@Composable
private fun CashflowMetric(label: String, cents: Long, modifier: Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface) {
    Column(modifier.heightIn(min = 42.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AmountText(currency(cents), tint, Modifier.fillMaxWidth(), LedgerFlowNumber)
    }
}

private fun LocalDate.shortDate() = "$monthValue/$dayOfMonth"
