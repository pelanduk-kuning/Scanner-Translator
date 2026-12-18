package com.example

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Preview
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Preview
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.GeminiAccountIntegrationManager
import com.example.ai.GeminiAccountIntegrationStatus
import com.example.auth.GoogleAuthOutcome
import com.example.auth.lastVerifiedGoogleProfile
import com.example.auth.signOutGoogleAccount
import com.example.auth.switchGoogleAccountInteractive
import com.example.data.DailyTokenQuotaManager
import com.example.data.DailyTokenQuotaState
import com.example.data.TranslationHistoryRepository
import com.example.data.UserAccountRepository
import com.example.model.AppThemeMode
import com.example.model.CompletedTranslationPayload
import com.example.model.StudioDestination
import com.example.model.TranslationStatus
import com.example.model.UserAccount
import com.example.security.configureAppCheck
import com.example.ui.auth.AccountLoadingOrErrorScreen
import com.example.ui.auth.CompleteRegistrationScreen
import com.example.ui.auth.GoogleAuthScreen
import com.example.ui.auth.UserProfileDialog
import com.example.ui.components.FullScreenTranslatedReaderDialog
import com.example.ui.components.LanguageAndTranslateCard
import com.example.ui.components.PreviewStudioPane
import com.example.ui.components.TranslationHistoryPane
import com.example.ui.components.TranslationProgressLogCard
import com.example.ui.components.UploadPdfCard
import com.example.ui.components.VoiceStudioPane
import com.example.ui.scanner.ScannerModalDialog
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.PdfTranslatorTheme
import com.example.ui.theme.StudioAmberBright
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioIndigo
import com.example.ui.theme.StudioIndigoDeep
import com.example.ui.theme.StudioSky
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.StudioViolet
import com.example.util.TranslationFailureNotifier
import com.example.viewmodel.AccountUiState
import com.example.viewmodel.AccountViewModel
import com.example.viewmodel.HistoryUiState
import com.example.viewmodel.HistoryViewModel
import com.example.viewmodel.TranslatorViewModel
import com.example.viewmodel.VoiceViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val THEME_PREFS_NAME = "scanner_translator_prefs"
private const val THEME_MODE_KEY = "theme_mode"

private data class IncomingSharePayload(
    val id: Long = System.nanoTime(),
    val uris: List<Uri>,
    val isPdf: Boolean
)

class MainActivity : ComponentActivity() {
    private val pendingShareFlow = MutableStateFlow<IncomingSharePayload?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before UI or ViewModels
        configureAppCheck(this, intent)
        extractSharePayload(intent)?.let { pendingShareFlow.value = it }

        enableEdgeToEdge()
        setContent {
            var themeMode by rememberSaveable { mutableStateOf(AppThemeMode.SYSTEM) }
            val appContext = applicationContext
            LaunchedEffect(Unit) {
                val persisted = withContext(Dispatchers.IO) {
                    val prefs = appContext.getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
                    runCatching {
                        AppThemeMode.valueOf(
                            prefs.getString(THEME_MODE_KEY, AppThemeMode.SYSTEM.name)
                                ?: AppThemeMode.SYSTEM.name
                        )
                    }.getOrDefault(AppThemeMode.SYSTEM)
                }
                if (themeMode != persisted) {
                    themeMode = persisted
                }
            }

            val pendingShare by pendingShareFlow.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val resolvedDarkTheme = when (themeMode) {
                AppThemeMode.SYSTEM -> systemDark
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }

            PdfTranslatorTheme(darkTheme = resolvedDarkTheme) {
                ScannerTranslatorRoot(
                    themeMode = themeMode,
                    pendingShare = pendingShare,
                    onConsumePendingShare = { pendingShareFlow.value = null },
                    onCycleThemeMode = {
                        val nextMode = when (themeMode) {
                            AppThemeMode.SYSTEM -> AppThemeMode.LIGHT
                            AppThemeMode.LIGHT -> AppThemeMode.DARK
                            AppThemeMode.DARK -> AppThemeMode.SYSTEM
                        }
                        themeMode = nextMode
                        appContext.getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .putString(THEME_MODE_KEY, nextMode.name)
                            .apply()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractSharePayload(intent)?.let { pendingShareFlow.value = it }
    }

    private fun extractSharePayload(intent: Intent?): IncomingSharePayload? {
        if (intent == null) return null
        val action = intent.action ?: return null
        val type = intent.type.orEmpty().lowercase()

        return when (action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                } ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                if (uri != null) {
                    val isPdf = type.contains("pdf") || uri.toString().lowercase().endsWith(".pdf")
                    IncomingSharePayload(uris = listOf(uri), isPdf = isPdf)
                } else null
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                }?.filterNotNull().orEmpty()
                if (uris.isNotEmpty()) {
                    IncomingSharePayload(uris = uris, isPdf = type.contains("pdf"))
                } else null
            }

            Intent.ACTION_VIEW -> {
                val uri = intent.data
                if (uri != null && (type.contains("pdf") || uri.toString().lowercase().endsWith(".pdf"))) {
                    IncomingSharePayload(uris = listOf(uri), isPdf = true)
                } else null
            }

            else -> null
        }
    }
}

@Composable
private fun ScannerTranslatorRoot(
    themeMode: AppThemeMode,
    pendingShare: IncomingSharePayload?,
    onConsumePendingShare: () -> Unit,
    onCycleThemeMode: () -> Unit
) {
    val appContext = LocalContext.current.applicationContext
    val geminiIntegrationManager = remember(appContext) {
        GeminiAccountIntegrationManager.getInstance(appContext)
    }
    var currentUser by remember { mutableStateOf<FirebaseUser?>(null) }
    var showAuthScreen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val firebaseAuth = withContext(Dispatchers.IO) { Firebase.auth }
        currentUser = firebaseAuth.currentUser
        if (firebaseAuth.currentUser != null) {
            showAuthScreen = false
        }
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
            if (auth.currentUser != null) {
                showAuthScreen = false
            }
        }
        firebaseAuth.addAuthStateListener(listener)
        try {
            awaitCancellation()
        } finally {
            firebaseAuth.removeAuthStateListener(listener)
        }
    }

    val signedInUser = currentUser
    LaunchedEffect(signedInUser?.uid) {
        if (signedInUser == null) {
            withContext(Dispatchers.IO) {
                geminiIntegrationManager.clearActiveSession()
            }
        }
    }
    when {
        signedInUser != null -> {
            key(signedInUser.uid) {
                AuthenticatedStudioHost(
                    user = signedInUser,
                    themeMode = themeMode,
                    pendingShare = pendingShare,
                    onConsumePendingShare = onConsumePendingShare,
                    onCycleThemeMode = onCycleThemeMode
                )
            }
        }

        showAuthScreen -> {
            GoogleAuthScreen(
                onContinueWithoutRegistration = { showAuthScreen = false }
            )
        }

        else -> {
            val guestTranslatorViewModel: TranslatorViewModel = viewModel(key = "translator_guest")
            PdfTranslatorApp(
                viewModel = guestTranslatorViewModel,
                userAccount = null,
                themeMode = themeMode,
                pendingShare = pendingShare,
                onConsumePendingShare = onConsumePendingShare,
                onCycleThemeMode = onCycleThemeMode,
                onOpenAuth = { showAuthScreen = true }
            )
        }
    }
}

