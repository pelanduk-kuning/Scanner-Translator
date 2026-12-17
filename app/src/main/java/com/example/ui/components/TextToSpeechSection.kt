package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioIndigo
import com.example.ui.theme.StudioRose
import com.example.ui.theme.StudioSky
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.StudioViolet
import com.example.util.TtsVoiceStyle
import com.example.util.TtsVoiceTone
import com.example.viewmodel.VoiceStudioUiState

@Composable
fun TextToSpeechSection(
    state: VoiceStudioUiState,
    isTtsReady: Boolean,
    isSpeakingTts: Boolean,
    isSynthesizingAudio: Boolean,
    activeDocumentTranslatedText: String,
    canSaveCloudHistory: Boolean,
    onInputTextChange: (String) -> Unit,
    onPasteFromClipboard: () -> Unit,
    onLoadFromDocument: () -> Unit,
    onClearInput: () -> Unit,
    onLanguageChange: (String) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onVoiceToneChange: (TtsVoiceTone) -> Unit,
    onVoiceStyleChange: (TtsVoiceStyle) -> Unit,
    onTranslateBeforeSpeakChange: (Boolean) -> Unit,
    onPlayOrStop: () -> Unit,
    onSaveAudioWav: () -> Unit,
    onShareAudioWav: () -> Unit,
    onCopyResultText: (String) -> Unit,
    onSaveToCloud: () -> Unit,
    modifier: Modifier = Modifier
) {
    val effectiveText = if (state.ttsTranslateBeforeSpeak && state.ttsTranslatedText.isNotBlank()) {
        state.ttsTranslatedText
    } else {
        state.ttsInputText
    }
    val hasInput = state.ttsInputText.isNotBlank()
    val hasPlayableText = effectiveText.isNotBlank()
    val busy = state.isTranslatingTts || isSynthesizingAudio

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .testTag("tts_studio_section"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Text Input Card
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            tonalElevation = 1.dp,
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
                    Text(
                        text = "Teks untuk Dibacakan",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${state.ttsInputText.length} / 3500",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Quick helper chips: Paste, Load from Active Document, Clear
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(enabled = !busy) { onPasteFromClipboard() }
                            .testTag("tts_paste_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = "Tempel teks dari clipboard",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Tempel",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (activeDocumentTranslatedText.isNotBlank()) {
                        Surface(
                            shape = CircleShape,
                            color = StudioTeal.copy(alpha = 0.14f),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(enabled = !busy) { onLoadFromDocument() }
                                .testTag("tts_load_doc_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Description,
                                    contentDescription = "Muat teks dari dokumen aktif",
                                    tint = StudioTeal,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Ambil Teks Dokumen",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = StudioTeal
                                )
                            }
                        }
                    }

                    if (hasInput) {
                        Surface(
                            shape = CircleShape,
                            color = StudioRose.copy(alpha = 0.12f),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(enabled = !busy) { onClearInput() }
                                .testTag("tts_clear_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Bersihkan teks",
                                    tint = StudioRose,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Hapus",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = StudioRose
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = state.ttsInputText,
                    onValueChange = onInputTextChange,
                    placeholder = {
                        Text(
                            text = "Ketik atau tempel kalimat apa saja untuk diubah menjadi suara...",
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    minLines = 4,
                    maxLines = 8,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tts_input_text_field")
                )

                // Optional Translate-before-speak toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Translate,
                            contentDescription = null,
                            tint = StudioIndigo,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "Terjemahkan dulu sebelum dibacakan",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Otomatis terjemahkan teks ke bahasa suara pilihan",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = state.ttsTranslateBeforeSpeak,
                        onCheckedChange = onTranslateBeforeSpeakChange,
                        modifier = Modifier.testTag("tts_translate_first_switch")
                    )
                }

                // Translated output preview when translate-before-speak produced text
                AnimatedVisibility(visible = state.ttsTranslateBeforeSpeak && state.ttsTranslatedText.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = StudioTeal.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, StudioTeal.copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Hasil Terjemahan (${state.ttsLanguage})",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = StudioTeal
                                )
                                TextButton(
                                    onClick = { onCopyResultText(state.ttsTranslatedText) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = "Salin hasil terjemahan",
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Salin", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Text(
                                text = state.ttsTranslatedText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // 2. Compact Voice Language Card with Hidden-by-Default Voice Settings
        var showVoiceSettings by rememberSaveable { mutableStateOf(false) }
        val speedSummary = if (kotlin.math.abs(state.ttsSpeechRate - 1.0f) < 0.05f) "1.0x" else "${state.ttsSpeechRate}x"

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TtsLanguageDropdownRow(
                    selectedCode = state.ttsLanguage,
                    onSelect = onLanguageChange
                )

                HorizontalDivider(
                    thickness = 0.6.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showVoiceSettings = !showVoiceSettings }
                        .padding(horizontal = 2.dp)
                        .testTag("toggle_tts_voice_settings_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Pengaturan Suara",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "$speedSummary • ${state.ttsVoiceTone.label} • ${state.ttsVoiceStyle.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            imageVector = if (showVoiceSettings) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = if (showVoiceSettings) "Tutup pengaturan suara" else "Buka pengaturan suara",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                AnimatedVisibility(visible = showVoiceSettings) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Speed selector
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Kecepatan Bicara",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    0.75f to "0.75x",
                                    1.0f to "1.0x",
                                    1.25f to "1.25x",
                                    1.5f to "1.5x"
                                ).forEach { (rate, label) ->
                                    val selected = kotlin.math.abs(state.ttsSpeechRate - rate) < 0.05f
                                    Surface(
                                        shape = CircleShape,
                                        color = if (selected) StudioIndigo else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 40.dp)
                                            .clip(CircleShape)
                                            .clickable { onSpeechRateChange(rate) }
                                            .testTag("tts_speed_$label")
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Voice tone selector (Natural, Rendah, Normal, Tinggi)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Nada Suara",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (state.ttsVoiceTone == TtsVoiceTone.NATURAL) {
                                    Text(
                                        text = "Intonasi & jeda alami",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StudioTeal,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                TtsVoiceTone.entries.forEach { tone ->
                                    val selected = state.ttsVoiceTone == tone
                                    Surface(
                                        shape = CircleShape,
                                        color = if (selected) StudioTeal else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 40.dp)
                                            .clip(CircleShape)
                                            .clickable { onVoiceToneChange(tone) }
                                            .testTag("tts_pitch_${tone.label.lowercase()}")
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = tone.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Direct & articulate voice profile selector
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Profil Suara",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = state.ttsVoiceStyle.description,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StudioViolet,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                TtsVoiceStyle.entries.forEach { style ->
                                    val selected = state.ttsVoiceStyle == style
                                    Surface(
                                        shape = CircleShape,
                                        color = if (selected) StudioViolet else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 40.dp)
                                            .clip(CircleShape)
                                            .clickable { onVoiceStyleChange(style) }
                                            .testTag("tts_voice_style_${style.name.lowercase()}")
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = style.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Primary Play / Stop CTA + Audio Export Row
        val ctaLabel = when {
            state.isTranslatingTts -> "Menerjemahkan Teks..."
            isSpeakingTts -> "Hentikan Suara"
            state.ttsTranslateBeforeSpeak -> "Terjemahkan & Putar Suara"
            else -> "Putar Suara"
        }

        val ctaEnabled = isTtsReady && hasInput && !isSynthesizingAudio && !state.isTranslatingTts

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color.Transparent,
            onClick = onPlayOrStop,
            enabled = ctaEnabled || isSpeakingTts,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(
                    when {
                        isSpeakingTts -> Brush.horizontalGradient(listOf(StudioRose, StudioViolet))
                        ctaEnabled -> Brush.horizontalGradient(listOf(StudioIndigo, StudioViolet, StudioTeal))
                        else -> Brush.horizontalGradient(
                            listOf(
                                MaterialTheme.colorScheme.surfaceVariant,
                                MaterialTheme.colorScheme.surfaceVariant
                            )
                        )
                    }
                )
                .testTag("tts_play_stop_button")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (state.isTranslatingTts) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Icon(
                        imageVector = if (isSpeakingTts) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = ctaLabel,
                        tint = if (ctaEnabled || isSpeakingTts) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = ctaLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (ctaEnabled || isSpeakingTts) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Export & Share Audio (.WAV) + Save to Cloud History
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onSaveAudioWav,
                enabled = isTtsReady && hasPlayableText && !busy,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("tts_save_wav_button")
            ) {
                if (isSynthesizingAudio) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                } else {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = "Simpan file audio WAV",
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Simpan .WAV",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }

            OutlinedButton(
                onClick = onShareAudioWav,
                enabled = isTtsReady && hasPlayableText && !busy,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("tts_share_wav_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = "Bagikan file audio WAV",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Bagikan Audio",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }

        if (canSaveCloudHistory && hasPlayableText) {
            Button(
                onClick = onSaveToCloud,
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = StudioEmerald,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("tts_save_cloud_button")
            ) {
                Icon(
                    imageVector = Icons.Default.CloudUpload,
                    contentDescription = "Simpan teks ke riwayat cloud",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Simpan ke Riwayat Cloud", fontWeight = FontWeight.Bold)
            }
        }

        if (!isTtsReady) {
            Text(
                text = "Menyiapkan mesin Text-to-Speech perangkat...",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }
}

@Composable
private fun TtsLanguageDropdownRow(
    selectedCode: String,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val displayLabel = VOICE_TARGET_OPTIONS.firstOrNull { it.code.equals(selectedCode, ignoreCase = true) }?.label ?: selectedCode

    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = StudioSky.copy(alpha = 0.08f),
            border = BorderStroke(1.dp, StudioSky.copy(alpha = 0.35f)),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable { expanded = true }
                .testTag("tts_language_dropdown")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Bahasa Suara",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioSky,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = displayLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = "Pilih bahasa suara",
                    tint = StudioSky,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            VOICE_TARGET_OPTIONS.forEach { opt ->
                DropdownMenuItem(
                    text = {
                        val isCurrent = opt.code.equals(selectedCode, ignoreCase = true)
                        Text(
                            text = opt.label,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCurrent) StudioSky else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(opt.code)
                    }
                )
            }
        }
    }
}
