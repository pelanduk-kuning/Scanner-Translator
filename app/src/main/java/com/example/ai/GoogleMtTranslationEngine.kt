package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.model.PageTranslationResult
import com.example.model.TextAlignStyle
import com.example.model.TextFontStyle
import com.example.model.TranslatedTextBlock
import com.example.pdf.ExtractedPdfTextBlock
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Locale

private const val TAG = "GoogleMtEngine"

/**
 * On-device Google Neural Machine Translation (ML Kit Translate) + OCR + Language ID engine.
 * Consumes 0 Gemini AI tokens and works without API keys.
 */
class GoogleMtTranslationEngine {

    suspend fun detectLanguageCode(
        text: String,
        targetCode: String? = null
    ): String {
        val sample = text.trim().take(600)
        val defaultFallback = if (targetCode == TranslateLanguage.ENGLISH) {
            TranslateLanguage.INDONESIAN
        } else {
            TranslateLanguage.ENGLISH
        }
        if (sample.isBlank()) return defaultFallback

        detectScriptLanguageCode(sample)?.let { scriptCode ->
            return scriptCode
        }

        val identifier = LanguageIdentification.getClient()
        return try {
            val candidates = identifier.identifyPossibleLanguages(sample).await()
            val best = candidates.firstOrNull()
            val bestTag = best?.languageTag?.let { TranslateLanguage.fromLanguageTag(it) }
            if (bestTag != null) {
                if (bestTag == targetCode && best.confidence < 0.72f) {
                    val alternate = candidates
                        .drop(1)
                        .firstOrNull { cand ->
                            val tag = TranslateLanguage.fromLanguageTag(cand.languageTag)
                            tag != null && tag != targetCode && cand.confidence >= 0.18f
                        }
                        ?.let { TranslateLanguage.fromLanguageTag(it.languageTag) }
                    alternate ?: if (best.confidence < 0.55f) defaultFallback else bestTag
                } else {
                    bestTag
                }
            } else {
                defaultFallback
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Language ID fallback to $defaultFallback", e)
            defaultFallback
        } finally {
            runCatching { identifier.close() }
        }
    }

    private fun detectScriptLanguageCode(sample: String): String? {
        var arabicCount = 0
        var kanaCount = 0
        var hangulCount = 0
        var hanCount = 0
        var letterCount = 0
        for (ch in sample) {
            if (!ch.isLetter()) continue
            letterCount++
            val code = ch.code
            when {
                code in 0x0600..0x06FF || code in 0x0750..0x077F || code in 0x08A0..0x08FF -> arabicCount++
                code in 0x3040..0x309F || code in 0x30A0..0x30FF -> kanaCount++
                code in 0xAC00..0xD7AF || code in 0x1100..0x11FF || code in 0x3130..0x318F -> hangulCount++
                code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF -> hanCount++
            }
        }
        if (letterCount == 0) return null
        val threshold = (letterCount * 0.25f).coerceAtLeast(1f)
        return when {
            kanaCount >= 2 || (kanaCount >= 1 && (kanaCount + hanCount) >= threshold) -> TranslateLanguage.JAPANESE
            hangulCount >= threshold -> TranslateLanguage.KOREAN
            arabicCount >= threshold -> TranslateLanguage.ARABIC
            hanCount >= threshold -> TranslateLanguage.CHINESE
            else -> null
        }
    }

    suspend fun areOfflineModelsReady(
        sourceCode: String,
        targetCode: String
    ): Boolean {
        val modelManager = RemoteModelManager.getInstance()
        val requiredCodes = setOf(sourceCode, targetCode)
        return try {
            requiredCodes.all { code ->
                val model = TranslateRemoteModel.Builder(code).build()
                modelManager.isModelDownloaded(model).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed checking offline ML Kit model status", e)
            false
        }
    }

    /**
     * Quietly downloads Google MT on-device language models while the device is online so
     * photo scan and text translation continue working automatically when offline.
     */
    suspend fun prefetchOfflineModels(
        sourceLang: String,
        targetLang: String
    ) {
        val targetCode = toMlKitLanguageCode(targetLang) ?: return
        val sourceCodes = buildList {
            if (sourceLang.equals("Auto-Detect", ignoreCase = true) || sourceLang.isBlank()) {
                if (targetCode != TranslateLanguage.ENGLISH) add(TranslateLanguage.ENGLISH)
                if (targetCode != TranslateLanguage.INDONESIAN) add(TranslateLanguage.INDONESIAN)
            } else {
                val explicit = toMlKitLanguageCode(sourceLang)
                if (explicit != null && explicit != targetCode) {
                    add(explicit)
                }
            }
        }
        val conditions = DownloadConditions.Builder().build()
        for (src in sourceCodes) {
            currentCoroutineContext().ensureActive()
            if (areOfflineModelsReady(src, targetCode)) continue
            val options = TranslatorOptions.Builder()
                .setSourceLanguage(src)
                .setTargetLanguage(targetCode)
                .build()
            val client = Translation.getClient(options)
            try {
                client.downloadModelIfNeeded(conditions).await()
                Log.d(TAG, "Prefetched offline Google MT model pair: $src -> $targetCode")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Background prefetch skipped for $src -> $targetCode", e)
            } finally {
                runCatching { client.close() }
            }
        }
    }

    private suspend fun ensureTranslatorReady(
        translator: Translator,
        sourceCode: String,
        targetCode: String,
        isOffline: Boolean
    ) {
        if (isOffline) {
            val ready = areOfflineModelsReady(sourceCode, targetCode)
            if (!ready) {
                throw IllegalStateException(
                    "Mode offline: paket bahasa Google MT (${toAppLanguageName(sourceCode)} → ${toAppLanguageName(targetCode)}) belum terunduh di perangkat. Sambungkan internet sekali agar kamus offline otomatis siap."
                )
            }
            return
        }
        val conditions = DownloadConditions.Builder().build()
        translator.downloadModelIfNeeded(conditions).await()
    }

    suspend fun translateText(
        text: String,
        sourceLang: String,
        targetLang: String,
        customGlossary: String = "",
        preserveNouns: Boolean = true,
        isOffline: Boolean = false
    ): String {
        val cleaned = text.trim()
        if (cleaned.isBlank()) return ""

        val targetCode = toMlKitLanguageCode(targetLang)
            ?: throw IllegalArgumentException("Bahasa tujuan '$targetLang' belum didukung Google MT.")

        val sourceCode = if (sourceLang.equals("Auto-Detect", ignoreCase = true) || sourceLang.isBlank()) {
            detectLanguageCode(cleaned, targetCode)
        } else {
            toMlKitLanguageCode(sourceLang) ?: detectLanguageCode(cleaned, targetCode)
        }

        if (sourceCode == targetCode) {
            return cleaned
        }

        val glossaryTerms = parseGlossaryTerms(customGlossary)
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceCode)
            .setTargetLanguage(targetCode)
            .build()

        val translator = Translation.getClient(options)
        return try {
            ensureTranslatorReady(
                translator = translator,
                sourceCode = sourceCode,
                targetCode = targetCode,
                isOffline = isOffline
            )
            currentCoroutineContext().ensureActive()

            val paragraphs = cleaned.split("\n")
            val translatedLines = paragraphs.map { line ->
                currentCoroutineContext().ensureActive()
                if (line.isBlank()) {
                    ""
                } else {
                    val plan = ProperNounProtector.protect(
                        text = line,
                        sourceLangCode = sourceCode,
                        customGlossaryTerms = glossaryTerms,
                        preserveProperNouns = preserveNouns
                    )
                    if (plan.skipTranslation) {
                        line.trim()
                    } else {
                        val rawTranslated = translator.translate(plan.maskedText).await()
                        ProperNounProtector.restore(rawTranslated, plan).trim().ifBlank { line.trim() }
                    }
                }
            }
            translatedLines.joinToString("\n").trim()
        } finally {
            runCatching { translator.close() }
        }
    }

    /**
     * Translates pre-extracted selectable PDF text blocks on [Dispatchers.IO] without running OCR.
     */
    suspend fun translateExtractedTextBlocks(
        pageIndex: Int,
        extractedBlocks: List<ExtractedPdfTextBlock>,
        sourceLang: String,
        targetLang: String,
        customGlossary: String,
        preserveNouns: Boolean,
        isOffline: Boolean = false,
        onProgressStatus: (String) -> Unit = {}
    ): PageTranslationResult = withContext(Dispatchers.IO) {
        val targetCode = toMlKitLanguageCode(targetLang)
            ?: throw IllegalArgumentException("Bahasa tujuan '$targetLang' belum didukung Google MT.")
        if (extractedBlocks.isEmpty()) {
            return@withContext PageTranslationResult(
                pageIndex = pageIndex,
                blocks = emptyList(),
                preservedNouns = emptyList(),
                payloadBytes = 0,
                usedTextExtraction = true
            )
        }

        val payloadBytes = extractedBlocks.sumOf { it.text.toByteArray(Charsets.UTF_8).size }
        val fullPageSample = extractedBlocks.joinToString(" ") { it.text }.take(800)
        val sourceCode = if (sourceLang.equals("Auto-Detect", ignoreCase = true) || sourceLang.isBlank()) {
            detectLanguageCode(fullPageSample, targetCode)
        } else {
            toMlKitLanguageCode(sourceLang) ?: detectLanguageCode(fullPageSample, targetCode)
        }

        val glossaryTerms = parseGlossaryTerms(customGlossary)
        val preservedNouns = linkedSetOf<String>()

        if (sourceCode == targetCode) {
            val sameBlocks = extractedBlocks.map { src ->
                TranslatedTextBlock(
                    originalText = src.text,
                    translatedText = src.text,
                    yMin = src.yMin,
                    xMin = src.xMin,
                    yMax = src.yMax,
                    xMax = src.xMax,
                    fontStyle = src.fontStyle,
                    isBold = src.isBold,
                    isItalic = src.isItalic,
                    alignment = src.alignment
                )
            }
            return@withContext PageTranslationResult(
                pageIndex = pageIndex,
                blocks = sameBlocks,
                preservedNouns = emptyList(),
                payloadBytes = payloadBytes,
                usedTextExtraction = true
            )
        }

        onProgressStatus(
            if (isOffline) {
                "Mode Offline: Menerjemahkan teks halaman ${pageIndex + 1}..."
            } else {
                "Menerjemahkan teks halaman ${pageIndex + 1}..."
            }
        )

        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceCode)
            .setTargetLanguage(targetCode)
            .build()
        val translator = Translation.getClient(options)
        try {
            ensureTranslatorReady(
                translator = translator,
                sourceCode = sourceCode,
                targetCode = targetCode,
                isOffline = isOffline
            )
            currentCoroutineContext().ensureActive()

            val translateSemaphore = Semaphore(4)
            val results = coroutineScope {
                extractedBlocks.map { src ->
                    async {
                        translateSemaphore.withPermit {
                            currentCoroutineContext().ensureActive()
                            val rawText = src.text
                            val detectedForBlock = mutableListOf<String>()
                            val translated = if (isPureNumericOrSymbol(rawText)) {
                                rawText
                            } else {
                                val plan = ProperNounProtector.protect(
                                    text = rawText,
                                    sourceLangCode = sourceCode,
                                    customGlossaryTerms = glossaryTerms,
                                    preserveProperNouns = preserveNouns
                                )
                                detectedForBlock.addAll(plan.detectedTerms)
                                if (plan.skipTranslation) {
                                    rawText
                                } else {
                                    val out = translator.translate(plan.maskedText).await()
                                    ProperNounProtector.restore(out, plan).trim().ifBlank { rawText }
                                }
                            }
                            TranslatedTextBlock(
                                originalText = rawText,
                                translatedText = translated,
                                yMin = src.yMin,
                                xMin = src.xMin,
                                yMax = src.yMax,
                                xMax = src.xMax,
                                fontStyle = src.fontStyle,
                                isBold = src.isBold,
                                isItalic = src.isItalic,
                                alignment = src.alignment
                            ) to detectedForBlock
                        }
                    }
                }.awaitAll()
            }

            val translatedBlocks = results.map { it.first }
            results.forEach { (_, nouns) -> preservedNouns.addAll(nouns) }
            PageTranslationResult(
                pageIndex = pageIndex,
                blocks = translatedBlocks,
                preservedNouns = preservedNouns.toList(),
                payloadBytes = payloadBytes,
                usedTextExtraction = true
            )
        } finally {
            runCatching { translator.close() }
        }
    }

