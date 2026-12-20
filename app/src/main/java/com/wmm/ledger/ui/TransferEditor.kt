package com.wmm.ledger.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.wmm.ledger.LedgerViewModel
import com.wmm.ledger.data.Kind
import com.wmm.ledger.data.LedgerRepository
import com.wmm.ledger.data.LedgerSnapshot
import com.wmm.ledger.data.PaymentCapture
import com.wmm.ledger.data.Transfer
import com.wmm.ledger.data.balanceDescription
import com.wmm.ledger.data.accountBalances
import com.wmm.ledger.data.editableAmount
import com.wmm.ledger.data.isCredit
import com.wmm.ledger.data.changedOccurrenceTime
import com.wmm.ledger.data.manualBookingTime
import java.time.LocalDate

@Composable
internal fun TransferEditor(
    data: LedgerSnapshot, initial: Transfer?, model: LedgerViewModel, back: () -> Unit,
    onSelectKind: ((Kind) -> Unit)? = null,
    capture: PaymentCapture? = null, captureAccountId: String? = null,
) {
    val activeAccounts = data.accounts.filterNot { it.archived }
    val defaultFrom = activeAccounts.firstOrNull { it.isDefault && !it.isCredit }
        ?: activeAccounts.firstOrNull { !it.isCredit } ?: activeAccounts.firstOrNull()
    var fromId by rememberSaveable {
        mutableStateOf(if (capture == null) initial?.fromAccountId ?: defaultFrom?.id
            else captureAccountId?.takeIf { id -> activeAccounts.any { it.id == id } })
    }
    var toId by rememberSaveable { mutableStateOf(initial?.toAccountId) }
    var amount by rememberSaveable { mutableStateOf((initial?.cents ?: capture?.cents)?.let(::editableAmount).orEmpty()) }
    var note by rememberSaveable { mutableStateOf(initial?.note ?: capture?.merchant.orEmpty()) }
    var at by rememberSaveable { mutableStateOf(initial?.occurredAt ?: capture?.bookingAt ?: System.currentTimeMillis()) }
    var dayText by rememberSaveable { mutableStateOf(initial?.day ?: LedgerRepository.bookingDay(at).toString()) }
    var hasTime by rememberSaveable { mutableStateOf(initial?.hasTime ?: false) }
    var addingFrom by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var choosingFrom by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var deleteDialog by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val day = LocalDate.parse(dayText)
    val cents = amountResult(amount)?.takeIf { it in 1..com.wmm.ledger.data.MAX_CENTS }
    val accountsById = data.accounts.associateBy { it.id }
    val from = accountsById[fromId]
    val to = accountsById[toId]
    val balances = remember(data) { data.accountBalances() }
    val isNew = initial == null
    val inset = LedgerPageInset()
    val colors = MaterialTheme.colorScheme
    fun dismissKeyboard() {
        focus.clearFocus()
        keyboard?.hide()
    }
    val fromAvailable = from != null && (!from.archived || initial?.fromAccountId == from.id)
    val toAvailable = to != null && (!to.archived || initial?.toAccountId == to.id) && (capture == null || to.isCredit)

    val needFrom = from == null && activeAccounts.none { it.id != toId }
    val needTo = to == null && activeAccounts.none { it.id != fromId && (capture == null || it.isCredit) }

    val chooseDate = CalendarAction(day) { changedDay ->
        if (changedDay != day) {
            at = changedOccurrenceTime(at, day, changedDay, null)
            dayText = changedDay.toString()
            hasTime = false
        }
    }
    val save: () -> Unit = save@{
        val saveCents = amountResult(amount)?.takeIf { it in 1..com.wmm.ledger.data.MAX_CENTS } ?: return@save
        val fromAccount = from ?: return@save
        val toAccount = to ?: return@save
        saving = true
        dismissKeyboard()
        val timestamp = if (isNew && capture == null) {
            manualBookingTime(at, day, maxOf(fromAccount.calibratedAt, toAccount.calibratedAt))
        } else at
        model.saveTransfer(initial?.id, saveCents, fromAccount.id, toAccount.id, note, timestamp, day, hasTime, back, capture?.id)
            .invokeOnCompletion { saving = false }
    }
    EntryEditorLayout(header = {
        if (capture != null) PageHeader("核对支付宝还款", back, centered = true)
        else if (isNew && onSelectKind != null) EntryEditorHeader(null, onSelectKind, onTransfer = {}, back = back)
        else PageHeader("编辑转账", back, centered = true) {
            IconButton(onClick = { deleteDialog = true }) { LucideIcon(Glyph.DELETE, colors.error, "删除转账") }
        }
    }, content = { _ ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = inset, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (capture != null) Text("识别到的还款对象为 ${capture.merchant}。本金记为转账，手续费和利息另记支出。", style = MaterialTheme.typography.bodyMedium)
            GroupCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        EntryDetailRow("转出账户", from?.name ?: if (needFrom) "添加账户" else "请选择", Glyph.EXPENSE) {
                            dismissKeyboard()
                            if (needFrom) addingFrom = true else choosingFrom = true
                        }
                        Hairline(14)
                        EntryDetailRow(if (capture == null) "转入账户" else "还款账户", to?.name ?: if (needTo) "添加账户" else "请选择", Glyph.INCOME) {
                            dismissKeyboard()
                            if (needTo) addingFrom = false else choosingFrom = false
                        }
                    }
                    if (capture == null && fromAvailable && toAvailable) TextButton(
                        modifier = Modifier.padding(end = 8.dp)
                            .semantics { contentDescription = "交换转出和转入账户" },
                        onClick = {
                            dismissKeyboard()
                            val previousFrom = fromId
                            fromId = toId
                            toId = previousFrom
                        },
                    ) { Text("交换") }
                }
            }
        }
    }, composer = { compact ->
        EntryComposer(amount, { amount = amountKey(amount, it) }, if (capture == null) "保存转账" else "保存还款记录", cents != null && fromAvailable && toAvailable &&
            fromId != toId && !saving, saving, compact, save, note, { note = it }) {
            val dateLabel = (if (day.year == LocalDate.now().year) "" else "${day.year}/") +
                "${day.monthValue}/${day.dayOfMonth}"
            EntryMetaButton("日期", dateLabel, Glyph.CALENDAR, Modifier.testTag("entry-date")) { dismissKeyboard(); chooseDate() }
        }
    })
    fun selectAccount(outgoing: Boolean, id: String) {
        if (outgoing) fromId = id else toId = id
        choosingFrom = null
    }
    val creating = addingFrom
    if (creating != null) {
        AccountDialog(null, model, creditOnly = capture != null && !creating,
            onSaved = { selectAccount(creating, it) }) { addingFrom = null }
    } else choosingFrom?.let { outgoing ->
        val originalId = if (outgoing) initial?.fromAccountId else initial?.toAccountId
        val otherId = if (outgoing) toId else fromId
        val options = data.accounts.filter { (!it.archived || it.id == originalId) && it.id != otherId &&
            (capture == null || outgoing || it.isCredit) }
        LedgerAlertDialog(onDismissRequest = { choosingFrom = null },
            title = { Text(if (outgoing) "转出账户" else "转入账户") }, text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(options, key = { it.id }) { account ->
                        SettingsRow(account.name, description = account.balanceDescription(balances[account.id] ?: 0)) {
                            selectAccount(outgoing, account.id)
                        }
                    }
                    item { SettingsRow("添加账户", icon = Glyph.PLUS) { addingFrom = outgoing } }
                }
            }, confirmButton = { TextButton(onClick = { choosingFrom = null }) { Text("关闭") } })
    }
    if (deleteDialog && initial != null) {
        ConfirmDialog("删除转账？", "删除后，转出和转入账户的余额都会重新计算。", "删除",
            onDismiss = { deleteDialog = false }) {
            deleteDialog = false
            model.deleteTransfer(initial.id, back)
        }
    }
}
