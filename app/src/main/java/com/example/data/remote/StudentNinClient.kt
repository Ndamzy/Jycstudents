package com.example.data.remote

import androidx.annotation.VisibleForTesting
import com.example.BuildConfig
import com.example.data.model.JyCatalogDefaults
import com.example.data.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import java.io.IOException
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

sealed interface StudentNinResult {
  data class Success(
    val uid: String,
    val studentIdNumber: String = "",
    val ninLast4: String,
    val ninVerified: Boolean = true,
    val previousNinCleared: Boolean = false,
  ) : StudentNinResult

  data class DuplicateNin(val message: String) : StudentNinResult

  data class ServiceUnavailable(val message: String) : StudentNinResult

  data class Failed(val message: String, val statusCode: Int = 400) : StudentNinResult
}

/**
 * Authenticated HTTPS backend client for compulsory unique 11-digit NIN student registration,
 * one-time legacy student NIN linking, and Owner-Admin-only NIN recovery/correction.
 *
 * Security & privacy invariants:
 * - Never logs, caches, or persists raw 11-digit NIN values on the client or in error strings.
 * - Fails closed when `ADMIN_AUTH_ENDPOINT_URL` is not configured with HTTPS (except loopback in debug).
 * - Requires a fresh Firebase ID token (`Authorization: Bearer <idToken>`).
 */
object StudentNinClient {
  private val defaultHttpClient = OkHttpClient()

  @VisibleForTesting
  internal var httpClientOverride: OkHttpClient? = null

  @VisibleForTesting
  internal var endpointOverride: String? = null

