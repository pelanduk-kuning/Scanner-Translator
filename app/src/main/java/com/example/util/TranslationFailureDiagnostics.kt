package com.example.util

import com.example.ai.GeminiPdfTranslatorRepository
import kotlinx.coroutines.TimeoutCancellationException
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class TranslationFailureCategory(
    val errorCode: String,
    val defaultTitle: String
) {
    NETWORK_OFFLINE(
        errorCode = "ERR-NET-OFFLINE",
        defaultTitle = "Koneksi Internet Terputus"
    ),
    OFFLINE_MODEL_MISSING(
        errorCode = "ERR-MT-MODEL",
        defaultTitle = "Paket Bahasa Offline Belum Siap"
    ),
    QUOTA_EXHAUSTED(
        errorCode = "ERR-AI-QUOTA",
        defaultTitle = "Kuota Terjemahan Harian Habis"
    ),
    TIMEOUT(
        errorCode = "ERR-TIMEOUT",
        defaultTitle = "Waktu Proses Terjemahan Habis"
    ),
    AUTHENTICATION_REQUIRED(
        errorCode = "ERR-AI-AUTH",
        defaultTitle = "Verifikasi Akun / Layanan Ditolak"
    ),
    UNSUPPORTED_LANGUAGE(
        errorCode = "ERR-LANG",
        defaultTitle = "Bahasa Tidak Didukung"
    ),
    EMPTY_OR_UNREADABLE_CONTENT(
        errorCode = "ERR-EMPTY",
        defaultTitle = "Konten Tidak Terdeteksi"
    ),
    DOCUMENT_RENDER_OR_PDF_ERROR(
        errorCode = "ERR-PDF",
        defaultTitle = "Gagal Memproses Berkas Dokumen"
    ),
    AI_SERVICE_UNAVAILABLE(
        errorCode = "ERR-AI-503",
        defaultTitle = "Layanan AI Sedang Sibuk"
    ),
    UNKNOWN(
        errorCode = "ERR-UNKNOWN",
        defaultTitle = "Terjemahan Gagal Diproses"
    )
}

data class TranslationFailureInfo(
    val id: String = UUID.randomUUID().toString(),
    val category: TranslationFailureCategory,
    val errorCode: String = category.errorCode,
    val title: String = category.defaultTitle,
    val causeSummary: String,
    val actionableHint: String,
    val stageLabel: String,
    val documentName: String? = null,
    val failedPageNumber: Int? = null,
    val totalPages: Int? = null,
    val engineAttempted: String? = null,
    val technicalDetail: String? = null,
    val occurredAtMillis: Long = System.currentTimeMillis()
) {
    fun formattedTime(): String {
        return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(occurredAtMillis))
    }

    fun buildLocationLabel(): String {
        val parts = buildList {
            if (failedPageNumber != null && totalPages != null && totalPages > 0) {
                add("Halaman $failedPageNumber/$totalPages")
            } else if (failedPageNumber != null) {
                add("Halaman $failedPageNumber")
            }
            if (stageLabel.isNotBlank()) {
                add(stageLabel)
            }
            if (!engineAttempted.isNullOrBlank()) {
                add(engineAttempted)
            }
        }
        return parts.joinToString(" • ")
    }
}

/**
 * Classifies translation exceptions into accurate, human-readable Indonesian diagnostics
 * with exact error codes, stage context, and actionable remediation steps.
 */
object TranslationFailureDiagnostics {

