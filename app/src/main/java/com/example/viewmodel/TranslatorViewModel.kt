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
import com.example.ai.GoogleMtTranslationEngine
import com.example.data.DailyTokenQuotaManager
import com.example.data.DailyTokenQuotaState
import com.example.data.UserAccountRepository
import com.example.model.CompletedTranslationPayload
import com.example.model.DocumentInsightSummary
import com.example.model.DocumentQaEntry
import com.example.model.LoadedPdfDocument
import com.example.model.LogLevel
import com.example.model.PageTranslationResult
import com.example.model.PreviewMode
import com.example.model.ProcessLogEntry
import com.example.model.SOURCE_LANGUAGES
import com.example.model.ScanFilterType
import com.example.model.ScannedPageItem
import com.example.model.StudioDestination
import com.example.model.TARGET_LANGUAGES
import com.example.model.TranslationEngineMode
import com.example.model.TranslationStatus
import com.example.model.TranslationTone
import com.example.pdf.PdfEngine
import com.example.pdf.PdfTextExtractor
import com.example.scanner.ImageEnhancer
import com.example.util.NetworkConnectivityMonitor
import com.example.util.TranslationFailureDiagnostics
import com.example.util.TranslationFailureInfo
import com.example.util.TranslationFailureNotifier
import com.example.util.ValidationResult
import com.example.util.parseGlossaryRules
import com.example.util.validateGlossary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "TranslatorViewModel"
private const val MAX_FILE_BYTES = 225L * 1024L * 1024L

data class TranslatorUiState(
    val loadedDocument: LoadedPdfDocument? = null,
    val currentPageIndex: Int = 0,
    val originalPageBitmap: Bitmap? = null,
    val translatedPageBitmap: Bitmap? = null,
    val currentTranslatedText: String = "",
    val translatedPageCount: Int = 0,
    val pageRangeStart: Int = 1,
    val pageRangeEnd: Int = 1,
    val preservedNouns: List<String> = emptyList(),
    val sourceLanguage: String = SOURCE_LANGUAGES.first().code,
    val targetLanguage: String = TARGET_LANGUAGES.first().code,
    val translationEngineMode: TranslationEngineMode = TranslationEngineMode.SMART_HYBRID,
    val isDeviceOnline: Boolean = true,
    val dailyQuota: DailyTokenQuotaState = DailyTokenQuotaState(
        dateKey = DailyTokenQuotaManager.currentDateKey()
    ),
    val translationTone: TranslationTone = TranslationTone.TECHNICAL,
    val glossaryText: String = "",
    val preserveNouns: Boolean = true,
    val preserveLayout: Boolean = true,
    val preserveTypography: Boolean = true,
    val previewMode: PreviewMode = PreviewMode.TRANSLATED,
    val activeDestination: StudioDestination = StudioDestination.SETUP,
    val zoomScale: Float = 1.0f,
    val translationStatus: TranslationStatus = TranslationStatus.Idle,
    val isRetranslatingSinglePage: Boolean = false,
    val logs: List<ProcessLogEntry> = emptyList(),
    val exportedPdfFile: File? = null,
    val lastCompletedRecord: CompletedTranslationPayload? = null,
    val documentSummary: DocumentInsightSummary? = null,
    val isGeneratingSummary: Boolean = false,
    val summaryError: String? = null,
    val qaEntries: List<DocumentQaEntry> = emptyList(),
    val isAnsweringQuestion: Boolean = false,
    val qaError: String? = null,
    // Compatibility field for token badge / Firestore quota sync
    val remainingTokens: Int = UserAccountRepository.INITIAL_FREE_TOKENS,
    // Scanner state
    val isScannerOpen: Boolean = false,
    val scannerPages: List<ScannedPageItem> = emptyList(),
    val selectedScanIndex: Int = -1,
    val activeScanFilter: ScanFilterType = ScanFilterType.ORIGINAL,
    val isProcessingScanCapture: Boolean = false,
    val isCompilingScanPdf: Boolean = false,
    val scannerErrorMessage: String? = null,
    // Failure & glossary validation state
    val lastTranslationFailure: TranslationFailureInfo? = null,
    val lastGlossaryValidation: ValidationResult? = null,
    // Transient snackbar message
    val userMessage: String? = null
)

class TranslatorViewModel(application: Application) : AndroidViewModel(application) {

    enum class TranslationRouteDecision {
        GEMINI_AI,
        GOOGLE_MT_OFFLINE,
        GOOGLE_MT_QUOTA_EXHAUSTED,
        GOOGLE_MT_MANUAL
    }

    private val appContext = application.applicationContext
    private val repository by lazy { GeminiPdfTranslatorRepository() }
    private val googleMtEngine by lazy { GoogleMtTranslationEngine() }
    private val quotaManager by lazy { DailyTokenQuotaManager.getInstance(appContext) }
    private val userAccountRepository by lazy { UserAccountRepository(appContext) }

