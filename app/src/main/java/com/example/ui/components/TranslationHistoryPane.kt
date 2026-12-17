package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.SOURCE_LANGUAGES
import com.example.model.TARGET_LANGUAGES
import com.example.model.TranslationHistoryItem
import com.example.model.UserAccount
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.StudioAmberBright
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioEmeraldContainer
import com.example.ui.theme.StudioEmeraldLight
import com.example.ui.theme.StudioFuchsia
import com.example.ui.theme.StudioFuchsiaContainer
import com.example.ui.theme.StudioIndigo
import com.example.ui.theme.StudioIndigoContainer
import com.example.ui.theme.StudioRose
import com.example.ui.theme.StudioSky
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.StudioTealContainer
import com.example.ui.theme.StudioViolet
import com.example.util.TtsVoiceStyle
import com.example.util.TtsVoiceTone
import com.example.util.speakWithNaturalProsody
import com.example.viewmodel.HistoryUiState
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun TranslationHistoryPane(
    userAccount: UserAccount?,
    historyState: HistoryUiState?,
    onOpenAuth: () -> Unit,
    onOpenScanner: () -> Unit,
    onRetry: () -> Unit,
    onDeleteRecord: (String) -> Unit,
    onToggleFavorite: (String, Boolean) -> Unit = { _, _ -> },
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDark = LocalIsDarkTheme.current

    var ttsEngine by remember { mutableStateOf<TextToSpeech?>(null) }
    var ttsReady by remember { mutableStateOf(false) }
    var speakingItemId by remember { mutableStateOf<String?>(null) }

    DisposableEffect(context) {
        val mainHandler = Handler(Looper.getMainLooper())
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                mainHandler.post { ttsReady = true }
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        mainHandler.post {
                            val normalizedId = utteranceId
                                ?.substringBefore("_seg_")
                                ?.substringBefore("_pause_")
                            speakingItemId = normalizedId
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        mainHandler.post {
                            if (speakingItemId == utteranceId) {
                                speakingItemId = null
                            }
                        }
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        mainHandler.post {
                            val normalizedId = utteranceId
                                ?.substringBefore("_seg_")
                                ?.substringBefore("_pause_")
                            if (speakingItemId == normalizedId) {
                                speakingItemId = null
                            }
                        }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        mainHandler.post {
                            val normalizedId = utteranceId
                                ?.substringBefore("_seg_")
                                ?.substringBefore("_pause_")
                            if (speakingItemId == normalizedId) {
                                speakingItemId = null
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post {
                            val normalizedId = utteranceId
                                ?.substringBefore("_seg_")
                                ?.substringBefore("_pause_")
                            if (speakingItemId == normalizedId) {
                                speakingItemId = null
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
            ttsReady = false
            speakingItemId = null
        }
    }

    val toggleSpeakItem: (TranslationHistoryItem) -> Unit = { item ->
        val engine = ttsEngine
        if (speakingItemId == item.id) {
            runCatching { engine?.stop() }
            speakingItemId = null
        } else if (!ttsReady || engine == null) {
            onShowMessage("Mesin suara perangkat belum siap.")
        } else {
            val text = item.translatedText.trim().take(3800)
            if (text.isBlank()) {
                onShowMessage("Tidak ada teks untuk dibacakan.")
            } else {
                speakingItemId = item.id
                speakWithNaturalProsody(
                    engine = engine,
                    text = text,
                    utteranceId = item.id,
                    languageCode = item.targetLanguage,
                    tone = TtsVoiceTone.NATURAL,
                    style = TtsVoiceStyle.LUGAS
                )
            }
        }
    }

    val copyItemText: (TranslationHistoryItem) -> Unit = { item ->
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (cm != null && item.translatedText.isNotBlank()) {
            cm.setPrimaryClip(ClipData.newPlainText(item.fileName, item.translatedText))
            onShowMessage("Teks terjemahan disalin ke clipboard.")
        }
    }

    val shareItemText: (TranslationHistoryItem) -> Unit = { item ->
        if (item.translatedText.isNotBlank()) {
            runCatching {
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Terjemahan: ${item.fileName}")
                    putExtra(Intent.EXTRA_TEXT, item.translatedText)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Bagikan Teks Terjemahan"))
            }.onFailure {
                onShowMessage("Gagal membuka menu bagikan teks.")
            }
        }
    }

    if (userAccount == null) {
        GuestHistoryPromptCard(
            isDark = isDark,
            onOpenAuth = onOpenAuth,
            modifier = modifier
        )
        return
    }

    when (historyState) {
        null, HistoryUiState.Loading -> {
            Box(
                modifier = modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(color = StudioIndigo)
                    Text(
                        text = "Menyinkronkan riwayat cloud...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        is HistoryUiState.Error -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, StudioRose.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudOff,
                            contentDescription = null,
                            tint = StudioRose,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = "Gagal Memuat Riwayat",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = historyState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = onRetry,
                            modifier = Modifier.testTag("history_retry_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Coba Lagi")
                        }
                    }
                }
            }
        }

        is HistoryUiState.Success -> {
            val items = historyState.items
            if (items.isEmpty()) {
                EmptyHistoryCard(
                    isDark = isDark,
                    email = userAccount.email,
                    onOpenScanner = onOpenScanner,
                    modifier = modifier
                )
            } else {
                var searchQuery by rememberSaveable { mutableStateOf("") }
                var onlyFavorites by rememberSaveable { mutableStateOf(false) }
                var selectedLangCode by rememberSaveable { mutableStateOf<String?>(null) }

                val favoriteCount = remember(items) { items.count { it.favorite } }
                val availableLanguages = remember(items) {
                    items.map { it.targetLanguage }.filter { it.isNotBlank() }.distinct()
                }
                val filteredItems = remember(items, searchQuery, onlyFavorites, selectedLangCode) {
                    val q = searchQuery.trim().lowercase()
                    items.filter { item ->
                        val matchesFav = !onlyFavorites || item.favorite
                        val matchesLang = selectedLangCode == null || item.targetLanguage == selectedLangCode
                        val matchesQuery = q.isEmpty() ||
                            item.fileName.lowercase().contains(q) ||
                            item.translatedText.lowercase().contains(q) ||
                            item.preservedNouns.any { it.lowercase().contains(q) }
                        matchesFav && matchesLang && matchesQuery
                    }.sortedByDescending { it.favorite }
                }

                LazyColumn(
                    modifier = modifier
                        .fillMaxSize()
                        .testTag("history_list"),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "history_header") {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = if (isDark) StudioIndigo.copy(alpha = 0.2f) else StudioIndigoContainer.copy(alpha = 0.6f),
                            border = BorderStroke(1.dp, StudioIndigo.copy(alpha = 0.3f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Brush.linearGradient(listOf(StudioIndigo, StudioTeal))),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CloudDone,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Riwayat Cloud (${items.size} Dokumen)",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Tersinkronisasi otomatis ke akun ${userAccount.email}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // Search bar & Filter chips (Favorites + Languages)
                    item(key = "history_search_filter") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = {
                                    Text(
                                        text = "Cari nama file, isi teks, atau istilah...",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Search,
                                        contentDescription = "Cari riwayat",
                                        modifier = Modifier.size(19.dp)
                                    )
                                },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(
                                                imageVector = Icons.Default.Clear,
                                                contentDescription = "Hapus pencarian",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("history_search_input")
                            )

                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                item(key = "filter_all") {
                                    HistoryFilterChip(
                                        label = "Semua (${items.size})",
                                        selected = !onlyFavorites && selectedLangCode == null,
                                        accentColor = StudioIndigo,
                                        onClick = {
                                            onlyFavorites = false
                                            selectedLangCode = null
                                        },
                                        testTag = "history_filter_all"
                                    )
                                }
                                item(key = "filter_fav") {
                                    HistoryFilterChip(
                                        label = "★ Favorit ($favoriteCount)",
                                        selected = onlyFavorites,
                                        accentColor = StudioAmberBright,
                                        onClick = { onlyFavorites = !onlyFavorites },
                                        testTag = "history_filter_favorites"
                                    )
                                }
                                items(availableLanguages, key = { "lang_$it" }) { langCode ->
                                    val langLabel = (TARGET_LANGUAGES + SOURCE_LANGUAGES)
                                        .firstOrNull { it.code == langCode }?.label ?: langCode
                                    HistoryFilterChip(
                                        label = langLabel,
                                        selected = selectedLangCode == langCode,
                                        accentColor = StudioTeal,
                                        onClick = {
                                            selectedLangCode = if (selectedLangCode == langCode) null else langCode
                                        },
                                        testTag = "history_filter_lang_${langCode.lowercase()}"
                                    )
                                }
                            }
                        }
                    }

                    if (filteredItems.isEmpty()) {
                        item(key = "history_no_match") {
                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Tidak ada riwayat yang cocok",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    TextButton(
                                        onClick = {
                                            searchQuery = ""
                                            onlyFavorites = false
                                            selectedLangCode = null
                                        }
                                    ) {
                                        Text("Reset Filter")
                                    }
                                }
                            }
                        }
                    } else {
                        items(filteredItems, key = { it.id }) { item ->
                            TranslationHistoryCard(
                                item = item,
                                isDark = isDark,
                                isSpeaking = speakingItemId == item.id,
                                onCopy = { copyItemText(item) },
                                onShare = { shareItemText(item) },
                                onToggleSpeak = { toggleSpeakItem(item) },
                                onToggleFavorite = { onToggleFavorite(item.id, item.favorite) },
                                onDelete = {
                                    if (speakingItemId == item.id) {
                                        runCatching { ttsEngine?.stop() }
                                        speakingItemId = null
                                    }
                                    onDeleteRecord(item.id)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuestHistoryPromptCard(
    isDark: Boolean,
    onOpenAuth: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, StudioIndigo.copy(alpha = if (isDark) 0.4f else 0.22f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Brush.linearGradient(listOf(StudioIndigo, StudioViolet, StudioTeal))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.History,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(32.dp)
                    )
                }
                Text(
                    text = "Riwayat Terjemahan Cloud",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Masuk dengan akun Google untuk menyimpan otomatis semua hasil terjemahan Anda di cloud agar dapat disalin, didengarkan, dan diakses kembali kapan saja.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = onOpenAuth,
                    colors = ButtonDefaults.buttonColors(containerColor = StudioIndigo),
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .testTag("history_guest_signin_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.AccountCircle,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Masuk dengan Google",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyHistoryCard(
    isDark: Boolean,
    email: String,
    onOpenScanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, StudioTeal.copy(alpha = if (isDark) 0.35f else 0.22f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Brush.linearGradient(listOf(StudioTeal, StudioSky))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CloudDone,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Text(
                    text = "Belum Ada Riwayat Terjemahan",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Setiap dokumen PDF atau foto scan yang Anda terjemahkan akan otomatis tersimpan ke akun $email.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                FilledTonalButton(
                    onClick = onOpenScanner,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .testTag("history_empty_scan_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.DocumentScanner,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Scan & Terjemahkan Sekarang", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun HistoryFilterChip(
    label: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = CircleShape,
        color = if (selected) accentColor else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (selected) accentColor else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TranslationHistoryCard(
    item: TranslationHistoryItem,
    isDark: Boolean,
    isSpeaking: Boolean,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onToggleSpeak: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit
) {
    var expanded by remember(item.id) { mutableStateOf(false) }

    val formattedDate = remember(item.createdAt) {
        val date = item.createdAt?.toDate()
        if (date != null) {
            SimpleDateFormat("dd MMM yyyy • HH:mm", Locale("id", "ID")).format(date)
        } else {
            "Baru saja"
        }
    }

    val srcLabel = remember(item.sourceLanguage) {
        (SOURCE_LANGUAGES + TARGET_LANGUAGES).firstOrNull { it.code == item.sourceLanguage }?.label ?: item.sourceLanguage
    }
    val tgtLabel = remember(item.targetLanguage) {
        (TARGET_LANGUAGES + SOURCE_LANGUAGES).firstOrNull { it.code == item.targetLanguage }?.label ?: item.targetLanguage
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            when {
                isSpeaking -> StudioEmerald.copy(alpha = 0.65f)
                item.favorite -> StudioAmberBright.copy(alpha = 0.55f)
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("history_item_card_${item.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row: document title + favorite + delete buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Brush.linearGradient(listOf(StudioIndigo, StudioViolet))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Description,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = formattedDate,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.testTag("history_favorite_button_${item.id}")
                ) {
                    Icon(
                        imageVector = if (item.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (item.favorite) "Hapus dari favorit" else "Tandai favorit",
                        tint = if (item.favorite) StudioAmberBright else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("history_delete_button_${item.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Hapus riwayat terjemahan",
                        tint = StudioRose
                    )
                }
            }

            // Metadata chips row
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (isDark) StudioTeal.copy(alpha = 0.22f) else StudioTealContainer
                ) {
                    Text(
                        text = "$srcLabel → $tgtLabel",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDark) StudioEmeraldLight else StudioTeal,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = if (isDark) StudioEmerald.copy(alpha = 0.2f) else StudioEmeraldContainer
                ) {
                    Text(
                        text = formatHistoryPageBadge(item.translatedPageRange, item.pageCount),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = if (isDark) StudioEmeraldLight else StudioEmerald,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            // Translated text preview box
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = item.translatedText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = if (expanded) 40 else 4,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.translatedText.length > 220) {
                        TextButton(
                            onClick = { expanded = !expanded },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text(
                                text = if (expanded) "Ringkas" else "Lihat Selengkapnya",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Preserved noun badges (if present)
            if (item.preservedNouns.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    item.preservedNouns.take(6).forEach { noun ->
                        Surface(
                            shape = CircleShape,
                            color = if (isDark) StudioFuchsia.copy(alpha = 0.2f) else StudioFuchsiaContainer
                        ) {
                            Text(
                                text = noun,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isDark) Color(0xFFF0ABFC) else StudioFuchsia,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            // Quick Actions Row: Copy, Share, TTS Listen
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onCopy,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("history_copy_button_${item.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Salin", style = MaterialTheme.typography.labelMedium)
                }

                OutlinedButton(
                    onClick = onShare,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("history_share_button_${item.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Bagikan", style = MaterialTheme.typography.labelMedium)
                }

                Button(
                    onClick = onToggleSpeak,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isSpeaking) StudioRose else StudioTeal
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("history_tts_button_${item.id}")
                ) {
                    Icon(
                        imageVector = if (isSpeaking) Icons.Default.StopCircle else Icons.Default.VolumeUp,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isSpeaking) "Stop" else "Baca",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

internal fun formatHistoryPageBadge(rawRange: String, pageCount: Int): String {
    val trimmed = rawRange.trim()
    val safePages = pageCount.coerceAtLeast(1)
    if (trimmed.isBlank()) {
        return if (safePages == 1) "Hal 1" else "Hal 1-$safePages • $safePages Hal"
    }
    val lower = trimmed.lowercase(Locale.ROOT)
    if (lower.contains("speech") || lower.contains("giliran") || lower.contains("suara")) {
        return trimmed
    }
    val prefixed = if (lower.startsWith("hal")) trimmed else "Hal $trimmed"
    return if (safePages > 1) "$prefixed • $safePages Hal" else prefixed
}
