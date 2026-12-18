package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.UserAccountRepository
import com.example.model.LanguageOption
import com.example.model.LoadedPdfDocument
import com.example.model.LogLevel
import com.example.model.ProcessLogEntry
import com.example.model.SOURCE_LANGUAGES
import com.example.model.TARGET_LANGUAGES
import com.example.model.TranslationStatus
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAmberBright
import com.example.ui.theme.StudioAmberContainer
import com.example.ui.theme.StudioConsoleBg
import com.example.ui.theme.StudioConsoleText
import com.example.ui.theme.StudioCoral
import com.example.ui.theme.StudioCoralContainer
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioEmeraldContainer
import com.example.ui.theme.StudioEmeraldLight
import com.example.ui.theme.StudioFuchsia
import com.example.ui.theme.StudioFuchsiaContainer
import com.example.ui.theme.StudioIndigo
import com.example.ui.theme.StudioIndigoContainer
import com.example.ui.theme.StudioIndigoLight
import com.example.ui.theme.StudioRose
import com.example.ui.theme.StudioRoseContainer
import com.example.ui.theme.StudioSky
import com.example.ui.theme.StudioSkyContainer
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.StudioTealContainer
import com.example.ui.theme.StudioViolet
import com.example.ui.theme.StudioVioletContainer
import com.example.util.TranslationFailureInfo
import java.util.Locale

@Composable
fun StudioSectionHeader(
    stepNumber: String,
    title: String,
    accentGradient: List<Color>,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Brush.linearGradient(accentGradient)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stepNumber,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (trailing != null) {
            trailing()
        }
    }
}

