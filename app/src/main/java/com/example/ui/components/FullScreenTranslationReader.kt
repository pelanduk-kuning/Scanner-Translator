package com.example.ui.components

import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.model.DocumentInsightSummary
import com.example.model.DocumentQaEntry
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioIndigo
import com.example.ui.theme.StudioRose
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.StudioViolet
import com.example.util.TtsVoiceStyle
import com.example.util.TtsVoiceTone
import com.example.util.speakWithNaturalProsody
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale
import java.util.UUID

private const val MIN_READER_ZOOM = 1f
private const val MAX_READER_ZOOM = 5f

private enum class FullScreenReaderTab(val label: String) {
    TRANSLATED("Hasil"),
    TEXT_AUDIO("Teks"),
    AI_INSIGHTS("AI"),
    ORIGINAL("Asli")
}

@Composable
fun FullScreenTranslatedReaderDialog(
    originalBitmap: Bitmap?,
    translatedBitmap: Bitmap?,
    translatedText: String = "",
    targetLanguageCode: String = "Indonesian",
    currentPageIndex: Int,
    totalPages: Int,
    exportedPdfFile: File?,
    isRetranslatingPage: Boolean = false,
    documentSummary: DocumentInsightSummary? = null,
    isGeneratingSummary: Boolean = false,
    summaryError: String? = null,
    qaEntries: List<DocumentQaEntry> = emptyList(),
    isAnsweringQuestion: Boolean = false,
    qaError: String? = null,
    onTranslatedTextChange: (String) -> Unit = {},
    onRetranslateCurrentPage: () -> Unit = {},
    onGenerateSummary: () -> Unit = {},
    onAskQuestion: (String) -> Unit = {},
    onExportTxt: () -> Unit = {},
    onExportDoc: () -> Unit = {},
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onDownloadPdf: () -> Unit,
    onSharePdf: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current

    var activeTab by remember { mutableStateOf(FullScreenReaderTab.TRANSLATED) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var editableText by remember(currentPageIndex) { mutableStateOf(translatedText) }
    LaunchedEffect(currentPageIndex, translatedText) {
        if (translatedText != editableText) {
            editableText = translatedText
        }
    }
    var copiedNotice by remember { mutableStateOf(false) }

    // Android built-in TextToSpeech engine
    var ttsEngine by remember { mutableStateOf<TextToSpeech?>(null) }
    var isTtsReady by remember { mutableStateOf(false) }
    var isSpeaking by remember { mutableStateOf(false) }
    var activeUtteranceId by remember { mutableStateOf<String?>(null) }

    DisposableEffect(context) {
        val mainHandler = Handler(Looper.getMainLooper())
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                mainHandler.post { isTtsReady = true }
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    private fun normalizeId(utteranceId: String?): String? =
                        utteranceId?.substringBefore("_seg_")?.substringBefore("_pause_")

                    override fun onStart(utteranceId: String?) {
                        mainHandler.post {
                            if (normalizeId(utteranceId) == activeUtteranceId) {
                                isSpeaking = true
                            }
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        mainHandler.post {
                            if (utteranceId == null || (utteranceId == activeUtteranceId && !utteranceId.contains("_seg_") && !utteranceId.contains("_pause_"))) {
                                isSpeaking = false
                                activeUtteranceId = null
                            }
                        }
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        mainHandler.post {
                            if (utteranceId == null || normalizeId(utteranceId) == activeUtteranceId) {
                                isSpeaking = false
                                activeUtteranceId = null
                            }
                        }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        mainHandler.post {
                            if (utteranceId == null || normalizeId(utteranceId) == activeUtteranceId) {
                                isSpeaking = false
                                activeUtteranceId = null
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post {
                            if (utteranceId == null || normalizeId(utteranceId) == activeUtteranceId) {
                                isSpeaking = false
                                activeUtteranceId = null
                            }
                        }
                    }
                })
            }
        }
        ttsEngine = engine
        onDispose {
            runCatching {
                engine?.stop()
                engine?.shutdown()
            }
            ttsEngine = null
            isSpeaking = false
            activeUtteranceId = null
        }
    }

    LaunchedEffect(copiedNotice) {
        if (copiedNotice) {
            delay(2000L)
            copiedNotice = false
        }
    }

    // Reset zoom/pan and stop TTS when changing pages
    LaunchedEffect(currentPageIndex) {
        scale = 1f
        offset = Offset.Zero
        ttsEngine?.stop()
        isSpeaking = false
        activeUtteranceId = null
    }

    val displayedBitmap = if (activeTab == FullScreenReaderTab.ORIGINAL && originalBitmap != null) {
        originalBitmap
    } else {
        translatedBitmap
    }?.takeIf { !it.isRecycled }
    val imageBitmap = remember(displayedBitmap) { displayedBitmap?.asImageBitmap() }

    Dialog(
        onDismissRequest = {
            ttsEngine?.stop()
            onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler {
            ttsEngine?.stop()
            onDismiss()
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF070B14))
        ) {
            val density = LocalDensity.current
            val containerWidthPx = with(density) { maxWidth.toPx() }
            val containerHeightPx = with(density) { maxHeight.toPx() }

            fun clampOffset(candidate: Offset, zoom: Float): Offset {
                if (zoom <= 1.01f) return Offset.Zero
                val maxX = ((containerWidthPx * (zoom - 1f)) / 2f).coerceAtLeast(0f)
                val maxY = ((containerHeightPx * (zoom - 1f)) / 2f).coerceAtLeast(0f)
                return Offset(
                    x = candidate.x.coerceIn(-maxX, maxX),
                    y = candidate.y.coerceIn(-maxY, maxY)
                )
            }

            if (activeTab == FullScreenReaderTab.AI_INSIGHTS) {
                DocumentAiInsightsTab(
                    summary = documentSummary,
                    isGeneratingSummary = isGeneratingSummary,
                    summaryError = summaryError,
                    qaEntries = qaEntries,
                    isAnsweringQuestion = isAnsweringQuestion,
                    qaError = qaError,
                    onGenerateSummary = onGenerateSummary,
                    onAskQuestion = onAskQuestion
                )
            } else if (activeTab == FullScreenReaderTab.TEXT_AUDIO) {
                // Editable Text + Copy + Share + Text-to-Speech View
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 74.dp, bottom = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Quick Actions: Copy, TTS Speak/Stop, Share Text
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (editableText.isNotBlank()) {
                                    clipboardManager.setText(AnnotatedString(editableText))
                                    copiedNotice = true
                                }
                            },
                            enabled = editableText.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (copiedNotice) StudioEmerald else StudioIndigo
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("fullscreen_copy_text_button")
                        ) {
                            Icon(
                                imageVector = if (copiedNotice) Icons.Default.Check else Icons.Default.ContentCopy,
                                contentDescription = "Salin teks terjemahan",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (copiedNotice) "Tersalin" else "Salin Teks",
                                maxLines = 1,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Button(
                            onClick = {
                                val engine = ttsEngine
                                if (isSpeaking) {
                                    activeUtteranceId = null
                                    engine?.stop()
                                    isSpeaking = false
                                } else if (engine != null && isTtsReady && editableText.isNotBlank()) {
                                    val uttId = UUID.randomUUID().toString()
                                    activeUtteranceId = uttId
                                    speakWithNaturalProsody(
                                        engine = engine,
                                        text = editableText,
                                        utteranceId = uttId,
                                        languageCode = targetLanguageCode,
                                        tone = TtsVoiceTone.NATURAL,
                                        style = TtsVoiceStyle.LUGAS
                                    )
                                    isSpeaking = true
                                }
                            },
                            enabled = isTtsReady && editableText.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isSpeaking) StudioRose else StudioTeal
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("fullscreen_tts_button")
                        ) {
                            Icon(
                                imageVector = if (isSpeaking) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = if (isSpeaking) "Hentikan suara" else "Baca dengan suara",
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isSpeaking) "Hentikan" else "Baca Suara",
                                maxLines = 1,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                if (editableText.isNotBlank()) {
                                    runCatching {
                                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, editableText)
                                        }
                                        context.startActivity(
                                            Intent.createChooser(sendIntent, "Bagikan Teks Terjemahan")
                                        )
                                    }
                                }
                            },
                            enabled = editableText.isNotBlank(),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.testTag("fullscreen_share_text_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Bagikan teks terjemahan",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    // Export as TXT or Word (.doc) row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onExportTxt,
                            enabled = editableText.isNotBlank(),
                            border = BorderStroke(1.dp, StudioTeal.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("fullscreen_export_txt_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = null,
                                tint = Color(0xFF5EEAD4),
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Simpan .TXT",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        OutlinedButton(
                            onClick = onExportDoc,
                            enabled = editableText.isNotBlank(),
                            border = BorderStroke(1.dp, StudioIndigo.copy(alpha = 0.65f)),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("fullscreen_export_doc_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = null,
                                tint = Color(0xFFA5B4FC),
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Simpan Word (.DOC)",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Text(
                        text = "Anda dapat menyunting, menyalin, mengekspor, atau mendengarkan teks halaman ${currentPageIndex + 1}:",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF94A3B8)
                    )

                    OutlinedTextField(
                        value = editableText,
                        onValueChange = { updated ->
                            editableText = updated
                            onTranslatedTextChange(updated)
                        },
                        placeholder = {
                            Text(
                                text = "Teks terjemahan akan tampil di sini.",
                                color = Color(0xFF64748B)
                            )
                        },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = Color(0xFF0F172A),
                            unfocusedContainerColor = Color(0xFF0F172A),
                            focusedBorderColor = StudioTeal,
                            unfocusedBorderColor = Color(0xFF334155),
                            cursorColor = Color(0xFF5EEAD4)
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .testTag("fullscreen_translated_text_editor")
                    )
                }
            } else {
                // Full-screen pinch-to-zoom, pan & double-tap zoom image canvas
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(containerWidthPx, containerHeightPx) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val newScale = (scale * zoom).coerceIn(MIN_READER_ZOOM, MAX_READER_ZOOM)
                                scale = newScale
                                offset = if (newScale > 1.01f) {
                                    clampOffset(offset + pan, newScale)
                                } else {
                                    Offset.Zero
                                }
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.25f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.25f
                                        offset = Offset.Zero
                                    }
                                }
                            )
                        }
                        .testTag("fullscreen_translation_canvas"),
                    contentAlignment = Alignment.Center
                ) {
                    if (imageBitmap != null) {
                        Image(
                            bitmap = imageBitmap,
                            contentDescription = if (activeTab == FullScreenReaderTab.ORIGINAL) {
                                "Dokumen Asli Layar Penuh"
                            } else {
                                "Hasil Terjemahan Layar Penuh"
                            },
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 4.dp, vertical = 72.dp)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offset.x
                                    translationY = offset.y
                                }
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Halaman ${currentPageIndex + 1} belum diterjemahkan",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = "Anda dapat menerjemahkan halaman ini sekarang atau beralih ke tab Asli untuk melihat halaman sumber.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF94A3B8)
                            )
                            Button(
                                onClick = onRetranslateCurrentPage,
                                enabled = !isRetranslatingPage,
                                colors = ButtonDefaults.buttonColors(containerColor = StudioTeal),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.testTag("fullscreen_translate_missing_page_button")
                            ) {
                                if (isRetranslatingPage) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Menerjemahkan...", fontWeight = FontWeight.Bold)
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Terjemahkan Halaman Ini", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // Top gradient scrim
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent)
                            )
                        )
                )

                // Bottom gradient scrim
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                            )
                        )
                )
            }

            // Floating Top Bar with 3-Mode Switcher (Hasil / Teks & Suara / Asli)
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.62f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                ) {
                    IconButton(
                        onClick = {
                            ttsEngine?.stop()
                            onDismiss()
                        },
                        modifier = Modifier.testTag("close_fullscreen_reader_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Tutup layar penuh",
                            tint = Color.White
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                ) {
                    Row(
                        modifier = Modifier.padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FullScreenReaderTab.entries.forEach { tab ->
                            val enabled = tab != FullScreenReaderTab.ORIGINAL || originalBitmap != null
                            val selected = activeTab == tab
                            Surface(
                                shape = CircleShape,
                                color = when {
                                    selected && tab == FullScreenReaderTab.TRANSLATED -> StudioTeal
                                    selected && tab == FullScreenReaderTab.TEXT_AUDIO -> StudioIndigo
                                    selected && tab == FullScreenReaderTab.AI_INSIGHTS -> StudioViolet
                                    selected -> Color(0xFF475569)
                                    else -> Color.Transparent
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .clickable(enabled = enabled) {
                                        activeTab = tab
                                        if (tab != FullScreenReaderTab.TEXT_AUDIO && isSpeaking) {
                                            ttsEngine?.stop()
                                            isSpeaking = false
                                        }
                                    }
                                    .testTag("fullscreen_tab_${tab.name.lowercase()}")
                            ) {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (enabled) Color.White else Color.White.copy(alpha = 0.35f),
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    // Re-translate current page button
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.62f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                    ) {
                        IconButton(
                            onClick = onRetranslateCurrentPage,
                            enabled = !isRetranslatingPage,
                            modifier = Modifier.testTag("fullscreen_retranslate_page_button")
                        ) {
                            if (isRetranslatingPage) {
                                CircularProgressIndicator(
                                    color = Color(0xFF5EEAD4),
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Terjemahkan ulang halaman ini",
                                    tint = Color(0xFF5EEAD4)
                                )
                            }
                        }
                    }

                    if (exportedPdfFile != null) {
                        Surface(
                            shape = CircleShape,
                            color = StudioEmerald.copy(alpha = 0.92f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
                        ) {
                            IconButton(
                                onClick = onDownloadPdf,
                                modifier = Modifier.testTag("fullscreen_download_pdf_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = "Simpan PDF terjemahan",
                                    tint = Color.White
                                )
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.62f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                        ) {
                            IconButton(
                                onClick = onSharePdf,
                                modifier = Modifier.testTag("fullscreen_share_pdf_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = "Bagikan PDF terjemahan",
                                    tint = Color.White
                                )
                            }
                        }
                    }
                }
            }

            // Floating Bottom Zoom & Page Control Dock (elevated cleanly above device home bar)
            val isImageTab = activeTab == FullScreenReaderTab.TRANSLATED || activeTab == FullScreenReaderTab.ORIGINAL
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 58.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isImageTab) {
                    Text(
                        text = if (isRetranslatingPage) {
                            "Menerjemahkan ulang halaman ${currentPageIndex + 1}..."
                        } else {
                            "Cubit layar atau ketuk 2x untuk memperbesar hasil terjemahan"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isRetranslatingPage) Color(0xFF5EEAD4) else Color.White.copy(alpha = 0.78f)
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (totalPages > 1) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.Black.copy(alpha = 0.75f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = onPrevPage,
                                    enabled = currentPageIndex > 0,
                                    modifier = Modifier.testTag("fullscreen_prev_page_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                        contentDescription = "Halaman sebelumnya",
                                        tint = if (currentPageIndex > 0) Color.White else Color.White.copy(alpha = 0.35f)
                                    )
                                }
                                Text(
                                    text = "${currentPageIndex + 1}/$totalPages",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                IconButton(
                                    onClick = onNextPage,
                                    enabled = currentPageIndex < totalPages - 1,
                                    modifier = Modifier.testTag("fullscreen_next_page_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = "Halaman berikutnya",
                                        tint = if (currentPageIndex < totalPages - 1) Color.White else Color.White.copy(alpha = 0.35f)
                                    )
                                }
                            }
                        }
                    }

                    if (isImageTab) {
                        // Zoom Controls Pill (-, Reset %, +)
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.Black.copy(alpha = 0.75f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        val next = (scale - 0.5f).coerceAtLeast(MIN_READER_ZOOM)
                                        scale = next
                                        offset = clampOffset(offset, next)
                                    },
                                    enabled = scale > MIN_READER_ZOOM + 0.01f,
                                    modifier = Modifier.testTag("fullscreen_zoom_out_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ZoomOut,
                                        contentDescription = "Perkecil hasil terjemahan",
                                        tint = if (scale > MIN_READER_ZOOM + 0.01f) Color.White else Color.White.copy(alpha = 0.35f)
                                    )
                                }

                                Surface(
                                    shape = CircleShape,
                                    color = Color.White.copy(alpha = 0.14f),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(CircleShape)
                                        .clickable {
                                            scale = 1f
                                            offset = Offset.Zero
                                        }
                                        .testTag("fullscreen_zoom_reset_button")
                                ) {
                                    Text(
                                        text = "${(scale * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        val next = (scale + 0.5f).coerceAtMost(MAX_READER_ZOOM)
                                        scale = next
                                        offset = clampOffset(offset, next)
                                    },
                                    enabled = scale < MAX_READER_ZOOM - 0.01f,
                                    modifier = Modifier.testTag("fullscreen_zoom_in_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ZoomIn,
                                        contentDescription = "Perbesar hasil terjemahan",
                                        tint = if (scale < MAX_READER_ZOOM - 0.01f) Color.White else Color.White.copy(alpha = 0.35f)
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
