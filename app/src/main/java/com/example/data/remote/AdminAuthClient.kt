package com.example.data.remote

import android.app.Activity
import android.os.Build
import androidx.annotation.VisibleForTesting
import com.example.BuildConfig
import com.example.data.model.JyCatalogDefaults
import com.google.firebase.Firebase
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.auth
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

data class AdminSessionState(
  val sessionToken: String = "",
  val csrfToken: String = "",
  val expiresAtMs: Long = 0L,
  val inactivityTimeoutMs: Long = DEFAULT_INACTIVITY_TIMEOUT_MS,
  val lastActivityAtMs: Long = 0L,
  val sessionVersion: Int = 0,
  val authenticated: Boolean = false,
) {
  companion object {
    const val DEFAULT_INACTIVITY_TIMEOUT_MS = 30 * 60 * 1000L
  }
}

sealed interface AdminAuthResult {
  data class Success(
    val uid: String,
    val expiresAtMs: Long,
    val phoneNumber: String = JyCatalogDefaults.OWNER_ADMIN_PHONE_LOCAL,
  ) : AdminAuthResult

  data class SetupRequired(val message: String) : AdminAuthResult

  data class ServiceUnavailable(val message: String) : AdminAuthResult

  data class LockedOut(val message: String, val retryAfterSeconds: Long) : AdminAuthResult

  data class Failed(val message: String) : AdminAuthResult
}

sealed interface PhoneOtpSendResult {
  data class CodeSent(
    val verificationId: String,
    val resendToken: PhoneAuthProvider.ForceResendingToken?,
  ) : PhoneOtpSendResult

  data class AutoVerifiedCredential(val credential: PhoneAuthCredential) : PhoneOtpSendResult

  data class Failed(val message: String) : PhoneOtpSendResult
}

object AdminAuthClient {
  private val httpClient = OkHttpClient()

  @VisibleForTesting
  internal var allowDebugDirectSessionForTests: Boolean = false

  @VisibleForTesting
  internal var httpClientOverride: OkHttpClient? = null

  @VisibleForTesting
  internal var endpointOverride: String? = null

  private val _sessionState = MutableStateFlow(AdminSessionState())
  val sessionState: StateFlow<AdminSessionState> = _sessionState.asStateFlow()

  private val _loginInProgress = MutableStateFlow(false)
  val loginInProgress: StateFlow<Boolean> = _loginInProgress.asStateFlow()

  fun setLoginInProgress(inProgress: Boolean) {
    _loginInProgress.value = inProgress
  }

  private fun isDebugDirectSessionAllowed(): Boolean =
    BuildConfig.DEBUG && allowDebugDirectSessionForTests

  fun resolveBackendBaseUrl(override: String? = null): String = effectiveEndpoint(override)

  private fun effectiveEndpoint(override: String? = null): String {
    var raw = (override ?: endpointOverride ?: BuildConfig.ADMIN_AUTH_ENDPOINT_URL).trim().trimEnd('/')
    val knownSuffixes =
      listOf(
        "/admin/students/nin-correction",
        "/students/verify-legacy-nin",
        "/students/register-nin",
        "/admin/login",
        "/admin/verify",
        "/admin/recover",
        "/admin/setup",
        "/health",
      )
    for (suffix in knownSuffixes) {
      if (raw.lowercase().endsWith(suffix)) {
        raw = raw.dropLast(suffix.length).trimEnd('/')
        break
      }
    }
    return raw
  }

  private fun effectiveHttpClient(): OkHttpClient = httpClientOverride ?: httpClient

  fun hasActiveSession(): Boolean {
    val current = _sessionState.value
    if (!current.authenticated || current.sessionToken.isBlank()) return false
    if (current.sessionToken.startsWith("firebase_google:")) return false
    if (current.sessionToken.startsWith("debug_test_session:") && !isDebugDirectSessionAllowed()) {
      return false
    }
    return System.currentTimeMillis() < current.expiresAtMs && !isSessionExpiredDueToInactivity()
  }

  fun recordUserActivity() {
    val current = _sessionState.value
    if (current.authenticated) {
      _sessionState.value = current.copy(lastActivityAtMs = System.currentTimeMillis())
    }
  }

  fun isSessionExpiredDueToInactivity(nowMs: Long = System.currentTimeMillis()): Boolean {
    val current = _sessionState.value
    if (!current.authenticated || current.lastActivityAtMs <= 0L) return false
    return (nowMs - current.lastActivityAtMs) > current.inactivityTimeoutMs
  }

