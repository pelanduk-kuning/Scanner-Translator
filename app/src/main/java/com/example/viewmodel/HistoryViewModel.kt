package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.TranslationHistoryRepository
import com.example.model.TranslationHistoryItem
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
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

sealed interface HistoryUiState {
    data object Loading : HistoryUiState
    data class Success(val items: List<TranslationHistoryItem>) : HistoryUiState
    data class Error(val message: String) : HistoryUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModel(
    private val userId: String,
    private val repository: TranslationHistoryRepository
) : ViewModel() {

    private val retryTrigger = MutableStateFlow(0)
    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    val historyState: StateFlow<HistoryUiState> = retryTrigger
        .flatMapLatest {
            repository.observeHistory(userId)
                .map<List<TranslationHistoryItem>, HistoryUiState> { items ->
                    HistoryUiState.Success(items)
                }
                .catch { throwable ->
                    val firestoreError = (throwable as? FirebaseFirestoreException)
                        ?: (throwable.cause as? FirebaseFirestoreException)
                    if (throwable is CancellationException && firestoreError == null) {
                        throw throwable
                    }
                    val message = when (firestoreError?.code) {
                        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                            "Akses riwayat terjemahan ditolak. Silakan masuk ulang."
                        FirebaseFirestoreException.Code.UNAVAILABLE ->
                            "Tidak dapat terhubung ke server riwayat. Periksa koneksi internet."
                        else -> firestoreError?.localizedMessage
                            ?: throwable.localizedMessage
                            ?: "Gagal memuat riwayat terjemahan."
                    }
                    emit(HistoryUiState.Error(message))
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(0),
            initialValue = HistoryUiState.Loading
        )

    fun retry() {
        retryTrigger.value += 1
    }

    fun consumeFeedback() {
        _feedbackMessage.value = null
    }

    fun saveTranslationRecord(
        fileName: String,
        sourceLanguage: String,
        targetLanguage: String,
        pageCount: Int,
        translatedPageRange: String,
        translatedText: String,
        preservedNouns: List<String>
    ) {
        viewModelScope.launch {
            repository.saveTranslation(
                fileName = fileName,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                pageCount = pageCount,
                translatedPageRange = translatedPageRange,
                translatedText = translatedText,
                preservedNouns = preservedNouns
            ).onFailure { err ->
                _feedbackMessage.value = "Riwayat cloud belum tersimpan: ${err.localizedMessage ?: "Periksa koneksi internet."}"
            }
        }
    }

    fun deleteRecord(translationId: String) {
        viewModelScope.launch {
            repository.deleteTranslation(translationId)
                .onSuccess {
                    _feedbackMessage.value = "Riwayat terjemahan dihapus."
                }
                .onFailure { err ->
                    _feedbackMessage.value = err.localizedMessage ?: "Gagal menghapus riwayat."
                }
        }
    }

    fun toggleFavorite(translationId: String, currentFavorite: Boolean) {
        val nextFavorite = !currentFavorite
        viewModelScope.launch {
            repository.toggleFavorite(translationId, nextFavorite)
                .onSuccess {
                    _feedbackMessage.value = if (nextFavorite) {
                        "Ditambahkan ke riwayat favorit."
                    } else {
                        "Dihapus dari riwayat favorit."
                    }
                }
                .onFailure { err ->
                    _feedbackMessage.value = err.localizedMessage ?: "Gagal mengubah status favorit."
                }
        }
    }
}