    fun diagnose(
        throwable: Throwable,
        stageLabel: String,
        isDeviceOnline: Boolean,
        documentName: String? = null,
        failedPageNumber: Int? = null,
        totalPages: Int? = null,
        engineAttempted: String? = null
    ): TranslationFailureInfo {
        val chain = collectCauseChain(throwable)
        val combinedMessage = chain
            .mapNotNull { it.message?.trim()?.takeIf { msg -> msg.isNotEmpty() } }
            .joinToString(" | ")
        val lower = combinedMessage.lowercase(Locale.ROOT)
        val sanitizedDetail = sanitizeTechnicalDetail(
            raw = throwable.localizedMessage?.takeIf { it.isNotBlank() }
                ?: combinedMessage.takeIf { it.isNotBlank() }
                ?: throwable::class.java.simpleName
        )

        val pagePrefix = if (failedPageNumber != null) "pada halaman $failedPageNumber " else ""

        val (category, title, cause, hint) = when {
            isOfflineModelMissing(lower) -> Quad(
                TranslationFailureCategory.OFFLINE_MODEL_MISSING,
                "Paket Bahasa Offline Belum Terunduh",
                "Terjemahan ${pagePrefix}gagal karena paket kamus Google MT offline untuk pasangan bahasa ini belum tersedia di perangkat.",
                "Hubungkan perangkat ke internet sekali saja agar kamus offline otomatis terunduh, lalu ulangi terjemahan."
            )

            isTimeoutError(chain, lower) -> Quad(
                TranslationFailureCategory.TIMEOUT,
                "Waktu Tunggu Terjemahan Habis",
                "Server atau pemroses terjemahan ${pagePrefix}tidak merespons dalam batas waktu yang ditentukan.",
                "Periksa kestabilan koneksi internet Anda atau coba terjemahkan rentang halaman yang lebih sedikit."
            )

            GeminiPdfTranslatorRepository.isQuotaExhaustedError(throwable) ||
                lower.contains("kuota token ai") ||
                lower.contains("kuota gemini") -> Quad(
                TranslationFailureCategory.QUOTA_EXHAUSTED,
                "Kuota Terjemahan Harian Habis",
                "Batas kuota harian layanan terjemahan ${pagePrefix}telah tercapai dan mesin cadangan tidak dapat menyelesaikan permintaan.",
                "Kuota diperbarui otomatis pukul 00:00, atau ganti akun Google Mail di menu Profil untuk kuota terpisah."
            )

            !isDeviceOnline || GeminiPdfTranslatorRepository.isNetworkOfflineError(throwable) -> Quad(
                TranslationFailureCategory.NETWORK_OFFLINE,
                "Koneksi Internet Terputus",
                "Terjemahan ${pagePrefix}terhenti karena perangkat sedang offline atau koneksi ke server terputus.",
                "Aktifkan Wi-Fi atau data seluler, atau pastikan paket bahasa offline Google MT sudah terunduh sebelumnya."
            )

            isAuthenticationError(lower) -> Quad(
                TranslationFailureCategory.AUTHENTICATION_REQUIRED,
                "Verifikasi Akses AI Gagal",
                "Permintaan terjemahan ${pagePrefix}ditolak oleh verifikasi sesi akun Google atau keamanan aplikasi.",
                "Buka menu Profil di kanan atas, lalu ganti akun atau masuk ulang dengan akun Google Mail Anda."
            )

            isUnsupportedLanguageError(lower) -> Quad(
                TranslationFailureCategory.UNSUPPORTED_LANGUAGE,
                "Pasangan Bahasa Belum Didukung",
                "Bahasa sumber atau bahasa tujuan yang dipilih belum didukung pada mode penerjemahan saat ini.",
                "Pilih pasangan bahasa lain atau hubungkan ke internet agar layanan terjemahan dapat memproses aksara tersebut."
            )

            isEmptyOrUnreadableError(lower) -> Quad(
                TranslationFailureCategory.EMPTY_OR_UNREADABLE_CONTENT,
                "Teks atau Suara Tidak Terdeteksi",
                "Tidak ditemukan teks atau ucapan yang cukup jelas untuk diterjemahkan ${pagePrefix.trim()}.".replace(" .", "."),
                "Pastikan foto/PDF fokus dan terang, atau rekam ulang suara sedikit lebih jelas dan dekat ke mikrofon."
            )

            isDocumentOrPdfError(chain, lower) -> Quad(
                TranslationFailureCategory.DOCUMENT_RENDER_OR_PDF_ERROR,
                "Gagal Memproses Dokumen PDF",
                "Berkas PDF atau gambar halaman ${pagePrefix}tidak dapat dirender, rusak, atau terkunci sandi.",
                "Coba pilih ulang berkas PDF yang tidak diproteksi sandi atau pindai ulang dokumen melalui kamera."
            )

            isServiceUnavailableError(lower) -> Quad(
                TranslationFailureCategory.AI_SERVICE_UNAVAILABLE,
                "Layanan Terjemahan Sedang Sibuk",
                "Server terjemahan mengalami lonjakan trafik atau gangguan sementara saat memproses ${pagePrefix.ifBlank { "permintaan Anda" }.trim()}.",
                "Tunggu beberapa detik lalu ketuk 'Coba Lagi'."
            )

            else -> Quad(
                TranslationFailureCategory.UNKNOWN,
                "Gagal Melakukan Penerjemahan",
                "Terjadi kendala tak terduga saat memproses terjemahan ${pagePrefix.ifBlank { "dokumen" }.trim()}.",
                "Ketuk 'Coba Lagi' atau buka Detail Teknis untuk melihat penyebab rincinya."
            )
        }

        return TranslationFailureInfo(
            category = category,
            errorCode = category.errorCode,
            title = title,
            causeSummary = cause,
            actionableHint = hint,
            stageLabel = stageLabel,
            documentName = documentName?.takeIf { it.isNotBlank() },
            failedPageNumber = failedPageNumber,
            totalPages = totalPages,
            engineAttempted = engineAttempted?.takeIf { it.isNotBlank() },
            technicalDetail = sanitizedDetail
        )
    }

