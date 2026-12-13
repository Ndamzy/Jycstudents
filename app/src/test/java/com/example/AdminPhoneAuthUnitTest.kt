package com.example

import com.example.data.model.JyCatalogDefaults
import com.example.data.remote.AdminAuthClient
import com.example.data.remote.AdminAuthResult
import com.example.data.remote.PhoneOtpSendResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM verification suite for JY-COMPUTERS single-owner phone normalization (`07031677024`),
 * exclusive admin phone pinning, fail-closed `ADMIN_AUTH_ENDPOINT_URL` enforcement, and rejection
 * of legacy username / unauthorized numbers / phone-only sign-in attempts.
 */
class AdminPhoneAuthUnitTest {

  @Test
  fun ownerPhoneNormalization_supportsValidNigerianFormatsAndRejectsInvalid() {
    assertEquals("+2347031677024", JyCatalogDefaults.normalizeNigerianAdminPhone("07031677024"))
    assertEquals("+2347031677024", JyCatalogDefaults.normalizeNigerianAdminPhone("+2347031677024"))
    assertEquals("+2347031677024", JyCatalogDefaults.normalizeNigerianAdminPhone("2347031677024"))
    assertEquals("+2347031677024", JyCatalogDefaults.normalizeNigerianAdminPhone("+234 703 167 7024"))
    assertEquals("+2347031677024", JyCatalogDefaults.normalizeNigerianAdminPhone("0703-167-7024"))
    assertEquals("+2347031677024", JyCatalogDefaults.normalizeNigerianAdminPhone("002347031677024"))
    assertEquals("+2347031677024", JyCatalogDefaults.normalizeNigerianAdminPhone("7031677024"))
    assertEquals("07031677024", JyCatalogDefaults.formatNigerianLocalPhone("+2347031677024"))

    assertNull(JyCatalogDefaults.normalizeNigerianAdminPhone("jyadmin"))
    assertNull(JyCatalogDefaults.normalizeNigerianAdminPhone(""))
    assertNull(JyCatalogDefaults.normalizeNigerianAdminPhone("0703167702"))
    assertNull(JyCatalogDefaults.normalizeNigerianAdminPhone("070316770249"))
    assertNull(JyCatalogDefaults.normalizeNigerianAdminPhone("+14155551234"))
    assertNull(JyCatalogDefaults.normalizeNigerianAdminPhone("joshua.dangana@gmail.com"))
  }

  @Test
  fun ownerPhoneAuthorization_pinsExclusivelyTo07031677024() {
    assertTrue(JyCatalogDefaults.isAuthorizedAdminPhone("07031677024"))
    assertTrue(JyCatalogDefaults.isAuthorizedAdminPhone("+2347031677024"))
    assertTrue(JyCatalogDefaults.isAuthorizedAdminPhone("+234 703 167 7024"))
    assertFalse(JyCatalogDefaults.isAuthorizedAdminPhone("08031234567"))
    assertFalse(JyCatalogDefaults.isAuthorizedAdminPhone("+2348031234567"))
    assertFalse(JyCatalogDefaults.isAuthorizedAdminPhone(JyCatalogDefaults.OFFICIAL_PRIMARY_PHONE))
    assertFalse(JyCatalogDefaults.isAuthorizedAdminPhone("jyadmin"))
    assertFalse(JyCatalogDefaults.isAuthorizedAdminPhone(null))
  }

  @Test
  fun backendEndpointCheck_enforcesHttpsFailClosedAndStripsCopiedRouteSuffix() {
    assertFalse(AdminAuthClient.isBackendEndpointConfigured(""))
    assertFalse(AdminAuthClient.isBackendEndpointConfigured("MY_ADMIN_AUTH_ENDPOINT_URL"))
    assertFalse(AdminAuthClient.isBackendEndpointConfigured("http://adminauth.run.app"))
    assertTrue(AdminAuthClient.isBackendEndpointConfigured("https://adminauth-xyz.a.run.app"))
    assertTrue(AdminAuthClient.isBackendEndpointConfigured("https://adminauth-xyz.a.run.app/admin/login"))
    assertTrue(AdminAuthClient.isBackendEndpointConfigured("http://127.0.0.1:8080"))
  }