    suspend fun translatePageBitmap(
        pageIndex: Int,
        pageBitmap: Bitmap,
        sourceLang: String,
        targetLang: String,
        customGlossary: String,
        preserveNouns: Boolean,
        preserveLayout: Boolean,
        isOffline: Boolean = false,
        onProgressStatus: (String) -> Unit = {}
    ): PageTranslationResult = withContext(Dispatchers.IO) {
        val targetCode = toMlKitLanguageCode(targetLang)
            ?: throw IllegalArgumentException("Bahasa tujuan '$targetLang' belum didukung Google MT.")

        onProgressStatus(
            if (isOffline) {
                "Mode Offline • Google MT: Membaca teks OCR halaman ${pageIndex + 1}..."
            } else {
                "Google MT: Membaca teks OCR halaman ${pageIndex + 1}..."
            }
        )
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val visionText = try {
            recognizer.process(InputImage.fromBitmap(pageBitmap, 0)).await()
        } finally {
            runCatching { recognizer.close() }
        }
        currentCoroutineContext().ensureActive()

        val bmpWidth = pageBitmap.width.coerceAtLeast(1).toFloat()
        val bmpHeight = pageBitmap.height.coerceAtLeast(1).toFloat()

        // Extract bounding regions: use individual lines when preserveLayout is true for tight alignment,
        // or cohesive blocks otherwise.
        data class RawOcrRegion(
            val text: String,
            val yMin: Float,
            val xMin: Float,
            val yMax: Float,
            val xMax: Float,
            val isHeadingLike: Boolean,
            val alignment: TextAlignStyle
        )

        val regions = mutableListOf<RawOcrRegion>()
        for (block in visionText.textBlocks) {
            // Only split into per-line regions when lines have distinct column indents or wide gaps
            // (e.g. headings/table rows); keep normal prose paragraphs cohesive for cleaner layout & translation.
            val useLineGranularity = preserveLayout && block.lines.size in 2..6 && run {
                val boxes = block.lines.mapNotNull { it.boundingBox }
                if (boxes.size < 2) {
                    false
                } else {
                    val avgH = boxes.map { it.height().coerceAtLeast(1) }.average().toFloat()
                    val hasWideGap = boxes.zipWithNext().any { (a, b) -> (b.top - a.bottom) > avgH * 0.85f }
                    val hasDistinctIndent = boxes.zipWithNext().any { (a, b) ->
                        kotlin.math.abs(a.left - b.left) > bmpWidth * 0.055f
                    }
                    hasWideGap || hasDistinctIndent
                }
            }
            if (useLineGranularity) {
                for (line in block.lines) {
                    val lineText = line.text.trim()
                    val rect = line.boundingBox ?: continue
                    if (lineText.isEmpty()) continue
                    val xMin = (rect.left / bmpWidth * 1000f).coerceIn(0f, 998f)
                    val yMin = (rect.top / bmpHeight * 1000f).coerceIn(0f, 998f)
                    val xMax = (rect.right / bmpWidth * 1000f).coerceIn(xMin + 2f, 1000f)
                    val yMax = (rect.bottom / bmpHeight * 1000f).coerceIn(yMin + 2f, 1000f)
                    val boxHeightRatio = (yMax - yMin) / 1000f
                    val centerX = (xMin + xMax) / 2f
                    val align = when {
                        xMin > 120f && xMax < 880f && kotlin.math.abs(centerX - 500f) < 65f -> TextAlignStyle.CENTER
                        xMin > 580f && xMax > 840f -> TextAlignStyle.RIGHT
                        else -> TextAlignStyle.LEFT
                    }
                    regions += RawOcrRegion(
                        text = lineText,
                        yMin = yMin,
                        xMin = xMin,
                        yMax = yMax,
                        xMax = xMax,
                        isHeadingLike = boxHeightRatio >= 0.025f,
                        alignment = align
                    )
                }
            } else {
                val blockText = block.text.trim().replace(Regex("\\s+"), " ")
                val rect = block.boundingBox ?: continue
                if (blockText.isEmpty()) continue
                val xMin = (rect.left / bmpWidth * 1000f).coerceIn(0f, 998f)
                val yMin = (rect.top / bmpHeight * 1000f).coerceIn(0f, 998f)
                val xMax = (rect.right / bmpWidth * 1000f).coerceIn(xMin + 2f, 1000f)
                val yMax = (rect.bottom / bmpHeight * 1000f).coerceIn(yMin + 2f, 1000f)
                val avgLineHeightRatio = if (block.lines.isNotEmpty()) {
                    ((yMax - yMin) / block.lines.size.toFloat()) / 1000f
                } else {
                    (yMax - yMin) / 1000f
                }
                val centerX = (xMin + xMax) / 2f
                val align = when {
                    xMin > 120f && xMax < 880f && kotlin.math.abs(centerX - 500f) < 65f && block.lines.size <= 2 -> TextAlignStyle.CENTER
                    xMin > 580f && xMax > 840f && block.lines.size <= 2 -> TextAlignStyle.RIGHT
                    else -> TextAlignStyle.LEFT
                }
                regions += RawOcrRegion(
                    text = blockText,
                    yMin = yMin,
                    xMin = xMin,
                    yMax = yMax,
                    xMax = xMax,
                    isHeadingLike = avgLineHeightRatio >= 0.025f && block.lines.size <= 2,
                    alignment = align
                )
            }
        }

        if (regions.isEmpty()) {
            return@withContext PageTranslationResult(
                pageIndex = pageIndex,
                blocks = emptyList(),
                preservedNouns = emptyList()
            )
        }

        val fullPageSample = regions.joinToString(" ") { it.text }.take(800)
        val sourceCode = if (sourceLang.equals("Auto-Detect", ignoreCase = true) || sourceLang.isBlank()) {
            detectLanguageCode(fullPageSample, targetCode)
        } else {
            toMlKitLanguageCode(sourceLang) ?: detectLanguageCode(fullPageSample, targetCode)
        }

        val glossaryTerms = parseGlossaryTerms(customGlossary)
        val preservedNouns = linkedSetOf<String>()

        if (sourceCode == targetCode) {
            val sameLangBlocks = regions.map { region ->
                if (preserveNouns) {
                    val plan = ProperNounProtector.protect(
                        text = region.text,
                        sourceLangCode = sourceCode,
                        customGlossaryTerms = glossaryTerms,
                        preserveProperNouns = true
                    )
                    preservedNouns.addAll(plan.detectedTerms)
                }
                TranslatedTextBlock(
                    originalText = region.text,
                    translatedText = region.text,
                    yMin = region.yMin,
                    xMin = region.xMin,
                    yMax = region.yMax,
                    xMax = region.xMax,
                    fontStyle = TextFontStyle.SANS,
                    isBold = region.isHeadingLike,
                    isItalic = false,
                    alignment = region.alignment
                )
            }
            return@withContext PageTranslationResult(
                pageIndex = pageIndex,
                blocks = sameLangBlocks,
                preservedNouns = preservedNouns.toList()
            )
        }

        onProgressStatus(
            if (isOffline) {
                "Mode Offline • Google MT: Menerjemahkan halaman ${pageIndex + 1} (tanpa internet)..."
            } else {
                "Google MT: Menyiapkan kamus & menerjemahkan halaman ${pageIndex + 1} (0 token AI)..."
            }
        )
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceCode)
            .setTargetLanguage(targetCode)
            .build()
        val translator = Translation.getClient(options)

