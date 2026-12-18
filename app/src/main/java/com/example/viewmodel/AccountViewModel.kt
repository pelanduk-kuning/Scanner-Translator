package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.DailyTokenQuotaManager
import com.example.data.DailyTokenQuotaState
import com.example.data.UserAccountRepository
import com.example.model.UserAccount
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface AccountUiState {
    data object Loading : AccountUiState
    data class NeedsRegistration(
        val email: String,
        val suggestedName: String,
        val photoUrl: String?
    ) : AccountUiState

    data class Ready(val account: UserAccount) : AccountUiState
    data class Error(val message: String) : AccountUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class AccountViewModel(
    private val userId: String,
    private val authEmail: String,
    private val authDisplayName: String,
    private val authPhotoUrl: String?,
    private val repository: UserAccountRepository,
    private val quotaManager: DailyTokenQuotaManager? = null
) : ViewModel() {

    private val retryTrigger = MutableStateFlow(0)

    val accountState: StateFlow<AccountUiState> = retryTrigger
        .flatMapLatest {
            repository.observeUserAccount(userId)
                .map<UserAccount?, AccountUiState> { account ->
                    if (account == null || !account.registrationCompleted) {
                        AccountUiState.NeedsRegistration(
                            email = account?.email?.ifBlank { authEmail } ?: authEmail,
                            suggestedName = account?.fullName?.ifBlank { authDisplayName }
                                ?: authDisplayName,
                            photoUrl = account?.photoUrl ?: authPhotoUrl
                        )
                    } else {
                        AccountUiState.Ready(account)
                    }
                }
                .catch { throwable ->
                    val firestoreException = generateSequence(throwable) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (throwable is CancellationException && firestoreException == null) {
                        throw throwable
                    }
                    val friendlyMessage = when (firestoreException?.code) {
                        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                            "Akses data akun ditolak. Silakan masuk ulang dengan akun Gmail Anda."
                        FirebaseFirestoreException.Code.UNAVAILABLE ->
                            "Tidak dapat terhubung ke server. Periksa koneksi internet Anda."
                        else ->
                            firestoreException?.localizedMessage ?: throwable.localizedMessage ?: "Gagal memuat profil akun."
                    }
                    emit(AccountUiState.Error(friendlyMessage))
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(0),
            initialValue = AccountUiState.Loading
        )

    // StateFlow sisa token gratis yang tersinkronisasi real-time dengan profil akun
    val freeTokens: StateFlow<Int> = accountState
        .map { state ->
            when (state) {
                is AccountUiState.Ready -> state.account.freeTokens
                else -> UserAccountRepository.INITIAL_FREE_TOKENS
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = UserAccountRepository.INITIAL_FREE_TOKENS
        )

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _actionError = MutableStateFlow<String?>(null)
    val actionError: StateFlow<String?> = _actionError.asStateFlow()

    private val _actionSuccess = MutableStateFlow<String?>(null)
    val actionSuccess: StateFlow<String?> = _actionSuccess.asStateFlow()

    init {
        refreshDailyQuota()
    }

    /**
     * Mengecek pergantian hari dan mengisi ulang kuota harian (minimal 5 token)
     * saat akun pertama kali dimuat atau selesai login.
     */
    fun refreshDailyQuota() {
        viewModelScope.launch {
            repository.checkAndResetDailyQuota()
        }
    }

    /**
     * Pembungkus pengecekan & pemotongan kuota token sebelum menjalankan proses
     * terjemahan PDF maupun foto scanner.
     */
    fun executeWithQuotaCheck(
        pageOrImageCount: Int = 1,
        onQuotaInsufficient: (String) -> Unit,
        onProceedTranslation: () -> Unit
    ) {
        viewModelScope.launch {
            val cost = pageOrImageCount.coerceAtLeast(1)
            val result = repository.consumeTokens(cost = cost)
            result.onSuccess {
                onProceedTranslation()
            }.onFailure { error ->
                val message = error.message
                    ?: "Kuota token gratis Anda telah habis. Kuota akan terisi ulang besok."
                _actionError.value = message
                onQuotaInsufficient(message)
            }
        }
    }

    fun retryLoad() {
        retryTrigger.value += 1
        refreshDailyQuota()
    }

    fun clearFeedback() {
        _actionError.value = null
        _actionSuccess.value = null
    }

    fun completeRegistration(
        fullName: String,
        organization: String,
        preferredTargetLanguage: String
    ) {
        if (_isSaving.value) return
        viewModelScope.launch {
            _isSaving.value = true
            _actionError.value = null
            _actionSuccess.value = null

            val result = repository.registerAccount(
                email = authEmail,
                fullName = fullName,
                organization = organization,
                preferredTargetLanguage = preferredTargetLanguage,
                photoUrl = authPhotoUrl
            )
            _isSaving.value = false
            result.onSuccess {
                refreshDailyQuota()
                quotaManager?.let { manager ->
                    withContext(Dispatchers.IO) {
                        manager.setActiveAccount(userId, authEmail)
                        manager.grantRegistrationBonus(userId)
                    }
                }
                _actionSuccess.value = "Registrasi akun Gmail berhasil disimpan!"
            }.onFailure { error ->
                val firestoreException = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                _actionError.value = when (firestoreException?.code) {
                    FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                        "Izin penyimpanan akun ditolak. Silakan keluar lalu masuk kembali dengan akun Gmail Anda."
                    FirebaseFirestoreException.Code.UNAVAILABLE ->
                        "Koneksi ke server terputus. Periksa internet Anda lalu coba lagi."
                    else ->
                        error.localizedMessage ?: "Gagal menyimpan registrasi akun."
                }
            }
        }
    }

    fun saveCloudGlossary(glossary: String) {
        if (_isSaving.value) return
        viewModelScope.launch {
            _isSaving.value = true
            _actionError.value = null
            _actionSuccess.value = null

            val result = repository.updateSavedGlossary(glossary)
            _isSaving.value = false
            result.onSuccess {
                _actionSuccess.value = if (glossary.isBlank()) {
                    "Daftar istilah khusus cloud dikosongkan."
                } else {
                    "Istilah khusus berhasil disimpan ke akun Google Anda."
                }
            }.onFailure { error ->
                _actionError.value = error.localizedMessage ?: "Gagal menyimpan istilah khusus."
            }
        }
    }

    fun updateProfile(
        fullName: String,
        organization: String,
        preferredTargetLanguage: String,
        onCompleted: () -> Unit = {}
    ) {
        if (_isSaving.value) return
        viewModelScope.launch {
            _isSaving.value = true
            _actionError.value = null
            _actionSuccess.value = null

            val result = repository.updateProfile(
                fullName = fullName,
                organization = organization,
                preferredTargetLanguage = preferredTargetLanguage,
                photoUrl = authPhotoUrl
            )
            _isSaving.value = false
            result.onSuccess {
                _actionSuccess.value = "Profil akun berhasil diperbarui."
                onCompleted()
            }.onFailure { error ->
                _actionError.value = error.localizedMessage ?: "Gagal memperbarui profil akun."
            }
        }
    }
}
