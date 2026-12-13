package com.example.auth

import android.content.Context
import android.util.Base64
import android.util.Log
import com.example.data.AdminLockState
import com.example.data.AdminSecurityConfig
import com.example.data.AdminSyncStatus
import com.example.data.OperationType
import com.example.data.handleFirestoreError
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val TAG = "AdminSecurityManager"
private const val ADMIN_EMAIL = "hariyaniutsav213@gmail.com"
private const val CONFIG_COLLECTION = "app_config"
private const val SECURITY_DOC_ID = "admin_security"
private const val LOCAL_PREFS = "crafty_admin_local_security"
private const val KEY_SALT = "salt"
private const val KEY_HASH = "hash"
private const val KEY_ITER = "iterations"
private const val DEFAULT_ITERATIONS = 120_000
private const val SALT_BYTES = 16
private const val HASH_BYTES = 32

class AdminSecurityManager(
    context: Context,
    private val db: FirebaseFirestore?,
    private val auth: FirebaseAuth?
) {
    private val appContext = context.applicationContext
    private val secureRandom = SecureRandom()

    val isCloudConfigured: Boolean
        get() = db != null && auth != null

    fun isSignedInAsAdmin(): Boolean {
        val user = auth?.currentUser ?: return false
        return user.email?.equals(ADMIN_EMAIL, ignoreCase = true) == true
    }

    val isCloudAdminActive: Boolean
        get() = isCloudConfigured && isSignedInAsAdmin()

    fun currentSyncStatus(): AdminSyncStatus {
        val user = auth?.currentUser
        if (!isCloudConfigured || user == null) {
            return AdminSyncStatus.NotSignedIn
        }
        val email = user.email.orEmpty()
        return if (email.equals(ADMIN_EMAIL, ignoreCase = true)) {
            AdminSyncStatus.Synced(email)
        } else {
            AdminSyncStatus.WrongAccount(email)
        }
    }

    suspend fun syncLocalVerifierToCloudIfMissing() {
        if (!isCloudAdminActive) return
        val local = loadLocalVerifier() ?: return
        val uid = auth?.currentUser?.uid ?: return
        try {
            val docRef = db!!.collection(CONFIG_COLLECTION).document(SECURITY_DOC_ID)
            val existing = docRef.get(Source.SERVER).await()
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "salt" to local.first,
                        "passwordHash" to local.second,
                        "iterations" to local.third,
                        "updatedBy" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not sync local verifier to cloud", e)
        }
    }

    suspend fun evaluateLockState(): AdminLockState {
        if (isCloudAdminActive) {
            return try {
                val doc = db!!.collection(CONFIG_COLLECTION)
                    .document(SECURITY_DOC_ID)
                    .get(Source.SERVER)
                    .await()
                if (doc.exists()) {
                    AdminLockState.Locked
                } else {
                    AdminLockState.NeedsInitialSetup
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to inspect admin_security on server; trying cache", e)
                try {
                    val cached = db!!.collection(CONFIG_COLLECTION)
                        .document(SECURITY_DOC_ID)
                        .get(Source.CACHE)
                        .await()
                    if (cached.exists()) AdminLockState.Locked else AdminLockState.NeedsInitialSetup
                } catch (_: Exception) {
                    if (loadLocalVerifier() != null) AdminLockState.Locked else AdminLockState.NeedsInitialSetup
                }
            }
        } else {
            return if (loadLocalVerifier() != null) {
                AdminLockState.Locked
            } else {
                AdminLockState.NeedsInitialSetup
            }
        }
    }

    suspend fun setupInitialPassword(password: String): Result<Unit> {
        val trimmed = password
        if (trimmed.length < 4) {
            return Result.failure(IllegalArgumentException("Password must be at least 4 characters."))
        }
        val (saltB64, hashB64) = hashNewPassword(trimmed)

        if (isCloudAdminActive) {
            val uid = auth?.currentUser?.uid
                ?: return Result.failure(IllegalStateException("Admin must be signed in first."))
            val docPath = "$CONFIG_COLLECTION/$SECURITY_DOC_ID"
            return try {
                val docRef = db!!.collection(CONFIG_COLLECTION).document(SECURITY_DOC_ID)
                val existing = docRef.get(Source.SERVER).await()
                if (existing.exists()) {
                    return Result.failure(
                        IllegalStateException("Admin password is already set. Please enter it to unlock.")
                    )
                }
                val payload = mapOf(
                    "salt" to saltB64,
                    "passwordHash" to hashB64,
                    "iterations" to DEFAULT_ITERATIONS,
                    "updatedBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
                saveLocalVerifier(saltB64, hashB64, DEFAULT_ITERATIONS)
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.CREATE, docPath)
                Result.failure(e)
            }
        } else {
            saveLocalVerifier(saltB64, hashB64, DEFAULT_ITERATIONS)
            return Result.success(Unit)
        }
    }

    suspend fun verifyPassword(candidate: String): Result<Boolean> {
        if (candidate.isEmpty()) return Result.success(false)

        if (isCloudAdminActive) {
            val docPath = "$CONFIG_COLLECTION/$SECURITY_DOC_ID"
            return try {
                val doc = db!!.collection(CONFIG_COLLECTION)
                    .document(SECURITY_DOC_ID)
                    .get()
                    .await()
                val cfg = doc.toObject(AdminSecurityConfig::class.java)
                    ?: return Result.success(false)
                val matched = verifyAgainstVerifier(
                    candidate = candidate,
                    saltB64 = cfg.salt,
                    expectedHashB64 = cfg.passwordHash,
                    iterations = cfg.iterations.coerceIn(100_000, 500_000)
                )
                if (matched) {
                    saveLocalVerifier(cfg.salt, cfg.passwordHash, cfg.iterations.coerceIn(100_000, 500_000))
                }
                Result.success(matched)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.GET, docPath)
                Result.failure(e)
            }
        } else {
            val local = loadLocalVerifier() ?: return Result.success(false)
            val matched = verifyAgainstVerifier(candidate, local.first, local.second, local.third)
            return Result.success(matched)
        }
    }

    suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit> {
        if (newPassword.length < 4) {
            return Result.failure(IllegalArgumentException("New password must be at least 4 characters."))
        }
        val verified = verifyPassword(currentPassword)
        if (verified.isFailure) {
            return Result.failure(verified.exceptionOrNull() ?: IllegalStateException("Verification failed."))
        }
        if (verified.getOrDefault(false) != true) {
            return Result.failure(IllegalArgumentException("Current password is incorrect."))
        }

        val (saltB64, hashB64) = hashNewPassword(newPassword)
        if (isCloudAdminActive) {
            val uid = auth?.currentUser?.uid
                ?: return Result.failure(IllegalStateException("Admin must be signed in."))
            val docPath = "$CONFIG_COLLECTION/$SECURITY_DOC_ID"
            return try {
                val docRef = db!!.collection(CONFIG_COLLECTION).document(SECURITY_DOC_ID)
                val existing = docRef.get().await()
                if (existing.exists()) {
                    docRef.update(
                        mapOf(
                            "salt" to saltB64,
                            "passwordHash" to hashB64,
                            "iterations" to DEFAULT_ITERATIONS,
                            "updatedBy" to uid,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    docRef.set(
                        mapOf(
                            "salt" to saltB64,
                            "passwordHash" to hashB64,
                            "iterations" to DEFAULT_ITERATIONS,
                            "updatedBy" to uid,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
                saveLocalVerifier(saltB64, hashB64, DEFAULT_ITERATIONS)
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, docPath)
                Result.failure(e)
            }
        } else {
            saveLocalVerifier(saltB64, hashB64, DEFAULT_ITERATIONS)
            return Result.success(Unit)
        }
    }

    private suspend fun hashNewPassword(password: String): Pair<String, String> =
        withContext(Dispatchers.Default) {
            val salt = ByteArray(SALT_BYTES)
            secureRandom.nextBytes(salt)
            val hash = pbkdf2HmacSha256(password.toByteArray(Charsets.UTF_8), salt, DEFAULT_ITERATIONS, HASH_BYTES)
            Base64.encodeToString(salt, Base64.NO_WRAP) to Base64.encodeToString(hash, Base64.NO_WRAP)
        }

    private suspend fun verifyAgainstVerifier(
        candidate: String,
        saltB64: String,
        expectedHashB64: String,
        iterations: Int
    ): Boolean = withContext(Dispatchers.Default) {
        try {
            val salt = Base64.decode(saltB64, Base64.NO_WRAP)
            val expected = Base64.decode(expectedHashB64, Base64.NO_WRAP)
            val computed = pbkdf2HmacSha256(
                passwordBytes = candidate.toByteArray(Charsets.UTF_8),
                salt = salt,
                iterations = iterations,
                outputLen = expected.size
            )
            MessageDigest.isEqual(computed, expected)
        } catch (_: Exception) {
            false
        }
    }

    private fun loadLocalVerifier(): Triple<String, String, Int>? {
        val prefs = appContext.getSharedPreferences(LOCAL_PREFS, Context.MODE_PRIVATE)
        val salt = prefs.getString(KEY_SALT, null)
        val hash = prefs.getString(KEY_HASH, null)
        val iter = prefs.getInt(KEY_ITER, DEFAULT_ITERATIONS)
        return if (!salt.isNullOrBlank() && !hash.isNullOrBlank()) {
            Triple(salt, hash, iter)
        } else {
            null
        }
    }

    private fun saveLocalVerifier(saltB64: String, hashB64: String, iterations: Int) {
        appContext.getSharedPreferences(LOCAL_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SALT, saltB64)
            .putString(KEY_HASH, hashB64)
            .putInt(KEY_ITER, iterations)
            .apply()
    }

    /**
     * PBKDF2-HMAC-SHA256 implemented over standard JCE HmacSHA256 so it executes identically
     * on Android API 24+ (unlike SecretKeyFactory PBKDF2WithHmacSHA256 which requires API 26+).
     */
    private fun pbkdf2HmacSha256(
        passwordBytes: ByteArray,
        salt: ByteArray,
        iterations: Int,
        outputLen: Int
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(passwordBytes, "HmacSHA256"))
        val macLen = mac.macLength
        val blocks = (outputLen + macLen - 1) / macLen
        val out = ByteArray(blocks * macLen)
        val intBlock = ByteArray(4)

        for (i in 1..blocks) {
            intBlock[0] = ((i ushr 24) and 0xFF).toByte()
            intBlock[1] = ((i ushr 16) and 0xFF).toByte()
            intBlock[2] = ((i ushr 8) and 0xFF).toByte()
            intBlock[3] = (i and 0xFF).toByte()

            mac.reset()
            mac.update(salt)
            var u = mac.doFinal(intBlock)
            val t = u.copyOf()
            for (c in 2..iterations) {
                mac.reset()
                u = mac.doFinal(u)
                for (j in t.indices) {
                    t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
                }
            }
            System.arraycopy(t, 0, out, (i - 1) * macLen, macLen)
        }
        return out.copyOf(outputLen)
    }
}
