package com.example

import com.example.ai.GeminiPdfTranslatorRepository
import com.example.model.TranslationEngineMode
import com.example.viewmodel.TranslatorViewModel
import com.example.viewmodel.TranslatorViewModel.TranslationRouteDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.UnknownHostException

class ScanAutoFallbackUnitTest {

    @Test
    fun photoScanOnlineWithQuota_usesGeminiAiEvenIfManualGoogleMtSelected() {
        val route = TranslatorViewModel.resolveEngineRoute(
            requestedMode = TranslationEngineMode.GOOGLE_MT,
            isOnline = true,
            hasGeminiQuota = true,
            preferGeminiWithAutoFallback = true
        )
        assertEquals(TranslationRouteDecision.GEMINI_AI, route)
    }

    @Test
    fun photoScanOnlineWithExhaustedQuota_switchesAutomaticallyToGoogleMt() {
        val route = TranslatorViewModel.resolveEngineRoute(
            requestedMode = TranslationEngineMode.SMART_HYBRID,
            isOnline = true,
            hasGeminiQuota = false,
            preferGeminiWithAutoFallback = true
        )
        assertEquals(TranslationRouteDecision.GOOGLE_MT_QUOTA_EXHAUSTED, route)
    }

    @Test
    fun photoScanOffline_switchesImmediatelyToOfflineGoogleMt() {
        val route = TranslatorViewModel.resolveEngineRoute(
            requestedMode = TranslationEngineMode.GEMINI_AI,
            isOnline = false,
            hasGeminiQuota = true,
            preferGeminiWithAutoFallback = true
        )
        assertEquals(TranslationRouteDecision.GOOGLE_MT_OFFLINE, route)
    }

    @Test
    fun standardTranslationOnlineManualGoogleMt_respectsManualChoice() {
        val route = TranslatorViewModel.resolveEngineRoute(
            requestedMode = TranslationEngineMode.GOOGLE_MT,
            isOnline = true,
            hasGeminiQuota = true,
            preferGeminiWithAutoFallback = false
        )
        assertEquals(TranslationRouteDecision.GOOGLE_MT_MANUAL, route)
    }

    @Test
    fun quotaErrorClassifier_identifiesQuotaAndRateLimitErrors() {
        assertTrue(
            GeminiPdfTranslatorRepository.isQuotaExhaustedError(
                RuntimeException("HTTP 429 RESOURCE_EXHAUSTED: You exceeded your current quota")
            )
        )
        assertTrue(
            GeminiPdfTranslatorRepository.isQuotaExhaustedError(
                IllegalStateException("Wrapper", RuntimeException("Rate limit exceeded"))
            )
        )
        assertFalse(
            GeminiPdfTranslatorRepository.isQuotaExhaustedError(
                IllegalArgumentException("Invalid bitmap dimensions")
            )
        )
    }

    @Test
    fun offlineErrorClassifier_identifiesNetworkDisconnectErrors() {
        assertTrue(
            GeminiPdfTranslatorRepository.isNetworkOfflineError(
                UnknownHostException("Unable to resolve host generativelanguage.googleapis.com")
            )
        )
        assertTrue(
            GeminiPdfTranslatorRepository.isNetworkOfflineError(
                RuntimeException("Wrapped", ConnectException("Network is unreachable"))
            )
        )
        assertFalse(
            GeminiPdfTranslatorRepository.isNetworkOfflineError(
                IllegalStateException("Empty JSON response")
            )
        )
    }

    @Test
    fun defaultTranslationSettings_areTechnicalSmartHybridAndAlwaysPreserved() {
        val defaults = com.example.viewmodel.TranslatorUiState()
        assertEquals(TranslationEngineMode.SMART_HYBRID, defaults.translationEngineMode)
        assertEquals(com.example.model.TranslationTone.TECHNICAL, defaults.translationTone)
        assertTrue(defaults.preserveNouns)
        assertTrue(defaults.preserveLayout)
        assertTrue(defaults.preserveTypography)
    }