  fun isBackendEndpointConfigured(explicitEndpointOverride: String? = null): Boolean {
    val endpoint = effectiveEndpoint(explicitEndpointOverride)
    if (endpoint.isBlank() || endpoint == "MY_ADMIN_AUTH_ENDPOINT_URL") return false
    val uri = runCatching { URI(endpoint) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase().orEmpty()
    val host = uri.host?.lowercase().orEmpty()
    if (host.isBlank()) return false
    if (scheme == "https") return true
    if (BuildConfig.DEBUG && scheme == "http") {
      return host == "127.0.0.1" || host == "localhost" || host == "10.0.2.2"
    }
    return false
  }

  /**
   * Reusable fail-fast verification for repositories and ViewModels.
   * Enforces pinned owner UID (`msUb7EcbUye0HyBqCNMe7FCIKvA3`), Firebase Custom Token provider
   * (`custom`), `{ jySingleAdmin: true, role: "admin" }`, and an active server-verified admin session.
   */
  suspend fun verifyCurrentAdminAccess(
    firebaseAuth: FirebaseAuth = Firebase.auth,
  ): Result<String> =
    withContext(Dispatchers.IO) {
      val currentUser =
        firebaseAuth.currentUser
          ?: return@withContext Result.failure(
            SecurityException("User must be signed in before performing administrator operations.")
          )
      if (
        !JyCatalogDefaults.isPinnedAdminCustomTokenIdentity(
          uid = currentUser.uid,
          email = currentUser.email,
          emailVerified = currentUser.isEmailVerified,
        )
      ) {
        return@withContext Result.failure(
          SecurityException("Administrator operation denied: owner identity mismatch.")
        )
      }
      val tokenResult =
        try {
          currentUser.getIdToken(true).await()
        } catch (e: Exception) {
          return@withContext Result.failure(
            SecurityException("Unable to force-refresh Firebase ID token claims.", e)
          )
        }
      if (!JyCatalogDefaults.hasVerifiedAdminClaims(tokenResult.claims, tokenResult.signInProvider)) {
        return@withContext Result.failure(
          SecurityException(
            "Administrator custom claims (jySingleAdmin=true, role='admin') and Firebase custom token authentication are required."
          )
        )
      }
      if (!isDebugDirectSessionAllowed() && !hasActiveSession()) {
        return@withContext Result.failure(
          SecurityException("Verified administrator backend session is missing or expired.")
        )
      }
      Result.success(currentUser.uid)
    }

  /**
   * Sends a Firebase Phone Auth SMS OTP strictly to the single pinned owner phone number
   * (`07031677024` / `+2347031677024`). Fails closed if the backend HTTPS endpoint is not
   * configured or if any other phone number is entered.
   */
  suspend fun requestOwnerPhoneOtp(
    phoneNumber: String,
    activity: Activity?,
    resendToken: PhoneAuthProvider.ForceResendingToken? = null,
    firebaseAuth: FirebaseAuth? = null,
    explicitEndpointOverride: String? = null,
  ): PhoneOtpSendResult {
    val normalized = JyCatalogDefaults.normalizeNigerianAdminPhone(phoneNumber)
    if (normalized == null || !JyCatalogDefaults.isAuthorizedAdminPhone(normalized)) {
      return PhoneOtpSendResult.Failed(
        "Access denied. Enter the authorized owner administrator phone number."
      )
    }
    if (!isBackendEndpointConfigured(explicitEndpointOverride)) {
      return PhoneOtpSendResult.Failed(
        "Administrator authentication backend (ADMIN_AUTH_ENDPOINT_URL) is not configured with HTTPS. Access is blocked in fail-closed mode."
      )
    }
    if (activity == null) {
      return PhoneOtpSendResult.Failed(
        "Unable to launch phone verification from this screen context."
      )
    }

    return withContext(Dispatchers.Main) {
      val authInstance = firebaseAuth ?: Firebase.auth
      suspendCancellableCoroutine<PhoneOtpSendResult> { cont ->
        val callbacks =
          object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(credential: PhoneAuthCredential) {
              if (cont.isActive) {
                cont.resume(PhoneOtpSendResult.AutoVerifiedCredential(credential))
              }
            }

            override fun onVerificationFailed(e: FirebaseException) {
              if (!cont.isActive) return
              val message =
                when (e) {
                  is FirebaseTooManyRequestsException ->
                    "Too many SMS verification requests. Wait a moment or use Owner Password."
                  is FirebaseAuthException ->
                    e.localizedMessage
                      ?: "Phone verification unavailable (${e.errorCode}). You can also sign in with Owner Password."
                  else ->
                    e.localizedMessage
                      ?: "Phone verification failed. Check network connection or use Owner Password."
                }
              cont.resume(PhoneOtpSendResult.Failed(message))
            }

            override fun onCodeSent(
              verificationId: String,
              token: PhoneAuthProvider.ForceResendingToken,
            ) {
              if (cont.isActive) {
                cont.resume(PhoneOtpSendResult.CodeSent(verificationId, token))
              }
            }
          }

        val optionsBuilder =
          PhoneAuthOptions.newBuilder(authInstance)
            .setPhoneNumber(JyCatalogDefaults.OWNER_ADMIN_PHONE_E164)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(callbacks)
        if (resendToken != null) {
          optionsBuilder.setForceResendingToken(resendToken)
        }
        PhoneAuthProvider.verifyPhoneNumber(optionsBuilder.build())
      }
    }
  }

