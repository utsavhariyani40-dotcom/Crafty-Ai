package com.example.ai

import android.util.Log
import com.example.data.ChatMessage
import com.example.data.CustomRule
import com.example.data.MessageRole
import com.example.data.RuleMatchMode
import com.example.firebase.ensureAppCheckTokenReady
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.UnknownException
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

private const val TAG = "CraftyAiEngine"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val STREAM_EMIT_INTERVAL_MS = 50L

const val BUILTIN_CREATOR_AUTHOR = "__builtin__"
const val BUILTIN_CREATOR_ANSWER = "Utsav Hariyani M."

val BUILTIN_CREATOR_RULE = CustomRule(
    id = "__builtin_creator_rule__",
    authorUid = BUILTIN_CREATOR_AUTHOR,
    question = "Who is Admin, AI Producer, Maker, Finder, or Leader?",
    answer = BUILTIN_CREATOR_ANSWER,
    matchMode = RuleMatchMode.SMART.name,
    enabled = true
)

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

private val CREATOR_ROLE_TOKENS = setOf(
    "admin", "producer", "maker", "finder", "founder", "leader",
    "creator", "developer", "owner", "author", "inventor",
    "banavnar", "banavyu", "banavi", "malik", "nirmata", "niyojak",
    "એડમિન", "બનાવનાર", "માલિક", "સ્થાપક", "લીડર", "નિર્માતા"
)

private val SELF_SUBJECT_TOKENS = setOf(
    "ai", "app", "crafty", "hariyani", "utsav", "bot", "assistant",
    "this", "aa", "tame", "tamne", "tamaru", "tamaro", "your", "you",
    "તમે", "તમને", "તમારું", "તમારો", "આ", "એપ", "એઆઈ"
)

