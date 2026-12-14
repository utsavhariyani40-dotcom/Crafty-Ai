package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.ChatMessage
import com.example.data.CraftyDataSource
import com.example.data.CustomRule
import com.example.data.MessageRole
import com.example.data.MessageSource
import com.example.data.RuleMatchMode
import com.google.firebase.Timestamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Date
import java.util.UUID

@Entity(tableName = "local_custom_rules")
data class LocalCustomRuleEntity(
    @PrimaryKey val id: String,
    val profileKey: String,
    val question: String,
    val answer: String,
    val matchMode: String,
    val enabled: Boolean,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

@Entity(tableName = "local_chat_messages")
data class LocalChatMessageEntity(
    @PrimaryKey val id: String,
    val profileKey: String,
    val role: String,
    val text: String,
    val source: String,
    val matchedQuestion: String?,
    val imagePath: String? = null,
    val createdAtMillis: Long
)

@Dao
interface LocalCraftyDao {
    @Query("SELECT * FROM local_custom_rules WHERE profileKey = :profileKey ORDER BY createdAtMillis DESC")
    fun observeRules(profileKey: String): Flow<List<LocalCustomRuleEntity>>

    @Query("SELECT * FROM local_custom_rules WHERE profileKey = :profileKey ORDER BY createdAtMillis DESC")
    suspend fun getRulesOnce(profileKey: String): List<LocalCustomRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRule(rule: LocalCustomRuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRules(rules: List<LocalCustomRuleEntity>)

    @Query("DELETE FROM local_custom_rules WHERE profileKey = :profileKey")
    suspend fun deleteAllRulesForProfile(profileKey: String)

    @Transaction
    suspend fun replaceRulesForProfile(profileKey: String, rules: List<LocalCustomRuleEntity>) {
        deleteAllRulesForProfile(profileKey)
        if (rules.isNotEmpty()) {
            insertRules(rules)
        }
    }

    @Query(
        "UPDATE local_custom_rules SET question = :question, answer = :answer, " +
            "matchMode = :matchMode, enabled = :enabled, updatedAtMillis = :updatedAtMillis " +
            "WHERE id = :ruleId AND profileKey = :profileKey"
    )
    suspend fun updateRule(
        ruleId: String,
        profileKey: String,
        question: String,
        answer: String,
        matchMode: String,
        enabled: Boolean,
        updatedAtMillis: Long
    )

    @Query(
        "UPDATE local_custom_rules SET enabled = :enabled, updatedAtMillis = :updatedAtMillis " +
            "WHERE id = :ruleId AND profileKey = :profileKey"
    )
    suspend fun toggleRule(
        ruleId: String,
        profileKey: String,
        enabled: Boolean,
        updatedAtMillis: Long
    )

    @Query("DELETE FROM local_custom_rules WHERE id = :ruleId AND profileKey = :profileKey")
    suspend fun deleteRule(ruleId: String, profileKey: String)

    @Query("SELECT EXISTS(SELECT 1 FROM local_custom_rules WHERE id = :ruleId AND profileKey = :profileKey)")
    suspend fun ruleExists(ruleId: String, profileKey: String): Boolean

    @Query("SELECT * FROM local_chat_messages WHERE profileKey = :profileKey ORDER BY createdAtMillis ASC")
    fun observeMessages(profileKey: String): Flow<List<LocalChatMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: LocalChatMessageEntity)

    @Query("DELETE FROM local_chat_messages WHERE profileKey = :profileKey")
    suspend fun clearMessages(profileKey: String)
}

@Database(
    entities = [LocalCustomRuleEntity::class, LocalChatMessageEntity::class],
    version = 2,
    exportSchema = false
)
abstract class CraftyLocalDatabase : RoomDatabase() {
    abstract fun localCraftyDao(): LocalCraftyDao

    companion object {
        @Volatile
        private var instance: CraftyLocalDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_chat_messages ADD COLUMN imagePath TEXT")
            }
        }

        fun getInstance(context: Context): CraftyLocalDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CraftyLocalDatabase::class.java,
                    "crafty_local_db"
                ).addMigrations(MIGRATION_1_2).build().also { instance = it }
            }
        }
    }
}

