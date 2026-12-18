package com.example.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.model.TextAlignStyle
import com.example.model.TextFontStyle
import com.example.model.TranslatedTextBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object PdfEngine {

    /**
     * Copies a SAF content Uri into app cache and returns the local File + size.
     */
    suspend fun copyPdfUriToCache(
        context: Context,
        uri: Uri,
        fileName: String
    ): File = withContext(Dispatchers.IO) {
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val destFile = File(context.cacheDir, "input_${System.currentTimeMillis()}_$safeName")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output, bufferSize = 32 * 1024)
            }
        } ?: error("Tidak dapat membaca file PDF dari penyimpanan.")
        destFile
    }

    /**
     * Reads total page count using Android PdfRenderer.
     */
    suspend fun getPageCount(pdfFile: File): Int = withContext(Dispatchers.IO) {
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                renderer.pageCount
            }
        }
    }

    /**
     * Renders a single PDF page on [Dispatchers.IO] to a crisp ARGB_8888 Bitmap on white paper
     * with its longest edge capped at [maxDimensionPx] (default 1440px, within 1280-1600px).
     */
    suspend fun renderPageBitmap(
        pdfFile: File,
        pageIndex: Int,
        maxDimensionPx: Int = 1440
    ): Bitmap = withContext(Dispatchers.IO) {
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val safeIdx = pageIndex.coerceIn(0, max(0, renderer.pageCount - 1))
                renderPageFromOpenRenderer(renderer, safeIdx, maxDimensionPx)
            }
        }
    }

    /**
     * Batch-renders multiple PDF pages on [Dispatchers.IO] using a single [PdfRenderer] session
     * with longest edge capped at [maxDimensionPx] (default 1440px) to avoid repeated file
     * descriptor overhead and keep memory usage compact.
     */
    suspend fun renderPageBitmaps(
        pdfFile: File,
        pageIndices: List<Int>,
        maxDimensionPx: Int = 1440
    ): Map<Int, Bitmap> = withContext(Dispatchers.IO) {
        if (pageIndices.isEmpty()) return@withContext emptyMap()
        val result = linkedMapOf<Int, Bitmap>()
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val maxIdx = max(0, renderer.pageCount - 1)
                for (rawIdx in pageIndices.distinct()) {
                    val safeIdx = rawIdx.coerceIn(0, maxIdx)
                    result[safeIdx] = renderPageFromOpenRenderer(renderer, safeIdx, maxDimensionPx)
                }
            }
        }
        result
    }

    /**
     * Scales a rendered page [Bitmap] to at most [maxDimensionPx] (clamped to 1280..1600px)
     * and compresses it to JPEG with [quality] (clamped to 75..80) on [Dispatchers.IO].
     * Automatically steps down to quality 75 if a dense scan exceeds 320 KB.
     */
    suspend fun compressBitmapToJpeg(
        source: Bitmap,
        maxDimensionPx: Int = 1280,
        quality: Int = 78
    ): ByteArray = withContext(Dispatchers.IO) {
        val cappedMaxDim = maxDimensionPx.coerceIn(1280, 1600)
        val clampedQuality = quality.coerceIn(75, 80)
        val srcW = source.width.coerceAtLeast(1)
        val srcH = source.height.coerceAtLeast(1)
        val longest = max(srcW, srcH)
        var scaled: Bitmap? = null
        try {
            val targetBitmap = if (longest > cappedMaxDim) {
                val ratio = cappedMaxDim.toFloat() / longest.toFloat()
                val dstW = (srcW * ratio).roundToInt().coerceAtLeast(1)
                val dstH = (srcH * ratio).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(source, dstW, dstH, true).also { scaled = it }
            } else {
                source
            }
            val out = ByteArrayOutputStream(64 * 1024)
            targetBitmap.compress(Bitmap.CompressFormat.JPEG, clampedQuality, out)
            val bytes = out.toByteArray()
            if (bytes.size > 320 * 1024 && clampedQuality > 75) {
                val tighterOut = ByteArrayOutputStream(64 * 1024)
                targetBitmap.compress(Bitmap.CompressFormat.JPEG, 75, tighterOut)
                tighterOut.toByteArray()
            } else {
                bytes
            }
        } finally {
            scaled?.let { bmp ->
                if (bmp !== source && !bmp.isRecycled) {
                    bmp.recycle()
                }
            }
        }
    }

    private fun renderPageFromOpenRenderer(
        renderer: PdfRenderer,
        pageIndex: Int,
        maxDimensionPx: Int
    ): Bitmap {
        return renderer.openPage(pageIndex).use { page ->
            val srcW = max(1, page.width).toFloat()
            val srcH = max(1, page.height).toFloat()
            val scale = maxDimensionPx.toFloat() / max(srcW, srcH)
            val width = max(1, (srcW * scale).roundToInt())
            val height = max(1, (srcH * scale).roundToInt())
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap
        }
    }

    /**
     * Generates a rich sample PDF document containing banners, vector illustration,
     * structured table with borders, mixed serif/sans typography, and proper nouns.
     */
    suspend fun createSamplePdf(context: Context): File = withContext(Dispatchers.IO) {
        val outFile = File(context.cacheDir, "Sample_Nusantara_Tech_Report.pdf")
        val doc = PdfDocument()
        try {
            val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
            val page = doc.startPage(pageInfo)
            val c = page.canvas

            c.drawColor(Color.WHITE)

            // Header banner
            val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(49, 46, 129) }
            c.drawRoundRect(RectF(36f, 36f, 559f, 124f), 10f, 10f, bannerPaint)

            // Decorative geometric emblem on the right side of the banner (tests image/graphic lock)
            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(20, 184, 166) }
            c.drawCircle(518f, 80f, 24f, badgePaint)
            val innerBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            c.drawRect(508f, 70f, 528f, 90f, innerBadgePaint)

            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 18f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            c.drawText("Annual Architecture Review 2026", 54f, 72f, titlePaint)

            val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(199, 210, 254)
                textSize = 10.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
            }
            c.drawText("Prepared by PT Nusantara Tech • Jakarta • Standard ISO-9001", 54f, 96f, subtitlePaint)

            // Section heading
            val h2Paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(15, 23, 42)
                textSize = 13.5f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            }
            c.drawText("1. Executive Summary & System Overview", 38f, 162f, h2Paint)

            // Body paragraph
            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(51, 65, 85)
                textSize = 11f
                typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            }
            val summaryText = "During the fourth quarter, PT Nusantara Tech deployed Quantum Core v4 across the Jakarta cloud cluster. " +
                "Our API Gateway maintained 99.98% uptime while processing cross-border financial transactions under strict ISO-9001 compliance."
            val summaryLayout = StaticLayout.Builder.obtain(
                summaryText, 0, summaryText.length, bodyPaint, 518
            ).setLineSpacing(2f, 1.15f).build()
            c.save()
            c.translate(38f, 174f)
            summaryLayout.draw(c)
            c.restore()

            // Illustration box (chart card)
            val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(241, 245, 249) }
            val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(203, 213, 225)
                style = Paint.Style.STROKE
                strokeWidth = 1.2f
            }
            c.drawRoundRect(RectF(38f, 250f, 557f, 385f), 8f, 8f, cardBgPaint)
            c.drawRoundRect(RectF(38f, 250f, 557f, 385f), 8f, 8f, cardBorderPaint)

            val chartLabelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(30, 41, 59)
                textSize = 11f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            c.drawText("Quarterly Latency Reduction (ms)", 54f, 272f, chartLabelPaint)

            // Bar chart graphic
            val barColors = listOf(
                Color.rgb(99, 102, 241),
                Color.rgb(79, 70, 229),
                Color.rgb(20, 184, 166),
                Color.rgb(5, 150, 105)
            )
            val barHeights = listOf(72f, 56f, 40f, 26f)
            val quarters = listOf("Q1", "Q2", "Q3", "Q4")
            val qPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(71, 85, 105)
                textSize = 9.5f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            }
            barHeights.forEachIndexed { idx, h ->
                val left = 72f + idx * 115f
                val bottom = 360f
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = barColors[idx] }
                c.drawRoundRect(RectF(left, bottom - h, left + 56f, bottom), 4f, 4f, p)
                c.drawText(quarters[idx], left + 20f, 374f, qPaint)
            }

            // Table heading
            c.drawText("2. Infrastructure Service Matrix", 38f, 422f, h2Paint)

            // Bordered table
            val tableTop = 438f
            val rowHeight = 36f
            val colWidths = listOf(185f, 165f, 169f)
            val tableLeft = 38f
            val tableRight = tableLeft + colWidths.sum()
            val rows = listOf(
                listOf("Service Component", "Operational Status", "Region / Standard"),
                listOf("Quantum Core Engine", "Active & Verified", "Jakarta Node-A"),
                listOf("API Gateway Proxy", "Healthy (99.98%)", "ISO-9001 Certified"),
                listOf("Audit Ledger Sync", "Scheduled Maintenance", "Singapore Backup")
            )

            val headerBg = Paint().apply { color = Color.rgb(224, 231, 255) }
            val altBg = Paint().apply { color = Color.rgb(248, 250, 252) }
            val gridPaint = Paint().apply {
                color = Color.rgb(148, 163, 184)
                style = Paint.Style.STROKE
                strokeWidth = 1f
            }
            val cellHeaderPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(30, 27, 75)
                textSize = 10.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val cellBodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(30, 41, 59)
                textSize = 10f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }

            rows.forEachIndexed { rIdx, cols ->
                val yTop = tableTop + rIdx * rowHeight
                val yBottom = yTop + rowHeight
                if (rIdx == 0) {
                    c.drawRect(tableLeft, yTop, tableRight, yBottom, headerBg)
                } else if (rIdx % 2 == 0) {
                    c.drawRect(tableLeft, yTop, tableRight, yBottom, altBg)
                }
                c.drawRect(tableLeft, yTop, tableRight, yBottom, gridPaint)

                var xCursor = tableLeft
                cols.forEachIndexed { cIdx, cellText ->
                    if (cIdx > 0) {
                        c.drawLine(xCursor, yTop, xCursor, yBottom, gridPaint)
                    }
                    val paint = if (rIdx == 0) cellHeaderPaint else cellBodyPaint
                    c.drawText(cellText, xCursor + 10f, yTop + 22f, paint)
                    xCursor += colWidths[cIdx]
                }
            }

            // Footer note
            val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(100, 116, 139)
                textSize = 9f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
            }
            c.drawText("Confidential Engineering Document • Verified by Budi Santoso", 38f, 790f, footerPaint)

            doc.finishPage(page)
            FileOutputStream(outFile).use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
        outFile
    }

    /**
     * Compiles scanned document images into an A4-width multi-page PDF.
     */
    suspend fun compileScannedImagesToPdf(
        context: Context,
        images: List<Bitmap>
    ): File = withContext(Dispatchers.IO) {
        val outFile = File(context.cacheDir, "Scan_Dokumen_${System.currentTimeMillis()}.pdf")
        val doc = PdfDocument()
        try {
            val targetWidthPt = 595

            val validImages = images.filter { !it.isRecycled && it.width > 0 && it.height > 0 }
            if (validImages.isEmpty()) {
                throw IllegalStateException("Tidak ada gambar scan valid yang dapat disusun menjadi PDF.")
            }

            validImages.forEachIndexed { idx, bmp ->
                val aspect = bmp.height.toFloat() / max(1, bmp.width).toFloat()
                val targetHeightPt = max(1, (targetWidthPt * aspect).roundToInt())
                val pageInfo = PdfDocument.PageInfo.Builder(targetWidthPt, targetHeightPt, idx + 1).create()
                val page = doc.startPage(pageInfo)
                val destRect = Rect(0, 0, targetWidthPt, targetHeightPt)
                val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                page.canvas.drawBitmap(bmp, null, destRect, paint)
                doc.finishPage(page)
            }

            FileOutputStream(outFile).use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
        outFile
    }

    private data class AnalyzedBlockRegion(
        val block: TranslatedTextBlock,
        val eraseRect: RectF,
        val drawRect: RectF,
        val topBgColor: Int,
        val bottomBgColor: Int,
        val inkColor: Int,
        val detectedLineCount: Int,
        val estimatedOriginalLineHeightPx: Float
    )

    /**
     * Reconstructs a translated PDF page bitmap on top of the original page bitmap using
     * two-pass border-safe rendering:
     * 1. Skips unchanged text blocks so crisp original vector typography stays untouched.
     * 2. Samples exact background color mode (working cleanly on white paper, tinted table cells,
     *    and dark header banners) and true original ink color via fast bulk pixel reads.
     * 3. Measures original visual ink lines & bounds to match original font size and alignment.
     * 4. Pass 1 erases original text cleanly without clipping adjacent table borders; Pass 2 draws
     *    high-quality anti-aliased translated text so neighboring blocks never clip each other.
     */
    suspend fun reconstructTranslatedPage(
        originalBitmap: Bitmap,
        blocks: List<TranslatedTextBlock>,
        preserveLayout: Boolean,
        preserveTypography: Boolean
    ): Bitmap = withContext(Dispatchers.Default) {
        if (originalBitmap.isRecycled) {
            throw IllegalStateException("Halaman PDF tidak lagi tersedia di memori. Silakan muat ulang dokumen.")
        }
        val out = originalBitmap.copy(Bitmap.Config.ARGB_8888, true) ?: Bitmap.createBitmap(
            max(1, originalBitmap.width),
            max(1, originalBitmap.height),
            Bitmap.Config.ARGB_8888
        ).also { fallback ->
            Canvas(fallback).drawBitmap(originalBitmap, 0f, 0f, null)
        }
        val pageW = out.width.toFloat()
        val pageH = out.height.toFloat()
        if (pageW < 8f || pageH < 8f || blocks.isEmpty()) return@withContext out

        // Filter out blank and unchanged blocks (keep original razor-sharp text when unchanged)
        // and remove duplicate heavily-overlapping regions.
        val filteredBlocks = deduplicateOverlappingBlocks(
            blocks.filter { block ->
                val trans = block.translatedText.trim()
                val orig = block.originalText.trim()
                trans.isNotEmpty() && (orig.isEmpty() || !trans.equals(orig, ignoreCase = false))
            }
        )
        if (filteredBlocks.isEmpty()) return@withContext out

        // Analyze all blocks against the untouched original bitmap BEFORE erasing anything
        val analyzedRegions = filteredBlocks.mapNotNull { block ->
            analyzeBlockRegion(
                bitmap = originalBitmap,
                block = block,
                pageW = pageW,
                pageH = pageH,
                preserveLayout = preserveLayout
            )
        }
        if (analyzedRegions.isEmpty()) return@withContext out

        val canvas = Canvas(out)

        // PASS 1: Clean, border-safe background erasure for all blocks first
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        for (region in analyzedRegions) {
            val rect = region.eraseRect
            if (colorDistance(region.topBgColor, region.bottomBgColor) > 6f && rect.height() >= 8f) {
                bgPaint.shader = android.graphics.LinearGradient(
                    rect.left,
                    rect.top,
                    rect.left,
                    rect.bottom,
                    region.topBgColor,
                    region.bottomBgColor,
                    android.graphics.Shader.TileMode.CLAMP
                )
            } else {
                bgPaint.shader = null
                bgPaint.color = region.topBgColor
            }
            canvas.drawRoundRect(rect, 2f, 2f, bgPaint)
        }
        bgPaint.shader = null

        // PASS 2: Crisp, original-matched typography rendering on top
        for (region in analyzedRegions) {
            val block = region.block
            val drawRect = region.drawRect
            val availableW = max(8f, drawRect.width()).roundToInt()
            val availableH = max(8f, drawRect.height())

            val baseFamily = if (preserveTypography) {
                when (block.fontStyle) {
                    TextFontStyle.SERIF -> Typeface.SERIF
                    TextFontStyle.MONO -> Typeface.MONOSPACE
                    TextFontStyle.SANS -> Typeface.SANS_SERIF
                }
            } else {
                Typeface.SANS_SERIF
            }

            val styleFlags = if (preserveTypography) {
                when {
                    block.isBold && block.isItalic -> Typeface.BOLD_ITALIC
                    block.isBold -> Typeface.BOLD
                    block.isItalic -> Typeface.ITALIC
                    else -> Typeface.NORMAL
                }
            } else {
                Typeface.NORMAL
            }

            val textPaint = TextPaint(
                Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG
            ).apply {
                color = region.inkColor
                typeface = Typeface.create(baseFamily, styleFlags)
            }

            val layoutAlign = when (block.alignment) {
                TextAlignStyle.CENTER -> Layout.Alignment.ALIGN_CENTER
                TextAlignStyle.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                TextAlignStyle.LEFT -> Layout.Alignment.ALIGN_NORMAL
            }

            val isMultiLineOriginal = region.detectedLineCount >= 2
            val lineSpacingMult = if (isMultiLineOriginal) 1.12f else 1.05f

            // Match the original visual font size measured from the bitmap ink height
            val maxAllowedSize = max(7f, min(availableH * 0.90f, pageW * 0.065f))
            val idealSize = (region.estimatedOriginalLineHeightPx * 0.84f)
                .coerceIn(min(8.5f, maxAllowedSize), maxAllowedSize)

            val layout = fitTextLayoutToBox(
                text = block.translatedText.trim(),
                paint = textPaint,
                maxWidthPx = availableW,
                maxHeightPx = availableH,
                alignment = layoutAlign,
                idealTextSizePx = idealSize,
                lineSpacingMult = lineSpacingMult
            )

            canvas.save()
            // Clip cleanly to the safe erase boundary so text never bleeds into borders or graphics
            val clipLeft = min(region.eraseRect.left, drawRect.left)
            val clipTop = min(region.eraseRect.top, drawRect.top)
            val clipRight = max(region.eraseRect.right, drawRect.right)
            val clipBottom = max(region.eraseRect.bottom, drawRect.bottom)
            canvas.clipRect(clipLeft, clipTop, clipRight, clipBottom)

            val verticalOffset = if (isMultiLineOriginal && layout.lineCount >= 2) {
                // Keep multi-line paragraphs top-anchored to the original first line baseline
                ((availableH - layout.height) * 0.12f).coerceAtLeast(0f)
            } else {
                // Vertically center single-line headings, labels, and table cells cleanly
                ((availableH - layout.height) / 2f).coerceAtLeast(0f)
            }
            canvas.translate(drawRect.left, drawRect.top + verticalOffset)
            layout.draw(canvas)
            canvas.restore()
        }

        out
    }

    private fun deduplicateOverlappingBlocks(blocks: List<TranslatedTextBlock>): List<TranslatedTextBlock> {
        if (blocks.size <= 1) return blocks
        // Prefer larger/more informative blocks first so tiny redundant fragments are skipped
        val sorted = blocks.sortedByDescending { b ->
            val area = max(1f, (b.xMax - b.xMin)) * max(1f, (b.yMax - b.yMin))
            area + b.translatedText.length * 10f
        }
        val kept = mutableListOf<TranslatedTextBlock>()
        for (candidate in sorted) {
            val overlapsExisting = kept.any { existing ->
                computeIoU(candidate, existing) > 0.55f || computeContainment(candidate, existing) > 0.80f
            }
            if (!overlapsExisting) {
                kept += candidate
            }
        }
        // Return in natural top-to-bottom, left-to-right reading order
        return kept.sortedWith(compareBy<TranslatedTextBlock> { (it.yMin / 15f).toInt() }.thenBy { it.xMin })
    }

    private fun computeIoU(a: TranslatedTextBlock, b: TranslatedTextBlock): Float {
        val ix0 = max(a.xMin, b.xMin)
        val iy0 = max(a.yMin, b.yMin)
        val ix1 = min(a.xMax, b.xMax)
        val iy1 = min(a.yMax, b.yMax)
        val interW = (ix1 - ix0).coerceAtLeast(0f)
        val interH = (iy1 - iy0).coerceAtLeast(0f)
        val inter = interW * interH
        if (inter <= 0f) return 0f
        val areaA = (a.xMax - a.xMin).coerceAtLeast(1f) * (a.yMax - a.yMin).coerceAtLeast(1f)
        val areaB = (b.xMax - b.xMin).coerceAtLeast(1f) * (b.yMax - b.yMin).coerceAtLeast(1f)
        return inter / (areaA + areaB - inter).coerceAtLeast(1f)
    }

    private fun computeContainment(inner: TranslatedTextBlock, outer: TranslatedTextBlock): Float {
        val ix0 = max(inner.xMin, outer.xMin)
        val iy0 = max(inner.yMin, outer.yMin)
        val ix1 = min(inner.xMax, outer.xMax)
        val iy1 = min(inner.yMax, outer.yMax)
        val inter = (ix1 - ix0).coerceAtLeast(0f) * (iy1 - iy0).coerceAtLeast(0f)
        val innerArea = (inner.xMax - inner.xMin).coerceAtLeast(1f) * (inner.yMax - inner.yMin).coerceAtLeast(1f)
        return inter / innerArea
    }

    private fun analyzeBlockRegion(
        bitmap: Bitmap,
        block: TranslatedTextBlock,
        pageW: Float,
        pageH: Float,
        preserveLayout: Boolean
    ): AnalyzedBlockRegion? {
        val w = bitmap.width
        val h = bitmap.height
        val left = (block.xMin / 1000f * pageW).coerceIn(0f, pageW - 2f)
        val top = (block.yMin / 1000f * pageH).coerceIn(0f, pageH - 2f)
        val right = (block.xMax / 1000f * pageW).coerceIn(left + 2f, pageW)
        val bottom = (block.yMax / 1000f * pageH).coerceIn(top + 2f, pageH)

        val x0 = left.roundToInt().coerceIn(0, w - 1)
        val y0 = top.roundToInt().coerceIn(0, h - 1)
        val x1 = right.roundToInt().coerceIn(x0, w - 1)
        val y1 = bottom.roundToInt().coerceIn(y0, h - 1)

        // Read a padded patch once into an IntArray for fast color & ink-line analysis
        val margin = 5
        val px0 = (x0 - margin).coerceAtLeast(0)
        val py0 = (y0 - margin).coerceAtLeast(0)
        val px1 = (x1 + margin).coerceAtMost(w - 1)
        val py1 = (y1 + margin).coerceAtMost(h - 1)
        val patchW = (px1 - px0 + 1).coerceAtLeast(1)
        val patchH = (py1 - py0 + 1).coerceAtLeast(1)

        val pixels = IntArray(patchW * patchH)
        bitmap.getPixels(pixels, 0, patchW, px0, py0, patchW, patchH)

        fun pixelAt(gx: Int, gy: Int): Int {
            val lx = (gx - px0).coerceIn(0, patchW - 1)
            val ly = (gy - py0).coerceIn(0, patchH - 1)
            return pixels[ly * patchW + lx]
        }

        // 1. Sample perimeter ring using RGB-quantized majority mode (accurate on white, tinted, AND dark banners)
        val perimeterSamples = ArrayList<Int>(64)
        val topRingSamples = ArrayList<Int>(24)
        val bottomRingSamples = ArrayList<Int>(24)

        val topY = (y0 - 2).coerceAtLeast(py0)
        val botY = (y1 + 2).coerceAtMost(py1)
        val leftX = (x0 - 2).coerceAtLeast(px0)
        val rightX = (x1 + 2).coerceAtMost(px1)

        val stepX = max(1, (x1 - x0) / 16)
        for (x in x0..x1 step stepX) {
            val tc = pixelAt(x, topY)
            val bc = pixelAt(x, botY)
            perimeterSamples += tc
            perimeterSamples += bc
            topRingSamples += tc
            bottomRingSamples += bc
        }
        val stepY = max(1, (y1 - y0) / 8)
        for (y in y0..y1 step stepY) {
            perimeterSamples += pixelAt(leftX, y)
            perimeterSamples += pixelAt(rightX, y)
        }

        val dominantBg = findDominantColorMode(perimeterSamples)
        val topBg = filterNearColorAverage(topRingSamples, dominantBg, threshold = 38f) ?: dominantBg
        val bottomBg = filterNearColorAverage(bottomRingSamples, dominantBg, threshold = 38f) ?: dominantBg

        // 2. Scan interior pixels to recover exact ink color AND detect visual text lines
        val boxW = (x1 - x0 + 1).coerceAtLeast(1)
        val boxH = (y1 - y0 + 1).coerceAtLeast(1)
        val rowInkCounts = IntArray(boxH)
        var minInkX = x1
        var maxInkX = x0
        var minInkY = y1
        var maxInkY = y0
        var totalInkPixels = 0

        // Track top-contrast interior ink pixels for accurate color averaging
        val inkCandidates = ArrayList<Int>(128)
        val sampleStepX = max(1, boxW / 64)
        val sampleStepY = max(1, boxH / 64)

        for (y in y0..y1) {
            val rowIdx = y - y0
            var rowInk = 0
            for (x in x0..x1 step sampleStepX) {
                val px = pixelAt(x, y)
                val dist = colorDistance(px, dominantBg)
                if (dist > 48f) {
                    rowInk++
                    totalInkPixels++
                    if (x < minInkX) minInkX = x
                    if (x > maxInkX) maxInkX = x
                    if (y < minInkY) minInkY = y
                    if (y > maxInkY) maxInkY = y
                    if ((rowIdx % sampleStepY) == 0 && inkCandidates.size < 256) {
                        inkCandidates += px
                    }
                }
            }
            rowInkCounts[rowIdx] = rowInk
        }

        val inkColor = computeCleanInkColor(inkCandidates, dominantBg)

        // 3. Measure actual visual lines from the horizontal ink projection
        var detectedLines = 0
        var inLineBand = false
        var currentBandHeight = 0
        var totalBandHeight = 0
        val minBandPx = max(2, (pageH * 0.003f).roundToInt())

        for (r in 0 until boxH) {
            val hasInk = rowInkCounts[r] >= 1
            if (hasInk) {
                if (!inLineBand) {
                    inLineBand = true
                    currentBandHeight = 1
                } else {
                    currentBandHeight++
                }
            } else if (inLineBand) {
                if (currentBandHeight >= minBandPx) {
                    detectedLines++
                    totalBandHeight += currentBandHeight
                }
                inLineBand = false
                currentBandHeight = 0
            }
        }
        if (inLineBand && currentBandHeight >= minBandPx) {
            detectedLines++
            totalBandHeight += currentBandHeight
        }

        // Fallback estimate if ink scan was sparse (e.g. very faint text or tiny test bitmap)
        val safeLineCount = if (detectedLines > 0) {
            detectedLines.coerceAtMost(24)
        } else {
            val approxCharsPerLine = max(12, (boxW / max(8f, pageW * 0.009f)).roundToInt())
            max(1, (block.originalText.length / approxCharsPerLine)).coerceAtMost(12)
        }

        // Compute true line height (ink height + interline leading)
        val measuredLineHeightPx = if (detectedLines > 0 && maxInkY > minInkY) {
            if (detectedLines == 1) {
                // Single line: ink cap+descender height is ~0.78 of font line height
                ((maxInkY - minInkY + 1) / 0.78f).coerceAtMost(boxH.toFloat())
            } else {
                // Multi-line: span divided by line count closely matches original leading
                ((maxInkY - minInkY + 1).toFloat() / detectedLines.toFloat())
            }
        } else {
            boxH.toFloat() / safeLineCount.toFloat()
        }

        // 4. Content-aware border-safe expansion so descenders/ascenders are completely erased
        //    without ever erasing table grid lines or card borders.
        fun isHorizontalBorderLine(gy: Int): Boolean {
            if (gy !in py0..py1) return true
            var nonBg = 0
            var total = 0
            val sx = max(1, boxW / 20)
            for (x in x0..x1 step sx) {
                total++
                if (colorDistance(pixelAt(x, gy), dominantBg) > 42f) nonBg++
            }
            return total > 0 && (nonBg.toFloat() / total.toFloat()) >= 0.58f
        }

        fun isVerticalBorderLine(gx: Int): Boolean {
            if (gx !in px0..px1) return true
            var nonBg = 0
            var total = 0
            val sy = max(1, boxH / 12)
            for (y in y0..y1 step sy) {
                total++
                if (colorDistance(pixelAt(gx, y), dominantBg) > 42f) nonBg++
            }
            return total > 0 && (nonBg.toFloat() / total.toFloat()) >= 0.58f
        }

        val maxExpand = if (preserveLayout) 3 else 4
        var safeLeft = x0
        for (d in 1..maxExpand) {
            val cand = x0 - d
            if (cand < 0 || isVerticalBorderLine(cand)) break
            safeLeft = cand
        }
        var safeRight = x1
        for (d in 1..maxExpand) {
            val cand = x1 + d
            if (cand >= w || isVerticalBorderLine(cand)) break
            safeRight = cand
        }
        var safeTop = y0
        for (d in 1..maxExpand) {
            val cand = y0 - d
            if (cand < 0 || isHorizontalBorderLine(cand)) break
            safeTop = cand
        }
        var safeBottom = y1
        for (d in 1..maxExpand) {
            val cand = y1 + d
            if (cand >= h || isHorizontalBorderLine(cand)) break
            safeBottom = cand
        }

        // Also shrink inward by 1px if the original box edge itself sits directly on a table border
        if (preserveLayout && boxW > 12 && isVerticalBorderLine(safeLeft)) safeLeft = (safeLeft + 2).coerceAtMost(safeRight - 2)
        if (preserveLayout && boxW > 12 && isVerticalBorderLine(safeRight)) safeRight = (safeRight - 2).coerceAtLeast(safeLeft + 2)
        if (preserveLayout && boxH > 12 && isHorizontalBorderLine(safeTop)) safeTop = (safeTop + 2).coerceAtMost(safeBottom - 2)
        if (preserveLayout && boxH > 12 && isHorizontalBorderLine(safeBottom)) safeBottom = (safeBottom - 2).coerceAtLeast(safeTop + 2)

        val eraseLeft = safeLeft.toFloat().coerceIn(0f, (pageW - 2f).coerceAtLeast(0f))
        val eraseTop = safeTop.toFloat().coerceIn(0f, (pageH - 2f).coerceAtLeast(0f))
        val eraseRight = (safeRight + 1).toFloat().coerceIn(min(eraseLeft + 2f, pageW), pageW)
        val eraseBottom = (safeBottom + 1).toFloat().coerceIn(min(eraseTop + 2f, pageH), pageH)
        val eraseRect = RectF(eraseLeft, eraseTop, eraseRight, eraseBottom)

        // Draw rect uses the clean inner text area (snapping closely to original ink horizontal start when reliable)
        val maxDrawLeft = (eraseRect.right - 2f).coerceAtLeast(eraseRect.left)
        val drawLeft = if (totalInkPixels > 12 && block.alignment == TextAlignStyle.LEFT && (minInkX - x0) in 0..16) {
            minInkX.toFloat().coerceIn(eraseRect.left, maxDrawLeft)
        } else {
            max(left, eraseRect.left + 1f).coerceIn(eraseRect.left, maxDrawLeft)
        }
        val drawRight = min(right, eraseRect.right - 1f).coerceIn(min(drawLeft + 2f, eraseRect.right), eraseRect.right)
        val drawTop = max(top, eraseRect.top).coerceIn(eraseRect.top, (eraseRect.bottom - 2f).coerceAtLeast(eraseRect.top))
        val drawBottom = min(bottom, eraseRect.bottom).coerceIn(min(drawTop + 2f, eraseRect.bottom), eraseRect.bottom)

        return AnalyzedBlockRegion(
            block = block,
            eraseRect = eraseRect,
            drawRect = RectF(drawLeft, drawTop, drawRight, drawBottom),
            topBgColor = topBg,
            bottomBgColor = bottomBg,
            inkColor = inkColor,
            detectedLineCount = safeLineCount,
            estimatedOriginalLineHeightPx = measuredLineHeightPx
        )
    }

    /**
     * Fits [text] into [maxWidthPx] x [maxHeightPx] starting from [idealTextSizePx] (matched to original)
     * and only shrinking smoothly via binary search when the translated text overflows.
     */
    private fun fitTextLayoutToBox(
        text: String,
        paint: TextPaint,
        maxWidthPx: Int,
        maxHeightPx: Float,
        alignment: Layout.Alignment,
        idealTextSizePx: Float,
        lineSpacingMult: Float
    ): StaticLayout {
        val idealLayout = buildStaticLayout(text, paint, maxWidthPx, alignment, idealTextSizePx, lineSpacingMult)
        val heightBudget = maxHeightPx * 1.06f
        if (idealLayout.height <= heightBudget) {
            return idealLayout
        }

        // Binary search between minSize and idealTextSizePx for the largest clean fit
        val minSize = min(idealTextSizePx, max(6.5f, idealTextSizePx * 0.50f))
        var low = minSize
        var high = idealTextSizePx
        var bestLayout = buildStaticLayout(text, paint, maxWidthPx, alignment, minSize, lineSpacingMult)

        repeat(8) {
            val mid = (low + high) / 2f
            val candidate = buildStaticLayout(text, paint, maxWidthPx, alignment, mid, lineSpacingMult)
            if (candidate.height <= heightBudget) {
                bestLayout = candidate
                low = mid
            } else {
                high = mid
            }
        }
        return bestLayout
    }

    private fun buildStaticLayout(
        text: String,
        paint: TextPaint,
        width: Int,
        alignment: Layout.Alignment,
        textSizePx: Float,
        lineSpacingMult: Float = 1.08f
    ): StaticLayout {
        paint.textSize = textSizePx
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, max(1, width))
            .setAlignment(alignment)
            .setIncludePad(false)
            .setLineSpacing(0f, lineSpacingMult)
            .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)
            .build()
    }

    /**
     * Finds the dominant RGB cluster mode from [samples] by quantizing each channel into 16-level buckets.
     * Works accurately on white paper, tinted table headers, AND dark banners with light text.
     */
    private fun findDominantColorMode(samples: List<Int>): Int {
        if (samples.isEmpty()) return Color.WHITE
        val counts = HashMap<Int, Int>(16)
        val sumR = HashMap<Int, Long>(16)
        val sumG = HashMap<Int, Long>(16)
        val sumB = HashMap<Int, Long>(16)

        var bestKey = 0
        var bestCount = -1
        for (color in samples) {
            val r = Color.red(color)
            val g = Color.green(color)
            val b = Color.blue(color)
            val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            val newCount = (counts[key] ?: 0) + 1
            counts[key] = newCount
            sumR[key] = (sumR[key] ?: 0L) + r
            sumG[key] = (sumG[key] ?: 0L) + g
            sumB[key] = (sumB[key] ?: 0L) + b
            if (newCount > bestCount) {
                bestCount = newCount
                bestKey = key
            }
        }
        val count = bestCount.coerceAtLeast(1)
        val avgR = ((sumR[bestKey] ?: 255L) / count).toInt().coerceIn(0, 255)
        val avgG = ((sumG[bestKey] ?: 255L) / count).toInt().coerceIn(0, 255)
        val avgB = ((sumB[bestKey] ?: 255L) / count).toInt().coerceIn(0, 255)
        return Color.rgb(avgR, avgG, avgB)
    }

    private fun filterNearColorAverage(samples: List<Int>, reference: Int, threshold: Float): Int? {
        var r = 0L
        var g = 0L
        var b = 0L
        var count = 0
        for (c in samples) {
            if (colorDistance(c, reference) <= threshold) {
                r += Color.red(c)
                g += Color.green(c)
                b += Color.blue(c)
                count++
            }
        }
        if (count == 0) return null
        return Color.rgb((r / count).toInt(), (g / count).toInt(), (b / count).toInt())
    }

    /**
     * Averages the strongest-contrast interior ink pixels (top 25% farthest from [bgColor])
     * so anti-aliased edge gray pixels do not wash out the original ink color.
     */
    private fun computeCleanInkColor(candidates: List<Int>, bgColor: Int): Int {
        val bgLum = luminance(bgColor)
        val defaultInk = if (bgLum > 135f) Color.rgb(15, 23, 42) else Color.WHITE
        if (candidates.isEmpty()) return defaultInk

        val sorted = candidates.sortedByDescending { colorDistance(it, bgColor) }
        val takeCount = max(1, (sorted.size * 0.25f).roundToInt()).coerceAtMost(sorted.size)
        var r = 0L
        var g = 0L
        var b = 0L
        for (i in 0 until takeCount) {
            val c = sorted[i]
            r += Color.red(c)
            g += Color.green(c)
            b += Color.blue(c)
        }
        val sampled = Color.rgb((r / takeCount).toInt(), (g / takeCount).toInt(), (b / takeCount).toInt())
        val contrastLum = abs(luminance(sampled) - bgLum)
        return if (contrastLum >= 58f) sampled else defaultInk
    }

    private fun colorDistance(c1: Int, c2: Int): Float {
        val dr = (Color.red(c1) - Color.red(c2)).toFloat()
        val dg = (Color.green(c1) - Color.green(c2)).toFloat()
        val db = (Color.blue(c1) - Color.blue(c2)).toFloat()
        return kotlin.math.sqrt(dr * dr + dg * dg + db * db)
    }

    private fun luminance(color: Int): Float {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        return 0.299f * r + 0.587f * g + 0.114f * b
    }

    /**
     * Writes all pages (using translated bitmaps where available, or rendered originals otherwise)
     * into an exported multi-page PDF file.
     */
    suspend fun exportTranslatedPdf(
        context: Context,
        originalPdfFile: File,
        pageCount: Int,
        translatedPages: Map<Int, Bitmap>,
        baseFileName: String,
        targetLanguageCode: String,
        pageIndices: List<Int> = (0 until pageCount).toList()
    ): File = withContext(Dispatchers.IO) {
        val cleanBase = baseFileName.removeSuffix(".pdf").removeSuffix(".PDF")
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val cleanLang = targetLanguageCode.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val outFile = File(context.cacheDir, "${cleanBase}_Translated_${cleanLang}.pdf")

        val doc = PdfDocument()
        try {
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            val indicesToExport = pageIndices
                .filter { it in 0 until pageCount }
                .ifEmpty { (0 until pageCount).toList() }

            indicesToExport.forEachIndexed { outIdx, pageIndex ->
                val cached = translatedPages[pageIndex]?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
                val pageBitmap = cached ?: renderPageBitmap(originalPdfFile, pageIndex)
                val widthPt = 595
                val aspect = pageBitmap.height.toFloat() / max(1, pageBitmap.width).toFloat()
                val heightPt = max(1, (widthPt * aspect).roundToInt())

                val pageInfo = PdfDocument.PageInfo.Builder(widthPt, heightPt, outIdx + 1).create()
                val page = doc.startPage(pageInfo)
                page.canvas.drawBitmap(pageBitmap, null, Rect(0, 0, widthPt, heightPt), paint)
                doc.finishPage(page)

                if (cached == null && !pageBitmap.isRecycled) {
                    pageBitmap.recycle()
                }
            }

            FileOutputStream(outFile).use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
        outFile
    }
}