@Composable
private fun AuthenticatedStudioHost(
    user: FirebaseUser,
    themeMode: AppThemeMode,
    pendingShare: IncomingSharePayload?,
    onConsumePendingShare: () -> Unit,
    onCycleThemeMode: () -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val repository = remember(appContext) { UserAccountRepository(appContext) }
    val quotaManager = remember(appContext) { DailyTokenQuotaManager.getInstance(appContext) }
    val geminiIntegrationManager = remember(appContext) {
        GeminiAccountIntegrationManager.getInstance(appContext)
    }

    val verifiedGoogleProfile = remember(user.uid) { lastVerifiedGoogleProfile(user.uid) }
    val resolvedEmail = user.email?.takeIf { it.isNotBlank() }
        ?: user.providerData.firstNotNullOfOrNull { it.email?.takeIf { e -> e.isNotBlank() } }
        ?: verifiedGoogleProfile?.email?.takeIf { it.isNotBlank() }
        ?: ""
    val resolvedDisplayName = user.displayName?.takeIf { it.isNotBlank() }
        ?: user.providerData.firstNotNullOfOrNull { it.displayName?.takeIf { n -> n.isNotBlank() } }
        ?: verifiedGoogleProfile?.displayName?.takeIf { it.isNotBlank() }
        ?: ""
    val resolvedPhotoUrl = user.photoUrl?.toString()
        ?: user.providerData.firstNotNullOfOrNull { it.photoUrl?.toString() }
        ?: verifiedGoogleProfile?.photoUrl

    val accountViewModel: AccountViewModel = viewModel(
        key = "account_${user.uid}",
        factory = viewModelFactory {
            initializer {
                AccountViewModel(
                    userId = user.uid,
                    authEmail = resolvedEmail,
                    authDisplayName = resolvedDisplayName,
                    authPhotoUrl = resolvedPhotoUrl,
                    repository = repository,
                    quotaManager = quotaManager
                )
            }
        }
    )

    val accountState by accountViewModel.accountState.collectAsStateWithLifecycle()
    val isSaving by accountViewModel.isSaving.collectAsStateWithLifecycle()
    val actionError by accountViewModel.actionError.collectAsStateWithLifecycle()
    val actionSuccess by accountViewModel.actionSuccess.collectAsStateWithLifecycle()
    val geminiIntegrationState by geminiIntegrationManager.state.collectAsStateWithLifecycle()

    var showProfileDialog by rememberSaveable { mutableStateOf(false) }
    var isSwitchingGoogleAccount by remember { mutableStateOf(false) }

    val handleSignOut: () -> Unit = {
        showProfileDialog = false
        scope.launch {
            withContext(Dispatchers.IO) {
                quotaManager.setActiveAccount(null, null)
                geminiIntegrationManager.clearActiveSession()
            }
            signOutGoogleAccount(context)
        }
    }

    when (val state = accountState) {
        AccountUiState.Loading -> {
            AccountLoadingOrErrorScreen(
                isLoading = true,
                errorMessage = null,
                onRetry = accountViewModel::retryLoad,
                onSignOut = handleSignOut
            )
        }

        is AccountUiState.Error -> {
            AccountLoadingOrErrorScreen(
                isLoading = false,
                errorMessage = state.message,
                onRetry = accountViewModel::retryLoad,
                onSignOut = handleSignOut
            )
        }

        is AccountUiState.NeedsRegistration -> {
            CompleteRegistrationScreen(
                email = state.email.ifBlank { resolvedEmail },
                suggestedName = state.suggestedName.ifBlank { resolvedDisplayName },
                isSaving = isSaving,
                isSwitchingAccount = isSwitchingGoogleAccount,
                errorMessage = actionError,
                onSubmitRegistration = { fullName, organization, preferredLanguage ->
                    accountViewModel.completeRegistration(
                        fullName = fullName,
                        organization = organization,
                        preferredTargetLanguage = preferredLanguage
                    )
                },
                onSwitchGoogleAccount = {
                    if (!isSwitchingGoogleAccount) {
                        scope.launch {
                            isSwitchingGoogleAccount = true
                            switchGoogleAccountInteractive(context)
                            isSwitchingGoogleAccount = false
                        }
                    }
                },
                onSignOut = handleSignOut
            )
        }

        is AccountUiState.Ready -> {
            val translatorViewModel: TranslatorViewModel = viewModel(key = "translator_${user.uid}")
            val translatorUiState by translatorViewModel.uiState.collectAsStateWithLifecycle()
            val historyRepository = remember(appContext) { TranslationHistoryRepository(appContext) }
            val historyViewModel: HistoryViewModel = viewModel(
                key = "history_${user.uid}",
                factory = viewModelFactory {
                    initializer {
                        HistoryViewModel(
                            userId = user.uid,
                            repository = historyRepository
                        )
                    }
                }
            )
            val historyState by historyViewModel.historyState.collectAsStateWithLifecycle()
            val historyFeedback by historyViewModel.feedbackMessage.collectAsStateWithLifecycle()

            var appliedPreferredLanguage by rememberSaveable(user.uid) { mutableStateOf(false) }
            var appliedSavedGlossary by rememberSaveable(user.uid) { mutableStateOf(false) }

            LaunchedEffect(state.account.preferredTargetLanguage) {
                if (!appliedPreferredLanguage && state.account.preferredTargetLanguage.isNotBlank()) {
                    translatorViewModel.updateTargetLanguage(state.account.preferredTargetLanguage)
                    appliedPreferredLanguage = true
                }
            }

            LaunchedEffect(
                user.uid,
                state.account.email,
                state.account.fullName,
                state.account.registrationCompleted
            ) {
                val activeEmail = state.account.email.ifBlank { resolvedEmail }
                withContext(Dispatchers.IO) {
                    quotaManager.setActiveAccount(user.uid, activeEmail)
                }
                if (state.account.registrationCompleted) {
                    val newlyAwarded = withContext(Dispatchers.IO) {
                        quotaManager.grantRegistrationBonus(user.uid)
                    }
                    if (newlyAwarded) {
                        val bonusLabel = DailyTokenQuotaState.formatTokenCount(
                            DailyTokenQuotaManager.REGISTRATION_BONUS_TOKENS
                        )
                        translatorViewModel.showTransientMessage(
                            "Gemini AI otomatis terintegrasi dengan $activeEmail (+$bonusLabel token bonus)!"
                        )
                    }
                }
                geminiIntegrationManager.bindAndAutoIntegrate(
                    userId = user.uid,
                    email = activeEmail,
                    fullName = state.account.fullName,
                    isOnline = translatorViewModel.uiState.value.isDeviceOnline
                )
            }

            LaunchedEffect(translatorUiState.isDeviceOnline) {
                if (
                    translatorUiState.isDeviceOnline &&
                    geminiIntegrationState.activeUserId == user.uid &&
                    geminiIntegrationState.status == GeminiAccountIntegrationStatus.OFFLINE_FALLBACK
                ) {
                    geminiIntegrationManager.verifyActiveAccount(isOnline = true)
                }
            }

            LaunchedEffect(state.account.savedGlossary) {
                if (!appliedSavedGlossary && state.account.savedGlossary.isNotBlank()) {
                    if (translatorViewModel.uiState.value.glossaryText.isBlank()) {
                        translatorViewModel.updateGlossaryText(state.account.savedGlossary)
                    }
                    appliedSavedGlossary = true
                }
            }

            val handleSwitchGoogleAccount: () -> Unit = {
                if (!isSwitchingGoogleAccount) {
                    scope.launch {
                        isSwitchingGoogleAccount = true
                        when (val outcome = switchGoogleAccountInteractive(context)) {
                            is GoogleAuthOutcome.Success -> {
                                showProfileDialog = false
                            }
                            is GoogleAuthOutcome.Cancelled -> Unit
                            is GoogleAuthOutcome.Failure -> {
                                translatorViewModel.showTransientMessage(outcome.message)
                            }
                        }
                        isSwitchingGoogleAccount = false
                    }
                }
            }

            PdfTranslatorApp(
                viewModel = translatorViewModel,
                userAccount = state.account,
                isGeminiAccountConnected = geminiIntegrationState.status == GeminiAccountIntegrationStatus.CONNECTED,
                themeMode = themeMode,
                pendingShare = pendingShare,
                onConsumePendingShare = onConsumePendingShare,
                onCycleThemeMode = onCycleThemeMode,
                historyState = historyState,
                historyFeedbackMessage = historyFeedback,
                onConsumeHistoryFeedback = historyViewModel::consumeFeedback,
                onSaveHistoryRecord = { payload ->
                    historyViewModel.saveTranslationRecord(
                        fileName = payload.fileName,
                        sourceLanguage = payload.sourceLanguage,
                        targetLanguage = payload.targetLanguage,
                        pageCount = payload.pageCount,
                        translatedPageRange = payload.translatedPageRange,
                        translatedText = payload.translatedText,
                        preservedNouns = payload.preservedNouns
                    )
                },
                onDeleteHistoryRecord = historyViewModel::deleteRecord,
                onToggleHistoryFavorite = historyViewModel::toggleFavorite,
                onRetryHistory = historyViewModel::retry,
                isSavingGlossary = isSaving,
                onSaveCloudGlossary = { glossary -> accountViewModel.saveCloudGlossary(glossary) },
                accountFeedbackMessage = actionSuccess,
                onConsumeAccountFeedback = accountViewModel::clearFeedback,
                onOpenProfile = {
                    accountViewModel.clearFeedback()
                    showProfileDialog = true
                }
            )

            if (showProfileDialog) {
                UserProfileDialog(
                    account = state.account,
                    isSaving = isSaving,
                    errorMessage = actionError,
                    geminiIntegrationState = geminiIntegrationState,
                    dailyQuota = translatorUiState.dailyQuota,
                    isSwitchingAccount = isSwitchingGoogleAccount,
                    onVerifyGeminiConnection = {
                        scope.launch {
                            geminiIntegrationManager.verifyActiveAccount(
                                isOnline = translatorViewModel.uiState.value.isDeviceOnline
                            )
                        }
                    },
                    onSwitchGoogleAccount = handleSwitchGoogleAccount,
                    onSaveProfile = { fullName, organization, preferredLanguage ->
                        accountViewModel.updateProfile(
                            fullName = fullName,
                            organization = organization,
                            preferredTargetLanguage = preferredLanguage
                        ) {
                            translatorViewModel.updateTargetLanguage(preferredLanguage)
                            showProfileDialog = false
                        }
                    },
                    onSignOut = handleSignOut,
                    onDismiss = {
                        accountViewModel.clearFeedback()
                        showProfileDialog = false
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PdfTranslatorApp(
    viewModel: TranslatorViewModel = viewModel(),
    userAccount: UserAccount? = null,
    isGeminiAccountConnected: Boolean = false,
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    pendingShare: IncomingSharePayload? = null,
    onConsumePendingShare: () -> Unit = {},
    onCycleThemeMode: () -> Unit = {},
    historyState: HistoryUiState? = null,
    historyFeedbackMessage: String? = null,
    onConsumeHistoryFeedback: () -> Unit = {},
    onSaveHistoryRecord: (CompletedTranslationPayload) -> Unit = {},
    onDeleteHistoryRecord: (String) -> Unit = {},
    onToggleHistoryFavorite: (String, Boolean) -> Unit = { _, _ -> },
    onRetryHistory: () -> Unit = {},
    isSavingGlossary: Boolean = false,
    onSaveCloudGlossary: (String) -> Unit = {},
    accountFeedbackMessage: String? = null,
    onConsumeAccountFeedback: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onOpenAuth: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val voiceViewModel: VoiceViewModel = viewModel(
        key = "voice_${userAccount?.userId?.ifBlank { userAccount.id } ?: "guest"}"
    )
    val voiceState by voiceViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var isFullScreenReaderOpen by rememberSaveable { mutableStateOf(false) }
    var lastAutoOpenedTranslationKey by rememberSaveable { mutableStateOf<String?>(null) }
    var wideRightTab by rememberSaveable { mutableStateOf(0) } // 0 = Preview, 1 = Voice, 2 = History
    val lifecycleOwner = LocalLifecycleOwner.current

    // Auto-renew daily token quota on subsequent resumes and whenever the clock crosses 00:00
    DisposableEffect(lifecycleOwner, viewModel) {
        var skipInitialResume = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (skipInitialResume) {
                    skipInitialResume = false
                } else {
                    viewModel.refreshDailyQuota()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(viewModel) {
        while (true) {
            delay(60_000L)
            viewModel.refreshDailyQuota()
        }
    }

    // Handle PDFs or photos shared directly from WhatsApp, Gallery, Gmail, or Files
    LaunchedEffect(pendingShare) {
        if (pendingShare != null) {
            viewModel.handleIncomingSharedMedia(pendingShare.uris, pendingShare.isPdf)
            onConsumePendingShare()
        }
    }

    // Auto-save completed translation to cloud history when signed in
    LaunchedEffect(state.lastCompletedRecord, userAccount) {
        val record = state.lastCompletedRecord
        if (record != null) {
            if (userAccount != null) {
                onSaveHistoryRecord(record)
            }
            viewModel.consumeCompletedRecord()
        }
    }

    LaunchedEffect(state.translationStatus, state.translatedPageBitmap, state.loadedDocument) {
        val status = state.translationStatus
        if (state.loadedDocument == null) {
            lastAutoOpenedTranslationKey = null
            isFullScreenReaderOpen = false
        } else if (status is TranslationStatus.Completed && state.translatedPageBitmap != null) {
            val completionKey = "${status.exportedPdfFile?.absolutePath}_${status.exportedPdfFile?.lastModified() ?: 0L}_${state.targetLanguage}_${state.translatedPageCount}"
            if (lastAutoOpenedTranslationKey != completionKey) {
                lastAutoOpenedTranslationKey = completionKey
                isFullScreenReaderOpen = true
            }
        } else if (status is TranslationStatus.Translating) {
            lastAutoOpenedTranslationKey = null
        } else if (status is TranslationStatus.Idle && state.translatedPageBitmap == null) {
            lastAutoOpenedTranslationKey = null
            isFullScreenReaderOpen = false
        }
    }

    var hasRequestedNotificationPermission by rememberSaveable { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // In-app failure alerts always work; system notifications automatically engage when granted
    }

    val startTranslationWithAlertReady: (Boolean) -> Unit = { preferGemini ->
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasRequestedNotificationPermission &&
            !TranslationFailureNotifier.hasNotificationPermission(context)
        ) {
            hasRequestedNotificationPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        viewModel.translateDocument(preferGeminiWithAutoFallback = preferGemini)
    }

    val openPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.loadPdfFromUri(uri)
        }
    }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            viewModel.copyExportedPdfToUri(uri)
        }
    }

    val saveTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            viewModel.exportTranslatedTextToUri(uri, asWordDoc = false)
        }
    }

    val saveDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/msword")
    ) { uri ->
        if (uri != null) {
            viewModel.exportTranslatedTextToUri(uri, asWordDoc = true)
        }
    }

    val openAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            voiceViewModel.importAudioFile(
                uri = uri,
                customGlossary = state.glossaryText,
                engineMode = state.translationEngineMode,
                preserveNouns = state.preserveNouns
            )
        }
    }

    val saveVoiceTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            voiceViewModel.exportSttTextToUri(uri)
        }
    }

    var pendingExportWavFile by remember { mutableStateOf<java.io.File?>(null) }
    val saveTtsAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/wav")
    ) { uri ->
        val sourceFile = pendingExportWavFile
        pendingExportWavFile = null
        if (uri != null && sourceFile != null) {
            voiceViewModel.copySynthesizedAudioToUri(sourceFile, uri)
        }
    }

    LaunchedEffect(state.userMessage) {
        val msg = state.userMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeUserMessage()
        }
    }

    LaunchedEffect(voiceState.userMessage) {
        val msg = voiceState.userMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            voiceViewModel.consumeUserMessage()
        }
    }

    LaunchedEffect(accountFeedbackMessage) {
        if (!accountFeedbackMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(accountFeedbackMessage)
            onConsumeAccountFeedback()
        }
    }

    LaunchedEffect(historyFeedbackMessage) {
        if (!historyFeedbackMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(historyFeedbackMessage)
            onConsumeHistoryFeedback()
        }
    }

    val launchAudioPicker: () -> Unit = {
        runCatching {
            openAudioLauncher.launch(arrayOf("audio/*"))
        }.onFailure {
            voiceViewModel.showTransientMessage("Tidak dapat membuka pemilih file audio di perangkat ini.")
        }
    }

    val launchSaveVoiceTxt: () -> Unit = {
        runCatching {
            saveVoiceTxtLauncher.launch("Transkripsi_Suara_${voiceState.languageB}.txt")
        }.onFailure {
            voiceViewModel.showTransientMessage("Tidak dapat membuka dialog simpan transkripsi.")
        }
    }

    val launchSaveTtsAudioWav: (java.io.File) -> Unit = { wavFile ->
        pendingExportWavFile = wavFile
        runCatching {
            saveTtsAudioLauncher.launch("Suara_TTS_${voiceState.ttsLanguage}.wav")
        }.onFailure {
            pendingExportWavFile = null
            voiceViewModel.showTransientMessage("Tidak dapat membuka dialog simpan audio.")
        }
    }

    val launchShareTtsAudioWav: (java.io.File) -> Unit = { wavFile ->
        if (wavFile.exists() && wavFile.length() > 0L) {
            runCatching {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    wavFile
                )
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "audio/wav"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Bagikan Audio Text-to-Speech"))
            }.onFailure {
                voiceViewModel.showTransientMessage("Gagal membuka menu bagikan audio.")
            }
        } else {
            voiceViewModel.showTransientMessage("File audio belum siap dibagikan.")
        }
    }

    val launchPdfPicker: () -> Unit = {
        runCatching {
            openPdfLauncher.launch(arrayOf("application/pdf"))
        }.onFailure {
            viewModel.showTransientMessage("Tidak dapat membuka pemilih file PDF di perangkat ini.")
        }
    }

    val launchSaveExportedPdf: () -> Unit = {
        val suggestedName = state.exportedPdfFile?.name ?: "Translated_Document.pdf"
        runCatching {
            savePdfLauncher.launch(suggestedName)
        }.onFailure {
            viewModel.showTransientMessage("Tidak dapat membuka dialog penyimpanan PDF.")
        }
    }

    val launchExportTxt: () -> Unit = {
        val base = state.loadedDocument?.fileName?.substringBeforeLast('.') ?: "Dokumen_Terjemahan"
        runCatching {
            saveTxtLauncher.launch("${base}_${state.targetLanguage}.txt")
        }.onFailure {
            viewModel.showTransientMessage("Tidak dapat membuka dialog simpan file teks.")
        }
    }

    val launchExportDoc: () -> Unit = {
        val base = state.loadedDocument?.fileName?.substringBeforeLast('.') ?: "Dokumen_Terjemahan"
        runCatching {
            saveDocLauncher.launch("${base}_${state.targetLanguage}.doc")
        }.onFailure {
            viewModel.showTransientMessage("Tidak dapat membuka dialog simpan dokumen Word.")
        }
    }

    val launchShareExportedPdf: () -> Unit = {
        val file = state.exportedPdfFile
        if (file != null && file.exists()) {
            runCatching {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Bagikan PDF Terjemahan"))
            }.onFailure {
                viewModel.showTransientMessage("Gagal membuka menu bagikan PDF.")
            }
        } else {
            viewModel.showTransientMessage("File PDF hasil terjemahan belum tersedia.")
        }
    }

    val isDark = LocalIsDarkTheme.current
    val ambientAlpha = if (isDark) 0.08f else 0.06f

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .drawWithCache {
                val center = Offset(size.width * 0.15f, size.height * 0.08f)
                val radius = (size.width * 0.75f).coerceAtLeast(1f)
                val brush = Brush.radialGradient(
                    colors = listOf(StudioIndigo.copy(alpha = ambientAlpha), Color.Transparent),
                    center = center,
                    radius = radius
                )
                onDrawBehind {
                    drawCircle(
                        brush = brush,
                        radius = radius,
                        center = center
                    )
                }
            }
    ) {
        val isWideScreen = maxWidth >= 840.dp

        if (!isWideScreen && state.activeDestination != StudioDestination.SETUP) {
            BackHandler {
                viewModel.setDestination(StudioDestination.SETUP)
            }
        }

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        Brush.linearGradient(
                                            colors = listOf(StudioIndigoDeep, StudioIndigo)
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Translate,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = "Scanner Translator",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                onCycleThemeMode()
                                val nextLabel = when (themeMode) {
                                    AppThemeMode.SYSTEM -> AppThemeMode.LIGHT.label
                                    AppThemeMode.LIGHT -> AppThemeMode.DARK.label
                                    AppThemeMode.DARK -> AppThemeMode.SYSTEM.label
                                }
                                viewModel.showTransientMessage("Tema: $nextLabel")
                            },
                            modifier = Modifier.testTag("topbar_theme_toggle_button")
                        ) {
                            Icon(
                                imageVector = when (themeMode) {
                                    AppThemeMode.SYSTEM -> Icons.Default.BrightnessAuto
                                    AppThemeMode.LIGHT -> Icons.Default.LightMode
                                    AppThemeMode.DARK -> Icons.Default.DarkMode
                                },
                                contentDescription = "Ganti tema (${themeMode.label})",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (userAccount != null) {
                            val initials = userAccount.fullName
                                .split(" ")
                                .filter { it.isNotBlank() }
                                .take(2)
                                .joinToString("") { it.first().uppercase() }
                                .ifBlank { "U" }
                            IconButton(
                                onClick = onOpenProfile,
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .semantics {
                                        contentDescription = if (isGeminiAccountConnected) {
                                            "Buka profil akun Google terintegrasi Gemini AI"
                                        } else {
                                            "Buka profil akun Google"
                                        }
                                    }
                                    .testTag("topbar_account_button")
                            ) {
                                Box(modifier = Modifier.size(38.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .align(Alignment.Center)
                                            .clip(CircleShape)
                                            .background(
                                                Brush.linearGradient(listOf(StudioIndigo, StudioViolet))
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = initials,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color.White
                                        )
                                    }
                                    if (isGeminiAccountConnected) {
                                        Box(
                                            modifier = Modifier
                                                .size(11.dp)
                                                .align(Alignment.BottomEnd)
                                                .clip(CircleShape)
                                                .background(StudioEmerald)
                                                .border(
                                                    width = 1.5.dp,
                                                    color = MaterialTheme.colorScheme.surface,
                                                    shape = CircleShape
                                                )
                                        )
                                    }
                                }
                            }
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                onClick = onOpenAuth,
                                modifier = Modifier
                                    .padding(end = 10.dp)
                                    .heightIn(min = 48.dp)
                                    .testTag("topbar_register_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AccountCircle,
                                        contentDescription = "Daftar atau masuk dengan Google Mail",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Daftar",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (!isWideScreen) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                        tonalElevation = 4.dp
                    ) {
                        NavigationBarItem(
                            selected = state.activeDestination == StudioDestination.SETUP,
                            onClick = { viewModel.setDestination(StudioDestination.SETUP) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer
                            ),
                            icon = {
                                Icon(
                                    imageVector = if (state.activeDestination == StudioDestination.SETUP)
                                        Icons.Filled.Tune else Icons.Outlined.Tune,
                                    contentDescription = "Pengaturan Studio"
                                )
                            },
                            label = { Text(StudioDestination.SETUP.label, fontWeight = FontWeight.SemiBold) },
                            modifier = Modifier.testTag("nav_studio_tab")
                        )
                        NavigationBarItem(
                            selected = state.activeDestination == StudioDestination.VOICE,
                            onClick = { viewModel.setDestination(StudioDestination.VOICE) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = StudioSky,
                                selectedTextColor = StudioSky,
                                indicatorColor = MaterialTheme.colorScheme.secondaryContainer
                            ),
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (voiceState.conversationTurns.isNotEmpty()) {
                                            Badge(containerColor = StudioTeal) {
                                                Text("${voiceState.conversationTurns.size}")
                                            }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (state.activeDestination == StudioDestination.VOICE)
                                            Icons.Filled.GraphicEq else Icons.Outlined.GraphicEq,
                                        contentDescription = "Terjemahan Suara Speech-to-Speech dan Speech-to-Text"
                                    )
                                }
                            },
                            label = { Text(StudioDestination.VOICE.label, fontWeight = FontWeight.SemiBold) },
                            modifier = Modifier.testTag("nav_voice_tab")
                        )
                        NavigationBarItem(
                            selected = state.activeDestination == StudioDestination.PREVIEW,
                            onClick = { viewModel.setDestination(StudioDestination.PREVIEW) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = StudioTeal,
                                selectedTextColor = StudioTeal,
                                indicatorColor = MaterialTheme.colorScheme.secondaryContainer
                            ),
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (state.translatedPageCount > 0) {
                                            Badge(containerColor = StudioViolet) {
                                                Text("${state.translatedPageCount}")
                                            }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (state.activeDestination == StudioDestination.PREVIEW)
                                            Icons.Filled.Preview else Icons.Outlined.Preview,
                                        contentDescription = "Pratinjau Dokumen"
                                    )
                                }
                            },
                            label = { Text(StudioDestination.PREVIEW.label, fontWeight = FontWeight.SemiBold) },
                            modifier = Modifier.testTag("nav_preview_tab")
                        )
                        val historyCount = (historyState as? HistoryUiState.Success)?.items?.size ?: 0
                        NavigationBarItem(
                            selected = state.activeDestination == StudioDestination.HISTORY,
                            onClick = { viewModel.setDestination(StudioDestination.HISTORY) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = StudioViolet,
                                selectedTextColor = StudioViolet,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer
                            ),
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (historyCount > 0) {
                                            Badge(containerColor = StudioTeal) {
                                                Text(if (historyCount > 99) "99+" else "$historyCount")
                                            }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (state.activeDestination == StudioDestination.HISTORY)
                                            Icons.Filled.History else Icons.Outlined.History,
                                        contentDescription = "Riwayat Cloud"
                                    )
                                }
                            },
                            label = { Text(StudioDestination.HISTORY.label, fontWeight = FontWeight.SemiBold) },
                            modifier = Modifier.testTag("nav_history_tab")
                        )
                    }
                }
            }
        ) { innerPadding ->
            val isTranslating = state.translationStatus is TranslationStatus.Translating
            val isLoadingDoc = state.translationStatus is TranslationStatus.LoadingDocument

            if (isWideScreen) {
                // Tablet / Expanded Canonical Two-Pane Studio
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(0.38f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        UploadPdfCard(
                            loadedDocument = state.loadedDocument,
                            isLoadingDocument = isLoadingDoc,
                            isTranslating = isTranslating,
                            onPickPdf = launchPdfPicker,
                            onOpenScanner = { viewModel.openScanner() },
                            onLoadSamplePdf = { viewModel.loadSamplePdf() },
                            onRemoveDocument = { viewModel.removeDocument() }
                        )
                        LanguageAndTranslateCard(
                            sourceLanguage = state.sourceLanguage,
                            targetLanguage = state.targetLanguage,
                            canTranslate = state.loadedDocument != null,
                            isTranslating = isTranslating,
                            totalPages = state.loadedDocument?.pageCount ?: 1,
                            pageRangeStart = state.pageRangeStart,
                            pageRangeEnd = state.pageRangeEnd,
                            onSourceLanguageChange = viewModel::updateSourceLanguage,
                            onTargetLanguageChange = viewModel::updateTargetLanguage,
                            onPageRangeChange = viewModel::updatePageRange,
                            onTranslateClick = { startTranslationWithAlertReady(false) }
                        )
                        TranslationProgressLogCard(
                            status = state.translationStatus,
                            logs = state.logs,
                            onCancelTranslation = { viewModel.cancelTranslation() },
                            onRetryTranslation = { startTranslationWithAlertReady(false) },
                            onDismissError = { viewModel.dismissTranslationFailure() }
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(0.62f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Wide-screen switcher between Preview, Voice Studio, and Cloud History
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (wideRightTab == 0) StudioIndigo else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, if (wideRightTab == 0) StudioIndigo else MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { wideRightTab = 0 }
                                    .testTag("wide_tab_preview")
                            ) {
                                Text(
                                    text = "Pratinjau Dokumen",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (wideRightTab == 0) Color.White else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = if (wideRightTab == 1) StudioTeal else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, if (wideRightTab == 1) StudioTeal else MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { wideRightTab = 1 }
                                    .testTag("wide_tab_voice")
                            ) {
                                Text(
                                    text = "Suara (S2S / STT / TTS)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (wideRightTab == 1) Color.White else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = if (wideRightTab == 2) StudioViolet else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, if (wideRightTab == 2) StudioViolet else MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { wideRightTab = 2 }
                                    .testTag("wide_tab_history")
                            ) {
                                Text(
                                    text = "Riwayat Cloud",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (wideRightTab == 2) Color.White else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            when (wideRightTab) {
                                1 -> {
                                    VoiceStudioPane(
                                        state = voiceState,
                                        customGlossary = state.glossaryText,
                                        activeDocumentTranslatedText = state.currentTranslatedText,
                                        activeDocumentTargetLanguage = state.targetLanguage,
                                        canSaveCloudHistory = userAccount != null,
                                        onModeSelected = voiceViewModel::setMode,
                                        onLanguageAChange = voiceViewModel::setLanguageA,
                                        onLanguageBChange = voiceViewModel::setLanguageB,
                                        onSwapLanguages = voiceViewModel::swapLanguages,
                                        onToneChange = voiceViewModel::setTranslationTone,
                                        onAutoSpeakChange = voiceViewModel::setAutoSpeakTranslation,
                                        onSpeechRateChange = voiceViewModel::setTtsSpeechRate,
                                        onVoiceToneChange = voiceViewModel::setTtsVoiceTone,
                                        onVoiceStyleChange = voiceViewModel::setTtsVoiceStyle,
                                        onSttTranslateToggle = voiceViewModel::setSttTranslateEnabled,
                                        onStartRecording = { side ->
                                            voiceViewModel.startRecording(
                                                speakerSide = side,
                                                customGlossary = state.glossaryText,
                                                engineMode = state.translationEngineMode,
                                                preserveNouns = state.preserveNouns
                                            )
                                        },
                                        onCancelRecording = voiceViewModel::cancelRecording,
                                        onStopAndProcessRecording = {
                                            voiceViewModel.stopRecordingAndProcess(
                                                customGlossary = state.glossaryText,
                                                engineMode = state.translationEngineMode,
                                                preserveNouns = state.preserveNouns
                                            )
                                        },
                                        onPickAudioFile = launchAudioPicker,
                                        onUpdateSttTranscript = voiceViewModel::updateSttTranscript,
                                        onUpdateSttTranslatedText = voiceViewModel::updateSttTranslatedText,
                                        onRetranslateSttText = { voiceViewModel.retranslateEditedSttTranscript(state.glossaryText, state.translationEngineMode, state.preserveNouns) },
                                        onExportSttTxt = launchSaveVoiceTxt,
                                        onClearConversation = voiceViewModel::clearConversation,
                                        onClearSttResult = voiceViewModel::clearSttResult,
                                        onUpdateTtsInput = voiceViewModel::updateTtsInputText,
                                        onTtsLanguageChange = voiceViewModel::setTtsLanguage,
                                        onTtsTranslateBeforeSpeakChange = voiceViewModel::setTtsTranslateBeforeSpeak,
                                        onClearTtsInput = voiceViewModel::clearTtsInput,
                                        onLoadDocumentTextToTts = { text, lang -> voiceViewModel.loadTextIntoTts(text, lang) },
                                        onTranslateTtsAndSpeak = { voiceViewModel.translateTtsInputAndSpeak(state.glossaryText, state.translationEngineMode, state.preserveNouns) },
                                        onConsumeAutoSpeakTts = voiceViewModel::consumePendingAutoSpeakTts,
                                        onSaveAudioWavFile = launchSaveTtsAudioWav,
                                        onShareAudioWavFile = launchShareTtsAudioWav,
                                        onConsumeAutoSpeak = voiceViewModel::consumePendingAutoSpeak,
                                        onSaveToCloudHistory = onSaveHistoryRecord,
                                        onShowMessage = voiceViewModel::showTransientMessage,
                                        onDismissFailure = voiceViewModel::dismissTranslationFailure
                                    )
                                }

                                2 -> {
                                    TranslationHistoryPane(
                                        userAccount = userAccount,
                                        historyState = historyState,
                                        onOpenAuth = onOpenAuth,
                                        onOpenScanner = { viewModel.openScanner() },
                                        onRetry = onRetryHistory,
                                        onDeleteRecord = onDeleteHistoryRecord,
                                        onToggleFavorite = onToggleHistoryFavorite,
                                        onShowMessage = viewModel::showTransientMessage
                                    )
                                }

                                else -> {
                                    PreviewStudioPane(
                                        loadedDocument = state.loadedDocument,
                                        currentPageIndex = state.currentPageIndex,
                                        originalBitmap = state.originalPageBitmap,
                                        translatedBitmap = state.translatedPageBitmap,
                                        preservedNouns = state.preservedNouns,
                                        previewMode = state.previewMode,
                                        zoomScale = state.zoomScale,
                                        translationStatus = state.translationStatus,
                                        exportedPdfFile = state.exportedPdfFile,
                                        onPreviewModeChange = viewModel::setPreviewMode,
                                        onPrevPage = { viewModel.goToPage(state.currentPageIndex - 1) },
                                        onNextPage = { viewModel.goToPage(state.currentPageIndex + 1) },
                                        onZoomIn = viewModel::zoomIn,
                                        onZoomOut = viewModel::zoomOut,
                                        onDownloadPdf = launchSaveExportedPdf,
                                        onSharePdf = launchShareExportedPdf,
                                        onLoadSamplePdf = { viewModel.loadSamplePdf() },
                                        onTranslateClick = { startTranslationWithAlertReady(false) },
                                        onOpenFullScreenTranslation = { isFullScreenReaderOpen = true }
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // Compact Mobile Single-Pane with Bottom Navigation
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    when (state.activeDestination) {
                        StudioDestination.SETUP -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .widthIn(max = 560.dp)
                                        .verticalScroll(rememberScrollState())
                                        .padding(top = 4.dp, bottom = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    UploadPdfCard(
                                        loadedDocument = state.loadedDocument,
                                        isLoadingDocument = isLoadingDoc,
                                        isTranslating = isTranslating,
                                        onPickPdf = launchPdfPicker,
                                        onOpenScanner = { viewModel.openScanner() },
                                        onLoadSamplePdf = { viewModel.loadSamplePdf() },
                                        onRemoveDocument = { viewModel.removeDocument() }
                                    )
                                    LanguageAndTranslateCard(
                                        sourceLanguage = state.sourceLanguage,
                                        targetLanguage = state.targetLanguage,
                                        canTranslate = state.loadedDocument != null,
                                        isTranslating = isTranslating,
                                        totalPages = state.loadedDocument?.pageCount ?: 1,
                                        pageRangeStart = state.pageRangeStart,
                                        pageRangeEnd = state.pageRangeEnd,
                                        onSourceLanguageChange = viewModel::updateSourceLanguage,
                                        onTargetLanguageChange = viewModel::updateTargetLanguage,
                                        onPageRangeChange = viewModel::updatePageRange,
                                        onTranslateClick = { startTranslationWithAlertReady(false) }
                                    )
                                    TranslationProgressLogCard(
                                        status = state.translationStatus,
                                        logs = state.logs,
                                        onCancelTranslation = { viewModel.cancelTranslation() },
                                        onRetryTranslation = { startTranslationWithAlertReady(false) },
                                        onDismissError = { viewModel.dismissTranslationFailure() }
                                    )
                                }
                            }
                        }

                        StudioDestination.VOICE -> {
                            VoiceStudioPane(
                                state = voiceState,
                                customGlossary = state.glossaryText,
                                activeDocumentTranslatedText = state.currentTranslatedText,
                                activeDocumentTargetLanguage = state.targetLanguage,
                                canSaveCloudHistory = userAccount != null,
                                onModeSelected = voiceViewModel::setMode,
                                onLanguageAChange = voiceViewModel::setLanguageA,
                                onLanguageBChange = voiceViewModel::setLanguageB,
                                onSwapLanguages = voiceViewModel::swapLanguages,
                                onToneChange = voiceViewModel::setTranslationTone,
                                onAutoSpeakChange = voiceViewModel::setAutoSpeakTranslation,
                                onSpeechRateChange = voiceViewModel::setTtsSpeechRate,
                                onVoiceToneChange = voiceViewModel::setTtsVoiceTone,
                                onVoiceStyleChange = voiceViewModel::setTtsVoiceStyle,
                                onSttTranslateToggle = voiceViewModel::setSttTranslateEnabled,
                                onStartRecording = { side ->
                                    voiceViewModel.startRecording(
                                        speakerSide = side,
                                        customGlossary = state.glossaryText,
                                        engineMode = state.translationEngineMode,
                                        preserveNouns = state.preserveNouns
                                    )
                                },
                                onCancelRecording = voiceViewModel::cancelRecording,
                                onStopAndProcessRecording = {
                                    voiceViewModel.stopRecordingAndProcess(
                                        customGlossary = state.glossaryText,
                                        engineMode = state.translationEngineMode,
                                        preserveNouns = state.preserveNouns
                                    )
                                },
                                onPickAudioFile = launchAudioPicker,
                                onUpdateSttTranscript = voiceViewModel::updateSttTranscript,
                                onUpdateSttTranslatedText = voiceViewModel::updateSttTranslatedText,
                                onRetranslateSttText = { voiceViewModel.retranslateEditedSttTranscript(state.glossaryText, state.translationEngineMode, state.preserveNouns) },
                                onExportSttTxt = launchSaveVoiceTxt,
                                onClearConversation = voiceViewModel::clearConversation,
                                onClearSttResult = voiceViewModel::clearSttResult,
                                onUpdateTtsInput = voiceViewModel::updateTtsInputText,
                                onTtsLanguageChange = voiceViewModel::setTtsLanguage,
                                onTtsTranslateBeforeSpeakChange = voiceViewModel::setTtsTranslateBeforeSpeak,
                                onClearTtsInput = voiceViewModel::clearTtsInput,
                                onLoadDocumentTextToTts = { text, lang -> voiceViewModel.loadTextIntoTts(text, lang) },
                                onTranslateTtsAndSpeak = { voiceViewModel.translateTtsInputAndSpeak(state.glossaryText, state.translationEngineMode, state.preserveNouns) },
                                onConsumeAutoSpeakTts = voiceViewModel::consumePendingAutoSpeakTts,
                                onSaveAudioWavFile = launchSaveTtsAudioWav,
                                onShareAudioWavFile = launchShareTtsAudioWav,
                                onConsumeAutoSpeak = voiceViewModel::consumePendingAutoSpeak,
                                onSaveToCloudHistory = onSaveHistoryRecord,
                                onShowMessage = voiceViewModel::showTransientMessage,
                                onDismissFailure = voiceViewModel::dismissTranslationFailure
                            )
                        }

                        StudioDestination.PREVIEW -> {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (state.translationStatus is TranslationStatus.Translating ||
                                    state.translationStatus is TranslationStatus.Error
                                ) {
                                    TranslationProgressLogCard(
                                        status = state.translationStatus,
                                        logs = state.logs,
                                        onCancelTranslation = { viewModel.cancelTranslation() },
                                        onRetryTranslation = { startTranslationWithAlertReady(false) },
                                        onDismissError = { viewModel.dismissTranslationFailure() }
                                    )
                                }
                                Box(modifier = Modifier.weight(1f)) {
                                    PreviewStudioPane(
                                        loadedDocument = state.loadedDocument,
                                        currentPageIndex = state.currentPageIndex,
                                        originalBitmap = state.originalPageBitmap,
                                        translatedBitmap = state.translatedPageBitmap,
                                        preservedNouns = state.preservedNouns,
                                        previewMode = state.previewMode,
                                        zoomScale = state.zoomScale,
                                        translationStatus = state.translationStatus,
                                        exportedPdfFile = state.exportedPdfFile,
                                        onPreviewModeChange = viewModel::setPreviewMode,
                                        onPrevPage = { viewModel.goToPage(state.currentPageIndex - 1) },
                                        onNextPage = { viewModel.goToPage(state.currentPageIndex + 1) },
                                        onZoomIn = viewModel::zoomIn,
                                        onZoomOut = viewModel::zoomOut,
                                        onDownloadPdf = launchSaveExportedPdf,
                                        onSharePdf = launchShareExportedPdf,
                                        onLoadSamplePdf = { viewModel.loadSamplePdf() },
                                        onTranslateClick = { startTranslationWithAlertReady(false) },
                                        onOpenFullScreenTranslation = { isFullScreenReaderOpen = true }
                                    )
                                }
                            }
                        }

                        StudioDestination.HISTORY -> {
                            TranslationHistoryPane(
                                userAccount = userAccount,
                                historyState = historyState,
                                onOpenAuth = onOpenAuth,
                                onOpenScanner = { viewModel.openScanner() },
                                onRetry = onRetryHistory,
                                onDeleteRecord = onDeleteHistoryRecord,
                                onToggleFavorite = onToggleHistoryFavorite,
                                onShowMessage = viewModel::showTransientMessage
                            )
                        }
                    }
                }
            }
        }

        if (isFullScreenReaderOpen && state.loadedDocument != null) {
            FullScreenTranslatedReaderDialog(
                originalBitmap = state.originalPageBitmap,
                translatedBitmap = state.translatedPageBitmap,
                translatedText = state.currentTranslatedText,
                targetLanguageCode = state.targetLanguage,
                currentPageIndex = state.currentPageIndex,
                totalPages = state.loadedDocument?.pageCount ?: 1,
                exportedPdfFile = state.exportedPdfFile,
                isRetranslatingPage = state.isRetranslatingSinglePage,
                documentSummary = state.documentSummary,
                isGeneratingSummary = state.isGeneratingSummary,
                summaryError = state.summaryError,
                qaEntries = state.qaEntries,
                isAnsweringQuestion = state.isAnsweringQuestion,
                qaError = state.qaError,
                onTranslatedTextChange = viewModel::updateCurrentPageTranslatedText,
                onRetranslateCurrentPage = { viewModel.retranslateCurrentPage() },
                onGenerateSummary = { viewModel.generateDocumentSummary() },
                onAskQuestion = { q -> viewModel.askQuestionAboutDocument(q) },
                onExportTxt = launchExportTxt,
                onExportDoc = launchExportDoc,
                onPrevPage = { viewModel.goToPage(state.currentPageIndex - 1) },
                onNextPage = { viewModel.goToPage(state.currentPageIndex + 1) },
                onDownloadPdf = launchSaveExportedPdf,
                onSharePdf = launchShareExportedPdf,
                onDismiss = { isFullScreenReaderOpen = false }
            )
        }

        if (state.isScannerOpen) {
            ScannerModalDialog(
                pages = state.scannerPages,
                selectedIndex = state.selectedScanIndex,
                activeFilter = state.activeScanFilter,
                targetLanguageCode = state.targetLanguage,
                isDeviceOnline = state.isDeviceOnline,
                hasGeminiQuotaRemaining = !state.dailyQuota.isDepleted,
                isCompiling = state.isCompilingScanPdf,
                isProcessingCapture = state.isProcessingScanCapture,
                scannerErrorMessage = state.scannerErrorMessage,
                onClearScannerError = { viewModel.clearScannerError() },
                onClose = { viewModel.closeScanner() },
                onCaptureAndAutoTranslate = { bmp -> viewModel.captureAndAutoTranslate(bmp) },
                onImportGalleryAndAutoTranslate = { uris -> viewModel.importGalleryImagesAndAutoTranslate(uris) },
                onCaptureBitmap = { bmp -> viewModel.addScannedBitmap(bmp) },
                onImportGalleryUris = { uris -> viewModel.importGalleryImages(uris) },
                onSelectPage = { idx -> viewModel.selectScanPage(idx) },
                onFilterSelected = { filter -> viewModel.setScanFilter(filter) },
                onRotateSelected = { delta -> viewModel.rotateSelectedScan(delta) },
                onCropSelected = { l, t, r, b -> viewModel.cropSelectedScan(l, t, r, b) },
                onMovePage = { idx, delta -> viewModel.moveScanPage(idx, delta) },
                onRemovePage = { idx -> viewModel.removeScanPage(idx) },
                onClearAll = { viewModel.clearScanPages() },
                onCompilePdf = { viewModel.compileScannedPagesToPdf(autoTranslate = true) }
            )
        }
    }
}