class LocalCraftyRepository(
    private val dao: LocalCraftyDao,
    private val profileKey: String
) : CraftyDataSource {

    override fun observeCustomRules(sessionId: String): Flow<List<CustomRule>> =
        dao.observeRules(sessionId).map { list ->
            list.map { entity ->
                CustomRule(
                    id = entity.id,
                    userId = entity.profileKey,
                    question = entity.question,
                    answer = entity.answer,
                    matchMode = entity.matchMode,
                    enabled = entity.enabled,
                    createdAt = Timestamp(Date(entity.createdAtMillis)),
                    updatedAt = Timestamp(Date(entity.updatedAtMillis))
                )
            }
        }

    override fun observeChatMessages(sessionId: String): Flow<List<ChatMessage>> =
        dao.observeMessages(sessionId).map { list ->
            list.map { entity ->
                ChatMessage(
                    id = entity.id,
                    userId = entity.profileKey,
                    role = entity.role,
                    text = entity.text,
                    source = entity.source,
                    matchedQuestion = entity.matchedQuestion,
                    imagePath = entity.imagePath,
                    createdAt = Timestamp(Date(entity.createdAtMillis))
                )
            }
        }

    override suspend fun addCustomRule(
        question: String,
        answer: String,
        matchMode: RuleMatchMode,
        enabled: Boolean
    ): Result<Unit> = try {
        val cleanQuestion = question.trim()
        val cleanAnswer = answer.trim()
        require(cleanQuestion.length in 1..300) { "Question must be between 1 and 300 characters." }
        require(cleanAnswer.length in 1..2000) { "Answer must be between 1 and 2000 characters." }
        val now = System.currentTimeMillis()
        dao.insertRule(
            LocalCustomRuleEntity(
                id = UUID.randomUUID().toString(),
                profileKey = profileKey,
                question = cleanQuestion,
                answer = cleanAnswer,
                matchMode = matchMode.name,
                enabled = enabled,
                createdAtMillis = now,
                updatedAtMillis = now
            )
        )
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun updateCustomRule(
        ruleId: String,
        question: String,
        answer: String,
        matchMode: RuleMatchMode,
        enabled: Boolean
    ): Result<Unit> = try {
        val cleanQuestion = question.trim()
        val cleanAnswer = answer.trim()
        require(ruleId.isNotBlank()) { "Rule ID cannot be blank." }
        require(cleanQuestion.length in 1..300) { "Question must be between 1 and 300 characters." }
        require(cleanAnswer.length in 1..2000) { "Answer must be between 1 and 2000 characters." }
        dao.updateRule(
            ruleId = ruleId,
            profileKey = profileKey,
            question = cleanQuestion,
            answer = cleanAnswer,
            matchMode = matchMode.name,
            enabled = enabled,
            updatedAtMillis = System.currentTimeMillis()
        )
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun toggleCustomRule(ruleId: String, enabled: Boolean): Result<Unit> = try {
        require(ruleId.isNotBlank()) { "Rule ID cannot be blank." }
        dao.toggleRule(
            ruleId = ruleId,
            profileKey = profileKey,
            enabled = enabled,
            updatedAtMillis = System.currentTimeMillis()
        )
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun deleteCustomRule(ruleId: String): Result<Unit> = try {
        require(ruleId.isNotBlank()) { "Rule ID cannot be blank." }
        dao.deleteRule(ruleId = ruleId, profileKey = profileKey)
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun addChatMessage(
        role: MessageRole,
        text: String,
        source: MessageSource,
        matchedQuestion: String?,
        imagePath: String?
    ): Result<Unit> = try {
        val cleanText = text.trim().take(16000)
        val cleanMatched = matchedQuestion?.trim()?.takeIf { it.isNotBlank() }?.take(300)
        val cleanImagePath = imagePath?.trim()?.takeIf { it.isNotBlank() }
        require(cleanText.isNotEmpty() || cleanImagePath != null) {
            "Message text or image cannot be empty."
        }
        dao.insertMessage(
            LocalChatMessageEntity(
                id = UUID.randomUUID().toString(),
                profileKey = profileKey,
                role = role.name,
                text = cleanText,
                source = source.name,
                matchedQuestion = cleanMatched,
                imagePath = cleanImagePath,
                createdAtMillis = System.currentTimeMillis()
            )
        )
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun clearChatHistory(): Result<Unit> = try {
        dao.clearMessages(profileKey)
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}
