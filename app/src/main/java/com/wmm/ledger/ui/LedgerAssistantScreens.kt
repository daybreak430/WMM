package com.wmm.ledger.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import com.wmm.ledger.data.Conversation
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.wmm.ledger.QuestionTurn
import com.wmm.ledger.QuestionSuggestionsState
import com.wmm.ledger.data.Entry
import com.wmm.ledger.data.LedgerSearchResult
import com.wmm.ledger.data.LedgerSnapshot
import com.wmm.ledger.data.Provider
import com.wmm.ledger.data.QuerySource
import com.wmm.ledger.data.Transfer
import com.wmm.ledger.data.netEntries
import java.time.LocalDate

@Composable
internal fun LedgerSearchScreen(data: LedgerSnapshot, query: String, result: LedgerSearchResult, today: LocalDate,
    change: (String) -> Unit, back: () -> Unit, edit: (Entry) -> Unit, editTransfer: (Transfer) -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    var requested by rememberSaveable { mutableStateOf(false) }
    fun finish() { focus.clearFocus(); keyboard?.hide() }
    LaunchedEffect(Unit) { if (!requested) { requested = true; requester.requestFocus() } }
    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeader("搜索", back)
        OutlinedTextField(query, change, modifier = Modifier.fillMaxWidth().padding(horizontal = PagePadding)
            .focusRequester(requester).testTag("ledger-search"), singleLine = true,
            placeholder = { Text("类型、场景、账户、金额、备注") }, shape = FieldShape, colors = ledgerFieldColors(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { finish() }),
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { change("") }) { LucideIcon(Glyph.CLOSE, description = "清空搜索") } })
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = PagePadding, vertical = 12.dp)) {
            if (query.isNotBlank() && (result.entries.isNotEmpty() || result.transfers.isNotEmpty())) item("count") {
                Text("${result.entries.size + result.transfers.size} 笔", modifier = Modifier.ledgerContentChange(result.entries.size + result.transfers.size), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (result.entries.isEmpty() && result.transfers.isEmpty()) item("empty") {
                when {
                    data.entries.isEmpty() && data.transfers.isEmpty() -> EmptyPanel("还没有流水")
                    query.isNotBlank() -> EmptyPanel("没有找到流水", glyph = Glyph.SEARCH, action = "清空条件") { change("") }
                }
            }
            ledgerRows(result.entries, data.copy(transfers = result.transfers), today,
                { finish(); edit(it) }, { finish(); editTransfer(it) })
        }
    }
}

