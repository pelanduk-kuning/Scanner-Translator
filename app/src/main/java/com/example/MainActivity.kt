package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Preview
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.ui.draw.drawBehind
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.signOutGoogleAccount
import com.example.data.UserAccountRepository
import com.example.model.StudioDestination
import com.example.model.TranslationStatus
import com.example.model.UserAccount
import com.example.security.configureAppCheck
import com.example.ui.auth.AccountLoadingOrErrorScreen
import com.example.ui.auth.CompleteRegistrationScreen
import com.example.ui.auth.GoogleAuthScreen
import com.example.ui.auth.UserProfileDialog
import com.example.ui.components.FullScreenTranslatedReaderDialog
import com.example.ui.components.LanguageGlossaryCard
import com.example.ui.components.PreservationRulesCard
import com.example.ui.components.PreviewStudioPane
import com.example.ui.components.StudioHeroBanner
import com.example.ui.components.TranslationProgressLogCard
import com.example.ui.components.UploadPdfCard
import com.example.ui.scanner.ScannerModalDialog
import com.example.ui.theme.PdfTranslatorTheme
import com.example.ui.theme.StudioAmberBright
import com.example.ui.theme.StudioIndigo
import com.example.ui.theme.StudioIndigoDeep
import com.example.ui.theme.StudioSky
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.StudioViolet
import com.example.viewmodel.AccountUiState
import com.example.viewmodel.AccountViewModel
import com.example.viewmodel.TranslatorViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before UI or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            PdfTranslatorTheme {
                ScannerTranslatorRoot()
            }
        }
    }
}

@Composable
private fun ScannerTranslatorRoot() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var showAuthScreen by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
            if (auth.currentUser != null) {
                showAuthScreen = false
            }
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    val signedInUser = currentUser
    when {
        signedInUser != null -> {
            key(signedInUser.uid) {
                AuthenticatedStudioHost(user = signedInUser)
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
                onOpenAuth = { showAuthScreen = true }
            )
        }
    }
}

