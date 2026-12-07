package com.example.ui.scanner

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.NoPhotography
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.ScanFilterType
import com.example.model.ScannedPageItem
import com.example.model.TARGET_LANGUAGES
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioIndigo
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.StudioViolet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "ScannerModalDialog"

private enum class FullScreenScannerView { CAMERA, PREVIEW }

@Composable
fun ScannerModalDialog(
    pages: List<ScannedPageItem>,
    selectedIndex: Int,
    activeFilter: ScanFilterType,
    targetLanguageCode: String = "Indonesian",
    isCompiling: Boolean,
    isProcessingCapture: Boolean = false,
    onClose: () -> Unit,
    onCaptureAndAutoTranslate: (Bitmap) -> Unit,
    onImportGalleryAndAutoTranslate: (List<Uri>) -> Unit,
    onCaptureBitmap: (Bitmap) -> Unit,
    onImportGalleryUris: (List<Uri>) -> Unit,
    onSelectPage: (Int) -> Unit,
    onFilterSelected: (ScanFilterType) -> Unit,
    onRotateSelected: (Int) -> Unit,
    onMovePage: (Int, Int) -> Unit,
    onRemovePage: (Int) -> Unit,
    onClearAll: () -> Unit,
    onCompilePdf: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val captureScope = rememberCoroutineScope()

    val targetLangLabel = remember(targetLanguageCode) {
        TARGET_LANGUAGES.firstOrNull { it.code == targetLanguageCode }?.label ?: targetLanguageCode
    }

    // Default ON: single tap scan immediately translates the scanned result
    var autoTranslateOnScan by remember { mutableStateOf(true) }
    var currentView by remember { mutableStateOf(FullScreenScannerView.CAMERA) }
    var capturedPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var torchEnabled by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var captureErrorMessage by remember { mutableStateOf<String?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris ->
        if (uris.isNotEmpty()) {
            if (autoTranslateOnScan) {
                onImportGalleryAndAutoTranslate(uris)
            } else {
                onImportGalleryUris(uris)
                currentView = FullScreenScannerView.PREVIEW
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(pages.size, isProcessingCapture, isCompiling, currentView) {
        if (currentView == FullScreenScannerView.CAMERA && !isProcessingCapture && !isCompiling) {
            capturedPreviewBitmap = null
        }
        if (!autoTranslateOnScan && !isProcessingCapture && pages.isNotEmpty() && capturedPreviewBitmap != null) {
            capturedPreviewBitmap = null
        }
        if (!autoTranslateOnScan && pages.isEmpty() && !isProcessingCapture && capturedPreviewBitmap == null &&
            currentView == FullScreenScannerView.PREVIEW
        ) {
            currentView = FullScreenScannerView.CAMERA
        }
    }

    DisposableEffect(hasCameraPermission, lensFacing, currentView) {
        if (!hasCameraPermission || currentView != FullScreenScannerView.CAMERA) {
            onDispose { }
        } else {
            var isDisposed = false
            torchEnabled = false
            val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
            val executor = ContextCompat.getMainExecutor(context)
            val listener = Runnable {
                if (isDisposed) return@Runnable
                try {
                    val provider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().apply {
                        surfaceProvider = previewView.surfaceProvider
                    }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .build()

                    val selector = CameraSelector.Builder()
                        .requireLensFacing(lensFacing)
                        .build()

                    provider.unbindAll()
                    val camera = provider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        preview,
                        capture
                    )
                    boundCamera = camera
                    imageCapture = capture
                    cameraError = null
                } catch (e: Exception) {
                    Log.w(TAG, "CameraX bind failed", e)
                    cameraError = "Kamera tidak tersedia pada perangkat ini."
                }
            }
            cameraProviderFuture.addListener(listener, executor)

            onDispose {
                isDisposed = true
                if (cameraProviderFuture.isDone) {
                    runCatching { cameraProviderFuture.get().unbindAll() }
                }
            }
        }
    }

    Dialog(
        onDismissRequest = {
            if (!isCompiling && !isProcessingCapture) onClose()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler {
            if (currentView == FullScreenScannerView.PREVIEW && !isCompiling && !isProcessingCapture) {
                currentView = FullScreenScannerView.CAMERA
            } else if (!isCompiling && !isProcessingCapture) {
                onClose()
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            // =================================================================
            // LAYER 1: TRUE FULL-SCREEN CAMERA OR CAPTURED PHOTO CANVAS
            // =================================================================
            if (currentView == FullScreenScannerView.CAMERA && capturedPreviewBitmap == null) {
                if (!hasCameraPermission || cameraError != null) {
                    FullScreenCameraFallback(
                        hasPermission = hasCameraPermission,
                        errorMessage = cameraError,
                        onRequestPermission = {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        onOpenGallery = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    )
                } else {
                    AndroidView(
                        factory = { previewView },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("fullscreen_camera_preview")
                    )

                    // Subtle full-screen corner framing brackets
                    DocumentCornerGuides(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(start = 24.dp, end = 24.dp, top = 160.dp, bottom = 200.dp)
                    )
                }
            } else {
                val selectedItem = pages.getOrNull(selectedIndex)
                val displayBitmap = capturedPreviewBitmap ?: selectedItem?.processedBitmap
                if (displayBitmap != null) {
                    val imageBmp = remember(displayBitmap) { displayBitmap.asImageBitmap() }
                    Image(
                        bitmap = imageBmp,
                        contentDescription = "Hasil foto dokumen layar penuh",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black)
                    )
                }
            }

            // Top gradient scrim for readable HUD
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)
                        )
                    )
            )

            // Bottom gradient scrim for readable controls
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(295.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))
                        )
                    )
            )

            // =================================================================
            // LAYER 2: FLOATING TOP HUD
            // =================================================================
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
                    ) {
                        IconButton(
                            onClick = {
                                if (!isCompiling && !isProcessingCapture) onClose()
                            },
                            modifier = Modifier.testTag("close_scanner_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Tutup scanner",
                                tint = Color.White
                            )
                        }
                    }

                    // Active target language auto-translate pill
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.6f),
                        border = BorderStroke(1.dp, StudioTeal.copy(alpha = 0.75f)),
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(horizontal = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = Color(0xFF5EEAD4),
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = if (autoTranslateOnScan) {
                                    "Auto Terjemah → $targetLangLabel"
                                } else {
                                    "Multi-Hal (${pages.size}) → $targetLangLabel"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (currentView == FullScreenScannerView.CAMERA && hasCameraPermission && cameraError == null) {
                            val hasFlash = boundCamera?.cameraInfo?.hasFlashUnit() == true
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
                            ) {
                                IconButton(
                                    onClick = {
                                        torchEnabled = !torchEnabled
                                        boundCamera?.cameraControl?.enableTorch(torchEnabled)
                                    },
                                    enabled = hasFlash
                                ) {
                                    Icon(
                                        imageVector = if (torchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                                        contentDescription = "Lampu kilat",
                                        tint = if (torchEnabled) Color(0xFFFBBF24) else Color.White
                                    )
                                }
                            }
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
                            ) {
                                IconButton(
                                    onClick = {
                                        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                            CameraSelector.LENS_FACING_FRONT
                                        } else {
                                            CameraSelector.LENS_FACING_BACK
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.FlipCameraAndroid,
                                        contentDescription = "Balik kamera",
                                        tint = Color.White
                                    )
                                }
                            }
                        } else if (currentView == FullScreenScannerView.PREVIEW && !isCompiling && !isProcessingCapture) {
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
                            ) {
                                IconButton(
                                    onClick = { onRotateSelected(90) },
                                    enabled = selectedIndex in pages.indices
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.RotateRight,
                                        contentDescription = "Putar 90 derajat kanan",
                                        tint = Color.White
                                    )
                                }
                            }
                        }
                    }
                }

                // Prominent Top Action Button: Selesai & Buat PDF (always visible at top of screen)
                Button(
                    onClick = onCompilePdf,
                    enabled = pages.isNotEmpty() && !isCompiling && !isProcessingCapture,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StudioEmerald,
                        contentColor = Color.White,
                        disabledContainerColor = Color.Black.copy(alpha = 0.52f),
                        disabledContentColor = Color.White.copy(alpha = 0.65f)
                    ),
                    border = if (pages.isEmpty()) BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)) else null,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("compile_scan_pdf_button")
                ) {
                    if (isCompiling) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Menyusun & Menerjemahkan PDF...",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Selesai & Buat PDF (${pages.size} Hal)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Guidance / Error status chip
                if (captureErrorMessage != null) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xCC991B1B)
                    ) {
                        Text(
                            text = captureErrorMessage.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                } else if (currentView == FullScreenScannerView.CAMERA && hasCameraPermission && cameraError == null) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.48f)
                    ) {
                        Text(
                            text = if (autoTranslateOnScan) {
                                "Jepret dokumen untuk langsung diterjemahkan otomatis"
                            } else {
                                "Mode multi-halaman • Jepret beberapa halaman lalu tekan Selesai & Buat PDF"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF6EE7B7),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            // =================================================================
            // LAYER 3: PROCESSING / AUTO-TRANSLATE OVERLAY
            // =================================================================
            if (isCompiling || isProcessingCapture) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = Color(0xE60F172A),
                        border = BorderStroke(1.dp, StudioTeal.copy(alpha = 0.7f))
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 26.dp, vertical = 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                color = Color(0xFF5EEAD4),
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = "Menyiapkan Terjemahan Otomatis...",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = "Hasil scan langsung diterjemahkan ke $targetLangLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFCBD5E1),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            // =================================================================
            // LAYER 4: FLOATING BOTTOM DOCK (ELEVATED ABOVE DEVICE HOME BAR)
            // =================================================================
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 76.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Multi-page thumbnail strip & quick filter pills when in Multi-Page mode with pages
                if (!autoTranslateOnScan && pages.isNotEmpty()) {
                    if (currentView == FullScreenScannerView.PREVIEW) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ScanFilterType.entries.forEach { filter ->
                                val selected = activeFilter == filter
                                Surface(
                                    shape = CircleShape,
                                    color = if (selected) StudioIndigo else Color.Black.copy(alpha = 0.58f),
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) Color.White else Color.White.copy(alpha = 0.28f)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(CircleShape)
                                        .clickable { onFilterSelected(filter) }
                                        .testTag("scan_filter_${filter.name.lowercase()}")
                                ) {
                                    Text(
                                        text = filter.subtitle,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }

                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 2.dp)
                    ) {
                        itemsIndexed(pages, key = { _, item -> item.id }) { index, item ->
                            val isSelected = index == selectedIndex
                            val thumbBmp = remember(item.processedBitmap) {
                                item.processedBitmap.asImageBitmap()
                            }
                            Box(
                                modifier = Modifier
                                    .size(width = 52.dp, height = 68.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(
                                        width = if (isSelected) 2.dp else 1.dp,
                                        color = if (isSelected) Color(0xFF5EEAD4) else Color.White.copy(alpha = 0.45f),
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable {
                                        onSelectPage(index)
                                        currentView = FullScreenScannerView.PREVIEW
                                    }
                            ) {
                                Image(
                                    bitmap = thumbBmp,
                                    contentDescription = "Halaman scan ${index + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = Color.Black.copy(alpha = 0.72f),
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(3.dp)
                                ) {
                                    Text(
                                        text = "${index + 1}",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Primary Shutter & Side Actions Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    // Left: Gallery Picker (or Delete when previewing a multi-page shot)
                    if (currentView == FullScreenScannerView.PREVIEW && !autoTranslateOnScan) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0x99991B1B),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = selectedIndex in pages.indices) {
                                        onRemovePage(selectedIndex)
                                    }
                                    .testTag("preview_delete_photo_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Hapus foto ini",
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Text(
                                text = "Hapus",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = !isCapturing && !isCompiling && !isProcessingCapture) {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                    .testTag("scanner_pick_gallery_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.AddPhotoAlternate,
                                        contentDescription = "Pilih foto dari galeri",
                                        tint = Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                            Text(
                                text = "Galeri",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }

                    // Center: Big Tactile Shutter Button (or Back to Camera when in multi-page preview)
                    if (currentView == FullScreenScannerView.PREVIEW && !autoTranslateOnScan) {
                        Button(
                            onClick = { currentView = FullScreenScannerView.CAMERA },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = StudioIndigo
                            ),
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
                            modifier = Modifier.testTag("preview_back_to_camera_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CameraAlt,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Foto Lagi",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(78.dp)
                                .clip(CircleShape)
                                .border(4.dp, Color.White, CircleShape)
                                .padding(6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (autoTranslateOnScan) {
                                        Brush.linearGradient(listOf(StudioIndigo, StudioViolet, StudioTeal))
                                    } else {
                                        Brush.linearGradient(listOf(Color.White, Color.White))
                                    }
                                )
                                .clickable(
                                    enabled = !isCapturing && !isCompiling && !isProcessingCapture &&
                                        hasCameraPermission && cameraError == null
                                ) {
                                    val capture = imageCapture ?: return@clickable
                                    isCapturing = true
                                    captureErrorMessage = null
                                    capture.takePicture(
                                        ContextCompat.getMainExecutor(context),
                                        object : ImageCapture.OnImageCapturedCallback() {
                                            override fun onCaptureSuccess(image: ImageProxy) {
                                                captureScope.launch {
                                                    val bmp = withContext(Dispatchers.Default) {
                                                        try {
                                                            imageProxyToBitmap(image, maxDimension = 2048)
                                                        } catch (e: Exception) {
                                                            Log.e(TAG, "Failed to decode captured image", e)
                                                            null
                                                        } finally {
                                                            image.close()
                                                        }
                                                    }
                                                    isCapturing = false
                                                    if (bmp != null) {
                                                        capturedPreviewBitmap = bmp
                                                        currentView = FullScreenScannerView.PREVIEW
                                                        if (autoTranslateOnScan) {
                                                            onCaptureAndAutoTranslate(bmp)
                                                        } else {
                                                            onCaptureBitmap(bmp)
                                                        }
                                                    } else {
                                                        captureErrorMessage = "Gagal memproses foto. Silakan coba lagi."
                                                    }
                                                }
                                            }

                                            override fun onError(exception: ImageCaptureException) {
                                                isCapturing = false
                                                captureErrorMessage = "Gagal mengambil foto kamera."
                                                Log.e(TAG, "Image capture failed", exception)
                                            }
                                        }
                                    )
                                }
                                .testTag("capture_scan_photo_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isCapturing) {
                                CircularProgressIndicator(
                                    color = if (autoTranslateOnScan) Color.White else StudioIndigo,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(26.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = if (autoTranslateOnScan) Icons.Default.Translate else Icons.Default.CameraAlt,
                                    contentDescription = if (autoTranslateOnScan) {
                                        "Scan dan terjemahkan otomatis"
                                    } else {
                                        "Ambil foto dokumen"
                                    },
                                    tint = if (autoTranslateOnScan) Color.White else StudioIndigo,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    }

                    // Right: Auto-Translate / Multi-Page Mode Toggle
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (autoTranslateOnScan) {
                                StudioTeal.copy(alpha = 0.85f)
                            } else {
                                Color.Black.copy(alpha = 0.55f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (autoTranslateOnScan) Color(0xFF5EEAD4) else Color.White.copy(alpha = 0.28f)
                            ),
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !isCapturing && !isCompiling && !isProcessingCapture) {
                                    autoTranslateOnScan = !autoTranslateOnScan
                                    if (autoTranslateOnScan) {
                                        currentView = FullScreenScannerView.CAMERA
                                    }
                                }
                                .testTag("scanner_auto_translate_toggle")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (autoTranslateOnScan) Icons.Default.AutoAwesome else Icons.Default.Layers,
                                    contentDescription = "Ubah mode otomatis atau multi halaman",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Text(
                            text = if (autoTranslateOnScan) "Otomatis" else "Multi-Hal",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FullScreenCameraFallback(
    hasPermission: Boolean,
    errorMessage: String?,
    onRequestPermission: () -> Unit,
    onOpenGallery: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090D16))
            .padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.NoPhotography,
                contentDescription = null,
                tint = Color(0xFFFBBF24),
                modifier = Modifier.size(48.dp)
            )
            Text(
                text = errorMessage ?: "Izin kamera diperlukan untuk layar penuh scanner",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Anda juga dapat langsung memilih foto dokumen dari galeri untuk diterjemahkan otomatis.",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF94A3B8),
                textAlign = TextAlign.Center
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!hasPermission) {
                    OutlinedButton(onClick = onRequestPermission) {
                        Text("Izinkan Kamera", color = Color.White)
                    }
                }
                Button(onClick = onOpenGallery) {
                    Text("Pilih Foto Galeri")
                }
            }
        }
    }
}

@Composable
private fun DocumentCornerGuides(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = 3.5.dp.toPx()
        val cornerLen = 30.dp.toPx()
        val guideColor = Color(0xFF5EEAD4).copy(alpha = 0.85f)
        val w = size.width
        val h = size.height

        // Top-left
        drawLine(guideColor, Offset(0f, cornerLen), Offset(0f, 0f), stroke, StrokeCap.Round)
        drawLine(guideColor, Offset(0f, 0f), Offset(cornerLen, 0f), stroke, StrokeCap.Round)
        // Top-right
        drawLine(guideColor, Offset(w - cornerLen, 0f), Offset(w, 0f), stroke, StrokeCap.Round)
        drawLine(guideColor, Offset(w, 0f), Offset(w, cornerLen), stroke, StrokeCap.Round)
        // Bottom-left
        drawLine(guideColor, Offset(0f, h - cornerLen), Offset(0f, h), stroke, StrokeCap.Round)
        drawLine(guideColor, Offset(0f, h), Offset(cornerLen, h), stroke, StrokeCap.Round)
        // Bottom-right
        drawLine(guideColor, Offset(w - cornerLen, h), Offset(w, h), stroke, StrokeCap.Round)
        drawLine(guideColor, Offset(w, h - cornerLen), Offset(w, h), stroke, StrokeCap.Round)
    }
}

private fun imageProxyToBitmap(image: ImageProxy, maxDimension: Int = 2048): Bitmap? {
    if (image.planes.isEmpty()) return null
    val buffer = image.planes[0].buffer
    val bytes = ByteArray(buffer.remaining())
    buffer.get(bytes)

    val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOptions)
    val outW = boundsOptions.outWidth
    val outH = boundsOptions.outHeight
    if (outW <= 0 || outH <= 0) return null

    var sampleSize = 1
    while (outW / sampleSize > maxDimension || outH / sampleSize > maxDimension) {
        sampleSize *= 2
    }

    val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions) ?: return null
    val rotation = image.imageInfo.rotationDegrees
    return if (rotation != 0) {
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated !== raw) {
            raw.recycle()
        }
        rotated
    } else {
        raw
    }
}
