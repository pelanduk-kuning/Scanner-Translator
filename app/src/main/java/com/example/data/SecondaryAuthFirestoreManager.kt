package com.example.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

sealed class SecondaryAuthResult {
    data class Ready(
        val uid: String,
        val email: String,
        val isNewAccount: Boolean
    ) : SecondaryAuthResult()

    data class Failed(
        val reason: String,
        val requiresUserAction: Boolean = false
    ) : SecondaryAuthResult()
}

object SecondaryAuthFirestoreManager {
    private const val SECONDARY_APP_NAME = "client_project_instance"
    private const val SESSION_PREFS_NAME = "secondary_session_prefs"

    fun getSecondaryAuth(context: Context, config: ClientFirebaseConfig): FirebaseAuth {
        val secondaryApp = FirebaseApp.getApps(context).firstOrNull { it.name == SECONDARY_APP_NAME }
            ?: run {
                ClientFirestoreManager.getOrInitFirestore(context, config)
                FirebaseApp.getApps(context).first { it.name == SECONDARY_APP_NAME }
            }
        return FirebaseAuth.getInstance(secondaryApp)
    }

    suspend fun ensureSecondaryAuthenticated(
        context: Context,
        config: ClientFirebaseConfig,
        email: String,
        password: String?,
        allowCreateIfMissing: Boolean = true
    ): SecondaryAuthResult {
        val cleanEmail = email.trim()
        if (cleanEmail.isEmpty()) {
            return SecondaryAuthResult.Failed("Email tidak boleh kosong.")
        }

        val auth = getSecondaryAuth(context, config)

        auth.currentUser?.let { activeUser ->
            if (activeUser.email.equals(cleanEmail, ignoreCase = true)) {
                saveSecondaryMetadata(context, config.projectId, activeUser.uid, cleanEmail)
                return SecondaryAuthResult.Ready(
                    uid = activeUser.uid,
                    email = cleanEmail,
                    isNewAccount = false
                )
            }
        }

        if (password.isNullOrBlank()) {
            return SecondaryAuthResult.Failed(
                reason = "Sesi pada project '${config.projectId}' belum aktif dan password tidak tersedia.",
                requiresUserAction = true
            )
        }

        return try {
            val signInResult = auth.signInWithEmailAndPassword(cleanEmail, password).await()
            val uid = signInResult.user?.uid
                ?: return SecondaryAuthResult.Failed("UID pengguna pada project klien tidak ditemukan.")

            saveSecondaryMetadata(context, config.projectId, uid, cleanEmail)
            SecondaryAuthResult.Ready(uid = uid, email = cleanEmail, isNewAccount = false)
        } catch (e: FirebaseAuthException) {
            when (e.errorCode) {
                "ERROR_USER_NOT_FOUND" -> {
                    if (!allowCreateIfMissing) {
                        return SecondaryAuthResult.Failed(
                            reason = "Akun '$cleanEmail' belum terdaftar di project '${config.projectId}'.",
                            requiresUserAction = true
                        )
                    }
                    try {
                        val createdResult = auth.createUserWithEmailAndPassword(cleanEmail, password).await()
                        val createdUid = createdResult.user?.uid
                            ?: return SecondaryAuthResult.Failed("Gagal membuat akun baru pada project klien.")

                        saveSecondaryMetadata(context, config.projectId, createdUid, cleanEmail)
                        SecondaryAuthResult.Ready(
                            uid = createdUid,
                            email = cleanEmail,
                            isNewAccount = true
                        )
                    } catch (createEx: FirebaseAuthException) {
                        SecondaryAuthResult.Failed(
                            reason = "Gagal mendaftarkan akun di project klien (${createEx.errorCode}).",
                            requiresUserAction = true
                        )
                    }
                }
                "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL" -> {
                    SecondaryAuthResult.Failed(
                        reason = "Email atau password tidak sesuai untuk project '${config.projectId}'.",
                        requiresUserAction = true
                    )
                }
                else -> {
                    SecondaryAuthResult.Failed(
                        reason = "Autentikasi project klien gagal (${e.errorCode})."
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            SecondaryAuthResult.Failed("Gagal memproses autentikasi pada project klien.")
        }
    }

    suspend fun prepareAndVerifyClientFirestore(
        context: Context,
        config: ClientFirebaseConfig,
        email: String,
        password: String?,
        fullName: String,
        preferredTargetLanguage: String = "id",
        organization: String? = null,
        allowCreateIfMissing: Boolean = true
    ): FirestoreConnectResult {
        val authResult = ensureSecondaryAuthenticated(
            context = context,
            config = config,
            email = email,
            password = password,
            allowCreateIfMissing = allowCreateIfMissing
        )

        if (authResult is SecondaryAuthResult.Failed) {
            return FirestoreConnectResult.Failed(
                reason = authResult.reason,
                isRulesIssue = false
            )
        }

        val ready = authResult as SecondaryAuthResult.Ready
        val db = ClientFirestoreManager.getOrInitFirestore(context, config)

        try {
            val userDocRef = db.collection("users").document(ready.uid)

            if (ready.isNewAccount) {
                val payload = hashMapOf<String, Any?>(
                    "userId" to ready.uid,
                    "email" to ready.email,
                    "fullName" to fullName.trim(),
                    "organization" to organization?.trim()?.ifEmpty { null },
                    "preferredTargetLanguage" to preferredTargetLanguage.trim(),
                    "registrationCompleted" to true,
                    "photoUrl" to null,
                    "freeTokens" to 5,
                    "dailyQuotaLimit" to 5,
                    "lastQuotaResetDate" to null,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                userDocRef.set(payload).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return FirestoreConnectResult.Failed(
                reason = "Gagal menyiapkan profil awal di Firestore project '${config.projectId}': ${e.localizedMessage}",
                isRulesIssue = e.localizedMessage?.contains("PERMISSION_DENIED", ignoreCase = true) == true
            )
        }

        return ClientFirestoreManager.testConnection(
            context = context,
            config = config,
            userId = ready.uid
        )
    }

    private fun saveSecondaryMetadata(
        context: Context,
        projectId: String,
        secondaryUid: String,
        email: String
    ) {
        encryptedSessionPrefs(context).edit()
            .putString("secondary_project_id", projectId)
            .putString("secondary_uid", secondaryUid)
            .putString("secondary_email", email)
            .apply()
    }

    fun getSavedSecondaryUid(context: Context): String? =
        encryptedSessionPrefs(context).getString("secondary_uid", null)

    fun signOutSecondary(context: Context) {
        FirebaseApp.getApps(context)
            .firstOrNull { it.name == SECONDARY_APP_NAME }
            ?.let { FirebaseAuth.getInstance(it).signOut() }
        encryptedSessionPrefs(context).edit().clear().apply()
    }

    private fun encryptedSessionPrefs(context: Context): SharedPreferences {
        val appContext = context.applicationContext
        return try {
            createEncryptedSessionPrefs(appContext)
        } catch (_: Exception) {
            appContext.deleteSharedPreferences(SESSION_PREFS_NAME)
            createEncryptedSessionPrefs(appContext)
        }
    }

    private fun createEncryptedSessionPrefs(appContext: Context): SharedPreferences =
        EncryptedSharedPreferences.create(
            appContext,
            SESSION_PREFS_NAME,
            MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
}
