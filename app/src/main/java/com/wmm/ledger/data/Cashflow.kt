package com.wmm.ledger.data

import java.time.LocalDate

internal data class Cashflow(val income: Long, val expense: Long)

internal data class CashflowPoint(val date: LocalDate, val amount: Cashflow)

internal fun LedgerSnapshot.dailyCashflow(): Map<String, Cashflow> =
    netEntries().groupBy { it.day }.mapValues { (_, records) -> records.cashflow() }

internal fun LedgerSnapshot.weekCashflow(day: LocalDate): List<CashflowPoint> {
    val first = Period.WEEK.start(day)
    val startDay = first.toString()
    val endDay = first.plusDays(6).toString()
    val days = netEntries().filter { it.day in startDay..endDay }.groupBy { it.day }
    return List(7) { index ->
        val date = first.plusDays(index.toLong())
        CashflowPoint(date, days[date.toString()].orEmpty().cashflow())
    }
}

// 直接使用统计区间的净流水，退款仍归属原消费月，转账不参与收支。
internal fun PeriodStats.monthlyCashflow(): List<CashflowPoint> {
    require(period == Period.YEAR)
    val months = entries.groupBy { LocalDate.parse(it.day).monthValue }
    if (months.size < 2) return emptyList()
    return (1..12).map { month ->
        CashflowPoint(start.withMonth(month), months[month].orEmpty().cashflow())
    }
}

private fun Iterable<Entry>.cashflow(): Cashflow {
    var income = 0L
    var expense = 0L
    for (entry in this) {
        if (entry.kind == Kind.INCOME.name) income += entry.cents else expense += entry.cents
    }
    return Cashflow(income, expense)
}
