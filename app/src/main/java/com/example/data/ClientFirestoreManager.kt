package com.example.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

data class ClientFirebaseConfig(
    val projectId: String,
    val apiKey: String,
    val appId: String,
    val storageBucket: String? = null,
    val messagingSenderId: String? = null
)

sealed class ConfigParseResult {
    data class Valid(val config: ClientFirebaseConfig) : ConfigParseResult()
    data class Invalid(val reason: String) : ConfigParseResult()
}

sealed class FirestoreConnectResult {
    data class Connected(val db: FirebaseFirestore, val config: ClientFirebaseConfig) : FirestoreConnectResult()
    data class Failed(val reason: String, val isRulesIssue: Boolean = false) : FirestoreConnectResult()
}

object ClientFirestoreManager {
    private const val SECONDARY_APP_NAME = "client_project_instance"
    private const val PREFS_FILE_NAME = "secure_client_firebase_prefs"

    private val projectIdRegex = Regex("^[a-z0-9-]{6,30}$")
    private val apiKeyRegex = Regex("^[A-Za-z0-9_\\-]{20,120}$")
    private val appIdRegex = Regex("^[0-9]+:[0-9]+:(android|ios|web):[A-Za-z0-9]+$")

    fun parseJsonConfig(rawText: String?): ConfigParseResult {
        if (rawText.isNullOrBlank()) {
            return ConfigParseResult.Invalid("Clipboard kosong. Salin isi file JSON konfigurasi terlebih dahulu.")
        }

        val startIdx = rawText.indexOf('{')
        val endIdx = rawText.lastIndexOf('}')
        if (startIdx == -1 || endIdx <= startIdx) {
            return ConfigParseResult.Invalid("Format JSON tidak ditemukan.")
        }

        val jsonSlice = rawText.substring(startIdx, endIdx + 1)
        return try {
            val obj = JSONObject(jsonSlice)
            val projectId = obj.optString("projectId").trim()
            val apiKey = obj.optString("apiKey").trim()
            val appId = obj.optString("appId").trim()
            val storageBucket = obj.optString("storageBucket").trim().ifEmpty { null }
            val messagingSenderId = obj.optString("messagingSenderId").trim().ifEmpty { null }

            when {
                !projectIdRegex.matches(projectId) ->
                    ConfigParseResult.Invalid("projectId tidak valid.")
                !apiKeyRegex.matches(apiKey) ->
                    ConfigParseResult.Invalid("apiKey tidak valid.")
                !appIdRegex.matches(appId) ->
                    ConfigParseResult.Invalid("appId tidak valid.")
                else -> ConfigParseResult.Valid(
                    ClientFirebaseConfig(
                        projectId = projectId,
                        apiKey = apiKey,
                        appId = appId,
                        storageBucket = storageBucket,
                        messagingSenderId = messagingSenderId
                    )
                )
            }
        } catch (_: Exception) {
            ConfigParseResult.Invalid("Struktur JSON rusak atau tidak dapat diproses.")
        }
    }

    fun getOrInitFirestore(context: Context, config: ClientFirebaseConfig): FirebaseFirestore {
        val appContext = context.applicationContext
        val existing = FirebaseApp.getApps(appContext).firstOrNull { it.name == SECONDARY_APP_NAME }
        if (existing != null) {
            val opts = existing.options
            val matches = opts.projectId == config.projectId &&
                opts.apiKey == config.apiKey &&
                opts.applicationId == config.appId
            if (matches) {
                return FirebaseFirestore.getInstance(existing)
            }
            existing.delete()
        }

        val builder = FirebaseOptions.Builder()
            .setProjectId(config.projectId)
            .setApiKey(config.apiKey)
            .setApplicationId(config.appId)

        config.storageBucket?.let { builder.setStorageBucket(it) }
        config.messagingSenderId?.let { builder.setGcmSenderId(it) }

        val app = FirebaseApp.initializeApp(
            appContext,
            builder.build(),
            SECONDARY_APP_NAME
        )
        return FirebaseFirestore.getInstance(app)
    }

    suspend fun testConnection(
        context: Context,
        config: ClientFirebaseConfig,
        userId: String
    ): FirestoreConnectResult {
        if (userId.isBlank()) {
            return FirestoreConnectResult.Failed("Sesi pengguna belum aktif.")
        }

        return try {
            val db = getOrInitFirestore(context, config)
            db.collection("users").document(userId).get().await()
            FirestoreConnectResult.Connected(db, config)
        } catch (e: FirebaseFirestoreException) {
            when (e.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED -> FirestoreConnectResult.Failed(
                    reason = "Akses ditolak oleh firestore.rules pada project '${config.projectId}'. Pastikan rules sudah dipasang.",
                    isRulesIssue = true
                )
                FirebaseFirestoreException.Code.NOT_FOUND -> FirestoreConnectResult.Failed(
                    reason = "Database Cloud Firestore belum aktif pada project '${config.projectId}'."
                )
                FirebaseFirestoreException.Code.UNAVAILABLE -> FirestoreConnectResult.Failed(
                    reason = "Jaringan tidak tersedia atau server Firestore sedang tidak dapat dijangkau."
                )
                else -> FirestoreConnectResult.Failed(
                    reason = "Gagal terhubung (${e.code.name})."
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            FirestoreConnectResult.Failed("Terjadi kesalahan saat menginisialisasi koneksi Firestore.")
        }
    }

    fun saveConfigSecurely(context: Context, config: ClientFirebaseConfig) {
        val prefs = encryptedPrefs(context)
        prefs.edit()
            .putString("projectId", config.projectId)
            .putString("apiKey", config.apiKey)
            .putString("appId", config.appId)
            .putString("storageBucket", config.storageBucket)
            .putString("messagingSenderId", config.messagingSenderId)
            .apply()
    }

    fun loadSavedConfig(context: Context): ClientFirebaseConfig? {
        val prefs = encryptedPrefs(context)
        val projectId = prefs.getString("projectId", null) ?: return null
        val apiKey = prefs.getString("apiKey", null) ?: return null
        val appId = prefs.getString("appId", null) ?: return null

        return ClientFirebaseConfig(
            projectId = projectId,
            apiKey = apiKey,
            appId = appId,
            storageBucket = prefs.getString("storageBucket", null),
            messagingSenderId = prefs.getString("messagingSenderId", null)
        )
    }

    fun clearSavedConfig(context: Context) {
        encryptedPrefs(context).edit().clear().apply()
        FirebaseApp.getApps(context).firstOrNull { it.name == SECONDARY_APP_NAME }?.delete()
    }

    private fun encryptedPrefs(context: Context): SharedPreferences {
        val appContext = context.applicationContext
        return try {
            createEncryptedPrefs(appContext)
        } catch (_: Exception) {
            appContext.deleteSharedPreferences(PREFS_FILE_NAME)
            createEncryptedPrefs(appContext)
        }
    }

    private fun createEncryptedPrefs(appContext: Context): SharedPreferences =
        EncryptedSharedPreferences.create(
            appContext,
            PREFS_FILE_NAME,
            MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
}