        try {
            ensureTranslatorReady(
                translator = translator,
                sourceCode = sourceCode,
                targetCode = targetCode,
                isOffline = isOffline
            )
            currentCoroutineContext().ensureActive()

            val translateSemaphore = Semaphore(4)
            val regionResults = coroutineScope {
                regions.map { region ->
                    async {
                        translateSemaphore.withPermit {
                            currentCoroutineContext().ensureActive()
                            val rawText = region.text
                            val detectedForRegion = mutableListOf<String>()
                            // Skip translating pure numeric/currency tokens to keep tables crisp
                            val translated = if (isPureNumericOrSymbol(rawText)) {
                                rawText
                            } else {
                                val plan = ProperNounProtector.protect(
                                    text = rawText,
                                    sourceLangCode = sourceCode,
                                    customGlossaryTerms = glossaryTerms,
                                    preserveProperNouns = preserveNouns
                                )
                                detectedForRegion.addAll(plan.detectedTerms)
                                if (plan.skipTranslation) {
                                    rawText
                                } else {
                                    val out = translator.translate(plan.maskedText).await()
                                    ProperNounProtector.restore(out, plan).trim().ifBlank { rawText }
                                }
                            }

                            TranslatedTextBlock(
                                originalText = rawText,
                                translatedText = translated,
                                yMin = region.yMin,
                                xMin = region.xMin,
                                yMax = region.yMax,
                                xMax = region.xMax,
                                fontStyle = TextFontStyle.SANS,
                                isBold = region.isHeadingLike,
                                isItalic = false,
                                alignment = region.alignment
                            ) to detectedForRegion
                        }
                    }
                }.awaitAll()
            }

            val translatedBlocks = regionResults.map { it.first }
            regionResults.forEach { (_, nouns) -> preservedNouns.addAll(nouns) }

            PageTranslationResult(
                pageIndex = pageIndex,
                blocks = translatedBlocks,
                preservedNouns = preservedNouns.toList()
            )
        } finally {
            runCatching { translator.close() }
        }
    }

    companion object {
        private val NON_LATIN_SOURCE_LANGUAGES = setOf(
            "japanese",
            "korean",
            "mandarin chinese",
            "chinese",
            "arabic"
        )

        fun isLatinOcrSupported(sourceLang: String): Boolean {
            return sourceLang.trim().lowercase(Locale.ROOT) !in NON_LATIN_SOURCE_LANGUAGES
        }

        fun toMlKitLanguageCode(appLanguage: String): String? {
            return when (appLanguage.trim().lowercase(Locale.ROOT)) {
                "indonesian", "bahasa indonesia", "id" -> TranslateLanguage.INDONESIAN
                "english", "inggris", "en" -> TranslateLanguage.ENGLISH
                "japanese", "jepang", "ja" -> TranslateLanguage.JAPANESE
                "korean", "korea", "ko" -> TranslateLanguage.KOREAN
                "mandarin chinese", "chinese", "mandarin", "zh" -> TranslateLanguage.CHINESE
                "spanish", "spanyol", "es" -> TranslateLanguage.SPANISH
                "german", "jerman", "de" -> TranslateLanguage.GERMAN
                "french", "prancis", "fr" -> TranslateLanguage.FRENCH
                "arabic", "arab", "ar" -> TranslateLanguage.ARABIC
                else -> TranslateLanguage.fromLanguageTag(appLanguage.trim().lowercase(Locale.ROOT))
            }
        }

        fun toAppLanguageName(mlKitCode: String): String {
            return when (mlKitCode) {
                TranslateLanguage.INDONESIAN -> "Indonesian"
                TranslateLanguage.ENGLISH -> "English"
                TranslateLanguage.JAPANESE -> "Japanese"
                TranslateLanguage.KOREAN -> "Korean"
                TranslateLanguage.CHINESE -> "Mandarin Chinese"
                TranslateLanguage.SPANISH -> "Spanish"
                TranslateLanguage.GERMAN -> "German"
                TranslateLanguage.FRENCH -> "French"
                TranslateLanguage.ARABIC -> "Arabic"
                else -> "English"
            }
        }

        internal fun parseGlossaryTerms(customGlossary: String): List<String> {
            return customGlossary
                .split(',', '\n', ';')
                .map { it.trim() }
                .filter { it.length >= 2 }
                .distinctBy { it.lowercase(Locale.ROOT) }
                .sortedByDescending { it.length }
        }

        internal fun maskGlossaryTerms(
            text: String,
            terms: List<String>
        ): Pair<String, Map<String, String>> {
            val plan = ProperNounProtector.protect(
                text = text,
                sourceLangCode = TranslateLanguage.ENGLISH,
                customGlossaryTerms = terms,
                preserveProperNouns = false
            )
            return plan.maskedText to plan.placeholders.associate { it.token to it.originalText }
        }

        internal fun restoreGlossaryTerms(
            translatedText: String,
            placeholders: Map<String, String>
        ): String {
            if (placeholders.isEmpty()) return translatedText
            var working = translatedText
            for ((token, original) in placeholders) {
                val regex = Regex(Regex.escape(token), RegexOption.IGNORE_CASE)
                working = regex.replace(working, Regex.escapeReplacement(original))
            }
            return working
        }

        private fun isPureNumericOrSymbol(text: String): Boolean {
            return text.none { it.isLetter() }
        }
    }
}