@Composable
private fun AuthenticatedStudioHost(
    user: FirebaseUser
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val repository = remember(appContext) { UserAccountRepository(appContext) }

    val resolvedEmail = user.email?.takeIf { it.isNotBlank() }
        ?: user.providerData.firstNotNullOfOrNull { it.email?.takeIf { e -> e.isNotBlank() } }.orEmpty()
    val resolvedDisplayName = user.displayName?.takeIf { it.isNotBlank() }
        ?: user.providerData.firstNotNullOfOrNull { it.displayName?.takeIf { n -> n.isNotBlank() } }.orEmpty()
    val resolvedPhotoUrl = user.photoUrl?.toString()
        ?: user.providerData.firstNotNullOfOrNull { it.photoUrl?.toString() }

    val accountViewModel: AccountViewModel = viewModel(
        key = "account_${user.uid}",
        factory = viewModelFactory {
            initializer {
                AccountViewModel(
                    userId = user.uid,
                    authEmail = resolvedEmail,
                    authDisplayName = resolvedDisplayName,
                    authPhotoUrl = resolvedPhotoUrl,
                    repository = repository
                )
            }
        }
    )

    val accountState by accountViewModel.accountState.collectAsStateWithLifecycle()
    val isSaving by accountViewModel.isSaving.collectAsStateWithLifecycle()
    val actionError by accountViewModel.actionError.collectAsStateWithLifecycle()
    val actionSuccess by accountViewModel.actionSuccess.collectAsStateWithLifecycle()

    var showProfileDialog by rememberSaveable { mutableStateOf(false) }

    val handleSignOut: () -> Unit = {
        showProfileDialog = false
        scope.launch {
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
                email = state.email,
                suggestedName = state.suggestedName,
                isSaving = isSaving,
                errorMessage = actionError,
                onSubmitRegistration = { fullName, organization, preferredLanguage ->
                    accountViewModel.completeRegistration(
                        fullName = fullName,
                        organization = organization,
                        preferredTargetLanguage = preferredLanguage
                    )
                },
                onSignOut = handleSignOut
            )
        }

        is AccountUiState.Ready -> {
            val translatorViewModel: TranslatorViewModel = viewModel(key = "translator_${user.uid}")
            var appliedPreferredLanguage by rememberSaveable(user.uid) { mutableStateOf(false) }

            LaunchedEffect(state.account.preferredTargetLanguage) {
                if (!appliedPreferredLanguage && state.account.preferredTargetLanguage.isNotBlank()) {
                    translatorViewModel.updateTargetLanguage(state.account.preferredTargetLanguage)
                    appliedPreferredLanguage = true
                }
            }

            PdfTranslatorApp(
                viewModel = translatorViewModel,
                userAccount = state.account,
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
fun PdfTranslatorApp(
    viewModel: TranslatorViewModel = viewModel(),
    userAccount: UserAccount? = null,
    accountFeedbackMessage: String? = null,
    onConsumeAccountFeedback: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onOpenAuth: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var isFullScreenReaderOpen by rememberSaveable { mutableStateOf(false) }
    var lastAutoOpenedTranslationKey by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(state.translationStatus, state.translatedPageBitmap) {
        val status = state.translationStatus
        if (status is TranslationStatus.Completed && state.translatedPageBitmap != null) {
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

    LaunchedEffect(state.userMessage) {
        val msg = state.userMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeUserMessage()
        }
    }

    LaunchedEffect(accountFeedbackMessage) {
        if (!accountFeedbackMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(accountFeedbackMessage)
            onConsumeAccountFeedback()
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

    val isDark = isSystemInDarkTheme()
    val ambientAlpha = if (isDark) 0.16f else 0.14f

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(StudioIndigo.copy(alpha = ambientAlpha), Color.Transparent),
                        center = Offset(size.width * 0.1f, size.height * 0.08f),
                        radius = size.width * 0.72f
                    ),
                    radius = size.width * 0.72f,
                    center = Offset(size.width * 0.1f, size.height * 0.08f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(StudioTeal.copy(alpha = ambientAlpha), Color.Transparent),
                        center = Offset(size.width * 0.92f, size.height * 0.28f),
                        radius = size.width * 0.65f
                    ),
                    radius = size.width * 0.65f,
                    center = Offset(size.width * 0.92f, size.height * 0.28f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(StudioAmberBright.copy(alpha = ambientAlpha * 0.7f), Color.Transparent),
                        center = Offset(size.width * 0.2f, size.height * 0.85f),
                        radius = size.width * 0.6f
                    ),
                    radius = size.width * 0.6f,
                    center = Offset(size.width * 0.2f, size.height * 0.85f)
                )
            }
    ) {
        val isWideScreen = maxWidth >= 840.dp

        if (!isWideScreen && state.activeDestination == StudioDestination.PREVIEW) {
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
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        Brush.linearGradient(
                                            colors = listOf(StudioIndigoDeep, StudioViolet, StudioTeal)
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Translate,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "Scanner Translator",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = userAccount?.email?.ifBlank { null }
                                        ?: "Studio Terjemahan Presisi • Gemini AI",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        Surface(
                            shape = CircleShape,
                            color = Color.Transparent,
                            onClick = { viewModel.openScanner() },
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .heightIn(min = 38.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(listOf(StudioTeal, StudioSky))
                                )
                                .testTag("topbar_scan_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DocumentScanner,
                                    contentDescription = "Buka scanner dokumen",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Scan",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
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
                                    .semantics { contentDescription = "Buka profil akun Google" }
                                    .testTag("topbar_account_button")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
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
                            }
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                onClick = onOpenAuth,
                                modifier = Modifier
                                    .padding(end = 10.dp)
                                    .heightIn(min = 38.dp)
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
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        StudioHeroBanner(
                            loadedDocument = state.loadedDocument,
                            isBusy = isTranslating || isLoadingDoc,
                            onPickPdf = launchPdfPicker,
                            onOpenScanner = { viewModel.openScanner() },
                            onLoadSamplePdf = { viewModel.loadSamplePdf() }
                        )
                        UploadPdfCard(
                            loadedDocument = state.loadedDocument,
                            isLoadingDocument = isLoadingDoc,
                            isTranslating = isTranslating,
                            onPickPdf = launchPdfPicker,
                            onOpenScanner = { viewModel.openScanner() },
                            onLoadSamplePdf = { viewModel.loadSamplePdf() },
                            onRemoveDocument = { viewModel.removeDocument() }
                        )
                        LanguageGlossaryCard(
                            sourceLanguage = state.sourceLanguage,
                            targetLanguage = state.targetLanguage,
                            glossaryText = state.glossaryText,
                            onSourceLanguageChange = viewModel::updateSourceLanguage,
                            onTargetLanguageChange = viewModel::updateTargetLanguage,
                            onGlossaryTextChange = viewModel::updateGlossaryText
                        )
                        PreservationRulesCard(
                            preserveNouns = state.preserveNouns,
                            preserveLayout = state.preserveLayout,
                            preserveTypography = state.preserveTypography,
                            canTranslate = state.loadedDocument != null,
                            isTranslating = isTranslating,
                            onPreserveNounsChange = viewModel::setPreserveNouns,
                            onPreserveLayoutChange = viewModel::setPreserveLayout,
                            onPreserveTypographyChange = viewModel::setPreserveTypography,
                            onTranslateClick = { viewModel.translateDocument() }
                        )
                        TranslationProgressLogCard(
                            status = state.translationStatus,
                            logs = state.logs,
                            onCancelTranslation = { viewModel.cancelTranslation() }
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(0.62f)
                            .fillMaxHeight()
                    ) {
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
                            onTranslateClick = { viewModel.translateDocument() },
                            onOpenFullScreenTranslation = { isFullScreenReaderOpen = true }
                        )
                    }
                }
            } else {
                // Compact Mobile Single-Pane with Bottom Navigation
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    when (state.activeDestination) {
                        StudioDestination.SETUP -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                StudioHeroBanner(
                                    loadedDocument = state.loadedDocument,
                                    isBusy = isTranslating || isLoadingDoc,
                                    onPickPdf = launchPdfPicker,
                                    onOpenScanner = { viewModel.openScanner() },
                                    onLoadSamplePdf = { viewModel.loadSamplePdf() }
                                )
                                UploadPdfCard(
                                    loadedDocument = state.loadedDocument,
                                    isLoadingDocument = isLoadingDoc,
                                    isTranslating = isTranslating,
                                    onPickPdf = launchPdfPicker,
                                    onOpenScanner = { viewModel.openScanner() },
                                    onLoadSamplePdf = { viewModel.loadSamplePdf() },
                                    onRemoveDocument = { viewModel.removeDocument() }
                                )
                                LanguageGlossaryCard(
                                    sourceLanguage = state.sourceLanguage,
                                    targetLanguage = state.targetLanguage,
                                    glossaryText = state.glossaryText,
                                    onSourceLanguageChange = viewModel::updateSourceLanguage,
                                    onTargetLanguageChange = viewModel::updateTargetLanguage,
                                    onGlossaryTextChange = viewModel::updateGlossaryText
                                )
                                PreservationRulesCard(
                                    preserveNouns = state.preserveNouns,
                                    preserveLayout = state.preserveLayout,
                                    preserveTypography = state.preserveTypography,
                                    canTranslate = state.loadedDocument != null,
                                    isTranslating = isTranslating,
                                    onPreserveNounsChange = viewModel::setPreserveNouns,
                                    onPreserveLayoutChange = viewModel::setPreserveLayout,
                                    onPreserveTypographyChange = viewModel::setPreserveTypography,
                                    onTranslateClick = { viewModel.translateDocument() }
                                )
                                TranslationProgressLogCard(
                                    status = state.translationStatus,
                                    logs = state.logs,
                                    onCancelTranslation = { viewModel.cancelTranslation() }
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                            }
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
                                        onCancelTranslation = { viewModel.cancelTranslation() }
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
                                        onTranslateClick = { viewModel.translateDocument() },
                                        onOpenFullScreenTranslation = { isFullScreenReaderOpen = true }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val fullScreenTranslatedBitmap = state.translatedPageBitmap
        if (isFullScreenReaderOpen && fullScreenTranslatedBitmap != null) {
            FullScreenTranslatedReaderDialog(
                originalBitmap = state.originalPageBitmap,
                translatedBitmap = fullScreenTranslatedBitmap,
                currentPageIndex = state.currentPageIndex,
                totalPages = state.loadedDocument?.pageCount ?: 1,
                exportedPdfFile = state.exportedPdfFile,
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
                isCompiling = state.isCompilingScanPdf,
                isProcessingCapture = state.isProcessingScanCapture,
                onClose = { viewModel.closeScanner() },
                onCaptureAndAutoTranslate = { bmp -> viewModel.captureAndAutoTranslate(bmp) },
                onImportGalleryAndAutoTranslate = { uris -> viewModel.importGalleryImagesAndAutoTranslate(uris) },
                onCaptureBitmap = { bmp -> viewModel.addScannedBitmap(bmp) },
                onImportGalleryUris = { uris -> viewModel.importGalleryImages(uris) },
                onSelectPage = { idx -> viewModel.selectScanPage(idx) },
                onFilterSelected = { filter -> viewModel.setScanFilter(filter) },
                onRotateSelected = { delta -> viewModel.rotateSelectedScan(delta) },
                onMovePage = { idx, delta -> viewModel.moveScanPage(idx, delta) },
                onRemovePage = { idx -> viewModel.removeScanPage(idx) },
                onClearAll = { viewModel.clearScanPages() },
                onCompilePdf = { viewModel.compileScannedPagesToPdf(autoTranslate = true) }
            )
        }
    }
}
