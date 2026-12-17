package com.example.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class DailyTokenQuotaState(
    val dateKey: String,
    val accountId: String? = null,
    val accountEmail: String? = null,
    val dailyLimit: Int = DailyTokenQuotaManager.DEFAULT_DAILY_TOKEN_LIMIT,
    val registrationBonusTokens: Int = 0,
    val usedTokens: Int = 0,
    val savedTokensByGoogleMt: Int = 0,
    val googleMtTranslationsToday: Int = 0,
    val lastResetMillis: Long = System.currentTimeMillis()
) {
    val totalLimit: Int
        get() = (dailyLimit + registrationBonusTokens).coerceAtLeast(0)

    val remainingTokens: Int
        get() = (totalLimit - usedTokens).coerceAtLeast(0)

    val usageFraction: Float
        get() = if (totalLimit <= 0) 0f else (usedTokens.toFloat() / totalLimit.toFloat()).coerceIn(0f, 1f)

    val remainingFraction: Float
        get() = (1f - usageFraction).coerceIn(0f, 1f)

    val isDepleted: Boolean
        get() = remainingTokens <= 0

    fun formatResetCountdown(nowMillis: Long = System.currentTimeMillis()): String {
        val nextMidnight = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val diffMinutes = ((nextMidnight.timeInMillis - nowMillis) / 60_000L).coerceAtLeast(1L)
        val hours = diffMinutes / 60L
        val mins = diffMinutes % 60L
        return if (hours > 0L) {
            "Reset otomatis 00:00 (${hours}j ${mins}m lagi)"
        } else {
            "Reset otomatis 00:00 (${mins}m lagi)"
        }
    }

    companion object {
        fun formatTokenCount(count: Int): String {
            return NumberFormat.getIntegerInstance(Locale("id", "ID")).format(count.coerceAtLeast(0))
        }
    }
}