@Composable
fun UploadPdfCard(
    loadedDocument: LoadedPdfDocument?,
    isLoadingDocument: Boolean,
    isTranslating: Boolean,
    onPickPdf: () -> Unit,
    onOpenScanner: () -> Unit,
    onLoadSamplePdf: () -> Unit,
    onRemoveDocument: () -> Unit
) {
    @Suppress("UNUSED_EXPRESSION")
    onLoadSamplePdf

    val isDark = isSystemInDarkTheme()
    val controlsEnabled = !isTranslating && !isLoadingDocument

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Dokumen",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (loadedDocument == null) {
                // Clean, calm primary upload drop zone
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.24f else 0.38f),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.35f else 0.22f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = controlsEnabled) { onPickPdf() }
                        .testTag("pick_pdf_zone")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.UploadFile,
                                contentDescription = "Pilih file PDF",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Text(
                            text = "Pilih File PDF",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Format PDF hingga 225 MB",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Single clean secondary button for camera scan (no duplicate scan buttons)
                FilledTonalButton(
                    onClick = onOpenScanner,
                    enabled = controlsEnabled,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("open_scanner_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.DocumentScanner,
                        contentDescription = "Scan dokumen dengan kamera",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Scan Dokumen dengan Kamera",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                // Compact active document card once a PDF is loaded
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDark) 0.45f else 0.5f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = loadedDocument.fileName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sizeMb = String.format(
                                Locale.US,
                                "%.2f MB",
                                loadedDocument.fileSizeBytes / (1024f * 1024f)
                            )
                            Text(
                                text = "$sizeMb • ${loadedDocument.pageCount} Halaman",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = onRemoveDocument,
                            enabled = !isTranslating,
                            modifier = Modifier.testTag("remove_pdf_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Hapus dokumen",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Compact quick-replace actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onPickPdf,
                        enabled = controlsEnabled,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("pick_pdf_zone")
                    ) {
                        Icon(
                            imageVector = Icons.Default.UploadFile,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Ganti PDF", style = MaterialTheme.typography.labelLarge)
                    }
                    FilledTonalButton(
                        onClick = onOpenScanner,
                        enabled = controlsEnabled,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("open_scanner_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DocumentScanner,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Scan Baru", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            AnimatedVisibility(visible = isLoadingDocument) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = "Memuat dokumen PDF...",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }
}

@Composable
fun LanguageGlossaryCard(
    sourceLanguage: String,
    targetLanguage: String,
    glossaryText: String,
    onSourceLanguageChange: (String) -> Unit,
    onTargetLanguageChange: (String) -> Unit,
    onGlossaryTextChange: (String) -> Unit
) {
    val isDark = isSystemInDarkTheme()

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, StudioTeal.copy(alpha = if (isDark) 0.35f else 0.22f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(Brush.horizontalGradient(listOf(StudioTeal, StudioSky, StudioEmerald)))
            )

            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StudioSectionHeader(
                    stepNumber = "2",
                    title = "Bahasa & Kata Benda",
                    accentGradient = listOf(StudioTeal, StudioSky)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LanguageDropdownField(
                        label = "Bahasa Sumber",
                        selectedCode = sourceLanguage,
                        options = SOURCE_LANGUAGES,
                        accentColor = StudioTeal,
                        onSelected = onSourceLanguageChange,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("source_language_dropdown")
                    )

                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(StudioTeal, StudioSky))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Ke bahasa target",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    LanguageDropdownField(
                        label = "Bahasa Target",
                        selectedCode = targetLanguage,
                        options = TARGET_LANGUAGES,
                        accentColor = StudioSky,
                        onSelected = onTargetLanguageChange,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("target_language_dropdown")
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Istilah Khusus (Opsional)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            shape = CircleShape,
                            color = if (isDark) StudioFuchsia.copy(alpha = 0.25f) else StudioFuchsiaContainer,
                            border = BorderStroke(1.dp, StudioFuchsia.copy(alpha = 0.3f))
                        ) {
                            Text(
                                text = "Auto-Deteksi AI",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isDark) Color(0xFFF0ABFC) else StudioFuchsia,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = glossaryText,
                        onValueChange = onGlossaryTextChange,
                        placeholder = {
                            Text(
                                text = "PT Nusantara Tech, Jakarta, Quantum Core, ISO-9001",
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        minLines = 2,
                        maxLines = 3,
                        textStyle = MaterialTheme.typography.bodySmall,
                        shape = MaterialTheme.shapes.medium,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = StudioTeal,
                            unfocusedBorderColor = StudioTeal.copy(alpha = 0.3f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("glossary_input")
                    )

                    Text(
                        text = "Gemini AI otomatis mempertahankan nama orang, tempat, merek, dan kode teknis dalam bahasa aslinya.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguageDropdownField(
    label: String,
    selectedCode: String,
    options: List<LanguageOption>,
    accentColor: Color,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = options.firstOrNull { it.code == selectedCode }?.label ?: selectedCode

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            textStyle = MaterialTheme.typography.bodySmall,
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accentColor,
                focusedLabelColor = accentColor,
                unfocusedBorderColor = accentColor.copy(alpha = 0.32f)
            ),
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label, style = MaterialTheme.typography.bodyMedium) },
                    onClick = {
                        onSelected(option.code)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
fun PreservationRulesCard(
    preserveNouns: Boolean,
    preserveLayout: Boolean,
    preserveTypography: Boolean,
    canTranslate: Boolean,
    isTranslating: Boolean,
    onPreserveNounsChange: (Boolean) -> Unit,
    onPreserveLayoutChange: (Boolean) -> Unit,
    onPreserveTypographyChange: (Boolean) -> Unit,
    onTranslateClick: () -> Unit,
    remainingTokens: Int = UserAccountRepository.INITIAL_FREE_TOKENS,
    requiredTokens: Int = 1
) {
    val isDark = isSystemInDarkTheme()
    val hasEnoughTokens = remainingTokens >= requiredTokens.coerceAtLeast(1)

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, StudioViolet.copy(alpha = if (isDark) 0.35f else 0.2f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(Brush.horizontalGradient(listOf(StudioFuchsia, StudioViolet, StudioAmberBright)))
            )

            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StudioSectionHeader(
                    stepNumber = "3",
                    title = "Presisi Tata Letak & Tipografi",
                    accentGradient = listOf(StudioCoral, StudioAmberBright),
                    trailing = {
                        TokenQuotaBadge(
                            remainingTokens = remainingTokens,
                            modifier = Modifier.testTag("step3_token_quota_badge")
                        )
                    }
                )

                RuleToggleRow(
                    icon = Icons.Default.BookmarkAdded,
                    accentColor = StudioFuchsia,
                    accentContainer = if (isDark) StudioFuchsia.copy(alpha = 0.16f) else StudioFuchsiaContainer.copy(alpha = 0.55f),
                    title = "Pertahankan Bahasa Asli Kata Benda",
                    subtitle = "Nama orang, perusahaan, lokasi, produk & kode teknis tidak diterjemahkan.",
                    checked = preserveNouns,
                    onCheckedChange = onPreserveNounsChange,
                    testTag = "toggle_preserve_nouns"
                )
                RuleToggleRow(
                    icon = Icons.Default.GridView,
                    accentColor = StudioEmerald,
                    accentContainer = if (isDark) StudioEmerald.copy(alpha = 0.16f) else StudioEmeraldContainer.copy(alpha = 0.55f),
                    title = "Kunci Posisi Gambar & Bentuk Tabel",
                    subtitle = "Mempertahankan koordinat X/Y, garis sel tabel, dan ilustrasi asli 100%.",
                    checked = preserveLayout,
                    onCheckedChange = onPreserveLayoutChange,
                    testTag = "toggle_preserve_layout"
                )
                RuleToggleRow(
                    icon = Icons.Default.TextFields,
                    accentColor = StudioAmber,
                    accentContainer = if (isDark) StudioAmber.copy(alpha = 0.16f) else StudioAmberContainer.copy(alpha = 0.6f),
                    title = "Samakan Ukuran, Jenis, Tebal & Miring",
                    subtitle = "Deteksi otomatis Serif/Sans/Mono, ukuran pt, Bold, dan Italic.",
                    checked = preserveTypography,
                    onCheckedChange = onPreserveTypographyChange,
                    testTag = "toggle_preserve_typo"
                )

                // Status ringkasan kuota pemakaian sebelum eksekusi
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (hasEnoughTokens) {
                        if (isDark) StudioEmerald.copy(alpha = 0.14f) else StudioEmeraldContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                    },
                    border = BorderStroke(
                        1.dp,
                        if (hasEnoughTokens) StudioEmerald.copy(alpha = 0.35f)
                        else MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (hasEnoughTokens) Icons.Default.Bolt else Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = if (hasEnoughTokens) {
                                if (isDark) StudioEmeraldLight else StudioEmerald
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (hasEnoughTokens) {
                                "Biaya terjemahan: ${requiredTokens.coerceAtLeast(1)} token • Sisa kuota Anda: $remainingTokens token gratis."
                            } else {
                                "Kuota tidak cukup (butuh ${requiredTokens.coerceAtLeast(1)} token, sisa $remainingTokens). Isi ulang otomatis besok."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (hasEnoughTokens) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            }
                        )
                    }
                }

                // Vibrant Gradient Primary Translate CTA
                val ctaEnabled = canTranslate && !isTranslating && hasEnoughTokens
                val ctaBrush = if (ctaEnabled) {
                    Brush.horizontalGradient(listOf(StudioIndigo, StudioViolet, StudioTeal))
                } else {
                    Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.outlineVariant,
                            MaterialTheme.colorScheme.outlineVariant
                        )
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .heightIn(min = 54.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(ctaBrush)
                        .clickable(enabled = ctaEnabled, onClick = onTranslateClick)
                        .testTag("translate_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (isTranslating) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Menerjemahkan Dokumen...",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Translate,
                                contentDescription = null,
                                tint = if (ctaEnabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (!hasEnoughTokens && canTranslate) {
                                    "Kuota Token Gratis Habis"
                                } else {
                                    "Terjemahkan Dokumen Sekarang"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (ctaEnabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RuleToggleRow(
    icon: ImageVector,
    accentColor: Color,
    accentContainer: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (checked) accentContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(
            width = if (checked) 1.25.dp else 1.dp,
            color = if (checked) accentColor.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable { onCheckedChange(!checked) }
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (checked) accentColor else MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (checked) Color.White else accentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Checkbox(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = CheckboxDefaults.colors(
                    checkedColor = accentColor,
                    checkmarkColor = Color.White
                ),
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
fun LanguageAndTranslateCard(
    sourceLanguage: String,
    targetLanguage: String,
    canTranslate: Boolean,
    isTranslating: Boolean,
    totalPages: Int,
    pageRangeStart: Int,
    pageRangeEnd: Int,
    onSourceLanguageChange: (String) -> Unit,
    onTargetLanguageChange: (String) -> Unit,
    onPageRangeChange: (Int, Int) -> Unit,
    onTranslateClick: () -> Unit
) {
    val safeTotal = totalPages.coerceAtLeast(1)
    val safeStart = pageRangeStart.coerceIn(1, safeTotal)
    val safeEnd = pageRangeEnd.coerceIn(safeStart, safeTotal)
    val canSwap = !sourceLanguage.equals("Auto-Detect", ignoreCase = true) && sourceLanguage != targetLanguage

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Bahasa Terjemahan",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LanguageDropdownField(
                    label = "Dari",
                    selectedCode = sourceLanguage,
                    options = SOURCE_LANGUAGES,
                    accentColor = MaterialTheme.colorScheme.primary,
                    onSelected = onSourceLanguageChange,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("source_language_dropdown")
                )

                IconButton(
                    onClick = {
                        if (canSwap) {
                            onSourceLanguageChange(targetLanguage)
                        }
                    },
                    enabled = canSwap && !isTranslating,
                    modifier = Modifier.testTag("swap_language_button")
                ) {
                    Icon(
                        imageVector = if (canSwap) Icons.Default.SwapHoriz else Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = if (canSwap) "Tukar bahasa sumber dan target" else "Ke bahasa target",
                        tint = if (canSwap) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                LanguageDropdownField(
                    label = "Ke",
                    selectedCode = targetLanguage,
                    options = TARGET_LANGUAGES,
                    accentColor = MaterialTheme.colorScheme.primary,
                    onSelected = onTargetLanguageChange,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("target_language_dropdown")
                )
            }

            if (canTranslate && safeTotal > 1) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Halaman $safeStart–$safeEnd dari $safeTotal",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (safeStart != 1 || safeEnd != safeTotal) {
                                TextButton(
                                    onClick = { onPageRangeChange(1, safeTotal) },
                                    enabled = !isTranslating,
                                    modifier = Modifier.testTag("page_range_all_button")
                                ) {
                                    Text("Semua", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PageRangeStepper(
                                label = "Dari",
                                value = safeStart,
                                canDecrement = !isTranslating && safeStart > 1,
                                canIncrement = !isTranslating && safeStart < safeEnd,
                                onDecrement = { onPageRangeChange(safeStart - 1, safeEnd) },
                                onIncrement = { onPageRangeChange(safeStart + 1, safeEnd) },
                                tagPrefix = "page_start"
                            )
                            PageRangeStepper(
                                label = "Sampai",
                                value = safeEnd,
                                canDecrement = !isTranslating && safeEnd > safeStart,
                                canIncrement = !isTranslating && safeEnd < safeTotal,
                                onDecrement = { onPageRangeChange(safeStart, safeEnd - 1) },
                                onIncrement = { onPageRangeChange(safeStart, safeEnd + 1) },
                                tagPrefix = "page_end"
                            )
                        }
                    }
                }
            }

            val ctaEnabled = canTranslate && !isTranslating
            Button(
                onClick = onTranslateClick,
                enabled = ctaEnabled,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("translate_button")
            ) {
                if (isTranslating) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Menerjemahkan...",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Translate,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (canTranslate) "Terjemahkan Dokumen" else "Pilih atau Scan PDF Dahulu",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun PageRangeStepper(
    label: String,
    value: Int,
    canDecrement: Boolean,
    canIncrement: Boolean,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    tagPrefix: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        IconButton(
            onClick = onDecrement,
            enabled = canDecrement,
            modifier = Modifier.testTag("${tagPrefix}_minus_button")
        ) {
            Icon(
                imageVector = Icons.Default.Remove,
                contentDescription = "Kurangi halaman $label",
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        IconButton(
            onClick = onIncrement,
            enabled = canIncrement,
            modifier = Modifier.testTag("${tagPrefix}_plus_button")
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "Tambah halaman $label",
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
fun TranslationFailureAlertCard(
    failure: TranslationFailureInfo,
    onRetry: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var showDetail by remember(failure.id) { mutableStateOf(false) }
    val locationLabel = remember(failure) { failure.buildLocationLabel() }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("translation_failure_alert_card")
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = "Pemberitahuan kegagalan terjemahan",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = failure.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = failure.errorCode,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            if (!failure.documentName.isNullOrBlank() || locationLabel.isNotBlank()) {
                val metaLine = buildString {
                    if (!failure.documentName.isNullOrBlank()) {
                        append(failure.documentName)
                    }
                    if (locationLabel.isNotBlank()) {
                        if (isNotEmpty()) append(" • ")
                        append(locationLabel)
                    }
                    append(" • ")
                    append(failure.formattedTime())
                }
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                )
            }

            Text(
                text = failure.causeSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )

            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Saran: ${failure.actionableHint}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(10.dp)
                )
            }

            if (!failure.technicalDetail.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clip(MaterialTheme.shapes.small)
                        .clickable { showDetail = !showDetail }
                        .padding(vertical = 4.dp)
                        .testTag("failure_technical_detail_toggle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (showDetail) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (showDetail) "Sembunyikan Detail Teknis" else "Lihat Detail Teknis",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }

                AnimatedVisibility(visible = showDetail) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = StudioConsoleBg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = failure.technicalDetail,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFCA5A5),
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("dismiss_failure_alert_button")
                ) {
                    Text(
                        text = "Tutup",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }

                if (onRetry != null) {
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("retry_translation_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Coba Lagi",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TranslationProgressLogCard(
    status: TranslationStatus,
    logs: List<ProcessLogEntry>,
    onCancelTranslation: () -> Unit,
    onRetryTranslation: () -> Unit = {},
    onDismissError: () -> Unit = {}
) {
    @Suppress("UNUSED_EXPRESSION")
    logs

    // Keep Home uncluttered: only show when actively translating, completed, or reporting an error
    if (status is TranslationStatus.Idle || status is TranslationStatus.LoadingDocument) return

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            when (status) {
                is TranslationStatus.Error -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                is TranslationStatus.Translating -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                is TranslationStatus.Completed -> StudioEmerald.copy(alpha = 0.45f)
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (status) {
                is TranslationStatus.Translating -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            CircularProgressIndicator(
                                strokeWidth = 2.5.dp,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = status.statusMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${(status.progressFraction * 100).toInt()}%",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    LinearProgressIndicator(
                        progress = { status.progressFraction.coerceIn(0f, 1f) },
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = onCancelTranslation,
                            colors = ButtonDefaults.textButtonColors(contentColor = StudioRose),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("cancel_translation_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Stop,
                                contentDescription = "Batalkan proses",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Batalkan", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                is TranslationStatus.Error -> {
                    val failure = status.failureInfo
                    if (failure != null) {
                        TranslationFailureAlertCard(
                            failure = failure,
                            onRetry = onRetryTranslation,
                            onDismiss = onDismissError
                        )
                    } else {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                    Text(
                                        text = status.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                                ) {
                                    OutlinedButton(
                                        onClick = onDismissError,
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("Tutup", style = MaterialTheme.typography.labelSmall)
                                    }
                                    Button(
                                        onClick = onRetryTranslation,
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("Coba Lagi", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }

                is TranslationStatus.Completed -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = StudioEmerald,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Terjemahan selesai • Siap dilihat di Pratinjau",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = StudioEmerald
                        )
                    }
                }

                else -> Unit
            }
        }
    }
}