    @Test
    fun perAccountDailyQuota_isolatesUsageAndRegistrationBonusAcrossGoogleMailAccounts() {
        val prefs = InMemorySharedPreferences()
        val manager = com.example.data.DailyTokenQuotaManager(prefs = prefs, dailyLimit = 100_000)
        val today = "2026-12-16"

        // Account A registers and consumes 30,000 Gemini tokens
        manager.setActiveAccount("uid_alice", "alice@gmail.com", today)
        assertTrue(manager.grantRegistrationBonus("uid_alice", todayKey = today))
        assertFalse(manager.grantRegistrationBonus("uid_alice", todayKey = today)) // idempotent
        manager.recordGeminiTokensUsed(30_000, todayKey = today)
        assertEquals("uid_alice", manager.quotaState.value.accountId)
        assertEquals("alice@gmail.com", manager.quotaState.value.accountEmail)
        assertEquals(150_000, manager.quotaState.value.totalLimit)
        assertEquals(120_000, manager.quotaState.value.remainingTokens)

        // Switch to Account B: starts with fresh quota and gets its own +50,000 bonus
        manager.setActiveAccount("uid_bob", "bob@gmail.com", today)
        assertEquals("uid_bob", manager.quotaState.value.accountId)
        assertEquals("bob@gmail.com", manager.quotaState.value.accountEmail)
        assertEquals(0, manager.quotaState.value.usedTokens)
        assertEquals(100_000, manager.quotaState.value.totalLimit)
        assertTrue(manager.grantRegistrationBonus("uid_bob", todayKey = today))
        assertEquals(150_000, manager.quotaState.value.totalLimit)
        manager.markGeminiQuotaExhausted(todayKey = today)
        assertFalse(manager.hasGeminiQuotaRemaining(todayKey = today))

        // Switch back to Account A: Alice's quota and remaining balance are intact
        manager.setActiveAccount("uid_alice", "alice@gmail.com", today)
        assertTrue(manager.hasGeminiQuotaRemaining(todayKey = today))
        assertEquals(120_000, manager.quotaState.value.remainingTokens)

        // Sign out to guest mode: isolated from registered accounts
        manager.setActiveAccount(null, null, today)
        assertEquals(null, manager.quotaState.value.accountId)
        assertEquals(100_000, manager.quotaState.value.totalLimit)
        assertEquals(0, manager.quotaState.value.usedTokens)
    }

    @Test
    fun grantRegistrationBonus_scopesStrictlyToTargetUserIdEvenBeforeAccountSwitch() {
        val prefs = InMemorySharedPreferences()
        val manager = com.example.data.DailyTokenQuotaManager(prefs = prefs, dailyLimit = 100_000)
        val today = "2026-12-16"

        // Guest bucket is active initially; granting bonus for uid_charlie must NOT leak to guest
        assertTrue(manager.grantRegistrationBonus("uid_charlie", todayKey = today))
        assertFalse(manager.grantRegistrationBonus("uid_charlie", todayKey = today))
        assertEquals(100_000, manager.quotaState.value.totalLimit)
        assertEquals(0, manager.quotaState.value.registrationBonusTokens)

        // Switching to uid_charlie reveals the exact 50,000 bonus credited to uid_charlie
        manager.setActiveAccount("uid_charlie", "charlie@gmail.com", today)
        assertEquals(150_000, manager.quotaState.value.totalLimit)
        assertEquals(50_000, manager.quotaState.value.registrationBonusTokens)
    }

