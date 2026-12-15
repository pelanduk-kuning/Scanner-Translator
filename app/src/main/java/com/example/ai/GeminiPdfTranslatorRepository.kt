package com.example.ai

import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import com.example.model.PageTranslationResult
import com.example.model.TextAlignStyle
import com.example.model.TextFontStyle
import com.example.model.TranslatedTextBlock
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import java.util.Locale

private const val TAG = "MlKitPdfTranslator"

class GeminiPdfTranslatorRepository {

    private var translator: Translator? = null
    private var activeSourceLang: String? = null
    private var activeTargetLang: String? = null

    private val textRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private fun mapToMlKitLanguageCode(codeOrName: String): String {
        val cleaned = codeOrName.trim().lowercase(Locale.ROOT)
        return when {
            cleaned in listOf("id", "ind", "indonesia", "indonesian") -> TranslateLanguage.INDONESIAN
            cleaned in listOf("en", "eng", "inggris", "english") -> TranslateLanguage.ENGLISH
            cleaned in listOf("ja", "jpn", "jepang", "japanese") -> TranslateLanguage.JAPANESE
            cleaned in listOf("zh", "chi", "mandarin", "chinese") -> TranslateLanguage.CHINESE
            cleaned in listOf("ko", "kor", "korea", "korean") -> TranslateLanguage.KOREAN
            cleaned in listOf("de", "deu", "jerman", "german") -> TranslateLanguage.GERMAN
            cleaned in listOf("fr", "fra", "prancis", "french") -> TranslateLanguage.FRENCH
            cleaned in listOf("ar", "ara", "arab", "arabic") -> TranslateLanguage.ARABIC
            cleaned in listOf("es", "spa", "spanyol", "spanish") -> TranslateLanguage.SPANISH
            cleaned in listOf("ru", "rus", "rusia", "russian") -> TranslateLanguage.RUSSIAN
            cleaned in listOf("nl", "nld", "belanda", "dutch") -> TranslateLanguage.DUTCH
            else -> TranslateLanguage.fromLanguageTag(cleaned) ?: TranslateLanguage.ENGLISH
        }
    }

