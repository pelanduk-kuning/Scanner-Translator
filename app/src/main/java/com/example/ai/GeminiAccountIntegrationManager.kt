package com.example.ai

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.example.data.DailyTokenQuotaManager
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "GeminiAccountSync"

enum class GeminiAccountIntegrationStatus {
    UNLINKED,
    CONNECTING,
    CONNECTED,
    OFFLINE_FALLBACK,
    ERROR
}

data class LinkedGeminiGoogleAccount(
    val userId: String,
    val email: String,
    val fullName: String,
    val linkedAtMillis: Long,
    val lastActiveMillis: Long
)

data class GeminiAccountIntegrationState(
    val status: GeminiAccountIntegrationStatus = GeminiAccountIntegrationStatus.UNLINKED,
    val activeUserId: String? = null,
    val activeEmail: String? = null,
    val activeDisplayName: String? = null,
    val activeModelLabel: String = "Gemini 4 Hydrogen",
    val lastVerifiedMillis: Long? = null,
    val statusMessage: String = "Masuk dengan Google Mail untuk integrasi otomatis Gemini AI.",
    val linkedAccounts: List<LinkedGeminiGoogleAccount> = emptyList()
)

/**
 * Coordinates automatic Gemini AI (Firebase AI Logic) integration with registered Google Mail
 * accounts. Binds per-account daily token quotas, remembers registered Google Mail profiles
 * on the device (metadata only, zero secrets/tokens), and runs live Firebase Auth + Gemini AI
 * health verification.
 */
