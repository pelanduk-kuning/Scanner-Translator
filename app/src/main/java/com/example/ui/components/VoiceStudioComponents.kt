package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.LanguageOption
import com.example.model.SOURCE_LANGUAGES
import com.example.model.TARGET_LANGUAGES
import com.example.model.TranslationTone
import com.example.model.VoiceSpeakerSide
import com.example.model.VoiceStudioMode
import com.example.model.VoiceTurnItem
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioIndigo
import com.example.ui.theme.StudioIndigoDeep
import com.example.ui.theme.StudioRose
import com.example.ui.theme.StudioSky
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.StudioViolet

internal val VOICE_TARGET_OPTIONS: List<LanguageOption> = TARGET_LANGUAGES

@Composable
fun VoiceModeSwitcherBar(
    activeMode: VoiceStudioMode,
    onModeSelected: (VoiceStudioMode) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            VoiceStudioMode.entries.forEach { mode ->
                val selected = activeMode == mode
                val gradient = when (mode) {
                    VoiceStudioMode.SPEECH_TO_SPEECH -> listOf(StudioIndigoDeep, StudioViolet)
                    VoiceStudioMode.SPEECH_TO_TEXT -> listOf(StudioTeal, StudioSky)
                    VoiceStudioMode.TEXT_TO_SPEECH -> listOf(StudioViolet, StudioTeal)
                }
                val icon = when (mode) {
                    VoiceStudioMode.SPEECH_TO_SPEECH -> Icons.Default.RecordVoiceOver
                    VoiceStudioMode.SPEECH_TO_TEXT -> Icons.Default.GraphicEq
                    VoiceStudioMode.TEXT_TO_SPEECH -> Icons.AutoMirrored.Filled.VolumeUp
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (selected) Brush.horizontalGradient(gradient)
                            else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                        )
                        .clickable { onModeSelected(mode) }
                        .padding(horizontal = 6.dp, vertical = 7.dp)
                        .testTag("voice_mode_${mode.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = mode.label,
                            tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun VoiceLanguageToneCard(
    mode: VoiceStudioMode,
    languageA: String,
    languageB: String,
    translationTone: TranslationTone,
    autoSpeakTranslation: Boolean,
    ttsSpeechRate: Float,
    sttTranslateEnabled: Boolean,
    onLanguageAChange: (String) -> Unit,
    onLanguageBChange: (String) -> Unit,
    onSwapLanguages: () -> Unit,
    onToneChange: (TranslationTone) -> Unit,
    onAutoSpeakChange: (Boolean) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onSttTranslateToggle: (Boolean) -> Unit
) {
    var showVoiceOptions by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VoiceLanguageSelector(
                    label = if (mode == VoiceStudioMode.SPEECH_TO_SPEECH) "Bahasa A" else "Sumber",
                    selectedCode = languageA,
                    options = if (mode == VoiceStudioMode.SPEECH_TO_SPEECH) VOICE_TARGET_OPTIONS else SOURCE_LANGUAGES,
                    accentColor = StudioIndigo,
                    onSelect = onLanguageAChange,
                    modifier = Modifier.weight(1f),
                    testTag = "voice_lang_a_dropdown"
                )

                IconButton(
                    onClick = onSwapLanguages,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .testTag("voice_swap_languages_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.SwapHoriz,
                        contentDescription = "Tukar bahasa A dan B",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                VoiceLanguageSelector(
                    label = if (mode == VoiceStudioMode.SPEECH_TO_SPEECH) "Bahasa B" else "Terjemahan",
                    selectedCode = languageB,
                    options = VOICE_TARGET_OPTIONS,
                    accentColor = StudioTeal,
                    onSelect = onLanguageBChange,
                    modifier = Modifier.weight(1f),
                    testTag = "voice_lang_b_dropdown"
                )
            }

            // Quiet collapsible toggle for voice settings (hidden by default for simplicity)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showVoiceOptions = !showVoiceOptions }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .testTag("voice_options_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Pengaturan Suara",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = if (showVoiceOptions) "Sembunyikan" else "Atur",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            androidx.compose.animation.AnimatedVisibility(visible = showVoiceOptions) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TranslationTone.entries.forEach { tone ->
                            val selected = translationTone == tone
                            Surface(
                                shape = CircleShape,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .clickable { onToneChange(tone) }
                                    .testTag("voice_tone_${tone.name.lowercase()}")
                            ) {
                                Text(
                                    text = tone.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 7.dp)
                                )
                            }
                        }
                    }

                    if (mode == VoiceStudioMode.SPEECH_TO_SPEECH) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Switch(
                                    checked = autoSpeakTranslation,
                                    onCheckedChange = onAutoSpeakChange,
                                    modifier = Modifier.testTag("voice_auto_speak_switch")
                                )
                                Text(
                                    text = "Auto-Suara",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(0.75f to "0.75x", 1.0f to "1x", 1.25f to "1.25x", 1.5f to "1.5x").forEach { (rate, label) ->
                                    val isSelected = kotlin.math.abs(ttsSpeechRate - rate) < 0.05f
                                    Surface(
                                        shape = CircleShape,
                                        color = if (isSelected) StudioViolet else MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable { onSpeechRateChange(rate) }
                                            .testTag("voice_rate_$label")
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Sekaligus terjemahkan ke $languageB",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = sttTranslateEnabled,
                                onCheckedChange = onSttTranslateToggle,
                                modifier = Modifier.testTag("stt_translate_toggle_switch")
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceLanguageSelector(
    label: String,
    selectedCode: String,
    options: List<LanguageOption>,
    accentColor: Color,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String
) {
    var expanded by remember { mutableStateOf(false) }
    val displayLabel = options.firstOrNull { it.code.equals(selectedCode, ignoreCase = true) }?.label ?: selectedCode

    Box(modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = accentColor.copy(alpha = 0.08f),
            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.3f)),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable { expanded = true }
                .testTag(testTag)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = displayLabel,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = "Pilih $label",
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { opt ->
                DropdownMenuItem(
                    text = {
                        val isCurrent = opt.code.equals(selectedCode, ignoreCase = true)
                        Text(
                            text = opt.label,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCurrent) accentColor else MaterialTheme.colorScheme.onSurface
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

@Composable
fun LiveRecordingWaveformCard(
    speakerLabel: String,
    durationSec: Int,
    amplitudeBars: List<Float>,
    onCancel: () -> Unit,
    onStopAndProcess: () -> Unit
) {
    val minutes = durationSec / 60
    val seconds = durationSec % 60
    val timeFormatted = "%02d:%02d".format(minutes, seconds)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = StudioRose.copy(alpha = 0.1f),
        border = BorderStroke(1.5.dp, StudioRose.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("live_recording_waveform_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(StudioRose)
                    )
                    Text(
                        text = "Merekam: $speakerLabel",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = StudioRose
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = StudioRose
                ) {
                    Text(
                        text = timeFormatted,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Live equalizer bars
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
            ) {
                amplitudeBars.forEach { amp ->
                    val animatedHeight by animateFloatAsState(
                        targetValue = (amp * 44f).coerceIn(6f, 44f),
                        animationSpec = tween(durationMillis = 90),
                        label = "voice_bar"
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(animatedHeight.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(StudioRose, StudioViolet)
                                )
                            )
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    border = BorderStroke(1.dp, StudioRose.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("cancel_recording_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = null,
                        tint = StudioRose,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Batal", color = StudioRose, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = onStopAndProcess,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StudioRose,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .weight(1.4f)
                        .heightIn(min = 48.dp)
                        .testTag("stop_and_process_recording_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Selesai & Proses", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun VoiceConversationTurnCard(
    turn: VoiceTurnItem,
    isSpeakingThis: Boolean,
    onToggleSpeak: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit
) {
    val isSpeakerA = turn.speakerSide == VoiceSpeakerSide.SPEAKER_A
    val accent = if (isSpeakerA) StudioIndigo else StudioTeal

    Surface(
        shape = RoundedCornerShape(
            topStart = 20.dp,
            topEnd = 20.dp,
            bottomStart = if (isSpeakerA) 6.dp else 20.dp,
            bottomEnd = if (isSpeakerA) 20.dp else 6.dp
        ),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.32f)),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("voice_turn_card_${turn.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = CircleShape,
                    color = accent.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = "${turn.detectedLanguage} → ${turn.targetLanguage}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Text(
                    text = turn.timestampLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Original transcript
            Text(
                text = turn.transcript,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // Translated speech
            Text(
                text = turn.translatedText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onToggleSpeak,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isSpeakingThis) StudioRose else accent,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .testTag("voice_turn_speak_${turn.id}")
                ) {
                    Icon(
                        imageVector = if (isSpeakingThis) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = if (isSpeakingThis) "Hentikan suara" else "Putar terjemahan suara",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isSpeakingThis) "Stop" else "Putar Suara",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = onCopy,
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

                IconButton(
                    onClick = onShare,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Bagikan terjemahan suara",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun DualSpeechMicButton(
    label: String,
    subtitle: String,
    isActive: Boolean,
    enabled: Boolean,
    gradientColors: List<Color>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (!enabled) {
                    Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.surfaceVariant,
                            MaterialTheme.colorScheme.surfaceVariant
                        )
                    )
                } else if (isActive) {
                    Brush.horizontalGradient(listOf(StudioRose, StudioEmerald))
                } else {
                    Brush.horizontalGradient(gradientColors)
                }
            )
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = if (isActive) Icons.Default.Stop else Icons.Default.Mic,
                contentDescription = label,
                tint = if (enabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (enabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (enabled) Color.White.copy(alpha = 0.85f)
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
