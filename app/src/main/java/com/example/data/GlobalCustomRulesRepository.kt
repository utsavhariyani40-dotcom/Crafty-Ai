package com.example.data

import com.example.data.local.LocalCraftyDao
import com.example.data.local.LocalCustomRuleEntity
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.Date
import java.util.UUID

private const val GLOBAL_RULES_COLLECTION = "global_custom_rules"
private const val GLOBAL_CACHE_PROFILE_KEY = "__global_cache__"

class GlobalCustomRulesRepository(
    private val db: FirebaseFirestore?,
    private val auth: FirebaseAuth?,
    private val cacheDao: LocalCraftyDao
) {
    private val cacheScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun observeGlobalRules(): Flow<List<CustomRule>> {
        if (db == null) {
            return observeLocalCachedRules()
        }

        return db.collection(GLOBAL_RULES_COLLECTION)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    CustomRule::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .onEach { rules ->
                cacheScope.launch {
                    val now = System.currentTimeMillis()
                    val entities = rules.map { rule ->
                        LocalCustomRuleEntity(
                            id = rule.id,
                            profileKey = GLOBAL_CACHE_PROFILE_KEY,
                            question = rule.question,
                            answer = rule.answer,
                            matchMode = rule.matchMode,
                            enabled = rule.enabled,
                            createdAtMillis = rule.createdAt?.toDate()?.time ?: now,
                            updatedAtMillis = rule.updatedAt?.toDate()?.time ?: now
                        )
                    }
                    cacheDao.replaceRulesForProfile(GLOBAL_CACHE_PROFILE_KEY, entities)
                }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val exceptionToLog = firestoreError ?: (error as? Exception)
                if (exceptionToLog != null) {
                    handleFirestoreError(exceptionToLog, OperationType.LIST, GLOBAL_RULES_COLLECTION)
                }
                throw error
            }
    }

    private fun observeLocalCachedRules(): Flow<List<CustomRule>> =
        cacheDao.observeRules(GLOBAL_CACHE_PROFILE_KEY).map { list ->
            list.map { entity ->
                CustomRule(
                    id = entity.id,
                    authorUid = entity.profileKey,
                    question = entity.question,
                    answer = entity.answer,
                    matchMode = entity.matchMode,
                    enabled = entity.enabled,
                    createdAt = Timestamp(Date(entity.createdAtMillis)),
                    updatedAt = Timestamp(Date(entity.updatedAtMillis))
                )
            }
        }

    suspend fun addGlobalRule(
        question: String,
        answer: String,
        matchMode: RuleMatchMode,
        enabled: Boolean = true
    ): Result<Unit> {
        val cleanQuestion = question.trim()
        val cleanAnswer = answer.trim()
        var docPath = GLOBAL_RULES_COLLECTION
        return try {
            require(cleanQuestion.length in 1..300) {
                "Question must be between 1 and 300 characters."
            }
            require(cleanAnswer.length in 1..2000) {
                "Answer must be between 1 and 2000 characters."
            }
            if (db == null) {
                val now = System.currentTimeMillis()
                cacheDao.insertRule(
                    LocalCustomRuleEntity(
                        id = UUID.randomUUID().toString(),
                        profileKey = GLOBAL_CACHE_PROFILE_KEY,
                        question = cleanQuestion,
                        answer = cleanAnswer,
                        matchMode = matchMode.name,
                        enabled = enabled,
                        createdAtMillis = now,
                        updatedAtMillis = now
                    )
                )
                return Result.success(Unit)
            }

            val uid = auth?.currentUser?.uid
                ?: throw IllegalStateException("Admin must sign in with Google to publish global Q&As.")
            val docRef = db.collection(GLOBAL_RULES_COLLECTION).document()
            docPath = docRef.path
            val payload = mapOf(
                "authorUid" to uid,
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

    suspend fun updateGlobalRule(
        ruleId: String,
        question: String,
        answer: String,
        matchMode: RuleMatchMode,
        enabled: Boolean
    ): Result<Unit> {
        val cleanQuestion = question.trim()
        val cleanAnswer = answer.trim()
        val docPath = "$GLOBAL_RULES_COLLECTION/$ruleId"
        return try {
            require(ruleId.isNotBlank()) { "Rule ID cannot be blank." }
            require(cleanQuestion.length in 1..300) {
                "Question must be between 1 and 300 characters."
            }
            require(cleanAnswer.length in 1..2000) {
                "Answer must be between 1 and 2000 characters."
            }
            if (db == null) {
                cacheDao.updateRule(
                    ruleId = ruleId,
                    profileKey = GLOBAL_CACHE_PROFILE_KEY,
                    question = cleanQuestion,
                    answer = cleanAnswer,
                    matchMode = matchMode.name,
                    enabled = enabled,
                    updatedAtMillis = System.currentTimeMillis()
                )
                return Result.success(Unit)
            }

            auth?.currentUser?.uid
                ?: throw IllegalStateException("Admin must sign in with Google to update global Q&As.")
            db.collection(GLOBAL_RULES_COLLECTION).document(ruleId)
                .update(
                    mapOf(
                        "question" to cleanQuestion,
                        "answer" to cleanAnswer,
                        "matchMode" to matchMode.name,
                        "enabled" to enabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleGlobalRule(ruleId: String, enabled: Boolean): Result<Unit> {
        val docPath = "$GLOBAL_RULES_COLLECTION/$ruleId"
        return try {
            require(ruleId.isNotBlank()) { "Rule ID cannot be blank." }
            if (db == null) {
                cacheDao.toggleRule(
                    ruleId = ruleId,
                    profileKey = GLOBAL_CACHE_PROFILE_KEY,
                    enabled = enabled,
                    updatedAtMillis = System.currentTimeMillis()
                )
                return Result.success(Unit)
            }

            auth?.currentUser?.uid
                ?: throw IllegalStateException("Admin must sign in with Google to toggle global Q&As.")
            db.collection(GLOBAL_RULES_COLLECTION).document(ruleId)
                .update(
                    mapOf(
                        "enabled" to enabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteGlobalRule(ruleId: String): Result<Unit> {
        val docPath = "$GLOBAL_RULES_COLLECTION/$ruleId"
        return try {
            require(ruleId.isNotBlank()) { "Rule ID cannot be blank." }
            if (db == null) {
                cacheDao.deleteRule(ruleId = ruleId, profileKey = GLOBAL_CACHE_PROFILE_KEY)
                return Result.success(Unit)
            }

            auth?.currentUser?.uid
                ?: throw IllegalStateException("Admin must sign in with Google to delete global Q&As.")
            db.collection(GLOBAL_RULES_COLLECTION).document(ruleId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
