package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class CraftyRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) : CraftyDataSource {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Crafty data.")
    }

    override fun observeCustomRules(sessionId: String): Flow<List<CustomRule>> = flow {
        val uid = requireUserId()
        check(uid == sessionId) { "Signed-in user mismatch for custom rules." }
        val path = "users/$uid/custom_rules"
        emitAll(
            db.collection("users").document(uid).collection("custom_rules")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CustomRule::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override fun observeChatMessages(sessionId: String): Flow<List<ChatMessage>> = flow {
        val uid = requireUserId()
        check(uid == sessionId) { "Signed-in user mismatch for chat messages." }
        val path = "users/$uid/chat_messages"
        emitAll(
            db.collection("users").document(uid).collection("chat_messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override suspend fun addCustomRule(
        question: String,
        answer: String,
        matchMode: RuleMatchMode,
        enabled: Boolean
    ): Result<Unit> {
        val cleanQuestion = question.trim()
        val cleanAnswer = answer.trim()
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/custom_rules"
        return try {
            require(cleanQuestion.length in 1..300) {
                "Question must be between 1 and 300 characters."
            }
            require(cleanAnswer.length in 1..2000) {
                "Answer must be between 1 and 2000 characters."
            }
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("custom_rules").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "question" to cleanQuestion,
                "answer" to cleanAnswer,
                "matchMode" to matchMode.name,
                "enabled" to enabled,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun updateCustomRule(
        ruleId: String,
        question: String,
        answer: String,
        matchMode: RuleMatchMode,
        enabled: Boolean
    ): Result<Unit> {
        val cleanQuestion = question.trim()
        val cleanAnswer = answer.trim()
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/custom_rules/$ruleId"
        return try {
            require(ruleId.isNotBlank()) { "Rule ID cannot be blank." }
            require(cleanQuestion.length in 1..300) {
                "Question must be between 1 and 300 characters."
            }
            require(cleanAnswer.length in 1..2000) {
                "Answer must be between 1 and 2000 characters."
            }
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("custom_rules").document(ruleId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "question" to cleanQuestion,
                    "answer" to cleanAnswer,
                    "matchMode" to matchMode.name,
                    "enabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun toggleCustomRule(ruleId: String, enabled: Boolean): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/custom_rules/$ruleId"
        return try {
            require(ruleId.isNotBlank()) { "Rule ID cannot be blank." }
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("custom_rules").document(ruleId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "enabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteCustomRule(ruleId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/custom_rules/$ruleId"
        return try {
            require(ruleId.isNotBlank()) { "Rule ID cannot be blank." }
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("custom_rules").document(ruleId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun addChatMessage(
        role: MessageRole,
        text: String,
        source: MessageSource,
        matchedQuestion: String?
    ): Result<Unit> {
        val cleanText = text.trim().take(16000)
        val cleanMatched = matchedQuestion?.trim()?.takeIf { it.isNotBlank() }?.take(300)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/chat_messages"
        return try {
            require(cleanText.isNotEmpty()) { "Message text cannot be empty." }
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("chat_messages").document()
            docPath = docRef.path
            val payload = buildMap<String, Any> {
                put("userId", uid)
                put("role", role.name)
                put("text", cleanText)
                put("source", source.name)
                if (cleanMatched != null) {
                    put("matchedQuestion", cleanMatched)
                }
                put("createdAt", FieldValue.serverTimestamp())
            }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun clearChatHistory(): Result<Unit> {
        var colPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/chat_messages"
        return try {
            val uid = requireUserId()
            val collectionRef = db.collection("users").document(uid).collection("chat_messages")
            colPath = collectionRef.path
            val snapshot = collectionRef.get().await()
            val docs = snapshot.documents
            docs.chunked(450).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, colPath)
            Result.failure(e)
        }
    }
}
