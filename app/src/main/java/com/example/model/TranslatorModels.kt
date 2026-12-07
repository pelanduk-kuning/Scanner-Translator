package com.example.model

import android.graphics.Bitmap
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
    LanguageOption("French", "Prancis (Français)")
)

enum class ScanFilterType(val label: String, val subtitle: String) {
    MAGIC("Dokumen Tajam", "Magic Scan"),
    GRAYSCALE("Abu-abu", "Grayscale"),
    ORIGINAL("Warna Asli", "Original")
}

enum class PreviewMode(val label: String) {
    SPLIT("Bandingkan"),
    TRANSLATED("Terjemahan"),
    ORIGINAL("Asli")
}

enum class StudioDestination(val label: String) {
    SETUP("Studio"),
    PREVIEW("Pratinjau")
}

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
    val preservedNouns: List<String>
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
    data class Error(val message: String) : TranslationStatus
}
