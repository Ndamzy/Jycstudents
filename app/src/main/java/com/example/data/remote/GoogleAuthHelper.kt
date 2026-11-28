package com.example.data.remote

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.data.model.JyCatalogDefaults
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

object GoogleAuthHelper {
  private const val TAG = "GoogleAuthHelper"

  fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
  ) {
    if (Firebase.auth.currentUser != null) {
      onAuthSuccess()
      return
    }
    val clientId =
      try {
        context.getString(R.string.default_web_client_id)
      } catch (e: Exception) {
        Log.w(TAG, "default_web_client_id unavailable: ${e.message}")
        onUnauthenticated()
        return
      }

    val googleIdOption =
      GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()

    val request = GetCredentialRequest.Builder().addCredentialOption(googleIdOption).build()

    scope.launch {
      try {
        val result = credentialManager.getCredential(context, request)
        val credential = result.credential
        if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
          val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
          val authCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
          Firebase.auth.signInWithCredential(authCredential).await()
          onAuthSuccess()
        } else {
          onUnauthenticated()
        }
      } catch (e: NoCredentialException) {
        Log.d(TAG, "No authorized Google credentials cached for silent sign-in")
        onUnauthenticated()
      } catch (e: Exception) {
        Log.w(TAG, "Silent auto sign-in skipped: ${e.message}")
        onUnauthenticated()
      }
    }
  }

  fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    onAuthCancelled: () -> Unit = {},
  ) {
    val clientId =
      try {
        context.getString(R.string.default_web_client_id)
      } catch (e: Exception) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
        return
      }

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder().addCredentialOption(signInOption).build()

    scope.launch {
      try {
        val activity = context as? Activity ?: throw IllegalStateException("Activity context required for Google Sign-In")
        val result = credentialManager.getCredential(activity, request)
        val credential = result.credential
        if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
          val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
          val authCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
          Firebase.auth.signInWithCredential(authCredential).await()
          onAuthSuccess()
        } else {
          onAuthError("Unexpected credential type received from Google Sign-In.")
        }
      } catch (e: GetCredentialCancellationException) {
        Log.w(TAG, "Google Sign-In cancelled or dismissed: ${e.message}", e)
        onAuthCancelled()
      } catch (e: Exception) {
        Log.e(TAG, "Google Sign-In failed", e)
        onAuthError(e.localizedMessage ?: "Google Sign-In failed. Please try again.")
      }
    }
  }

  /**
   * Temporarily authenticates the owner via Google Sign-In strictly to obtain a fresh, verified
   * Firebase ID token for administrator password recovery or one-time initial setup, then
   * immediately clears the Google FirebaseAuth session so non-custom sessions cannot linger.
   */
  suspend fun obtainOwnerGoogleFirebaseIdToken(
    context: Context,
    credentialManager: CredentialManager,
  ): Result<String> {
    val clientId =
      try {
        context.getString(R.string.default_web_client_id)
      } catch (e: Exception) {
        return Result.failure(
          IllegalStateException("Google Sign-In configuration missing: default_web_client_id not found", e)
        )
      }
    val activity =
      context as? Activity
        ?: return Result.failure(IllegalStateException("Activity context required for owner Google verification."))
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder().addCredentialOption(signInOption).build()

    AdminAuthClient.setLoginInProgress(true)
    return try {
      val result = credentialManager.getCredential(activity, request)
      val credential = result.credential
      if (credential !is CustomCredential || credential.type != TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        return Result.failure(IllegalStateException("Unexpected credential type received from Google Sign-In."))
      }
      val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
      val authCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
      Firebase.auth.signInWithCredential(authCredential).await()
      val user =
        Firebase.auth.currentUser
          ?: return Result.failure(IllegalStateException("Google verification did not establish a user."))
      if (
        !JyCatalogDefaults.isOwnerAdminIdentity(
          uid = user.uid,
          email = user.email,
          emailVerified = user.isEmailVerified,
        )
      ) {
        return Result.failure(
          SecurityException(
            "Access denied. Owner verification requires ${JyCatalogDefaults.OWNER_ADMIN_EMAIL}."
          )
        )
      }
      val token = user.getIdToken(true).await().token.orEmpty()
      if (token.isBlank()) {
        Result.failure(IllegalStateException("Unable to obtain owner Firebase ID token."))
      } else {
        Result.success(token)
      }
    } catch (e: GetCredentialCancellationException) {
      Result.failure(IllegalStateException("Owner Google verification was cancelled.", e))
    } catch (e: Exception) {
      Result.failure(e)
    } finally {
      withContext(NonCancellable) {
        runCatching { credentialManager.clearCredentialState(ClearCredentialStateRequest()) }
        runCatching { Firebase.auth.signOut() }
        AdminAuthClient.setLoginInProgress(false)
      }
    }
  }

  fun signOut(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {},
  ) {
    scope.launch {
      withContext(NonCancellable) {
        try {
          credentialManager.clearCredentialState(ClearCredentialStateRequest())
        } catch (e: Exception) {
          Log.w(TAG, "Failed to clear credential state: ${e.message}")
        } finally {
          Firebase.auth.signOut()
          onSignOutComplete()
        }
      }
    }
  }
}
