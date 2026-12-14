package com.wmm.ledger

import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.wmm.ledger.data.*
import com.wmm.ledger.ui.LedgerQuestionScreen
import com.wmm.ledger.ui.LedgerTheme
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LedgerAssistantUiTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun firstEntryAndSearchDistinguishAnEmptyBook() {
        withLedger(LedgerSnapshot()) { _, activity ->
            ui.waitUntil(10_000) { ui.onNodeWithText("记第一笔").isDisplayed() }
            ui.onNodeWithText("记第一笔").performClick()
            ui.onNodeWithTag("amount-keypad").assertIsDisplayed()
            activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            ui.waitUntil(10_000) { ui.onNodeWithContentDescription("搜索流水").isDisplayed() }
            ui.onNodeWithContentDescription("搜索流水").performClick()
            ui.onNodeWithText("还没有流水").assertIsDisplayed()
            ui.onNodeWithText("没有找到流水").assertDoesNotExist()
        }
    }

    @Test fun modelSetupReturnsToDraftAndImportWithoutSending() {
        withLedger(LedgerSnapshot()) { _, _ ->
            ui.waitUntil(10_000) { ui.onNodeWithContentDescription("问 AI").isDisplayed() }
            ui.onNodeWithContentDescription("问 AI").performClick()
            ui.onNodeWithTag("ledger-question").performTextInput("本月支出")
            ui.onNodeWithText("配置模型").performClick()
            ui.onNodeWithText("设置 API Key").assertIsDisplayed()
            ui.onNodeWithText("测试连接").assertDoesNotExist()
            ui.onNodeWithContentDescription("返回").performClick()
            ui.onNodeWithTag("ledger-question").assertTextContains("本月支出")
            ui.onNodeWithContentDescription("返回").performClick()
            ui.onNodeWithContentDescription("个人设置").performClick()
            ui.onNodeWithText("AI 导入账单").performScrollTo().performClick()
            ui.onNodeWithText("选择账单").assertDoesNotExist()
            ui.onNodeWithText("配置模型").performClick()
            ui.onNodeWithText("设置 API Key").assertIsDisplayed()
            ui.onNodeWithContentDescription("返回").performClick()
            ui.onNodeWithText("账单识别需要 AI 模型").assertIsDisplayed()
        }
    }

    @Test fun generatedSuggestionsRefreshAndFillTheDraftWithoutSending() {
        val first = listOf("这个月哪天花得最多？", "最近收入主要来自哪类？", "哪些账户有待还金额？")
        val second = listOf("周末的支出多于工作日吗？", "我最近记录了几次转账？", "本月哪个场景支出最多？")
        val state = mutableStateOf(QuestionSuggestionsState())
        val draft = mutableStateOf("")
        var loads = 0
        var sends = 0
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            activity.onActivity { owner -> owner.setContent {
                LedgerTheme(false) {
                    LedgerQuestionScreen(emptyList(), draft.value, { draft.value = it }, Provider.DEEPSEEK, true, true,
                        {}, {}, { _, _ -> sends++ }, {}, {}, state.value, { refresh ->
                            loads++
                            state.value = QuestionSuggestionsState(if (refresh) second else first)
                        })
                }
            } }
            ui.onNodeWithText(first.first()).performClick()
            ui.onNodeWithTag("ledger-question").assertTextContains(first.first())
            ui.runOnIdle { assertEquals(1, loads); assertEquals(0, sends) }
            ui.onNodeWithText("换一组").performClick()
            ui.onNode(hasText(first.first()) and !hasSetTextAction()).assertDoesNotExist()
            ui.onNodeWithText(second.first()).performClick()
            ui.onNodeWithTag("ledger-question").assertTextContains(second.first())
            ui.runOnIdle { assertEquals(2, loads); assertEquals(0, sends) }
            ui.runOnIdle { state.value = state.value.copy(loading = true) }
            ui.onNodeWithContentDescription("正在生成建议问题").assertIsDisplayed()
            ui.onNodeWithText("换一组").assertIsNotEnabled()
            ui.runOnIdle { state.value = state.value.copy(loading = false, error = "建议问题未生成，请重试。") }
            ui.onNodeWithText("重试").performClick()
            ui.runOnIdle { assertEquals(3, loads) }
        }
    }

    @Test fun clearDraftFromThePageHeaderSupportsCancelAndConfirmation() {
        withLedger(LedgerSnapshot()) { _, _ ->
            ui.waitUntil(10_000) { ui.onNodeWithContentDescription("问 AI").isDisplayed() }
            ui.onNodeWithContentDescription("问 AI").performClick()
            ui.onNodeWithContentDescription("清空对话").assertIsNotEnabled()
            ui.onNodeWithTag("ledger-question").performClick().performTextInput("今年支出最大的一笔是多少？")
            ui.onNodeWithContentDescription("清空对话").performClick()
            ui.onNodeWithText("取消").performClick()
            ui.onNodeWithTag("ledger-question").assertTextContains("今年支出最大的一笔是多少？")
            ui.onNodeWithContentDescription("清空对话").performClick()
            ui.onNodeWithText("清空当前对话？").assertIsDisplayed()
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("input keyevent KEYCODE_BACK").close()
            ui.waitUntil(5_000) { ui.onNodeWithTag("ledger-question").isDisplayed() }
            ui.onNodeWithTag("ledger-question").assertTextContains("今年支出最大的一笔是多少？")
            ui.onNodeWithContentDescription("清空对话").performClick()
            ui.onNodeWithText("清空", substring = false).performClick()
            ui.onNodeWithTag("ledger-question").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
            ui.onNodeWithContentDescription("清空对话").assertIsNotEnabled()
        }
    }

    @Test fun clearRemovesPendingAndCompletedTurnsAndAllowsAnotherQuestion() {
        val turns = mutableStateOf(listOf(
            QuestionTurn(1, "上一个问题", LedgerAnswer("上一个回答", emptyList(), false)),
            QuestionTurn(2, "正在回答的问题")))
        val draft = mutableStateOf("未发送的内容")
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            activity.onActivity { owner -> owner.setContent {
                LedgerTheme(false) {
                    LedgerQuestionScreen(turns.value, draft.value, { draft.value = it }, Provider.DEEPSEEK, true, true,
                        {}, {}, { question, _ -> turns.value = listOf(QuestionTurn(3, question,
                            LedgerAnswer("新的回答", emptyList(), false))) }, {}, clear = {
                            turns.value = emptyList(); draft.value = ""
                        }, suggestions = QuestionSuggestionsState(), refreshSuggestions = {})
                }
            } }
            ui.onNodeWithContentDescription("发送问题").assertIsNotEnabled()
            ui.onNodeWithContentDescription("清空对话").performClick()
            ui.onNodeWithText("清空", substring = false).performClick()
            ui.onNodeWithText("上一个问题").assertDoesNotExist()
            ui.onNodeWithText("正在回答的问题").assertDoesNotExist()
            ui.onNodeWithTag("ledger-question").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
            ui.onNodeWithTag("ledger-question").performTextInput("重新提问")
            ui.onNodeWithTag("ledger-question").performImeAction()
            ui.onNodeWithText("新的回答").assertIsDisplayed()
        }
    }

    @Test fun homeSearchFindsCombinedFieldsAndReturnsFromEditing() {
        val day = LocalDate.now().toString()
        val tag = Tag("meal", "EXPENSE", "午餐")
        val bank = Account("bank", "SAVINGS", "测试银行", 100_000, 0)
        val credit = Account("credit", "CREDIT", "花呗", 0, 0)
        val scene = Scene("trip", "出差")
        val entry = Entry("found", "EXPENSE", 1850, tag.id, bank.id, "工作餐", System.currentTimeMillis(), day, scene.id)
        withLedger(LedgerSnapshot(tags = listOf(tag), accounts = listOf(bank, credit), scenes = listOf(scene),
            entries = listOf(entry, entry.copy(id = "other", cents = 2000, note = "其他")),
            transfers = listOf(Transfer("transfer", 5000, bank.id, credit.id, "还款", System.currentTimeMillis(), day)))) { _, _ ->
            ui.waitUntil(10_000) { ui.onNodeWithContentDescription("搜索流水").isDisplayed() }
            ui.onNodeWithText("记个账").assertDoesNotExist()
            ui.onNodeWithContentDescription("问 AI").assertIsDisplayed()
            ui.onNodeWithContentDescription("搜索流水").performClick()
            ui.onNodeWithTag("ledger-search").performTextInput("不存在的分类")
            ui.waitUntil(5_000) { ui.onNodeWithText("清空条件").isDisplayed() }
            ui.onNodeWithText("清空条件").performClick()
            ui.onNodeWithTag("ledger-search").performTextInput("测试银行 出差 18.50 工作餐")
            ui.onNodeWithTag("ledger-search").performImeAction()
            ui.waitUntil(10_000) { ui.onNodeWithText("1 笔").isDisplayed() }
            ui.onNodeWithText("工作餐").performClick()
            ui.onNodeWithTag("entry-note").assertTextEquals("工作餐")
            ui.onNodeWithContentDescription("返回").performClick()
            ui.onNodeWithTag("ledger-search").assertTextContains("测试银行 出差 18.50 工作餐")
            ui.onNodeWithContentDescription("清空搜索").performClick()
            ui.onNodeWithTag("ledger-search").performTextInput("花呗 50")
            ui.onNodeWithTag("ledger-search").performImeAction()
            ui.waitUntil(10_000) { ui.onNodeWithText("还款").isDisplayed() }
            ui.onNodeWithText("还款").performClick()
            ui.onNodeWithTag("entry-note").assertTextEquals("还款")
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("input keyevent KEYCODE_BACK").close()
            ui.waitUntil(5_000) { ui.onNodeWithTag("ledger-search").isDisplayed() }
            ui.onNodeWithContentDescription("返回").performClick()
            ui.onNodeWithContentDescription("问 AI").performClick()
            ui.onNodeWithTag("ledger-question").assertIsDisplayed()
        }
    }

    @Test fun questionConsentCanBeCancelledThenAcceptedAndEvidenceOpened() {
        val turns = mutableStateOf<List<QuestionTurn>>(emptyList())
        val draft = mutableStateOf("")
        var sent = 0
        var opened: Long? = null
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            activity.onActivity { owner -> owner.setContent {
                LedgerTheme(false) {
                    LedgerQuestionScreen(turns.value, draft.value, { draft.value = it }, Provider.DEEPSEEK, true, false, {}, {}, { question, consent ->
                        assertTrue(consent); sent++
                        turns.value = listOf(QuestionTurn(1, question, LedgerAnswer("最大一笔 18.50 元。",
                            listOf(LedgerReference(QuerySource.ENTRIES, "found")), false)))
                    }, { opened = it }, clear = { turns.value = emptyList(); draft.value = "" },
                        suggestions = QuestionSuggestionsState(), refreshSuggestions = {})
                }
            } }
            ui.onNodeWithTag("ledger-question").performTextInput("今年最大一笔？")
            ui.onNodeWithTag("ledger-question").performImeAction()
            ui.onNodeWithText("取消").performClick()
            ui.runOnIdle { assertEquals(0, sent) }
            ui.onNodeWithTag("ledger-question").assertTextContains("今年最大一笔？")
            ui.onNodeWithContentDescription("发送问题").performClick()
            ui.onNodeWithText("同意并提问").performClick()
            ui.onNodeWithText("最大一笔 18.50 元。").assertIsDisplayed()
            ui.onNodeWithText("查看相关流水").performClick()
            ui.runOnIdle { assertEquals(1, sent); assertEquals(1L, opened) }
        }
    }
}
