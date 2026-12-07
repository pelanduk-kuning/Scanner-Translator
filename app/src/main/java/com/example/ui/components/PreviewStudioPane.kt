package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.model.LoadedPdfDocument
import com.example.model.PreviewMode
import com.example.model.TranslationStatus
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioIndigo
import com.example.ui.theme.StudioSky
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.StudioViolet
import java.io.File

@Composable
fun PreviewStudioPane(
    loadedDocument: LoadedPdfDocument?,
    currentPageIndex: Int,
    originalBitmap: Bitmap?,
    translatedBitmap: Bitmap?,
    preservedNouns: List<String>,
    previewMode: PreviewMode,
    zoomScale: Float,
    translationStatus: TranslationStatus,
    exportedPdfFile: File?,
    onPreviewModeChange: (PreviewMode) -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onDownloadPdf: () -> Unit,
    onSharePdf: () -> Unit,
    onLoadSamplePdf: () -> Unit,
    onTranslateClick: () -> Unit,
    onOpenFullScreenTranslation: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = modifier.fillMaxSize()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Toolbar
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SingleChoiceSegmentedButtonRow {
                            PreviewMode.entries.forEachIndexed { idx, mode ->
                                SegmentedButton(
                                    selected = previewMode == mode,
                                    onClick = { onPreviewModeChange(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = idx,
                                        count = PreviewMode.entries.size
                                    ),
                                    modifier = Modifier.testTag("view_mode_${mode.name.lowercase()}")
                                ) {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Page controls
                            val totalPages = loadedDocument?.pageCount ?: 0
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = onPrevPage,
                                        enabled = currentPageIndex > 0,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .testTag("prev_page_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                            contentDescription = "Halaman sebelumnya"
                                        )
                                    }
                                    Text(
                                        text = if (totalPages > 0) "Hal ${currentPageIndex + 1}/$totalPages" else "Hal 0/0",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                    IconButton(
                                        onClick = onNextPage,
                                        enabled = loadedDocument != null && currentPageIndex < totalPages - 1,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .testTag("next_page_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = "Halaman berikutnya"
                                        )
                                    }
                                }
                            }

                            // Zoom controls
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = onZoomOut,
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ZoomOut,
                                            contentDescription = "Perkecil pratinjau",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Text(
                                        text = "${(zoomScale * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    IconButton(
                                        onClick = onZoomIn,
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ZoomIn,
                                            contentDescription = "Perbesar pratinjau",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Fullscreen Read, Download & Share Row when translated result is ready
                    if (translatedBitmap != null || exportedPdfFile != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (translatedBitmap != null) {
                                FilledTonalButton(
                                    onClick = onOpenFullScreenTranslation,
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.testTag("open_fullscreen_translation_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Fullscreen,
                                        contentDescription = "Baca hasil terjemahan layar penuh",
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text("Layar Penuh", maxLines = 1)
                                }
                            }
                            if (exportedPdfFile != null) {
                                Button(
                                    onClick = onDownloadPdf,
                                    colors = ButtonDefaults.buttonColors(containerColor = StudioEmerald),
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("download_pdf_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text("Simpan PDF", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onSharePdf,
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.testTag("share_pdf_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Share,
                                        contentDescription = "Bagikan PDF",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Preserved Nouns Pill Bar
            if (preservedNouns.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.BookmarkAdded,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Kata Benda Dipertahankan:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        preservedNouns.forEach { noun ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                            ) {
                                Text(
                                    text = noun,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Canvas Viewport with Drafting Grid Background
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val viewportWidth = maxWidth
                val isWideViewport = viewportWidth >= 600.dp

                CheckerboardBackground(modifier = Modifier.fillMaxSize())

                if (loadedDocument == null || originalBitmap == null) {
                    EmptyPreviewPlaceholder(
                        onLoadSamplePdf = onLoadSamplePdf,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                    )
                } else {
                    val vScroll = rememberScrollState()
                    val hScroll = rememberScrollState()

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(vScroll)
                            .horizontalScroll(hScroll)
                            .padding(16.dp),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        val baseCardWidth = if (previewMode == PreviewMode.SPLIT && isWideViewport) {
                            ((viewportWidth - 48.dp) / 2f) * zoomScale
                        } else {
                            (viewportWidth - 32.dp).coerceAtMost(560.dp) * zoomScale
                        }

                        if (previewMode == PreviewMode.SPLIT && isWideViewport) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                DocumentPageFrame(
                                    badgeTitle = "Dokumen Asli",
                                    isTranslatedFrame = false,
                                    bitmap = originalBitmap,
                                    isTranslating = false,
                                    onTranslateClick = onTranslateClick,
                                    modifier = Modifier.width(baseCardWidth)
                                )
                                DocumentPageFrame(
                                    badgeTitle = "Hasil Terjemahan (Ketuk untuk Layar Penuh)",
                                    isTranslatedFrame = true,
                                    bitmap = translatedBitmap,
                                    isTranslating = translationStatus is TranslationStatus.Translating,
                                    onTranslateClick = onTranslateClick,
                                    onOpenFullScreen = if (translatedBitmap != null) onOpenFullScreenTranslation else null,
                                    modifier = Modifier.width(baseCardWidth)
                                )
                            }
                        } else {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                if (previewMode == PreviewMode.ORIGINAL || previewMode == PreviewMode.SPLIT) {
                                    DocumentPageFrame(
                                        badgeTitle = "Dokumen Asli",
                                        isTranslatedFrame = false,
                                        bitmap = originalBitmap,
                                        isTranslating = false,
                                        onTranslateClick = onTranslateClick,
                                        onOpenFullScreen = null,
                                        modifier = Modifier.width(baseCardWidth)
                                    )
                                }
                                if (previewMode == PreviewMode.TRANSLATED || previewMode == PreviewMode.SPLIT) {
                                    DocumentPageFrame(
                                        badgeTitle = "Hasil Terjemahan (Ketuk untuk Layar Penuh)",
                                        isTranslatedFrame = true,
                                        bitmap = translatedBitmap,
                                        isTranslating = translationStatus is TranslationStatus.Translating,
                                        onTranslateClick = onTranslateClick,
                                        onOpenFullScreen = if (translatedBitmap != null) onOpenFullScreenTranslation else null,
                                        modifier = Modifier.width(baseCardWidth)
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

@Composable
private fun DocumentPageFrame(
    badgeTitle: String,
    isTranslatedFrame: Boolean,
    bitmap: Bitmap?,
    isTranslating: Boolean,
    onTranslateClick: () -> Unit,
    onOpenFullScreen: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = if (isTranslatedFrame) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (isTranslatedFrame) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                )
                Text(
                    text = badgeTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isTranslatedFrame) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = Color.White,
            shadowElevation = 4.dp,
            border = BorderStroke(
                1.dp,
                if (isTranslatedFrame) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                else MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (onOpenFullScreen != null && bitmap != null) {
                        Modifier.clickable { onOpenFullScreen() }
                    } else {
                        Modifier
                    }
                )
        ) {
            if (bitmap != null) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = badgeTitle,
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (onOpenFullScreen != null) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.65f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Fullscreen,
                                    contentDescription = "Perbesar layar penuh",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Perbesar",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.707f)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (isTranslating) {
                            CircularProgressIndicator(modifier = Modifier.size(32.dp))
                            Text(
                                text = "Merekonstruksi tata letak & tipografi...",
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Translate,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = "Siap Diterjemahkan",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Tekan tombol di bawah untuk memproses halaman ini dengan Gemini AI.",
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FilledTonalButton(
                                onClick = onTranslateClick,
                                modifier = Modifier.testTag("preview_translate_button")
                            ) {
                                Text("Terjemahkan Sekarang")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyPreviewPlaceholder(
    onLoadSamplePdf: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.widthIn(max = 420.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(68.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(StudioIndigo, StudioViolet, StudioTeal))),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.DocumentScanner,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(34.dp)
            )
        }

        Text(
            text = "Pratinjau Dokumen Interaktif",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Text(
            text = "Unggah PDF, pindai dengan kamera, atau muat contoh dokumen untuk membandingkan tata letak asli dan hasil terjemahan.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FeatureHighlightChip(
                icon = Icons.Default.TableChart,
                accentColor = StudioEmerald,
                title = "Tabel Utuh",
                subtitle = "Garis terjaga",
                modifier = Modifier.weight(1f)
            )
            FeatureHighlightChip(
                icon = Icons.Default.Image,
                accentColor = StudioSky,
                title = "Gambar Tetap",
                subtitle = "Posisi akurat",
                modifier = Modifier.weight(1f)
            )
            FeatureHighlightChip(
                icon = Icons.Default.TextFields,
                accentColor = StudioAmber,
                title = "Tipografi",
                subtitle = "Bold & Serif",
                modifier = Modifier.weight(1f)
            )
        }

        Button(
            onClick = onLoadSamplePdf,
            colors = ButtonDefaults.buttonColors(containerColor = StudioIndigo),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.testTag("empty_load_sample_button")
        ) {
            Icon(
                imageVector = Icons.Default.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Gunakan Contoh PDF")
        }
    }
}

@Composable
private fun FeatureHighlightChip(
    icon: ImageVector,
    accentColor: Color,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(17.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CheckerboardBackground(modifier: Modifier = Modifier) {
    val lightCell = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    val altCell = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
    Canvas(modifier = modifier) {
        val cellPx = 22.dp.toPx()
        val cols = (size.width / cellPx).toInt() + 1
        val rows = (size.height / cellPx).toInt() + 1
        drawRect(color = altCell)
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                if ((r + c) % 2 == 0) {
                    drawRect(
                        color = lightCell,
                        topLeft = Offset(c * cellPx, r * cellPx),
                        size = Size(cellPx, cellPx)
                    )
                }
            }
        }
    }
}
