package com.example.data

import android.content.Context
import com.example.R
import com.example.model.TranslationHistoryItem
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class TranslationHistoryRepository(
    private val db: FirebaseFirestore
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        Firebase.auth.currentUser?.uid
            ?: throw IllegalStateException("Masuk dengan Google Mail untuk menyinkronkan riwayat terjemahan.")

    fun observeHistory(userId: String): Flow<List<TranslationHistoryItem>> {
        val path = "users/$userId/translations"
        return db.collection("users")
            .document(userId)
            .collection("translations")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(50)
            .snapshots()
            .map { snapshot ->
                snapshot.documents.mapNotNull { doc ->
                    doc.toObject(
                        TranslationHistoryItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
            }
            .catch { throwable ->
                val firestoreException = (throwable as? FirebaseFirestoreException)
                    ?: (throwable.cause as? FirebaseFirestoreException)
                val errorToLog = firestoreException
                    ?: (throwable as? Exception)
                    ?: RuntimeException(throwable)
                handleFirestoreError(errorToLog, OperationType.LIST, path)
                throw errorToLog
            }
    }

    suspend fun saveTranslation(
        fileName: String,
        sourceLanguage: String,
        targetLanguage: String,
        pageCount: Int,
        translatedPageRange: String,
        translatedText: String,
        preservedNouns: List<String>
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }

        val safeFileName = fileName.trim().ifBlank { "Dokumen_Terjemahan.pdf" }.take(200)
        val safeSource = sourceLanguage.trim().ifBlank { "Auto-Detect" }.take(40)
        val safeTarget = targetLanguage.trim().ifBlank { "Indonesian" }.take(40)
        val safePages = pageCount.coerceIn(1, 500)
        val safeRange = translatedPageRange.trim().ifBlank { "Hal 1" }.take(40)
        val safeText = translatedText.trim()
            .ifBlank { "(Teks terjemahan tidak ditemukan pada halaman ini)" }
            .take(14_800)
        val safeNouns = preservedNouns
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(40)

        val collectionRef = db.collection("users")
            .document(uid)
            .collection("translations")
        val docRef = collectionRef.document()
        val docPath = "users/$uid/translations/${docRef.id}"

        val payload = mutableMapOf<String, Any>(
            "userId" to uid,
            "fileName" to safeFileName,
            "sourceLanguage" to safeSource,
            "targetLanguage" to safeTarget,
            "pageCount" to safePages,
            "translatedPageRange" to safeRange,
            "translatedText" to safeText,
            "favorite" to false,
            "createdAt" to FieldValue.serverTimestamp()
        )
        if (safeNouns.isNotEmpty()) {
            payload["preservedNouns"] = safeNouns
        }

        return try {
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteTranslation(translationId: String): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (translationId.isBlank() || translationId.length > 128) {
            return Result.failure(IllegalArgumentException("ID riwayat tidak valid."))
        }

        val docPath = "users/$uid/translations/$translationId"
        return try {
            db.collection("users")
                .document(uid)
                .collection("translations")
                .document(translationId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleFavorite(translationId: String, favorite: Boolean): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (translationId.isBlank() || translationId.length > 128) {
            return Result.failure(IllegalArgumentException("ID riwayat tidak valid."))
        }

        val docPath = "users/$uid/translations/$translationId"
        return try {
            db.collection("users")
                .document(uid)
                .collection("translations")
                .document(translationId)
                .update("favorite", favorite)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }
}
