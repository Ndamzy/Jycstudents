package com.example

import com.example.data.model.InstitutionSettings
import com.example.data.model.JyCatalogDefaults
import com.example.data.model.UserProfile
import com.example.data.remote.StudentNinClient
import com.example.data.remote.StudentNinResult
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM verification suite for JY-COMPUTERS compulsory 11-digit NIN validation & masking,
 * fail-closed backend HTTPS enforcement, atomic registration / duplicate-NIN 409 handling,
 * legacy student linking, owner-admin NIN correction, zero raw NIN leakage in errors, and
 * version 1.1 / Nasarawa Branch + Abuja Head Office constants.
 */
class NinRegistrationUnitTest {

  @After
  fun tearDown() {
    StudentNinClient.httpClientOverride = null
    StudentNinClient.endpointOverride = null
  }

  private fun sampleStudentProfile(): UserProfile =
    UserProfile(
      userId = "stu_unit_001",
      role = "student",
      studentIdNumber = "JYC-2026-9012",
      fullName = "Zainab Musa",
      gender = "Female",
      dateOfBirth = "2002-08-19",
      phoneNumber = "08031114455",
      email = "zainab@example.com",
      residentialAddress = "Old Dagbadna, Karu, Nasarawa State",
      stateOfOrigin = "Nasarawa",
      localGovernmentArea = "Karu",
      nextOfKin = "Musa Bello",
      nextOfKinPhone = "08032225566",
      passportPhotoBase64 = "data:image/jpeg;base64,AAAA",
      selectedProgrammeId = "coding_programme",
      selectedProgrammeTitle = "Coding Programme",
      trainingLevel = "Beginner",
      registrationDate = "2026-12-13",
    )

  @Test
  fun ninValidationAndMasking_enforcesExact11Digits() {
    assertEquals("12345678901", JyCatalogDefaults.normalizeAndValidateNin("12345678901"))
    assertEquals("12345678901", JyCatalogDefaults.normalizeAndValidateNin("  12345678901  "))

    assertNull(JyCatalogDefaults.normalizeAndValidateNin(null))
    assertNull(JyCatalogDefaults.normalizeAndValidateNin(""))
    assertNull(JyCatalogDefaults.normalizeAndValidateNin("1234567890"))
    assertNull(JyCatalogDefaults.normalizeAndValidateNin("123456789012"))
    assertNull(JyCatalogDefaults.normalizeAndValidateNin("1234567890A"))
    assertNull(JyCatalogDefaults.normalizeAndValidateNin("123-456-78901"))

    assertEquals("•••••••8901", JyCatalogDefaults.maskNinLast4("8901"))
    assertEquals("Not Verified", JyCatalogDefaults.maskNinLast4(""))
    assertEquals("Not Verified", JyCatalogDefaults.maskNinLast4("12"))
  }

  @Test
  fun studentNinClient_enforcesHttpsFailClosed() {
    assertFalse(StudentNinClient.isEndpointConfigured(""))
    assertFalse(StudentNinClient.isEndpointConfigured("MY_ADMIN_AUTH_ENDPOINT_URL"))
    assertFalse(StudentNinClient.isEndpointConfigured("http://example.com"))
    assertTrue(StudentNinClient.isEndpointConfigured("https://adminauth-xyz.a.run.app"))
    assertTrue(StudentNinClient.isEndpointConfigured("https://adminauth-xyz.a.run.app/admin/login"))
    assertTrue(StudentNinClient.isEndpointConfigured("http://127.0.0.1:8080"))
  }

