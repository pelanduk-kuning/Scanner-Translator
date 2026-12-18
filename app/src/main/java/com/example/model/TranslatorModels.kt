package com.example.model

import android.graphics.Bitmap
import com.example.util.TranslationFailureInfo
import java.io.File

data class LanguageOption(
    val code: String,
    val label: String
)

val SOURCE_LANGUAGES = listOf(
    LanguageOption("Auto-Detect", "Deteksi Otomatis"),
    LanguageOption("English", "Inggris (English)"),
    LanguageOption("Indonesian", "Indonesia"),
    LanguageOption("Japanese", "Jepang (日本語)"),
    LanguageOption("Korean", "Korea (한국어)"),
    LanguageOption("Mandarin Chinese", "Mandarin (中文)"),
    LanguageOption("German", "Jerman (Deutsch)"),
    LanguageOption("French", "Prancis (Français)"),
    LanguageOption("Arabic", "Arab (العربية)"),
    LanguageOption("Spanish", "Spanyol (Español)")
)

val TARGET_LANGUAGES = listOf(
    LanguageOption("Indonesian", "Bahasa Indonesia"),
    LanguageOption("English", "Inggris (English)"),
    LanguageOption("Japanese", "Jepang (日本語)"),
    LanguageOption("Korean", "Korea (한국어)"),
    LanguageOption("Mandarin Chinese", "Mandarin (中文)"),
    LanguageOption("Spanish", "Spanyol (Español)"),
    LanguageOption("German", "Jerman (Deutsch)"),
    LanguageOption("French", "Prancis (Français)"),
    LanguageOption("Arabic", "Arab (العربية)")
)

enum class ScanFilterType(val label: String, val subtitle: String) {
    MAGIC("Dokumen Tajam", "Magic Scan"),
    GRAYSCALE("Abu-abu", "Grayscale"),
    ORIGINAL("Warna Asli", "Original")
}

enum class PreviewMode(val label: String) {
    TRANSLATED("Terjemahan"),
    ORIGINAL("Asli")
}

enum class StudioDestination(val label: String) {
    SETUP("Studio"),
    VOICE("Suara"),
    PREVIEW("Pratinjau"),
    HISTORY("Riwayat")
}

enum class VoiceStudioMode(val label: String, val subtitle: String) {
    SPEECH_TO_SPEECH("Suara ↔ Suara", "Terjemah 2-arah"),
    SPEECH_TO_TEXT("Suara → Teks", "Transkripsi"),
    TEXT_TO_SPEECH("Teks → Suara", "Baca & ekspor")
}

enum class VoiceSpeakerSide {
    SPEAKER_A,
    SPEAKER_B,
    STT_MIC
}

data class VoiceSpeechResult(
    val detectedLanguage: String,
    val transcript: String,
    val translatedText: String
)

data class VoiceTurnItem(
    val id: String,
    val speakerSide: VoiceSpeakerSide,
    val sourceLanguage: String,
    val targetLanguage: String,
    val detectedLanguage: String,
    val transcript: String,
    val translatedText: String,
    val timestampLabel: String
)

enum class AppThemeMode(val label: String) {
    SYSTEM("Otomatis"),
    LIGHT("Terang"),
    DARK("Gelap")
}

enum class TranslationTone(
    val label: String,
    val subtitle: String,
    val promptDirective: String
) {
    NATURAL(
        label = "Alami",
        subtitle = "Bahasa luwes & mudah dipahami",
        promptDirective = "STYLE/TONE: Use clear, natural, fluent everyday phrasing suitable for articles, books, and general documents."
    ),
    FORMAL(
        label = "Resmi",
        subtitle = "Kontrak, surat dinas & bisnis",
        promptDirective = "STYLE/TONE: Use strictly formal, polite, official business/legal register appropriate for contracts, official letters, and corporate reports."
    ),
    TECHNICAL(
        label = "Teknis",
        subtitle = "Jurnal, medis & panduan teknis",
        promptDirective = "STYLE/TONE: Use precise academic, scientific, or engineering terminology, preserving exact technical definitions, units, and formal accuracy."
    )
}

enum class TranslationEngineMode(
    val label: String,
    val shortBadge: String,
    val subtitle: String
) {
    SMART_HYBRID(
        label = "Otomatis",
        shortBadge = "Gemini → MT",
        subtitle = "Pakai kuota Gemini AI dulu, otomatis ke Google MT jika habis"
    ),
    GOOGLE_MT(
        label = "Google MT",
        shortBadge = "0 Token AI",
        subtitle = "Terjemahan cepat di perangkat, tanpa kuota token"
    ),
    GEMINI_AI(
        label = "Gemini AI",
        shortBadge = "Presisi AI",
        subtitle = "Analisis tata letak, tabel & aksara kompleks"
    )
}

data class DocumentInsightSummary(
    val headline: String,
    val keyPoints: List<String>,
    val actionItems: List<String>
)

data class DocumentQaEntry(
    val id: String,
    val question: String,
    val answer: String
)

enum class LogLevel {
    INFO,
    ACCENT,
    SUCCESS,
    ERROR
}

data class ProcessLogEntry(
    val id: String,
    val message: String,
    val level: LogLevel
)

enum class TextFontStyle {
    SANS,
    SERIF,
    MONO
}

enum class TextAlignStyle {
    LEFT,
    CENTER,
    RIGHT
}

data class TranslatedTextBlock(
    val originalText: String,
    val translatedText: String,
    val yMin: Float,
    val xMin: Float,
    val yMax: Float,
    val xMax: Float,
    val fontStyle: TextFontStyle,
    val isBold: Boolean,
    val isItalic: Boolean,
    val alignment: TextAlignStyle
)

data class PageTranslationResult(
    val pageIndex: Int,
    val blocks: List<TranslatedTextBlock>,
    val preservedNouns: List<String>,
    val payloadBytes: Int = 0,
    val usedTextExtraction: Boolean = false
)

data class ScannedPageItem(
    val id: String,
    val rawBitmap: Bitmap,
    val processedBitmap: Bitmap,
    val rotationDegrees: Int,
    val filter: ScanFilterType
)

data class LoadedPdfDocument(
    val fileName: String,
    val fileSizeBytes: Long,
    val pageCount: Int,
    val file: File
)

data class CompletedTranslationPayload(
    val id: String,
    val fileName: String,
    val sourceLanguage: String,
    val targetLanguage: String,
    val pageCount: Int,
    val translatedPageRange: String,
    val translatedText: String,
    val preservedNouns: List<String>
)

sealed interface TranslationStatus {
    data object Idle : TranslationStatus
    data object LoadingDocument : TranslationStatus
    data class Translating(
        val currentPage: Int,
        val totalPages: Int,
        val progressFraction: Float,
        val statusMessage: String
    ) : TranslationStatus
    data class Completed(
        val exportedPdfFile: File?
    ) : TranslationStatus
    data class Error(
        val message: String,
        val failureInfo: TranslationFailureInfo? = null
    ) : TranslationStatus
}
