package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.UserAccountRepository
import com.example.model.LoadedPdfDocument
import com.example.ui.theme.StudioAmberBright
import com.example.ui.theme.StudioCoral
import com.example.ui.theme.StudioEmeraldLight
import com.example.ui.theme.StudioFuchsia
import com.example.ui.theme.StudioIndigo
import com.example.ui.theme.StudioIndigoDeep
import com.example.ui.theme.StudioSky
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.StudioViolet

@Composable
fun StudioHeroBanner(
    loadedDocument: LoadedPdfDocument?,
    isBusy: Boolean,
    onPickPdf: () -> Unit,
    onOpenScanner: () -> Unit,
    onLoadSamplePdf: () -> Unit,
    modifier: Modifier = Modifier,
    remainingTokens: Int = UserAccountRepository.INITIAL_FREE_TOKENS
) {
    val heroShape = MaterialTheme.shapes.extraLarge
    val heroGradient = Brush.linearGradient(
        colors = listOf(StudioIndigoDeep, StudioIndigo, StudioViolet, StudioTeal)
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(heroShape)
            .background(heroGradient)
            .drawBehind {
                // Layered luminous orbs for studio depth
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            StudioFuchsia.copy(alpha = 0.42f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.92f, size.height * 0.14f),
                        radius = size.width * 0.45f
                    ),
                    radius = size.width * 0.45f,
                    center = Offset(size.width * 0.92f, size.height * 0.14f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            StudioAmberBright.copy(alpha = 0.28f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.12f, size.height * 0.92f),
                        radius = size.width * 0.38f
                    ),
                    radius = size.width * 0.38f,
                    center = Offset(size.width * 0.12f, size.height * 0.92f)
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.08f),
                    radius = size.width * 0.24f,
                    center = Offset(size.width * 0.88f, size.height * 0.22f)
                )
            }
            .padding(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.18f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = StudioAmberBright,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Gemini Layout Engine",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TokenQuotaBadge(
                        remainingTokens = remainingTokens,
                        modifier = Modifier.testTag("hero_token_quota_badge")
                    )

                    if (loadedDocument != null) {
                        Surface(
                            shape = CircleShape,
                            color = StudioEmeraldLight.copy(alpha = 0.22f),
                            border = BorderStroke(1.dp, StudioEmeraldLight.copy(alpha = 0.55f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = StudioEmeraldLight,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "Siap • ${loadedDocument.pageCount} Hal",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Terjemahkan PDF Presisi & Berwarna",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = "Tabel, ilustrasi, tipografi, dan istilah khusus tetap utuh seperti dokumen aslinya.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.88f)
                )
            }

            // Colorful Quick-Launch Action Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HeroQuickActionTile(
                    icon = Icons.Default.UploadFile,
                    label = "Unggah PDF",
                    accentGradient = listOf(StudioIndigo, StudioSky),
                    enabled = !isBusy,
                    onClick = onPickPdf,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("hero_pick_pdf_button")
                )
                HeroQuickActionTile(
                    icon = Icons.Default.DocumentScanner,
                    label = "Scan Kamera",
                    accentGradient = listOf(StudioTeal, StudioEmeraldLight),
                    enabled = !isBusy,
                    onClick = onOpenScanner,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("hero_scan_button")
                )
                HeroQuickActionTile(
                    icon = Icons.Default.AutoAwesome,
                    label = "Coba Contoh",
                    accentGradient = listOf(StudioCoral, StudioAmberBright),
                    enabled = !isBusy,
                    onClick = onLoadSamplePdf,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("hero_sample_button")
                )
            }
        }
    }
}

@Composable
fun TokenQuotaBadge(
    remainingTokens: Int,
    modifier: Modifier = Modifier
) {
    val isLow = remainingTokens <= 2
    val badgeColor = if (isLow) StudioCoral else StudioEmeraldLight

    Surface(
        shape = CircleShape,
        color = badgeColor.copy(alpha = 0.24f),
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.65f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Bolt,
                contentDescription = "Sisa Token Gratis",
                tint = if (isLow) StudioAmberBright else StudioEmeraldLight,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "$remainingTokens Token",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HeroQuickActionTile(
    icon: ImageVector,
    label: String,
    accentGradient: List<Color>,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = if (enabled) 0.16f else 0.08f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
        modifier = modifier
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Brush.linearGradient(accentGradient)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
