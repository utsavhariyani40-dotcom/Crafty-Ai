package com.example.ai

import android.util.Log
import com.example.data.ChatMessage
import com.example.data.CustomRule
import com.example.data.MessageRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets

private const val TAG = "CraftyAiEngine"
private const val GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val CONNECT_TIMEOUT_MS = 15_000
private const val READ_TIMEOUT_MS = 35_000
private const val STREAM_EMIT_INTERVAL_MS = 50L

const val BUILTIN_CREATOR_AUTHOR = "__builtin__"
const val BUILTIN_CREATOR_ANSWER = "Utsav Hariyani M."

val BUILTIN_CREATOR_RULE = CustomRule(
    id = "__builtin_creator_rule__",
    authorUid = BUILTIN_CREATOR_AUTHOR,
    question = "Who is Admin, AI Producer, Maker, Finder, or Leader?",
    answer = BUILTIN_CREATOR_ANSWER,
    matchMode = com.example.data.RuleMatchMode.SMART.name,
    enabled = true
)

private val TRANSIENT_HTTP_STATUS_CODES = setOf(404, 429, 500, 502, 503, 504)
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

class GeminiApiException(
    val statusCode: Int,
    override val message: String
) : Exception(message)

class CraftyAiEngine(
    private val apiKeyStore: GeminiApiKeyStore
) {

    fun matchLocalRule(userInput: String, rules: List<CustomRule>): CustomRule? {
        val normalizedInput = normalizeForMatch(userInput)
        if (normalizedInput.isEmpty()) return null

        val enabledUserRules = rules.filter {
            it.enabled && it.authorUid != BUILTIN_CREATOR_AUTHOR
        }

        // 1. Exact normalized match (EXACT and SMART admin rules) for instant zero-latency reply
        val exactMatch = enabledUserRules.firstOrNull { rule ->
            val mode = rule.parsedMatchMode()
            (mode == com.example.data.RuleMatchMode.EXACT || mode == com.example.data.RuleMatchMode.SMART) &&
                normalizeForMatch(rule.question) == normalizedInput
        }
        if (exactMatch != null) return exactMatch

        // 2. CONTAINS keyword match (prefer longest trigger phrase)
        val containsMatch = enabledUserRules
            .filter { it.parsedMatchMode() == com.example.data.RuleMatchMode.CONTAINS }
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
        onChunk: (String) -> Unit
    ): String {
        val apiKey = apiKeyStore.resolveEffectiveKey()
            ?: throw IllegalStateException(
                "Gemini API key is not set. Open Admin Panel to add your Gemini API key, or set GEMINI_API_KEY in GitHub / AI Studio Secrets."
            )

        val activeRules = rules.filter { it.enabled && it.authorUid != BUILTIN_CREATOR_AUTHOR }
        val systemInstructionText = buildSystemInstruction(activeRules)
        val contents = buildContentsPayload(historyMessages, buildTurnPrompt(userPrompt, activeRules))

        return runWithFallback(
            primaryAttempt = {
                streamModelRequest(
                    apiKey = apiKey,
                    modelName = PRIMARY_MODEL,
                    thinkingLevel = "LOW",
                    systemInstructionText = systemInstructionText,
                    contents = contents,
                    onChunk = onChunk
                )
            },
            fallbackAttempt = {
                streamModelRequest(
                    apiKey = apiKey,
                    modelName = FALLBACK_MODEL,
                    thinkingLevel = "MINIMAL",
                    systemInstructionText = systemInstructionText,
                    contents = contents,
                    onChunk = onChunk
                )
            }
        )
    }

    private suspend fun streamModelRequest(
        apiKey: String,
        modelName: String,
        thinkingLevel: String,
        systemInstructionText: String,
        contents: JSONArray,
        onChunk: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val endpoint = "$GEMINI_BASE_URL/$modelName:streamGenerateContent?alt=sse"
        val requestBody = JSONObject().apply {
            put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemInstructionText))
                )
            )
            put("contents", contents)
            put(
                "generationConfig",
                JSONObject().put(
                    "thinkingConfig",
                    JSONObject().put("thinkingLevel", thinkingLevel)
                )
            )
        }.toString()

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("x-goog-api-key", apiKey)
        }

        try {
            conn.outputStream.use { out ->
                out.write(requestBody.toByteArray(StandardCharsets.UTF_8))
                out.flush()
            }

            val statusCode = conn.responseCode
            if (statusCode !in 200..299) {
                val rawError = conn.errorStream?.use { stream ->
                    stream.bufferedReader(StandardCharsets.UTF_8).readText()
                }.orEmpty()
                val parsedMessage = extractApiErrorMessage(rawError, statusCode)
                throw GeminiApiException(statusCode, parsedMessage)
            }

            val accumulated = StringBuilder()
            var lastEmitMs = 0L
            val eventData = StringBuilder()

            BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { reader ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) {
                        if (eventData.isNotEmpty()) {
                            val payload = eventData.toString().trim()
                            eventData.setLength(0)
                            val chunkText = extractSseChunkText(payload)
                            if (!chunkText.isNullOrEmpty()) {
                                accumulated.append(chunkText)
                                val now = System.currentTimeMillis()
                                if (lastEmitMs == 0L || now - lastEmitMs >= STREAM_EMIT_INTERVAL_MS) {
                                    lastEmitMs = now
                                    withContext(Dispatchers.Main) {
                                        onChunk(accumulated.toString())
                                    }
                                }
                            }
                        }
                    } else if (line.startsWith("data:")) {
                        val slice = line.removePrefix("data:").trimStart()
                        if (slice == "[DONE]") {
                            eventData.setLength(0)
                            break
                        }
                        if (eventData.isNotEmpty()) eventData.append('\n')
                        eventData.append(slice)
                    }
                }
            }

            if (eventData.isNotEmpty()) {
                val chunkText = extractSseChunkText(eventData.toString().trim())
                if (!chunkText.isNullOrEmpty()) {
                    accumulated.append(chunkText)
                }
            }

            val finalOutput = accumulated.toString()
            if (finalOutput.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    onChunk(finalOutput)
                }
            }
            finalOutput
        } finally {
            conn.disconnect()
        }
    }

    private fun extractSseChunkText(jsonPayload: String): String? {
        if (jsonPayload.isBlank() || jsonPayload == "[DONE]") return null
        val root = try {
            JSONObject(jsonPayload)
        } catch (_: Exception) {
            return null
        }

        val errorObj = root.optJSONObject("error")
        if (errorObj != null) {
            val code = errorObj.optInt("code", 500)
            val msg = errorObj.optString("message").ifBlank { "Gemini API error ($code)" }
            throw GeminiApiException(code, msg)
        }

        val candidates = root.optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null
        val first = candidates.optJSONObject(0) ?: return null
        val contentObj = first.optJSONObject("content") ?: return null
        val parts = contentObj.optJSONArray("parts") ?: return null

        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought", false)) continue
            val text = part.optString("text", "")
            if (text.isNotEmpty()) {
                sb.append(text)
            }
        }
        return sb.toString().takeIf { it.isNotEmpty() }
    }

    private fun extractApiErrorMessage(rawBody: String, statusCode: Int): String {
        val parsed = try {
            JSONObject(rawBody).optJSONObject("error")?.optString("message")
        } catch (_: Exception) {
            null
        }
        if (!parsed.isNullOrBlank()) {
            return when (statusCode) {
                400, 401, 403 -> "Invalid Gemini API key or access denied ($statusCode): $parsed"
                429 -> "Gemini API rate limit reached (429). Wait a moment and tap Retry."
                else -> "Gemini API error ($statusCode): $parsed"
            }
        }
        return when (statusCode) {
            400, 401, 403 -> "Invalid Gemini API key ($statusCode). Check your key in Admin Panel."
            429 -> "Gemini API rate limit reached (429). Wait a moment and tap Retry."
            503, 504 -> "Gemini server is temporarily busy ($statusCode). Tap Retry."
            else -> "Gemini API error ($statusCode)."
        }
    }

    private fun buildContentsPayload(
        historyMessages: List<ChatMessage>,
        currentUserPrompt: String
    ): JSONArray {
        val filtered = historyMessages
            .takeLast(16)
            .filter { it.text.isNotBlank() }

        val turns = mutableListOf<Pair<String, String>>()
        var expectedRole = MessageRole.USER
        for (msg in filtered) {
            val role = msg.parsedRole()
            if (role != expectedRole) continue
            val roleName = if (role == MessageRole.USER) "user" else "model"
            turns += roleName to msg.text
            expectedRole = if (expectedRole == MessageRole.USER) MessageRole.MODEL else MessageRole.USER
        }
        if (expectedRole == MessageRole.MODEL && turns.isNotEmpty()) {
            turns.removeAt(turns.lastIndex)
        }
        turns += "user" to currentUserPrompt

        return JSONArray().apply {
            for ((roleName, textValue) in turns) {
                put(
                    JSONObject().apply {
                        put("role", roleName)
                        put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", textValue))
                        )
                    }
                )
            }
        }
    }

    private fun buildTurnPrompt(userPrompt: String, activeRules: List<CustomRule>): String {
        val smartRules = activeRules.filter { it.parsedMatchMode() == com.example.data.RuleMatchMode.SMART }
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

        val smartRules = activeRules.filter { it.parsedMatchMode() == com.example.data.RuleMatchMode.SMART }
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
        return error.localizedMessage?.takeIf { it.isNotBlank() } ?: "AI failed to respond."
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is SocketTimeoutException) return true
        if (e is GeminiApiException) {
            return e.statusCode in TRANSIENT_HTTP_STATUS_CODES
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primaryAttempt: suspend () -> T,
        fallbackAttempt: suspend () -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { primaryAttempt() }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error (${e.message}); falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { fallbackAttempt() }
    }
}
