package com.example.firebase

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import com.example.R
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.security.MessageDigest

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"
private const val APP_CHECK_FETCH_TIMEOUT_MS = 25_000L

@Volatile
private var lastAppCheckErrorDetail: String? = null

private fun getApkSha1Prefix(context: Context): String {
    return try {
        val pm = context.packageManager
        val certBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
            @Suppress("DEPRECATION")
            info.signatures?.firstOrNull()?.toByteArray()
        } ?: return "unknown"
        val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
        digest.take(4).joinToString("") { "%02X".format(it) }
    } catch (_: Exception) {
        "unknown"
    }
}

private fun resolveRecaptchaSiteKey(context: Context): String? {
    val resId = context.resources.getIdentifier(
        RECAPTCHA_SITE_KEY_RES,
        "string",
        context.packageName
    )
    if (resId != 0) {
        val value = context.getString(resId)
        if (value.isNotBlank()) return value
    }
    return try {
        context.getString(R.string.recaptcha_site_key).takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)

            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit() is required before installing DebugAppCheckProviderFactory.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(TAG, "App Check debug secret configured successfully.")
            } else {
                Log.w(TAG, "No debug token found in Intent extra.")
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            Log.d(TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            val siteKey = resolveRecaptchaSiteKey(context)
            if (!siteKey.isNullOrBlank()) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                )
                Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
            } else {
                Log.e(TAG, "recaptcha_site_key string resource not found or blank.")
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

/**
 * Ensures a valid Firebase App Check token is available before Firebase AI Logic's
 * internal 10-second HeaderProvider timeout runs. Avoids calling getAppCheckToken(true)
 * back-to-back on failure so Firebase App Check's RetryManager does not mask the real
 * underlying error with "Too many attempts.".
 */
suspend fun ensureAppCheckTokenReady() {
    if (BuildConfig.DEBUG) return

    val app = FirebaseApp.getInstance()
    val siteKey = resolveRecaptchaSiteKey(app.applicationContext)
    if (siteKey.isNullOrBlank()) {
        throw IllegalStateException("Missing recaptcha_site_key configuration in APK.")
    }

    val appCheck = FirebaseAppCheck.getInstance(app)
    try {
        val token = withTimeout(APP_CHECK_FETCH_TIMEOUT_MS) {
            appCheck.getAppCheckToken(false).await()
        }
        if (token.token.isBlank()) {
            throw IllegalStateException("App Check returned an empty token.")
        }
        lastAppCheckErrorDetail = null
    } catch (e: TimeoutCancellationException) {
        val msg = "App Check verification timed out. Check your internet connection and tap Retry."
        lastAppCheckErrorDetail = msg
        throw IllegalStateException(msg, e)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "App Check token fetch failed", e)
        val rawDetail = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "unknown error"
        val certTag = getApkSha1Prefix(app.applicationContext)
        val isBackoffError = rawDetail.contains("Too many attempts", ignoreCase = true)
        val surfacedMessage = if (isBackoffError && !lastAppCheckErrorDetail.isNullOrBlank()) {
            lastAppCheckErrorDetail!!
        } else {
            "App Check error (${e.javaClass.simpleName}) [$certTag]: $rawDetail".also {
                lastAppCheckErrorDetail = it
            }
        }
        throw IllegalStateException(surfacedMessage, e)
    }
}