class GeminiAccountIntegrationManager internal constructor(
    private val prefs: SharedPreferences,
    private val quotaManager: DailyTokenQuotaManager,
    private val aiRepositoryProvider: () -> GeminiPdfTranslatorRepository = { GeminiPdfTranslatorRepository() }
) {
    private val lock = Any()
    private val aiRepository: GeminiPdfTranslatorRepository by lazy { aiRepositoryProvider() }

    private val _state = MutableStateFlow(
        GeminiAccountIntegrationState(
            linkedAccounts = loadLinkedAccounts()
        )
    )
    val state: StateFlow<GeminiAccountIntegrationState> = _state.asStateFlow()

    /**
     * Automatically binds [userId] / [email] to Gemini AI and its dedicated per-account quota,
     * persists the account in the device's linked Google Mail registry, and verifies live
     * Firebase Auth + Gemini AI connectivity when online.
     */
    suspend fun bindAndAutoIntegrate(
        userId: String,
        email: String,
        fullName: String,
        isOnline: Boolean,
        forceReverify: Boolean = false
    ) {
        val cleanUid = userId.trim()
        val cleanEmail = email.trim()
        val cleanName = fullName.trim().ifBlank { cleanEmail.substringBefore('@') }
        if (cleanUid.isBlank() || cleanEmail.isBlank()) return

        val current = _state.value
        val alreadyVerifiedForSameUser = !forceReverify &&
            current.activeUserId == cleanUid &&
            current.activeEmail.equals(cleanEmail, ignoreCase = true) &&
            current.status == GeminiAccountIntegrationStatus.CONNECTED

        val updatedAccounts = withContext(Dispatchers.IO) {
            quotaManager.setActiveAccount(cleanUid, cleanEmail)
            recordLinkedAccount(
                userId = cleanUid,
                email = cleanEmail,
                fullName = cleanName
            )
        }

        if (alreadyVerifiedForSameUser) {
            _state.update {
                it.copy(
                    activeDisplayName = cleanName,
                    linkedAccounts = updatedAccounts
                )
            }
            return
        }

        if (!isOnline) {
            _state.value = GeminiAccountIntegrationState(
                status = GeminiAccountIntegrationStatus.OFFLINE_FALLBACK,
                activeUserId = cleanUid,
                activeEmail = cleanEmail,
                activeDisplayName = cleanName,
                lastVerifiedMillis = current.lastVerifiedMillis,
                statusMessage = "Terhubung ke $cleanEmail • Perangkat offline, otomatis pakai Google MT.",
                linkedAccounts = updatedAccounts
            )
            return
        }

        _state.value = GeminiAccountIntegrationState(
            status = GeminiAccountIntegrationStatus.CONNECTING,
            activeUserId = cleanUid,
            activeEmail = cleanEmail,
            activeDisplayName = cleanName,
            lastVerifiedMillis = current.lastVerifiedMillis,
            statusMessage = "Menghubungkan Gemini AI ke $cleanEmail...",
            linkedAccounts = updatedAccounts
        )

        try {
            // Confirm active Firebase Auth Google Mail session token before Gemini AI handshake
            val authUser = Firebase.auth.currentUser
            if (authUser == null || authUser.uid != cleanUid) {
                _state.update {
                    it.copy(
                        status = GeminiAccountIntegrationStatus.ERROR,
                        statusMessage = "Sesi Google Mail belum aktif. Silakan masuk ulang."
                    )
                }
                return
            }
            withContext(Dispatchers.IO) {
                runCatching { authUser.getIdToken(false).await() }
            }

            val verification = withContext(Dispatchers.IO) {
                aiRepository.verifyAccountIntegration()
            }

            verification.onSuccess { modelLabel ->
                _state.value = GeminiAccountIntegrationState(
                    status = GeminiAccountIntegrationStatus.CONNECTED,
                    activeUserId = cleanUid,
                    activeEmail = cleanEmail,
                    activeDisplayName = cleanName,
                    activeModelLabel = modelLabel,
                    lastVerifiedMillis = System.currentTimeMillis(),
                    statusMessage = "Gemini AI otomatis terintegrasi dengan $cleanEmail.",
                    linkedAccounts = updatedAccounts
                )
            }.onFailure { err ->
                val isOfflineErr = GeminiPdfTranslatorRepository.isNetworkOfflineError(err)
                val isQuotaErr = GeminiPdfTranslatorRepository.isQuotaExhaustedError(err)
                when {
                    isOfflineErr -> {
                        _state.value = GeminiAccountIntegrationState(
                            status = GeminiAccountIntegrationStatus.OFFLINE_FALLBACK,
                            activeUserId = cleanUid,
                            activeEmail = cleanEmail,
                            activeDisplayName = cleanName,
                            lastVerifiedMillis = current.lastVerifiedMillis,
                            statusMessage = "Terhubung ke $cleanEmail • Koneksi offline, Google MT siaga otomatis.",
                            linkedAccounts = updatedAccounts
                        )
                    }
                    isQuotaErr -> {
                        quotaManager.markGeminiQuotaExhausted()
                        _state.value = GeminiAccountIntegrationState(
                            status = GeminiAccountIntegrationStatus.CONNECTED,
                            activeUserId = cleanUid,
                            activeEmail = cleanEmail,
                            activeDisplayName = cleanName,
                            lastVerifiedMillis = System.currentTimeMillis(),
                            statusMessage = "Terintegrasi ke $cleanEmail • Kuota Gemini penuh, Google MT aktif otomatis.",
                            linkedAccounts = updatedAccounts
                        )
                    }
                    else -> {
                        Log.w(TAG, "Gemini AI account verification returned error for $cleanEmail", err)
                        _state.value = GeminiAccountIntegrationState(
                            status = GeminiAccountIntegrationStatus.ERROR,
                            activeUserId = cleanUid,
                            activeEmail = cleanEmail,
                            activeDisplayName = cleanName,
                            lastVerifiedMillis = current.lastVerifiedMillis,
                            statusMessage = err.localizedMessage
                                ?: "Verifikasi Gemini AI belum berhasil. Ketuk Verifikasi untuk mencoba lagi.",
                            linkedAccounts = updatedAccounts
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error integrating Gemini AI with $cleanEmail", e)
            _state.update {
                it.copy(
                    status = GeminiAccountIntegrationStatus.ERROR,
                    statusMessage = e.localizedMessage ?: "Gagal memverifikasi integrasi Gemini AI."
                )
            }
        }
    }

    suspend fun verifyActiveAccount(isOnline: Boolean) {
        val current = _state.value
        val uid = current.activeUserId ?: return
        val email = current.activeEmail ?: return
        val name = current.activeDisplayName ?: email.substringBefore('@')
        bindAndAutoIntegrate(
            userId = uid,
            email = email,
            fullName = name,
            isOnline = isOnline,
            forceReverify = true
        )
    }

    fun clearActiveSession() {
        quotaManager.setActiveAccount(null)
        _state.update {
            GeminiAccountIntegrationState(
                status = GeminiAccountIntegrationStatus.UNLINKED,
                activeUserId = null,
                activeEmail = null,
                activeDisplayName = null,
                lastVerifiedMillis = null,
                statusMessage = "Masuk dengan Google Mail untuk integrasi otomatis Gemini AI.",
                linkedAccounts = it.linkedAccounts
            )
        }
    }

    internal fun recordLinkedAccount(
        userId: String,
        email: String,
        fullName: String,
        nowMillis: Long = System.currentTimeMillis()
    ): List<LinkedGeminiGoogleAccount> {
        synchronized(lock) {
            val existing = loadLinkedAccounts().toMutableList()
            val prev = existing.firstOrNull {
                it.userId == userId || it.email.equals(email, ignoreCase = true)
            }
            existing.removeAll { it.userId == userId || it.email.equals(email, ignoreCase = true) }
            existing.add(
                0,
                LinkedGeminiGoogleAccount(
                    userId = userId,
                    email = email,
                    fullName = fullName,
                    linkedAtMillis = prev?.linkedAtMillis ?: nowMillis,
                    lastActiveMillis = nowMillis
                )
            )
            val trimmed = existing.take(MAX_LINKED_ACCOUNTS)
            persistLinkedAccounts(trimmed)
            return trimmed
        }
    }

    private fun loadLinkedAccounts(): List<LinkedGeminiGoogleAccount> {
        val raw = prefs.getString(KEY_LINKED_ACCOUNTS_JSON, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val uid = obj.optString("userId").trim()
                    val email = obj.optString("email").trim()
                    if (uid.isBlank() || email.isBlank()) continue
                    add(
                        LinkedGeminiGoogleAccount(
                            userId = uid,
                            email = email,
                            fullName = obj.optString("fullName").trim().ifBlank { email.substringBefore('@') },
                            linkedAtMillis = obj.optLong("linkedAtMillis", 0L),
                            lastActiveMillis = obj.optLong("lastActiveMillis", 0L)
                        )
                    )
                }
            }
        }.getOrElse {
            Log.w(TAG, "Failed parsing linked accounts cache", it)
            emptyList()
        }
    }

    private fun persistLinkedAccounts(accounts: List<LinkedGeminiGoogleAccount>) {
        val array = JSONArray()
        accounts.forEach { account ->
            array.put(
                JSONObject().apply {
                    put("userId", account.userId)
                    put("email", account.email)
                    put("fullName", account.fullName)
                    put("linkedAtMillis", account.linkedAtMillis)
                    put("lastActiveMillis", account.lastActiveMillis)
                }
            )
        }
        prefs.edit()
            .putString(KEY_LINKED_ACCOUNTS_JSON, array.toString())
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "gemini_google_account_integration_prefs"
        private const val KEY_LINKED_ACCOUNTS_JSON = "linked_google_accounts_v1"
        private const val MAX_LINKED_ACCOUNTS = 8

        @Volatile
        private var instance: GeminiAccountIntegrationManager? = null

        fun getInstance(context: Context): GeminiAccountIntegrationManager {
            return instance ?: synchronized(this) {
                instance ?: run {
                    val appContext = context.applicationContext
                    GeminiAccountIntegrationManager(
                        prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
                        quotaManager = DailyTokenQuotaManager.getInstance(appContext)
                    ).also { instance = it }
                }
            }
        }
    }
}
