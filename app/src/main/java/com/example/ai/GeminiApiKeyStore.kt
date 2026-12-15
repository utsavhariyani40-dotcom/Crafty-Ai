package com.example.ai

import android.content.Context
import com.example.BuildConfig

private const val GEMINI_PREFS = "crafty_gemini_api_prefs"
private const val KEY_DEVICE_API_KEY = "gemini_api_key_override"
private const val PLACEHOLDER_KEY = "MY_GEMINI_API_KEY"

data class GeminiKeyUiState(
    val hasActiveKey: Boolean = false,
    val hasDeviceOverride: Boolean = false,
    val hasBuildSecretKey: Boolean = false,
    val maskedKey: String = ""
)

class GeminiApiKeyStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        GEMINI_PREFS,
        Context.MODE_PRIVATE
    )

    private fun normalizeKey(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed == PLACEHOLDER_KEY || trimmed.equals("null", ignoreCase = true)) {
            return null
        }
        return trimmed
    }

    fun getBuildSecretKey(): String? = normalizeKey(BuildConfig.GEMINI_API_KEY)

    fun getDeviceOverrideKey(): String? = normalizeKey(prefs.getString(KEY_DEVICE_API_KEY, null))

    fun resolveEffectiveKey(): String? = getDeviceOverrideKey() ?: getBuildSecretKey()

    fun saveDeviceOverrideKey(rawKey: String) {
        val cleaned = normalizeKey(rawKey)
        prefs.edit().apply {
            if (cleaned == null) {
                remove(KEY_DEVICE_API_KEY)
            } else {
                putString(KEY_DEVICE_API_KEY, cleaned)
            }
        }.apply()
    }

    fun clearDeviceOverrideKey() {
        prefs.edit().remove(KEY_DEVICE_API_KEY).apply()
    }

    fun snapshotUiState(): GeminiKeyUiState {
        val deviceKey = getDeviceOverrideKey()
        val buildKey = getBuildSecretKey()
        val activeKey = deviceKey ?: buildKey
        return GeminiKeyUiState(
            hasActiveKey = activeKey != null,
            hasDeviceOverride = deviceKey != null,
            hasBuildSecretKey = buildKey != null,
            maskedKey = activeKey?.let(::maskKey).orEmpty()
        )
    }

    private fun maskKey(key: String): String {
        if (key.length <= 8) return "••••••••"
        return "${key.take(6)}••••${key.takeLast(4)}"
    }
}
