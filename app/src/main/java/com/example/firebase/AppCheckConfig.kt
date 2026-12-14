package com.example.firebase

import android.content.Context
import android.content.Intent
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

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"
private const val APP_CHECK_FETCH_TIMEOUT_MS = 20_000L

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
 * internal 10-second HeaderProvider timeout runs. In Release builds, warms up reCAPTCHA
 * and surfaces the underlying App Check error instead of letting the SDK send a dummy token.
 */
suspend fun ensureAppCheckTokenReady() {
    if (BuildConfig.DEBUG) return

    val app = FirebaseApp.getInstance()
    val siteKey = resolveRecaptchaSiteKey(app.applicationContext)
        ?: throw IllegalStateException("Missing recaptcha_site_key configuration in APK.")

    val appCheck = FirebaseAppCheck.getInstance(app)
    val firstAttempt = try {
        val token = withTimeout(APP_CHECK_FETCH_TIMEOUT_MS) {
            appCheck.getAppCheckToken(false).await()
        }
        if (token.token.isBlank()) {
            Result.failure(IllegalStateException("App Check returned an empty token."))
        } else {
            Result.success(token)
        }
    } catch (e: TimeoutCancellationException) {
        Result.failure(e)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    if (firstAttempt.isSuccess) return

    val firstError = firstAttempt.exceptionOrNull()
    Log.w(TAG, "Initial App Check token failed; retrying with forceRefresh=true", firstError)
    appCheck.installAppCheckProviderFactory(
        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
    )

    try {
        val refreshed = withTimeout(APP_CHECK_FETCH_TIMEOUT_MS) {
            appCheck.getAppCheckToken(true).await()
        }
        if (refreshed.token.isBlank()) {
            throw IllegalStateException("App Check returned an empty refreshed token.")
        }
    } catch (e: TimeoutCancellationException) {
        throw IllegalStateException(
            "App Check verification timed out. Check your internet connection and tap Retry.",
            e
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val detail = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "unknown error"
        throw IllegalStateException(
            "App Check attestation error (${e.javaClass.simpleName}): $detail",
            e
        )
    }
}
