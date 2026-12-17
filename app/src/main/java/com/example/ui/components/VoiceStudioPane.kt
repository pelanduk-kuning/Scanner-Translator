package com.example.ui.components

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.model.CompletedTranslationPayload
import com.example.model.TranslationTone
import com.example.model.VoiceSpeakerSide
import com.example.model.VoiceStudioMode
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioIndigo
import com.example.ui.theme.StudioIndigoDeep
import com.example.ui.theme.StudioRose
import com.example.ui.theme.StudioSky
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.StudioViolet
import com.example.util.TtsVoiceStyle
import com.example.util.TtsVoiceTone
import com.example.util.configureCrispTtsEngine
import com.example.util.speakWithNaturalProsody
import com.example.viewmodel.VoiceStudioUiState
import java.io.File
import java.util.UUID

@Composable
fun VoiceStudioPane(
    state: VoiceStudioUiState,
    customGlossary: String,
    activeDocumentTranslatedText: String = "",
    activeDocumentTargetLanguage: String = "Indonesian",
    canSaveCloudHistory: Boolean,
    onModeSelected: (VoiceStudioMode) -> Unit,
    onLanguageAChange: (String) -> Unit,
    onLanguageBChange: (String) -> Unit,
    onSwapLanguages: () -> Unit,
    onToneChange: (TranslationTone) -> Unit,
    onAutoSpeakChange: (Boolean) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onVoiceToneChange: (TtsVoiceTone) -> Unit,
    onVoiceStyleChange: (TtsVoiceStyle) -> Unit,
    onSttTranslateToggle: (Boolean) -> Unit,
    onStartRecording: (VoiceSpeakerSide) -> Unit,
    onCancelRecording: () -> Unit,
    onStopAndProcessRecording: () -> Unit,
    onPickAudioFile: () -> Unit,
    onUpdateSttTranscript: (String) -> Unit,
    onUpdateSttTranslatedText: (String) -> Unit,
    onRetranslateSttText: () -> Unit,
    onExportSttTxt: () -> Unit,
    onClearConversation: () -> Unit,
    onClearSttResult: () -> Unit,
    onUpdateTtsInput: (String) -> Unit,
    onTtsLanguageChange: (String) -> Unit,
    onTtsTranslateBeforeSpeakChange: (Boolean) -> Unit,
    onClearTtsInput: () -> Unit,
    onLoadDocumentTextToTts: (String, String) -> Unit,
    onTranslateTtsAndSpeak: () -> Unit,
    onConsumeAutoSpeakTts: () -> Unit,
    onSaveAudioWavFile: (File) -> Unit,
    onShareAudioWavFile: (File) -> Unit,
    onConsumeAutoSpeak: () -> Unit,
    onSaveToCloudHistory: (CompletedTranslationPayload) -> Unit,
    onShowMessage: (String) -> Unit,
    onDismissFailure: () -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var pendingSpeakerAfterPermission by remember { mutableStateOf<VoiceSpeakerSide?>(null) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingSpeakerAfterPermission
        pendingSpeakerAfterPermission = null
        if (granted && pending != null) {
            onStartRecording(pending)
        } else if (!granted) {
            onShowMessage("Izin mikrofon ditolak. Aktifkan izin mikrofon di Pengaturan untuk merekam suara.")
        }
    }

    val requestMicAndStart: (VoiceSpeakerSide) -> Unit = { speakerSide ->
        if (state.isRecording) {
            onStopAndProcessRecording()
        } else {
            val hasPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasPermission) {
                onStartRecording(speakerSide)
            } else {
                pendingSpeakerAfterPermission = speakerSide
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    // Android built-in TextToSpeech engine for Speech-to-Speech, STT readout & Text-to-Speech Studio
    var ttsEngine by remember { mutableStateOf<TextToSpeech?>(null) }
    var isTtsReady by remember { mutableStateOf(false) }
    var speakingItemId by remember { mutableStateOf<String?>(null) }
    var isSynthesizingAudio by remember { mutableStateOf(false) }
    val pendingSynthCallbacks = remember { mutableMapOf<String, Pair<File, (File) -> Unit>>() }

    DisposableEffect(context) {
        val mainHandler = Handler(Looper.getMainLooper())
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                mainHandler.post { isTtsReady = true }
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        mainHandler.post {
                            if (utteranceId != null && !pendingSynthCallbacks.containsKey(utteranceId)) {
                                val normalizedId = utteranceId
                                    .substringBefore("_seg_")
                                    .substringBefore("_pause_")
                                speakingItemId = normalizedId
                            }
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        mainHandler.post {
                            val synth = utteranceId?.let { pendingSynthCallbacks.remove(it) }
                            if (synth != null) {
                                isSynthesizingAudio = false
                                synth.second(synth.first)
                            } else if (speakingItemId == utteranceId) {
                                speakingItemId = null
                            }
                        }
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        mainHandler.post {
                            val synth = utteranceId?.let { pendingSynthCallbacks.remove(it) }
                            val normalizedId = utteranceId
                                ?.substringBefore("_seg_")
                                ?.substringBefore("_pause_")
                            if (synth != null) {
                                isSynthesizingAudio = false
                            } else if (speakingItemId == normalizedId) {
                                speakingItemId = null
                            }
                        }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        mainHandler.post {
                            val synth = utteranceId?.let { pendingSynthCallbacks.remove(it) }
                            val normalizedId = utteranceId
                                ?.substringBefore("_seg_")
                                ?.substringBefore("_pause_")
                            if (synth != null) {
                                runCatching { synth.first.delete() }
                                isSynthesizingAudio = false
                                onShowMessage("Gagal membuat file audio Text-to-Speech.")
                            } else if (speakingItemId == normalizedId) {
                                speakingItemId = null
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post {
                            val synth = utteranceId?.let { pendingSynthCallbacks.remove(it) }
                            val normalizedId = utteranceId
                                ?.substringBefore("_seg_")
                                ?.substringBefore("_pause_")
                            if (synth != null) {
                                runCatching { synth.first.delete() }
                                isSynthesizingAudio = false
                                onShowMessage("Gagal membuat file audio Text-to-Speech.")
                            } else if (speakingItemId == normalizedId) {
                                speakingItemId = null
                            }
                        }
                    }
                })
            }
        }
        ttsEngine = engine
        onDispose {
            pendingSynthCallbacks.clear()
            runCatching {
                engine?.stop()
                engine?.shutdown()
            }
            ttsEngine = null
            speakingItemId = null
            isSynthesizingAudio = false
        }
    }

    val speakText: (String, String, String) -> Unit = { itemId, textToSpeak, langCode ->
        val engine = ttsEngine
        if (engine == null || !isTtsReady) {
            onShowMessage("Mesin suara (TTS) sedang disiapkan. Coba lagi sebentar.")
        } else if (speakingItemId == itemId) {
            engine.stop()
            speakingItemId = null
        } else if (textToSpeak.isNotBlank()) {
            engine.stop()
            speakingItemId = itemId
            speakWithNaturalProsody(
                engine = engine,
                text = textToSpeak,
                utteranceId = itemId,
                languageCode = langCode,
                tone = state.ttsVoiceTone,
                style = state.ttsVoiceStyle,
                baseSpeechRate = state.ttsSpeechRate
            )
        }
    }

    val synthesizeAudioWav: (String, String, (File) -> Unit) -> Unit = { textToExport, langCode, onReady ->
        val engine = ttsEngine
        if (engine == null || !isTtsReady) {
            onShowMessage("Mesin suara (TTS) belum siap untuk ekspor audio.")
        } else if (textToExport.isBlank()) {
            onShowMessage("Ketik teks terlebih dahulu untuk membuat file audio.")
        } else if (!isSynthesizingAudio) {
            engine.stop()
            speakingItemId = null
            configureCrispTtsEngine(
                engine = engine,
                languageCode = langCode,
                tone = state.ttsVoiceTone,
                style = state.ttsVoiceStyle,
                baseSpeechRate = state.ttsSpeechRate
            )
            val outFile = File(context.cacheDir, "tts_audio_${System.currentTimeMillis()}.wav")
            val synthId = "synth_${UUID.randomUUID()}"
            pendingSynthCallbacks[synthId] = outFile to onReady
            isSynthesizingAudio = true
            val res = runCatching {
                engine.synthesizeToFile(textToExport.take(3500), Bundle(), outFile, synthId)
            }.getOrDefault(TextToSpeech.ERROR)
            if (res != TextToSpeech.SUCCESS) {
                pendingSynthCallbacks.remove(synthId)
                runCatching { outFile.delete() }
                isSynthesizingAudio = false
                onShowMessage("Perangkat tidak mendukung ekspor audio untuk bahasa ini.")
            }
        }
    }

    // Auto-speak translated speech in Speech-to-Speech mode
    LaunchedEffect(state.pendingAutoSpeakTurn, isTtsReady) {
        val pending = state.pendingAutoSpeakTurn
        if (pending != null && isTtsReady) {
            speakText(pending.id, pending.translatedText, pending.targetLanguage)
            onConsumeAutoSpeak()
        }
    }

    // Auto-speak after Translate-before-speak in Text-to-Speech mode
    LaunchedEffect(state.pendingAutoSpeakTts, isTtsReady) {
        val pending = state.pendingAutoSpeakTts
        if (pending != null && isTtsReady) {
            speakText("tts_studio_main", pending.first, pending.second)
            onConsumeAutoSpeakTts()
        }
    }

    // Stop TTS playback whenever user starts recording
    LaunchedEffect(state.isRecording) {
        if (state.isRecording) {
            ttsEngine?.stop()
            speakingItemId = null
        }
    }

    val shareText: (String) -> Unit = { body ->
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, body)
            }
            context.startActivity(Intent.createChooser(intent, "Bagikan Hasil Suara"))
        }.onFailure {
            onShowMessage("Tidak dapat membuka menu bagikan.")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("voice_studio_pane"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        VoiceModeSwitcherBar(
            activeMode = state.mode,
            onModeSelected = { nextMode ->
                if (nextMode != state.mode && speakingItemId != null) {
                    ttsEngine?.stop()
                    speakingItemId = null
                }
                onModeSelected(nextMode)
            }
        )

        if (state.mode != VoiceStudioMode.TEXT_TO_SPEECH) {
            VoiceLanguageToneCard(
                mode = state.mode,
                languageA = state.languageA,
                languageB = state.languageB,
                translationTone = state.translationTone,
                autoSpeakTranslation = state.autoSpeakTranslation,
                ttsSpeechRate = state.ttsSpeechRate,
                sttTranslateEnabled = state.sttTranslateEnabled,
                onLanguageAChange = onLanguageAChange,
                onLanguageBChange = onLanguageBChange,
                onSwapLanguages = onSwapLanguages,
                onToneChange = onToneChange,
                onAutoSpeakChange = onAutoSpeakChange,
                onSpeechRateChange = onSpeechRateChange,
                onSttTranslateToggle = onSttTranslateToggle
            )
        }

        // Accurate structured failure alert banner if present
        AnimatedVisibility(visible = state.lastTranslationFailure != null || !state.errorMessage.isNullOrBlank()) {
            val failure = state.lastTranslationFailure
            if (failure != null) {
                TranslationFailureAlertCard(
                    failure = failure,
                    onDismiss = onDismissFailure
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        // Processing indicator
        AnimatedVisibility(visible = state.isProcessingAudio) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.5.dp
                    )
                    Text(
                        text = state.processingLabel.ifBlank { "Memproses suara dengan Gemini AI..." },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        // Live recording waveform card
        AnimatedVisibility(visible = state.isRecording) {
            val activeLabel = when (state.activeSpeakerSide) {
                VoiceSpeakerSide.SPEAKER_A -> "${state.languageA} → ${state.languageB}"
                VoiceSpeakerSide.SPEAKER_B -> "${state.languageB} → ${state.languageA}"
                else -> "Transkripsi (${state.languageA})"
            }
            LiveRecordingWaveformCard(
                speakerLabel = activeLabel,
                durationSec = state.recordingDurationSec,
                amplitudeBars = state.amplitudeBars,
                onCancel = onCancelRecording,
                onStopAndProcess = onStopAndProcessRecording
            )
        }

        when (state.mode) {
            VoiceStudioMode.SPEECH_TO_SPEECH -> {
                SpeechToSpeechSection(
                    state = state,
                    speakingItemId = speakingItemId,
                    canSaveCloudHistory = canSaveCloudHistory,
                    onToggleSpeak = speakText,
                    onCopy = { text ->
                        clipboard.setText(AnnotatedString(text))
                        onShowMessage("Teks terjemahan disalin.")
                    },
                    onShare = shareText,
                    onClearConversation = onClearConversation,
                    onSaveConversationToCloud = {
                        val combined = state.conversationTurns.joinToString("\n\n") { turn ->
                            "[${turn.detectedLanguage}] ${turn.transcript}\n[${turn.targetLanguage}] ${turn.translatedText}"
                        }
                        if (combined.isNotBlank()) {
                            onSaveToCloudHistory(
                                CompletedTranslationPayload(
                                    id = UUID.randomUUID().toString(),
                                    fileName = "Percakapan_Suara_${state.languageA}_${state.languageB}",
                                    sourceLanguage = state.languageA,
                                    targetLanguage = state.languageB,
                                    pageCount = state.conversationTurns.size,
                                    translatedPageRange = "${state.conversationTurns.size} giliran bicara",
                                    translatedText = combined,
                                    preservedNouns = emptyList()
                                )
                            )
                        }
                    },
                    onSpeakSpeakerA = { requestMicAndStart(VoiceSpeakerSide.SPEAKER_A) },
                    onSpeakSpeakerB = { requestMicAndStart(VoiceSpeakerSide.SPEAKER_B) },
                    modifier = Modifier.weight(1f)
                )
            }

            VoiceStudioMode.SPEECH_TO_TEXT -> {
                SpeechToTextSection(
                    state = state,
                    customGlossary = customGlossary,
                    speakingItemId = speakingItemId,
                    canSaveCloudHistory = canSaveCloudHistory,
                    onStartOrStopMic = { requestMicAndStart(VoiceSpeakerSide.STT_MIC) },
                    onPickAudioFile = onPickAudioFile,
                    onUpdateSttTranscript = onUpdateSttTranscript,
                    onUpdateSttTranslatedText = onUpdateSttTranslatedText,
                    onRetranslateSttText = onRetranslateSttText,
                    onToggleSpeak = speakText,
                    onCopy = { text ->
                        clipboard.setText(AnnotatedString(text))
                        onShowMessage("Teks berhasil disalin ke clipboard.")
                    },
                    onShare = shareText,
                    onExportTxt = onExportSttTxt,
                    onClearStt = onClearSttResult,
                    onSaveToCloud = {
                        val combined = buildString {
                            append(state.sttTranscript.trim())
                            if (state.sttTranslatedText.isNotBlank()) {
                                append("\n\n--- Terjemahan (${state.languageB}) ---\n")
                                append(state.sttTranslatedText.trim())
                            }
                        }
                        if (combined.isNotBlank()) {
                            onSaveToCloudHistory(
                                CompletedTranslationPayload(
                                    id = UUID.randomUUID().toString(),
                                    fileName = "Transkripsi_${state.sttSourceLabel.ifBlank { "Suara" }}",
                                    sourceLanguage = state.sttDetectedLanguage.ifBlank { state.languageA },
                                    targetLanguage = if (state.sttTranslatedText.isNotBlank()) state.languageB else state.sttDetectedLanguage.ifBlank { state.languageA },
                                    pageCount = 1,
                                    translatedPageRange = "Speech-to-Text",
                                    translatedText = combined,
                                    preservedNouns = emptyList()
                                )
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            VoiceStudioMode.TEXT_TO_SPEECH -> {
                val effectiveTtsText = if (state.ttsTranslateBeforeSpeak && state.ttsTranslatedText.isNotBlank()) {
                    state.ttsTranslatedText
                } else {
                    state.ttsInputText
                }
                TextToSpeechSection(
                    state = state,
                    isTtsReady = isTtsReady,
                    isSpeakingTts = speakingItemId == "tts_studio_main",
                    isSynthesizingAudio = isSynthesizingAudio,
                    activeDocumentTranslatedText = activeDocumentTranslatedText,
                    canSaveCloudHistory = canSaveCloudHistory,
                    onInputTextChange = onUpdateTtsInput,
                    onPasteFromClipboard = {
                        val pasted = clipboard.getText()?.text?.trim().orEmpty()
                        if (pasted.isBlank()) {
                            onShowMessage("Clipboard kosong. Salin teks terlebih dahulu.")
                        } else {
                            onUpdateTtsInput(pasted)
                            onShowMessage("Teks ditempel dari clipboard.")
                        }
                    },
                    onLoadFromDocument = {
                        onLoadDocumentTextToTts(activeDocumentTranslatedText, activeDocumentTargetLanguage)
                    },
                    onClearInput = {
                        if (speakingItemId == "tts_studio_main") {
                            ttsEngine?.stop()
                            speakingItemId = null
                        }
                        onClearTtsInput()
                    },
                    onLanguageChange = onTtsLanguageChange,
                    onSpeechRateChange = onSpeechRateChange,
                    onVoiceToneChange = onVoiceToneChange,
                    onVoiceStyleChange = onVoiceStyleChange,
                    onTranslateBeforeSpeakChange = onTtsTranslateBeforeSpeakChange,
                    onPlayOrStop = {
                        if (speakingItemId == "tts_studio_main") {
                            ttsEngine?.stop()
                            speakingItemId = null
                        } else if (state.ttsTranslateBeforeSpeak) {
                            onTranslateTtsAndSpeak()
                        } else {
                            speakText("tts_studio_main", state.ttsInputText.trim(), state.ttsLanguage)
                        }
                    },
                    onSaveAudioWav = {
                        if (state.ttsTranslateBeforeSpeak && state.ttsTranslatedText.isBlank()) {
                            onShowMessage("Tekan 'Terjemahkan & Putar Suara' terlebih dahulu sebelum mengekspor audio hasil terjemahan.")
                        } else {
                            synthesizeAudioWav(effectiveTtsText.trim(), state.ttsLanguage, onSaveAudioWavFile)
                        }
                    },
                    onShareAudioWav = {
                        if (state.ttsTranslateBeforeSpeak && state.ttsTranslatedText.isBlank()) {
                            onShowMessage("Tekan 'Terjemahkan & Putar Suara' terlebih dahulu sebelum mengekspor audio hasil terjemahan.")
                        } else {
                            synthesizeAudioWav(effectiveTtsText.trim(), state.ttsLanguage, onShareAudioWavFile)
                        }
                    },
                    onCopyResultText = { text ->
                        clipboard.setText(AnnotatedString(text))
                        onShowMessage("Teks berhasil disalin ke clipboard.")
                    },
                    onSaveToCloud = {
                        val body = effectiveTtsText.trim()
                        if (body.isNotBlank()) {
                            onSaveToCloudHistory(
                                CompletedTranslationPayload(
                                    id = UUID.randomUUID().toString(),
                                    fileName = "Text_to_Speech_${state.ttsLanguage}",
                                    sourceLanguage = if (state.ttsTranslateBeforeSpeak) "Auto-Detect" else state.ttsLanguage,
                                    targetLanguage = state.ttsLanguage,
                                    pageCount = 1,
                                    translatedPageRange = "Text-to-Speech",
                                    translatedText = body,
                                    preservedNouns = emptyList()
                                )
                            )
                            onShowMessage("Teks TTS disimpan ke Riwayat Cloud.")
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SpeechToSpeechSection(
    state: VoiceStudioUiState,
    speakingItemId: String?,
    canSaveCloudHistory: Boolean,
    onToggleSpeak: (String, String, String) -> Unit,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
    onClearConversation: () -> Unit,
    onSaveConversationToCloud: () -> Unit,
    onSpeakSpeakerA: () -> Unit,
    onSpeakSpeakerB: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()

    LaunchedEffect(state.conversationTurns.size) {
        if (state.conversationTurns.isNotEmpty()) {
            listState.animateScrollToItem(state.conversationTurns.lastIndex)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (state.conversationTurns.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Percakapan (${state.conversationTurns.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (canSaveCloudHistory) {
                        TextButton(
                            onClick = onSaveConversationToCloud,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("s2s_save_cloud_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudUpload,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Simpan Cloud", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    TextButton(
                        onClick = onClearConversation,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("s2s_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Bersihkan", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            if (state.conversationTurns.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(listOf(StudioIndigo, StudioViolet, StudioTeal))
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.RecordVoiceOver,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "Penerjemah Suara 2-Arah Real-Time",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Tekan salah satu tombol mikrofon di bawah, ucapkan kalimat, lalu tekan Selesai. Gemini AI akan mengenali suara, menerjemahkan, dan membacakannya secara otomatis.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 6.dp)
                ) {
                    items(state.conversationTurns, key = { it.id }) { turn ->
                        VoiceConversationTurnCard(
                            turn = turn,
                            isSpeakingThis = speakingItemId == turn.id,
                            onToggleSpeak = {
                                onToggleSpeak(turn.id, turn.translatedText, turn.targetLanguage)
                            },
                            onCopy = {
                                onCopy("${turn.transcript}\n\n${turn.translatedText}")
                            },
                            onShare = {
                                onShare("${turn.detectedLanguage}: ${turn.transcript}\n\n${turn.targetLanguage}: ${turn.translatedText}")
                            }
                        )
                    }
                }
            }
        }

        // Bottom dual mic controls for 2-way conversation
        if (!state.isRecording) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DualSpeechMicButton(
                    label = state.languageA,
                    subtitle = "→ ${state.languageB}",
                    isActive = false,
                    enabled = !state.isProcessingAudio,
                    gradientColors = listOf(StudioIndigoDeep, StudioIndigo),
                    onClick = onSpeakSpeakerA,
                    modifier = Modifier.weight(1f),
                    testTag = "s2s_mic_speaker_a_button"
                )
                DualSpeechMicButton(
                    label = state.languageB,
                    subtitle = "→ ${state.languageA}",
                    isActive = false,
                    enabled = !state.isProcessingAudio,
                    gradientColors = listOf(StudioTeal, StudioSky),
                    onClick = onSpeakSpeakerB,
                    modifier = Modifier.weight(1f),
                    testTag = "s2s_mic_speaker_b_button"
                )
            }
        }
    }
}

@Composable
private fun SpeechToTextSection(
    state: VoiceStudioUiState,
    customGlossary: String,
    speakingItemId: String?,
    canSaveCloudHistory: Boolean,
    onStartOrStopMic: () -> Unit,
    onPickAudioFile: () -> Unit,
    onUpdateSttTranscript: (String) -> Unit,
    onUpdateSttTranslatedText: (String) -> Unit,
    onRetranslateSttText: () -> Unit,
    onToggleSpeak: (String, String, String) -> Unit,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
    onExportTxt: () -> Unit,
    onClearStt: () -> Unit,
    onSaveToCloud: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Primary action bar: Record Voice + Import Audio File
        if (!state.isRecording) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DualSpeechMicButton(
                    label = "Rekam Suara",
                    subtitle = "Ubah ucapan jadi teks",
                    isActive = false,
                    enabled = !state.isProcessingAudio,
                    gradientColors = listOf(StudioTeal, StudioEmerald),
                    onClick = onStartOrStopMic,
                    modifier = Modifier.weight(1.25f),
                    testTag = "stt_record_mic_button"
                )
                OutlinedButton(
                    onClick = onPickAudioFile,
                    enabled = !state.isProcessingAudio,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.2.dp, StudioIndigo.copy(alpha = 0.45f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 64.dp)
                        .testTag("stt_import_audio_button")
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.AudioFile,
                            contentDescription = "Impor file audio",
                            tint = StudioIndigo,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Impor Audio",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = StudioIndigo
                        )
                    }
                }
            }
        }

        if (state.sttTranscript.isBlank() && state.sttTranslatedText.isBlank()) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(StudioTeal, StudioSky))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text(
                        text = "Transkripsi Suara & File Audio Akurat",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Rekam rapat, kuliah, catatan suara, atau impor file audio (MP3, M4A, WAV, AAC, OGG hingga 15 MB) untuk diubah menjadi teks rapi yang bisa langsung diedit, diterjemahkan, dan disimpan ke .TXT.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    if (customGlossary.isNotBlank()) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "Glosarium Studio aktif otomatis",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        } else {
            // Transcript result card
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Hasil Transkripsi Asli",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            val meta = listOfNotNull(
                                state.sttSourceLabel.takeIf { it.isNotBlank() },
                                state.sttDetectedLanguage.takeIf { it.isNotBlank() }?.let { "Bahasa: $it" }
                            ).joinToString(" • ")
                            if (meta.isNotBlank()) {
                                Text(
                                    text = meta,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StudioTeal
                                )
                            }
                        }
                        IconButton(
                            onClick = onClearStt,
                            modifier = Modifier.testTag("stt_clear_result_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = "Bersihkan transkripsi",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    OutlinedTextField(
                        value = state.sttTranscript,
                        onValueChange = onUpdateSttTranscript,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp)
                            .testTag("stt_transcript_editor"),
                        shape = RoundedCornerShape(14.dp),
                        placeholder = { Text("Teks hasil transkripsi akan muncul di sini...") }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val isSpeakingOrig = speakingItemId == "stt_orig"
                        OutlinedButton(
                            onClick = {
                                onToggleSpeak(
                                    "stt_orig",
                                    state.sttTranscript,
                                    state.sttDetectedLanguage.ifBlank { state.languageA }
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = 40.dp)
                        ) {
                            Icon(
                                imageVector = if (isSpeakingOrig) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "Putar teks transkripsi",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isSpeakingOrig) "Stop" else "Putar", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = { onCopy(state.sttTranscript) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = 40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Salin transkripsi",
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Salin", style = MaterialTheme.typography.labelMedium)
                        }
                        Button(
                            onClick = onRetranslateSttText,
                            enabled = !state.isProcessingAudio && state.sttTranscript.isNotBlank(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp)
                                .testTag("stt_retranslate_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Terjemahkan", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            // Translation result card (if translated)
            if (state.sttTranslatedText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, StudioIndigo.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Terjemahan (${state.languageB})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = StudioIndigo
                        )
                        OutlinedTextField(
                            value = state.sttTranslatedText,
                            onValueChange = onUpdateSttTranslatedText,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 110.dp)
                                .testTag("stt_translated_editor"),
                            shape = RoundedCornerShape(14.dp)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val isSpeakingTrans = speakingItemId == "stt_trans"
                            Button(
                                onClick = {
                                    onToggleSpeak("stt_trans", state.sttTranslatedText, state.languageB)
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isSpeakingTrans) StudioRose else StudioIndigo,
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 40.dp)
                            ) {
                                Icon(
                                    imageVector = if (isSpeakingTrans) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = "Putar hasil terjemahan",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (isSpeakingTrans) "Stop" else "Putar Suara",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            OutlinedButton(
                                onClick = { onCopy(state.sttTranslatedText) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Salin terjemahan",
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Salin", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            // Export / Share / Save Cloud actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onExportTxt,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 46.dp)
                        .testTag("stt_export_txt_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Description,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Simpan .TXT", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = {
                        val combined = buildString {
                            append(state.sttTranscript.trim())
                            if (state.sttTranslatedText.isNotBlank()) {
                                append("\n\n[${state.languageB}]\n")
                                append(state.sttTranslatedText.trim())
                            }
                        }
                        onShare(combined)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 46.dp)
                        .testTag("stt_share_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Bagikan", style = MaterialTheme.typography.labelMedium)
                }
            }

            if (canSaveCloudHistory) {
                Button(
                    onClick = onSaveToCloud,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StudioViolet,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("stt_save_cloud_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.CloudUpload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Simpan Hasil ke Riwayat Cloud", fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
    }
}
