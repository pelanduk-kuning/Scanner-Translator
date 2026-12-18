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
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuthException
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

data class VerifiedGoogleProfile(
    val uid: String,
    val email: String,
    val displayName: String,
    val photoUrl: String?
)

private const val AUTH_TAG = "Auth"

@Volatile
private var cachedGoogleProfile: VerifiedGoogleProfile? = null

fun lastVerifiedGoogleProfile(uid: String): VerifiedGoogleProfile? {
    return cachedGoogleProfile?.takeIf { it.uid == uid }
}

private tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun resolveWebClientId(context: Context): String? {
    val webClientId = runCatching {
        context.getString(R.string.default_web_client_id).trim()
    }.getOrNull()
    return webClientId?.takeIf { it.isNotBlank() && !it.startsWith("000000000000-") }
}

suspend fun attemptAutoGoogleSignIn(context: Context): Boolean {
    if (Firebase.auth.currentUser != null) return true
    val activity = context.findActivity() ?: return false
    val webClientId = resolveWebClientId(activity) ?: return false

    val credentialManager = CredentialManager.create(activity)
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
            context = activity
        )
        exchangeCredentialWithFirebase(result.credential)
        true
    } catch (e: GetCredentialCancellationException) {
        Log.w(AUTH_TAG, "Silent Google Sign-In cancelled or dismissed: ${e.message}", e)
        false
    } catch (e: CancellationException) {
        throw e
    } catch (_: NoCredentialException) {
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
    val activity = context.findActivity()
        ?: return GoogleAuthOutcome.Failure("Layar tidak siap untuk membuka pendaftaran akun Gmail.")
    val webClientId = resolveWebClientId(activity)
        ?: return GoogleAuthOutcome.Failure("Konfigurasi masuk Google belum tersedia pada aplikasi.")

    val credentialManager = CredentialManager.create(activity)
    val signInWithGoogleOption = GetSignInWithGoogleOption.Builder(serverClientId = webClientId)
        .build()

    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInWithGoogleOption)
        .build()

    return try {
        val result = credentialManager.getCredential(
            request = request,
            context = activity
        )
        exchangeCredentialWithFirebase(result.credential)
        GoogleAuthOutcome.Success
    } catch (e: GetCredentialCancellationException) {
        Log.w(AUTH_TAG, "Google Sign-In cancelled or dismissed: ${e.message}", e)
        GoogleAuthOutcome.Cancelled
    } catch (e: CancellationException) {
        throw e
    } catch (e: NoCredentialException) {
        Log.w(AUTH_TAG, "No Google account found on device", e)
        GoogleAuthOutcome.Failure(
            "Tidak ada akun Gmail yang ditemukan di perangkat ini. Silakan tambahkan akun Google di Pengaturan Android."
        )
    } catch (e: GoogleIdTokenParsingException) {
        Log.e(AUTH_TAG, "Failed to parse Google ID token", e)
        GoogleAuthOutcome.Failure("Token akun Google tidak valid. Silakan coba masuk kembali.")
    } catch (e: GetCredentialException) {
        Log.e(AUTH_TAG, "Google Sign-In credential error: ${e.type} - ${e.errorMessage}", e)
        GoogleAuthOutcome.Failure(
            "Gagal terhubung ke akun Google: ${e.errorMessage ?: e.message ?: "periksa koneksi dan Google Play Services."}"
        )
    } catch (e: FirebaseAuthException) {
        Log.e(AUTH_TAG, "Firebase Auth Google sign-in error (${e.errorCode})", e)
        GoogleAuthOutcome.Failure(
            "Autentikasi akun Gmail gagal (${e.errorCode}). Periksa koneksi internet Anda lalu coba lagi."
        )
    } catch (e: Exception) {
        Log.e(AUTH_TAG, "Firebase Auth Google sign-in error", e)
        GoogleAuthOutcome.Failure(
            "Gagal masuk dengan akun Gmail: ${e.localizedMessage ?: "periksa koneksi internet Anda."}"
        )
    }
}

suspend fun signOutGoogleAccount(context: Context) {
    val appContext = context.applicationContext
    withContext(NonCancellable) {
        cachedGoogleProfile = null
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
 * account chooser so the user can seamlessly switch to or register another Gmail account.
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
        val authResult = Firebase.auth.signInWithCredential(firebaseCredential).await()
        val signedInUser = authResult.user ?: Firebase.auth.currentUser
        if (signedInUser != null) {
            val resolvedEmail = signedInUser.email?.takeIf { it.isNotBlank() }
                ?: googleIdTokenCredential.id.takeIf { it.contains("@") }
                ?: signedInUser.providerData.firstNotNullOfOrNull { it.email?.takeIf { e -> e.isNotBlank() } }
                ?: ""
            val resolvedName = signedInUser.displayName?.takeIf { it.isNotBlank() }
                ?: googleIdTokenCredential.displayName?.takeIf { it.isNotBlank() }
                ?: signedInUser.providerData.firstNotNullOfOrNull { it.displayName?.takeIf { n -> n.isNotBlank() } }
                ?: ""
            val resolvedPhoto = signedInUser.photoUrl?.toString()
                ?: googleIdTokenCredential.profilePictureUri?.toString()
                ?: signedInUser.providerData.firstNotNullOfOrNull { it.photoUrl?.toString() }
            cachedGoogleProfile = VerifiedGoogleProfile(
                uid = signedInUser.uid,
                email = resolvedEmail.trim(),
                displayName = resolvedName.trim(),
                photoUrl = resolvedPhoto
            )
        }
    } else {
        throw IllegalStateException("Tipe kredensial Google tidak dikenali.")
    }
}