class DailyTokenQuotaManager internal constructor(
    private val prefs: SharedPreferences,
    private val dailyLimit: Int = DEFAULT_DAILY_TOKEN_LIMIT
) {
    private val lock = Any()
    @Volatile
    private var activeAccountId: String? = null
    @Volatile
    private var activeAccountEmail: String? = null

    private val _quotaState = MutableStateFlow(loadOrResetState(currentDateKey()))
    val quotaState: StateFlow<DailyTokenQuotaState> = _quotaState.asStateFlow()

    private fun scopedKeyFor(accountId: String?, baseKey: String): String {
        return if (accountId.isNullOrBlank()) baseKey else "acct_${accountId}_$baseKey"
    }

    private fun scopedKey(baseKey: String): String = scopedKeyFor(activeAccountId, baseKey)

    /**
     * Binds quota accounting to the active registered Google Mail account ([userId]), or
     * switches back to the local guest bucket when [userId] is null/blank.
     */
    fun setActiveAccount(
        userId: String?,
        email: String? = null,
        todayKey: String = currentDateKey()
    ) {
        val normalizedUid = userId?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedEmail = email?.trim()?.takeIf { it.isNotEmpty() }
        synchronized(lock) {
            if (activeAccountId == normalizedUid && activeAccountEmail == normalizedEmail) {
                return
            }
            activeAccountId = normalizedUid
            activeAccountEmail = normalizedEmail
            _quotaState.value = loadOrResetState(todayKey)
        }
    }

    /**
     * Checks whether the calendar date has rolled over since the last recorded usage.
     * If a new day has started, automatically renews the full daily token quota to 0 used
     * while preserving any active registration bonus tokens.
     *
     * @return true if a daily auto-renewal reset occurred.
     */
    fun refreshIfNewDay(todayKey: String = currentDateKey()): Boolean {
        synchronized(lock) {
            val storedKey = prefs.getString(scopedKey(KEY_DATE), null)
            val bonusTokens = prefs.getInt(scopedKey(KEY_REGISTRATION_BONUS_TOKENS), 0).coerceAtLeast(0)
            if (storedKey != todayKey) {
                val now = System.currentTimeMillis()
                val freshState = DailyTokenQuotaState(
                    dateKey = todayKey,
                    accountId = activeAccountId,
                    accountEmail = activeAccountEmail,
                    dailyLimit = dailyLimit,
                    registrationBonusTokens = bonusTokens,
                    usedTokens = 0,
                    savedTokensByGoogleMt = 0,
                    googleMtTranslationsToday = 0,
                    lastResetMillis = now
                )
                persistState(freshState)
                _quotaState.value = freshState
                return storedKey != null
            }
            val synced = readPersistedState(todayKey)
            if (_quotaState.value != synced) {
                _quotaState.value = synced
            }
            return false
        }
    }

    /**
     * Grants a one-time registration token bonus bound to the authenticated [userId].
     * Prevents duplicate claims for the same account while immediately increasing
     * the user's available token quota.
     *
     * @return true if the bonus was newly awarded for [userId], false if already claimed or invalid.
     */
    fun grantRegistrationBonus(
        userId: String,
        bonusAmount: Int = REGISTRATION_BONUS_TOKENS,
        todayKey: String = currentDateKey()
    ): Boolean {
        val cleanUid = userId.trim()
        if (cleanUid.isBlank() || bonusAmount <= 0) return false
        synchronized(lock) {
            refreshIfNewDay(todayKey)
            val claimedUids = prefs.getStringSet(KEY_CLAIMED_BONUS_UIDS, emptySet())
                ?.toMutableSet()
                ?: mutableSetOf()
            if (claimedUids.contains(cleanUid)) {
                return false
            }
            claimedUids.add(cleanUid)

            if (activeAccountId == cleanUid) {
                val current = _quotaState.value
                val updated = current.copy(
                    registrationBonusTokens = current.registrationBonusTokens + bonusAmount
                )
                prefs.edit()
                    .putStringSet(KEY_CLAIMED_BONUS_UIDS, claimedUids)
                    .putString(scopedKeyFor(cleanUid, KEY_DATE), updated.dateKey)
                    .putInt(scopedKeyFor(cleanUid, KEY_REGISTRATION_BONUS_TOKENS), updated.registrationBonusTokens)
                    .putInt(scopedKeyFor(cleanUid, KEY_USED_TOKENS), updated.usedTokens)
                    .putInt(scopedKeyFor(cleanUid, KEY_SAVED_TOKENS), updated.savedTokensByGoogleMt)
                    .putInt(scopedKeyFor(cleanUid, KEY_GOOGLE_MT_COUNT), updated.googleMtTranslationsToday)
                    .putLong(scopedKeyFor(cleanUid, KEY_LAST_RESET_MILLIS), updated.lastResetMillis)
                    .apply()
                _quotaState.value = updated
            } else {
                val existingBonus = prefs.getInt(
                    scopedKeyFor(cleanUid, KEY_REGISTRATION_BONUS_TOKENS),
                    0
                ).coerceAtLeast(0)
                val targetStoredDate = prefs.getString(scopedKeyFor(cleanUid, KEY_DATE), null)
                val editor = prefs.edit()
                    .putStringSet(KEY_CLAIMED_BONUS_UIDS, claimedUids)
                    .putInt(
                        scopedKeyFor(cleanUid, KEY_REGISTRATION_BONUS_TOKENS),
                        existingBonus + bonusAmount
                    )
                if (targetStoredDate != todayKey) {
                    editor
                        .putString(scopedKeyFor(cleanUid, KEY_DATE), todayKey)
                        .putInt(scopedKeyFor(cleanUid, KEY_USED_TOKENS), 0)
                        .putInt(scopedKeyFor(cleanUid, KEY_SAVED_TOKENS), 0)
                        .putInt(scopedKeyFor(cleanUid, KEY_GOOGLE_MT_COUNT), 0)
                        .putLong(scopedKeyFor(cleanUid, KEY_LAST_RESET_MILLIS), System.currentTimeMillis())
                }
                editor.apply()
            }
            return true
        }
    }

    fun hasClaimedRegistrationBonus(userId: String): Boolean {
        val cleanUid = userId.trim()
        if (cleanUid.isBlank()) return false
        synchronized(lock) {
            return prefs.getStringSet(KEY_CLAIMED_BONUS_UIDS, emptySet())?.contains(cleanUid) == true
        }
    }

    fun recordGeminiTokensUsed(tokens: Int, todayKey: String = currentDateKey()) {
        if (tokens <= 0) return
        synchronized(lock) {
            refreshIfNewDay(todayKey)
            val current = _quotaState.value
            val maxTrackable = (current.totalLimit * 2).coerceAtLeast(dailyLimit * 2)
            val updated = current.copy(
                usedTokens = (current.usedTokens + tokens).coerceAtMost(maxTrackable)
            )
            persistState(updated)
            _quotaState.value = updated
        }
    }

    fun recordGoogleMtSaved(
        estimatedTokensSaved: Int,
        todayKey: String = currentDateKey()
    ) {
        if (estimatedTokensSaved <= 0) return
        synchronized(lock) {
            refreshIfNewDay(todayKey)
            val current = _quotaState.value
            val updated = current.copy(
                savedTokensByGoogleMt = current.savedTokensByGoogleMt + estimatedTokensSaved,
                googleMtTranslationsToday = current.googleMtTranslationsToday + 1
            )
            persistState(updated)
            _quotaState.value = updated
        }
    }

    fun hasGeminiQuotaRemaining(todayKey: String = currentDateKey()): Boolean {
        synchronized(lock) {
            refreshIfNewDay(todayKey)
            return !_quotaState.value.isDepleted
        }
    }

    /**
     * Marks today's Gemini AI token quota as exhausted immediately (e.g., after receiving
     * an HTTP 429 / QuotaExceededException from the Gemini API) so subsequent pages and
     * photo scans switch directly to Google MT without waiting for repeated API failures.
     * Automatically resets at 00:00 via [refreshIfNewDay].
     */
    fun markGeminiQuotaExhausted(todayKey: String = currentDateKey()) {
        synchronized(lock) {
            refreshIfNewDay(todayKey)
            val current = _quotaState.value
            val exhaustedUsed = maxOf(current.usedTokens, current.totalLimit)
            if (exhaustedUsed != current.usedTokens) {
                val updated = current.copy(usedTokens = exhaustedUsed)
                persistState(updated)
                _quotaState.value = updated
            }
        }
    }

    private fun loadOrResetState(todayKey: String): DailyTokenQuotaState {
        val storedKey = prefs.getString(scopedKey(KEY_DATE), null)
        val bonusTokens = prefs.getInt(scopedKey(KEY_REGISTRATION_BONUS_TOKENS), 0).coerceAtLeast(0)
        return if (storedKey == todayKey) {
            readPersistedState(todayKey)
        } else {
            val fresh = DailyTokenQuotaState(
                dateKey = todayKey,
                accountId = activeAccountId,
                accountEmail = activeAccountEmail,
                dailyLimit = dailyLimit,
                registrationBonusTokens = bonusTokens,
                usedTokens = 0,
                savedTokensByGoogleMt = 0,
                googleMtTranslationsToday = 0,
                lastResetMillis = System.currentTimeMillis()
            )
            persistState(fresh)
            fresh
        }
    }

    private fun readPersistedState(dateKey: String): DailyTokenQuotaState {
        return DailyTokenQuotaState(
            dateKey = dateKey,
            accountId = activeAccountId,
            accountEmail = activeAccountEmail,
            dailyLimit = dailyLimit,
            registrationBonusTokens = prefs.getInt(scopedKey(KEY_REGISTRATION_BONUS_TOKENS), 0).coerceAtLeast(0),
            usedTokens = prefs.getInt(scopedKey(KEY_USED_TOKENS), 0).coerceAtLeast(0),
            savedTokensByGoogleMt = prefs.getInt(scopedKey(KEY_SAVED_TOKENS), 0).coerceAtLeast(0),
            googleMtTranslationsToday = prefs.getInt(scopedKey(KEY_GOOGLE_MT_COUNT), 0).coerceAtLeast(0),
            lastResetMillis = prefs.getLong(scopedKey(KEY_LAST_RESET_MILLIS), System.currentTimeMillis())
        )
    }

    private fun persistState(state: DailyTokenQuotaState) {
        prefs.edit()
            .putString(scopedKey(KEY_DATE), state.dateKey)
            .putInt(scopedKey(KEY_REGISTRATION_BONUS_TOKENS), state.registrationBonusTokens)
            .putInt(scopedKey(KEY_USED_TOKENS), state.usedTokens)
            .putInt(scopedKey(KEY_SAVED_TOKENS), state.savedTokensByGoogleMt)
            .putInt(scopedKey(KEY_GOOGLE_MT_COUNT), state.googleMtTranslationsToday)
            .putLong(scopedKey(KEY_LAST_RESET_MILLIS), state.lastResetMillis)
            .apply()
    }

    companion object {
        const val DEFAULT_DAILY_TOKEN_LIMIT = 100_000
        const val REGISTRATION_BONUS_TOKENS = 50_000
        const val ESTIMATED_TOKENS_SAVED_PER_PAGE = 3_200
        const val ESTIMATED_TOKENS_SAVED_PER_TEXT = 900

        private const val PREFS_NAME = "daily_token_quota_prefs"
        private const val KEY_DATE = "quota_date_key"
        private const val KEY_REGISTRATION_BONUS_TOKENS = "quota_registration_bonus_tokens"
        private const val KEY_CLAIMED_BONUS_UIDS = "quota_claimed_bonus_uids"
        private const val KEY_USED_TOKENS = "quota_used_tokens"
        private const val KEY_SAVED_TOKENS = "quota_saved_tokens"
        private const val KEY_GOOGLE_MT_COUNT = "quota_google_mt_count"
        private const val KEY_LAST_RESET_MILLIS = "quota_last_reset_millis"

        @Volatile
        private var instance: DailyTokenQuotaManager? = null

        fun getInstance(context: Context): DailyTokenQuotaManager {
            return instance ?: synchronized(this) {
                instance ?: DailyTokenQuotaManager(
                    prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ).also { instance = it }
            }
        }

        fun currentDateKey(nowMillis: Long = System.currentTimeMillis()): String {
            return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))
        }
    }
}
