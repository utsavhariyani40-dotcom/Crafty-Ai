package com.example.data

import kotlinx.coroutines.flow.Flow

interface CraftyDataSource {
    fun observeCustomRules(sessionId: String): Flow<List<CustomRule>>
    fun observeChatMessages(sessionId: String): Flow<List<ChatMessage>>
    suspend fun addCustomRule(
        question: String,
        answer: String,
        matchMode: RuleMatchMode,
        enabled: Boolean = true
    ): Result<Unit>
    suspend fun updateCustomRule(
        ruleId: String,
        question: String,
        answer: String,
        matchMode: RuleMatchMode,
        enabled: Boolean
    ): Result<Unit>
    suspend fun toggleCustomRule(ruleId: String, enabled: Boolean): Result<Unit>
    suspend fun deleteCustomRule(ruleId: String): Result<Unit>
    suspend fun addChatMessage(
        role: MessageRole,
        text: String,
        source: MessageSource,
        matchedQuestion: String? = null,
        imagePath: String? = null
    ): Result<Unit>
    suspend fun clearChatHistory(): Result<Unit>
}
