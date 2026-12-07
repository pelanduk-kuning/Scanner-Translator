package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.model.PageTranslationResult
import com.example.model.TextAlignStyle
import com.example.model.TextFontStyle
import com.example.model.TranslatedTextBlock
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "GeminiPdfTranslator"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

class GeminiPdfTranslatorRepository {

    private val blockSchema = Schema.obj(
        properties = mapOf(
            "originalText" to Schema.string(description = "Source text in this line or table cell"),
            "translatedText" to Schema.string(description = "Translated text preserving layout length and proper nouns"),
            "box2d" to Schema.array(
                items = Schema.integer(),
                description = "Bounding box [yMin, xMin, yMax, xMax] normalized to 0..1000"
            ),
            "fontStyle" to Schema.enumeration(
                values = listOf("sans", "serif", "mono"),
                description = "Visual font family category"
            ),
            "isBold" to Schema.boolean(description = "True if text is bold/heavy weight"),
            "isItalic" to Schema.boolean(description = "True if text is italic/oblique"),
            "alignment" to Schema.enumeration(
                values = listOf("left", "center", "right"),
                description = "Horizontal text alignment in its cell or column"
            )
        )
    )

    private val pageTranslationSchema = Schema.obj(
        properties = mapOf(
            "detectedLanguage" to Schema.string(description = "Detected primary language on the page"),
            "preservedNouns" to Schema.array(
                items = Schema.string(),
                description = "Proper nouns, company/people names, places, and technical standards kept in original language"
            ),
            "blocks" to Schema.array(
                items = blockSchema,
                description = "All text regions, headings, paragraphs, chart labels, and individual table cells"
            )
        )
    )

    private fun buildGenerationConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = pageTranslationSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildGenerationConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildGenerationConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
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
        val glossaryInstruction = if (customGlossary.isNotBlank()) {
            "User-specified glossary / terms to NEVER translate (keep exact spelling): $customGlossary."
        } else {
            "No custom glossary supplied; auto-detect all proper nouns."
        }

        val nounRule = if (preserveNouns) {
            "STRICT PROPER NOUN RULE: Detect and keep all proper nouns (people names, company/organization names, city/country names if branded/official, product names, software/system names, ISO/standard codes, emails, URLs) in their exact original language inside translatedText, and list them in preservedNouns."
        } else {
            "Proper nouns may be localized naturally unless listed in the user glossary."
        }

        val layoutRule = if (preserveLayout) {
            "LAYOUT LOCK RULE: Keep each table cell, column line, chart label, and heading as its own separate block with tight accurate [yMin, xMin, yMax, xMax] coordinates (0..1000) so text never crosses table borders. Keep translatedText concise enough to fit cleanly inside the box."
        } else {
            "Group logical paragraphs cleanly with accurate [yMin, xMin, yMax, xMax] coordinates (0..1000)."
        }

        val typoRule = if (preserveTypography) {
            "TYPOGRAPHY RULE: Accurately classify fontStyle ('sans', 'serif', or 'mono'), isBold, isItalic, and alignment ('left', 'center', 'right') for every block."
        } else {
            "Classify fontStyle, isBold, isItalic, and alignment normally."
        }

        val promptText = """
            You are a precision document layout translator. Analyze this PDF page image (page ${pageIndex + 1}).
            Source language setting: $sourceLang.
            Target language: $targetLang.
            $glossaryInstruction
            $nounRule
            $layoutRule
            $typoRule
            Return every readable text block, title, subtitle, chart/diagram label, footer, and individual table cell on the page with accurate normalized 0..1000 bounding boxes [yMin, xMin, yMax, xMax].
            Do not skip short table headers or cells. Translate accurately and naturally into $targetLang.
        """.trimIndent()

        // Ensure payload image stays lightweight (< 20MB, ~1024px wide is ideal)
        val inputBitmap = if (pageBitmap.width > 1100) {
            val aspect = pageBitmap.height.toFloat() / pageBitmap.width.toFloat()
            Bitmap.createScaledBitmap(pageBitmap, 1100, (1100 * aspect).toInt().coerceAtLeast(1), true)
        } else {
            pageBitmap
        }

        val jsonString = try {
            val inputContent = content {
                image(inputBitmap)
                text(promptText)
            }

            runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(inputContent).collect { chunk ->
                    currentCoroutineContext().ensureActive()
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                    }
                }
                buffer.toString()
            }
        } finally {
            if (inputBitmap !== pageBitmap && !inputBitmap.isRecycled) {
                inputBitmap.recycle()
            }
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Gemini AI mengembalikan respons kosong untuk halaman ${pageIndex + 1}.")
        }

        return parsePageTranslationJson(pageIndex, jsonString.trim())
    }

    private fun parsePageTranslationJson(pageIndex: Int, jsonString: String): PageTranslationResult {
        val root = JSONObject(jsonString)

        val nounsJson = root.optJSONArray("preservedNouns")
        val nouns = mutableListOf<String>()
        if (nounsJson != null) {
            for (i in 0 until nounsJson.length()) {
                val noun = nounsJson.optString(i).trim()
                if (noun.isNotEmpty() && noun !in nouns) {
                    nouns += noun
                }
            }
        }

        val blocksJson = root.optJSONArray("blocks")
        val blocks = mutableListOf<TranslatedTextBlock>()
        if (blocksJson != null) {
            for (i in 0 until blocksJson.length()) {
                val item = blocksJson.optJSONObject(i) ?: continue
                val orig = item.optString("originalText").trim()
                val trans = item.optString("translatedText").trim()
                val box = item.optJSONArray("box2d") ?: continue
                if (box.length() < 4 || trans.isEmpty()) continue

                val rawY0 = box.optDouble(0, 0.0).toFloat().coerceIn(0f, 1000f)
                val rawX0 = box.optDouble(1, 0.0).toFloat().coerceIn(0f, 1000f)
                val rawY1 = box.optDouble(2, rawY0 + 20.0).toFloat().coerceIn(0f, 1000f)
                val rawX1 = box.optDouble(3, rawX0 + 40.0).toFloat().coerceIn(0f, 1000f)

                val yMin = minOf(rawY0, rawY1).coerceIn(0f, 999f)
                val xMin = minOf(rawX0, rawX1).coerceIn(0f, 999f)
                val yMax = maxOf(rawY0, rawY1).coerceIn(yMin + 1f, 1000f)
                val xMax = maxOf(rawX0, rawX1).coerceIn(xMin + 1f, 1000f)

                val fontStyle = when (item.optString("fontStyle").lowercase()) {
                    "serif" -> TextFontStyle.SERIF
                    "mono" -> TextFontStyle.MONO
                    else -> TextFontStyle.SANS
                }
                val alignStyle = when (item.optString("alignment").lowercase()) {
                    "center" -> TextAlignStyle.CENTER
                    "right" -> TextAlignStyle.RIGHT
                    else -> TextAlignStyle.LEFT
                }

                blocks += TranslatedTextBlock(
                    originalText = orig,
                    translatedText = trans,
                    yMin = yMin,
                    xMin = xMin,
                    yMax = yMax,
                    xMax = xMax,
                    fontStyle = fontStyle,
                    isBold = item.optBoolean("isBold", false),
                    isItalic = item.optBoolean("isItalic", false),
                    alignment = alignStyle
                )
            }
        }

        return PageTranslationResult(
            pageIndex = pageIndex,
            blocks = blocks,
            preservedNouns = nouns
        )
    }
}
