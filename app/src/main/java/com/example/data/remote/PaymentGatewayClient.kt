package com.example.data.remote

import com.example.BuildConfig
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

sealed interface GatewayVerificationResult {
  data class Verified(val gatewayReference: String, val message: String) : GatewayVerificationResult
  data class PendingManualReview(val gatewayReference: String, val reason: String) : GatewayVerificationResult
  data class Failed(val error: String) : GatewayVerificationResult
}

object PaymentGatewayClient {
  private val defaultHttpClient = OkHttpClient()

  fun generateTransactionReference(prefix: String = "JYC-PAY"): String {
    val suffix = UUID.randomUUID().toString().take(8).uppercase()
    return "$prefix-$suffix"
  }

  fun isBackendVerificationConfigured(endpointOverride: String? = null): Boolean {
    val endpoint = (endpointOverride ?: BuildConfig.PAYMENT_VERIFY_ENDPOINT_URL).trim()
    if (endpoint.isBlank() || endpoint == "MY_PAYMENT_VERIFY_ENDPOINT_URL") return false
    if (endpoint.startsWith("https://")) return true
    if (BuildConfig.DEBUG && endpoint.startsWith("http://")) {
      val host = runCatching { java.net.URI(endpoint).host?.lowercase().orEmpty() }.getOrDefault("")
      return host == "127.0.0.1" || host == "localhost" || host == "10.0.2.2"
    }
    return false
  }

  /**
   * Calls the authenticated backend verification endpoint with the caller's Firebase ID token
   * (`Authorization: Bearer <idToken>`). Never stores gateway secret keys inside the APK and fails
   * closed when unauthenticated, invalid, or unconfigured.
   */
  suspend fun verifyTransactionWithBackend(
    reference: String,
    amountNaira: Long,
    studentIdNumber: String,
    paymentId: String = "",
    endpointOverride: String? = null,
    httpClient: OkHttpClient = defaultHttpClient,
    idTokenProvider: (suspend () -> String?)? = null,
  ): GatewayVerificationResult =
    withContext(Dispatchers.IO) {
      val cleanRef = reference.trim()
      val cleanStudentId = studentIdNumber.trim()
      if (cleanRef.length < 4 || amountNaira <= 0L || cleanStudentId.length < 2) {
        return@withContext GatewayVerificationResult.Failed(
          "Valid transaction reference, positive amount, and student/customer ID are required."
        )
      }

      val endpoint = (endpointOverride ?: BuildConfig.PAYMENT_VERIFY_ENDPOINT_URL).trim()
      if (!isBackendVerificationConfigured(endpoint)) {
        return@withContext GatewayVerificationResult.PendingManualReview(
          gatewayReference = cleanRef,
          reason =
            "Transaction reference recorded. Automated server-side verification is not configured or unavailable; Administrator approval is required.",
        )
      }

      val idToken =
        try {
          if (idTokenProvider != null) {
            idTokenProvider()
          } else {
            Firebase.auth.currentUser?.getIdToken(false)?.await()?.token
          }
        } catch (e: Exception) {
          return@withContext GatewayVerificationResult.Failed(
            e.localizedMessage ?: "Unable to obtain Firebase ID token for payment verification."
          )
        }

      if (idToken.isNullOrBlank()) {
        return@withContext GatewayVerificationResult.Failed(
          "Authentication required: sign in before verifying payment transaction references."
        )
      }

      try {
        val payload =
          JSONObject().apply {
            put("reference", cleanRef)
            put("amountNaira", amountNaira)
            put("studentIdNumber", cleanStudentId)
            if (paymentId.isNotBlank()) {
              put("paymentId", paymentId.trim())
            }
          }
        val request =
          Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $idToken")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        httpClient.newCall(request).execute().use { response ->
          val bodyText = response.body?.string().orEmpty()
          if (!response.isSuccessful) {
            val serverErr = runCatching { JSONObject(bodyText).optString("error") }.getOrNull().orEmpty()
            return@withContext GatewayVerificationResult.Failed(
              serverErr.ifBlank { "Verification server returned HTTP ${response.code}" }
            )
          }
          val json = JSONObject(bodyText)
          val verified = json.optBoolean("verified", false)
          val pendingManual = json.optBoolean("pendingManualReview", !verified)
          val message = json.optString("message", "Verified by payment backend")
          if (verified && !pendingManual) {
            GatewayVerificationResult.Verified(cleanRef, message)
          } else {
            GatewayVerificationResult.PendingManualReview(cleanRef, message)
          }
        }
      } catch (e: Exception) {
        GatewayVerificationResult.Failed(e.localizedMessage ?: "Network verification error")
      }
    }
}
