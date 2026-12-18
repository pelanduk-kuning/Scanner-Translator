package com.example.data

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed class ClientSetupUiState {
    object Idle : ClientSetupUiState()

    data class Loading(val message: String) : ClientSetupUiState()

    data class RulesNotReady(
        val config: ClientFirebaseConfig,
        val secondaryUid: String,
        val reason: String,
        val email: String,
        val fullName: String,
        val organization: String?
    ) : ClientSetupUiState()

    data class Success(
        val config: ClientFirebaseConfig,
        val secondaryUid: String,
        val email: String,
        val needsEmailVerification: Boolean
    ) : ClientSetupUiState()

    data class Error(
        val message: String,
        val requiresUserAction: Boolean = true
    ) : ClientSetupUiState()
}

class ClientSetupViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow<ClientSetupUiState>(ClientSetupUiState.Idle)
    val uiState: StateFlow<ClientSetupUiState> = _uiState.asStateFlow()

    private val _parsedConfig = MutableStateFlow<ClientFirebaseConfig?>(null)
    val parsedConfig: StateFlow<ClientFirebaseConfig?> = _parsedConfig.asStateFlow()

    private fun readClipboardText(context: Context): String? {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return null
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        return clip.getItemAt(0)?.coerceToText(context)?.toString()
    }

    fun pasteConfigFromClipboard() {
        val context = getApplication<Application>()
        val rawText = readClipboardText(context)

        when (val result = ClientFirestoreManager.parseJsonConfig(rawText)) {
            is ConfigParseResult.Valid -> {
                _parsedConfig.value = result.config
                _uiState.value = ClientSetupUiState.Idle
            }
            is ConfigParseResult.Invalid -> {
                _parsedConfig.value = null
                _uiState.value = ClientSetupUiState.Error(
                    message = result.reason,
                    requiresUserAction = true
                )
            }
        }
    }

    fun registerWithClientConfig(
        email: String,
        password: String,
        fullName: String,
        preferredTargetLanguage: String = "id",
        organization: String? = null
    ) {
        val context = getApplication<Application>()

        val activeConfig = _parsedConfig.value ?: run {
            val rawText = readClipboardText(context)
            when (val parsed = ClientFirestoreManager.parseJsonConfig(rawText)) {
                is ConfigParseResult.Valid -> {
                    _parsedConfig.value = parsed.config
                    parsed.config
                }
                is ConfigParseResult.Invalid -> {
                    _uiState.value = ClientSetupUiState.Error(parsed.reason, requiresUserAction = true)
                    return
                }
            }
        }

        _uiState.value = ClientSetupUiState.Loading(
            "Mendaftarkan akun & menguji Firestore di ${activeConfig.projectId}..."
        )

        viewModelScope.launch {
            when (
                val result = ClientRegistrationManager.registerInClientProject(
                    context = context,
                    config = activeConfig,
                    email = email,
                    password = password,
                    fullName = fullName,
                    preferredTargetLanguage = preferredTargetLanguage,
                    organization = organization,
                    sendVerificationEmail = true
                )
            ) {
                is ClientRegistrationResult.Success -> {
                    _uiState.value = ClientSetupUiState.Success(
                        config = result.config,
                        secondaryUid = result.secondaryUid,
                        email = result.email,
                        needsEmailVerification = result.needsEmailVerification
                    )
                }

                is ClientRegistrationResult.RulesNotReady -> {
                    _uiState.value = ClientSetupUiState.RulesNotReady(
                        config = result.config,
                        secondaryUid = result.secondaryUid,
                        reason = result.reason,
                        email = email.trim(),
                        fullName = fullName.trim(),
                        organization = organization?.trim()?.ifEmpty { null }
                    )
                }

                is ClientRegistrationResult.Failure -> {
                    _uiState.value = ClientSetupUiState.Error(
                        message = result.reason,
                        requiresUserAction = result.requiresUserAction
                    )
                }
            }
        }
    }

    fun recheckRulesAndCompleteSetup(preferredTargetLanguage: String = "id") {
        val current = _uiState.value
        if (current !is ClientSetupUiState.RulesNotReady) return

        val context = getApplication<Application>()
        _uiState.value = ClientSetupUiState.Loading("Memverifikasi firestore.rules & menyelesaikan setup...")

        viewModelScope.launch {
            when (
                val result = ClientRegistrationManager.completeSetupAfterRulesInstalled(
                    context = context,
                    config = current.config,
                    secondaryUid = current.secondaryUid,
                    email = current.email,
                    fullName = current.fullName,
                    preferredTargetLanguage = preferredTargetLanguage,
                    organization = current.organization
                )
            ) {
                is ClientRegistrationResult.Success -> {
                    _uiState.value = ClientSetupUiState.Success(
                        config = result.config,
                        secondaryUid = result.secondaryUid,
                        email = result.email,
                        needsEmailVerification = result.needsEmailVerification
                    )
                }

                is ClientRegistrationResult.RulesNotReady -> {
                    _uiState.value = current.copy(reason = result.reason)
                }

                is ClientRegistrationResult.Failure -> {
                    _uiState.value = ClientSetupUiState.Error(
                        message = result.reason,
                        requiresUserAction = result.requiresUserAction
                    )
                }
            }
        }
    }

    fun resetErrorOrState() {
        _uiState.value = ClientSetupUiState.Idle
    }
}
