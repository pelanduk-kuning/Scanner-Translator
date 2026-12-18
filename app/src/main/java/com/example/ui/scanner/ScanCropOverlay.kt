package com.example.ui.scanner

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioTeal
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private enum class CropHandle {
    NONE,
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    MOVE
}

@Composable
fun ScanCropOverlay(
    bitmap: Bitmap,
    confirmLabel: String = "Terapkan Potongan",
    onCancel: () -> Unit,
    onConfirmCrop: (leftFrac: Float, topFrac: Float, rightFrac: Float, bottomFrac: Float) -> Unit
) {
    var leftFrac by remember(bitmap) { mutableFloatStateOf(0.06f) }
    var topFrac by remember(bitmap) { mutableFloatStateOf(0.06f) }
    var rightFrac by remember(bitmap) { mutableFloatStateOf(0.94f) }
    var bottomFrac by remember(bitmap) { mutableFloatStateOf(0.94f) }
    var activeHandle by remember { mutableStateOf(CropHandle.NONE) }

    val imageBitmap = remember(bitmap) {
        bitmap.takeIf { !it.isRecycled }?.asImageBitmap()
    }
    if (imageBitmap == null) {
        androidx.compose.runtime.LaunchedEffect(bitmap) { onCancel() }
        return
    }
    val minSpan = 0.16f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF060911))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Header + Elevated Primary Action Button
        Column(
            modifier = Modifier
                .fillMaxWidth()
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
                    color = Color.Black.copy(alpha = 0.6f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                ) {
                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier.testTag("crop_cancel_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Batal potong",
                            tint = Color.White
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, StudioTeal.copy(alpha = 0.7f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Crop,
                            contentDescription = null,
                            tint = Color(0xFF5EEAD4),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Potong Area Dokumen",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.6f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                ) {
                    IconButton(
                        onClick = {
                            leftFrac = 0.04f
                            topFrac = 0.04f
                            rightFrac = 0.96f
                            bottomFrac = 0.96f
                        },
                        modifier = Modifier.testTag("crop_reset_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.RestartAlt,
                            contentDescription = "Reset area potongan",
                            tint = Color.White
                        )
                    }
                }
            }

            Button(
                onClick = { onConfirmCrop(leftFrac, topFrac, rightFrac, bottomFrac) },
                colors = ButtonDefaults.buttonColors(containerColor = StudioEmerald),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("crop_confirm_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = confirmLabel,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = "Seret 4 sudut untuk memotong latar belakang agar lebih akurat & hemat token",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.8f),
                textAlign = TextAlign.Center
            )
        }

        // Interactive Crop Viewport occupying remaining screen area cleanly
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            val density = LocalDensity.current
            val boxW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val boxH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

            val imgAspect = bitmap.width.toFloat() / max(1, bitmap.height).toFloat()
            val boxAspect = boxW / boxH
            val dispW = if (imgAspect > boxAspect) boxW else boxH * imgAspect
            val dispH = if (imgAspect > boxAspect) boxW / imgAspect else boxH
            val imgLeft = (boxW - dispW) / 2f
            val imgTop = (boxH - dispH) / 2f
            val touchRadiusPx = with(density) { 42.dp.toPx() }

            Box(modifier = Modifier.fillMaxSize()) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = "Pratinjau dokumen untuk dipotong",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(bitmap, dispW, dispH, imgLeft, imgTop) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    val cLeft = imgLeft + leftFrac * dispW
                                    val cTop = imgTop + topFrac * dispH
                                    val cRight = imgLeft + rightFrac * dispW
                                    val cBottom = imgTop + bottomFrac * dispH

                                    val dTL = hypot(start.x - cLeft, start.y - cTop)
                                    val dTR = hypot(start.x - cRight, start.y - cTop)
                                    val dBL = hypot(start.x - cLeft, start.y - cBottom)
                                    val dBR = hypot(start.x - cRight, start.y - cBottom)
                                    val minCornerDist = min(min(dTL, dTR), min(dBL, dBR))

                                    activeHandle = when {
                                        minCornerDist <= touchRadiusPx -> when (minCornerDist) {
                                            dTL -> CropHandle.TOP_LEFT
                                            dTR -> CropHandle.TOP_RIGHT
                                            dBL -> CropHandle.BOTTOM_LEFT
                                            else -> CropHandle.BOTTOM_RIGHT
                                        }
                                        start.x in cLeft..cRight && start.y in cTop..cBottom -> CropHandle.MOVE
                                        else -> CropHandle.NONE
                                    }
                                },
                                onDragEnd = { activeHandle = CropHandle.NONE },
                                onDragCancel = { activeHandle = CropHandle.NONE },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val dx = dragAmount.x / dispW
                                    val dy = dragAmount.y / dispH
                                    when (activeHandle) {
                                        CropHandle.TOP_LEFT -> {
                                            leftFrac = (leftFrac + dx).coerceIn(0f, rightFrac - minSpan)
                                            topFrac = (topFrac + dy).coerceIn(0f, bottomFrac - minSpan)
                                        }
                                        CropHandle.TOP_RIGHT -> {
                                            rightFrac = (rightFrac + dx).coerceIn(leftFrac + minSpan, 1f)
                                            topFrac = (topFrac + dy).coerceIn(0f, bottomFrac - minSpan)
                                        }
                                        CropHandle.BOTTOM_LEFT -> {
                                            leftFrac = (leftFrac + dx).coerceIn(0f, rightFrac - minSpan)
                                            bottomFrac = (bottomFrac + dy).coerceIn(topFrac + minSpan, 1f)
                                        }
                                        CropHandle.BOTTOM_RIGHT -> {
                                            rightFrac = (rightFrac + dx).coerceIn(leftFrac + minSpan, 1f)
                                            bottomFrac = (bottomFrac + dy).coerceIn(topFrac + minSpan, 1f)
                                        }
                                        CropHandle.MOVE -> {
                                            val w = rightFrac - leftFrac
                                            val h = bottomFrac - topFrac
                                            val newL = (leftFrac + dx).coerceIn(0f, 1f - w)
                                            val newT = (topFrac + dy).coerceIn(0f, 1f - h)
                                            leftFrac = newL
                                            rightFrac = newL + w
                                            topFrac = newT
                                            bottomFrac = newT + h
                                        }
                                        CropHandle.NONE -> Unit
                                    }
                                }
                            )
                        }
                        .testTag("scan_crop_canvas")
                ) {
                    val cLeft = imgLeft + leftFrac * dispW
                    val cTop = imgTop + topFrac * dispH
                    val cRight = imgLeft + rightFrac * dispW
                    val cBottom = imgTop + bottomFrac * dispH
                    val cW = (cRight - cLeft).coerceAtLeast(1f)
                    val cH = (cBottom - cTop).coerceAtLeast(1f)

                    // Dim outside region
                    val scrim = Color.Black.copy(alpha = 0.62f)
                    drawRect(scrim, Offset(0f, 0f), Size(size.width, cTop.coerceAtLeast(0f)))
                    drawRect(scrim, Offset(0f, cBottom), Size(size.width, (size.height - cBottom).coerceAtLeast(0f)))
                    drawRect(scrim, Offset(0f, cTop), Size(cLeft.coerceAtLeast(0f), cH))
                    drawRect(scrim, Offset(cRight, cTop), Size((size.width - cRight).coerceAtLeast(0f), cH))

                    // Rule-of-thirds interior lines
                    val gridColor = Color.White.copy(alpha = 0.35f)
                    val gridStroke = 1.dp.toPx()
                    drawLine(gridColor, Offset(cLeft + cW / 3f, cTop), Offset(cLeft + cW / 3f, cBottom), gridStroke)
                    drawLine(gridColor, Offset(cLeft + cW * 2f / 3f, cTop), Offset(cLeft + cW * 2f / 3f, cBottom), gridStroke)
                    drawLine(gridColor, Offset(cLeft, cTop + cH / 3f), Offset(cRight, cTop + cH / 3f), gridStroke)
                    drawLine(gridColor, Offset(cLeft, cTop + cH * 2f / 3f), Offset(cRight, cTop + cH * 2f / 3f), gridStroke)

                    // Active crop rectangle border
                    drawRect(
                        color = Color(0xFF5EEAD4),
                        topLeft = Offset(cLeft, cTop),
                        size = Size(cW, cH),
                        style = Stroke(width = 2.dp.toPx())
                    )

                    // Bold corner brackets + circular handles
                    val bracketLen = 22.dp.toPx()
                    val bracketStroke = 4.dp.toPx()
                    val handleRadius = 9.dp.toPx()
                    val accent = Color(0xFF5EEAD4)

                    // Top-left
                    drawLine(accent, Offset(cLeft, cTop), Offset(cLeft + bracketLen, cTop), bracketStroke, StrokeCap.Round)
                    drawLine(accent, Offset(cLeft, cTop), Offset(cLeft, cTop + bracketLen), bracketStroke, StrokeCap.Round)
                    drawCircle(Color.White, handleRadius, Offset(cLeft, cTop))
                    drawCircle(accent, handleRadius - 2.5.dp.toPx(), Offset(cLeft, cTop))

                    // Top-right
                    drawLine(accent, Offset(cRight, cTop), Offset(cRight - bracketLen, cTop), bracketStroke, StrokeCap.Round)
                    drawLine(accent, Offset(cRight, cTop), Offset(cRight, cTop + bracketLen), bracketStroke, StrokeCap.Round)
                    drawCircle(Color.White, handleRadius, Offset(cRight, cTop))
                    drawCircle(accent, handleRadius - 2.5.dp.toPx(), Offset(cRight, cTop))

                    // Bottom-left
                    drawLine(accent, Offset(cLeft, cBottom), Offset(cLeft + bracketLen, cBottom), bracketStroke, StrokeCap.Round)
                    drawLine(accent, Offset(cLeft, cBottom), Offset(cLeft, cBottom - bracketLen), bracketStroke, StrokeCap.Round)
                    drawCircle(Color.White, handleRadius, Offset(cLeft, cBottom))
                    drawCircle(accent, handleRadius - 2.5.dp.toPx(), Offset(cLeft, cBottom))

                    // Bottom-right
                    drawLine(accent, Offset(cRight, cBottom), Offset(cRight - bracketLen, cBottom), bracketStroke, StrokeCap.Round)
                    drawLine(accent, Offset(cRight, cBottom), Offset(cRight, cBottom - bracketLen), bracketStroke, StrokeCap.Round)
                    drawCircle(Color.White, handleRadius, Offset(cRight, cBottom))
                    drawCircle(accent, handleRadius - 2.5.dp.toPx(), Offset(cRight, cBottom))
                }
            }
        }
    }
}
