package com.example.data

import android.content.Context
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

sealed class ClientRegistrationResult {
    data class Success(
        val config: ClientFirebaseConfig,
        val secondaryUid: String,
        val email: String,
        val needsEmailVerification: Boolean = false
    ) : ClientRegistrationResult()

    data class RulesNotReady(
        val config: ClientFirebaseConfig,
        val secondaryUid: String,
        val reason: String
    ) : ClientRegistrationResult()

    data class Failure(
        val reason: String,
        val requiresUserAction: Boolean = false
    ) : ClientRegistrationResult()
}

object ClientRegistrationManager {

    private fun buildInitialUserProfile(
        uid: String,
        email: String,
        fullName: String,
        preferredTargetLanguage: String,
        organization: String?
    ): HashMap<String, Any?> = hashMapOf(
        "userId" to uid,
        "email" to email,
        "fullName" to fullName,
        "organization" to organization,
        "preferredTargetLanguage" to preferredTargetLanguage,
        "registrationCompleted" to true,
        "photoUrl" to null,
        "freeTokens" to 5,
        "dailyQuotaLimit" to 5,
        "lastQuotaResetDate" to null,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    suspend fun registerInClientProject(
        context: Context,
        config: ClientFirebaseConfig,
        email: String,
        password: String,
        fullName: String,
        preferredTargetLanguage: String = "id",
        organization: String? = null,
        sendVerificationEmail: Boolean = true
    ): ClientRegistrationResult {
        val cleanEmail = email.trim()
        val cleanName = fullName.trim()
        val cleanLang = preferredTargetLanguage.trim().ifEmpty { "id" }
        val cleanOrg = organization?.trim()?.ifEmpty { null }

        if (cleanEmail.isEmpty() || !cleanEmail.contains("@")) {
            return ClientRegistrationResult.Failure("Format email tidak valid.", requiresUserAction = true)
        }
        if (password.length < 6) {
            return ClientRegistrationResult.Failure("Password minimal 6 karakter.", requiresUserAction = true)
        }
        if (cleanName.length < 2) {
            return ClientRegistrationResult.Failure("Nama lengkap minimal 2 karakter.", requiresUserAction = true)
        }

        val secondaryAuth = SecondaryAuthFirestoreManager.getSecondaryAuth(context, config)
        var secondaryUid: String? = null

        try {
            val authResult = secondaryAuth.createUserWithEmailAndPassword(cleanEmail, password).await()
            secondaryUid = authResult.user?.uid
        } catch (e: FirebaseAuthException) {
            when (e.errorCode) {
                "ERROR_EMAIL_ALREADY_IN_USE" -> {
                    try {
                        val signInResult = secondaryAuth.signInWithEmailAndPassword(cleanEmail, password).await()
                        secondaryUid = signInResult.user?.uid
                    } catch (_: FirebaseAuthException) {
                        return ClientRegistrationResult.Failure(
                            reason = "Email '$cleanEmail' sudah terdaftar di project '${config.projectId}'. Gunakan email lain atau periksa password Anda.",
                            requiresUserAction = true
                        )
                    }
                }
                "ERROR_OPERATION_NOT_ALLOWED" -> {
                    return ClientRegistrationResult.Failure(
                        reason = "Registrasi Email/Password belum diaktifkan atau diblokir oleh kebijakan keamanan project '${config.projectId}'.",
                        requiresUserAction = true
                    )
                }
                "ERROR_WEAK_PASSWORD" -> {
                    return ClientRegistrationResult.Failure(
                        reason = "Password terlalu lemah menurut aturan keamanan project klien.",
                        requiresUserAction = true
                    )
                }
                "ERROR_TOO_MANY_REQUESTS" -> {
                    return ClientRegistrationResult.Failure(
                        reason = "Terlalu banyak percobaan registrasi. Tunggu beberapa saat atau selesaikan verifikasi keamanan terlebih dahulu.",
                        requiresUserAction = true
                    )
                }
                else -> {
                    return ClientRegistrationResult.Failure(
                        reason = "Registrasi akun di project '${config.projectId}' gagal (${e.errorCode}).",
                        requiresUserAction = true
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return ClientRegistrationResult.Failure(
                reason = "Gagal menghubungi layanan autentikasi project '${config.projectId}'."
            )
        }

        val uid = secondaryUid
            ?: return ClientRegistrationResult.Failure("UID pengguna pada project klien tidak tersedia.")

        var needsVerification = false
        if (sendVerificationEmail) {
            try {
                secondaryAuth.currentUser?.sendEmailVerification()?.await()
                needsVerification = true
            } catch (_: Exception) {
                // Abaikan bila pengiriman email verifikasi tertunda
            }
        }

        val db = ClientFirestoreManager.getOrInitFirestore(context, config)
        val userDocRef = db.collection("users").document(uid)

        try {
            userDocRef.set(
                buildInitialUserProfile(uid, cleanEmail, cleanName, cleanLang, cleanOrg)
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val isDenied = e.localizedMessage?.contains("PERMISSION_DENIED", ignoreCase = true) == true
            if (isDenied) {
                return ClientRegistrationResult.RulesNotReady(
                    config = config,
                    secondaryUid = uid,
                    reason = "Akun dibuat, tetapi akses Firestore ditolak (PERMISSION_DENIED). Pasang firestore.rules terlebih dahulu."
                )
            }
            return ClientRegistrationResult.Failure(
                reason = "Gagal menyimpan data awal pengguna: ${e.localizedMessage}"
            )
        }

        return when (val conn = ClientFirestoreManager.testConnection(context, config, uid)) {
            is FirestoreConnectResult.Connected -> {
                ClientFirestoreManager.saveConfigSecurely(context, config)
                ClientRegistrationResult.Success(
                    config = config,
                    secondaryUid = uid,
                    email = cleanEmail,
                    needsEmailVerification = needsVerification
                )
            }
            is FirestoreConnectResult.Failed -> {
                if (conn.isRulesIssue) {
                    ClientRegistrationResult.RulesNotReady(
                        config = config,
                        secondaryUid = uid,
                        reason = conn.reason
                    )
                } else {
                    ClientRegistrationResult.Failure(reason = conn.reason, requiresUserAction = false)
                }
            }
        }
    }

    suspend fun completeSetupAfterRulesInstalled(
        context: Context,
        config: ClientFirebaseConfig,
        secondaryUid: String,
        email: String,
        fullName: String,
        preferredTargetLanguage: String = "id",
        organization: String? = null
    ): ClientRegistrationResult {
        val cleanEmail = email.trim()
        val cleanName = fullName.trim()
        val cleanLang = preferredTargetLanguage.trim().ifEmpty { "id" }
        val cleanOrg = organization?.trim()?.ifEmpty { null }

        val secondaryAuth = SecondaryAuthFirestoreManager.getSecondaryAuth(context, config)
        val activeUser = secondaryAuth.currentUser

        if (activeUser == null || activeUser.uid != secondaryUid) {
            return ClientRegistrationResult.Failure(
                reason = "Sesi login pada project '${config.projectId}' sudah berakhir. Silakan login kembali.",
                requiresUserAction = true
            )
        }

        val db = ClientFirestoreManager.getOrInitFirestore(context, config)
        val userDocRef = db.collection("users").document(secondaryUid)

        try {
            val snapshot = userDocRef.get().await()
            if (!snapshot.exists()) {
                userDocRef.set(
                    buildInitialUserProfile(secondaryUid, cleanEmail, cleanName, cleanLang, cleanOrg)
                ).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val isDenied = e.localizedMessage?.contains("PERMISSION_DENIED", ignoreCase = true) == true
            if (isDenied) {
                return ClientRegistrationResult.RulesNotReady(
                    config = config,
                    secondaryUid = secondaryUid,
                    reason = "Akses masih ditolak (PERMISSION_DENIED). Pastikan firestore.rules sudah dipublikasikan."
                )
            }
            return ClientRegistrationResult.Failure(
                reason = "Gagal menyiapkan profil di Firestore: ${e.localizedMessage}"
            )
        }

        return when (val conn = ClientFirestoreManager.testConnection(context, config, secondaryUid)) {
            is FirestoreConnectResult.Connected -> {
                ClientFirestoreManager.saveConfigSecurely(context, config)
                ClientRegistrationResult.Success(
                    config = config,
                    secondaryUid = secondaryUid,
                    email = cleanEmail,
                    needsEmailVerification = !activeUser.isEmailVerified
                )
            }
            is FirestoreConnectResult.Failed -> {
                if (conn.isRulesIssue) {
                    ClientRegistrationResult.RulesNotReady(
                        config = config,
                        secondaryUid = secondaryUid,
                        reason = conn.reason
                    )
                } else {
                    ClientRegistrationResult.Failure(reason = conn.reason, requiresUserAction = false)
                }
            }
        }
    }
}