  @Test
  fun adminAuthClient_rejectsLegacyUsernameUnauthorizedPhonesAndPhoneOnlyWithoutBackendCall() = runBlocking {
    val legacyRes =
      AdminAuthClient.loginWithPhoneAndPassword(
        phoneNumber = "jyadmin",
        password = "StrongOwnerPass!2026",
        explicitEndpointOverride = "https://adminauth.example.invalid",
      )
    assertTrue(legacyRes is AdminAuthResult.Failed)

    val otherPhonePasswordRes =
      AdminAuthClient.loginWithPhoneAndPassword(
        phoneNumber = "08031234567",
        password = "StrongOwnerPass!2026",
        explicitEndpointOverride = "https://adminauth.example.invalid",
      )
    assertTrue(otherPhonePasswordRes is AdminAuthResult.Failed)

    val phoneOnlyRes =
      AdminAuthClient.loginWithPhoneAndPassword(
        phoneNumber = "07031677024",
        password = "",
        explicitEndpointOverride = "https://adminauth.example.invalid",
      )
    assertTrue(phoneOnlyRes is AdminAuthResult.Failed)

    val otherPhoneOtpTokenRes =
      AdminAuthClient.loginWithPhoneAndOtpToken(
        phoneNumber = "+2348031234567",
        phoneIdToken = "fake-token",
        explicitEndpointOverride = "https://adminauth.example.invalid",
      )
    assertTrue(otherPhoneOtpTokenRes is AdminAuthResult.Failed)

    val blankOtpTokenRes =
      AdminAuthClient.loginWithPhoneAndOtpToken(
        phoneNumber = "07031677024",
        phoneIdToken = "   ",
        explicitEndpointOverride = "https://adminauth.example.invalid",
      )
    assertTrue(blankOtpTokenRes is AdminAuthResult.Failed)

    val unconfiguredRes =
      AdminAuthClient.loginWithPhoneAndPassword(
        phoneNumber = "07031677024",
        password = "StrongOwnerPass!2026",
        explicitEndpointOverride = "",
      )
    assertTrue(unconfiguredRes is AdminAuthResult.ServiceUnavailable)

    val unconfiguredOtpSend =
      AdminAuthClient.requestOwnerPhoneOtp(
        phoneNumber = "07031677024",
        activity = null,
        explicitEndpointOverride = "",
      )
    assertTrue(unconfiguredOtpSend is PhoneOtpSendResult.Failed)
    assertTrue((unconfiguredOtpSend as PhoneOtpSendResult.Failed).message.contains("ADMIN_AUTH_ENDPOINT_URL"))
  }

  @Test
  fun claimsAndPinnedUidCheck_preserveCustomTokenRequirementAndRejectLegacyClaims() {
    assertTrue(
      JyCatalogDefaults.hasVerifiedAdminClaims(
        claims = mapOf("jySingleAdmin" to true, "role" to "admin"),
        signInProvider = "custom",
      )
    )
    assertFalse(
      JyCatalogDefaults.hasVerifiedAdminClaims(
        claims = mapOf("jySingleAdmin" to true, "role" to "admin"),
        signInProvider = "phone",
      )
    )
    assertFalse(
      JyCatalogDefaults.hasVerifiedAdminClaims(
        claims = mapOf("admin" to true, "role" to "superadmin"),
        signInProvider = "custom",
      )
    )
    assertTrue(
      JyCatalogDefaults.isPinnedAdminCustomTokenIdentity(
        uid = "msUb7EcbUye0HyBqCNMe7FCIKvA3",
        email = null,
        emailVerified = false,
      )
    )
    assertFalse(
      JyCatalogDefaults.isPinnedAdminCustomTokenIdentity(
        uid = "attacker-uid-123",
        email = "joshua.dangana@gmail.com",
        emailVerified = true,
      )
    )
  }
}
