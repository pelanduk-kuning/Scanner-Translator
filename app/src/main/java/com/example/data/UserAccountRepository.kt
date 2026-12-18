package com.example.data

import android.content.Context
import com.example.R
import com.example.model.UserAccount
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class UserAccountRepository(
    private val db: FirebaseFirestore
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        Firebase.auth.currentUser?.uid
            ?: throw IllegalStateException("Sesi Google tidak aktif. Silakan masuk kembali.")

    private fun todayDateString(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun observeUserAccount(userId: String): Flow<UserAccount?> {
        val docPath = "users/$userId"
        return db.collection("users")
            .document(userId)
            .snapshots()
            .map { snapshot ->
                if (!snapshot.exists()) {
                    null
                } else {
                    snapshot.toObject(
                        UserAccount::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
            }
            .catch { throwable ->
                val firestoreException = generateSequence(throwable) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreException == null && throwable is CancellationException) {
                    throw throwable
                }
                val errorToLog = firestoreException
                    ?: (throwable as? Exception)
                    ?: RuntimeException(throwable)
                if (Firebase.auth.currentUser?.uid == userId) {
                    handleFirestoreError(errorToLog, OperationType.GET, docPath)
                }
                throw errorToLog
            }
    }

    suspend fun registerAccount(
        email: String,
        fullName: String,
        organization: String,
        preferredTargetLanguage: String,
        photoUrl: String?
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }

        val trimmedEmail = email.trim()
        val trimmedName = fullName.trim()
        val trimmedOrg = organization.trim()
        val trimmedLang = preferredTargetLanguage.trim()
        val trimmedPhotoUrl = photoUrl?.trim()?.takeIf { it.isNotEmpty() && it.length <= 500 }

        val validationError = validateAccountFields(
            email = trimmedEmail,
            fullName = trimmedName,
            organization = trimmedOrg,
            preferredTargetLanguage = trimmedLang
        )
        if (validationError != null) {
            return Result.failure(IllegalArgumentException(validationError))
        }

        val docPath = "users/$uid"
        val docRef = db.collection("users").document(uid)

        return try {
            val existingSnapshot = docRef.get().await()
            if (existingSnapshot.exists()) {
                val updates = mutableMapOf<String, Any>(
                    "fullName" to trimmedName,
                    "organization" to trimmedOrg,
                    "preferredTargetLanguage" to trimmedLang,
                    "registrationCompleted" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (trimmedPhotoUrl != null) {
                    updates["photoUrl"] = trimmedPhotoUrl
                }
                docRef.update(updates).await()
            } else {
                val payload = mapOf(
                    "userId" to uid,
                    "email" to trimmedEmail,
                    "fullName" to trimmedName,
                    "organization" to trimmedOrg.ifBlank { null },
                    "preferredTargetLanguage" to trimmedLang,
                    "registrationCompleted" to true,
                    "photoUrl" to trimmedPhotoUrl,
                    "freeTokens" to INITIAL_FREE_TOKENS,
                    "dailyQuotaLimit" to DAILY_QUOTA_LIMIT,
                    "lastQuotaResetDate" to todayDateString(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateProfile(
        fullName: String,
        organization: String,
        preferredTargetLanguage: String,
        photoUrl: String?
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }

        val trimmedName = fullName.trim()
        val trimmedOrg = organization.trim()
        val trimmedLang = preferredTargetLanguage.trim()
        val trimmedPhotoUrl = photoUrl?.trim()?.takeIf { it.isNotEmpty() && it.length <= 500 }

        val validationError = validateEditableFields(
            fullName = trimmedName,
            organization = trimmedOrg,
            preferredTargetLanguage = trimmedLang
        )
        if (validationError != null) {
            return Result.failure(IllegalArgumentException(validationError))
        }

        val docPath = "users/$uid"
        val updates = mutableMapOf<String, Any>(
            "fullName" to trimmedName,
            "organization" to trimmedOrg,
            "preferredTargetLanguage" to trimmedLang,
            "registrationCompleted" to true,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (trimmedPhotoUrl != null) {
            updates["photoUrl"] = trimmedPhotoUrl
        }

        return try {
            db.collection("users").document(uid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateSavedGlossary(glossary: String): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }

        val trimmed = glossary.trim()
        if (trimmed.length > 2000) {
            return Result.failure(IllegalArgumentException("Daftar istilah khusus maksimal 2.000 karakter."))
        }

        val docPath = "users/$uid"
        val updates = mapOf<String, Any>(
            "savedGlossary" to trimmed,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        return try {
            db.collection("users").document(uid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    /**
     * Mengecek pergantian hari. Jika tanggal reset berbeda dengan hari ini dan saldo
     * di bawah batas harian (5), saldo otomatis diisi ulang ke 5 token gratis.
     */
    suspend fun checkAndResetDailyQuota(): Result<Int> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }

        val docPath = "users/$uid"
        val docRef = db.collection("users").document(uid)
        val today = todayDateString()

        return try {
            val updatedBalance = db.runTransaction { transaction ->
                val snapshot = transaction.get(docRef)
                if (!snapshot.exists()) {
                    return@runTransaction 0
                }

                val dailyLimit = snapshot.getLong("dailyQuotaLimit")?.toInt() ?: DAILY_QUOTA_LIMIT
                val currentTokens = snapshot.getLong("freeTokens")?.toInt() ?: dailyLimit
                val lastResetDate = snapshot.getString("lastQuotaResetDate") ?: ""

                if (lastResetDate != today) {
                    val newTokens = maxOf(currentTokens, dailyLimit)
                    transaction.update(
                        docRef,
                        mapOf(
                            "freeTokens" to newTokens,
                            "lastQuotaResetDate" to today,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    newTokens
                } else {
                    currentTokens
                }
            }.await()
            Result.success(updatedBalance)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    /**
     * Memotong token kuota gratis secara atomik sebelum menerjemahkan dokumen/foto.
     * Otomatis melakukan reset harian terlebih dahulu jika hari telah berganti.
     */
    suspend fun consumeTokens(cost: Int = 1): Result<Int> {
        if (cost <= 0) {
            return Result.failure(IllegalArgumentException("Jumlah pemakaian token tidak valid."))
        }

        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }

        val docPath = "users/$uid"
        val docRef = db.collection("users").document(uid)
        val today = todayDateString()

        return try {
            val remainingBalance = db.runTransaction { transaction ->
                val snapshot = transaction.get(docRef)
                if (!snapshot.exists()) {
                    throw IllegalStateException("Profil akun tidak ditemukan. Silakan lengkapi pendaftaran.")
                }

                val rawTokens = snapshot.getLong("freeTokens")?.toInt() ?: INITIAL_FREE_TOKENS
                val lastResetDate = snapshot.getString("lastQuotaResetDate") ?: ""
                val dailyLimit = snapshot.getLong("dailyQuotaLimit")?.toInt() ?: DAILY_QUOTA_LIMIT

                val availableTokens = if (lastResetDate != today) {
                    maxOf(rawTokens, dailyLimit)
                } else {
                    rawTokens
                }

                if (availableTokens < cost) {
                    throw IllegalStateException(
                        "Kuota token gratis tidak mencukupi (Sisa: $availableTokens, Dibutuhkan: $cost). Silakan coba lagi besok."
                    )
                }

                val newBalance = availableTokens - cost
                val updates = mutableMapOf<String, Any>(
                    "freeTokens" to newBalance,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (lastResetDate != today) {
                    updates["lastQuotaResetDate"] = today
                }

                transaction.update(docRef, updates)
                newBalance
            }.await()

            Result.success(remainingBalance)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    private fun validateAccountFields(
        email: String,
        fullName: String,
        organization: String,
        preferredTargetLanguage: String
    ): String? {
        if (email.length !in 3..254 || !EMAIL_REGEX.matches(email)) {
            return "Alamat email Google tidak valid."
        }
        return validateEditableFields(fullName, organization, preferredTargetLanguage)
    }

    private fun validateEditableFields(
        fullName: String,
        organization: String,
        preferredTargetLanguage: String
    ): String? {
        if (fullName.length < 2) {
            return "Nama lengkap minimal 2 karakter."
        }
        if (fullName.length > 100) {
            return "Nama lengkap maksimal 100 karakter."
        }
        if (organization.length > 100) {
            return "Nama instansi/pekerjaan maksimal 100 karakter."
        }
        if (preferredTargetLanguage.length !in 2..40) {
            return "Pilih bahasa target terjemahan yang valid."
        }
        return null
    }

    companion object {
        private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
        const val INITIAL_FREE_TOKENS = 10
        const val DAILY_QUOTA_LIMIT = 5
    }
}
