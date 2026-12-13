package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GeminiPdfTranslatorRepository
import com.example.data.UserAccountRepository
import com.example.model.LoadedPdfDocument
import com.example.model.LogLevel
import com.example.model.PreviewMode
import com.example.model.ProcessLogEntry
import com.example.model.SOURCE_LANGUAGES
import com.example.model.ScanFilterType
import com.example.model.ScannedPageItem
import com.example.model.StudioDestination
import com.example.model.TARGET_LANGUAGES
import com.example.model.TranslationStatus
import com.example.pdf.PdfEngine
import com.example.scanner.ImageEnhancer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private const val TAG = "TranslatorViewModel"
private const val MAX_FILE_BYTES = 225L * 1024L * 1024L

data class TranslatorUiState(
    val loadedDocument: LoadedPdfDocument? = null,
    val currentPageIndex: Int = 0,
    val originalPageBitmap: Bitmap? = null,
    val translatedPageBitmap: Bitmap? = null,
    val translatedPageCount: Int = 0,
    val preservedNouns: List<String> = emptyList(),
    val sourceLanguage: String = SOURCE_LANGUAGES.first().code,
    val targetLanguage: String = TARGET_LANGUAGES.first().code,
    val glossaryText: String = "",
    val preserveNouns: Boolean = true,
    val preserveLayout: Boolean = true,
    val preserveTypography: Boolean = true,
    val previewMode: PreviewMode = PreviewMode.SPLIT,
    val activeDestination: StudioDestination = StudioDestination.SETUP,
    val zoomScale: Float = 1.0f,
    val translationStatus: TranslationStatus = TranslationStatus.Idle,
    val logs: List<ProcessLogEntry> = emptyList(),
    val exportedPdfFile: File? = null,
    // Kuota token gratis
    val remainingTokens: Int = UserAccountRepository.INITIAL_FREE_TOKENS,
    // Scanner state
    val isScannerOpen: Boolean = false,
    val scannerPages: List<ScannedPageItem> = emptyList(),
    val selectedScanIndex: Int = -1,
    val activeScanFilter: ScanFilterType = ScanFilterType.ORIGINAL,
    val isProcessingScanCapture: Boolean = false,
    val isCompilingScanPdf: Boolean = false,
    // Transient snackbar message
    val userMessage: String? = null
)

class TranslatorViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = GeminiPdfTranslatorRepository()
    private val userAccountRepository = UserAccountRepository(application.applicationContext)
    private val appContext = application.applicationContext

    private val _uiState = MutableStateFlow(TranslatorUiState())
    val uiState: StateFlow<TranslatorUiState> = _uiState.asStateFlow()

    private val originalBitmapCache = mutableMapOf<Int, Bitmap>()
    private val translatedBitmapCache = mutableMapOf<Int, Bitmap>()

    private var activeTranslationJob: Job? = null
    private var activeLoadJob: Job? = null
    private var activePageJob: Job? = null

    init {
        syncUserQuota()
    }

    /**
     * Sinkronisasi & reset kuota harian otomatis saat ViewModel dimuat atau setelah login.
     */
    fun syncUserQuota() {
        viewModelScope.launch {
            userAccountRepository.checkAndResetDailyQuota().onSuccess { balance ->
                _uiState.update { it.copy(remainingTokens = balance) }
            }
        }
    }

    /**
     * Pembungkus pengecekan saldo kuota sebelum memproses foto scanner atau halaman PDF.
     */
    private suspend fun verifyQuotaBeforeProcessing(requiredTokens: Int): Boolean {
        val cost = requiredTokens.coerceAtLeast(1)
        val latestBalance = userAccountRepository.checkAndResetDailyQuota()
            .getOrDefault(_uiState.value.remainingTokens)

        _uiState.update { it.copy(remainingTokens = latestBalance) }

        if (latestBalance < cost) {
            val msg = "Kuota token gratis tidak mencukupi (Sisa: $latestBalance, Dibutuhkan: $cost). Silakan coba lagi besok."
            _uiState.update { it.copy(userMessage = msg) }
            return false
        }
        return true
    }

    fun consumeUserMessage() {
        _uiState.update { it.copy(userMessage = null) }
    }

    fun showTransientMessage(message: String) {
        _uiState.update { it.copy(userMessage = message) }
    }

    fun setDestination(destination: StudioDestination) {
        _uiState.update { it.copy(activeDestination = destination) }
    }

    fun setPreviewMode(mode: PreviewMode) {
        _uiState.update { it.copy(previewMode = mode) }
    }

    fun updateSourceLanguage(code: String) {
        _uiState.update { it.copy(sourceLanguage = code) }
    }

    fun updateTargetLanguage(code: String) {
        _uiState.update { it.copy(targetLanguage = code) }
    }

    fun updateGlossaryText(text: String) {
        _uiState.update { it.copy(glossaryText = text) }
    }

    fun setPreserveNouns(enabled: Boolean) {
        _uiState.update { it.copy(preserveNouns = enabled) }
    }

    fun setPreserveLayout(enabled: Boolean) {
        _uiState.update { it.copy(preserveLayout = enabled) }
    }

    fun setPreserveTypography(enabled: Boolean) {
        _uiState.update { it.copy(preserveTypography = enabled) }
    }

    fun zoomIn() {
        _uiState.update { it.copy(zoomScale = (it.zoomScale + 0.25f).coerceAtMost(2.5f)) }
    }

    fun zoomOut() {
        _uiState.update { it.copy(zoomScale = (it.zoomScale - 0.25f).coerceAtLeast(0.75f)) }
    }

    fun resetZoom() {
        _uiState.update { it.copy(zoomScale = 1.0f) }
    }

    fun loadPdfFromUri(uri: Uri) {
        activeLoadJob?.cancel()
        activeLoadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    translationStatus = TranslationStatus.LoadingDocument,
                    userMessage = null
                )
            }
            try {
                val (fileName, fileSize) = queryFileMetadata(uri)
                if (fileSize > MAX_FILE_BYTES) {
                    _uiState.update {
                        it.copy(
                            translationStatus = TranslationStatus.Idle,
                            userMessage = "Ukuran file melebihi batas maksimal 225 MB."
                        )
                    }
                    return@launch
                }

                val cachedFile = PdfEngine.copyPdfUriToCache(appContext, uri, fileName)
                if (cachedFile.length() > MAX_FILE_BYTES) {
                    cachedFile.delete()
                    _uiState.update {
                        it.copy(
                            translationStatus = TranslationStatus.Idle,
                            userMessage = "Ukuran file melebihi batas maksimal 225 MB."
                        )
                    }
                    return@launch
                }
                loadLocalPdfFile(cachedFile, fileName)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load PDF from Uri", e)
                _uiState.update {
                    it.copy(
                        translationStatus = TranslationStatus.Error(
                            e.localizedMessage ?: "Gagal membuka file PDF."
                        ),
                        userMessage = "Gagal membuka PDF: ${e.localizedMessage ?: "Format tidak valid"}"
                    )
                }
            }
        }
    }

    fun loadSamplePdf() {
        activeLoadJob?.cancel()
        activeLoadJob = viewModelScope.launch {
            _uiState.update { it.copy(translationStatus = TranslationStatus.LoadingDocument) }
            try {
                val sampleFile = PdfEngine.createSamplePdf(appContext)
                loadLocalPdfFile(sampleFile, sampleFile.name)
                _uiState.update {
                    it.copy(userMessage = "Contoh PDF berhasil dimuat. Tekan Terjemahkan Dokumen Sekarang.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to generate sample PDF", e)
                _uiState.update {
                    it.copy(
                        translationStatus = TranslationStatus.Error("Gagal membuat contoh PDF.")
                    )
                }
            }
        }
    }

    private suspend fun loadLocalPdfFile(file: File, displayName: String) {
        clearPageCaches()
        val pageCount = PdfEngine.getPageCount(file)
        if (pageCount <= 0) {
            throw IllegalStateException("File PDF tidak memiliki halaman yang dapat dibaca.")
        }

        val firstPage = PdfEngine.renderPageBitmap(file, 0)
        originalBitmapCache[0] = firstPage

        val doc = LoadedPdfDocument(
            fileName = displayName,
            fileSizeBytes = file.length(),
            pageCount = pageCount,
            file = file
        )

        _uiState.update {
            it.copy(
                loadedDocument = doc,
                currentPageIndex = 0,
                originalPageBitmap = firstPage,
                translatedPageBitmap = null,
                translatedPageCount = 0,
                preservedNouns = emptyList(),
                exportedPdfFile = null,
                logs = listOf(
                    ProcessLogEntry(
                        id = UUID.randomUUID().toString(),
                        message = "Dokumen dimuat: $displayName ($pageCount halaman).",
                        level = LogLevel.INFO
                    )
                ),
                translationStatus = TranslationStatus.Idle
            )
        }
    }

    fun removeDocument() {
        activeTranslationJob?.cancel()
        activeLoadJob?.cancel()
        activePageJob?.cancel()
        clearPageCaches()
        _uiState.update {
            it.copy(
                loadedDocument = null,
                currentPageIndex = 0,
                originalPageBitmap = null,
                translatedPageBitmap = null,
                translatedPageCount = 0,
                preservedNouns = emptyList(),
                exportedPdfFile = null,
                logs = emptyList(),
                translationStatus = TranslationStatus.Idle,
                activeDestination = StudioDestination.SETUP
            )
        }
    }

    fun goToPage(index: Int) {
        val doc = _uiState.value.loadedDocument ?: return
        val safeIdx = index.coerceIn(0, doc.pageCount - 1)
        if (safeIdx == _uiState.value.currentPageIndex && _uiState.value.originalPageBitmap != null) return

        activePageJob?.cancel()
        activePageJob = viewModelScope.launch {
            try {
                val origBmp = originalBitmapCache[safeIdx] ?: PdfEngine.renderPageBitmap(doc.file, safeIdx).also {
                    if (_uiState.value.loadedDocument?.file == doc.file) {
                        originalBitmapCache[safeIdx] = it
                    }
                }
                if (_uiState.value.loadedDocument?.file != doc.file) return@launch
                val transBmp = translatedBitmapCache[safeIdx]
                _uiState.update {
                    it.copy(
                        currentPageIndex = safeIdx,
                        originalPageBitmap = origBmp,
                        translatedPageBitmap = transBmp
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to render page $safeIdx", e)
                _uiState.update {
                    it.copy(userMessage = "Gagal merender halaman ${safeIdx + 1}.")
                }
            }
        }
    }

    fun translateDocument() {
        val snapshot = _uiState.value
        val doc = snapshot.loadedDocument ?: return
        if (snapshot.translationStatus is TranslationStatus.Translating) return

        activeTranslationJob?.cancel()
        activeTranslationJob = viewModelScope.launch {
            // 1. Cek dan potong kuota token gratis terlebih dahulu sebelum memanggil repository penerjemah
            val tokenCost = doc.pageCount.coerceAtLeast(1)
            val quotaResult = userAccountRepository.consumeTokens(cost = tokenCost)
            if (quotaResult.isFailure) {
                val quotaMsg = quotaResult.exceptionOrNull()?.message
                    ?: "Kuota token gratis Anda habis. Kuota akan terisi ulang besok."
                appendLog("Kuota tidak mencukupi: $quotaMsg", LogLevel.ERROR)
                _uiState.update {
                    it.copy(
                        translationStatus = TranslationStatus.Error(quotaMsg),
                        userMessage = quotaMsg
                    )
                }
                return@launch
            }

            val updatedTokens = quotaResult.getOrDefault(snapshot.remainingTokens)
            translatedBitmapCache.clear()
            val accumulatedNouns = linkedSetOf<String>()

            _uiState.update {
                it.copy(
                    remainingTokens = updatedTokens,
                    translatedPageBitmap = null,
                    translatedPageCount = 0,
                    preservedNouns = emptyList(),
                    exportedPdfFile = null,
                    activeDestination = StudioDestination.PREVIEW,
                    logs = listOf(
                        ProcessLogEntry(
                            id = UUID.randomUUID().toString(),
                            message = "Memulai terjemahan presisi tata letak ke ${snapshot.targetLanguage} (-$tokenCost token, sisa: $updatedTokens)...",
                            level = LogLevel.ACCENT
                        )
                    ),
                    translationStatus = TranslationStatus.Translating(
                        currentPage = 1,
                        totalPages = doc.pageCount,
                        progressFraction = 0.05f,
                        statusMessage = "Menyiapkan halaman 1 dari ${doc.pageCount}..."
                    )
                )
            }

            try {
                for (pageIdx in 0 until doc.pageCount) {
                    val pageNum = pageIdx + 1
                    appendLog("Halaman $pageNum/${doc.pageCount}: Merender kanvas & menganalisis layout...", LogLevel.INFO)

                    _uiState.update {
                        it.copy(
                            translationStatus = TranslationStatus.Translating(
                                currentPage = pageNum,
                                totalPages = doc.pageCount,
                                progressFraction = (pageIdx.toFloat() / doc.pageCount.toFloat()).coerceAtLeast(0.08f),
                                statusMessage = "Menganalisis & menerjemahkan halaman $pageNum..."
                            )
                        )
                    }

                    val origBitmap = originalBitmapCache[pageIdx]
                        ?: PdfEngine.renderPageBitmap(doc.file, pageIdx).also { originalBitmapCache[pageIdx] = it }

                    val pageResult = repository.translatePage(
                        pageIndex = pageIdx,
                        pageBitmap = origBitmap,
                        sourceLang = snapshot.sourceLanguage,
                        targetLang = snapshot.targetLanguage,
                        customGlossary = snapshot.glossaryText,
                        preserveNouns = snapshot.preserveNouns,
                        preserveLayout = snapshot.preserveLayout,
                        preserveTypography = snapshot.preserveTypography
                    )

                    pageResult.preservedNouns.forEach { accumulatedNouns.add(it) }
                    appendLog(
                        "Halaman $pageNum: ${pageResult.blocks.size} blok teks diterjemahkan; ${pageResult.preservedNouns.size} kata benda dipertahankan.",
                        LogLevel.ACCENT
                    )

                    val reconstructed = PdfEngine.reconstructTranslatedPage(
                        originalBitmap = origBitmap,
                        blocks = pageResult.blocks,
                        preserveLayout = snapshot.preserveLayout,
                        preserveTypography = snapshot.preserveTypography
                    )
                    translatedBitmapCache[pageIdx] = reconstructed

                    _uiState.update { state ->
                        state.copy(
                            translatedPageCount = translatedBitmapCache.size,
                            preservedNouns = accumulatedNouns.toList(),
                            originalPageBitmap = if (state.currentPageIndex == pageIdx) origBitmap else state.originalPageBitmap,
                            translatedPageBitmap = if (state.currentPageIndex == pageIdx) reconstructed else state.translatedPageBitmap,
                            translationStatus = TranslationStatus.Translating(
                                currentPage = pageNum,
                                totalPages = doc.pageCount,
                                progressFraction = pageNum.toFloat() / doc.pageCount.toFloat(),
                                statusMessage = "Halaman $pageNum selesai direkonstruksi"
                            )
                        )
                    }
                }

                appendLog("Menyusun dokumen akhir ke format PDF...", LogLevel.INFO)
                val translatedSnapshot = translatedBitmapCache.toMap()
                val exportedFile = PdfEngine.exportTranslatedPdf(
                    context = appContext,
                    originalPdfFile = doc.file,
                    pageCount = doc.pageCount,
                    translatedPages = translatedSnapshot,
                    baseFileName = doc.fileName,
                    targetLanguageCode = snapshot.targetLanguage
                )

                appendLog("Selesai! Dokumen PDF hasil terjemahan siap diunduh.", LogLevel.SUCCESS)

                _uiState.update { state ->
                    state.copy(
                        exportedPdfFile = exportedFile,
                        translatedPageBitmap = translatedBitmapCache[state.currentPageIndex],
                        translationStatus = TranslationStatus.Completed(exportedFile),
                        userMessage = "Terjemahan selesai (${doc.pageCount} halaman). Sisa kuota: ${state.remainingTokens} token."
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Translation timed out", e)
                appendLog("Waktu tunggu Gemini AI habis. Silakan coba lagi.", LogLevel.ERROR)
                _uiState.update {
                    it.copy(
                        translationStatus = TranslationStatus.Error(
                            "Waktu proses habis. Periksa koneksi internet dan coba lagi."
                        )
                    )
                }
            } catch (e: CancellationException) {
                appendLog("Proses terjemahan dibatalkan oleh pengguna.", LogLevel.ERROR)
                _uiState.update {
                    it.copy(
                        translationStatus = TranslationStatus.Idle,
                        userMessage = "Proses terjemahan dibatalkan."
                    )
                }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Translation failed", e)
                val errMsg = e.localizedMessage ?: "Gagal menerjemahkan dokumen dengan Gemini AI."
                appendLog("Error: $errMsg", LogLevel.ERROR)
                _uiState.update {
                    it.copy(translationStatus = TranslationStatus.Error(errMsg))
                }
            }
        }
    }

    fun cancelTranslation() {
        activeTranslationJob?.cancel()
    }

    fun copyExportedPdfToUri(destinationUri: Uri) {
        val exported = _uiState.value.exportedPdfFile ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val outStream = appContext.contentResolver.openOutputStream(destinationUri)
                    ?: throw IllegalStateException("Tidak dapat menulis ke lokasi penyimpanan tujuan.")
                outStream.use { out ->
                    exported.inputStream().use { input -> input.copyTo(out) }
                }
                _uiState.update {
                    it.copy(userMessage = "PDF hasil terjemahan berhasil disimpan.")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save PDF to user URI", e)
                _uiState.update {
                    it.copy(userMessage = "Gagal menyimpan PDF: ${e.localizedMessage}")
                }
            }
        }
    }

    // ==========================================
    // Built-in Scanner Actions
    // ==========================================

    fun openScanner() {
        if (_uiState.value.translationStatus is TranslationStatus.Translating) {
            _uiState.update { it.copy(userMessage = "Tunggu proses terjemahan selesai atau batalkan terlebih dahulu.") }
            return
        }
        _uiState.update { it.copy(isScannerOpen = true) }
    }

    fun closeScanner() {
        _uiState.update { it.copy(isScannerOpen = false) }
    }

    fun captureAndAutoTranslate(rawBitmap: Bitmap) {
        viewModelScope.launch {
            // Cek kuota token sebelum memproses foto hasil kamera scanner
            if (!verifyQuotaBeforeProcessing(requiredTokens = 1)) {
                return@launch
            }

            _uiState.update {
                it.copy(
                    isProcessingScanCapture = true,
                    isCompilingScanPdf = true
                )
            }
            try {
                val defaultFilter = ScanFilterType.ORIGINAL
                val processed = withContext(Dispatchers.Default) {
                    ImageEnhancer.applyScanFilter(rawBitmap, 0, defaultFilter)
                }
                val newItem = ScannedPageItem(
                    id = UUID.randomUUID().toString(),
                    rawBitmap = rawBitmap,
                    processedBitmap = processed,
                    rotationDegrees = 0,
                    filter = defaultFilter
                )
                val compiledFile = PdfEngine.compileScannedImagesToPdf(appContext, listOf(processed))
                loadLocalPdfFile(compiledFile, compiledFile.name)
                _uiState.update { state ->
                    state.copy(
                        scannerPages = listOf(newItem),
                        selectedScanIndex = 0,
                        activeScanFilter = defaultFilter,
                        isProcessingScanCapture = false,
                        isCompilingScanPdf = false,
                        isScannerOpen = false
                    )
                }
                translateDocument()
            } catch (e: CancellationException) {
                _uiState.update {
                    it.copy(isProcessingScanCapture = false, isCompilingScanPdf = false)
                }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to auto-translate scanned photo", e)
                _uiState.update {
                    it.copy(
                        isProcessingScanCapture = false,
                        isCompilingScanPdf = false,
                        userMessage = "Gagal memproses hasil scan untuk diterjemahkan."
                    )
                }
            }
        }
    }

    fun importGalleryImagesAndAutoTranslate(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            // Cek kuota token sesuai jumlah foto galeri yang akan diterjemahkan
            if (!verifyQuotaBeforeProcessing(requiredTokens = uris.size)) {
                return@launch
            }

            _uiState.update {
                it.copy(
                    isProcessingScanCapture = true,
                    isCompilingScanPdf = true
                )
            }
            try {
                val defaultFilter = ScanFilterType.ORIGINAL
                val added = withContext(Dispatchers.IO) {
                    val result = mutableListOf<ScannedPageItem>()
                    for (uri in uris) {
                        try {
                            val raw = decodeSampledBitmapFromUri(uri, maxDimension = 2400) ?: continue
                            val processed = ImageEnhancer.applyScanFilter(raw, 0, defaultFilter)
                            result += ScannedPageItem(
                                id = UUID.randomUUID().toString(),
                                rawBitmap = raw,
                                processedBitmap = processed,
                                rotationDegrees = 0,
                                filter = defaultFilter
                            )
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to decode gallery image $uri", e)
                        }
                    }
                    result
                }

                if (added.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isProcessingScanCapture = false,
                            isCompilingScanPdf = false,
                            userMessage = "Tidak ada foto yang dapat dibaca dari galeri."
                        )
                    }
                    return@launch
                }

                val compiledFile = PdfEngine.compileScannedImagesToPdf(
                    appContext,
                    added.map { it.processedBitmap }
                )
                loadLocalPdfFile(compiledFile, compiledFile.name)
                _uiState.update { state ->
                    state.copy(
                        scannerPages = added,
                        selectedScanIndex = added.lastIndex,
                        activeScanFilter = defaultFilter,
                        isProcessingScanCapture = false,
                        isCompilingScanPdf = false,
                        isScannerOpen = false
                    )
                }
                translateDocument()
            } catch (e: CancellationException) {
                _uiState.update {
                    it.copy(isProcessingScanCapture = false, isCompilingScanPdf = false)
                }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to auto-translate gallery images", e)
                _uiState.update {
                    it.copy(
                        isProcessingScanCapture = false,
                        isCompilingScanPdf = false,
                        userMessage = "Gagal memproses foto galeri untuk diterjemahkan."
                    )
                }
            }
        }
    }

    fun addScannedBitmap(rawBitmap: Bitmap) {
        viewModelScope.launch(Dispatchers.Default) {
            _uiState.update { it.copy(isProcessingScanCapture = true) }
            try {
                val defaultFilter = ScanFilterType.ORIGINAL
                val processed = ImageEnhancer.applyScanFilter(rawBitmap, 0, defaultFilter)
                val newItem = ScannedPageItem(
                    id = UUID.randomUUID().toString(),
                    rawBitmap = rawBitmap,
                    processedBitmap = processed,
                    rotationDegrees = 0,
                    filter = defaultFilter
                )
                _uiState.update { state ->
                    val updated = state.scannerPages + newItem
                    state.copy(
                        scannerPages = updated,
                        selectedScanIndex = updated.lastIndex,
                        activeScanFilter = defaultFilter,
                        isProcessingScanCapture = false,
                        userMessage = "Halaman ke-${updated.size} ditambahkan ke antrean scan."
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isProcessingScanCapture = false) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to process captured scan bitmap", e)
                _uiState.update {
                    it.copy(
                        isProcessingScanCapture = false,
                        userMessage = "Gagal memproses hasil foto kamera."
                    )
                }
            }
        }
    }

    fun importGalleryImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val defaultFilter = ScanFilterType.ORIGINAL
            val added = mutableListOf<ScannedPageItem>()
            withContext(Dispatchers.IO) {
                for (uri in uris) {
                    try {
                        val raw = decodeSampledBitmapFromUri(uri, maxDimension = 2400) ?: continue
                        val processed = ImageEnhancer.applyScanFilter(raw, 0, defaultFilter)
                        added += ScannedPageItem(
                            id = UUID.randomUUID().toString(),
                            rawBitmap = raw,
                            processedBitmap = processed,
                            rotationDegrees = 0,
                            filter = defaultFilter
                        )
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to decode gallery image $uri", e)
                    }
                }
            }

            if (added.isNotEmpty()) {
                _uiState.update { state ->
                    val updated = state.scannerPages + added
                    state.copy(
                        scannerPages = updated,
                        selectedScanIndex = updated.lastIndex,
                        activeScanFilter = defaultFilter,
                        userMessage = "${added.size} foto dokumen ditambahkan."
                    )
                }
            }
        }
    }

    private fun decodeSampledBitmapFromUri(uri: Uri, maxDimension: Int): Bitmap? {
        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        appContext.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOptions)
        } ?: return null

        val outW = boundsOptions.outWidth
        val outH = boundsOptions.outHeight
        if (outW <= 0 || outH <= 0) return null

        var sampleSize = 1
        while (outW / sampleSize > maxDimension || outH / sampleSize > maxDimension) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = appContext.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: return null

        val exifRotation = runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { exifStream ->
                when (ExifInterface(exifStream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        }.getOrDefault(0)

        if (exifRotation == 0) return decoded
        val matrix = Matrix().apply { postRotate(exifRotation.toFloat()) }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) {
            decoded.recycle()
        }
        return rotated
    }

    fun selectScanPage(index: Int) {
        _uiState.update { state ->
            if (index in state.scannerPages.indices) {
                state.copy(
                    selectedScanIndex = index,
                    activeScanFilter = state.scannerPages[index].filter
                )
            } else {
                state
            }
        }
    }

    fun setScanFilter(filter: ScanFilterType) {
        var targetItem: ScannedPageItem? = null
        _uiState.update { state ->
            val idx = state.selectedScanIndex
            if (idx !in state.scannerPages.indices) {
                state.copy(activeScanFilter = filter)
            } else {
                val updatedItem = state.scannerPages[idx].copy(filter = filter)
                targetItem = updatedItem
                val list = state.scannerPages.toMutableList()
                list[idx] = updatedItem
                state.copy(activeScanFilter = filter, scannerPages = list)
            }
        }
        val item = targetItem ?: return

        viewModelScope.launch(Dispatchers.Default) {
            val processed = ImageEnhancer.applyScanFilter(item.rawBitmap, item.rotationDegrees, item.filter)
            _uiState.update { current ->
                val targetIdx = current.scannerPages.indexOfFirst { it.id == item.id }
                if (targetIdx == -1) return@update current
                val latest = current.scannerPages[targetIdx]
                if (latest.filter != item.filter || latest.rotationDegrees != item.rotationDegrees) {
                    return@update current
                }
                val list = current.scannerPages.toMutableList()
                list[targetIdx] = latest.copy(processedBitmap = processed)
                current.copy(scannerPages = list)
            }
        }
    }

    fun rotateSelectedScan(deltaDegrees: Int) {
        var targetItem: ScannedPageItem? = null
        _uiState.update { state ->
            val idx = state.selectedScanIndex
            if (idx !in state.scannerPages.indices) return@update state
            val item = state.scannerPages[idx]
            val newRot = ((item.rotationDegrees + deltaDegrees) % 360 + 360) % 360
            val updatedItem = item.copy(rotationDegrees = newRot)
            targetItem = updatedItem
            val list = state.scannerPages.toMutableList()
            list[idx] = updatedItem
            state.copy(scannerPages = list)
        }
        val item = targetItem ?: return

        viewModelScope.launch(Dispatchers.Default) {
            val processed = ImageEnhancer.applyScanFilter(item.rawBitmap, item.rotationDegrees, item.filter)
            _uiState.update { current ->
                val targetIdx = current.scannerPages.indexOfFirst { it.id == item.id }
                if (targetIdx == -1) return@update current
                val latest = current.scannerPages[targetIdx]
                if (latest.rotationDegrees != item.rotationDegrees || latest.filter != item.filter) {
                    return@update current
                }
                val list = current.scannerPages.toMutableList()
                list[targetIdx] = latest.copy(processedBitmap = processed)
                current.copy(scannerPages = list)
            }
        }
    }

    fun moveScanPage(index: Int, delta: Int) {
        _uiState.update { state ->
            val target = index + delta
            if (index !in state.scannerPages.indices || target !in state.scannerPages.indices) return@update state
            val list = state.scannerPages.toMutableList()
            val item = list.removeAt(index)
            list.add(target, item)
            state.copy(scannerPages = list, selectedScanIndex = target)
        }
    }

    fun removeScanPage(index: Int) {
        _uiState.update { state ->
            if (index !in state.scannerPages.indices) return@update state
            val list = state.scannerPages.toMutableList()
            list.removeAt(index)
            val newSelected = when {
                list.isEmpty() -> -1
                index < state.selectedScanIndex -> (state.selectedScanIndex - 1).coerceIn(0, list.lastIndex)
                state.selectedScanIndex >= list.size -> list.lastIndex
                else -> state.selectedScanIndex
            }
            val syncedFilter = if (newSelected in list.indices) {
                list[newSelected].filter
            } else {
                ScanFilterType.ORIGINAL
            }
            state.copy(
                scannerPages = list,
                selectedScanIndex = newSelected,
                activeScanFilter = syncedFilter
            )
        }
    }

    fun clearScanPages() {
        _uiState.update {
            it.copy(
                scannerPages = emptyList(),
                selectedScanIndex = -1,
                activeScanFilter = ScanFilterType.ORIGINAL
            )
        }
    }

    fun compileScannedPagesToPdf(autoTranslate: Boolean = true) {
        val pages = _uiState.value.scannerPages
        if (pages.isEmpty()) return

        viewModelScope.launch {
            // Jika langsung diterjemahkan, pastikan kuota token mencukupi sebelum menyusun & menerjemahkan
            if (autoTranslate && !verifyQuotaBeforeProcessing(requiredTokens = pages.size)) {
                return@launch
            }

            _uiState.update { it.copy(isCompilingScanPdf = true) }
            try {
                val bitmaps = pages.map { it.processedBitmap }
                val compiledFile = PdfEngine.compileScannedImagesToPdf(appContext, bitmaps)
                loadLocalPdfFile(compiledFile, compiledFile.name)
                _uiState.update {
                    it.copy(
                        isCompilingScanPdf = false,
                        isScannerOpen = false,
                        userMessage = if (autoTranslate) null else "PDF hasil scan (${pages.size} hal) siap diterjemahkan."
                    )
                }
                if (autoTranslate) {
                    translateDocument()
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isCompilingScanPdf = false) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to compile scanned PDF", e)
                _uiState.update {
                    it.copy(
                        isCompilingScanPdf = false,
                        userMessage = "Gagal menyusun PDF hasil scan."
                    )
                }
            }
        }
    }

    private fun appendLog(message: String, level: LogLevel) {
        _uiState.update { state ->
            state.copy(
                logs = state.logs + ProcessLogEntry(
                    id = UUID.randomUUID().toString(),
                    message = message,
                    level = level
                )
            )
        }
    }

    private fun clearPageCaches() {
        originalBitmapCache.clear()
        translatedBitmapCache.clear()
    }

    private suspend fun queryFileMetadata(uri: Uri): Pair<String, Long> = withContext(Dispatchers.IO) {
        var name = "dokumen.pdf"
        var size = 0L
        appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx != -1) {
                    name = cursor.getString(nameIdx) ?: name
                }
                if (sizeIdx != -1) {
                    size = cursor.getLong(sizeIdx)
                }
            }
        }
        name to size
    }

    override fun onCleared() {
        super.onCleared()
        clearPageCaches()
    }
}
```[cite: 7]

### Ringkasan Alur Proteksi Kuota yang Disisipkan
* **`verifyQuotaBeforeProcessing(requiredTokens)`:** Mengecek saldo terbaru di Firestore (sekaligus menjalankan *reset* harian jika berganti tanggal) sebelum foto hasil kamera (`captureAndAutoTranslate`), foto galeri (`importGalleryImagesAndAutoTranslate`), maupun tumpukan hasil scan (`compileScannedPagesToPdf`) dikompilasi dan dikirim ke AI[cite: 7].
* **`translateDocument()`:** Melakukan pemotongan atomik `consumeTokens(cost = doc.pageCount)` tepat sebelum memanggil `repository.translatePage(...)`, sehingga proses terjemahan langsung dibatalkan dengan pesan jelas apabila saldo token tidak mencukupi[cite: 7].

Silakan unggah **`AccountViewModel.kt`** atau **`StudioHeroBanner.kt`** jika Anda ingin menyisipkan sinkronisasi kuota saat login dan tampilan *badge* sisa token di bilah atas aplikasi.
