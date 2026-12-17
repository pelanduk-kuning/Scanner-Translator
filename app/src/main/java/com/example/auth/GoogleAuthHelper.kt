package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed interface GoogleAuthOutcome {
    data object Success : GoogleAuthOutcome
    data object Cancelled : GoogleAuthOutcome
    data class Failure(val message: String) : GoogleAuthOutcome
}

private const val AUTH_TAG = "GoogleAuthHelper"

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

suspend fun attemptAutoGoogleSignIn(context: Context): Boolean {
    if (Firebase.auth.currentUser != null) return true
    val activityContext: Context = context.findActivity() ?: context
    val webClientId = activityContext.getString(R.string.default_web_client_id)
    if (webClientId.isBlank()) return false

    val credentialManager = CredentialManager.create(activityContext)
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(webClientId)
        .setAutoSelectEnabled(true)
        .build()

    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    return try {
        val result = credentialManager.getCredential(
            request = request,
            context = activityContext
        )
        exchangeCredentialWithFirebase(result.credential)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: NoCredentialException) {
        false
    } catch (_: GetCredentialCancellationException) {
        false
    } catch (e: GetCredentialException) {
        Log.d(AUTH_TAG, "Silent Google Sign-In unavailable: ${e.message}")
        false
    } catch (e: Exception) {
        Log.d(AUTH_TAG, "Silent Google Sign-In skipped: ${e.message}")
        false
    }
}

suspend fun signInWithGoogleInteractive(context: Context): GoogleAuthOutcome {
    val activityContext: Context = context.findActivity()
        ?: return GoogleAuthOutcome.Failure("Aktivitas layar tidak tersedia untuk Google Sign-In.")
    val webClientId = activityContext.getString(R.string.default_web_client_id)
    if (webClientId.isBlank()) {
        return GoogleAuthOutcome.Failure("Konfigurasi Google Sign-In belum tersedia.")
    }

    val credentialManager = CredentialManager.create(activityContext)
    val signInWithGoogleOption = GetSignInWithGoogleOption.Builder(webClientId)
        .build()

    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInWithGoogleOption)
        .build()

    return try {
        val result = credentialManager.getCredential(
            request = request,
            context = activityContext
        )
        exchangeCredentialWithFirebase(result.credential)
        GoogleAuthOutcome.Success
    } catch (e: CancellationException) {
        throw e
    } catch (e: GetCredentialCancellationException) {
        Log.w(AUTH_TAG, "Google Sign-In cancelled by user", e)
        GoogleAuthOutcome.Cancelled
    } catch (e: NoCredentialException) {
        Log.w(AUTH_TAG, "No Google account found on device", e)
        GoogleAuthOutcome.Failure(
            "Tidak ada akun Google yang ditemukan di perangkat ini. Silakan tambahkan akun Gmail di Pengaturan Android."
        )
    } catch (e: GetCredentialException) {
        Log.e(AUTH_TAG, "Google Sign-In credential error", e)
        GoogleAuthOutcome.Failure(
            "Gagal terhubung ke Google Sign-In: ${e.errorMessage ?: e.message ?: "kesalahan tidak diketahui"}"
        )
    } catch (e: Exception) {
        Log.e(AUTH_TAG, "Firebase Auth Google sign-in error", e)
        GoogleAuthOutcome.Failure(
            "Gagal masuk dengan akun Google: ${e.localizedMessage ?: "periksa koneksi internet Anda."}"
        )
    }
}

suspend fun signOutGoogleAccount(context: Context) {
    val appContext = context.applicationContext
    withContext(NonCancellable) {
        runCatching {
            val credentialManager = CredentialManager.create(appContext)
            credentialManager.clearCredentialState(ClearCredentialStateRequest())
        }.onFailure { e ->
            Log.w(AUTH_TAG, "Failed to clear Credential Manager state", e)
        }
        Firebase.auth.signOut()
    }
}

/**
 * Clears any auto-selected Credential Manager state and opens the interactive Google Sign-In
 * account chooser so the user can seamlessly switch to or register another Google Mail account.
 * Keeps the existing Firebase Auth session intact if the user cancels the account chooser.
 */
suspend fun switchGoogleAccountInteractive(context: Context): GoogleAuthOutcome {
    val appContext = context.applicationContext
    runCatching {
        val credentialManager = CredentialManager.create(appContext)
        credentialManager.clearCredentialState(ClearCredentialStateRequest())
    }.onFailure { e ->
        Log.w(AUTH_TAG, "Could not clear credential state before switching Google account", e)
    }
    return signInWithGoogleInteractive(context)
}

private suspend fun exchangeCredentialWithFirebase(credential: Credential) {
    if (credential is CustomCredential &&
        credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
    ) {
        val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
        val firebaseCredential = GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
        Firebase.auth.signInWithCredential(firebaseCredential).await()
    } else {
        throw IllegalStateException("Tipe kredensial Google tidak dikenali.")
    }
}
