package com.wmm.ledger

import android.app.Application
import com.wmm.ledger.data.SavedTurn
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.receiveAsFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wmm.ledger.data.LedgerAnswer
import com.wmm.ledger.data.LedgerError
import com.wmm.ledger.data.LedgerRepository
import com.wmm.ledger.data.LedgerSearchResult
import com.wmm.ledger.data.Provider
import com.wmm.ledger.data.QuestionContext
import com.wmm.ledger.data.searchLedger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class QuestionTurn(val id: Long, val question: String, val answer: LedgerAnswer? = null, val error: String? = null,
    val provider: String? = null)
internal data class QuestionSuggestionsState(val items: List<String> = emptyList(), val loading: Boolean = false,
    val error: String? = null)

// 搜索与问答独立管理临时状态，不把问题、备注或回答写入未加密缓存和日志。
internal class LedgerAssistantViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = LedgerRepository.shared(application)
    private val term = MutableStateFlow("")
    val searchTerm = term.asStateFlow()
    val searchResults = combine(flow { emitAll(repository.observe()) }, term) { data, query -> data.searchLedger(query) }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LedgerSearchResult())
    private val turns = MutableStateFlow<List<QuestionTurn>>(emptyList())
    val questions = turns.asStateFlow()
    private val draft = MutableStateFlow("")
    val questionDraft = draft.asStateFlow()
    private val messages = Channel<String>(Channel.BUFFERED)
    val feedback = messages.receiveAsFlow()
    val history = repository.conversations().catch { messages.trySend("无法读取历史对话，请重新打开。") }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), emptyList())
    private var conversationId = UUID.randomUUID().toString()
    private var newDraft = ""
    private val drafts = mutableMapOf<String, String>()
    private val loading = MutableStateFlow(false)
    val switching = loading.asStateFlow()
    private var nextId = 0L
    private var questionJob: Job? = null
    private val suggestionState = MutableStateFlow(QuestionSuggestionsState())
    val suggestions = suggestionState.asStateFlow()
    private var suggestionProvider: Provider? = null
    private var suggestionJob: Job? = null
    private var suggestionGeneration = 0L

    fun search(query: String) { term.value = query.take(200) }
    fun editQuestion(question: String) { draft.value = question.take(1_000) }
    fun hasConsent(provider: Provider) = repository.secrets.hasQuestionConsent(provider)

    fun suggest(provider: Provider, refresh: Boolean = false) {
        val current = suggestionState.value
        if (suggestionProvider == provider && (suggestionJob?.isActive == true ||
                !refresh && (current.items.isNotEmpty() || current.error != null))) return
        suggestionJob?.cancel()
        val previous = if (suggestionProvider == provider) current.items else emptyList()
        suggestionProvider = provider
        val generation = ++suggestionGeneration
        suggestionState.value = QuestionSuggestionsState(previous, loading = true)
        suggestionJob = viewModelScope.launch {
            try {
                val items = repository.suggestQuestions(provider, previous)
                // 切换模型时旧请求可能稍后返回，只接受当前批次，避免覆盖新模型的建议。
                if (generation == suggestionGeneration) suggestionState.value = QuestionSuggestionsState(items)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (generation == suggestionGeneration) suggestionState.value = QuestionSuggestionsState(previous,
                    error = (error as? LedgerError)?.display ?: "建议问题未生成，请重试。")
            }
        }
    }

    fun openConversation(id: String?) {
        if (loading.value || questionJob?.isActive == true || id == conversationId) return
        loading.value = true
        questionJob = viewModelScope.launch {
            try {
                val loaded = if (id == null) emptyList() else withContext(Dispatchers.Default) {
                    repository.conversation(id).map {
                        QuestionTurn(it.id, it.question, it.answer(), it.error, it.provider)
                    }
                }
                if (id != null && loaded.isEmpty()) throw LedgerError("对话已删除。")
                if (turns.value.isEmpty()) newDraft = draft.value
                else if (draft.value.isNotBlank()) drafts[conversationId] = draft.value
                conversationId = id ?: UUID.randomUUID().toString()
                nextId = maxOf(nextId, loaded.lastOrNull()?.id ?: 0L)
                turns.value = loaded
                draft.value = if (id == null) newDraft.also { newDraft = "" } else drafts.remove(id).orEmpty()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                messages.trySend("无法打开对话，请重试。")
            } finally {
                loading.value = false
            }
        }
    }

    fun ask(question: String, provider: Provider, consent: Boolean = false) {
        if (questionJob?.isActive == true || question.isBlank()) return
        val turn = QuestionTurn(++nextId, question.trim().take(1_000), provider = provider.name)
        val generation = repository.dataGeneration
        val id = conversationId
        val history = turns.value.contextFor(provider)
        turns.value = turns.value + turn
        questionJob = viewModelScope.launch {
            val completed = try {
                if (consent) withContext(Dispatchers.IO) { repository.secrets.setQuestionConsent(provider) }
                turn.copy(answer = repository.askQuestion(turn.question, history, provider))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                turn.copy(error = (error as? LedgerError)?.display ?: "暂时无法回答，请稍后重试。")
            }
            if (id != conversationId || generation != repository.dataGeneration) return@launch
            try {
                withContext(Dispatchers.IO) {
                    repository.saveTurn(SavedTurn.create(id, provider, turn.question, completed.answer, completed.error), generation)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                messages.trySend("本轮对话未保存，离开后将丢失。")
            }
            if (id == conversationId) turns.value = turns.value.map { if (it.id == turn.id) completed else it }
        }
    }

    fun clearQuestions() {
        val id = conversationId
        resetConversation()
        viewModelScope.launch {
            try {
                repository.deleteConversation(id)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                messages.trySend("删除失败，请在历史对话中重新打开后再试。")
            }
        }
    }

    fun resetForRestore() {
        drafts.clear()
        newDraft = ""
        resetConversation()
    }

    private fun resetConversation() {
        questionJob?.cancel()
        questionJob = null
        loading.value = false
        conversationId = UUID.randomUUID().toString()
        turns.value = emptyList()
        draft.value = ""
    }
}

internal fun List<QuestionTurn>.contextFor(provider: Provider): List<QuestionContext> =
    asReversed().asSequence()
        .filter { it.provider == provider.name }
        .mapNotNull { turn -> turn.answer?.let { QuestionContext(turn.question, it.text) } }
        .take(2).toList().asReversed()
