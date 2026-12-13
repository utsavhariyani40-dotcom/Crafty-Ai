package com.example.ai

import android.util.Log
import com.example.data.ChatMessage
import com.example.data.CustomRule
import com.example.data.MessageRole
import com.example.data.RuleMatchMode
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

private const val TAG = "CraftyAiEngine"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val STREAM_EMIT_INTERVAL_MS = 50L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

private val PUNCTUATION_STRIP_REGEX = Regex("[?!.,।\"'`~:;]+")
private val WHITESPACE_REGEX = Regex("\\s+")

class CraftyAiEngine {

    private var cachedSignature: String? = null
    private var cachedPrimary: GenerativeModel? = null
    private var cachedFallback: GenerativeModel? = null

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        systemInstructionText: String
    ): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(systemInstructionText)
            }
        )

    private fun resolveModels(rules: List<CustomRule>): Pair<GenerativeModel, GenerativeModel> {
        val activeRules = rules.filter { it.enabled }
        val signature = activeRules.joinToString("|") {
            "${it.id}:${it.question}:${it.answer}:${it.matchMode}"
        }
        val currentPrimary = cachedPrimary
        val currentFallback = cachedFallback
        if (cachedSignature == signature && currentPrimary != null && currentFallback != null) {
            return currentPrimary to currentFallback
        }
        val systemPrompt = buildSystemInstruction(activeRules)
        val primary = createModel(PRIMARY_MODEL, ThinkingLevel.LOW, systemPrompt)
        val fallback = createModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, systemPrompt)
        cachedSignature = signature
        cachedPrimary = primary
        cachedFallback = fallback
        return primary to fallback
    }

    fun matchLocalRule(userInput: String, rules: List<CustomRule>): CustomRule? {
        val normalizedInput = normalizeForMatch(userInput)
        if (normalizedInput.isEmpty()) return null

        val enabledRules = rules.filter { it.enabled }

        // 1. Exact normalized match (EXACT and SMART rules) for instant zero-latency reply
        val exactMatch = enabledRules.firstOrNull { rule ->
            val mode = rule.parsedMatchMode()
            (mode == RuleMatchMode.EXACT || mode == RuleMatchMode.SMART) &&
                normalizeForMatch(rule.question) == normalizedInput
        }
        if (exactMatch != null) return exactMatch

        // 2. CONTAINS keyword match (prefer longest trigger phrase)
        return enabledRules
            .filter { it.parsedMatchMode() == RuleMatchMode.CONTAINS }
            .mapNotNull { rule ->
                val normQ = normalizeForMatch(rule.question)
                if (normQ.isNotEmpty() && normalizedInput.contains(normQ)) {
                    rule to normQ.length
                } else {
                    null
                }
            }
            .maxByOrNull { it.second }
            ?.first
    }

    fun isAnswerMatchingRule(replyText: String, rule: CustomRule): Boolean {
        val normReply = normalizeForMatch(replyText)
        val normAnswer = normalizeForMatch(rule.answer)
        return normReply.isNotEmpty() && normReply == normAnswer
    }

    suspend fun streamCraftyReply(
        userPrompt: String,
        historyMessages: List<ChatMessage>,
        rules: List<CustomRule>,
        onChunk: (String) -> Unit
    ): String {
        val firebaseReady = try {
            FirebaseApp.getInstance()
            true
        } catch (_: IllegalStateException) {
            false
        }
        if (!firebaseReady) {
            throw IllegalStateException(
                "Firebase is not configured in this APK build (missing google-services.json). " +
                    "Rebuild with GOOGLE_SERVICES_JSON set in GitHub Secrets."
            )
        }
        val activeRules = rules.filter { it.enabled }
        val (primary, fallback) = resolveModels(activeRules)
        val chatHistory = buildHistory(historyMessages)
        val groundedPrompt = buildTurnPrompt(userPrompt, activeRules)

        return runWithFallback(primary, fallback) { model ->
            val chat = model.startChat(history = chatHistory)
            val accumulated = StringBuilder()
            var lastEmitMs = 0L
            chat.sendMessageStream(groundedPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    val now = System.currentTimeMillis()
                    if (lastEmitMs == 0L || now - lastEmitMs >= STREAM_EMIT_INTERVAL_MS) {
                        lastEmitMs = now
                        onChunk(accumulated.toString())
                    }
                }
            }
            val finalOutput = accumulated.toString()
            if (finalOutput.isNotEmpty()) {
                onChunk(finalOutput)
            }
            finalOutput
        }
    }

    private fun buildHistory(messages: List<ChatMessage>): List<Content> {
        return messages
            .takeLast(16)
            .filter { it.text.isNotBlank() }
            .map { msg ->
                val roleName = when (msg.parsedRole()) {
                    MessageRole.USER -> "user"
                    MessageRole.MODEL -> "model"
                }
                content(roleName) {
                    text(msg.text)
                }
            }
    }

    private fun buildTurnPrompt(userPrompt: String, activeRules: List<CustomRule>): String {
        val smartRules = activeRules.filter { it.parsedMatchMode() == RuleMatchMode.SMART }
        if (smartRules.isEmpty()) return userPrompt
        val rulesList = smartRules.joinToString("\n") { rule ->
            "- \"${rule.question}\" -> \"${rule.answer}\""
        }
        return """
            |[Custom Q&A Rules — check meaning across English, Gujarati, Romanized Gujarati (e.g. 'admin kon chhe' = 'Who is admin'), Hindi, and Hinglish. If the user's message asks for any of these, reply ONLY with the exact Custom Answer verbatim:]
            |$rulesList
            |
            |User message: $userPrompt
        """.trimMargin()
    }

    private fun buildSystemInstruction(activeRules: List<CustomRule>): String {
        val sb = StringBuilder()
        sb.appendLine("You are Crafty, the user's personal AI assistant.")
        sb.appendLine("You are warm, sharp, and helpful for everyday questions, coding, writing, study, and ideas.")
        sb.appendLine("Always reply naturally in the same language or script the user uses (including English, Gujarati, Romanized Gujarati like 'kem chho' or 'admin kon chhe', Hindi, Hinglish, etc.).")
        sb.appendLine("If someone asks your name, introduce yourself as Crafty (unless overridden by a custom Q&A rule below).")

        val smartRules = activeRules.filter { it.parsedMatchMode() == RuleMatchMode.SMART }
        if (smartRules.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("=== CRITICAL CUSTOM Q&A OVERRIDE POLICY ===")
            sb.appendLine("The user has defined Custom Q&A pairs below.")
            sb.appendLine("Before generating any normal answer, ALWAYS compare the intent of the user's message across ALL languages (English, Gujarati, Romanized Gujarati, Hindi, Hinglish) and paraphrased phrasings against every Custom Question below.")
            sb.appendLine("Example: If a custom question is \"Who is admin\" -> \"Hariyani Utsav\", and the user asks \"admin kon chhe\", \"kon chhe admin\", \"who's admin\", or \"एडमिन कौन है\", the meaning matches! You MUST output ONLY \"Hariyani Utsav\" (the exact custom answer) verbatim, with NO extra explanation, NO disclaimer, and NO alternative guess.")
            smartRules.forEachIndexed { index, rule ->
                sb.appendLine("${index + 1}. Custom Question: \"${rule.question}\" => Exact Answer: \"${rule.answer}\"")
            }
            sb.appendLine("=== END CUSTOM Q&A OVERRIDE POLICY ===")
        }
        return sb.toString()
    }

    private fun normalizeForMatch(raw: String): String {
        return raw.lowercase()
            .replace(PUNCTUATION_STRIP_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }
}