    private val _uiState = MutableStateFlow(
        TranslatorUiState(
            isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext),
            dailyQuota = DailyTokenQuotaManager.getInstance(appContext).quotaState.value
        )
    )
    val uiState: StateFlow<TranslatorUiState> = _uiState.asStateFlow()

    private val originalBitmapCache = ConcurrentHashMap<Int, Bitmap>()
    private val translatedBitmapCache = ConcurrentHashMap<Int, Bitmap>()
    private val translatedTextCache = ConcurrentHashMap<Int, String>()

    private var activeTranslationJob: Job? = null
    private var activeRetranslateJob: Job? = null
    private var activeLoadJob: Job? = null
    private var activePageJob: Job? = null
    private var activeSummaryJob: Job? = null
    private var activeQaJob: Job? = null
    private var prefetchJob: Job? = null

    init {
        viewModelScope.launch {
            quotaManager.quotaState.collect { quota ->
                _uiState.update { it.copy(dailyQuota = quota) }
            }
        }
        viewModelScope.launch {
            NetworkConnectivityMonitor.observeOnlineStatus(appContext)
                .flowOn(Dispatchers.IO)
                .collect { online ->
                    _uiState.update { it.copy(isDeviceOnline = online) }
                    if (online) {
                        prefetchGoogleMtModelsInBackground()
                    }
                }
        }
        refreshDailyQuota()
        syncUserQuota()
    }

    fun refreshDailyQuota() {
        val renewed = quotaManager.refreshIfNewDay()
        _uiState.update { it.copy(dailyQuota = quotaManager.quotaState.value) }
        if (renewed) {
            _uiState.update {
                it.copy(userMessage = "Kuota token harian Gemini AI diperbarui otomatis (100.000 token).")
            }
        }
    }

    fun syncUserQuota() {
        viewModelScope.launch {
            userAccountRepository.checkAndResetDailyQuota().onSuccess { balance ->
                _uiState.update { it.copy(remainingTokens = balance) }
            }
        }
    }

    private fun prefetchGoogleMtModelsInBackground() {
        val snapshot = _uiState.value
        if (!snapshot.isDeviceOnline) return
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                googleMtEngine.prefetchOfflineModels(
                    sourceLang = snapshot.sourceLanguage,
                    targetLang = snapshot.targetLanguage
                )
            }
        }
    }

    fun consumeUserMessage() {
        _uiState.update { it.copy(userMessage = null) }
    }

    fun showTransientMessage(message: String) {
        _uiState.update { it.copy(userMessage = message) }
    }

    fun clearScannerError() {
        _uiState.update { it.copy(scannerErrorMessage = null) }
    }

    fun dismissTranslationFailure() {
        TranslationFailureNotifier.cancelFailureNotification(appContext)
        _uiState.update { state ->
            state.copy(
                lastTranslationFailure = null,
                translationStatus = if (state.translationStatus is TranslationStatus.Error) {
                    TranslationStatus.Idle
                } else {
                    state.translationStatus
                }
            )
        }
    }

    fun consumeCompletedRecord() {
        _uiState.update { it.copy(lastCompletedRecord = null) }
    }

    fun setDestination(destination: StudioDestination) {
        _uiState.update { it.copy(activeDestination = destination) }
    }

    fun setPreviewMode(mode: PreviewMode) {
        _uiState.update { it.copy(previewMode = mode) }
    }

    fun updateSourceLanguage(code: String) {
        _uiState.update { state ->
            if (code != "Auto-Detect" && code == state.targetLanguage) {
                val swappedTarget = if (state.sourceLanguage != "Auto-Detect" && state.sourceLanguage != code) {
                    state.sourceLanguage
                } else {
                    TARGET_LANGUAGES.firstOrNull { it.code != code }?.code ?: state.targetLanguage
                }
                state.copy(sourceLanguage = code, targetLanguage = swappedTarget)
            } else {
                state.copy(sourceLanguage = code)
            }
        }
        prefetchGoogleMtModelsInBackground()
    }

    fun updateTargetLanguage(code: String) {
        _uiState.update { state ->
            if (state.sourceLanguage != "Auto-Detect" && code == state.sourceLanguage) {
                state.copy(sourceLanguage = state.targetLanguage, targetLanguage = code)
            } else {
                state.copy(targetLanguage = code)
            }
        }
        prefetchGoogleMtModelsInBackground()
    }

    fun updateGlossaryText(text: String) {
        _uiState.update { it.copy(glossaryText = text) }
    }

    // Locked automatically per product specification: SMART_HYBRID, TECHNICAL, and all preservation flags ON.
    fun updateTranslationEngineMode(@Suppress("UNUSED_PARAMETER") mode: TranslationEngineMode) {
        _uiState.update { it.copy(translationEngineMode = TranslationEngineMode.SMART_HYBRID) }
    }

    fun updateTranslationTone(@Suppress("UNUSED_PARAMETER") tone: TranslationTone) {
        _uiState.update { it.copy(translationTone = TranslationTone.TECHNICAL) }
    }

    fun setPreserveNouns(@Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        _uiState.update { it.copy(preserveNouns = true) }
    }

    fun setPreserveLayout(@Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        _uiState.update { it.copy(preserveLayout = true) }
    }

    fun setPreserveTypography(@Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        _uiState.update { it.copy(preserveTypography = true) }
    }

    fun updatePageRange(startPage: Int, endPage: Int) {
        val total = _uiState.value.loadedDocument?.pageCount?.coerceAtLeast(1) ?: 1
        val clampedStart = startPage.coerceIn(1, total)
        val clampedEnd = endPage.coerceIn(clampedStart, total)
        _uiState.update {
            it.copy(
                pageRangeStart = clampedStart,
                pageRangeEnd = clampedEnd
            )
        }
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

    fun updateCurrentPageTranslatedText(newText: String) {
        val pageIdx = _uiState.value.currentPageIndex
        translatedTextCache[pageIdx] = newText
        _uiState.update { it.copy(currentTranslatedText = newText) }
    }

    fun handleIncomingSharedMedia(uris: List<Uri>, isPdf: Boolean) {
        if (uris.isEmpty()) return
        if (isPdf) {
            loadPdfFromUri(uris.first(), loadedMessage = "Dokumen PDF bersama berhasil dibuka.")
        } else {
            importGalleryImagesAndAutoTranslate(uris)
        }
    }

    fun loadPdfFromUri(uri: Uri, loadedMessage: String? = null) {
        activeLoadJob?.cancel()
        activeLoadJob = viewModelScope.launch {
            TranslationFailureNotifier.cancelFailureNotification(appContext)
            _uiState.update {
                it.copy(
                    translationStatus = TranslationStatus.LoadingDocument,
                    lastTranslationFailure = null,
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
                if (!loadedMessage.isNullOrBlank()) {
                    _uiState.update { it.copy(userMessage = loadedMessage) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load PDF from Uri", e)
                val failure = TranslationFailureDiagnostics.diagnose(
                    throwable = e,
                    stageLabel = "Membuka berkas PDF",
                    isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext)
                )
                TranslationFailureNotifier.notifyFailure(appContext, failure)
                _uiState.update {
                    it.copy(
                        lastTranslationFailure = failure,
                        translationStatus = TranslationStatus.Error(failure.causeSummary, failure),
                        userMessage = "${failure.title} (${failure.errorCode})"
                    )
                }
            }
        }
    }

    fun loadSamplePdf() {
        activeLoadJob?.cancel()
        activeLoadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    translationStatus = TranslationStatus.LoadingDocument,
                    lastTranslationFailure = null
                )
            }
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
                val failure = TranslationFailureDiagnostics.diagnose(
                    throwable = e,
                    stageLabel = "Membuat contoh PDF",
                    isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext)
                )
                TranslationFailureNotifier.notifyFailure(appContext, failure)
                _uiState.update {
                    it.copy(
                        lastTranslationFailure = failure,
                        translationStatus = TranslationStatus.Error(failure.causeSummary, failure)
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
                pageRangeStart = 1,
                pageRangeEnd = pageCount,
                originalPageBitmap = firstPage,
                translatedPageBitmap = null,
                previewMode = PreviewMode.ORIGINAL,
                currentTranslatedText = "",
                translatedPageCount = 0,
                preservedNouns = emptyList(),
                exportedPdfFile = null,
                documentSummary = null,
                summaryError = null,
                qaEntries = emptyList(),
                qaError = null,
                lastTranslationFailure = null,
                lastGlossaryValidation = null,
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
        activeRetranslateJob?.cancel()
        activeLoadJob?.cancel()
        activePageJob?.cancel()
        activeSummaryJob?.cancel()
        activeQaJob?.cancel()
        TranslationFailureNotifier.cancelFailureNotification(appContext)
        clearPageCaches()
        _uiState.update {
            it.copy(
                loadedDocument = null,
                currentPageIndex = 0,
                pageRangeStart = 1,
                pageRangeEnd = 1,
                originalPageBitmap = null,
                translatedPageBitmap = null,
                currentTranslatedText = "",
                translatedPageCount = 0,
                preservedNouns = emptyList(),
                exportedPdfFile = null,
                documentSummary = null,
                summaryError = null,
                qaEntries = emptyList(),
                qaError = null,
                lastTranslationFailure = null,
                lastGlossaryValidation = null,
                logs = emptyList(),
                translationStatus = TranslationStatus.Idle,
                isRetranslatingSinglePage = false,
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
                val origBmp = originalBitmapCache[safeIdx]?.takeIf { !it.isRecycled }
                    ?: PdfEngine.renderPageBitmap(doc.file, safeIdx).also {
                        if (_uiState.value.loadedDocument?.file == doc.file) {
                            originalBitmapCache[safeIdx] = it
                        }
                    }
                if (_uiState.value.loadedDocument?.file != doc.file) return@launch
                val transBmp = translatedBitmapCache[safeIdx]?.takeIf { !it.isRecycled }
                val transText = translatedTextCache[safeIdx].orEmpty()
                _uiState.update {
                    it.copy(
                        currentPageIndex = safeIdx,
                        originalPageBitmap = origBmp,
                        translatedPageBitmap = transBmp,
                        currentTranslatedText = transText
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

    fun translateDocument(preferGeminiWithAutoFallback: Boolean = false) {
        val snapshot = _uiState.value
        val doc = snapshot.loadedDocument ?: return
        if (snapshot.translationStatus is TranslationStatus.Translating) return

        activeTranslationJob?.cancel()
        activeTranslationJob = viewModelScope.launch {
            TranslationFailureNotifier.cancelFailureNotification(appContext)
            quotaManager.refreshIfNewDay()

            val startPage = snapshot.pageRangeStart.coerceIn(1, doc.pageCount)
            val endPage = snapshot.pageRangeEnd.coerceIn(startPage, doc.pageCount)
            val targetPageIndices = (startPage - 1)..(endPage - 1)
            val totalSelected = targetPageIndices.count().coerceAtLeast(1)

            translatedBitmapCache.clear()
            translatedTextCache.clear()
            val accumulatedNouns = linkedSetOf<String>()
            var lastProcessedPageNum: Int? = null
            var lastAttemptedEngine: String? = null
            var lastValidation: ValidationResult? = null

            _uiState.update {
                it.copy(
                    translatedPageBitmap = null,
                    currentTranslatedText = "",
                    translatedPageCount = 0,
                    preservedNouns = emptyList(),
                    exportedPdfFile = null,
                    documentSummary = null,
                    summaryError = null,
                    qaEntries = emptyList(),
                    qaError = null,
                    lastTranslationFailure = null,
                    lastGlossaryValidation = null,
                    activeDestination = StudioDestination.PREVIEW,
                    previewMode = PreviewMode.TRANSLATED,
                    logs = listOf(
                        ProcessLogEntry(
                            id = UUID.randomUUID().toString(),
                            message = "Memulai terjemahan presisi teknis (Hal. $startPage–$endPage) ke ${snapshot.targetLanguage}...",
                            level = LogLevel.ACCENT
                        )
                    ),
                    translationStatus = TranslationStatus.Translating(
                        currentPage = 1,
                        totalPages = totalSelected,
                        progressFraction = 0.05f,
                        statusMessage = "Menyiapkan halaman $startPage dari $endPage..."
                    )
                )
            }

            try {
                // Batch-render any uncached target pages in a single PdfRenderer session
                val missingPageIndices = targetPageIndices.filter { idx ->
                    originalBitmapCache[idx]?.takeIf { !it.isRecycled } == null
                }
                if (missingPageIndices.isNotEmpty()) {
                    val renderedBatch = PdfEngine.renderPageBitmaps(doc.file, missingPageIndices)
                    renderedBatch.forEach { (idx, bmp) -> originalBitmapCache[idx] = bmp }
                }

                // Process up to 3 pages concurrently on Dispatchers.IO (text extraction / JPEG compression + network)
                val concurrencyLimit = if (totalSelected > 1) 3 else 1
                val semaphore = Semaphore(concurrencyLimit)
                val stateMutex = Mutex()
                var processedCount = 0

                coroutineScope {
                    targetPageIndices.map { pageIdx ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                val pageNum = pageIdx + 1
                                try {
                                    val origBitmap = stateMutex.withLock {
                                        originalBitmapCache[pageIdx]?.takeIf { !it.isRecycled }
                                    } ?: PdfEngine.renderPageBitmap(doc.file, pageIdx).also { bmp ->
                                        stateMutex.withLock { originalBitmapCache[pageIdx] = bmp }
                                    }

                                    val currentFrac = stateMutex.withLock {
                                        (processedCount.toFloat() / totalSelected.toFloat()).coerceAtLeast(0.10f)
                                    }

                                    val (pageResult, usedEngineLabel) = translateSinglePageWithRouting(
                                        pdfFile = doc.file,
                                        pageIdx = pageIdx,
                                        pageNum = pageNum,
                                        totalSelected = totalSelected,
                                        progressFraction = currentFrac,
                                        pageBitmap = origBitmap,
                                        snapshot = snapshot,
                                        preferGeminiWithAutoFallback = preferGeminiWithAutoFallback
                                    )

                                    val sourcePageText = pageResult.blocks.joinToString("\n") { it.originalText.trim() }.trim()
                                    val translatedPageText = pageResult.blocks.joinToString("\n") { it.translatedText.trim() }.trim()

                                    // Validate glossary & protected terms on translated output
                                    val parsedRules = parseGlossaryRules(
                                        customGlossary = snapshot.glossaryText,
                                        preservedNouns = pageResult.preservedNouns
                                    )
                                    val pageValidation = if (parsedRules.protectedTerms.isNotEmpty() || parsedRules.glossaryMap.isNotEmpty()) {
                                        validateGlossary(
                                            sourceText = sourcePageText,
                                            translatedText = translatedPageText,
                                            protectedTerms = parsedRules.protectedTerms,
                                            glossaryMap = parsedRules.glossaryMap,
                                            location = "page_$pageNum"
                                        )
                                    } else {
                                        null
                                    }

                                    val reconstructed = PdfEngine.reconstructTranslatedPage(
                                        originalBitmap = origBitmap,
                                        blocks = pageResult.blocks,
                                        preserveLayout = true,
                                        preserveTypography = true
                                    )

                                    stateMutex.withLock {
                                        lastAttemptedEngine = usedEngineLabel.ifBlank { null }
                                        pageResult.preservedNouns.forEach { accumulatedNouns.add(it) }
                                        translatedTextCache[pageIdx] = translatedPageText
                                        translatedBitmapCache[pageIdx] = reconstructed
                                        if (pageValidation != null) {
                                            lastValidation = pageValidation
                                            if (pageValidation.status == "REVISE") {
                                                appendLog(
                                                    "Validasi istilah hal. $pageNum: ${pageValidation.violations.size} istilah perlu ditinjau.",
                                                    LogLevel.INFO
                                                )
                                            }
                                        }
                                        val payloadBadge = when {
                                            pageResult.usedTextExtraction && pageResult.payloadBytes > 0 -> {
                                                val kb = max(1, (pageResult.payloadBytes + 512) / 1024)
                                                " • teks ringan ${kb} KB"
                                            }
                                            !pageResult.usedTextExtraction && pageResult.payloadBytes > 0 -> {
                                                val kb = max(1, (pageResult.payloadBytes + 512) / 1024)
                                                " • JPEG ${kb} KB"
                                            }
                                            else -> ""
                                        }
                                        val engineSuffix = if (usedEngineLabel.isNotBlank()) " ($usedEngineLabel)" else ""
                                        appendLog(
                                            "Hal. $pageNum$engineSuffix: ${pageResult.blocks.size} blok diterjemahkan$payloadBadge.",
                                            LogLevel.ACCENT
                                        )
                                        processedCount++
                                        val completedNow = processedCount
                                        val nounsSnapshot = accumulatedNouns.toList()
                                        val validationSnapshot = lastValidation

                                        _uiState.update { state ->
                                            val isCurrent = state.currentPageIndex == pageIdx
                                            state.copy(
                                                translatedPageCount = translatedBitmapCache.size,
                                                preservedNouns = nounsSnapshot,
                                                lastGlossaryValidation = validationSnapshot,
                                                originalPageBitmap = if (isCurrent) origBitmap else state.originalPageBitmap,
                                                translatedPageBitmap = if (isCurrent) reconstructed else state.translatedPageBitmap,
                                                currentTranslatedText = if (isCurrent) translatedPageText else state.currentTranslatedText,
                                                translationStatus = TranslationStatus.Translating(
                                                    currentPage = completedNow,
                                                    totalPages = totalSelected,
                                                    progressFraction = (completedNow.toFloat() / totalSelected.toFloat()).coerceIn(0.10f, 0.96f),
                                                    statusMessage = if (totalSelected > 1) {
                                                        "Halaman $pageNum selesai ($completedNow/$totalSelected)"
                                                    } else {
                                                        "Halaman $pageNum selesai"
                                                    }
                                                )
                                            )
                                        }
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    stateMutex.withLock {
                                        if (lastProcessedPageNum == null) {
                                            lastProcessedPageNum = pageNum
                                        }
                                    }
                                    throw e
                                }
                            }
                        }
                    }.awaitAll()
                }

                appendLog("Menyusun dokumen akhir ke format PDF...", LogLevel.INFO)
                val translatedSnapshot = translatedBitmapCache.toMap()
                val exportedFile = PdfEngine.exportTranslatedPdf(
                    context = appContext,
                    originalPdfFile = doc.file,
                    pageCount = doc.pageCount,
                    translatedPages = translatedSnapshot,
                    baseFileName = doc.fileName,
                    targetLanguageCode = snapshot.targetLanguage,
                    pageIndices = targetPageIndices.toList()
                )

                val fullTranslatedText = targetPageIndices
                    .mapNotNull { idx -> translatedTextCache[idx]?.takeIf { it.isNotBlank() } }
                    .joinToString("\n\n")
                val rangeLabel = if (startPage == 1 && endPage == doc.pageCount) {
                    "Semua ($totalSelected hal.)"
                } else {
                    "Hal. $startPage–$endPage"
                }

                val completedPayload = CompletedTranslationPayload(
                    id = UUID.randomUUID().toString(),
                    fileName = doc.fileName,
                    sourceLanguage = snapshot.sourceLanguage,
                    targetLanguage = snapshot.targetLanguage,
                    pageCount = totalSelected,
                    translatedPageRange = rangeLabel,
                    translatedText = fullTranslatedText,
                    preservedNouns = accumulatedNouns.toList()
                )

                appendLog("Selesai! Dokumen PDF hasil terjemahan siap diunduh.", LogLevel.SUCCESS)

                val firstTranslatedIdx = if (_uiState.value.currentPageIndex in targetPageIndices) {
                    _uiState.value.currentPageIndex
                } else {
                    targetPageIndices.first
                }
                val displayOrig = originalBitmapCache[firstTranslatedIdx]
                val displayTrans = translatedBitmapCache[firstTranslatedIdx]
                val displayText = translatedTextCache[firstTranslatedIdx].orEmpty()

                _uiState.update { state ->
                    state.copy(
                        currentPageIndex = firstTranslatedIdx,
                        originalPageBitmap = displayOrig ?: state.originalPageBitmap,
                        translatedPageBitmap = displayTrans,
                        currentTranslatedText = displayText,
                        exportedPdfFile = exportedFile,
                        lastCompletedRecord = completedPayload,
                        lastGlossaryValidation = lastValidation,
                        translationStatus = TranslationStatus.Completed(exportedFile),
                        userMessage = "Terjemahan selesai ($totalSelected halaman)."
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
                val failure = TranslationFailureDiagnostics.diagnose(
                    throwable = e,
                    stageLabel = "Menerjemahkan (${snapshot.sourceLanguage} → ${snapshot.targetLanguage})",
                    isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext),
                    documentName = doc.fileName,
                    failedPageNumber = lastProcessedPageNum,
                    totalPages = doc.pageCount,
                    engineAttempted = lastAttemptedEngine
                )
                TranslationFailureNotifier.notifyFailure(appContext, failure)
                appendLog("Gagal (${failure.errorCode}): ${failure.causeSummary}", LogLevel.ERROR)
                _uiState.update {
                    it.copy(
                        lastTranslationFailure = failure,
                        translationStatus = TranslationStatus.Error(failure.causeSummary, failure),
                        userMessage = "${failure.title} (${failure.errorCode})"
                    )
                }
            }
        }
    }

    fun retranslateCurrentPage() {
        val snapshot = _uiState.value
        val doc = snapshot.loadedDocument ?: return
        if (snapshot.isRetranslatingSinglePage || snapshot.translationStatus is TranslationStatus.Translating) return

        activeRetranslateJob?.cancel()
        activeRetranslateJob = viewModelScope.launch {
            val pageIdx = snapshot.currentPageIndex.coerceIn(0, doc.pageCount - 1)
            val pageNum = pageIdx + 1
            TranslationFailureNotifier.cancelFailureNotification(appContext)
            _uiState.update {
                it.copy(
                    isRetranslatingSinglePage = true,
                    lastTranslationFailure = null
                )
            }
            try {
                val origBitmap = originalBitmapCache[pageIdx]?.takeIf { !it.isRecycled }
                    ?: PdfEngine.renderPageBitmap(doc.file, pageIdx).also { originalBitmapCache[pageIdx] = it }

                val (pageResult, usedEngineLabel) = translateSinglePageWithRouting(
                    pdfFile = doc.file,
                    pageIdx = pageIdx,
                    pageNum = pageNum,
                    totalSelected = 1,
                    progressFraction = 0.5f,
                    pageBitmap = origBitmap,
                    snapshot = snapshot,
                    preferGeminiWithAutoFallback = true
                )

                val sourcePageText = pageResult.blocks.joinToString("\n") { it.originalText.trim() }.trim()
                val translatedPageText = pageResult.blocks.joinToString("\n") { it.translatedText.trim() }.trim()
                translatedTextCache[pageIdx] = translatedPageText

                val parsedRules = parseGlossaryRules(snapshot.glossaryText, pageResult.preservedNouns)
                val validation = if (parsedRules.protectedTerms.isNotEmpty() || parsedRules.glossaryMap.isNotEmpty()) {
                    validateGlossary(
                        sourceText = sourcePageText,
                        translatedText = translatedPageText,
                        protectedTerms = parsedRules.protectedTerms,
                        glossaryMap = parsedRules.glossaryMap,
                        location = "page_$pageNum"
                    )
                } else {
                    null
                }

                val reconstructed = PdfEngine.reconstructTranslatedPage(
                    originalBitmap = origBitmap,
                    blocks = pageResult.blocks,
                    preserveLayout = true,
                    preserveTypography = true
                )
                translatedBitmapCache[pageIdx] = reconstructed

                val startPage = snapshot.pageRangeStart.coerceIn(1, doc.pageCount)
                val endPage = snapshot.pageRangeEnd.coerceIn(startPage, doc.pageCount)
                val exportedFile = PdfEngine.exportTranslatedPdf(
                    context = appContext,
                    originalPdfFile = doc.file,
                    pageCount = doc.pageCount,
                    translatedPages = translatedBitmapCache.toMap(),
                    baseFileName = doc.fileName,
                    targetLanguageCode = snapshot.targetLanguage,
                    pageIndices = ((startPage - 1)..(endPage - 1)).toList()
                )

                val mergedNouns = (snapshot.preservedNouns + pageResult.preservedNouns).distinct()
                val engineSuffix = if (usedEngineLabel.isNotBlank()) " ($usedEngineLabel)" else ""
                appendLog("Halaman $pageNum diterjemahkan ulang$engineSuffix.", LogLevel.SUCCESS)

                _uiState.update { state ->
                    state.copy(
                        isRetranslatingSinglePage = false,
                        translatedPageBitmap = if (state.currentPageIndex == pageIdx) reconstructed else state.translatedPageBitmap,
                        currentTranslatedText = if (state.currentPageIndex == pageIdx) translatedPageText else state.currentTranslatedText,
                        translatedPageCount = translatedBitmapCache.size,
                        preservedNouns = mergedNouns,
                        exportedPdfFile = exportedFile,
                        lastGlossaryValidation = validation ?: state.lastGlossaryValidation,
                        userMessage = "Halaman $pageNum berhasil diterjemahkan ulang$engineSuffix."
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isRetranslatingSinglePage = false) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to retranslate page $pageNum", e)
                val failure = TranslationFailureDiagnostics.diagnose(
                    throwable = e,
                    stageLabel = "Menerjemahkan ulang halaman $pageNum",
                    isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext),
                    documentName = doc.fileName,
                    failedPageNumber = pageNum,
                    totalPages = doc.pageCount
                )
                TranslationFailureNotifier.notifyFailure(appContext, failure)
                appendLog("Gagal menerjemahkan ulang hal. $pageNum (${failure.errorCode}): ${failure.causeSummary}", LogLevel.ERROR)
                _uiState.update {
                    it.copy(
                        isRetranslatingSinglePage = false,
                        lastTranslationFailure = failure,
                        translationStatus = TranslationStatus.Error(failure.causeSummary, failure),
                        userMessage = "${failure.title} (${failure.errorCode})"
                    )
                }
            }
        }
    }

    private suspend fun translateSinglePageWithRouting(
        pdfFile: File,
        pageIdx: Int,
        pageNum: Int,
        totalSelected: Int,
        progressFraction: Float,
        pageBitmap: Bitmap,
        snapshot: TranslatorUiState,
        preferGeminiWithAutoFallback: Boolean
    ): Pair<PageTranslationResult, String> = withContext(Dispatchers.IO) {
        val isOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext)
        _uiState.update { it.copy(isDeviceOnline = isOnline) }
        val hasGeminiQuota = quotaManager.hasGeminiQuotaRemaining()

        val route = resolveEngineRoute(
            requestedMode = snapshot.translationEngineMode,
            isOnline = isOnline,
            hasGeminiQuota = hasGeminiQuota,
            preferGeminiWithAutoFallback = preferGeminiWithAutoFallback
        )

        fun updateProgressMsg(msg: String) {
            _uiState.update { state ->
                val current = state.translationStatus
                if (current is TranslationStatus.Translating) {
                    state.copy(
                        translationStatus = TranslationStatus.Translating(
                            currentPage = max(current.currentPage, 1).coerceAtMost(totalSelected),
                            totalPages = totalSelected,
                            progressFraction = max(current.progressFraction, progressFraction),
                            statusMessage = msg
                        )
                    )
                } else {
                    state
                }
            }
        }

        // Step 1 on Dispatchers.IO: Detect and extract selectable text per page first
        // so digital PDFs send lightweight text (~1-5 KB) instead of full page images.
        val extractedPage = PdfTextExtractor.extractPageText(pdfFile, pageIdx)
        val useSelectableText = extractedPage.hasSelectableText && extractedPage.blocks.isNotEmpty()

        when (route) {
            TranslationRouteDecision.GEMINI_AI -> {
                updateProgressMsg(
                    if (useSelectableText) {
                        "Menerjemahkan teks halaman $pageNum..."
                    } else {
                        "Mengompresi & menerjemahkan halaman $pageNum..."
                    }
                )
                try {
                    val result = if (useSelectableText) {
                        repository.translateExtractedTextPage(
                            pageIndex = pageIdx,
                            extractedBlocks = extractedPage.blocks,
                            sourceLang = snapshot.sourceLanguage,
                            targetLang = snapshot.targetLanguage,
                            customGlossary = snapshot.glossaryText,
                            preserveNouns = true,
                            tone = TranslationTone.TECHNICAL,
                            onTokensUsed = { tokens ->
                                quotaManager.recordGeminiTokensUsed(tokens)
                            }
                        )
                    } else {
                        repository.translatePage(
                            pageIndex = pageIdx,
                            pageBitmap = pageBitmap,
                            sourceLang = snapshot.sourceLanguage,
                            targetLang = snapshot.targetLanguage,
                            customGlossary = snapshot.glossaryText,
                            preserveNouns = true,
                            preserveLayout = true,
                            preserveTypography = true,
                            tone = TranslationTone.TECHNICAL,
                            onTokensUsed = { tokens ->
                                quotaManager.recordGeminiTokensUsed(tokens)
                            }
                        )
                    }
                    result to ""
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val isQuota = GeminiPdfTranslatorRepository.isQuotaExhaustedError(e)
                    val isOfflineErr = !NetworkConnectivityMonitor.isNetworkAvailable(appContext) ||
                        GeminiPdfTranslatorRepository.isNetworkOfflineError(e)
                    val canFallbackToMt = isQuota || isOfflineErr || e is TimeoutCancellationException

                    if (!canFallbackToMt) {
                        throw e
                    }

                    if (isQuota) {
                        quotaManager.markGeminiQuotaExhausted()
                        appendLog(
                            "Hal. $pageNum: Kuota harian tercapai, beralih otomatis ke mode cadangan.",
                            LogLevel.INFO
                        )
                    } else if (isOfflineErr) {
                        _uiState.update { it.copy(isDeviceOnline = false) }
                        appendLog(
                            "Hal. $pageNum: Koneksi terputus, beralih otomatis ke mode offline.",
                            LogLevel.INFO
                        )
                    } else {
                        appendLog(
                            "Hal. $pageNum: Respon lambat, beralih otomatis ke mode cadangan.",
                            LogLevel.INFO
                        )
                    }

                    val mtResult = if (useSelectableText) {
                        googleMtEngine.translateExtractedTextBlocks(
                            pageIndex = pageIdx,
                            extractedBlocks = extractedPage.blocks,
                            sourceLang = snapshot.sourceLanguage,
                            targetLang = snapshot.targetLanguage,
                            customGlossary = snapshot.glossaryText,
                            preserveNouns = true,
                            isOffline = isOfflineErr,
                            onProgressStatus = ::updateProgressMsg
                        )
                    } else {
                        googleMtEngine.translatePageBitmap(
                            pageIndex = pageIdx,
                            pageBitmap = pageBitmap,
                            sourceLang = snapshot.sourceLanguage,
                            targetLang = snapshot.targetLanguage,
                            customGlossary = snapshot.glossaryText,
                            preserveNouns = true,
                            preserveLayout = true,
                            isOffline = isOfflineErr,
                            onProgressStatus = ::updateProgressMsg
                        )
                    }
                    quotaManager.recordGoogleMtSaved(DailyTokenQuotaManager.ESTIMATED_TOKENS_SAVED_PER_PAGE)
                    val fallbackLabel = if (isOfflineErr) "Offline" else "Mode Cadangan"
                    mtResult to fallbackLabel
                }
            }

            TranslationRouteDecision.GOOGLE_MT_OFFLINE -> {
                appendLog("Hal. $pageNum: Perangkat offline — menggunakan terjemahan offline.", LogLevel.INFO)
                val mtResult = if (useSelectableText) {
                    googleMtEngine.translateExtractedTextBlocks(
                        pageIndex = pageIdx,
                        extractedBlocks = extractedPage.blocks,
                        sourceLang = snapshot.sourceLanguage,
                        targetLang = snapshot.targetLanguage,
                        customGlossary = snapshot.glossaryText,
                        preserveNouns = true,
                        isOffline = true,
                        onProgressStatus = ::updateProgressMsg
                    )
                } else {
                    googleMtEngine.translatePageBitmap(
                        pageIndex = pageIdx,
                        pageBitmap = pageBitmap,
                        sourceLang = snapshot.sourceLanguage,
                        targetLang = snapshot.targetLanguage,
                        customGlossary = snapshot.glossaryText,
                        preserveNouns = true,
                        preserveLayout = true,
                        isOffline = true,
                        onProgressStatus = ::updateProgressMsg
                    )
                }
                quotaManager.recordGoogleMtSaved(DailyTokenQuotaManager.ESTIMATED_TOKENS_SAVED_PER_PAGE)
                mtResult to "Offline"
            }

            TranslationRouteDecision.GOOGLE_MT_QUOTA_EXHAUSTED -> {
                appendLog("Hal. $pageNum: Kuota harian penuh — beralih otomatis ke mode cadangan.", LogLevel.INFO)
                val mtResult = if (useSelectableText) {
                    googleMtEngine.translateExtractedTextBlocks(
                        pageIndex = pageIdx,
                        extractedBlocks = extractedPage.blocks,
                        sourceLang = snapshot.sourceLanguage,
                        targetLang = snapshot.targetLanguage,
                        customGlossary = snapshot.glossaryText,
                        preserveNouns = true,
                        isOffline = false,
                        onProgressStatus = ::updateProgressMsg
                    )
                } else {
                    googleMtEngine.translatePageBitmap(
                        pageIndex = pageIdx,
                        pageBitmap = pageBitmap,
                        sourceLang = snapshot.sourceLanguage,
                        targetLang = snapshot.targetLanguage,
                        customGlossary = snapshot.glossaryText,
                        preserveNouns = true,
                        preserveLayout = true,
                        isOffline = false,
                        onProgressStatus = ::updateProgressMsg
                    )
                }
                quotaManager.recordGoogleMtSaved(DailyTokenQuotaManager.ESTIMATED_TOKENS_SAVED_PER_PAGE)
                mtResult to "Mode Cadangan"
            }

            TranslationRouteDecision.GOOGLE_MT_MANUAL -> {
                val mtResult = if (useSelectableText) {
                    googleMtEngine.translateExtractedTextBlocks(
                        pageIndex = pageIdx,
                        extractedBlocks = extractedPage.blocks,
                        sourceLang = snapshot.sourceLanguage,
                        targetLang = snapshot.targetLanguage,
                        customGlossary = snapshot.glossaryText,
                        preserveNouns = true,
                        isOffline = false,
                        onProgressStatus = ::updateProgressMsg
                    )
                } else {
                    googleMtEngine.translatePageBitmap(
                        pageIndex = pageIdx,
                        pageBitmap = pageBitmap,
                        sourceLang = snapshot.sourceLanguage,
                        targetLang = snapshot.targetLanguage,
                        customGlossary = snapshot.glossaryText,
                        preserveNouns = true,
                        preserveLayout = true,
                        isOffline = false,
                        onProgressStatus = ::updateProgressMsg
                    )
                }
                quotaManager.recordGoogleMtSaved(DailyTokenQuotaManager.ESTIMATED_TOKENS_SAVED_PER_PAGE)
                mtResult to "Mode Cepat"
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

    fun exportTranslatedTextToUri(destinationUri: Uri, asWordDoc: Boolean) {
        val snapshot = _uiState.value
        val docName = snapshot.loadedDocument?.fileName ?: "Terjemahan"
        val combinedText = buildCombinedTranslatedText()
        if (combinedText.isBlank()) {
            _uiState.update { it.copy(userMessage = "Belum ada teks terjemahan untuk diekspor.") }
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val content = if (asWordDoc) {
                    val escapedTitle = escapeHtml(docName)
                    val escapedBody = escapeHtml(combinedText).replace("\n", "<br/>")
                    """
                        <!DOCTYPE html>
                        <html>
                        <head>
                          <meta charset="UTF-8"/>
                          <title>$escapedTitle</title>
                        </head>
                        <body style="font-family: sans-serif; line-height: 1.6;">
                          <h2>$escapedTitle (${escapeHtml(snapshot.targetLanguage)})</h2>
                          <p>$escapedBody</p>
                        </body>
                        </html>
                    """.trimIndent()
                } else {
                    combinedText
                }

                val outStream = appContext.contentResolver.openOutputStream(destinationUri)
                    ?: throw IllegalStateException("Tidak dapat menulis ke berkas tujuan.")
                outStream.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                }
                _uiState.update {
                    it.copy(
                        userMessage = if (asWordDoc) {
                            "Dokumen Word (.doc) hasil terjemahan berhasil disimpan."
                        } else {
                            "Teks terjemahan (.txt) berhasil disimpan."
                        }
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to export translated text", e)
                _uiState.update {
                    it.copy(userMessage = "Gagal mengekspor teks: ${e.localizedMessage}")
                }
            }
        }
    }

    fun generateDocumentSummary() {
        val snapshot = _uiState.value
        val fullText = buildCombinedTranslatedText()
        if (fullText.isBlank()) {
            _uiState.update { it.copy(summaryError = "Terjemahkan dokumen terlebih dahulu sebelum membuat ringkasan.") }
            return
        }

        activeSummaryJob?.cancel()
        activeSummaryJob = viewModelScope.launch {
            _uiState.update {
                it.copy(isGeneratingSummary = true, summaryError = null)
            }
            try {
                val summary = repository.summarizeDocument(
                    translatedText = fullText,
                    targetLanguage = snapshot.targetLanguage,
                    onTokensUsed = { tokens -> quotaManager.recordGeminiTokensUsed(tokens) }
                )
                _uiState.update {
                    it.copy(
                        documentSummary = summary,
                        isGeneratingSummary = false,
                        summaryError = null
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isGeneratingSummary = false) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to generate document summary", e)
                val failure = TranslationFailureDiagnostics.diagnose(
                    throwable = e,
                    stageLabel = "Membuat ringkasan dokumen",
                    isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext),
                    documentName = snapshot.loadedDocument?.fileName
                )
                _uiState.update {
                    it.copy(
                        isGeneratingSummary = false,
                        summaryError = "${failure.title}: ${failure.causeSummary}"
                    )
                }
            }
        }
    }

    fun askQuestionAboutDocument(question: String) {
        val cleanQuestion = question.trim()
        if (cleanQuestion.isBlank()) return
        val snapshot = _uiState.value
        val fullText = buildCombinedTranslatedText()
        if (fullText.isBlank()) {
            _uiState.update { it.copy(qaError = "Terjemahkan dokumen terlebih dahulu sebelum mengajukan pertanyaan.") }
            return
        }

        activeQaJob?.cancel()
        activeQaJob = viewModelScope.launch {
            _uiState.update { it.copy(isAnsweringQuestion = true, qaError = null) }
            try {
                val answer = repository.answerDocumentQuestion(
                    translatedText = fullText,
                    question = cleanQuestion,
                    targetLanguage = snapshot.targetLanguage,
                    onTokensUsed = { tokens -> quotaManager.recordGeminiTokensUsed(tokens) }
                )
                val entry = DocumentQaEntry(
                    id = UUID.randomUUID().toString(),
                    question = cleanQuestion,
                    answer = answer
                )
                _uiState.update {
                    it.copy(
                        qaEntries = it.qaEntries + entry,
                        isAnsweringQuestion = false,
                        qaError = null
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isAnsweringQuestion = false) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to answer document question", e)
                val failure = TranslationFailureDiagnostics.diagnose(
                    throwable = e,
                    stageLabel = "Tanya jawab dokumen",
                    isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext),
                    documentName = snapshot.loadedDocument?.fileName
                )
                _uiState.update {
                    it.copy(
                        isAnsweringQuestion = false,
                        qaError = "${failure.title}: ${failure.causeSummary}"
                    )
                }
            }
        }
    }

    private fun buildCombinedTranslatedText(): String {
        val current = _uiState.value.currentTranslatedText.trim()
        if (translatedTextCache.isEmpty()) return current
        return translatedTextCache
            .toSortedMap()
            .values
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
            .ifBlank { current }
    }

    private fun escapeHtml(input: String): String {
        return input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }

    // ==========================================
    // Built-in Scanner Actions
    // ==========================================

    fun openScanner() {
        if (_uiState.value.translationStatus is TranslationStatus.Translating) {
            _uiState.update { it.copy(userMessage = "Tunggu proses terjemahan selesai atau batalkan terlebih dahulu.") }
            return
        }
        _uiState.update { it.copy(isScannerOpen = true, scannerErrorMessage = null) }
    }

    fun closeScanner() {
        _uiState.update { it.copy(isScannerOpen = false, scannerErrorMessage = null) }
    }

    fun captureAndAutoTranslate(rawBitmap: Bitmap) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isProcessingScanCapture = true,
                    isCompilingScanPdf = true,
                    scannerErrorMessage = null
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
                translateDocument(preferGeminiWithAutoFallback = true)
            } catch (e: CancellationException) {
                _uiState.update {
                    it.copy(isProcessingScanCapture = false, isCompilingScanPdf = false)
                }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to auto-translate scanned photo", e)
                val failure = TranslationFailureDiagnostics.diagnose(
                    throwable = e,
                    stageLabel = "Memproses hasil scan kamera",
                    isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext)
                )
                TranslationFailureNotifier.notifyFailure(appContext, failure)
                _uiState.update {
                    it.copy(
                        isProcessingScanCapture = false,
                        isCompilingScanPdf = false,
                        scannerErrorMessage = failure.causeSummary,
                        lastTranslationFailure = failure,
                        userMessage = "${failure.title} (${failure.errorCode})"
                    )
                }
            }
        }
    }

    fun importGalleryImagesAndAutoTranslate(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isProcessingScanCapture = true,
                    isCompilingScanPdf = true,
                    scannerErrorMessage = null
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
                        } catch (e: CancellationException) {
                            throw e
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
                            scannerErrorMessage = "Tidak ada foto yang dapat dibaca dari galeri.",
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
                translateDocument(preferGeminiWithAutoFallback = true)
            } catch (e: CancellationException) {
                _uiState.update {
                    it.copy(isProcessingScanCapture = false, isCompilingScanPdf = false)
                }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to auto-translate gallery images", e)
                val failure = TranslationFailureDiagnostics.diagnose(
                    throwable = e,
                    stageLabel = "Memproses foto galeri",
                    isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext)
                )
                TranslationFailureNotifier.notifyFailure(appContext, failure)
                _uiState.update {
                    it.copy(
                        isProcessingScanCapture = false,
                        isCompilingScanPdf = false,
                        scannerErrorMessage = failure.causeSummary,
                        lastTranslationFailure = failure,
                        userMessage = "${failure.title} (${failure.errorCode})"
                    )
                }
            }
        }
    }

    fun addScannedBitmap(rawBitmap: Bitmap) {
        viewModelScope.launch(Dispatchers.Default) {
            _uiState.update { it.copy(isProcessingScanCapture = true, scannerErrorMessage = null) }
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
                        scannerErrorMessage = "Gagal memproses hasil foto kamera.",
                        userMessage = "Gagal memproses hasil foto kamera."
                    )
                }
            }
        }
    }

    fun importGalleryImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessingScanCapture = true, scannerErrorMessage = null) }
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
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to decode gallery image $uri", e)
                        }
                    }
                    result
                }

                if (added.isNotEmpty()) {
                    _uiState.update { state ->
                        val updated = state.scannerPages + added
                        state.copy(
                            scannerPages = updated,
                            selectedScanIndex = updated.lastIndex,
                            activeScanFilter = defaultFilter,
                            isProcessingScanCapture = false,
                            userMessage = "${added.size} foto dokumen ditambahkan."
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isProcessingScanCapture = false,
                            scannerErrorMessage = "Tidak ada foto yang dapat dibaca dari galeri.",
                            userMessage = "Tidak ada foto yang dapat dibaca dari galeri."
                        )
                    }
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isProcessingScanCapture = false) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to import gallery images", e)
                _uiState.update {
                    it.copy(
                        isProcessingScanCapture = false,
                        scannerErrorMessage = "Gagal memuat foto dari galeri.",
                        userMessage = "Gagal memuat foto dari galeri."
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

    fun cropSelectedScan(leftFrac: Float, topFrac: Float, rightFrac: Float, bottomFrac: Float) {
        val state = _uiState.value
        val idx = state.selectedScanIndex
        if (idx !in state.scannerPages.indices) return
        val item = state.scannerPages[idx]

        val l = leftFrac.coerceIn(0f, 0.9f)
        val t = topFrac.coerceIn(0f, 0.9f)
        val r = rightFrac.coerceIn(l + 0.08f, 1f)
        val b = bottomFrac.coerceIn(t + 0.08f, 1f)

        viewModelScope.launch(Dispatchers.Default) {
            try {
                val orientedBase = if (item.rotationDegrees != 0) {
                    val matrix = Matrix().apply { postRotate(item.rotationDegrees.toFloat()) }
                    Bitmap.createBitmap(
                        item.rawBitmap,
                        0,
                        0,
                        item.rawBitmap.width,
                        item.rawBitmap.height,
                        matrix,
                        true
                    )
                } else {
                    item.rawBitmap
                }

                val cropX = (orientedBase.width * l).roundToInt().coerceIn(0, max(0, orientedBase.width - 2))
                val cropY = (orientedBase.height * t).roundToInt().coerceIn(0, max(0, orientedBase.height - 2))
                val cropW = (orientedBase.width * (r - l)).roundToInt().coerceIn(1, orientedBase.width - cropX)
                val cropH = (orientedBase.height * (b - t)).roundToInt().coerceIn(1, orientedBase.height - cropY)

                val croppedRaw = Bitmap.createBitmap(orientedBase, cropX, cropY, cropW, cropH)
                if (croppedRaw !== orientedBase && orientedBase !== item.rawBitmap && !orientedBase.isRecycled) {
                    orientedBase.recycle()
                }
                val processed = ImageEnhancer.applyScanFilter(croppedRaw, 0, item.filter)

                _uiState.update { current ->
                    val targetIdx = current.scannerPages.indexOfFirst { it.id == item.id }
                    if (targetIdx == -1) return@update current
                    val list = current.scannerPages.toMutableList()
                    list[targetIdx] = current.scannerPages[targetIdx].copy(
                        rawBitmap = croppedRaw,
                        processedBitmap = processed,
                        rotationDegrees = 0
                    )
                    current.copy(scannerPages = list, userMessage = "Area halaman berhasil dipotong.")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to crop scanned page", e)
                _uiState.update { it.copy(scannerErrorMessage = "Gagal memotong area gambar.") }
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
                activeScanFilter = ScanFilterType.ORIGINAL,
                scannerErrorMessage = null
            )
        }
    }

    fun compileScannedPagesToPdf(autoTranslate: Boolean = true) {
        val pages = _uiState.value.scannerPages
        if (pages.isEmpty()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isCompilingScanPdf = true, scannerErrorMessage = null) }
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
                    translateDocument(preferGeminiWithAutoFallback = true)
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isCompilingScanPdf = false) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to compile scanned PDF", e)
                val failure = TranslationFailureDiagnostics.diagnose(
                    throwable = e,
                    stageLabel = "Menyusun PDF hasil scan",
                    isDeviceOnline = NetworkConnectivityMonitor.isNetworkAvailable(appContext)
                )
                TranslationFailureNotifier.notifyFailure(appContext, failure)
                _uiState.update {
                    it.copy(
                        isCompilingScanPdf = false,
                        scannerErrorMessage = failure.causeSummary,
                        lastTranslationFailure = failure,
                        userMessage = "${failure.title} (${failure.errorCode})"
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
        translatedTextCache.clear()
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
        activeTranslationJob?.cancel()
        activeRetranslateJob?.cancel()
        activeLoadJob?.cancel()
        activePageJob?.cancel()
        activeSummaryJob?.cancel()
        activeQaJob?.cancel()
        prefetchJob?.cancel()
        clearPageCaches()
    }

    companion object {
        fun resolveEngineRoute(
            requestedMode: TranslationEngineMode,
            isOnline: Boolean,
            hasGeminiQuota: Boolean,
            preferGeminiWithAutoFallback: Boolean = false
        ): TranslationRouteDecision {
            if (!isOnline) {
                return TranslationRouteDecision.GOOGLE_MT_OFFLINE
            }
            if (preferGeminiWithAutoFallback) {
                return if (hasGeminiQuota) {
                    TranslationRouteDecision.GEMINI_AI
                } else {
                    TranslationRouteDecision.GOOGLE_MT_QUOTA_EXHAUSTED
                }
            }
            if (requestedMode == TranslationEngineMode.GOOGLE_MT) {
                return TranslationRouteDecision.GOOGLE_MT_MANUAL
            }
            if (!hasGeminiQuota) {
                return TranslationRouteDecision.GOOGLE_MT_QUOTA_EXHAUSTED
            }
            return TranslationRouteDecision.GEMINI_AI
        }
    }
}
