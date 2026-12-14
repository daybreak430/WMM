package com.wmm.ledger.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DailyCashflowTest {
    @Test fun annualTrendUsesNetPurchaseMonthAndSkipsSparseYears() {
        val day = java.time.LocalDate.of(2026, 12, 14)
        val purchase = Entry("expense", "EXPENSE", 3500, "meal", null, "", 1, "2026-01-31")
        val refund = purchase.copy(id = "refund", cents = 500, day = "2026-02-01", refundOfId = purchase.id)
        val income = Entry("salary", "INCOME", 50000, "salary", null, "", 3, "2026-03-01")
        val data = LedgerSnapshot(entries = listOf(purchase, refund, income, income.copy(id = "old", day = "2025-12-31")))
        val summary = data.stats(Period.YEAR, day, day)
        val trend = summary.monthlyCashflow()
        assertEquals(12, trend.size)
        assertEquals(Cashflow(0, 3000), trend[0].amount)
        assertEquals(Cashflow(0, 0), trend[1].amount)
        assertEquals(Cashflow(50000, 0), trend[2].amount)
        assertEquals(summary.income, trend.sumOf { it.amount.income })
        assertEquals(summary.expense, trend.sumOf { it.amount.expense })
        assertEquals(0, data.copy(entries = listOf(purchase, refund)).stats(Period.YEAR, day, day).monthlyCashflow().size)
    }

    @Test fun totalsUseNetExpensesOnThePurchaseDayAndExcludeTransfers() {
        val original = Entry("purchase", "EXPENSE", 3500, "meal", null, "", 1, "2026-11-01")
        val refund = Entry("refund", "EXPENSE", 500, "meal", null, "", 2, "2026-11-02", refundOfId = original.id)
        val income = Entry("salary", "INCOME", 50000, "salary", null, "", 1, original.day)
        val data = LedgerSnapshot(entries = listOf(original, refund, income),
            transfers = listOf(Transfer("transfer", 2000, "bank", "credit", "", 3, "2026-11-03")))
        val totals = data.dailyCashflow()
        assertEquals(Cashflow(50000, 3000), totals[original.day])
        assertNull(totals[refund.day])
        assertNull(totals["2026-11-03"])
        assertEquals(Cashflow(50000, 0), data.copy(entries = listOf(original, refund.copy(cents = 3500), income))
            .dailyCashflow()[original.day])
    }
}