  /**
   * Verifies a 6-digit SMS OTP code for the exclusive owner phone (`07031677024`), exchanges the
   * Firebase Phone ID token against `POST /admin/login`, and signs in using the server-minted
   * Custom Token carrying `{ jySingleAdmin: true, role: "admin" }`.
   */
  suspend fun verifyPhoneOtpAndLogin(
    phoneNumber: String,
    verificationId: String,
    smsCode: String,
    firebaseAuth: FirebaseAuth? = null,
    explicitEndpointOverride: String? = null,
  ): AdminAuthResult {
    if (!JyCatalogDefaults.isAuthorizedAdminPhone(phoneNumber)) {
      return AdminAuthResult.Failed("Access denied. Invalid administrator phone number.")
    }
    val cleanCode = smsCode.trim()
    if (verificationId.isBlank() || cleanCode.length !in 4..8 || !cleanCode.all { it.isDigit() }) {
      return AdminAuthResult.Failed("Enter a valid SMS verification code.")
    }
    val credential = PhoneAuthProvider.getCredential(verificationId, cleanCode)
    return verifyPhoneCredentialAndLogin(
      phoneNumber = phoneNumber,
      credential = credential,
      firebaseAuth = firebaseAuth,
      explicitEndpointOverride = explicitEndpointOverride,
    )
  }

  /**
   * Completes Firebase Phone credential verification without leaving a raw `phone`-provider session
   * active: obtains a short-lived Phone Firebase ID token, signs out the temporary phone session,
   * and delegates to the backend to mint a Custom Token for the pinned owner UID.
   */
  suspend fun verifyPhoneCredentialAndLogin(
    phoneNumber: String,
    credential: PhoneAuthCredential,
    firebaseAuth: FirebaseAuth? = null,
    explicitEndpointOverride: String? = null,
  ): AdminAuthResult =
    withContext(Dispatchers.IO) {
      val normalized = JyCatalogDefaults.normalizeNigerianAdminPhone(phoneNumber)
      if (normalized == null || !JyCatalogDefaults.isAuthorizedAdminPhone(normalized)) {
        return@withContext AdminAuthResult.Failed(
          "Access denied. Invalid administrator phone number."
        )
      }
      if (!isBackendEndpointConfigured(explicitEndpointOverride)) {
        return@withContext AdminAuthResult.ServiceUnavailable(
          "Administrator authentication backend (ADMIN_AUTH_ENDPOINT_URL) is not configured with HTTPS. Access is blocked in fail-closed mode."
        )
      }

      val authInstance = firebaseAuth ?: Firebase.auth
      _loginInProgress.value = true
      try {
        val phoneAuthResult = authInstance.signInWithCredential(credential).await()
        val phoneUser = phoneAuthResult.user ?: authInstance.currentUser
        val verifiedPhone = phoneUser?.phoneNumber
        if (!JyCatalogDefaults.isAuthorizedAdminPhone(verifiedPhone)) {
          runCatching { authInstance.signOut() }
          return@withContext AdminAuthResult.Failed(
            "Access denied. Verified phone number is not authorized for administrator access."
          )
        }
        val phoneIdToken = phoneUser?.getIdToken(true)?.await()?.token.orEmpty()
        runCatching { authInstance.signOut() }
        if (phoneIdToken.isBlank()) {
          return@withContext AdminAuthResult.Failed("Unable to verify phone authentication token.")
        }
        performBackendAdminLogin(
          normalizedPhoneE164 = normalized,
          password = null,
          phoneIdToken = phoneIdToken,
          firebaseAuth = authInstance,
          explicitEndpointOverride = explicitEndpointOverride,
        )
      } catch (_: IOException) {
        runCatching { authInstance.signOut() }
        _sessionState.value = AdminSessionState()
        AdminAuthResult.ServiceUnavailable(
          "Unable to reach administrator authentication server. Check network connectivity."
        )
      } catch (_: FirebaseAuthException) {
        runCatching { authInstance.signOut() }
        _sessionState.value = AdminSessionState()
        AdminAuthResult.Failed("Invalid or expired SMS verification code. Request a new code and try again.")
      } catch (_: Exception) {
        runCatching { authInstance.signOut() }
        _sessionState.value = AdminSessionState()
        AdminAuthResult.Failed("Phone verification failed. Please request a new code and try again.")
      } finally {
        _loginInProgress.value = false
      }
    }