    @Test
    fun failureDiagnostics_accuratelyClassifiesEveryTranslationFailureCategory() {
        val offlineModelFailure = com.example.util.TranslationFailureDiagnostics.diagnose(
            throwable = IllegalStateException("Mode offline: paket bahasa Google MT (English -> Indonesian) belum terunduh di perangkat."),
            stageLabel = "Menerjemahkan (English → Indonesian)",
            isDeviceOnline = false,
            documentName = "Laporan.pdf",
            failedPageNumber = 2,
            totalPages = 5,
            engineAttempted = "Google MT Offline"
        )
        assertEquals(com.example.util.TranslationFailureCategory.OFFLINE_MODEL_MISSING, offlineModelFailure.category)
        assertEquals("ERR-MT-MODEL", offlineModelFailure.errorCode)
        assertTrue(offlineModelFailure.buildLocationLabel().contains("Halaman 2/5"))
        assertTrue(offlineModelFailure.causeSummary.contains("halaman 2"))

        val timeoutFailure = com.example.util.TranslationFailureDiagnostics.diagnose(
            throwable = java.net.SocketTimeoutException("Read timed out"),
            stageLabel = "Menerjemahkan",
            isDeviceOnline = true,
            failedPageNumber = 1,
            totalPages = 3
        )
        assertEquals(com.example.util.TranslationFailureCategory.TIMEOUT, timeoutFailure.category)
        assertEquals("ERR-TIMEOUT", timeoutFailure.errorCode)

        val quotaFailure = com.example.util.TranslationFailureDiagnostics.diagnose(
            throwable = RuntimeException("HTTP 429 RESOURCE_EXHAUSTED: quota exceeded"),
            stageLabel = "Terjemahan Suara",
            isDeviceOnline = true
        )
        assertEquals(com.example.util.TranslationFailureCategory.QUOTA_EXHAUSTED, quotaFailure.category)
        assertEquals("ERR-AI-QUOTA", quotaFailure.errorCode)

        val networkFailure = com.example.util.TranslationFailureDiagnostics.diagnose(
            throwable = UnknownHostException("Unable to resolve host"),
            stageLabel = "Menerjemahkan",
            isDeviceOnline = false
        )
        assertEquals(com.example.util.TranslationFailureCategory.NETWORK_OFFLINE, networkFailure.category)
        assertEquals("ERR-NET-OFFLINE", networkFailure.errorCode)

        val authFailure = com.example.util.TranslationFailureDiagnostics.diagnose(
            throwable = RuntimeException("403 PERMISSION_DENIED: App Check token invalid for Bearer secretToken123456"),
            stageLabel = "Menerjemahkan",
            isDeviceOnline = true
        )
        assertEquals(com.example.util.TranslationFailureCategory.AUTHENTICATION_REQUIRED, authFailure.category)
        assertEquals("ERR-AI-AUTH", authFailure.errorCode)
        assertFalse(authFailure.technicalDetail.orEmpty().contains("secretToken123456"))

        val unsupportedLangFailure = com.example.util.TranslationFailureDiagnostics.diagnose(
            throwable = IllegalArgumentException("Bahasa tujuan 'Klingon' belum didukung Google MT."),
            stageLabel = "Menerjemahkan",
            isDeviceOnline = true
        )
        assertEquals(com.example.util.TranslationFailureCategory.UNSUPPORTED_LANGUAGE, unsupportedLangFailure.category)
        assertEquals("ERR-LANG", unsupportedLangFailure.errorCode)

        val pdfFailure = com.example.util.TranslationFailureDiagnostics.diagnose(
            throwable = java.io.IOException("Failed to render PDF page bitmap"),
            stageLabel = "Merender halaman PDF",
            isDeviceOnline = true
        )
        assertEquals(com.example.util.TranslationFailureCategory.DOCUMENT_RENDER_OR_PDF_ERROR, pdfFailure.category)
        assertEquals("ERR-PDF", pdfFailure.errorCode)

        val unavailableFailure = com.example.util.TranslationFailureDiagnostics.diagnose(
            throwable = RuntimeException("503 Service Unavailable: backend overloaded"),
            stageLabel = "Menerjemahkan",
            isDeviceOnline = true
        )
        assertEquals(com.example.util.TranslationFailureCategory.AI_SERVICE_UNAVAILABLE, unavailableFailure.category)
        assertEquals("ERR-AI-503", unavailableFailure.errorCode)
    }

    private class InMemorySharedPreferences : android.content.SharedPreferences {
        private val store = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = store.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? =
            (store[key] as? String) ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (store[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int =
            (store[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long =
            (store[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float =
            (store[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            (store[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = store.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(
            listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        override fun edit(): android.content.SharedPreferences.Editor =
            object : android.content.SharedPreferences.Editor {
                private val pending = mutableMapOf<String, Any?>()
                private val removals = mutableSetOf<String>()
                private var clearAll = false

                override fun putString(key: String?, value: String?) = apply {
                    if (key != null) pending[key] = value
                }
                override fun putStringSet(key: String?, values: MutableSet<String>?) = apply {
                    if (key != null) pending[key] = values?.toSet()
                }
                override fun putInt(key: String?, value: Int) = apply {
                    if (key != null) pending[key] = value
                }
                override fun putLong(key: String?, value: Long) = apply {
                    if (key != null) pending[key] = value
                }
                override fun putFloat(key: String?, value: Float) = apply {
                    if (key != null) pending[key] = value
                }
                override fun putBoolean(key: String?, value: Boolean) = apply {
                    if (key != null) pending[key] = value
                }
                override fun remove(key: String?) = apply {
                    if (key != null) removals.add(key)
                }
                override fun clear() = apply { clearAll = true }
                override fun commit(): Boolean {
                    apply()
                    return true
                }
                override fun apply() {
                    if (clearAll) store.clear()
                    removals.forEach { store.remove(it) }
                    pending.forEach { (k, v) ->
                        if (v == null) store.remove(k) else store[k] = v
                    }
                }
            }
    }
}
