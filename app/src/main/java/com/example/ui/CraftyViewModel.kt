package com.example.ui

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.BUILTIN_CREATOR_RULE
import com.example.ai.CraftyAiEngine
import com.example.auth.AdminSecurityManager
import com.example.data.AdminLockState
import com.example.data.ChatMessage
import com.example.data.CraftyDataSource
import com.example.data.CustomRule
import com.example.data.GlobalCustomRulesRepository
import com.example.data.MessageRole
import com.example.data.MessageSource
import com.example.data.RuleMatchMode
import com.example.data.UiState
import com.example.data.local.ChatImageStore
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
    private val application: Application,
    private val repository: CraftyDataSource,
    private val globalRulesRepository: GlobalCustomRulesRepository,
    private val adminSecurityManager: AdminSecurityManager,
    private val aiEngine: CraftyAiEngine,
    private val sessionId: String
) : ViewModel() {

    val customRulesState: StateFlow<UiState<List<CustomRule>>> =
        globalRulesRepository.observeGlobalRules()
            .map<List<CustomRule>, UiState<List<CustomRule>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing global custom rules", rootError)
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

    private val _adminLockState = MutableStateFlow<AdminLockState>(AdminLockState.Checking)
    val adminLockState: StateFlow<AdminLockState> = _adminLockState.asStateFlow()

    private val _isVerifyingAdmin = MutableStateFlow(false)
    val isVerifyingAdmin: StateFlow<Boolean> = _isVerifyingAdmin.asStateFlow()

    private val _adminAuthError = MutableStateFlow<String?>(null)
    val adminAuthError: StateFlow<String?> = _adminAuthError.asStateFlow()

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

    private val _pendingImagePath = MutableStateFlow<String?>(null)
    val pendingImagePath: StateFlow<String?> = _pendingImagePath.asStateFlow()

    private val _isPreparingImage = MutableStateFlow(false)
    val isPreparingImage: StateFlow<Boolean> = _isPreparingImage.asStateFlow()

    private var isSessionPasswordUnlocked = false
    private var lastFailedPrompt: String? = null
    private var lastFailedImagePath: String? = null
    private var generationJob: Job? = null
    private var prepareImageJob: Job? = null

    init {
        refreshAdminState()
    }

    fun refreshAdminState() {
        if (isSessionPasswordUnlocked) {
            _adminLockState.value = AdminLockState.Unlocked(adminSecurityManager.isCloudAdminActive)
            return
        }
        viewModelScope.launch {
            _adminAuthError.value = null
            _adminLockState.value = AdminLockState.Checking
            _adminLockState.value = adminSecurityManager.evaluateLockState()
        }
    }

    fun clearAdminError() {
        _adminAuthError.value = null
    }

    fun reportAdminStatus(message: String) {
        _statusMessage.value = message
    }

    fun setupAdminPassword(password: String, confirmPassword: String) {
        if (_isVerifyingAdmin.value) return
        if (password.length < 4) {
            _adminAuthError.value = "Password must be at least 4 characters."
            return
        }
        if (password != confirmPassword) {
            _adminAuthError.value = "Passwords do not match."
            return
        }
        viewModelScope.launch {
            _isVerifyingAdmin.value = true
            _adminAuthError.value = null
            val result = adminSecurityManager.setupInitialPassword(password)
            _isVerifyingAdmin.value = false
            if (result.isSuccess) {
                isSessionPasswordUnlocked = true
                _adminLockState.value = AdminLockState.Unlocked(adminSecurityManager.isCloudAdminActive)
                _statusMessage.value = "Admin password set and unlocked"
            } else {
                _adminAuthError.value = result.exceptionOrNull()?.localizedMessage
                    ?: "Could not save admin password."
                refreshAdminState()
            }
        }
    }

    fun unlockAdmin(password: String) {
        if (_isVerifyingAdmin.value) return
        if (password.isEmpty()) {
            _adminAuthError.value = "Enter the admin password."
            return
        }
        viewModelScope.launch {
            _isVerifyingAdmin.value = true
            _adminAuthError.value = null
            val result = adminSecurityManager.verifyPassword(password)
            _isVerifyingAdmin.value = false
            if (result.isSuccess) {
                if (result.getOrDefault(false)) {
                    isSessionPasswordUnlocked = true
                    _adminLockState.value = AdminLockState.Unlocked(adminSecurityManager.isCloudAdminActive)
                    _statusMessage.value = "Admin mode unlocked"
                } else {
                    _adminAuthError.value = "Incorrect admin password."
                }
            } else {
                _adminAuthError.value = result.exceptionOrNull()?.localizedMessage
                    ?: "Failed to verify password."
            }
        }
    }

    fun changeAdminPassword(
        currentPassword: String,
        newPassword: String,
        confirmPassword: String,
        onComplete: (Boolean) -> Unit
    ) {
        if (_isVerifyingAdmin.value) return
        if (newPassword.length < 4) {
            _adminAuthError.value = "New password must be at least 4 characters."
            onComplete(false)
            return
        }
        if (newPassword != confirmPassword) {
            _adminAuthError.value = "New passwords do not match."
            onComplete(false)
            return
        }
        viewModelScope.launch {
            _isVerifyingAdmin.value = true
            _adminAuthError.value = null
            val result = adminSecurityManager.changePassword(currentPassword, newPassword)
            _isVerifyingAdmin.value = false
            if (result.isSuccess) {
                _statusMessage.value = "Admin password updated"
                onComplete(true)
            } else {
                _adminAuthError.value = result.exceptionOrNull()?.localizedMessage
                    ?: "Could not update password."
                onComplete(false)
            }
        }
    }

    fun lockAdmin() {
        isSessionPasswordUnlocked = false
        viewModelScope.launch {
            _adminAuthError.value = null
            _adminLockState.value = adminSecurityManager.evaluateLockState()
            _statusMessage.value = "Admin mode locked"
        }
    }

    fun selectPendingImage(uri: Uri) {
        if (_isGenerating.value) return
        prepareImageJob?.cancel()
        val previousPath = _pendingImagePath.value
        _pendingImagePath.value = null
        _aiError.value = null
        _isPreparingImage.value = true

        prepareImageJob = viewModelScope.launch {
            if (previousPath != null) {
                ChatImageStore.deleteImageFile(previousPath)
            }
            val result = ChatImageStore.saveCompressedImage(application, uri)
            if (result.isSuccess) {
                _pendingImagePath.value = result.getOrNull()
            } else {
                val err = result.exceptionOrNull()
                Log.e(TAG, "Failed to prepare selected photo: $uri", err)
                _aiError.value = err?.localizedMessage ?: "Could not read the selected photo."
            }
            _isPreparingImage.value = false
        }
    }

    fun clearPendingImage() {
        prepareImageJob?.cancel()
        _isPreparingImage.value = false
        val oldPath = _pendingImagePath.value
        _pendingImagePath.value = null
        if (oldPath != null) {
            viewModelScope.launch {
                ChatImageStore.deleteImageFile(oldPath)
            }
        }
    }

    fun sendMessage(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        val savedImagePath = _pendingImagePath.value
        if ((prompt.isEmpty() && savedImagePath == null) || _isGenerating.value || _isPreparingImage.value) {
            return
        }

        val rules = (customRulesState.value as? UiState.Success)?.data ?: emptyList()
        val historySnapshot = (messagesState.value as? UiState.Success)?.data ?: emptyList()

        _pendingImagePath.value = null
        _aiError.value = null
        lastFailedPrompt = null
        lastFailedImagePath = null

        generationJob = viewModelScope.launch {
            val saveUserResult = repository.addChatMessage(
                role = MessageRole.USER,
                text = prompt,
                source = MessageSource.USER,
                imagePath = savedImagePath
            )
            if (saveUserResult.isFailure) {
                val err = saveUserResult.exceptionOrNull()
                _aiError.value = err?.localizedMessage ?: "Could not save your message."
                return@launch
            }

            // 1. Check instant local Custom Q&A match first for text-only messages
            if (savedImagePath == null) {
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
            }

            // 2. Otherwise stream reply from Crafty AI (supporting optional compressed photo)
            _isGenerating.value = true
            _streamingReply.value = ""
            val aiBitmap = if (savedImagePath != null) {
                ChatImageStore.loadBitmapFromPath(savedImagePath)
            } else {
                null
            }
            try {
                if (savedImagePath != null && aiBitmap == null) {
                    lastFailedPrompt = prompt
                    lastFailedImagePath = savedImagePath
                    _aiError.value = "Could not load photo for AI analysis. Please try again."
                    return@launch
                }
                val replyText = aiEngine.streamCraftyReply(
                    userPrompt = prompt,
                    historyMessages = historySnapshot,
                    rules = rules,
                    imageBitmap = aiBitmap,
                    onChunk = { accumulated ->
                        _streamingReply.value = accumulated
                    }
                )
                if (replyText.isBlank()) {
                    lastFailedPrompt = prompt
                    lastFailedImagePath = savedImagePath
                    _aiError.value = "Returned an empty response. Please try again."
                } else {
                    val matchedSmartRule = if (savedImagePath == null) {
                        rules.firstOrNull { rule ->
                            rule.enabled && aiEngine.isAnswerMatchingRule(replyText, rule)
                        }
                    } else {
                        null
                    }
                    val matchedBuiltIn = savedImagePath == null &&
                        matchedSmartRule == null &&
                        aiEngine.isBuiltInCreatorReply(replyText)
                    val saveAiResult = repository.addChatMessage(
                        role = MessageRole.MODEL,
                        text = replyText,
                        source = if (matchedSmartRule != null || matchedBuiltIn) MessageSource.RULE else MessageSource.AI,
                        matchedQuestion = matchedSmartRule?.question
                            ?: if (matchedBuiltIn) BUILTIN_CREATOR_RULE.question else null
                    )
                    if (saveAiResult.isFailure) {
                        _aiError.value = saveAiResult.exceptionOrNull()?.localizedMessage
                            ?: "Generated reply, but failed to save to chat."
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI request timed out", e)
                lastFailedPrompt = prompt
                lastFailedImagePath = savedImagePath
                _aiError.value = "Response took too long. Tap retry to try again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI generation failed", e)
                lastFailedPrompt = prompt
                lastFailedImagePath = savedImagePath
                _aiError.value = e.localizedMessage ?: "AI failed to respond."
            } finally {
                if (aiBitmap != null && !aiBitmap.isRecycled) {
                    aiBitmap.recycle()
                }
                _streamingReply.value = null
                _isGenerating.value = false
            }
        }
    }

    fun retryLastFailedPrompt() {
        val prompt = lastFailedPrompt
        val imagePath = lastFailedImagePath
        if (prompt == null && imagePath == null) return
        if (_isGenerating.value) return
        val effectivePrompt = prompt.orEmpty()
        val rules = (customRulesState.value as? UiState.Success)?.data ?: emptyList()
        val historySnapshot = (messagesState.value as? UiState.Success)?.data ?: emptyList()
        _aiError.value = null

        generationJob = viewModelScope.launch {
            _isGenerating.value = true
            _streamingReply.value = ""
            val aiBitmap = if (imagePath != null) {
                ChatImageStore.loadBitmapFromPath(imagePath)
            } else {
                null
            }
            try {
                if (imagePath != null && aiBitmap == null) {
                    _aiError.value = "Could not load photo for retry."
                    return@launch
                }
                val replyText = aiEngine.streamCraftyReply(
                    userPrompt = effectivePrompt,
                    historyMessages = historySnapshot,
                    rules = rules,
                    imageBitmap = aiBitmap,
                    onChunk = { accumulated -> _streamingReply.value = accumulated }
                )
                if (replyText.isBlank()) {
                    _aiError.value = "Returned an empty response."
                } else {
                    lastFailedPrompt = null
                    lastFailedImagePath = null
                    val matchedSmartRule = if (imagePath == null) {
                        rules.firstOrNull { rule ->
                            rule.enabled && aiEngine.isAnswerMatchingRule(replyText, rule)
                        }
                    } else {
                        null
                    }
                    val matchedBuiltIn = imagePath == null &&
                        matchedSmartRule == null &&
                        aiEngine.isBuiltInCreatorReply(replyText)
                    repository.addChatMessage(
                        role = MessageRole.MODEL,
                        text = replyText,
                        source = if (matchedSmartRule != null || matchedBuiltIn) MessageSource.RULE else MessageSource.AI,
                        matchedQuestion = matchedSmartRule?.question
                            ?: if (matchedBuiltIn) BUILTIN_CREATOR_RULE.question else null
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI retry timed out", e)
                _aiError.value = "Request timed out again. Check your connection and retry."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI retry failed", e)
                _aiError.value = e.localizedMessage ?: "AI failed to respond."
            } finally {
                if (aiBitmap != null && !aiBitmap.isRecycled) {
                    aiBitmap.recycle()
                }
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
        if (_adminLockState.value !is AdminLockState.Unlocked) {
            _statusMessage.value = "Unlock Admin Mode with password first."
            onComplete(false)
            return
        }
        if (_isSavingRule.value) return
        viewModelScope.launch {
            _isSavingRule.value = true
            val result = if (editingRuleId.isNullOrBlank()) {
                globalRulesRepository.addGlobalRule(question, answer, matchMode, enabled)
            } else {
                globalRulesRepository.updateGlobalRule(editingRuleId, question, answer, matchMode, enabled)
            }
            _isSavingRule.value = false
            if (result.isSuccess) {
                val synced = globalRulesRepository.isCloudAdminActive()
                _statusMessage.value = when {
                    editingRuleId.isNullOrBlank() && synced -> "Global Q&A added for all users"
                    editingRuleId.isNullOrBlank() -> "Custom Q&A added on this device"
                    synced -> "Global Q&A updated for all users"
                    else -> "Custom Q&A updated"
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
        if (_adminLockState.value !is AdminLockState.Unlocked) {
            _statusMessage.value = "Unlock Admin Mode with password first."
            return
        }
        viewModelScope.launch {
            val result = globalRulesRepository.toggleGlobalRule(ruleId, enabled)
            if (result.isFailure) {
                _statusMessage.value = result.exceptionOrNull()?.localizedMessage
                    ?: "Could not update rule status"
            }
        }
    }

    fun deleteRule(ruleId: String) {
        if (_adminLockState.value !is AdminLockState.Unlocked) {
            _statusMessage.value = "Unlock Admin Mode with password first."
            return
        }
        viewModelScope.launch {
            val result = globalRulesRepository.deleteGlobalRule(ruleId)
            if (result.isSuccess) {
                _statusMessage.value = "Global Q&A deleted"
            } else {
                _statusMessage.value = result.exceptionOrNull()?.localizedMessage
                    ?: "Failed to delete rule"
            }
        }
    }

    fun clearChatHistory() {
        viewModelScope.launch {
            prepareImageJob?.cancel()
            generationJob?.cancel()
            _isPreparingImage.value = false
            _pendingImagePath.value = null
            _streamingReply.value = null
            _isGenerating.value = false
            _aiError.value = null
            lastFailedPrompt = null
            lastFailedImagePath = null
            val result = repository.clearChatHistory()
            ChatImageStore.deleteAllImages(application)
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