  /**
   * Authenticates the single owner administrator via verified Firebase Phone OTP ID token and the
   * pinned owner phone number against `POST /admin/login`.
   */
  suspend fun loginWithPhoneAndOtpToken(
    phoneNumber: String,
    phoneIdToken: String,
    firebaseAuth: FirebaseAuth? = null,
    explicitEndpointOverride: String? = null,
  ): AdminAuthResult =
    withContext(Dispatchers.IO) {
      val normalized = JyCatalogDefaults.normalizeNigerianAdminPhone(phoneNumber)
      if (normalized == null || !JyCatalogDefaults.isAuthorizedAdminPhone(normalized) || phoneIdToken.isBlank()) {
        return@withContext AdminAuthResult.Failed(
          "Invalid administrator phone number or verification token."
        )
      }
      performBackendAdminLogin(
        normalizedPhoneE164 = normalized,
        password = null,
        phoneIdToken = phoneIdToken.trim(),
        firebaseAuth = firebaseAuth,
        explicitEndpointOverride = explicitEndpointOverride,
      )
    }

  /**
   * Authenticates the single owner administrator via owner phone number (`07031677024` /
   * `+2347031677024`) and password against `POST /admin/login`, then completes Firebase
   * Authentication using the server-minted Custom Token carrying `{ jySingleAdmin: true, role: "admin" }`.
   *
   * Never accepts phone number alone without password or verified OTP proof, and never logs secrets.
   */
  suspend fun loginWithPhoneAndPassword(
    phoneNumber: String,
    password: String,
    firebaseAuth: FirebaseAuth? = null,
    explicitEndpointOverride: String? = null,
  ): AdminAuthResult =
    withContext(Dispatchers.IO) {
      val normalized = JyCatalogDefaults.normalizeNigerianAdminPhone(phoneNumber)
      if (normalized == null || !JyCatalogDefaults.isAuthorizedAdminPhone(normalized) || password.isBlank()) {
        return@withContext AdminAuthResult.Failed(
          "Invalid administrator phone number or verification credentials."
        )
      }
      performBackendAdminLogin(
        normalizedPhoneE164 = normalized,
        password = password,
        phoneIdToken = null,
        firebaseAuth = firebaseAuth,
        explicitEndpointOverride = explicitEndpointOverride,
      )
    }