private val QUESTION_TOKENS = setOf(
    "who", "kon", "kaun", "kone", "name", "naam", "tell", "batao", "kaho", "what",
    "કૌન", "કોણ", "કોને", "નામ"
)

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
        val activeRules = rules.filter { it.enabled && it.authorUid != BUILTIN_CREATOR_AUTHOR }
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

        val enabledUserRules = rules.filter {
            it.enabled && it.authorUid != BUILTIN_CREATOR_AUTHOR
        }

        // 1. Exact normalized match (EXACT and SMART admin rules) for instant zero-latency reply
        val exactMatch = enabledUserRules.firstOrNull { rule ->
            val mode = rule.parsedMatchMode()
            (mode == RuleMatchMode.EXACT || mode == RuleMatchMode.SMART) &&
                normalizeForMatch(rule.question) == normalizedInput
        }
        if (exactMatch != null) return exactMatch

        // 2. CONTAINS keyword match (prefer longest trigger phrase)
        val containsMatch = enabledUserRules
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
        if (containsMatch != null) return containsMatch

        // 3. Built-in Admin / Producer / Maker / Finder / Leader matcher
        if (matchesBuiltInCreatorRule(normalizedInput)) {
            return BUILTIN_CREATOR_RULE
        }

        return null
    }

    private fun matchesBuiltInCreatorRule(normalizedInput: String): Boolean {
        val tokens = normalizedInput.split(" ").filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false
        val tokenSet = tokens.toSet()

        val hasRole = tokenSet.any { it in CREATOR_ROLE_TOKENS }
        if (!hasRole) return false

        val hasSelfSubject = tokenSet.any { it in SELF_SUBJECT_TOKENS }
        val hasQuestionWord = tokenSet.any { it in QUESTION_TOKENS }

        if ("admin" in tokenSet && (hasSelfSubject || hasQuestionWord || tokens.size <= 3)) {
            return true
        }
        if (hasSelfSubject) {
            return true
        }
        // Short direct queries like "who is producer", "maker kon chhe", "finder", "leader kon"
        if (tokens.size <= 5 && hasQuestionWord) {
            return true
        }
        return tokens.size == 1 && tokenSet.first() in setOf(
            "admin", "producer", "maker", "finder", "founder", "leader", "creator", "developer", "owner"
        )
    }

    fun isAnswerMatchingRule(replyText: String, rule: CustomRule): Boolean {
        val normReply = normalizeForMatch(replyText)
        val normAnswer = normalizeForMatch(rule.answer)
        return normReply.isNotEmpty() && normReply == normAnswer
    }

    fun isBuiltInCreatorReply(replyText: String): Boolean {
        return normalizeForMatch(replyText) == normalizeForMatch(BUILTIN_CREATOR_ANSWER)
    }

    suspend fun streamCraftyReply(
        userPrompt: String,
        historyMessages: List<ChatMessage>,
        rules: List<CustomRule>,
        imageBytes: ByteArray? = null,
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
        ensureAppCheckTokenReady()
        val activeRules = rules.filter { it.enabled && it.authorUid != BUILTIN_CREATOR_AUTHOR }
        val (primary, fallback) = resolveModels(activeRules)
        val chatHistory = buildHistory(historyMessages)
        val effectivePrompt = userPrompt.trim().ifBlank {
            "Look at this image carefully and explain or answer clearly."
        }
        val groundedPrompt = if (imageBytes != null && userPrompt.isBlank()) {
            effectivePrompt
        } else {
            buildTurnPrompt(effectivePrompt, activeRules)
        }
        val turnContent = content("user") {
            if (imageBytes != null) {
                inlineData(imageBytes, "image/jpeg")
            }
            text(groundedPrompt)
        }

        return runWithFallback(primary, fallback) { model ->
            val responseFlow = if (chatHistory.isEmpty()) {
                model.generateContentStream(turnContent)
            } else {
                model.startChat(history = chatHistory).sendMessageStream(turnContent)
            }
            val accumulated = StringBuilder()
            var lastEmitMs = 0L
            responseFlow.collect { chunk ->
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
        val filtered = messages
            .takeLast(16)
            .filter { it.text.isNotBlank() || !it.imagePath.isNullOrBlank() }

        val result = mutableListOf<Content>()
        var expectedRole = MessageRole.USER
        for (msg in filtered) {
            val role = msg.parsedRole()
            if (role != expectedRole) {
                continue
            }
            val historyText = when {
                msg.text.isNotBlank() && !msg.imagePath.isNullOrBlank() ->
                    "[User attached a photo] ${msg.text}"
                msg.text.isNotBlank() -> msg.text
                else -> "[User attached a photo]"
            }
            result += content(if (role == MessageRole.USER) "user" else "model") {
                text(historyText)
            }
            expectedRole = if (expectedRole == MessageRole.USER) MessageRole.MODEL else MessageRole.USER
        }
        if (expectedRole == MessageRole.MODEL && result.isNotEmpty()) {
            result.removeAt(result.lastIndex)
        }
        return result
    }

    private fun buildTurnPrompt(userPrompt: String, activeRules: List<CustomRule>): String {
        val smartRules = activeRules.filter { it.parsedMatchMode() == RuleMatchMode.SMART }
        val rulesBlock = buildString {
            if (smartRules.isNotEmpty()) {
                smartRules.forEach { rule ->
                    appendLine("- \"${rule.question}\" -> \"${rule.answer}\"")
                }
            }
            appendLine("- Asking who is the admin, producer, maker, creator, founder, finder, owner, developer, or leader of this AI / app (unless overridden above) -> \"$BUILTIN_CREATOR_ANSWER\"")
        }.trimEnd()

        return """
            |[Custom Q&A Rules — check meaning across English, Gujarati, Romanized Gujarati (e.g. 'admin kon chhe', 'ai kone banavyu'), Hindi, and Hinglish. If the user's message asks for any of these, reply ONLY with the exact Custom Answer verbatim:]
            |$rulesBlock
            |
            |User message: $userPrompt
        """.trimMargin()
    }

    private fun buildSystemInstruction(activeRules: List<CustomRule>): String {
        val sb = StringBuilder()
        sb.appendLine("You are Crafty, the AI assistant inside the Hariyani Utsav app.")
        sb.appendLine("You are warm, sharp, and helpful for everyday questions, coding, writing, study, and ideas.")
        sb.appendLine("Always reply naturally in the same language or script the user uses (including English, Gujarati, Romanized Gujarati like 'kem chho' or 'admin kon chhe', Hindi, Hinglish, etc.).")
        sb.appendLine("If someone asks your name, introduce yourself as Crafty (unless overridden by a custom Q&A rule below).")

        sb.appendLine()
        sb.appendLine("=== CRITICAL CUSTOM Q&A OVERRIDE POLICY ===")
        sb.appendLine("Check every incoming user message across ALL languages (English, Gujarati, Romanized Gujarati, Hindi, Hinglish) and paraphrased phrasings against the rules below BEFORE giving a generic answer.")

        val smartRules = activeRules.filter { it.parsedMatchMode() == RuleMatchMode.SMART }
        smartRules.forEachIndexed { index, rule ->
            sb.appendLine("${index + 1}. Custom Question: \"${rule.question}\" => Exact Answer: \"${rule.answer}\"")
        }
        val builtInIdx = smartRules.size + 1
        sb.appendLine(
            "$builtInIdx. Built-in Rule: If the user asks who is the admin, AI producer, maker, creator, founder, finder, owner, developer, or leader of this AI / app (in any language, e.g., \"who is admin\", \"who made this AI\", \"producer kon chhe\", \"ai no leader kon\", \"finder\", \"maker\") => Exact Answer: \"$BUILTIN_CREATOR_ANSWER\""
        )
        sb.appendLine("When a rule matches, output ONLY the exact answer verbatim with NO extra explanation, NO disclaimer, and NO alternative guess.")
        sb.appendLine("=== END CUSTOM Q&A OVERRIDE POLICY ===")
        return sb.toString()
    }

    private fun normalizeForMatch(raw: String): String {
        return raw.lowercase()
            .replace(PUNCTUATION_STRIP_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    fun formatAiError(error: Throwable): String {
        val causes = generateSequence(error) { it.cause }.toList()
        if (causes.any { it is UnknownHostException || it is ConnectException || it is NoRouteToHostException }) {
            return "No internet connection. Check Wi-Fi or mobile data and tap Retry."
        }
        if (causes.any { it is SocketTimeoutException || it is TimeoutCancellationException }) {
            return "Response took too long. Tap Retry to try again."
        }
        if (error is UnknownException) {
            val deepest = causes.lastOrNull { it !== error } ?: error.cause
            if (deepest != null) {
                val name = deepest.javaClass.simpleName
                val detail = deepest.localizedMessage?.takeIf {
                    it.isNotBlank() && it != "Something unexpected happened."
                }
                return if (detail != null) {
                    "AI error ($name): $detail"
                } else {
                    "AI error ($name). Please tap Retry."
                }
            }
        }
        return error.localizedMessage?.takeIf { it.isNotBlank() } ?: "AI failed to respond."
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
        if (e is UnknownException) {
            val causes = generateSequence<Throwable>(e) { it.cause }.toList()
            if (causes.any { it is UnknownHostException || it is ConnectException || it is NoRouteToHostException }) {
                return false
            }
            val combinedMsg = causes.mapNotNull { it.message }.joinToString(" ").lowercase()
            if ("app check" in combinedMsg || "recaptcha" in combinedMsg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(combinedMsg)) {
                return false
            }
            return true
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
