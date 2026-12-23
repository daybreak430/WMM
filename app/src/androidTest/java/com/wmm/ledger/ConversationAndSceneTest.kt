package com.wmm.ledger

import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.wmm.ledger.data.*
import com.wmm.ledger.ui.LedgerTheme
import com.wmm.ledger.ui.TagDrillScreen
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ConversationAndSceneTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun historySurvivesReopeningAndRestoreInvalidatesOldAnswers() {
        withLedger(LedgerSnapshot()) { repository, _ ->
            val answer = LedgerAnswer("共 12 元", listOf(LedgerReference(QuerySource.ENTRIES, "seed")), true)
            val turn = SavedTurn.create("trip", Provider.DEEPSEEK, "旅游支出", answer, null)
            runBlocking {
                val generation = repository.dataGeneration
                repeat(13) { repository.saveTurn(turn, generation) }
                val reopened = LedgerRepository(InstrumentationRegistry.getInstrumentation().targetContext)
                assertEquals(13, reopened.conversations().first().single().count)
                assertEquals(answer, reopened.conversation("trip").first().answer())
            }
            ui.waitUntil(10000) { ui.onNodeWithContentDescription("问 AI").isDisplayed() }
            ui.onNodeWithContentDescription("问 AI").performClick()
            ui.onNodeWithContentDescription("历史对话").performClick()
            ui.waitUntil(5000) { ui.onNodeWithText("旅游支出").isDisplayed() }
            ui.onNodeWithText("旅游支出").performClick()
            ui.waitUntil(5000) { ui.onNodeWithContentDescription("新建对话").isDisplayed() }
            ui.onNodeWithTag("ledger-question").performTextInput("那上个月呢")
            ui.onNodeWithContentDescription("新建对话").performClick()
            ui.onNodeWithTag("ledger-question").assertTextContains("", substring = false)
            ui.onNodeWithText("旅游支出").performScrollTo().performClick()
            ui.waitUntil(5000) { ui.onNodeWithText("那上个月呢").isDisplayed() }
            ui.onNodeWithContentDescription("清空对话").performClick()
            ui.onNodeWithText("清空").performClick()
            ui.waitUntil(5000) { runBlocking { repository.conversation("trip").isEmpty() } }
            runBlocking {
                val generation = repository.dataGeneration
                repository.saveTurn(turn, generation)
                repository.replace(LedgerSnapshot())
                repository.saveTurn(turn, generation)
                assertTrue(repository.conversations().first().isEmpty())
            }
        }
    }

    @Test fun contextStaysWithinProviderAndSkipsFailures() {
        val turns = (1L..5L).map { id ->
            QuestionTurn(id, "问题$id", if (id == 4L) null else LedgerAnswer("回答$id", emptyList(), false),
                provider = if (id == 5L) Provider.MINIMAX.name else Provider.DEEPSEEK.name)
        }
        assertEquals(listOf("问题2", "问题3"), turns.contextFor(Provider.DEEPSEEK).map { it.question })
    }

    @Test fun sceneDefaultsToDatesAndDrillsIntoOneTag() {
        val day = LocalDate.now()
        val entry = Entry("a", "EXPENSE", 1250, "food", null, "", 1, day.toString(), "trip")
        val data = LedgerSnapshot(tags = listOf(Tag("food", "EXPENSE", "午餐"), Tag("hotel", "EXPENSE", "住宿")),
            scenes = listOf(Scene("trip", "旅游")), entries = listOf(entry, entry.copy(id = "b", cents = 500),
                entry.copy(id = "c", tagId = "hotel"), entry.copy(id = "d", sceneId = null)))
        var edited = false
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            activity.onActivity { owner -> owner.setContent {
                LedgerTheme(true) {
                    TagDrillScreen(data, day, Period.YEAR, day, "trip", true, {}) { edited = it.tagId == "food" }
                }
            } }
            ui.onNodeWithText("今天").assertIsDisplayed()
            ui.onNodeWithText("按时间").performTouchInput { swipeRight(startX = centerX, endX = width * 1.7f) }
            ui.onNodeWithText("按标签").assertIsSelected()
            ui.onNodeWithText("¥17.50").assertIsDisplayed()
            ui.onNodeWithText("午餐").performClick()
            ui.onNodeWithText("旅游 · 住宿").assertDoesNotExist()
            ui.onAllNodesWithText("旅游 · 午餐").onFirst().performClick()
            assertTrue(edited)
            activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            ui.onNodeWithText("住宿").assertIsDisplayed()
            ui.onNodeWithText("按时间").performClick()
            ui.onNodeWithText("旅游 · 住宿").assertIsDisplayed()
        }
    }
}