  @Test
  fun studentNinClient_rejectsInvalidNinUnconfiguredEndpointAndMissingAuthWithoutLeakingNin() = runBlocking {
    val badNin = "1234567890"
    val invalidReg =
      StudentNinClient.registerStudentWithNin(
        profile = sampleStudentProfile(),
        rawNin = badNin,
        explicitEndpointOverride = "https://adminauth.jycomputers.invalid",
        idTokenProvider = { "mock_token" },
      )
    assertTrue(invalidReg is StudentNinResult.Failed)
    assertFalse((invalidReg as StudentNinResult.Failed).message.contains(badNin))

    val validNin = "55443322110"
    val unconfiguredReg =
      StudentNinClient.registerStudentWithNin(
        profile = sampleStudentProfile(),
        rawNin = validNin,
        explicitEndpointOverride = "",
        idTokenProvider = { "mock_token" },
      )
    assertTrue(unconfiguredReg is StudentNinResult.ServiceUnavailable)
    assertFalse((unconfiguredReg as StudentNinResult.ServiceUnavailable).message.contains(validNin))

    val missingAuthLegacy =
      StudentNinClient.linkLegacyStudentNin(
        rawNin = validNin,
        targetUid = "legacy_stu_1",
        explicitEndpointOverride = "https://adminauth.jycomputers.invalid",
        idTokenProvider = { "" },
      )
    assertTrue(missingAuthLegacy is StudentNinResult.Failed)
    assertEquals(401, (missingAuthLegacy as StudentNinResult.Failed).statusCode)

    val shortReasonCorrection =
      StudentNinClient.correctStudentNinAdmin(
        targetUid = "stu_unit_001",
        newNin = validNin,
        reason = "ok",
        explicitEndpointOverride = "https://adminauth.jycomputers.invalid",
        idTokenProvider = { "mock_admin_token" },
      )
    assertTrue(shortReasonCorrection is StudentNinResult.Failed)
    assertEquals(400, (shortReasonCorrection as StudentNinResult.Failed).statusCode)
  }

  @Test
  fun version11AndOfficeLocations_arePinnedAccurately() {
    assertEquals(2, BuildConfig.VERSION_CODE)
    assertEquals("1.1", BuildConfig.VERSION_NAME)

    val settings = InstitutionSettings()
    assertEquals(
      "Shop 4, Maiangwa Street, Dagbana, Jikwoyi Phase 3 Extension, FCT Abuja.",
      settings.physicalAddress,
    )
    assertEquals(
      "Shop 1, Down Floor, By Transformer, Old Dagbadna, Karu, Nasarawa State.",
      settings.branchOfficeAddress,
    )
  }

  @Test
  fun studentNinClient_usesConsistentEndpointPathsAndHandlesDuplicateVsAlreadyRegistered() {
    val base = "https://adminauth-test.a.run.app"
    val withCopiedLoginSuffix = "https://adminauth-test.a.run.app/admin/login"

    assertEquals(
      "https://adminauth-test.a.run.app/students/register-nin",
      StudentNinClient.endpointUrlForRoute("/students/register-nin", base),
    )
    assertEquals(
      "https://adminauth-test.a.run.app/students/register-nin",
      StudentNinClient.endpointUrlForRoute("/students/register-nin", withCopiedLoginSuffix),
    )
    assertEquals(
      "https://adminauth-test.a.run.app/students/verify-legacy-nin",
      StudentNinClient.endpointUrlForRoute("/students/verify-legacy-nin", base),
    )
    assertEquals(
      "https://adminauth-test.a.run.app/admin/students/nin-correction",
      StudentNinClient.endpointUrlForRoute("/admin/students/nin-correction", base),
    )

    val dupNin =
      StudentNinClient.mapHttpErrorResponse(
        statusCode = 409,
        serverCode = "DUPLICATE_NIN",
        serverError = "This NIN is already linked to another student account.",
      )
    assertTrue(dupNin is StudentNinResult.DuplicateNin)

    val alreadyReg =
      StudentNinClient.mapHttpErrorResponse(
        statusCode = 409,
        serverCode = "USER_ALREADY_REGISTERED",
        serverError = "A student profile already exists for this account.",
      )
    assertTrue(alreadyReg is StudentNinResult.Failed)
    assertEquals(409, (alreadyReg as StudentNinResult.Failed).statusCode)

    val legacyAlreadyVerified =
      StudentNinClient.mapHttpErrorResponse(
        statusCode = 409,
        serverCode = "STUDENT_ALREADY_VERIFIED",
        serverError = "Your student account already has a verified NIN.",
      )
    assertTrue(legacyAlreadyVerified is StudentNinResult.Failed)
    assertEquals(409, (legacyAlreadyVerified as StudentNinResult.Failed).statusCode)

    val svcDown =
      StudentNinClient.mapHttpErrorResponse(
        statusCode = 503,
        serverCode = "NIN_SERVICE_UNAVAILABLE",
        serverError = "Student NIN verification backend (NIN_HMAC_SECRET) is not configured.",
      )
    assertTrue(svcDown is StudentNinResult.ServiceUnavailable)
  }
}