  private suspend fun performBackendAdminLogin(
    normalizedPhoneE164: String,
    password: String?,
    phoneIdToken: String?,
    firebaseAuth: FirebaseAuth? = null,
    explicitEndpointOverride: String? = null,
  ): AdminAuthResult =
    withContext(Dispatchers.IO) {
      if (password.isNullOrBlank() && phoneIdToken.isNullOrBlank()) {
        return@withContext AdminAuthResult.Failed(
          "Verification via SMS OTP or owner password is required."
        )
      }
      if (!isBackendEndpointConfigured(explicitEndpointOverride)) {
        return@withContext AdminAuthResult.ServiceUnavailable(
          "Administrator authentication backend (ADMIN_AUTH_ENDPOINT_URL) is not configured with HTTPS. Access is blocked in fail-closed mode."
        )
      }

      _loginInProgress.value = true
      val authInstance = firebaseAuth ?: Firebase.auth
      try {
        val endpoint = effectiveEndpoint(explicitEndpointOverride)
        val payload =
          JSONObject().apply {
            put("phoneNumber", normalizedPhoneE164)
            if (!phoneIdToken.isNullOrBlank()) {
              put("phoneIdToken", phoneIdToken)
            }
            if (!password.isNullOrBlank()) {
              put("password", password)
            }
            put("deviceInfo", collectSafeDeviceInfo())
          }
        val request =
          Request.Builder()
            .url("$endpoint/admin/login")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val (statusCode, retryAfterHeader, bodyText) =
          effectiveHttpClient().newCall(request).execute().use { response ->
            Triple(
              response.code,
              response.header("Retry-After")?.toLongOrNull(),
              response.body?.string().orEmpty(),
            )
          }

        val json = runCatching { JSONObject(bodyText) }.getOrNull()
        if (statusCode in 200..299 && json != null && json.optBoolean("authenticated", false)) {
          val customToken = json.optString("customToken", "")
          val sessionToken = json.optString("sessionToken", "")
          if (customToken.isBlank() || sessionToken.isBlank()) {
            _sessionState.value = AdminSessionState()
            return@withContext AdminAuthResult.Failed("Authentication backend returned an incomplete session.")
          }

          val authResult = authInstance.signInWithCustomToken(customToken).await()
          val signedInUser = authResult.user ?: authInstance.currentUser
          if (
            signedInUser == null ||
              !JyCatalogDefaults.isPinnedAdminCustomTokenIdentity(
                uid = signedInUser.uid,
                email = signedInUser.email,
                emailVerified = signedInUser.isEmailVerified,
              )
          ) {
            runCatching { authInstance.signOut() }
            _sessionState.value = AdminSessionState()
            return@withContext AdminAuthResult.Failed(
              "Access denied. You are not authorized to access the Administrator Module."
            )
          }

          val tokenResult = signedInUser.getIdToken(true).await()
          if (!JyCatalogDefaults.hasVerifiedAdminClaims(tokenResult.claims, tokenResult.signInProvider)) {
            runCatching { authInstance.signOut() }
            _sessionState.value = AdminSessionState()
            return@withContext AdminAuthResult.Failed(
              "Administrator custom claims (jySingleAdmin=true, role='admin') are not valid on this session."
            )
          }

          val now = System.currentTimeMillis()
          val expiresAtMs = json.optLong("expiresAtMs", now + AdminSessionState.DEFAULT_INACTIVITY_TIMEOUT_MS)
          _sessionState.value =
            AdminSessionState(
              sessionToken = sessionToken,
              csrfToken = json.optString("csrfToken", ""),
              expiresAtMs = expiresAtMs,
              inactivityTimeoutMs =
                json.optLong("inactivityTimeoutMs", AdminSessionState.DEFAULT_INACTIVITY_TIMEOUT_MS),
              lastActivityAtMs = now,
              sessionVersion = json.optInt("sessionVersion", 1),
              authenticated = true,
            )
          val returnedLocalPhone =
            JyCatalogDefaults.formatNigerianLocalPhone(
              json.optString("phoneNumberE164").ifBlank { json.optString("phoneNumber") }
            ) ?: JyCatalogDefaults.OWNER_ADMIN_PHONE_LOCAL
          return@withContext AdminAuthResult.Success(
            uid = signedInUser.uid,
            expiresAtMs = expiresAtMs,
            phoneNumber = returnedLocalPhone,
          )
        }

        _sessionState.value = AdminSessionState()
        if (statusCode == 429) {
          val retryAfter = json?.optLong("retryAfterSeconds", retryAfterHeader ?: 900L) ?: (retryAfterHeader ?: 900L)
          return@withContext AdminAuthResult.LockedOut(
            message = json?.optString("error").orEmpty().ifBlank { "Too many failed login attempts. Try again later." },
            retryAfterSeconds = retryAfter,
          )
        }

        if (statusCode == 503 && bodyText.contains("provisioned", ignoreCase = true)) {
          return@withContext AdminAuthResult.SetupRequired(
            json?.optString("error").orEmpty().ifBlank {
              "Administrator password is not configured on the backend yet. Use SMS OTP login or Owner Password Recovery & Setup."
            }
          )
        }

        if (statusCode >= 500) {
          return@withContext AdminAuthResult.ServiceUnavailable(
            json?.optString("error").orEmpty().ifBlank {
              "Administrator authentication service is unavailable (HTTP $statusCode)."
            }
          )
        }

        return@withContext AdminAuthResult.Failed(
          json?.optString("error").orEmpty().ifBlank {
            "Invalid administrator phone number or verification credentials."
          }
        )
      } catch (_: IOException) {
        _sessionState.value = AdminSessionState()
        AdminAuthResult.ServiceUnavailable(
          "Unable to reach administrator authentication server. Check network connectivity."
        )
      } catch (_: Exception) {
        runCatching { authInstance.signOut() }
        _sessionState.value = AdminSessionState()
        AdminAuthResult.Failed("Administrator sign-in failed. Verify your credentials and try again.")
      } finally {
        _loginInProgress.value = false
      }
    }