@Composable
internal fun LedgerQuestionScreen(turns: List<QuestionTurn>, question: String, change: (String) -> Unit,
    provider: Provider, hasKey: Boolean, hasConsent: Boolean,
    back: () -> Unit, openModel: () -> Unit, submit: (String, Boolean) -> Unit, evidence: (Long) -> Unit,
    clear: () -> Unit, suggestions: QuestionSuggestionsState, refreshSuggestions: (Boolean) -> Unit,
    history: List<Conversation> = emptyList(), switching: Boolean = false, openConversation: (String?) -> Unit = {}) {
    var browsing by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    var pendingConsent by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val busy = switching || turns.any { it.answer == null && it.error == null }
    val canClear = turns.isNotEmpty() || question.isNotEmpty()
    LaunchedEffect(provider, hasKey, turns.isEmpty()) {
        if (hasKey && turns.isEmpty()) refreshSuggestions(false)
    }
    fun configure() {
        focus.clearFocus()
        keyboard?.hide()
        openModel()
    }
    fun send(text: String, consent: Boolean = false) {
        if (text.isBlank() || busy) return
        if (!hasKey) return configure()
        if (!hasConsent && !consent) { pendingConsent = text; return }
        focus.clearFocus(); keyboard?.hide()
        submit(text.trim(), consent)
        change("")
    }
    fun navigate(id: String?) {
        focus.clearFocus()
        keyboard?.hide()
        browsing = false
        openConversation(id)
    }
    if (browsing) {
        androidx.activity.compose.BackHandler { browsing = false }
        Column(Modifier.fillMaxSize()) {
            PageHeader("历史对话", { browsing = false }) {
                IconButton(onClick = { navigate(null) }) { LucideIcon(Glyph.PLUS, colors.primary, "新建对话") }
            }
            LazyColumn(contentPadding = PaddingValues(PagePadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (history.isEmpty()) item { EmptyPanel("还没有历史对话", glyph = Glyph.BOOK) }
                items(history, key = { it.conversation }) { ConversationRow(it, ::navigate) }
            }
        }
        return
    }
    val motion = LocalLedgerMotionEnabled.current
    LaunchedEffect(turns.lastOrNull()?.id, turns.size, turns.lastOrNull()?.answer, turns.lastOrNull()?.error) {
        if (turns.isNotEmpty()) {
            if (motion) list.animateScrollToItem(turns.lastIndex) else list.scrollToItem(turns.lastIndex)
        }
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeader("问 AI", back) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { focus.clearFocus(); keyboard?.hide(); browsing = true }, enabled = !busy) {
                    LucideIcon(Glyph.BOX, if (busy) colors.outline else colors.primary, "历史对话", size = 18)
                    Text("历史", Modifier.padding(start = 4.dp))
                }
                if (turns.isNotEmpty()) IconButton(onClick = { navigate(null) }, enabled = !busy) {
                    LucideIcon(Glyph.PLUS, if (busy) colors.outline else colors.primary, "新建对话")
                }
            }
            IconButton(onClick = { confirmClear = true }, enabled = canClear && !switching) {
                LucideIcon(Glyph.DELETE, color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (canClear) 1f else .38f),
                    description = "清空对话")
            }
        }
        LazyColumn(Modifier.weight(1f), state = list,
            contentPadding = PaddingValues(horizontal = PagePadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (turns.isEmpty()) item("examples") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuestionWelcome(provider, hasKey, ::configure)
                    if (!hasKey) {
                        Text("提问前", Modifier.padding(top = 10.dp), style = type.titleMedium)
                        GroupCard {
                            SetupHint(Glyph.EDIT, "选择模型", "在下方配置 DeepSeek 或 MiniMax 的 API Key。已写好的问题会保留。")
                            SetupHint(Glyph.EYE, "确认发送范围", "首次提问前，需要同意向所选模型发送问题、分类、账户名称和回答所需的账本数据。")
                            SetupHint(Glyph.BOOK, "在本机继续对话", "历史对话加密保存在本机，不随账本备份导出。")
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("试试这样问", Modifier.weight(1f), style = type.titleMedium)
                            if (suggestions.loading) CircularProgressIndicator(Modifier.size(16.dp)
                                .semantics { contentDescription = "正在生成建议问题" }, strokeWidth = 2.dp)
                            TextButton(onClick = { refreshSuggestions(true) }, enabled = !suggestions.loading) {
                                Text(if (suggestions.error == null) "换一组" else "重试")
                            }
                        }
                        suggestions.items.forEach { example ->
                            GroupCard {
                                Row(Modifier.fillMaxWidth().clickable { change(example) }.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(example, Modifier.weight(1f), style = type.bodyLarge)
                                    LucideIcon(Glyph.EXPENSE, colors.primary, size = 18)
                                }
                            }
                        }
                        suggestions.error?.let { Text(it, style = type.bodySmall, color = colors.onSurfaceVariant) }
                    }
                    if (history.isNotEmpty() && !switching) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("继续上次对话", Modifier.weight(1f), style = type.titleMedium)
                            TextButton(onClick = { browsing = true }) { Text("查看全部") }
                        }
                        ConversationRow(history.first(), ::navigate)
                    }
                }
            }
            items(turns, key = { it.id }) { turn ->
                Column(ledgerItemMotion(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(Modifier.align(Alignment.End).widthIn(max = 310.dp),
                        shape = RoundedCornerShape(20.dp, 20.dp, 5.dp, 20.dp), color = colors.primary, contentColor = colors.onPrimary) {
                        Text(turn.question, Modifier.padding(14.dp), style = MaterialTheme.typography.titleSmall)
                    }
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LucideIcon(Glyph.SPARK, colors.primary, size = 17)
                        Text(Provider.entries.find { it.name == turn.provider }?.title ?: provider.title,
                            color = colors.primary, style = type.labelLarge)
                    }
                    GroupCard {
                        Column(Modifier.fillMaxWidth().ledgerSizeMotion().ledgerContentChange(if (turn.answer != null) "answer" else if (turn.error != null) "error" else "loading").padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            when {
                                turn.answer != null -> {
                                    Text(turn.answer.text, style = type.bodyLarge)
                                    if (turn.answer.evidence.isNotEmpty()) TextButton(onClick = { evidence(turn.id) }) {
                                        Text(if (turn.answer.evidenceTruncated) "查看部分相关流水" else "查看相关流水")
                                    }
                                }
                                turn.error != null -> {
                                    Text(turn.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                                    TextButton(onClick = { send(turn.question) }, enabled = !busy) { Text("重试") }
                                }
                                else -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Text("正在查账…", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = PagePadding, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(question, { change(it.take(1_000)) }, modifier = Modifier.weight(1f).testTag("ledger-question"),
                enabled = !switching, placeholder = { Text(if (turns.isEmpty()) "问问自己的账本" else "继续追问…") }, maxLines = 3, shape = FieldShape, colors = ledgerFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = if (hasKey) ImeAction.Send else ImeAction.Done),
                keyboardActions = KeyboardActions(onSend = { send(question) }, onDone = { focus.clearFocus() }))
            if (!hasKey) {
                PrimaryAction("配置模型", ::configure)
            } else FilledIconButton(onClick = { send(question) }, modifier = Modifier.size(48.dp),
                enabled = !busy && question.isNotBlank()) {
                LucideIcon(Glyph.EXPENSE, if (!busy && question.isNotBlank()) colors.onPrimary
                    else colors.outline, "发送问题")
            }
        }
    }
    pendingConsent?.let { pending ->
        LedgerAlertDialog(onDismissRequest = { pendingConsent = null }, title = { Text("向 ${provider.title} 提问？") },
            text = { Text("将发送你的问题、分类和账户名称，以及回答所需的流水、备注或汇总。追问时可能附带本对话中该模型最近两轮问答。历史对话在本机加密保存。API Key 仅用于验证身份，不发送头像和昵称。") },
            confirmButton = { TextButton(onClick = { pendingConsent = null; send(pending, true) }) { Text("同意并提问") } },
            dismissButton = { TextButton(onClick = { pendingConsent = null }) { Text("取消") } })
    }
    if (confirmClear) ConfirmDialog("清空当前对话？", "当前对话和未发送内容将被清除，无法恢复。", "清空",
        onDismiss = { confirmClear = false }, onConfirm = {
            confirmClear = false
            pendingConsent = null
            focus.clearFocus(); keyboard?.hide()
            clear()
        })
}

@Composable
internal fun QuestionEvidenceScreen(data: LedgerSnapshot, turn: QuestionTurn?, today: LocalDate,
    back: () -> Unit, edit: (Entry) -> Unit, editTransfer: (Transfer) -> Unit) {
    val references = turn?.answer?.evidence.orEmpty()
    val entryIds = remember(references) { references.filter { it.source == QuerySource.ENTRIES }.mapTo(hashSetOf()) { it.id } }
    val transferIds = remember(references) { references.filter { it.source == QuerySource.TRANSFERS }.mapTo(hashSetOf()) { it.id } }
    val entries = remember(data.entries, entryIds) { data.netEntries().filter { it.id in entryIds } }
    val transfers = remember(data.transfers, transferIds) { data.transfers.filter { it.id in transferIds } }
    Column(Modifier.fillMaxSize()) {
        PageHeader("相关流水", back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = PagePadding, vertical = 8.dp)) {
            if (entries.isEmpty() && transfers.isEmpty()) item("empty") { EmptyPanel("暂无相关流水") }
            ledgerRows(entries, data.copy(transfers = transfers), today, edit, editTransfer)
        }
    }
}

@Composable
private fun QuestionWelcome(provider: Provider, hasKey: Boolean, configure: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(26.dp), color = colors.surface) {
        Box(Modifier.fillMaxWidth()) {
            Canvas(Modifier.matchParentSize()) {
                val width = size.width
                val height = size.height
                drawRect(Brush.linearGradient(listOf(colors.primary.copy(alpha = .04f),
                    colors.primary.copy(alpha = .21f)), Offset.Zero, Offset(width, height)))
                repeat(16) { line ->
                    val shift = line * height * .019f
                    val wave = Path().apply {
                        moveTo(width * .32f, height * 1.12f + shift)
                        cubicTo(width * .58f, height * .38f + shift, width * .76f, height * 1.37f - shift,
                            width * 1.08f, height * .16f + shift)
                    }
                    drawPath(wave, colors.primary.copy(alpha = .18f), style = Stroke(1.dp.toPx()))
                }
            }
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(shape = CircleShape, color = colors.primary) {
                        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                            LucideIcon(Glyph.SPARK, colors.onPrimary, size = 19)
                        }
                    }
                    if (hasKey) Surface(shape = CircleShape, color = colors.surface, onClick = configure) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(provider.title, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                            LucideIcon(Glyph.RIGHT, colors.primary, size = 14)
                        }
                    }
                }
                Text("想查哪笔账？", style = MaterialTheme.typography.headlineSmall)
                Text("查流水、比收支，也可以接着问。",
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ConversationRow(item: Conversation, open: (String) -> Unit) {
    val date = Instant.ofEpochMilli(item.updated).atZone(ZoneId.systemDefault())
    GroupCard {
        Row(Modifier.fillMaxWidth().clickable { open(item.conversation) }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(Glyph.BOOK, true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${date.format(DateTimeFormatter.ofPattern("yyyy/M/d HH:mm"))} · ${item.count} 轮",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LucideIcon(Glyph.RIGHT, MaterialTheme.colorScheme.onSurfaceVariant, size = 18)
        }
    }
}

@Composable
private fun SetupHint(icon: Glyph, title: String, detail: String) {
    Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconBadge(icon, true)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
