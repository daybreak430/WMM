package com.wmm.ledger.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.wmm.ledger.data.FIRST_DAY
import com.wmm.ledger.data.Period
import java.time.LocalDate

@Composable
internal fun StatsPeriodDialog(period: Period, day: LocalDate, today: LocalDate,
    dismiss: () -> Unit, choose: (LocalDate) -> Unit) {
    val weekly = period == Period.WEEK
    val yearly = period == Period.YEAR
    val initial = when {
        weekly -> day.withDayOfMonth(1)
        yearly -> FIRST_DAY.plusYears(((day.year - FIRST_DAY.year) / 12) * 12L)
        else -> day.withDayOfYear(1)
    }
    var pageText by rememberSaveable { mutableStateOf(initial.toString()) }
    val page = LocalDate.parse(pageText)
    val step = if (weekly) Period.MONTH else Period.YEAR
    val size = if (yearly) 12L else 1L
    val previous = step.step(page, -size)
    val next = step.step(page, size)
    val title = when {
        weekly -> periodLabel(Period.MONTH, page)
        yearly -> "${page.year}–${page.year + 11}年"
        else -> periodLabel(Period.YEAR, page)
    }
    // 按整周列出与当前月有交集的区间，跨月周在两侧都能找到。
    val dates = when {
        weekly -> generateSequence(Period.WEEK.start(page)) { it.plusWeeks(1) }
            .takeWhile { it < page.plusMonths(1) }.toList()
        yearly -> (page.year..page.year + 11).map { page.withYear(it) }
        else -> (1..12).map { page.withMonth(it) }
    }
    LedgerAlertDialog(dismiss, title = { Text(if (weekly) "选择周" else "选择${period.title}份") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton({ pageText = previous.toString() }, enabled = previous >= FIRST_DAY) {
                    LucideIcon(Glyph.LEFT, description = "上一页")
                }
                Text(title)
                IconButton({ pageText = next.toString() }, enabled = next <= today) {
                    LucideIcon(Glyph.RIGHT, description = "下一页")
                }
            }
            dates.chunked(if (weekly) 1 else 3).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { date ->
                        val active = date == period.start(day)
                        val label = when {
                            weekly -> periodLabel(period, date)
                            yearly -> date.year.toString()
                            else -> "${date.monthValue}月"
                        }
                        val cell = Modifier.weight(1f).heightIn(min = 48.dp).semantics { selected = active }
                        val pick = { choose(if (date == period.start(today)) today else date) }
                        if (active) FilledTonalButton(pick, cell, contentPadding = PaddingValues(0.dp)) { Text(label) }
                        else TextButton(pick, cell, enabled = date <= today, contentPadding = PaddingValues(0.dp)) { Text(label) }
                    }
                }
            }
        }
    }, confirmButton = { TextButton({ choose(today) }) { Text("本${period.title}") } },
        dismissButton = { TextButton(dismiss) { Text("取消") } })
}