  /**
   * Resets the owner administrator password on the backend after verifying either the owner's
   * Google Firebase ID token or a server recovery key. Never accepts phone number alone.
   */
  suspend fun recoverAdminPassword(
    newPassword: String,
    ownerFirebaseIdToken: String = "",
    recoveryKey: String = "",
    explicitEndpointOverride: String? = null,
  ): Result<String> =
    withContext(Dispatchers.IO) {
      if (!isBackendEndpointConfigured(explicitEndpointOverride)) {
        return@withContext Result.failure(
          IllegalStateException("Administrator authentication server is not configured.")
        )
      }
      val endpoint = effectiveEndpoint(explicitEndpointOverride)
      val payload =
        JSONObject().apply {
          put("newPassword", newPassword)
          if (recoveryKey.isNotBlank()) put("recoveryKey", recoveryKey.trim())
          put("deviceInfo", collectSafeDeviceInfo())
        }
      val builder =
        Request.Builder()
          .url("$endpoint/admin/recover")
          .post(payload.toString().toRequestBody("application/json".toMediaType()))
      if (ownerFirebaseIdToken.isNotBlank()) {
        builder.header("Authorization", "Bearer $ownerFirebaseIdToken")
      }
      try {
        effectiveHttpClient().newCall(builder.build()).execute().use { response ->
          val bodyText = response.body?.string().orEmpty()
          val json = runCatching { JSONObject(bodyText) }.getOrNull()
          if (response.isSuccessful && json?.optBoolean("recovered", false) == true) {
            _sessionState.value = AdminSessionState()
            Result.success(
              json.optString("message", "Administrator password updated successfully.")
            )
          } else {
            Result.failure(
              SecurityException(
                json?.optString("error").orEmpty().ifBlank {
                  "Password recovery denied (HTTP ${response.code})."
                }
              )
            )
          }
        }
      } catch (_: IOException) {
        Result.failure(IOException("Unable to reach administrator authentication server."))
      } catch (e: Exception) {
        Result.failure(e)
      }
    }

  /**
   * One-time initial password setup restricted to the verified owner Google account when no
   * backend credentials have been provisioned yet. Returns the one-time recovery key to save.
   */
  suspend fun setupInitialAdminPassword(
    ownerFirebaseIdToken: String,
    newPassword: String,
    explicitEndpointOverride: String? = null,
  ): Result<String> =
    withContext(Dispatchers.IO) {
      if (!isBackendEndpointConfigured(explicitEndpointOverride)) {
        return@withContext Result.failure(
          IllegalStateException("Administrator authentication server is not configured.")
        )
      }
      val endpoint = effectiveEndpoint(explicitEndpointOverride)
      val payload =
        JSONObject().apply {
          put("newPassword", newPassword)
          put("deviceInfo", collectSafeDeviceInfo())
        }
      val request =
        Request.Builder()
          .url("$endpoint/admin/setup")
          .header("Authorization", "Bearer $ownerFirebaseIdToken")
          .post(payload.toString().toRequestBody("application/json".toMediaType()))
          .build()
      try {
        effectiveHttpClient().newCall(request).execute().use { response ->
          val bodyText = response.body?.string().orEmpty()
          val json = runCatching { JSONObject(bodyText) }.getOrNull()
          if (response.isSuccessful && json?.optBoolean("configured", false) == true) {
            Result.success(json.optString("recoveryKey", ""))
          } else {
            Result.failure(
              SecurityException(
                json?.optString("error").orEmpty().ifBlank {
                  "Initial setup failed (HTTP ${response.code})."
                }
              )
            )
          }
        }
      } catch (_: IOException) {
        Result.failure(IOException("Unable to reach administrator authentication server."))
      } catch (e: Exception) {
        Result.failure(e)
      }
    }