  private fun effectiveEndpoint(explicitOverride: String? = null): String {
    var raw =
      (explicitOverride ?: endpointOverride ?: BuildConfig.ADMIN_AUTH_ENDPOINT_URL)
        .trim()
        .trimEnd('/')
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

  @VisibleForTesting
  internal fun endpointUrlForRoute(route: String, explicitEndpointOverride: String? = null): String {
    val cleanRoute = route.trimStart('/')
    return "${effectiveEndpoint(explicitEndpointOverride)}/$cleanRoute"
  }

  private fun effectiveHttpClient(): OkHttpClient = httpClientOverride ?: defaultHttpClient

  fun isEndpointConfigured(explicitEndpointOverride: String? = null): Boolean {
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

  private suspend fun resolveIdToken(
    firebaseAuth: FirebaseAuth? = null,
    idTokenProvider: (suspend () -> String?)? = null,
  ): String? {
    if (idTokenProvider != null) {
      return idTokenProvider()?.trim()?.takeIf { it.isNotBlank() }
    }
    val user = (firebaseAuth ?: Firebase.auth).currentUser ?: return null
    return user.getIdToken(true).await().token?.trim()?.takeIf { it.isNotBlank() }
  }

  suspend fun registerStudentWithNin(
    profile: UserProfile,
    rawNin: String,
    targetUid: String? = null,
    firebaseAuth: FirebaseAuth? = null,
    explicitEndpointOverride: String? = null,
    idTokenProvider: (suspend () -> String?)? = null,
  ): StudentNinResult =
    withContext(Dispatchers.IO) {
      val nin11 = JyCatalogDefaults.normalizeAndValidateNin(rawNin)
        ?: return@withContext StudentNinResult.Failed(
          "A valid 11-digit National Identification Number (NIN) is compulsory for registration.",
          statusCode = 400,
        )

      if (!isEndpointConfigured(explicitEndpointOverride)) {
        return@withContext StudentNinResult.ServiceUnavailable(
          "Student NIN verification backend (ADMIN_AUTH_ENDPOINT_URL) is not configured with HTTPS. Registration is blocked in fail-closed mode."
        )
      }

      val idToken =
        runCatching { resolveIdToken(firebaseAuth, idTokenProvider) }.getOrNull()
          ?: return@withContext StudentNinResult.Failed(
            "Sign in with a valid account before completing student registration.",
            statusCode = 401,
          )

      val effectiveUid = targetUid?.trim()?.takeIf { it.isNotBlank() } ?: profile.userId.trim()
      val payload =
        JSONObject().apply {
          if (effectiveUid.isNotBlank()) put("targetUid", effectiveUid)
          put("nin", nin11)
          put("studentIdNumber", profile.studentIdNumber)
          put("fullName", profile.fullName.trim())
          put("gender", profile.gender.trim())
          put("dateOfBirth", profile.dateOfBirth.trim())
          put("phoneNumber", profile.phoneNumber.trim())
          put("whatsappNumber", profile.whatsappNumber.trim())
          put("email", profile.email.trim())
          put("nationality", profile.nationality.trim())
          put("residentialAddress", profile.residentialAddress.trim())
          put("stateOfOrigin", profile.stateOfOrigin.trim())
          put("localGovernmentArea", profile.localGovernmentArea.trim())
          put("highestQualification", profile.highestQualification.trim())
          put("institutionName", profile.institutionName.trim())
          put("academicStatus", profile.academicStatus.trim())
          put("areaOfSpecialization", profile.areaOfSpecialization.trim())
          put("computerKnowledgeLevel", profile.computerKnowledgeLevel.trim())
          put("previousTraining", profile.previousTraining.trim())
          put("existingSkills", profile.existingSkills.trim())
          put("nextOfKin", profile.nextOfKin.trim())
          put("nextOfKinRelationship", profile.nextOfKinRelationship.trim())
          put("nextOfKinPhone", profile.nextOfKinPhone.trim())
          put("nextOfKinAltPhone", profile.nextOfKinAltPhone.trim())
          put("guardianName", profile.guardianName.trim())
          put("guardianPhone", profile.guardianPhone.trim())
          put("passportPhotoBase64", profile.passportPhotoBase64)
          put("selectedProgrammeId", profile.selectedProgrammeId)
          put("selectedProgrammeTitle", profile.selectedProgrammeTitle)
          put("courseCategory", profile.courseCategory)
          put("trainingLevel", profile.trainingLevel)
          put("trainingDuration", profile.trainingDuration)
          put("startDate", profile.startDate)
          put("expectedEndDate", profile.expectedEndDate)
          put("trainingSessionId", profile.trainingSessionId)
          put("trainingSessionLabel", profile.trainingSessionLabel)
          put("trainingLocation", profile.trainingLocation)
          put("trainingMode", profile.trainingMode)
          put("trainingStatus", profile.trainingStatus)
          put("declarationAccepted", profile.declarationAccepted)
          put("registrationDate", profile.registrationDate)
          put("approvalStatus", profile.approvalStatus)
          put("paymentStatus", profile.paymentStatus)
          put("deviceInfo", AdminAuthClient.collectSafeDeviceInfo())
        }

      executeNinRequest(
        url = endpointUrlForRoute("/students/register-nin", explicitEndpointOverride),
        idToken = idToken,
        payload = payload,
        defaultStudentId = profile.studentIdNumber,
        fallbackUid = effectiveUid,
      )
    }

  suspend fun linkLegacyStudentNin(
    rawNin: String,
    targetUid: String? = null,
    firebaseAuth: FirebaseAuth? = null,
    explicitEndpointOverride: String? = null,
    idTokenProvider: (suspend () -> String?)? = null,
  ): StudentNinResult =
    withContext(Dispatchers.IO) {
      val nin11 = JyCatalogDefaults.normalizeAndValidateNin(rawNin)
        ?: return@withContext StudentNinResult.Failed(
          "Please enter a valid 11-digit National Identification Number (NIN).",
          statusCode = 400,
        )

      if (!isEndpointConfigured(explicitEndpointOverride)) {
        return@withContext StudentNinResult.ServiceUnavailable(
          "Student NIN verification backend (ADMIN_AUTH_ENDPOINT_URL) is not configured with HTTPS."
        )
      }

      val idToken =
        runCatching { resolveIdToken(firebaseAuth, idTokenProvider) }.getOrNull()
          ?: return@withContext StudentNinResult.Failed(
            "Sign in required before linking your NIN.",
            statusCode = 401,
          )

      val payload =
        JSONObject().apply {
          put("nin", nin11)
          if (!targetUid.isNullOrBlank()) put("targetUid", targetUid.trim())
          put("deviceInfo", AdminAuthClient.collectSafeDeviceInfo())
        }

      executeNinRequest(
        url = endpointUrlForRoute("/students/verify-legacy-nin", explicitEndpointOverride),
        idToken = idToken,
        payload = payload,
        defaultStudentId = "",
        fallbackUid = targetUid.orEmpty(),
      )
    }

  suspend fun correctStudentNinAdmin(
    targetUid: String,
    newNin: String,
    reason: String,
    firebaseAuth: FirebaseAuth? = null,
    explicitEndpointOverride: String? = null,
    idTokenProvider: (suspend () -> String?)? = null,
  ): StudentNinResult =
    withContext(Dispatchers.IO) {
      val cleanTargetUid = targetUid.trim()
      if (cleanTargetUid.isBlank()) {
        return@withContext StudentNinResult.Failed("Valid student UID is required.", statusCode = 400)
      }
      val nin11 = JyCatalogDefaults.normalizeAndValidateNin(newNin)
        ?: return@withContext StudentNinResult.Failed(
          "Please enter a valid 11-digit National Identification Number (NIN).",
          statusCode = 400,
        )
      val cleanReason = reason.trim()
      if (cleanReason.length < 3) {
        return@withContext StudentNinResult.Failed(
          "Provide a brief administrative reason (at least 3 characters) for the NIN correction.",
          statusCode = 400,
        )
      }

      if (!isEndpointConfigured(explicitEndpointOverride)) {
        return@withContext StudentNinResult.ServiceUnavailable(
          "Student NIN verification backend (ADMIN_AUTH_ENDPOINT_URL) is not configured with HTTPS."
        )
      }

      val idToken =
        runCatching { resolveIdToken(firebaseAuth, idTokenProvider) }.getOrNull()
          ?: return@withContext StudentNinResult.Failed(
            "Owner Administrator authentication is required to correct student NINs.",
            statusCode = 401,
          )

      val payload =
        JSONObject().apply {
          put("targetUid", cleanTargetUid)
          put("newNin", nin11)
          put("reason", cleanReason.take(200))
          put("deviceInfo", AdminAuthClient.collectSafeDeviceInfo())
        }

      executeNinRequest(
        url = endpointUrlForRoute("/admin/students/nin-correction", explicitEndpointOverride),
        idToken = idToken,
        payload = payload,
        defaultStudentId = "",
        fallbackUid = cleanTargetUid,
      )
    }

  @VisibleForTesting
  internal fun mapHttpErrorResponse(
    statusCode: Int,
    serverCode: String,
    serverError: String,
  ): StudentNinResult {
    if (statusCode == 409 && (serverCode == "USER_ALREADY_REGISTERED" || serverCode == "STUDENT_ALREADY_VERIFIED")) {
      return StudentNinResult.Failed(
        message =
          serverError.ifBlank {
            "Your student profile is already registered. Sign in with your existing account to view your records."
          },
        statusCode = 409,
      )
    }

    if (statusCode == 409 || serverCode == "DUPLICATE_NIN") {
      return StudentNinResult.DuplicateNin(
        serverError.ifBlank {
          "A student account with this National Identification Number (NIN) is already registered. Please sign in to your existing account or contact JY-COMPUTERS support."
        }
      )
    }

    if (statusCode >= 500 || serverCode == "NIN_SERVICE_UNAVAILABLE") {
      return StudentNinResult.ServiceUnavailable(
        serverError.ifBlank {
          "NIN verification service is temporarily unavailable (HTTP $statusCode). Please try again later."
        }
      )
    }

    return StudentNinResult.Failed(
      message =
        serverError.ifBlank {
          "Unable to complete NIN verification (HTTP $statusCode)."
        },
      statusCode = statusCode,
    )
  }

  private fun executeNinRequest(
    url: String,
    idToken: String,
    payload: JSONObject,
    defaultStudentId: String,
    fallbackUid: String,
  ): StudentNinResult {
    return try {
      val request =
        Request.Builder()
          .url(url)
          .header("Authorization", "Bearer $idToken")
          .post(payload.toString().toRequestBody("application/json".toMediaType()))
          .build()

      effectiveHttpClient().newCall(request).execute().use { response ->
        val bodyText = response.body?.string().orEmpty()
        val json = runCatching { JSONObject(bodyText) }.getOrNull()
        val serverCode = json?.optString("code", "").orEmpty()
        val serverError = json?.optString("error", "").orEmpty()

        if (response.isSuccessful && json != null) {
          val okFlag =
            json.optBoolean("registered", false) ||
              json.optBoolean("verified", false) ||
              json.optBoolean("corrected", false)
          if (okFlag) {
            return StudentNinResult.Success(
              uid = json.optString("uid", fallbackUid).ifBlank { fallbackUid },
              studentIdNumber = json.optString("studentIdNumber", defaultStudentId),
              ninLast4 = json.optString("ninLast4", ""),
              ninVerified = json.optBoolean("ninVerified", true),
              previousNinCleared = json.optBoolean("previousNinCleared", false),
            )
          }
        }

        mapHttpErrorResponse(response.code, serverCode, serverError)
      }
    } catch (_: IOException) {
      StudentNinResult.ServiceUnavailable(
        "Unable to reach NIN verification server. Check your internet connection and try again."
      )
    } catch (e: Exception) {
      StudentNinResult.Failed(
        e.localizedMessage ?: "NIN verification request could not be completed.",
        statusCode = 500,
      )
    }
  }
}