    private suspend fun detectSourceLanguage(sampleText: String): String {
        if (sampleText.isBlank()) return TranslateLanguage.ENGLISH
        return try {
            val identifier = LanguageIdentification.getClient()
            val detectedTag = identifier.identifyLanguage(sampleText.take(600)).await()
            identifier.close()
            if (detectedTag == "und") {
                TranslateLanguage.ENGLISH
            } else {
                TranslateLanguage.fromLanguageTag(detectedTag) ?: TranslateLanguage.ENGLISH
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Language identification fallback to English", e)
            TranslateLanguage.ENGLISH
        }
    }

    private suspend fun getOrCreateTranslator(sourceCode: String, targetCode: String): Translator {
        if (translator == null || activeSourceLang != sourceCode || activeTargetLang != targetCode) {
            translator?.close()
            val options = TranslatorOptions.Builder()
                .setSourceLanguage(sourceCode)
                .setTargetLanguage(targetCode)
                .build()
            val newClient = Translation.getClient(options)
            val conditions = DownloadConditions.Builder().build()
            newClient.downloadModelIfNeeded(conditions).await()

            translator = newClient
            activeSourceLang = sourceCode
            activeTargetLang = targetCode
        }
        return translator!!
    }

    suspend fun translatePage(
        pageIndex: Int,
        pageBitmap: Bitmap,
        sourceLang: String,
        targetLang: String,
        customGlossary: String,
        preserveNouns: Boolean,
        preserveLayout: Boolean,
        preserveTypography: Boolean
    ): PageTranslationResult {
        currentCoroutineContext().ensureActive()

        val imgWidth = pageBitmap.width.coerceAtLeast(1).toFloat()
        val imgHeight = pageBitmap.height.coerceAtLeast(1).toFloat()

        // 1. Ekstrak blok & baris teks beserta koordinatnya menggunakan ML Kit OCR On-Device
        val inputImage = InputImage.fromBitmap(pageBitmap, 0)
        val visionText = textRecognizer.process(inputImage).await()

        val rawElements = extractTextElements(visionText, preserveLayout)
        if (rawElements.isEmpty()) {
            return PageTranslationResult(
                pageIndex = pageIndex,
                blocks = emptyList(),
                preservedNouns = emptyList()
            )
        }

        // 2. Tentukan bahasa sumber & target untuk ML Kit Translation
        val combinedSample = rawElements.take(15).joinToString(" ") { it.text }
        val resolvedSource = if (sourceLang.equals("auto", ignoreCase = true) || sourceLang.isBlank()) {
            detectSourceLanguage(combinedSample)
        } else {
            mapToMlKitLanguageCode(sourceLang)
        }
        val resolvedTarget = mapToMlKitLanguageCode(targetLang)

        val sameLanguage = resolvedSource == resolvedTarget
        val mlKitClient = if (!sameLanguage) {
            getOrCreateTranslator(resolvedSource, resolvedTarget)
        } else {
            null
        }

        // 3. Siapkan daftar istilah yang tidak boleh diterjemahkan (glosarium + proper nouns)
        val userGlossaryTerms = customGlossary
            .split(",", "\n", ";")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val detectedPreservedNouns = linkedSetOf<String>()
        val translatedBlocks = mutableListOf<TranslatedTextBlock>()

        // 4. Terjemahkan setiap blok secara lokal di perangkat
        for (element in rawElements) {
            currentCoroutineContext().ensureActive()
            val originalText = element.text.trim()
            if (originalText.isEmpty()) continue

            val protectedTerms = linkedSetOf<String>()
            userGlossaryTerms.forEach { term ->
                if (originalText.contains(term, ignoreCase = true)) {
                    protectedTerms.add(term)
                }
            }
            if (preserveNouns) {
                extractProperNouns(originalText).forEach { noun ->
                    protectedTerms.add(noun)
                }
            }

            val translatedText = if (sameLanguage || mlKitClient == null) {
                originalText
            } else {
                translateWithProtectedTerms(
                    client = mlKitClient,
                    text = originalText,
                    protectedTerms = protectedTerms.toList()
                )
            }

            protectedTerms.forEach { detectedPreservedNouns.add(it) }

            val box = element.boundingBox
            val rawY0 = ((box.top / imgHeight) * 1000f).coerceIn(0f, 999f)
            val rawX0 = ((box.left / imgWidth) * 1000f).coerceIn(0f, 999f)
            val rawY1 = ((box.bottom / imgHeight) * 1000f).coerceIn(rawY0 + 1f, 1000f)
            val rawX1 = ((box.right / imgWidth) * 1000f).coerceIn(rawX0 + 1f, 1000f)

            val lineHeight = (box.height() / element.lineCount.coerceAtLeast(1)).toFloat()
            val isBoldGuess = preserveTypography && lineHeight > (imgHeight * 0.022f)
            val alignmentGuess = if (preserveTypography) {
                val centerX = (rawX0 + rawX1) / 2f
                when {
                    rawX0 > 180f && kotlin.math.abs(centerX - 500f) < 60f -> TextAlignStyle.CENTER
                    rawX1 > 900f && rawX0 > 550f -> TextAlignStyle.RIGHT
                    else -> TextAlignStyle.LEFT
                }
            } else {
                TextAlignStyle.LEFT
            }

            translatedBlocks += TranslatedTextBlock(
                originalText = originalText,
                translatedText = translatedText.ifBlank { originalText },
                yMin = rawY0,
                xMin = rawX0,
                yMax = rawY1,
                xMax = rawX1,
                fontStyle = TextFontStyle.SANS,
                isBold = isBoldGuess,
                isItalic = false,
                alignment = alignmentGuess
            )
        }

        return PageTranslationResult(
            pageIndex = pageIndex,
            blocks = translatedBlocks,
            preservedNouns = detectedPreservedNouns.toList()
        )
    }

    private data class OcrTextElement(
        val text: String,
        val boundingBox: Rect,
        val lineCount: Int
    )

    private fun extractTextElements(visionText: Text, preserveLayout: Boolean): List<OcrTextElement> {
        val result = mutableListOf<OcrTextElement>()
        for (block in visionText.textBlocks) {
            if (preserveLayout) {
                // Pertahankan per baris agar sel tabel dan kolom tidak saling bertabrakan
                for (line in block.lines) {
                    val rect = line.boundingBox ?: continue
                    val cleaned = line.text.trim()
                    if (cleaned.isNotEmpty()) {
                        result += OcrTextElement(
                            text = cleaned,
                            boundingBox = rect,
                            lineCount = 1
                        )
                    }
                }
            } else {
                val rect = block.boundingBox ?: continue
                val cleaned = block.text.replace("\n", " ").trim()
                if (cleaned.isNotEmpty()) {
                    result += OcrTextElement(
                        text = cleaned,
                        boundingBox = rect,
                        lineCount = block.lines.size.coerceAtLeast(1)
                    )
                }
            }
        }
        return result
    }

    private fun extractProperNouns(text: String): List<String> {
        // Deteksi kode standar/teknis (mis. ISO-9001, D85SSE-2, PT Harmoni...) & nama berawalan huruf kapital di tengah kalimat
        val nouns = linkedSetOf<String>()
        val codePattern = Regex("\\b[A-Z0-9]{2,}(?:[-/][A-Z0-9]+)+\\b")
        codePattern.findAll(text).forEach { match ->
            nouns.add(match.value)
        }

        val words = text.split(Regex("\\s+"))
        for (i in 1 until words.size) {
            val cleanWord = words[i].trim(',', '.', ';', ':', '(', ')', '"', '\'')
            if (cleanWord.length >= 2 && cleanWord[0].isUpperCase() && cleanWord.any { it.isLowerCase() }) {
                nouns.add(cleanWord)
            }
        }
        return nouns.toList()
    }

    private suspend fun translateWithProtectedTerms(
        client: Translator,
        text: String,
        protectedTerms: List<String>
    ): String {
        if (protectedTerms.isEmpty()) {
            return client.translate(text).await()
        }

        var workingText = text
        val tokenMap = mutableMapOf<String, String>()
        protectedTerms
            .sortedByDescending { it.length }
            .forEachIndexed { index, term ->
                val token = "ZXQ${index}QXZ"
                val regex = Regex(Regex.escape(term), RegexOption.IGNORE_CASE)
                if (regex.containsMatchIn(workingText)) {
                    workingText = regex.replace(workingText, token)
                    tokenMap[token] = term
                }
            }

        var translated = client.translate(workingText).await()
        tokenMap.forEach { (token, originalTerm) ->
            translated = translated.replace(token, originalTerm, ignoreCase = true)
        }
        return translated
    }

    fun close() {
        translator?.close()
        translator = null
        textRecognizer.close()
    }
}
