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
     * Renders a single PDF page to a crisp ARGB_8888 Bitmap scaled to [targetWidthPx] on white paper.
     */
    suspend fun renderPageBitmap(
        pdfFile: File,
        pageIndex: Int,
        targetWidthPx: Int = 1240
    ): Bitmap = withContext(Dispatchers.IO) {
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val safeIdx = pageIndex.coerceIn(0, max(0, renderer.pageCount - 1))
                renderer.openPage(safeIdx).use { page ->
                    val aspect = page.height.toFloat() / max(1, page.width).toFloat()
                    val width = targetWidthPx
                    val height = max(1, (width * aspect).roundToInt())
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            }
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

    /**
     * Reconstructs a translated PDF page bitmap on top of the original page bitmap,
     * keeping embedded images, graphics, and table borders intact while neatly replacing
     * text blocks with matching typography, background color, and ink color.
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
        val canvas = Canvas(out)
        val pageW = out.width.toFloat()
        val pageH = out.height.toFloat()
        if (pageW < 8f || pageH < 8f) return@withContext out

        for (block in blocks) {
            if (block.translatedText.isBlank()) continue

            val left = (block.xMin / 1000f * pageW).coerceIn(0f, pageW - 4f)
            val top = (block.yMin / 1000f * pageH).coerceIn(0f, pageH - 4f)
            val right = (block.xMax / 1000f * pageW).coerceIn(left + 4f, pageW)
            val bottom = (block.yMax / 1000f * pageH).coerceIn(top + 4f, pageH)

            val rawRect = RectF(left, top, right, bottom)
            val (bgColor, textColor) = sampleColors(out, rawRect)

            // Inset slightly when preserving layout to protect adjacent table borders
            val inset = if (preserveLayout) 1.5f else 0f
            val fillLeft = (rawRect.left - 1f + inset).coerceIn(0f, pageW - 2f)
            val fillTop = (rawRect.top - 1f + inset).coerceIn(0f, pageH - 2f)
            val fillRight = (rawRect.right + 1f - inset).coerceIn(fillLeft + 2f, pageW)
            val fillBottom = (rawRect.bottom + 1f - inset).coerceIn(fillTop + 2f, pageH)
            val fillRect = RectF(fillLeft, fillTop, fillRight, fillBottom)

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = bgColor
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(fillRect, 2f, 2f, bgPaint)

            val availableW = max(12f, fillRect.width()).roundToInt()
            val availableH = max(10f, fillRect.height())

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

            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textColor
                typeface = Typeface.create(baseFamily, styleFlags)
            }

            val layoutAlign = when (block.alignment) {
                TextAlignStyle.CENTER -> Layout.Alignment.ALIGN_CENTER
                TextAlignStyle.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                TextAlignStyle.LEFT -> Layout.Alignment.ALIGN_NORMAL
            }

            // Determine initial font size based on bounding box height and line count heuristic
            val estimatedLines = max(1, (block.originalText.length / max(12, (availableW / 12))).coerceAtMost(8))
            val maxCandidateSize = max(7.5f, min(availableH * 0.88f, pageW * 0.065f))
            val minCandidateSize = min(9f, maxCandidateSize)
            var candidateSize = (availableH / (estimatedLines * 1.18f))
                .coerceIn(minCandidateSize, maxCandidateSize)

            var layout = buildStaticLayout(block.translatedText, textPaint, availableW, layoutAlign, candidateSize)

            // Shrink-to-fit loop so translated text never overflows table cells or columns
            var attempts = 0
            while (layout.height > availableH * 1.08f && candidateSize > 7.5f && attempts < 14) {
                candidateSize *= 0.88f
                layout = buildStaticLayout(block.translatedText, textPaint, availableW, layoutAlign, candidateSize)
                attempts++
            }

            canvas.save()
            val verticalOffset = ((availableH - layout.height) / 2f).coerceAtLeast(0f)
            canvas.translate(fillRect.left, fillRect.top + verticalOffset)
            layout.draw(canvas)
            canvas.restore()
        }

        out
    }

    private fun buildStaticLayout(
        text: String,
        paint: TextPaint,
        width: Int,
        alignment: Layout.Alignment,
        textSizePx: Float
    ): StaticLayout {
        paint.textSize = textSizePx
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, max(1, width))
            .setAlignment(alignment)
            .setIncludePad(false)
            .setLineSpacing(0f, 1.08f)
            .build()
    }

    /**
     * Samples the dominant perimeter background color and contrasting ink color inside [rect].
     */
    private fun sampleColors(bitmap: Bitmap, rect: RectF): Pair<Int, Int> {
        val w = bitmap.width
        val h = bitmap.height
        val x0 = rect.left.roundToInt().coerceIn(0, w - 1)
        val y0 = rect.top.roundToInt().coerceIn(0, h - 1)
        val x1 = rect.right.roundToInt().coerceIn(x0, w - 1)
        val y1 = rect.bottom.roundToInt().coerceIn(y0, h - 1)

        // Sample perimeter points (2px outside/edge) to estimate paper/cell background
        val bgSamples = mutableListOf<Int>()
        val stepX = max(1, (x1 - x0) / 8)
        for (x in x0..x1 step stepX) {
            bgSamples += bitmap.getPixel(x, (y0 - 2).coerceAtLeast(0))
            bgSamples += bitmap.getPixel(x, (y1 + 2).coerceAtMost(h - 1))
        }
        val stepY = max(1, (y1 - y0) / 4)
        for (y in y0..y1 step stepY) {
            bgSamples += bitmap.getPixel((x0 - 2).coerceAtLeast(0), y)
            bgSamples += bitmap.getPixel((x1 + 2).coerceAtMost(w - 1), y)
        }

        // Pick median-brightest cluster to avoid picking table border lines as background
        val sortedBg = bgSamples.sortedBy { luminance(it) }
        val bgColor = if (sortedBg.isNotEmpty()) {
            sortedBg[(sortedBg.size * 0.7f).roundToInt().coerceIn(0, sortedBg.lastIndex)]
        } else {
            Color.WHITE
        }

        // Sample interior points to locate ink color most distant in luminance from bgColor
        val bgLum = luminance(bgColor)
        var bestInk = if (bgLum > 128f) Color.rgb(15, 23, 42) else Color.WHITE
        var maxContrast = 0f

        val ixStep = max(1, (x1 - x0) / 14)
        val iyStep = max(1, (y1 - y0) / 6)
        for (y in y0..y1 step iyStep) {
            for (x in x0..x1 step ixStep) {
                val px = bitmap.getPixel(x, y)
                val diff = abs(luminance(px) - bgLum)
                if (diff > maxContrast && diff > 42f) {
                    maxContrast = diff
                    bestInk = px
                }
            }
        }

        return bgColor to bestInk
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
