package com.example.viewmodel

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GeminiPdfTranslatorRepository
import com.example.ai.GoogleMtTranslationEngine
import com.example.audio.VoiceAudioRecorder
import com.example.data.DailyTokenQuotaManager
import com.example.model.TranslationEngineMode
import com.example.model.TranslationTone
import com.example.model.VoiceSpeakerSide
import com.example.model.VoiceStudioMode
import com.example.model.VoiceTurnItem
import com.example.util.NetworkConnectivityMonitor
import com.example.util.TranslationFailureDiagnostics
import com.example.util.TranslationFailureInfo
import com.example.util.TranslationFailureNotifier
import com.example.util.TtsVoiceStyle
import com.example.util.TtsVoiceTone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private const val TAG = "VoiceViewModel"
private const val MAX_AUDIO_IMPORT_BYTES = 15L * 1024L * 1024L
private const val MAX_RECORDING_SECONDS = 120

data class VoiceStudioUiState(
    val mode: VoiceStudioMode = VoiceStudioMode.SPEECH_TO_SPEECH,
    val languageA: String = "Indonesian",
    val languageB: String = "English",
    val translationTone: TranslationTone = TranslationTone.TECHNICAL,
    val autoSpeakTranslation: Boolean = true,
    val ttsSpeechRate: Float = 1.0f,
    val sttTranslateEnabled: Boolean = true,
    val isRecording: Boolean = false,
    val activeSpeakerSide: VoiceSpeakerSide? = null,
    val recordingDurationSec: Int = 0,
    val amplitudeBars: List<Float> = List(22) { 0.12f },
    val isProcessingAudio: Boolean = false,
    val processingLabel: String = "",
    val conversationTurns: List<VoiceTurnItem> = emptyList(),
    val sttTranscript: String = "",
    val sttTranslatedText: String = "",
    val sttDetectedLanguage: String = "",
    val sttSourceLabel: String = "",
    val ttsInputText: String = "",
    val ttsTranslatedText: String = "",
    val ttsLanguage: String = "Indonesian",
    val ttsPitch: Float = TtsVoiceTone.NATURAL.basePitch,
    val ttsVoiceTone: TtsVoiceTone = TtsVoiceTone.NATURAL,
    val ttsVoiceStyle: TtsVoiceStyle = TtsVoiceStyle.LUGAS,
    val ttsTranslateBeforeSpeak: Boolean = false,
    val isTranslatingTts: Boolean = false,
    val pendingAutoSpeakTts: Pair<String, String>? = null,
    val pendingAutoSpeakTurn: VoiceTurnItem? = null,
    val errorMessage: String? = null,
    val lastTranslationFailure: TranslationFailureInfo? = null,
    val userMessage: String? = null
)

class VoiceViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val aiRepository: GeminiPdfTranslatorRepository by lazy { GeminiPdfTranslatorRepository() }
    private val googleMtEngine: GoogleMtTranslationEngine by lazy { GoogleMtTranslationEngine() }
    private val quotaManager: DailyTokenQuotaManager by lazy {
        DailyTokenQuotaManager.getInstance(appContext)
    }
    private val audioRecorder: VoiceAudioRecorder by lazy { VoiceAudioRecorder(appContext) }

    private val _uiState = MutableStateFlow(VoiceStudioUiState())
    val uiState: StateFlow<VoiceStudioUiState> = _uiState.asStateFlow()

    private var meterJob: Job? = null
    private var activeProcessJob: Job? = null

    fun setMode(mode: VoiceStudioMode) {
        if (_uiState.value.isRecording) {
            cancelRecording()
        }
        _uiState.update { state ->
            val normalizedLangA = if (mode == VoiceStudioMode.SPEECH_TO_SPEECH && state.languageA == "Auto-Detect") {
                if (state.languageB == "Indonesian") "English" else "Indonesian"
            } else {
                state.languageA
            }
            state.copy(mode = mode, languageA = normalizedLangA, errorMessage = null, lastTranslationFailure = null)
        }
    }

    fun dismissTranslationFailure() {
        TranslationFailureNotifier.cancelFailureNotification(appContext)
        _uiState.update { it.copy(errorMessage = null, lastTranslationFailure = null) }
    }

    fun setLanguageA(lang: String) {
        _uiState.update { state ->
            val adjustedB = if (!lang.equals("Auto-Detect", ignoreCase = true) && lang.equals(state.languageB, ignoreCase = true)) {
                val prevA = state.languageA
                if (!prevA.equals("Auto-Detect", ignoreCase = true) && !prevA.equals(lang, ignoreCase = true)) {
                    prevA
                } else if (lang.equals("Indonesian", ignoreCase = true)) {
                    "English"
                } else {
                    "Indonesian"
                }
            } else {
                state.languageB
            }
            state.copy(languageA = lang, languageB = adjustedB)
        }
    }

    fun setLanguageB(lang: String) {
        _uiState.update { state ->
            val adjustedA = if (!state.languageA.equals("Auto-Detect", ignoreCase = true) && state.languageA.equals(lang, ignoreCase = true)) {
                val prevB = state.languageB
                if (!prevB.equals("Auto-Detect", ignoreCase = true) && !prevB.equals(lang, ignoreCase = true)) {
                    prevB
                } else if (lang.equals("Indonesian", ignoreCase = true)) {
                    "English"
                } else {
                    "Indonesian"
                }
            } else {
                state.languageA
            }
            state.copy(languageA = adjustedA, languageB = lang)
        }
    }

    fun swapLanguages() {
        _uiState.update {
            val newA = if (it.languageB == "Auto-Detect") "Indonesian" else it.languageB
            val candidateB = if (it.languageA == "Auto-Detect") "English" else it.languageA
            val newB = if (candidateB == newA) {
                if (newA == "Indonesian") "English" else "Indonesian"
            } else {
                candidateB
            }
            it.copy(languageA = newA, languageB = newB)
        }
    }

    fun setTranslationTone(tone: TranslationTone) {
        _uiState.update { it.copy(translationTone = tone) }
    }

    fun setAutoSpeakTranslation(enabled: Boolean) {
        _uiState.update { it.copy(autoSpeakTranslation = enabled) }
    }

    fun setTtsSpeechRate(rate: Float) {
        _uiState.update { it.copy(ttsSpeechRate = rate) }
    }

    fun setSttTranslateEnabled(enabled: Boolean) {
        _uiState.update { it.copy(sttTranslateEnabled = enabled) }
    }

    fun updateSttTranscript(text: String) {
        _uiState.update { it.copy(sttTranscript = text) }
    }

    fun updateSttTranslatedText(text: String) {
        _uiState.update { it.copy(sttTranslatedText = text) }
    }

    fun consumePendingAutoSpeak() {
        _uiState.update { it.copy(pendingAutoSpeakTurn = null) }
    }

    fun consumeUserMessage() {
        _uiState.update { it.copy(userMessage = null) }
    }

    fun clearError() {
        TranslationFailureNotifier.cancelFailureNotification(appContext)
        _uiState.update { it.copy(errorMessage = null, lastTranslationFailure = null) }
    }

    fun showTransientMessage(msg: String) {
        _uiState.update { it.copy(userMessage = msg) }
    }

    fun clearConversation() {
        _uiState.update {
            it.copy(
                conversationTurns = emptyList(),
                pendingAutoSpeakTurn = null,
                userMessage = "Percakapan suara dibersihkan."
            )
        }
    }

    fun clearSttResult() {
        TranslationFailureNotifier.cancelFailureNotification(appContext)
        _uiState.update {
            it.copy(
                sttTranscript = "",
                sttTranslatedText = "",
                sttDetectedLanguage = "",
                sttSourceLabel = "",
                errorMessage = null,
                lastTranslationFailure = null
            )
        }
    }

    fun updateTtsInputText(text: String) {
        _uiState.update {
            it.copy(
                ttsInputText = text.take(3500),
                ttsTranslatedText = "",
                pendingAutoSpeakTts = null,
                errorMessage = null,
                lastTranslationFailure = null
            )
        }
    }

    fun setTtsLanguage(lang: String) {
        _uiState.update {
            it.copy(
                ttsLanguage = lang,
                ttsTranslatedText = "",
                pendingAutoSpeakTts = null,
                errorMessage = null,
                lastTranslationFailure = null
            )
        }
    }

    fun setTtsPitch(pitch: Float) {
        val coerced = pitch.coerceIn(0.6f, 1.5f)
        _uiState.update {
            it.copy(
                ttsPitch = coerced,
                ttsVoiceTone = TtsVoiceTone.fromPitch(coerced)
            )
        }
    }

    fun setTtsVoiceTone(tone: TtsVoiceTone) {
        _uiState.update {
            it.copy(
                ttsVoiceTone = tone,
                ttsPitch = tone.basePitch
            )
        }
    }

    fun setTtsVoiceStyle(style: TtsVoiceStyle) {
        _uiState.update { it.copy(ttsVoiceStyle = style) }
    }

    fun setTtsTranslateBeforeSpeak(enabled: Boolean) {
        _uiState.update { it.copy(ttsTranslateBeforeSpeak = enabled) }
    }

    fun clearTtsInput() {
        TranslationFailureNotifier.cancelFailureNotification(appContext)
        _uiState.update {
            it.copy(
                ttsInputText = "",
                ttsTranslatedText = "",
                pendingAutoSpeakTts = null,
                errorMessage = null,
                lastTranslationFailure = null
            )
        }
    }

    fun loadTextIntoTts(text: String, languageCode: String? = null) {
        val cleaned = text.trim().take(3500)
        if (cleaned.isBlank()) {
            showTransientMessage("Tidak ada teks untuk dimuat ke Text-to-Speech.")
            return
        }
        _uiState.update { st ->
            st.copy(
                ttsInputText = cleaned,
                ttsTranslatedText = "",
                ttsLanguage = languageCode?.takeIf { it.isNotBlank() && it != "Auto-Detect" } ?: st.ttsLanguage,
                errorMessage = null,
                lastTranslationFailure = null,
                userMessage = "Teks dimuat ke Text-to-Speech."
            )
        }
    }

    fun consumePendingAutoSpeakTts() {
        _uiState.update { it.copy(pendingAutoSpeakTts = null) }
    }

    fun translateTtsInputAndSpeak(
        customGlossary: String = "",
        engineMode: TranslationEngineMode = TranslationEngineMode.SMART_HYBRID,
        preserveNouns: Boolean = true
    ) {
        val current = _uiState.value
        val sourceText = current.ttsInputText.trim()
        if (sourceText.isBlank() || current.isTranslatingTts) return

        activeProcessJob?.cancel()
        activeProcessJob = viewModelScope.launch {
            TranslationFailureNotifier.cancelFailureNotification(appContext)
            _uiState.update {
                it.copy(
                    isTranslatingTts = true,
                    errorMessage = null,
                    lastTranslationFailure = null
                )
            }
            try {
                val translated = translateTextSmart(
                    text = sourceText,
                    sourceLang = "Auto-Detect",
                    targetLang = current.ttsLanguage,
                    customGlossary = customGlossary,
                    tone = current.translationTone,
                    engineMode = engineMode,
                    preserveNouns = preserveNouns
                )
                _uiState.update {
                    it.copy(
                        isTranslatingTts = false,
                        ttsTranslatedText = translated,
                        lastTranslationFailure = null,
                        pendingAutoSpeakTts = translated to current.ttsLanguage
                    )
                }
            } catch (e: TimeoutCancellationException) {
                val failure = TranslationFailureDiagnostics.diagnose(
                    throwable = e,
                    stageLabel = "Terjemahan Teks → Suara (${current.ttsLanguage})",
                    isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext),
                    engineAttempted = "Layanan Terjemahan"
                )
                TranslationFailureNotifier.notifyFailure(appContext, failure)
                _uiState.update {
                    it.copy(
                        isTranslatingTts = false,
                        errorMessage = failure.causeSummary,
                        lastTranslationFailure = failure
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isTranslatingTts = false) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "TTS translate-before-speak failed", e)
                val failure = TranslationFailureDiagnostics.diagnose(
                    throwable = e,
                    stageLabel = "Terjemahan Teks → Suara (${current.ttsLanguage})",
                    isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext),
                    engineAttempted = "Layanan Terjemahan"
                )
                TranslationFailureNotifier.notifyFailure(appContext, failure)
                _uiState.update {
                    it.copy(
                        isTranslatingTts = false,
                        errorMessage = failure.causeSummary,
                        lastTranslationFailure = failure
                    )
                }
            }
        }
    }

    fun copySynthesizedAudioToUri(sourceFile: File, destinationUri: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    if (!sourceFile.exists() || sourceFile.length() == 0L) {
                        throw IllegalStateException("File audio belum siap disimpan.")
                    }
                    appContext.contentResolver.openOutputStream(destinationUri)?.use { out ->
                        sourceFile.inputStream().use { input -> input.copyTo(out) }
                    } ?: throw IllegalStateException("Tidak dapat menulis file audio .WAV.")
                }
            }.onSuccess {
                showTransientMessage("Audio Text-to-Speech berhasil disimpan (.WAV)")
            }.onFailure { err ->
                showTransientMessage(err.localizedMessage ?: "Gagal menyimpan file audio.")
            }
        }
    }

    fun startRecording(
        speakerSide: VoiceSpeakerSide,
        customGlossary: String = "",
        engineMode: TranslationEngineMode = TranslationEngineMode.SMART_HYBRID,
        preserveNouns: Boolean = true
    ) {
        val current = _uiState.value
        if (current.isProcessingAudio) return
        if (current.isRecording) {
            stopRecordingAndProcess(
                customGlossary = customGlossary,
                engineMode = engineMode,
                preserveNouns = preserveNouns
            )
            return
        }

        val startResult = audioRecorder.startRecording()
        if (startResult.isFailure) {
            _uiState.update {
                it.copy(
                    errorMessage = startResult.exceptionOrNull()?.localizedMessage
                        ?: "Tidak dapat mulai merekam suara."
                )
            }
            return
        }

        TranslationFailureNotifier.cancelFailureNotification(appContext)
        _uiState.update {
            it.copy(
                isRecording = true,
                activeSpeakerSide = speakerSide,
                recordingDurationSec = 0,
                amplitudeBars = List(22) { 0.14f },
                errorMessage = null,
                lastTranslationFailure = null
            )
        }

        meterJob?.cancel()
        meterJob = viewModelScope.launch {
            val startedAtMs = System.currentTimeMillis()
            while (isActive && _uiState.value.isRecording) {
                val amp = audioRecorder.getNormalizedAmplitude()
                val elapsedSec = ((System.currentTimeMillis() - startedAtMs) / 1000L).toInt()
                _uiState.update { st ->
                    val updatedBars = (st.amplitudeBars.drop(1) + amp)
                    st.copy(
                        recordingDurationSec = elapsedSec,
                        amplitudeBars = updatedBars
                    )
                }
                if (elapsedSec >= MAX_RECORDING_SECONDS) {
                    stopRecordingAndProcess(
                        customGlossary = customGlossary,
                        engineMode = engineMode,
                        preserveNouns = preserveNouns
                    )
                    break
                }
                delay(110L)
            }
        }
    }

    fun cancelRecording() {
        meterJob?.cancel()
        meterJob = null
        audioRecorder.stopAndDiscard()
        _uiState.update {
            it.copy(
                isRecording = false,
                activeSpeakerSide = null,
                recordingDurationSec = 0,
                amplitudeBars = List(22) { 0.12f }
            )
        }
    }

    fun stopRecordingAndProcess(
        customGlossary: String = "",
        engineMode: TranslationEngineMode = TranslationEngineMode.SMART_HYBRID,
        preserveNouns: Boolean = true
    ) {
        val current = _uiState.value
        if (!current.isRecording) return

        meterJob?.cancel()
        meterJob = null
        val speakerSide = current.activeSpeakerSide ?: VoiceSpeakerSide.STT_MIC

        val readResult = audioRecorder.stopAndReadBytes()
        _uiState.update {
            it.copy(
                isRecording = false,
                activeSpeakerSide = null,
                recordingDurationSec = 0,
                amplitudeBars = List(22) { 0.12f }
            )
        }

        val audioBytes = readResult.getOrElse { err ->
            _uiState.update {
                it.copy(errorMessage = err.localizedMessage ?: "Rekaman gagal dibaca.")
            }
            return
        }

        processCapturedAudio(
            audioBytes = audioBytes,
            mimeType = "audio/mp4",
            speakerSide = speakerSide,
            sourceLabel = "Rekaman Mikrofon",
            customGlossary = customGlossary,
            engineMode = engineMode,
            preserveNouns = preserveNouns
        )
    }

    fun importAudioFile(
        uri: Uri,
        customGlossary: String = "",
        engineMode: TranslationEngineMode = TranslationEngineMode.SMART_HYBRID,
        preserveNouns: Boolean = true
    ) {
        val current = _uiState.value
        if (current.isRecording || current.isProcessingAudio) return

        activeProcessJob?.cancel()
        activeProcessJob = viewModelScope.launch {
            TranslationFailureNotifier.cancelFailureNotification(appContext)
            _uiState.update {
                it.copy(
                    isProcessingAudio = true,
                    processingLabel = "Membaca file audio...",
                    errorMessage = null,
                    lastTranslationFailure = null
                )
            }
            try {
                val (fileName, mimeType, bytes) = withContext(Dispatchers.IO) {
                    val resolver = appContext.contentResolver
                    var displayName = "Audio_Impor.m4a"
                    var fileSize = -1L
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                        ?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                                if (nameIdx >= 0) {
                                    displayName = cursor.getString(nameIdx)?.takeIf { it.isNotBlank() } ?: displayName
                                }
                                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                                    fileSize = cursor.getLong(sizeIdx)
                                }
                            }
                        }

                    if (fileSize > MAX_AUDIO_IMPORT_BYTES) {
                        throw IllegalArgumentException("Ukuran file audio terlalu besar (maksimal 15 MB).")
                    }

                    val resolvedMime = resolver.getType(uri)
                        ?: guessAudioMimeType(displayName)

                    val rawBytes = resolver.openInputStream(uri)?.use { stream ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(16 * 1024)
                        var totalRead = 0L
                        while (true) {
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            totalRead += read
                            if (totalRead > MAX_AUDIO_IMPORT_BYTES) {
                                throw IllegalArgumentException("Ukuran file audio melebihi batas 15 MB.")
                            }
                            output.write(buffer, 0, read)
                        }
                        output.toByteArray()
                    } ?: throw IllegalStateException("Tidak dapat membuka file audio yang dipilih.")

                    if (rawBytes.isEmpty()) {
                        throw IllegalArgumentException("File audio kosong atau tidak dapat dibaca.")
                    }
                    Triple(displayName, resolvedMime, rawBytes)
                }

                processCapturedAudioInternal(
                    audioBytes = bytes,
                    mimeType = mimeType,
                    speakerSide = VoiceSpeakerSide.STT_MIC,
                    sourceLabel = fileName,
                    customGlossary = customGlossary,
                    engineMode = engineMode,
                    preserveNouns = preserveNouns
                )
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isProcessingAudio = false, processingLabel = "") }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Audio import failed", e)
                val failure = TranslationFailureDiagnostics.diagnose(
                    throwable = e,
                    stageLabel = "Memproses file audio",
                    isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext)
                )
                TranslationFailureNotifier.notifyFailure(appContext, failure)
                _uiState.update {
                    it.copy(
                        isProcessingAudio = false,
                        processingLabel = "",
                        errorMessage = failure.causeSummary,
                        lastTranslationFailure = failure
                    )
                }
            }
        }
    }

    private fun processCapturedAudio(
        audioBytes: ByteArray,
        mimeType: String,
        speakerSide: VoiceSpeakerSide,
        sourceLabel: String,
        customGlossary: String,
        engineMode: TranslationEngineMode = TranslationEngineMode.SMART_HYBRID,
        preserveNouns: Boolean = true
    ) {
        activeProcessJob?.cancel()
        activeProcessJob = viewModelScope.launch {
            processCapturedAudioInternal(
                audioBytes = audioBytes,
                mimeType = mimeType,
                speakerSide = speakerSide,
                sourceLabel = sourceLabel,
                customGlossary = customGlossary,
                engineMode = engineMode,
                preserveNouns = preserveNouns
            )
        }
    }

    private suspend fun processCapturedAudioInternal(
        audioBytes: ByteArray,
        mimeType: String,
        speakerSide: VoiceSpeakerSide,
        sourceLabel: String,
        customGlossary: String,
        engineMode: TranslationEngineMode = TranslationEngineMode.SMART_HYBRID,
        preserveNouns: Boolean = true
    ) {
        val current = _uiState.value
        val isS2S = current.mode == VoiceStudioMode.SPEECH_TO_SPEECH && speakerSide != VoiceSpeakerSide.STT_MIC
        val (sourceLang, targetLang) = when {
            isS2S && speakerSide == VoiceSpeakerSide.SPEAKER_A -> current.languageA to current.languageB
            isS2S && speakerSide == VoiceSpeakerSide.SPEAKER_B -> current.languageB to current.languageA
            else -> current.languageA to current.languageB
        }
        val shouldTranslate = isS2S || current.sttTranslateEnabled

        val stageName = if (isS2S) {
            "Terjemahan Suara ↔ Suara ($sourceLang → $targetLang)"
        } else if (shouldTranslate) {
            "Transkripsi & Terjemahan Suara ($sourceLang → $targetLang)"
        } else {
            "Transkripsi Suara ($sourceLang)"
        }

        val isOnlineNow = NetworkConnectivityMonitor.isNetworkAvailable(appContext)
        if (!isOnlineNow) {
            val failure = TranslationFailureDiagnostics.diagnose(
                throwable = java.net.UnknownHostException("Perangkat tidak terhubung ke internet."),
                stageLabel = stageName,
                isDeviceOnline = false,
                documentName = sourceLabel,
                engineAttempted = "Layanan Terjemahan"
            )
            TranslationFailureNotifier.notifyFailure(appContext, failure)
            _uiState.update {
                it.copy(
                    isProcessingAudio = false,
                    processingLabel = "",
                    errorMessage = failure.causeSummary,
                    lastTranslationFailure = failure
                )
            }
            return
        }

        if (!quotaManager.hasGeminiQuotaRemaining()) {
            val failure = TranslationFailureDiagnostics.diagnose(
                throwable = IllegalStateException("Kuota token AI harian habis."),
                stageLabel = stageName,
                isDeviceOnline = true,
                documentName = sourceLabel,
                engineAttempted = "Layanan Terjemahan"
            )
            TranslationFailureNotifier.notifyFailure(appContext, failure)
            _uiState.update {
                it.copy(
                    isProcessingAudio = false,
                    processingLabel = "",
                    errorMessage = failure.causeSummary,
                    lastTranslationFailure = failure
                )
            }
            return
        }

        TranslationFailureNotifier.cancelFailureNotification(appContext)
        _uiState.update {
            it.copy(
                isProcessingAudio = true,
                processingLabel = if (shouldTranslate) {
                    "Mengenali suara & menerjemahkan..."
                } else {
                    "Mentranskripsi suara..."
                },
                errorMessage = null,
                lastTranslationFailure = null
            )
        }

        try {
            val translateInSingleGeminiCall = shouldTranslate && engineMode != TranslationEngineMode.GOOGLE_MT
            val rawResult = withContext(Dispatchers.IO) {
                aiRepository.processSpeechAudio(
                    audioBytes = audioBytes,
                    mimeType = mimeType,
                    sourceLang = sourceLang,
                    targetLang = targetLang,
                    translateOutput = translateInSingleGeminiCall,
                    customGlossary = customGlossary,
                    tone = current.translationTone,
                    onTokensUsed = { used -> quotaManager.recordGeminiTokensUsed(used) }
                )
            }

            val finalTranslated = if (shouldTranslate) {
                if (translateInSingleGeminiCall && rawResult.translatedText.isNotBlank()) {
                    rawResult.translatedText
                } else {
                    translateTextSmart(
                        text = rawResult.transcript,
                        sourceLang = rawResult.detectedLanguage.ifBlank { sourceLang },
                        targetLang = targetLang,
                        customGlossary = customGlossary,
                        tone = current.translationTone,
                        engineMode = engineMode,
                        preserveNouns = preserveNouns
                    )
                }
            } else {
                ""
            }
            val result = rawResult.copy(translatedText = finalTranslated)

            if (isS2S) {
                val timestamp = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
                val turn = VoiceTurnItem(
                    id = UUID.randomUUID().toString(),
                    speakerSide = speakerSide,
                    sourceLanguage = sourceLang,
                    targetLanguage = targetLang,
                    detectedLanguage = result.detectedLanguage,
                    transcript = result.transcript,
                    translatedText = result.translatedText,
                    timestampLabel = timestamp
                )
                _uiState.update { st ->
                    st.copy(
                        isProcessingAudio = false,
                        processingLabel = "",
                        conversationTurns = st.conversationTurns + turn,
                        pendingAutoSpeakTurn = if (st.autoSpeakTranslation) turn else null,
                        errorMessage = null,
                        lastTranslationFailure = null
                    )
                }
            } else {
                _uiState.update { st ->
                    st.copy(
                        isProcessingAudio = false,
                        processingLabel = "",
                        sttTranscript = result.transcript,
                        sttTranslatedText = result.translatedText,
                        sttDetectedLanguage = result.detectedLanguage,
                        sttSourceLabel = sourceLabel,
                        errorMessage = null,
                        lastTranslationFailure = null,
                        userMessage = if (shouldTranslate) {
                            "Transkripsi & terjemahan selesai."
                        } else {
                            "Transkripsi suara selesai."
                        }
                    )
                }
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Audio AI processing timed out", e)
            val failure = TranslationFailureDiagnostics.diagnose(
                throwable = e,
                stageLabel = stageName,
                isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext),
                documentName = sourceLabel,
                engineAttempted = "Layanan Terjemahan"
            )
            TranslationFailureNotifier.notifyFailure(appContext, failure)
            _uiState.update {
                it.copy(
                    isProcessingAudio = false,
                    processingLabel = "",
                    errorMessage = failure.causeSummary,
                    lastTranslationFailure = failure
                )
            }
        } catch (e: CancellationException) {
            _uiState.update { it.copy(isProcessingAudio = false, processingLabel = "") }
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Audio AI processing failed", e)
            val failure = TranslationFailureDiagnostics.diagnose(
                throwable = e,
                stageLabel = stageName,
                isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext),
                documentName = sourceLabel,
                engineAttempted = "Layanan Terjemahan"
            )
            TranslationFailureNotifier.notifyFailure(appContext, failure)
            _uiState.update {
                it.copy(
                    isProcessingAudio = false,
                    processingLabel = "",
                    errorMessage = failure.causeSummary,
                    lastTranslationFailure = failure
                )
            }
        }
    }

    fun retranslateEditedSttTranscript(
        customGlossary: String = "",
        engineMode: TranslationEngineMode = TranslationEngineMode.SMART_HYBRID,
        preserveNouns: Boolean = true
    ) {
        val current = _uiState.value
        val transcript = current.sttTranscript.trim()
        if (transcript.isBlank() || current.isProcessingAudio) return

        activeProcessJob?.cancel()
        activeProcessJob = viewModelScope.launch {
            TranslationFailureNotifier.cancelFailureNotification(appContext)
            _uiState.update {
                it.copy(
                    isProcessingAudio = true,
                    processingLabel = "Menerjemahkan teks transkripsi ke ${current.languageB}...",
                    errorMessage = null,
                    lastTranslationFailure = null
                )
            }
            val stageLabel = "Terjemah Ulang Transkripsi (${current.languageB})"
            try {
                val translated = translateTextSmart(
                    text = transcript,
                    sourceLang = current.sttDetectedLanguage.ifBlank { current.languageA },
                    targetLang = current.languageB,
                    customGlossary = customGlossary,
                    tone = current.translationTone,
                    engineMode = engineMode,
                    preserveNouns = preserveNouns
                )
                _uiState.update {
                    it.copy(
                        isProcessingAudio = false,
                        processingLabel = "",
                        sttTranslatedText = translated,
                        lastTranslationFailure = null,
                        userMessage = "Terjemahan teks transkripsi diperbarui."
                    )
                }
            } catch (e: TimeoutCancellationException) {
                val failure = TranslationFailureDiagnostics.diagnose(
                    throwable = e,
                    stageLabel = stageLabel,
                    isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext),
                    engineAttempted = "Layanan Terjemahan"
                )
                TranslationFailureNotifier.notifyFailure(appContext, failure)
                _uiState.update {
                    it.copy(
                        isProcessingAudio = false,
                        processingLabel = "",
                        errorMessage = failure.causeSummary,
                        lastTranslationFailure = failure
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isProcessingAudio = false, processingLabel = "") }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Retranslate STT text failed", e)
                val failure = TranslationFailureDiagnostics.diagnose(
                    throwable = e,
                    stageLabel = stageLabel,
                    isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext),
                    engineAttempted = "Layanan Terjemahan"
                )
                TranslationFailureNotifier.notifyFailure(appContext, failure)
                _uiState.update {
                    it.copy(
                        isProcessingAudio = false,
                        processingLabel = "",
                        errorMessage = failure.causeSummary,
                        lastTranslationFailure = failure
                    )
                }
            }
        }
    }

    fun exportSttTextToUri(destinationUri: Uri) {
        val current = _uiState.value
        val transcript = current.sttTranscript.trim()
        val translated = current.sttTranslatedText.trim()
        if (transcript.isBlank() && translated.isBlank()) {
            showTransientMessage("Belum ada hasil transkripsi untuk disimpan.")
            return
        }

        viewModelScope.launch {
            runCatching {
                val contentText = buildString {
                    appendLine("Scanner Translator — Speech-to-Text")
                    if (current.sttSourceLabel.isNotBlank()) {
                        appendLine("Sumber: ${current.sttSourceLabel}")
                    }
                    if (current.sttDetectedLanguage.isNotBlank()) {
                        appendLine("Bahasa Terdeteksi: ${current.sttDetectedLanguage}")
                    }
                    appendLine()
                    appendLine("=== TRANSKRIPSI ASLI ===")
                    appendLine(transcript)
                    if (translated.isNotBlank()) {
                        appendLine()
                        appendLine("=== TERJEMAHAN (${current.languageB}) ===")
                        appendLine(translated)
                    }
                }
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(destinationUri)?.use { out ->
                        out.write(contentText.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("Tidak dapat menulis file teks.")
                }
            }.onSuccess {
                showTransientMessage("Transkripsi berhasil disimpan sebagai .TXT")
            }.onFailure { err ->
                showTransientMessage(err.localizedMessage ?: "Gagal menyimpan file .TXT")
            }
        }
    }

    private suspend fun translateTextSmart(
        text: String,
        sourceLang: String,
        targetLang: String,
        customGlossary: String,
        tone: TranslationTone,
        engineMode: TranslationEngineMode,
        preserveNouns: Boolean = true
    ): String {
        quotaManager.refreshIfNewDay()
        val isOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext)

        suspend fun runGoogleMtText(isOffline: Boolean): String {
            val out = withContext(Dispatchers.IO) {
                googleMtEngine.translateText(
                    text = text,
                    sourceLang = sourceLang,
                    targetLang = targetLang,
                    customGlossary = customGlossary,
                    preserveNouns = preserveNouns,
                    isOffline = isOffline
                )
            }
            quotaManager.recordGoogleMtSaved(DailyTokenQuotaManager.ESTIMATED_TOKENS_SAVED_PER_TEXT)
            return out
        }

        if (!isOnline) {
            return runGoogleMtText(isOffline = true)
        }
        if (engineMode == TranslationEngineMode.GOOGLE_MT || !quotaManager.hasGeminiQuotaRemaining()) {
            return runGoogleMtText(isOffline = false)
        }

        return try {
            withContext(Dispatchers.IO) {
                aiRepository.translateVoiceText(
                    transcript = text,
                    sourceLang = sourceLang,
                    targetLang = targetLang,
                    customGlossary = customGlossary,
                    tone = tone,
                    onTokensUsed = { used -> quotaManager.recordGeminiTokensUsed(used) }
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val quotaHit = GeminiPdfTranslatorRepository.isQuotaExhaustedError(e)
            val offlineHit = !NetworkConnectivityMonitor.isNetworkAvailable(appContext) ||
                GeminiPdfTranslatorRepository.isNetworkOfflineError(e)
            if (quotaHit) {
                quotaManager.markGeminiQuotaExhausted()
            }
            Log.w(TAG, "Gemini AI text translation unavailable/quota exhausted/offline; switching to Google MT", e)
            runGoogleMtText(isOffline = offlineHit)
        }
    }

    private fun guessAudioMimeType(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "mp3" -> "audio/mp3"
            "wav" -> "audio/wav"
            "aac" -> "audio/aac"
            "ogg", "opus" -> "audio/opus"
            "flac" -> "audio/flac"
            "webm" -> "audio/webm"
            else -> "audio/mp4"
        }
    }

    override fun onCleared() {
        meterJob?.cancel()
        activeProcessJob?.cancel()
        audioRecorder.stopAndDiscard()
        super.onCleared()
    }
}
