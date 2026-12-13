package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class RuleMatchMode(val title: String, val subtitle: String) {
    SMART(
        title = "Smart AI",
        subtitle = "Matches exact text + similar phrasings & translations via Crafty AI"
    ),
    EXACT(
        title = "Exact",
        subtitle = "Instant custom answer when the question matches (ignores case & punctuation)"
    ),
    CONTAINS(
        title = "Keyword",
        subtitle = "Instant custom answer whenever the message contains this phrase"
    );

    companion object {
        fun fromRaw(raw: String): RuleMatchMode =
            entries.firstOrNull { it.name == raw } ?: SMART
    }
}

enum class MessageRole {
    USER,
    MODEL;

    companion object {
        fun fromRaw(raw: String): MessageRole =
            entries.firstOrNull { it.name == raw } ?: MODEL
    }
}

enum class MessageSource {
    USER,
    RULE,
    AI;

    companion object {
        fun fromRaw(raw: String): MessageSource =
            entries.firstOrNull { it.name == raw } ?: AI
    }
}

@Keep
@IgnoreExtraProperties
data class CustomRule(
    @DocumentId val id: String = "",
    val userId: String = "",
    val authorUid: String = "",
    val question: String = "",
    val answer: String = "",
    val matchMode: String = RuleMatchMode.SMART.name,
    val enabled: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun parsedMatchMode(): RuleMatchMode = RuleMatchMode.fromRaw(matchMode)
}

@Keep
@IgnoreExtraProperties
data class AdminSecurityConfig(
    @DocumentId val id: String = "",
    val salt: String = "",
    val passwordHash: String = "",
    val iterations: Int = 120_000,
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = MessageRole.USER.name,
    val text: String = "",
    val source: String = MessageSource.USER.name,
    val matchedQuestion: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun parsedRole(): MessageRole = MessageRole.fromRaw(role)
    fun parsedSource(): MessageSource = MessageSource.fromRaw(source)
}

sealed interface AdminSyncStatus {
    data object NotSignedIn : AdminSyncStatus
    data class WrongAccount(val email: String) : AdminSyncStatus
    data class Synced(val email: String) : AdminSyncStatus
}

sealed interface AdminLockState {
    data object Checking : AdminLockState
    data object RequiresAdminSignIn : AdminLockState
    data class WrongAccount(val currentEmail: String) : AdminLockState
    data object NeedsInitialSetup : AdminLockState
    data object Locked : AdminLockState
    data class Unlocked(val syncStatus: AdminSyncStatus) : AdminLockState {
        val isCloudSynced: Boolean get() = syncStatus is AdminSyncStatus.Synced
    }
    data class Error(val message: String) : AdminLockState
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
