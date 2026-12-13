package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.CraftyAiEngine
import com.example.data.ChatMessage
import com.example.data.CraftyDataSource
import com.example.data.CustomRule
import com.example.data.MessageRole
import com.example.data.MessageSource
import com.example.data.RuleMatchMode
import com.example.data.UiState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "CraftyViewModel"
private const val STOP_TIMEOUT_MILLIS = 5000L

class CraftyViewModel(
    private val repository: CraftyDataSource,
    private val aiEngine: CraftyAiEngine,
    private val sessionId: String
) : ViewModel() {

    val customRulesState: StateFlow<UiState<List<CustomRule>>> =
        repository.observeCustomRules(sessionId)
            .map<List<CustomRule>, UiState<List<CustomRule>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing custom rules", rootError)
                emit(UiState.Error(rootError.localizedMessage ?: "Failed to load custom Q&A rules"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val messagesState: StateFlow<UiState<List<ChatMessage>>> =
        repository.observeChatMessages(sessionId)
            .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing chat messages", rootError)
                emit(UiState.Error(rootError.localizedMessage ?: "Failed to load chat history"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    private val _streamingReply = MutableStateFlow<String?>(null)
    val streamingReply: StateFlow<String?> = _streamingReply.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _aiError = MutableStateFlow<String?>(null)
    val aiError: StateFlow<String?> = _aiError.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isSavingRule = MutableStateFlow(false)
    val isSavingRule: StateFlow<Boolean> = _isSavingRule.asStateFlow()

    private var lastFailedPrompt: String? = null
    private var generationJob: Job? = null

    fun sendMessage(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty() || _isGenerating.value) return

        val rules = (customRulesState.value as? UiState.Success)?.data ?: emptyList()
        val historySnapshot = (messagesState.value as? UiState.Success)?.data ?: emptyList()

        _aiError.value = null
        lastFailedPrompt = null

        generationJob = viewModelScope.launch {
            val saveUserResult = repository.addChatMessage(
                role = MessageRole.USER,
                text = prompt,
                source = MessageSource.USER
            )
            if (saveUserResult.isFailure) {
                val err = saveUserResult.exceptionOrNull()
                _aiError.value = err?.localizedMessage ?: "Could not save your message."
                return@launch
            }

            // 1. Check instant local Custom Q&A match first
            val localMatch = aiEngine.matchLocalRule(prompt, rules)
            if (localMatch != null) {
                val saveRuleReply = repository.addChatMessage(
                    role = MessageRole.MODEL,
                    text = localMatch.answer,
                    source = MessageSource.RULE,
                    matchedQuestion = localMatch.question
                )
                if (saveRuleReply.isFailure) {
                    _aiError.value = saveRuleReply.exceptionOrNull()?.localizedMessage
                        ?: "Matched custom Q&A, but failed to save reply."
                }
                return@launch
            }

            // 2. Otherwise stream reply from Crafty AI (with SMART rules injected in system prompt)
            _isGenerating.value = true
            _streamingReply.value = ""
            try {
                val replyText = aiEngine.streamCraftyReply(
                    userPrompt = prompt,
                    historyMessages = historySnapshot,
                    rules = rules,
                    onChunk = { accumulated ->
                        _streamingReply.value = accumulated
                    }
                )
                if (replyText.isBlank()) {
                    lastFailedPrompt = prompt
                    _aiError.value = "Crafty returned an empty response. Please try again."
                } else {
                    val matchedSmartRule = rules.firstOrNull { rule ->
                        rule.enabled && aiEngine.isAnswerMatchingRule(replyText, rule)
                    }
                    val saveAiResult = repository.addChatMessage(
                        role = MessageRole.MODEL,
                        text = replyText,
                        source = if (matchedSmartRule != null) MessageSource.RULE else MessageSource.AI,
                        matchedQuestion = matchedSmartRule?.question
                    )
                    if (saveAiResult.isFailure) {
                        _aiError.value = saveAiResult.exceptionOrNull()?.localizedMessage
                            ?: "Generated reply, but failed to save to chat."
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Crafty AI request timed out", e)
                lastFailedPrompt = prompt
                _aiError.value = "Crafty took too long to respond. Tap retry to try again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Crafty AI generation failed", e)
                lastFailedPrompt = prompt
                _aiError.value = e.localizedMessage ?: "Crafty AI failed to respond."
            } finally {
                _streamingReply.value = null
                _isGenerating.value = false
            }
        }
    }

    fun retryLastFailedPrompt() {
        val prompt = lastFailedPrompt ?: return
        if (_isGenerating.value) return
        val rules = (customRulesState.value as? UiState.Success)?.data ?: emptyList()
        val historySnapshot = (messagesState.value as? UiState.Success)?.data ?: emptyList()
        _aiError.value = null

        generationJob = viewModelScope.launch {
            _isGenerating.value = true
            _streamingReply.value = ""
            try {
                val replyText = aiEngine.streamCraftyReply(
                    userPrompt = prompt,
                    historyMessages = historySnapshot,
                    rules = rules,
                    onChunk = { accumulated -> _streamingReply.value = accumulated }
                )
                if (replyText.isBlank()) {
                    _aiError.value = "Crafty returned an empty response."
                } else {
                    lastFailedPrompt = null
                    val matchedSmartRule = rules.firstOrNull { rule ->
                        rule.enabled && aiEngine.isAnswerMatchingRule(replyText, rule)
                    }
                    repository.addChatMessage(
                        role = MessageRole.MODEL,
                        text = replyText,
                        source = if (matchedSmartRule != null) MessageSource.RULE else MessageSource.AI,
                        matchedQuestion = matchedSmartRule?.question
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Crafty AI retry timed out", e)
                _aiError.value = "Request timed out again. Check your connection and retry."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Crafty AI retry failed", e)
                _aiError.value = e.localizedMessage ?: "Crafty AI failed to respond."
            } finally {
                _streamingReply.value = null
                _isGenerating.value = false
            }
        }
    }

    fun dismissAiError() {
        _aiError.value = null
    }

    fun saveRule(
        editingRuleId: String?,
        question: String,
        answer: String,
        matchMode: RuleMatchMode,
        enabled: Boolean,
        onComplete: (Boolean) -> Unit
    ) {
        if (_isSavingRule.value) return
        viewModelScope.launch {
            _isSavingRule.value = true
            val result = if (editingRuleId.isNullOrBlank()) {
                repository.addCustomRule(question, answer, matchMode, enabled)
            } else {
                repository.updateCustomRule(editingRuleId, question, answer, matchMode, enabled)
            }
            _isSavingRule.value = false
            if (result.isSuccess) {
                _statusMessage.value = if (editingRuleId.isNullOrBlank()) {
                    "Custom Q&A added to Crafty"
                } else {
                    "Custom Q&A updated"
                }
                onComplete(true)
            } else {
                _statusMessage.value = result.exceptionOrNull()?.localizedMessage
                    ?: "Failed to save Custom Q&A"
                onComplete(false)
            }
        }
    }

    fun toggleRule(ruleId: String, enabled: Boolean) {
        viewModelScope.launch {
            val result = repository.toggleCustomRule(ruleId, enabled)
            if (result.isFailure) {
                _statusMessage.value = result.exceptionOrNull()?.localizedMessage
                    ?: "Could not update rule status"
            }
        }
    }

    fun deleteRule(ruleId: String) {
        viewModelScope.launch {
            val result = repository.deleteCustomRule(ruleId)
            if (result.isSuccess) {
                _statusMessage.value = "Custom Q&A deleted"
            } else {
                _statusMessage.value = result.exceptionOrNull()?.localizedMessage
                    ?: "Failed to delete rule"
            }
        }
    }

    fun clearChatHistory() {
        viewModelScope.launch {
            generationJob?.cancel()
            _streamingReply.value = null
            _isGenerating.value = false
            _aiError.value = null
            lastFailedPrompt = null
            val result = repository.clearChatHistory()
            if (result.isSuccess) {
                _statusMessage.value = "Chat cleared"
            } else {
                _statusMessage.value = result.exceptionOrNull()?.localizedMessage
                    ?: "Failed to clear chat"
            }
        }
    }

    fun consumeStatusMessage() {
        _statusMessage.value = null
    }
}