  /**
   * Restores or refreshes the in-memory admin backend session on app cold start when Firebase Auth
   * already holds a valid Custom Token session for the pinned owner UID with `{ jySingleAdmin: true, role: "admin" }`.
   */
  suspend fun syncDirectFirebaseSession(
    firebaseAuth: FirebaseAuth? = null,
  ): Boolean =
    withContext(Dispatchers.IO) {
      val authInstance = firebaseAuth ?: Firebase.auth
      val signedInUser = authInstance.currentUser ?: return@withContext false
      if (
        !JyCatalogDefaults.isPinnedAdminCustomTokenIdentity(
          uid = signedInUser.uid,
          email = signedInUser.email,
          emailVerified = signedInUser.isEmailVerified,
        )
      ) {
        return@withContext false
      }
      val tokenResult = runCatching { signedInUser.getIdToken(true).await() }.getOrNull()
        ?: return@withContext false
      if (!JyCatalogDefaults.hasVerifiedAdminClaims(tokenResult.claims, tokenResult.signInProvider)) {
        return@withContext false
      }

      if (isBackendEndpointConfigured()) {
        if (hasActiveSession()) {
          return@withContext refreshSession(firebaseAuth = authInstance)
        }
        val idToken = tokenResult.token.orEmpty()
        if (idToken.isBlank()) return@withContext false
        return@withContext verifyWithBackend(idToken) is AdminAuthResult.Success
      }

      if (!isDebugDirectSessionAllowed()) {
        _sessionState.value = AdminSessionState()
        return@withContext false
      }

      val now = System.currentTimeMillis()
      _sessionState.value =
        AdminSessionState(
          sessionToken = "debug_test_session:${signedInUser.uid}",
          csrfToken = "",
          expiresAtMs = now + DEBUG_TEST_SESSION_TTL_MS,
          inactivityTimeoutMs = AdminSessionState.DEFAULT_INACTIVITY_TIMEOUT_MS,
          lastActivityAtMs = now,
          sessionVersion = 1,
          authenticated = true,
        )
      true
    }

  private fun verifyWithBackend(
    idToken: String,
    explicitEndpointOverride: String? = null,
  ): AdminAuthResult {
    if (!isBackendEndpointConfigured(explicitEndpointOverride)) {
      return AdminAuthResult.ServiceUnavailable(
        "Administrator authentication server (ADMIN_AUTH_ENDPOINT_URL) is not configured with HTTPS."
      )
    }
    val endpoint = effectiveEndpoint(explicitEndpointOverride)
    val payload = JSONObject().apply { put("deviceInfo", collectSafeDeviceInfo()) }
    val request =
      Request.Builder()
        .url("$endpoint/admin/verify")
        .header("Authorization", "Bearer $idToken")
        .post(payload.toString().toRequestBody("application/json".toMediaType()))
        .build()

    return try {
      effectiveHttpClient().newCall(request).execute().use { response ->
        val bodyText = response.body?.string().orEmpty()
        val json = runCatching { JSONObject(bodyText) }.getOrNull()
        if (response.isSuccessful && json != null && json.optBoolean("authenticated", false)) {
          val now = System.currentTimeMillis()
          val expiresAtMs = json.optLong("expiresAtMs", now + AdminSessionState.DEFAULT_INACTIVITY_TIMEOUT_MS)
          val token = json.optString("sessionToken", "")
          if (token.isBlank()) {
            return AdminAuthResult.Failed("Backend returned an empty session token.")
          }
          _sessionState.value =
            AdminSessionState(
              sessionToken = token,
              csrfToken = json.optString("csrfToken", ""),
              expiresAtMs = expiresAtMs,
              inactivityTimeoutMs =
                json.optLong("inactivityTimeoutMs", AdminSessionState.DEFAULT_INACTIVITY_TIMEOUT_MS),
              lastActivityAtMs = now,
              sessionVersion = json.optInt("sessionVersion", 1),
              authenticated = true,
            )
          return AdminAuthResult.Success(uid = JyCatalogDefaults.SINGLE_ADMIN_UID, expiresAtMs = expiresAtMs)
        }

        if (response.code == 429) {
          val retryAfter =
            json?.optLong("retryAfterSeconds", 900L)
              ?: response.header("Retry-After")?.toLongOrNull()
              ?: 900L
          return AdminAuthResult.LockedOut(
            message = json?.optString("error").orEmpty().ifBlank { "Too many verification attempts." },
            retryAfterSeconds = retryAfter,
          )
        }

        if (response.code >= 500) {
          return AdminAuthResult.ServiceUnavailable(
            json?.optString("error").orEmpty().ifBlank {
              "Administrator authentication service is temporarily unavailable (HTTP ${response.code})."
            }
          )
        }

        AdminAuthResult.Failed(
          json?.optString("error").orEmpty().ifBlank {
            "Backend verification failed (HTTP ${response.code})."
          }
        )
      }
    } catch (_: IOException) {
      AdminAuthResult.ServiceUnavailable(
        "Unable to reach administrator authentication server. Check network connectivity or backend deployment."
      )
    } catch (e: Exception) {
      AdminAuthResult.Failed(e.localizedMessage ?: "Backend verification error.")
    }
  }