    private fun collectCauseChain(throwable: Throwable): List<Throwable> {
        val result = mutableListOf<Throwable>()
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < 10) {
            result.add(current)
            current = current.cause
            depth++
        }
        return result
    }

    private fun isOfflineModelMissing(lower: String): Boolean {
        return lower.contains("paket bahasa") ||
            lower.contains("belum terunduh") ||
            (lower.contains("model") && (lower.contains("not downloaded") || lower.contains("download") && lower.contains("offline")))
    }

    private fun isTimeoutError(chain: List<Throwable>, lower: String): Boolean {
        if (chain.any { it is TimeoutCancellationException || it is SocketTimeoutException }) return true
        return lower.contains("timeout") ||
            lower.contains("timed out") ||
            lower.contains("batas waktu") ||
            lower.contains("deadline_exceeded") ||
            lower.contains("deadline exceeded")
    }

    private fun isAuthenticationError(lower: String): Boolean {
        return lower.contains("unauthenticated") ||
            lower.contains("permission_denied") ||
            lower.contains("permission denied") ||
            lower.contains("app check") ||
            lower.contains("401") ||
            lower.contains("403") ||
            lower.contains("api key") ||
            lower.contains("unauthorized")
    }

    private fun isUnsupportedLanguageError(lower: String): Boolean {
        return lower.contains("belum didukung") ||
            lower.contains("unsupported language") ||
            lower.contains("language not supported")
    }

    private fun isEmptyOrUnreadableError(lower: String): Boolean {
        return lower.contains("respons kosong") ||
            lower.contains("tidak mengembalikan hasil") ||
            lower.contains("suara tidak terdeteksi") ||
            lower.contains("teks transkripsi masih kosong") ||
            lower.contains("rekaman audio kosong") ||
            lower.contains("tidak memiliki teks") ||
            lower.contains("empty response")
    }

    private fun isDocumentOrPdfError(chain: List<Throwable>, lower: String): Boolean {
        if (chain.any { it is FileNotFoundException || it is OutOfMemoryError }) return true
        val hasIoWithPdfContext = chain.any { it is IOException } &&
            (lower.contains("pdf") || lower.contains("bitmap") || lower.contains("halaman") || lower.contains("file"))
        return hasIoWithPdfContext ||
            lower.contains("pdf tidak memiliki halaman") ||
            lower.contains("corrupt") ||
            lower.contains("password") ||
            lower.contains("out of memory") ||
            lower.contains("gagal merender") ||
            lower.contains("gagal membuka")
    }

    private fun isServiceUnavailableError(lower: String): Boolean {
        return lower.contains("503") ||
            lower.contains("500") ||
            lower.contains("502") ||
            lower.contains("504") ||
            lower.contains("unavailable") ||
            lower.contains("overloaded") ||
            lower.contains("internal error") ||
            lower.contains("service unavailable")
    }

    private fun sanitizeTechnicalDetail(raw: String): String {
        val redacted = raw
            .replace(Regex("AIza[0-9A-Za-z\\-_]{20,}"), "[REDACTED_KEY]")
            .replace(Regex("Bearer\\s+[A-Za-z0-9\\-._~+/]+=*", RegexOption.IGNORE_CASE), "Bearer [REDACTED]")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (redacted.length > 220) "${redacted.take(217)}..." else redacted
    }

    private data class Quad<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D
    )
}
