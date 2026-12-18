package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.model.DocumentInsightSummary
import com.example.model.PageTranslationResult
import com.example.model.TextAlignStyle
import com.example.model.TextFontStyle
import com.example.model.TranslatedTextBlock
import com.example.model.TranslationTone
import com.example.model.VoiceSpeechResult
import com.example.pdf.ExtractedPdfTextBlock
import com.example.pdf.PdfEngine
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.UnknownHostException
import java.util.Locale

private const val TAG = "GeminiPdfTranslator"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 20_000L
private const val FALLBACK_TIMEOUT_MS = 30_000L
private const val VISION_MAX_LONG_EDGE_PX = 1280
private const val VISION_JPEG_QUALITY = 78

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

    private val pageTranslationSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "blocks" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "originalText" to Schema.string("Original extracted text"),
                            "translatedText" to Schema.string("Translated text strictly in target language"),
                            "yMin" to Schema.integer("Top coordinate 0..1000"),
                            "xMin" to Schema.integer("Left coordinate 0..1000"),
                            "yMax" to Schema.integer("Bottom coordinate 0..1000"),
                            "xMax" to Schema.integer("Right coordinate 0..1000"),
                            "fontStyle" to Schema.enumeration(listOf("SANS", "SERIF", "MONO")),
                            "isBold" to Schema.boolean(),
                            "isItalic" to Schema.boolean(),
                            "alignment" to Schema.enumeration(listOf("LEFT", "CENTER", "RIGHT"))
                        )
                    )
                ),
                "preservedNouns" to Schema.array(
                    items = Schema.string(),
                    description = "Proper nouns, brands, codes, and glossary terms kept intact"
                )
            ),
            optionalProperties = listOf("preservedNouns")
        )
    }

    private val voiceSpeechSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "detectedLanguage" to Schema.string("Detected spoken language name in English"),
                "transcript" to Schema.string("Accurate transcription of the speech"),
                "translatedText" to Schema.string("Translated speech text or empty string if translation disabled")
            )
        )
    }

    private val summarySchema by lazy {
        Schema.obj(
            properties = mapOf(
                "headline" to Schema.string("Concise headline summary"),
                "keyPoints" to Schema.array(items = Schema.string(), description = "3 to 6 key takeaways"),
                "actionItems" to Schema.array(items = Schema.string(), description = "Concrete action items if any")
            ),
            optionalProperties = listOf("actionItems")
        )
    }

    private val pageTextBlocksSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "translations" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "id" to Schema.integer("Exact block id from input"),
                            "translatedText" to Schema.string("Translated text strictly in target language")
                        )
                    )
                ),
                "preservedNouns" to Schema.array(
                    items = Schema.string(),
                    description = "Proper nouns, brands, codes, and glossary terms kept intact"
                )
            ),
            optionalProperties = listOf("preservedNouns")
        )
    }

    private fun pageConfig(level: ThinkingLevel) = generationConfig {
        temperature = 0.1f
        responseMimeType = "application/json"
        responseSchema = pageTranslationSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun textBlocksConfig(level: ThinkingLevel) = generationConfig {
        temperature = 0.1f
        responseMimeType = "application/json"
        responseSchema = pageTextBlocksSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun voiceConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = voiceSpeechSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun summaryConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = summarySchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun textConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryPageModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = pageConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackPageModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = pageConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryTextBlocksModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = textBlocksConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackTextBlocksModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = textBlocksConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryVoiceModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = voiceConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackVoiceModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = voiceConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primarySummaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = summaryConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackSummaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = summaryConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryTextModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = textConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackTextModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = textConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val quickHealthModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = generationConfig {
                maxOutputTokens = 64
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase(Locale.ROOT)
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary Gemini model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary Gemini model hit transient error; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    private suspend fun streamText(
        model: GenerativeModel,
        prompt: Content,
        onTokensUsed: (Int) -> Unit = {}
    ): String = withContext(Dispatchers.IO) {
        val buffer = StringBuilder()
        var reportedTokens = 0
        model.generateContentStream(prompt).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                buffer.append(delta)
            }
            val total = chunk.usageMetadata?.totalTokenCount ?: 0
            if (total > reportedTokens) {
                reportedTokens = total
            }
        }
        val output = buffer.toString().trim()
        val estimatedTokens = if (reportedTokens > 0) {
            reportedTokens
        } else {
            ((output.length / 4) + 320).coerceAtLeast(120)
        }
        onTokensUsed(estimatedTokens)
        output
    }

    suspend fun verifyAccountIntegration(): Result<String> {
        return try {
            val reply = withTimeout(15_000L) {
                quickHealthModel.generateContent("Reply with OK").text.orEmpty().trim()
            }
            if (reply.isNotBlank()) {
                Result.success("Gemini 4 Hydrogen")
            } else {
                Result.failure(IllegalStateException("Layanan Gemini AI mengembalikan respons kosong."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Ultra-lightweight text-only page translation path for PDFs with selectable text.
     * Sends only the extracted block strings (typically 1-5 KB) on [Dispatchers.IO] instead of
     * uploading a full-page image, drastically cutting payload size and inference latency while
     * preserving exact PDF coordinates and font metadata.
     */
    suspend fun translateExtractedTextPage(
        pageIndex: Int,
        extractedBlocks: List<ExtractedPdfTextBlock>,
        sourceLang: String,
        targetLang: String,
        customGlossary: String,
        tone: TranslationTone = TranslationTone.TECHNICAL,
        preserveNouns: Boolean = true,
        onTokensUsed: (Int) -> Unit = {}
    ): PageTranslationResult = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        if (extractedBlocks.isEmpty()) {
            return@withContext PageTranslationResult(
                pageIndex = pageIndex,
                blocks = emptyList(),
                preservedNouns = emptyList(),
                payloadBytes = 0,
                usedTextExtraction = true
            )
        }

        val inputArray = JSONArray()
        extractedBlocks.forEachIndexed { idx, block ->
            inputArray.put(
                JSONObject()
                    .put("id", idx)
                    .put("text", block.text)
            )
        }

        val sourceInstruction = if (sourceLang.equals("Auto-Detect", ignoreCase = true) || sourceLang.isBlank()) {
            "Auto-detect the source language."
        } else {
            "Source language: $sourceLang."
        }
        val glossaryInstruction = if (customGlossary.isNotBlank()) {
            "GLOSSARY / PROTECTED TERMS (keep exact or follow mapping): $customGlossary"
        } else {
            "Preserve proper nouns, organization names, product codes, model numbers, and technical identifiers exactly."
        }

        val promptText = """
            You are a high-precision technical document translator.
            $sourceInstruction
            Translate each text item in the JSON array strictly into $targetLang.
            ${tone.promptDirective}
            RULES:
            1. Return one object per input id with exact matching integer "id" and concise "translatedText" in $targetLang so it fits the original layout.
            2. Keep numbers, codes, URLs, and pure symbols unchanged (or omit unchanged items).
            ${if (preserveNouns) "3. Keep proper nouns, organization names, personal names, locations, product codes, and technical identifiers intact and list them in preservedNouns." else ""}
            4. $glossaryInstruction
            INPUT_BLOCKS:
            $inputArray
        """.trimIndent()

        val payloadBytes = promptText.toByteArray(Charsets.UTF_8).size
        Log.d(TAG, "Page ${pageIndex + 1} selectable-text payload: ${payloadBytes}B (${extractedBlocks.size} blocks)")

        val promptContent = content { text(promptText) }
        val jsonText = runWithFallback(primaryTextBlocksModel, fallbackTextBlocksModel) { model ->
            streamText(model, promptContent, onTokensUsed)
        }

        if (jsonText.isBlank()) {
            throw IllegalStateException("Layanan terjemahan mengembalikan respons kosong untuk halaman ${pageIndex + 1}.")
        }

        val root = JSONObject(jsonText)
        val translationsJson = root.optJSONArray("translations")
        val translatedById = HashMap<Int, String>(extractedBlocks.size)
        if (translationsJson != null) {
            for (i in 0 until translationsJson.length()) {
                val obj = translationsJson.optJSONObject(i) ?: continue
                val id = obj.optInt("id", -1)
                val trans = obj.optString("translatedText").trim()
                if (id in extractedBlocks.indices && trans.isNotEmpty()) {
                    translatedById[id] = trans
                }
            }
        }

        val mergedBlocks = extractedBlocks.mapIndexedNotNull { idx, srcBlock ->
            val translated = translatedById[idx] ?: return@mapIndexedNotNull null
            TranslatedTextBlock(
                originalText = srcBlock.text,
                translatedText = translated,
                yMin = srcBlock.yMin,
                xMin = srcBlock.xMin,
                yMax = srcBlock.yMax,
                xMax = srcBlock.xMax,
                fontStyle = srcBlock.fontStyle,
                isBold = srcBlock.isBold,
                isItalic = srcBlock.isItalic,
                alignment = srcBlock.alignment
            )
        }

        val nounsJson = root.optJSONArray("preservedNouns")
        val nouns = mutableListOf<String>()
        if (nounsJson != null) {
            for (i in 0 until nounsJson.length()) {
                val item = nounsJson.optString(i).trim()
                if (item.isNotEmpty()) {
                    nouns += item
                }
            }
        }

        PageTranslationResult(
            pageIndex = pageIndex,
            blocks = mergedBlocks,
            preservedNouns = nouns.distinct(),
            payloadBytes = payloadBytes,
            usedTextExtraction = true
        )
    }

    /**
     * Scanned/image PDF translation path running strictly on [Dispatchers.IO].
     * Scales bitmap to max 1280px and compresses to JPEG (quality 78, stepping down to 75 if needed)
     * before uploading to keep payload size and inference time minimal.
     */
    suspend fun translatePage(
        pageIndex: Int,
        pageBitmap: Bitmap,
        sourceLang: String,
        targetLang: String,
        customGlossary: String,
        tone: TranslationTone = TranslationTone.TECHNICAL,
        preserveNouns: Boolean = true,
        preserveLayout: Boolean = true,
        preserveTypography: Boolean = true,
        onTokensUsed: (Int) -> Unit = {}
    ): PageTranslationResult = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()

        val sourceInstruction = if (sourceLang.equals("Auto-Detect", ignoreCase = true) || sourceLang.isBlank()) {
            "Auto-detect the source language from the document image."
        } else {
            "The source language of this document is $sourceLang."
        }

        val glossaryInstruction = if (customGlossary.isNotBlank()) {
            "GLOSSARY / PROTECTED TERMS (keep exact or follow mapping): $customGlossary"
        } else {
            "Preserve proper nouns, organization names, product codes, model numbers, and technical identifiers exactly."
        }

        val layoutDirective = if (preserveLayout) {
            "LAYOUT RULES: Group each multi-line paragraph into ONE single block (do not split a paragraph line-by-line). Keep headings, banners, and each individual table cell as separate tight blocks (0..1000 normalized) that strictly enclose only the text and NEVER cross table borders, diagrams, or images. OMIT blocks containing only numbers, symbols, codes, or labels that remain identical after translation."
        } else {
            "Group adjacent lines into clean paragraph blocks with normalized 0..1000 coordinates."
        }

        val typographyDirective = if (preserveTypography) {
            "Match fontStyle (SANS, SERIF, MONO), isBold, isItalic, and alignment (LEFT, CENTER, RIGHT) accurately to the original document."
        } else {
            "Use SANS fontStyle and LEFT alignment unless clearly centered."
        }

        val promptText = """
            You are a high-precision technical document translator.
            $sourceInstruction
            Translate visible translatable text in this page image strictly into $targetLang.
            ${tone.promptDirective}
            CRITICAL RULES:
            1. Every translatedText MUST be written exclusively in $targetLang (except protected proper nouns, brands, codes, and glossary terms) and kept concise so it fits cleanly inside the original box.
            ${if (preserveNouns) "2. Keep proper nouns, organization names, personal names, locations, product codes, and technical identifiers intact and list them in preservedNouns." else ""}
            3. $glossaryInstruction
            4. $layoutDirective
            5. $typographyDirective
            Return raw JSON matching the schema. If the page has no translatable text, return {"blocks": [], "preservedNouns": []}.
        """.trimIndent()

        val jpegPayload = PdfEngine.compressBitmapToJpeg(
            source = pageBitmap,
            maxDimensionPx = VISION_MAX_LONG_EDGE_PX,
            quality = VISION_JPEG_QUALITY
        )
        Log.d(TAG, "Page ${pageIndex + 1} compressed JPEG payload: ${jpegPayload.size}B (max ${VISION_MAX_LONG_EDGE_PX}px, q=$VISION_JPEG_QUALITY)")

        val promptContent = content {
            inlineData(jpegPayload, "image/jpeg")
            text(promptText)
        }

        val jsonText = runWithFallback(primaryPageModel, fallbackPageModel) { model ->
            streamText(model, promptContent, onTokensUsed)
        }

        if (jsonText.isBlank()) {
            throw IllegalStateException("Layanan terjemahan mengembalikan respons kosong untuk halaman ${pageIndex + 1}.")
        }

        val root = JSONObject(jsonText)
        val blocksJson = root.optJSONArray("blocks")
        val parsedBlocks = mutableListOf<TranslatedTextBlock>()

        if (blocksJson != null) {
            for (i in 0 until blocksJson.length()) {
                val obj = blocksJson.optJSONObject(i) ?: continue
                val orig = obj.optString("originalText").trim()
                val trans = obj.optString("translatedText").trim()
                if (orig.isBlank() && trans.isBlank()) continue

                val yMin = obj.optDouble("yMin", 0.0).toFloat().coerceIn(0f, 995f)
                val xMin = obj.optDouble("xMin", 0.0).toFloat().coerceIn(0f, 995f)
                val yMax = obj.optDouble("yMax", (yMin + 20f).toDouble()).toFloat().coerceIn(yMin + 4f, 1000f)
                val xMax = obj.optDouble("xMax", (xMin + 100f).toDouble()).toFloat().coerceIn(xMin + 4f, 1000f)

                val fontStyle = when (obj.optString("fontStyle").uppercase(Locale.ROOT)) {
                    "SERIF" -> TextFontStyle.SERIF
                    "MONO" -> TextFontStyle.MONO
                    else -> TextFontStyle.SANS
                }
                val alignment = when (obj.optString("alignment").uppercase(Locale.ROOT)) {
                    "CENTER" -> TextAlignStyle.CENTER
                    "RIGHT" -> TextAlignStyle.RIGHT
                    else -> TextAlignStyle.LEFT
                }

                parsedBlocks += TranslatedTextBlock(
                    originalText = orig,
                    translatedText = trans.ifBlank { orig },
                    yMin = yMin,
                    xMin = xMin,
                    yMax = yMax,
                    xMax = xMax,
                    fontStyle = fontStyle,
                    isBold = obj.optBoolean("isBold", false),
                    isItalic = obj.optBoolean("isItalic", false),
                    alignment = alignment
                )
            }
        }

        val nounsJson = root.optJSONArray("preservedNouns")
        val nouns = mutableListOf<String>()
        if (nounsJson != null) {
            for (i in 0 until nounsJson.length()) {
                val item = nounsJson.optString(i).trim()
                if (item.isNotEmpty()) {
                    nouns += item
                }
            }
        }

        PageTranslationResult(
            pageIndex = pageIndex,
            blocks = parsedBlocks,
            preservedNouns = nouns.distinct(),
            payloadBytes = jpegPayload.size,
            usedTextExtraction = false
        )
    }

    suspend fun processSpeechAudio(
        audioBytes: ByteArray,
        mimeType: String,
        sourceLang: String,
        targetLang: String,
        translateOutput: Boolean,
        customGlossary: String,
        tone: TranslationTone = TranslationTone.TECHNICAL,
        onTokensUsed: (Int) -> Unit = {}
    ): VoiceSpeechResult {
        currentCoroutineContext().ensureActive()

        val sourceHint = if (sourceLang.equals("Auto-Detect", ignoreCase = true) || sourceLang.isBlank()) {
            "Detect the spoken language automatically."
        } else {
            "Expected spoken language: $sourceLang."
        }
        val glossaryNote = if (customGlossary.isNotBlank()) {
            "Keep these glossary terms / proper nouns exact without translating them: $customGlossary."
        } else {
            "Keep proper nouns and technical codes exact."
        }
        val translationDirective = if (translateOutput) {
            "Also translate the transcript strictly into $targetLang. ${tone.promptDirective}"
        } else {
            "Set translatedText to an empty string."
        }

        val prompt = content {
            inlineData(audioBytes, mimeType)
            text(
                """
                Transcribe this speech audio accurately.
                $sourceHint
                $translationDirective
                $glossaryNote
                Return raw JSON matching the schema. If no speech is audible, return empty strings.
                """.trimIndent()
            )
        }

        val jsonText = runWithFallback(primaryVoiceModel, fallbackVoiceModel) { model ->
            streamText(model, prompt, onTokensUsed)
        }
        if (jsonText.isBlank()) {
            throw IllegalStateException("Suara tidak terdeteksi atau respons kosong.")
        }

        val root = JSONObject(jsonText)
        val transcript = root.optString("transcript").trim()
        if (transcript.isBlank()) {
            throw IllegalStateException("Suara tidak terdeteksi dalam rekaman audio.")
        }
        val detectedLanguage = root.optString("detectedLanguage").trim().ifBlank { sourceLang }
        val translatedText = root.optString("translatedText").trim()

        return VoiceSpeechResult(
            detectedLanguage = detectedLanguage,
            transcript = transcript,
            translatedText = translatedText
        )
    }

    suspend fun translateVoiceText(
        transcript: String,
        sourceLang: String,
        targetLang: String,
        customGlossary: String,
        tone: TranslationTone = TranslationTone.TECHNICAL,
        onTokensUsed: (Int) -> Unit = {}
    ): String {
        currentCoroutineContext().ensureActive()

        val glossaryNote = if (customGlossary.isNotBlank()) {
            "Preserve or apply these glossary terms accurately: $customGlossary"
        } else {
            "Preserve proper nouns, brands, and technical identifiers."
        }
        val sourceNote = if (sourceLang.equals("Auto-Detect", ignoreCase = true) || sourceLang.isBlank()) {
            "Auto-detect the source language."
        } else {
            "Source language: $sourceLang."
        }

        val prompt = content {
            text(
                """
                Translate the following text into $targetLang.
                $sourceNote
                ${tone.promptDirective}
                CRITICAL LANGUAGE RULE: Output MUST be written exclusively in $targetLang (except protected proper nouns or glossary terms).
                Return ONLY the translated text without commentary, markdown fences, or quotes.
                $glossaryNote

                TEXT:
                $transcript
                """.trimIndent()
            )
        }

        val translated = runWithFallback(primaryTextModel, fallbackTextModel) { model ->
            streamText(model, prompt, onTokensUsed)
        }
        if (translated.isBlank()) {
            throw IllegalStateException("Layanan terjemahan mengembalikan respons kosong.")
        }
        return translated
    }

    suspend fun summarizeDocument(
        translatedText: String,
        targetLanguage: String,
        onTokensUsed: (Int) -> Unit = {}
    ): DocumentInsightSummary {
        currentCoroutineContext().ensureActive()

        val prompt = content {
            text(
                """
                Analyze the following translated document and provide a concise structured summary strictly in $targetLanguage.
                Return raw JSON matching the schema with headline, 3 to 6 keyPoints, and actionItems.

                DOCUMENT:
                ${translatedText.take(18_000)}
                """.trimIndent()
            )
        }

        val jsonText = runWithFallback(primarySummaryModel, fallbackSummaryModel) { model ->
            streamText(model, prompt, onTokensUsed)
        }
        if (jsonText.isBlank()) {
            throw IllegalStateException("Gagal membuat ringkasan dokumen (respons kosong).")
        }

        val root = JSONObject(jsonText)
        val headline = root.optString("headline").trim().ifBlank { "Ringkasan Dokumen" }
        val keyPointsJson = root.optJSONArray("keyPoints")
        val keyPoints = buildList {
            if (keyPointsJson != null) {
                for (i in 0 until keyPointsJson.length()) {
                    val item = keyPointsJson.optString(i).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }
        val actionItemsJson = root.optJSONArray("actionItems")
        val actionItems = buildList {
            if (actionItemsJson != null) {
                for (i in 0 until actionItemsJson.length()) {
                    val item = actionItemsJson.optString(i).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }

        return DocumentInsightSummary(
            headline = headline,
            keyPoints = keyPoints,
            actionItems = actionItems
        )
    }

    suspend fun answerDocumentQuestion(
        translatedText: String,
        question: String,
        targetLanguage: String,
        onTokensUsed: (Int) -> Unit = {}
    ): String {
        currentCoroutineContext().ensureActive()

        val prompt = content {
            text(
                """
                Answer the user's question based strictly on the provided document content.
                Write the answer clearly and concisely in $targetLanguage.
                If the answer is not in the document, state that clearly.

                DOCUMENT:
                ${translatedText.take(18_000)}

                QUESTION:
                $question
                """.trimIndent()
            )
        }

        val answer = runWithFallback(primaryTextModel, fallbackTextModel) { model ->
            streamText(model, prompt, onTokensUsed)
        }
        if (answer.isBlank()) {
            throw IllegalStateException("Gemini AI tidak mengembalikan jawaban.")
        }
        return answer
    }

    companion object {
        fun isQuotaExhaustedError(throwable: Throwable): Boolean {
            var current: Throwable? = throwable
            var depth = 0
            while (current != null && depth < 10) {
                if (current is QuotaExceededException) return true
                val msg = current.message.orEmpty().lowercase(Locale.ROOT)
                if (
                    msg.contains("429") ||
                    msg.contains("resource_exhausted") ||
                    msg.contains("resource exhausted") ||
                    msg.contains("quota") ||
                    msg.contains("rate limit") ||
                    msg.contains("too many requests")
                ) {
                    return true
                }
                current = current.cause
                depth++
            }
            return false
        }

        fun isNetworkOfflineError(throwable: Throwable): Boolean {
            var current: Throwable? = throwable
            var depth = 0
            while (current != null && depth < 10) {
                if (
                    current is UnknownHostException ||
                    current is ConnectException ||
                    current is NoRouteToHostException ||
                    current is SocketException
                ) {
                    return true
                }
                val msg = current.message.orEmpty().lowercase(Locale.ROOT)
                if (
                    msg.contains("unable to resolve host") ||
                    msg.contains("network is unreachable") ||
                    msg.contains("no address associated with hostname") ||
                    msg.contains("failed to connect") ||
                    msg.contains("connection reset") ||
                    msg.contains("software caused connection abort") ||
                    msg.contains("offline") ||
                    (current is IOException && msg.contains("network"))
                ) {
                    return true
                }
                current = current.cause
                depth++
            }
            return false
        }
    }
}