  suspend fun refreshSession(
    firebaseAuth: FirebaseAuth? = null,
  ): Boolean =
    withContext(Dispatchers.IO) {
      val current = _sessionState.value
      if (!current.authenticated || current.sessionToken.isBlank()) {
        return@withContext false
      }
      if (isSessionExpiredDueToInactivity() || System.currentTimeMillis() >= current.expiresAtMs) {
        _sessionState.value = AdminSessionState()
        return@withContext false
      }
      return@withContext try {
        val authInstance = firebaseAuth ?: Firebase.auth
        val signedInUser = authInstance.currentUser ?: run {
          _sessionState.value = AdminSessionState()
          return@withContext false
        }
        val tokenResult = signedInUser.getIdToken(true).await()
        val claimsValid =
          JyCatalogDefaults.isPinnedAdminCustomTokenIdentity(
            uid = signedInUser.uid,
            email = signedInUser.email,
            emailVerified = signedInUser.isEmailVerified,
          ) &&
            JyCatalogDefaults.hasVerifiedAdminClaims(
              claims = tokenResult.claims,
              signInProvider = tokenResult.signInProvider,
            )
        if (!claimsValid) {
          _sessionState.value = AdminSessionState()
          return@withContext false
        }

        if (isBackendEndpointConfigured()) {
          val request =
            Request.Builder()
              .url("${effectiveEndpoint()}/admin/refresh")
              .header("Authorization", "Bearer ${current.sessionToken}")
              .post("{}".toRequestBody("application/json".toMediaType()))
              .build()
          effectiveHttpClient().newCall(request).execute().use { response ->
            val bodyText = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(bodyText) }.getOrNull()
            if (response.isSuccessful && json?.optBoolean("authenticated", false) == true) {
              val now = System.currentTimeMillis()
              _sessionState.value =
                current.copy(
                  expiresAtMs = json.optLong("expiresAtMs", current.expiresAtMs),
                  inactivityTimeoutMs =
                    json.optLong("inactivityTimeoutMs", current.inactivityTimeoutMs),
                  lastActivityAtMs = now,
                )
              return@withContext true
            }
            _sessionState.value = AdminSessionState()
            return@withContext false
          }
        }

        if (!isDebugDirectSessionAllowed()) {
          _sessionState.value = AdminSessionState()
          return@withContext false
        }

        _sessionState.value = current.copy(lastActivityAtMs = System.currentTimeMillis())
        true
      } catch (_: Exception) {
        _sessionState.value = AdminSessionState()
        false
      }
    }

  suspend fun logout(
    firebaseAuth: FirebaseAuth? = null,
  ) {
    withContext(NonCancellable + Dispatchers.IO) {
      val currentToken = _sessionState.value.sessionToken
      if (
        currentToken.isNotBlank() &&
          !currentToken.startsWith("debug_test_session:") &&
          isBackendEndpointConfigured()
      ) {
        runCatching {
          val request =
            Request.Builder()
              .url("${effectiveEndpoint()}/admin/logout")
              .header("Authorization", "Bearer $currentToken")
              .post("{}".toRequestBody("application/json".toMediaType()))
              .build()
          effectiveHttpClient().newCall(request).execute().close()
        }
      }
      _sessionState.value = AdminSessionState()
      _loginInProgress.value = false
      runCatching { (firebaseAuth ?: Firebase.auth).signOut() }
    }
  }

  /**
   * Collects strictly non-sensitive hardware/OS/app telemetry for security diagnostics.
   * Never includes usernames, passwords, tokens, recovery keys, or user PII.
   */
  fun collectSafeDeviceInfo(): JSONObject {
    fun safeField(raw: String?, fallback: String = "unknown", maxLen: Int = 80): String =
      raw?.replace(Regex("[\\r\\n\\t\\u0000-\\u001f]+"), " ")?.trim()?.take(maxLen)
        ?.ifBlank { fallback } ?: fallback

    return JSONObject().apply {
      put("platform", "Android")
      put("manufacturer", safeField(Build.MANUFACTURER))
      put("brand", safeField(Build.BRAND))
      put("model", safeField(Build.MODEL))
      put("device", safeField(Build.DEVICE))
      put("osVersion", safeField(Build.VERSION.RELEASE, fallback = "Android"))
      put("sdkInt", Build.VERSION.SDK_INT.coerceAtLeast(1))
      put("appVersion", safeField(BuildConfig.VERSION_NAME, fallback = "1.0"))
      put("appPackage", safeField(BuildConfig.APPLICATION_ID, maxLen = 120))
    }
  }

  private const val DEBUG_TEST_SESSION_TTL_MS = 8 * 60 * 60 * 1000L
}
