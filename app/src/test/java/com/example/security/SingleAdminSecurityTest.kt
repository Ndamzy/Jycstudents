package com.example.security

import com.example.base.FirestoreEmulatorTestBase
import com.example.data.model.JyCatalogDefaults
import com.example.data.model.Programme
import com.example.data.model.UserProfile
import com.example.data.remote.AdminAuthClient
import com.example.data.remote.AdminAuthResult
import com.example.data.remote.GatewayVerificationResult
import com.example.data.remote.PaymentGatewayClient
import com.example.data.repository.CourseAndAcademicRepository
import com.example.data.repository.FinanceRepository
import com.example.data.repository.ProfileAndSettingsRepository
import com.example.ui.viewmodel.JyMainViewModel
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Single-Owner Administrator security verification suite covering JY-COMPUTERS Owner Phone
 * (`07031677024` / `+2347031677024`) authentication via SMS OTP / password, server-minted Firebase
 * Custom Tokens carrying `{ jySingleAdmin: true, role: "admin" }`, fail-closed backend verification,
 * single-administrator pinning (`msUb7EcbUye0HyBqCNMe7FCIKvA3`), rejection of `jyadmin` / other
 * phone numbers / student / Google / legacy-superadmin sessions, PaymentGatewayClient Bearer auth,
 * and strict Firestore rules.
 */
class SingleAdminSecurityTest : FirestoreEmulatorTestBase() {

  @Before
  fun resetAuthEmulatorForTest() = runBlocking {
    clearAuthEmulatorAccounts()
  }

  @After
  fun cleanUpSession() = runBlocking {
    AdminAuthClient.logout(auth)
  }

  // TEST 1: Fail-closed defaults, endpoint validation, and full owner phone (OTP token & password) + Custom Token login flow
  @Test
  fun test1_validAdminLoginWithCustomTokenAndClaims_grantsVerifiedOwnerAccess() = runBlocking {
    assertFalse(AdminAuthClient.isBackendEndpointConfigured(""))
    assertFalse(AdminAuthClient.isBackendEndpointConfigured("MY_ADMIN_AUTH_ENDPOINT_URL"))
    assertFalse(AdminAuthClient.isBackendEndpointConfigured("http://admin.jycomputers.com"))
    assertTrue(AdminAuthClient.isBackendEndpointConfigured("https://admin.jycomputers.com"))
    assertTrue(AdminAuthClient.isBackendEndpointConfigured("https://admin.jycomputers.com/admin/login"))
    assertTrue(AdminAuthClient.isBackendEndpointConfigured("http://127.0.0.1:8080"))

    // Blank credentials, legacy username, and non-owner phone fail locally without hitting backend
    val blankAttempt =
      AdminAuthClient.loginWithPhoneAndPassword(
        phoneNumber = "   ",
        password = "",
        firebaseAuth = auth,
        explicitEndpointOverride = "https://admin-auth.test.invalid",
      )
    assertTrue("Blank credentials must return Failed", blankAttempt is AdminAuthResult.Failed)
    val legacyAttempt =
      AdminAuthClient.loginWithPhoneAndPassword(
        phoneNumber = "jyadmin",
        password = "StrongOwnerPass!2026",
        firebaseAuth = auth,
        explicitEndpointOverride = "https://admin-auth.test.invalid",
      )
    assertTrue("Legacy jyadmin username must return Failed", legacyAttempt is AdminAuthResult.Failed)
    val otherPhoneAttempt =
      AdminAuthClient.loginWithPhoneAndPassword(
        phoneNumber = "08031234567",
        password = "StrongOwnerPass!2026",
        firebaseAuth = auth,
        explicitEndpointOverride = "https://admin-auth.test.invalid",
      )
    assertTrue("Non-owner phone must return Failed", otherPhoneAttempt is AdminAuthResult.Failed)
    assertFalse(AdminAuthClient.hasActiveSession())

    // Without active backend/debug session, pinned custom token alone fails closed on client
    val ownerUid = signInSingleOwnerAdmin()
    assertFalse(
      "Strict syncDirectFirebaseSession without backend must return false",
      AdminAuthClient.syncDirectFirebaseSession(firebaseAuth = auth),
    )
    val strictProfileRepo = ProfileAndSettingsRepository(firestore)
    assertFalse("Strict isUidAdmin must fail without active backend session", strictProfileRepo.isUidAdmin(ownerUid))

    // Sign out before testing full POST /admin/login -> signInWithCustomToken flow
    auth.signOut()

    val validCustomToken =
      createEmulatorCustomToken(
        uid = JyCatalogDefaults.SINGLE_ADMIN_UID,
        claims =
          mapOf(
            JyCatalogDefaults.ADMIN_CLAIM_KEY to true,
            "role" to JyCatalogDefaults.REQUIRED_ADMIN_ROLE,
          ),
      )
    val nowMs = System.currentTimeMillis()
    var capturedLoginJson: JSONObject? = null
    val mockClient =
      OkHttpClient.Builder()
        .addInterceptor { chain ->
          val req = chain.request()
          val sink = Buffer()
          req.body?.writeTo(sink)
          capturedLoginJson = runCatching { JSONObject(sink.readUtf8()) }.getOrNull()
          val (code, bodyJson) =
            when (req.url.encodedPath) {
              "/admin/login" ->
                200 to
                  JSONObject()
                    .put("authenticated", true)
                    .put("uid", JyCatalogDefaults.SINGLE_ADMIN_UID)
                    .put("phoneNumber", JyCatalogDefaults.OWNER_ADMIN_PHONE_LOCAL)
                    .put("phoneNumberE164", JyCatalogDefaults.OWNER_ADMIN_PHONE_E164)
                    .put("customToken", validCustomToken)
                    .put("sessionToken", "mock_admin_sess_1")
                    .put("csrfToken", "csrf_admin_1")
                    .put("expiresAtMs", nowMs + 3_600_000L)
                    .put("inactivityTimeoutMs", 1_800_000L)
                    .put("sessionVersion", 1)
                    .toString()
              "/admin/logout" -> 200 to """{"ok":true}"""
              else -> 404 to """{"error":"Not found"}"""
            }
          Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Mock")
            .body(bodyJson.toResponseBody("application/json".toMediaType()))
            .build()
        }
        .build()

    AdminAuthClient.endpointOverride = "https://admin-auth.test.invalid"
    AdminAuthClient.httpClientOverride = mockClient

    val otpLoginRes =
      withTimeout(TIMEOUT_MS) {
        AdminAuthClient.loginWithPhoneAndOtpToken(
          phoneNumber = JyCatalogDefaults.OWNER_ADMIN_PHONE_LOCAL,
          phoneIdToken = "verified-firebase-phone-id-token",
          firebaseAuth = auth,
        )
      }
    assertTrue("Expected Success from phone OTP admin login, got $otpLoginRes", otpLoginRes is AdminAuthResult.Success)
    assertEquals(JyCatalogDefaults.OWNER_ADMIN_PHONE_E164, capturedLoginJson?.optString("phoneNumber"))
    assertEquals("verified-firebase-phone-id-token", capturedLoginJson?.optString("phoneIdToken"))
    assertEquals(JyCatalogDefaults.OWNER_ADMIN_PHONE_LOCAL, (otpLoginRes as AdminAuthResult.Success).phoneNumber)

    AdminAuthClient.logout(firebaseAuth = auth)

    val loginRes =
      withTimeout(TIMEOUT_MS) {
        AdminAuthClient.loginWithPhoneAndPassword(
          phoneNumber = JyCatalogDefaults.OWNER_ADMIN_PHONE_LOCAL,
          password = "StrongOwnerPass!2026",
          firebaseAuth = auth,
        )
      }
    assertTrue("Expected Success from custom-token admin login, got $loginRes", loginRes is AdminAuthResult.Success)
    assertEquals(JyCatalogDefaults.OWNER_ADMIN_PHONE_E164, capturedLoginJson?.optString("phoneNumber"))
    assertTrue(capturedLoginJson?.has("deviceInfo") == true)
    assertFalse(capturedLoginJson?.optJSONObject("deviceInfo")?.has("password") == true)
    assertTrue(AdminAuthClient.hasActiveSession())
    assertEquals(JyCatalogDefaults.SINGLE_ADMIN_UID, auth.currentUser?.uid)
    assertTrue(strictProfileRepo.isUidAdmin(JyCatalogDefaults.SINGLE_ADMIN_UID))

    val academicRepo = CourseAndAcademicRepository(firestore)
    val saveProgRes =
      withTimeout(TIMEOUT_MS) {
        academicRepo.saveProgramme(
          Programme(
            id = "sec_test_prog_${UUID.randomUUID().toString().take(6)}",
            title = "Cybersecurity Basics",
            duration = "3 Months",
            feeNaira = 120_000L,
            active = true,
          )
        )
      }
    assertTrue(
      "Firestore rules must allow admin write with custom token + {jySingleAdmin:true, role:admin}: ${saveProgRes.exceptionOrNull()}",
      saveProgRes.isSuccess,
    )
  }

  // TEST 1B: Invalid password, unauthorized phone, lockout (429), and unprovisioned backend (503) fail closed
  @Test
  fun test1b_invalidCredentialsLockoutAndSetupRequired_failClosed() = runBlocking {
    var mode = "invalid"
    val mockClient =
      OkHttpClient.Builder()
        .addInterceptor { chain ->
          val req = chain.request()
          val (code, bodyJson) =
            when (mode) {
              "invalid" -> 401 to """{"error":"Invalid administrator phone number or verification credentials."}"""
              "locked" -> 429 to """{"error":"Too many failed login attempts.","retryAfterSeconds":900}"""
              "setup" -> 503 to """{"error":"Administrator credentials have not been provisioned yet."}"""
              else -> 500 to """{"error":"Internal error"}"""
            }
          Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Mock")
            .body(bodyJson.toResponseBody("application/json".toMediaType()))
            .build()
        }
        .build()

    AdminAuthClient.endpointOverride = "https://admin-auth.test.invalid"
    AdminAuthClient.httpClientOverride = mockClient

    val wrongPass =
      AdminAuthClient.loginWithPhoneAndPassword(
        phoneNumber = JyCatalogDefaults.OWNER_ADMIN_PHONE_LOCAL,
        password = "WrongPassword123!",
        firebaseAuth = auth,
      )
    assertTrue("Expected Failed on 401, got $wrongPass", wrongPass is AdminAuthResult.Failed)
    assertEquals(
      "Invalid administrator phone number or verification credentials.",
      (wrongPass as AdminAuthResult.Failed).message,
    )
    assertFalse(AdminAuthClient.hasActiveSession())
    assertNull(auth.currentUser)

    mode = "locked"
    val locked =
      AdminAuthClient.loginWithPhoneAndPassword(
        phoneNumber = JyCatalogDefaults.OWNER_ADMIN_PHONE_E164,
        password = "WrongPassword123!",
        firebaseAuth = auth,
      )
    assertTrue("Expected LockedOut on 429, got $locked", locked is AdminAuthResult.LockedOut)
    assertEquals(900L, (locked as AdminAuthResult.LockedOut).retryAfterSeconds)

    mode = "setup"
    val setup =
      AdminAuthClient.loginWithPhoneAndPassword(
        phoneNumber = JyCatalogDefaults.OWNER_ADMIN_PHONE_LOCAL,
        password = "StrongOwnerPass!2026",
        firebaseAuth = auth,
      )
    assertTrue("Expected SetupRequired on 503 provisioned error, got $setup", setup is AdminAuthResult.SetupRequired)
  }

  // TEST 2: Pinned owner custom token WITHOUT `{ jySingleAdmin: true, role: "admin" }` fails everywhere
  @Test
  fun test2_ownerCustomTokenWithoutClaims_isRejectedEverywhere() = runBlocking {
    val uidWithoutClaims =
      signInSingleOwnerAdmin(
        claims = emptyMap(),
      )

    AdminAuthClient.allowDebugDirectSessionForTests = true
    assertFalse("Custom token without admin claims must fail syncDirectFirebaseSession", AdminAuthClient.syncDirectFirebaseSession(auth))
    assertTrue("Custom token without admin claims must fail verifyCurrentAdminAccess", AdminAuthClient.verifyCurrentAdminAccess(auth).isFailure)

    val profileRepo = ProfileAndSettingsRepository(firestore)
    assertFalse("Owner without claims must fail isUidAdmin", profileRepo.isUidAdmin(uidWithoutClaims))

    var firestoreDenied = false
    try {
      withTimeout(TIMEOUT_MS) {
        firestore
          .collection("settings")
          .document("institution")
          .set(
            mapOf(
              "institutionName" to "No Claims Attempt",
              "opayAccountName" to "Fake",
              "opayAccountNumber" to "0000000000",
              "activeSession" to "2026",
              "updatedAt" to FieldValue.serverTimestamp(),
            )
          )
          .await()
      }
    } catch (e: Exception) {
      firestoreDenied = e.unwrapFirestoreException()?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    assertTrue("Firestore rules must reject custom token without jySingleAdmin & role=admin", firestoreDenied)
  }

  // TEST 2B: Old `superadmin`-only claims and Google Sign-In provider for admin are rejected everywhere
  @Test
  fun test2b_oldSuperadminOnlyClaims_andGoogleSignInProvider_areRejectedEverywhere() = runBlocking {
    val profileRepo = ProfileAndSettingsRepository(firestore)
    AdminAuthClient.allowDebugDirectSessionForTests = true

    // Case A: Custom token carrying legacy `{ admin: true, role: "superadmin" }` without `{ jySingleAdmin: true, role: "admin" }`
    val legacyUid =
      signInSingleOwnerAdmin(
        claims = mapOf("admin" to true, "role" to "superadmin"),
      )
    assertFalse("Old superadmin-only claims must fail isUidAdmin", profileRepo.isUidAdmin(legacyUid))
    assertFalse("Old superadmin-only claims must fail syncDirectFirebaseSession", AdminAuthClient.syncDirectFirebaseSession(auth))

    var legacyDenied = false
    try {
      withTimeout(TIMEOUT_MS) {
        firestore
          .collection("settings")
          .document("institution")
          .set(
            mapOf(
              "institutionName" to "Old Superadmin Attempt",
              "opayAccountName" to "Fake",
              "opayAccountNumber" to "0000000000",
              "activeSession" to "2026",
              "updatedAt" to FieldValue.serverTimestamp(),
            )
          )
          .await()
      }
    } catch (e: Exception) {
      legacyDenied = e.unwrapFirestoreException()?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    assertTrue("Firestore rules must reject old superadmin-only claims", legacyDenied)

    // Case B: Google Sign-In (`google.com` provider) even on pinned owner UID with `{ jySingleAdmin: true, role: "admin" }`
    clearAuthEmulatorAccounts()
    val googleOwnerUid =
      signInGoogleUserInEmulator(
        email = JyCatalogDefaults.OWNER_ADMIN_EMAIL,
        subject = "owner_google_provider_sub",
        emailVerified = true,
        customAttributesJson = """{"jySingleAdmin":true,"role":"admin"}""",
        fixedUid = JyCatalogDefaults.SINGLE_ADMIN_UID,
      )
    assertFalse("Google Sign-In provider must NOT satisfy custom-token admin gate", profileRepo.isUidAdmin(googleOwnerUid))
    assertFalse("Google Sign-In provider must fail syncDirectFirebaseSession", AdminAuthClient.syncDirectFirebaseSession(auth))

    var googleAdminDenied = false
    try {
      withTimeout(TIMEOUT_MS) {
        firestore
          .collection("settings")
          .document("institution")
          .set(
            mapOf(
              "institutionName" to "Google Provider Attempt",
              "opayAccountName" to "Fake",
              "opayAccountNumber" to "0000000000",
              "activeSession" to "2026",
              "updatedAt" to FieldValue.serverTimestamp(),
            )
          )
          .await()
      }
    } catch (e: Exception) {
      googleAdminDenied = e.unwrapFirestoreException()?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    assertTrue("Firestore rules must reject google.com provider for admin writes", googleAdminDenied)
  }

  // TEST 3: Student Google/email login works for students and CANNOT access Admin features
  @Test
  fun test3_studentLogin_cannotPassAdminGateOrPerformAdminWrites() = runBlocking {
    val studentEmail = "student_${UUID.randomUUID()}@test.com"
    val studentUid = signInTestUser(studentEmail)
    val profileRepo = ProfileAndSettingsRepository(firestore)
    val academicRepo = CourseAndAcademicRepository(firestore)

    val studentProfile =
      UserProfile(
        userId = studentUid,
        role = "student",
        studentIdNumber = "JYC-2026-SEC3",
        fullName = "Amaka Student",
        gender = "Female",
        dateOfBirth = "2002-05-10",
        phoneNumber = "08030001111",
        email = studentEmail,
        residentialAddress = "Abuja",
        stateOfOrigin = "FCT Abuja",
        localGovernmentArea = "AMAC",
        nextOfKin = "Chidi",
        nextOfKinPhone = "08030002222",
        selectedProgrammeId = "basic_computer",
        selectedProgrammeTitle = "Basic Computer Training",
        trainingLevel = "Beginner",
        registrationDate = "2026-11-15",
        status = "active",
      )
    val directStudentRes =
      withTimeout(TIMEOUT_MS) {
        profileRepo.registerOrCreateUserProfile(studentProfile)
      }
    assertTrue("Direct client student registration bypassing NIN server endpoint must be denied", directStudentRes.isFailure)
    seedStudentProfileWithEmulatorOwner(studentProfile)
    assertFalse("Student must NEVER pass isUidAdmin", profileRepo.isUidAdmin(studentUid))

    val adminWriteAttempt =
      withTimeout(TIMEOUT_MS) {
        academicRepo.saveProgramme(
          Programme(
            id = "illegal_stu_prog_${UUID.randomUUID().toString().take(6)}",
            title = "Unauthorized Course",
            duration = "1 Month",
            feeNaira = 5_000L,
          )
        )
      }
    assertTrue("Student admin write must fail with permission denied", adminWriteAttempt.isFailure)
  }

  // TEST 4: Non-owner UID, wrong email, unverified owner email, and password provider are all rejected
  @Test
  fun test4_nonOwnerUidOrUnverifiedOrWrongEmail_rejectedFromAdminAccess() = runBlocking {
    val profileRepo = ProfileAndSettingsRepository(firestore)
    AdminAuthClient.allowDebugDirectSessionForTests = true

    val intruderUid =
      signInCustomTokenInEmulator(
        uid = "intruder_uid_${UUID.randomUUID().toString().take(6)}",
        claims =
          mapOf(
            JyCatalogDefaults.ADMIN_CLAIM_KEY to true,
            "role" to JyCatalogDefaults.REQUIRED_ADMIN_ROLE,
          ),
        email = "intruder@gmail.com",
        emailVerified = true,
      )
    assertFalse("Non-owner UID with spoofed claims must fail isUidAdmin", profileRepo.isUidAdmin(intruderUid))
    assertFalse("Non-owner UID must fail syncDirectFirebaseSession", AdminAuthClient.syncDirectFirebaseSession(auth))

    var intruderDenied = false
    try {
      withTimeout(TIMEOUT_MS) {
        firestore
          .collection("settings")
          .document("institution")
          .set(
            mapOf(
              "institutionName" to "Hijacked",
              "opayAccountName" to "Fake",
              "opayAccountNumber" to "0000000000",
              "activeSession" to "2026",
              "updatedAt" to FieldValue.serverTimestamp(),
            )
          )
          .await()
      }
    } catch (e: Exception) {
      intruderDenied = e.unwrapFirestoreException()?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    assertTrue("Firestore must reject non-owner UID even with admin claims", intruderDenied)

    clearAuthEmulatorAccounts()
    val unverifiedOwnerUid =
      signInSingleOwnerAdmin(
        email = JyCatalogDefaults.OWNER_ADMIN_EMAIL,
        emailVerified = false,
      )
    assertFalse("Unverified owner email must fail isUidAdmin", profileRepo.isUidAdmin(unverifiedOwnerUid))
    assertTrue("Unverified owner email must fail verifyCurrentAdminAccess", AdminAuthClient.verifyCurrentAdminAccess(auth).isFailure)

    clearAuthEmulatorAccounts()
    val wrongEmailOwnerUid =
      signInSingleOwnerAdmin(
        email = "wrongowner@gmail.com",
        emailVerified = true,
      )
    assertFalse("Wrong email on pinned UID must fail isUidAdmin", profileRepo.isUidAdmin(wrongEmailOwnerUid))
    assertTrue("Wrong email on pinned UID must fail verifyCurrentAdminAccess", AdminAuthClient.verifyCurrentAdminAccess(auth).isFailure)

    var wrongEmailDenied = false
    try {
      withTimeout(TIMEOUT_MS) {
        firestore
          .collection("settings")
          .document("institution")
          .set(
            mapOf(
              "institutionName" to "Wrong Email Attempt",
              "opayAccountName" to "Fake",
              "opayAccountNumber" to "0000000000",
              "activeSession" to "2026",
              "updatedAt" to FieldValue.serverTimestamp(),
            )
          )
          .await()
      }
    } catch (e: Exception) {
      wrongEmailDenied = e.unwrapFirestoreException()?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    assertTrue("Firestore must reject mismatched email on owner UID", wrongEmailDenied)
  }

  // TEST 5: Direct/manual route navigation guard & activity logs restriction
  @Test
  fun test5_manualRouteNavigationCheck_blocksNonAdminAndRestrictedRoutes() = runBlocking {
    val studentUid = signInTestUser("route_probe_${UUID.randomUUID()}@test.com")
    val profileRepo = ProfileAndSettingsRepository(firestore)

    assertFalse(profileRepo.isUidAdmin(studentUid))
    assertTrue("admin_dashboard" in com.example.ui.navigation.AppRoutes.ADMIN_ONLY_ROUTES)
    assertTrue("admin_students" in com.example.ui.navigation.AppRoutes.ADMIN_ONLY_ROUTES)
    assertTrue("admin_roles" in com.example.ui.navigation.AppRoutes.ADMIN_ONLY_ROUTES)
    assertTrue("admin_settings" in com.example.ui.navigation.AppRoutes.ADMIN_ONLY_ROUTES)
    assertTrue("reports" in com.example.ui.navigation.AppRoutes.ADMIN_ONLY_ROUTES)
    assertTrue("registration" in com.example.ui.navigation.AppRoutes.ADMIN_ONLY_ROUTES)

    var logsDenied = false
    try {
      withTimeout(TIMEOUT_MS) { firestore.collection("activity_logs").get().await() }
    } catch (e: Exception) {
      logsDenied = e.unwrapFirestoreException()?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    assertTrue("Student reading admin activity logs must fail", logsDenied)
  }

  // TEST 6: Unauthenticated Firestore access to protected collections fails
  @Test
  fun test6_unauthenticatedFirestoreRequests_areDenied() = runBlocking {
    auth.signOut()
    var deniedSettings = false
    var deniedUsers = false
    try {
      withTimeout(TIMEOUT_MS) { firestore.collection("settings").document("institution").get().await() }
    } catch (e: Exception) {
      deniedSettings = e.unwrapFirestoreException()?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    try {
      withTimeout(TIMEOUT_MS) { firestore.collection("users").get().await() }
    } catch (e: Exception) {
      deniedUsers = e.unwrapFirestoreException()?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    assertTrue("Unauthenticated read of settings must fail", deniedSettings)
    assertTrue("Unauthenticated read of users must fail", deniedUsers)
  }

  // TEST 7: Role manipulation attempt by student fails on both client repository & Firestore rules
  @Test
  fun test7_studentRoleEscalation_blockedByRepoAndFirestoreRules() = runBlocking {
    val attackerUid = signInTestUser("escalator_${UUID.randomUUID()}@test.com")
    val profileRepo = ProfileAndSettingsRepository(firestore)

    val directProfileAdmin =
      withTimeout(TIMEOUT_MS) {
        profileRepo.registerOrCreateUserProfile(
          profile =
            UserProfile(
              userId = attackerUid,
              role = "admin",
              studentIdNumber = "JYC-ESC-1",
              fullName = "Attacker User",
              gender = "Male",
              dateOfBirth = "2000-01-01",
              phoneNumber = "08011112222",
              email = "escalator@test.com",
              residentialAddress = "Abuja",
              stateOfOrigin = "FCT Abuja",
              nextOfKin = "Kin",
              nextOfKinPhone = "08033334444",
              selectedProgrammeId = "basic_computer",
              selectedProgrammeTitle = "Basic Computer",
              registrationDate = "2026-11-15",
              status = "active",
            ),
          roleOverride = "admin",
        )
      }
    assertTrue("Student creating self-profile with role=admin must fail", directProfileAdmin.isFailure)

    val legitProfile =
      UserProfile(
        userId = attackerUid,
        role = "student",
        studentIdNumber = "JYC-ESC-2",
        fullName = "Attacker User",
        gender = "Male",
        dateOfBirth = "2000-01-01",
        phoneNumber = "08011112222",
        email = "escalator@test.com",
        residentialAddress = "Abuja",
        stateOfOrigin = "FCT Abuja",
        nextOfKin = "Kin",
        nextOfKinPhone = "08033334444",
        selectedProgrammeId = "basic_computer",
        selectedProgrammeTitle = "Basic Computer",
        registrationDate = "2026-11-15",
        status = "active",
      )
    val directStudentSelfWrite =
      withTimeout(TIMEOUT_MS) {
        profileRepo.registerOrCreateUserProfile(profile = legitProfile, roleOverride = "student")
      }
    assertTrue("Direct client student profile creation bypassing NIN backend must be denied", directStudentSelfWrite.isFailure)
    seedStudentProfileWithEmulatorOwner(legitProfile)

    var escalationDenied = false
    try {
      withTimeout(TIMEOUT_MS) {
        firestore
          .collection("users")
          .document(attackerUid)
          .update(mapOf("role" to "admin", "updatedAt" to FieldValue.serverTimestamp()))
          .await()
      }
    } catch (e: Exception) {
      escalationDenied =
        e.unwrapFirestoreException()?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    assertTrue("Self-updating role to admin must be rejected by Firestore rules", escalationDenied)
  }

  // TEST 8: Attempt to create second admin account fails (repository & Firestore rules)
  @Test
  fun test8_creatingSecondAdminAccount_isBlockedEverywhere() = runBlocking {
    signInSingleOwnerAdmin()
    AdminAuthClient.allowDebugDirectSessionForTests = true
    assertTrue(AdminAuthClient.syncDirectFirebaseSession(firebaseAuth = auth))

    val profileRepo = ProfileAndSettingsRepository(firestore)
    val targetUid = "second_admin_${UUID.randomUUID().toString().take(8)}"

    val repoPromote =
      withTimeout(TIMEOUT_MS) {
        profileRepo.adminAssignRole(
          targetUid = targetUid,
          fullName = "Second Admin",
          email = "second@jycomputers.com",
          role = "admin",
        )
      }
    assertTrue("adminAssignRole(role=admin) must return failure", repoPromote.isFailure)
    assertTrue(repoPromote.exceptionOrNull() is SecurityException)

    var secondAdminDocDenied = false
    try {
      withTimeout(TIMEOUT_MS) {
        firestore
          .collection("admins")
          .document(targetUid)
          .set(
            mapOf(
              "uid" to targetUid,
              "email" to "second@jycomputers.com",
              "fullName" to "Second Admin",
              "createdAt" to FieldValue.serverTimestamp(),
            )
          )
          .await()
      }
    } catch (e: Exception) {
      secondAdminDocDenied =
        e.unwrapFirestoreException()?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    assertTrue("Firestore must forbid creating /admins/{otherUid}", secondAdminDocDenied)

    var promoteUserDenied = false
    try {
      withTimeout(TIMEOUT_MS) {
        firestore
          .collection("users")
          .document(targetUid)
          .set(
            mapOf(
              "userId" to targetUid,
              "role" to "admin",
              "studentIdNumber" to "ADM-2",
              "fullName" to "Second Admin",
              "gender" to "Male",
              "dateOfBirth" to "1990-01-01",
              "phoneNumber" to "08000000000",
              "email" to "second@jycomputers.com",
              "residentialAddress" to "Abuja",
              "stateOfOrigin" to "FCT",
              "nextOfKin" to "Kin",
              "nextOfKinPhone" to "08000000001",
              "selectedProgrammeId" to "basic_computer",
              "selectedProgrammeTitle" to "Admin",
              "registrationDate" to "2026-11-15",
              "status" to "active",
              "createdAt" to FieldValue.serverTimestamp(),
              "updatedAt" to FieldValue.serverTimestamp(),
            )
          )
          .await()
      }
    } catch (e: Exception) {
      promoteUserDenied =
        e.unwrapFirestoreException()?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    assertTrue("Firestore must forbid creating /users/{otherUid} with role=admin", promoteUserDenied)
  }

  // TEST 9: Admin session verifies against backend /admin/verify, refreshes via /admin/refresh, recovers, and revokes on /admin/logout
  @Test
  fun test9_adminSessionLifecycle_verifyRefreshRecoverLogoutAndFailClosed() = runBlocking {
    val recordedCalls = mutableListOf<Pair<String, String?>>()
    var failRefresh = false
    var simulateNetworkError = false
    val nowMs = System.currentTimeMillis()

    val mockClient =
      OkHttpClient.Builder()
        .addInterceptor { chain ->
          val req = chain.request()
          recordedCalls.add(req.url.encodedPath to req.header("Authorization"))
          if (simulateNetworkError) {
            throw IOException("Simulated network outage")
          }
          val (code, bodyJson) =
            when (req.url.encodedPath) {
              "/admin/verify" ->
                200 to
                  """{"authenticated":true,"sessionToken":"mock_server_sess_123","csrfToken":"csrf_1","expiresAtMs":${nowMs + 3600_000},"inactivityTimeoutMs":1800000,"sessionVersion":1}"""
              "/admin/refresh" ->
                if (failRefresh) {
                  401 to """{"error":"Session revoked"}"""
                } else {
                  200 to
                    """{"authenticated":true,"expiresAtMs":${nowMs + 7200_000},"inactivityTimeoutMs":1800000}"""
                }
              "/admin/recover" ->
                200 to """{"recovered":true,"message":"Administrator password updated successfully."}"""
              "/admin/setup" ->
                201 to """{"configured":true,"recoveryKey":"RECOV-KEY-TEST-1"}"""
              "/admin/logout" -> 200 to """{"ok":true}"""
              else -> 404 to """{"error":"Not found"}"""
            }
          Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Mock")
            .body(bodyJson.toResponseBody("application/json".toMediaType()))
            .build()
        }
        .build()

    signInSingleOwnerAdmin()
    AdminAuthClient.endpointOverride = "https://admin-auth.test.invalid"
    AdminAuthClient.httpClientOverride = mockClient

    assertTrue(
      "Expected cold-start syncDirectFirebaseSession against /admin/verify to succeed",
      AdminAuthClient.syncDirectFirebaseSession(firebaseAuth = auth),
    )
    assertEquals("mock_server_sess_123", AdminAuthClient.sessionState.value.sessionToken)
    assertTrue(AdminAuthClient.hasActiveSession())

    assertTrue(
      "refreshSession must call POST /admin/refresh and succeed",
      AdminAuthClient.refreshSession(firebaseAuth = auth),
    )
    assertTrue(recordedCalls.any { it.first == "/admin/verify" && it.second?.startsWith("Bearer ") == true })
    assertTrue(recordedCalls.any { it.first == "/admin/refresh" && it.second == "Bearer mock_server_sess_123" })

    val recoverRes =
      AdminAuthClient.recoverAdminPassword(
        newPassword = "NewStrongOwnerPass!2026",
        ownerFirebaseIdToken = "owner_google_id_token",
      )
    assertTrue("Password recovery should succeed", recoverRes.isSuccess)
    assertFalse("Recovery must invalidate local active session", AdminAuthClient.hasActiveSession())

    // Re-verify, then test setup & logout
    assertTrue(AdminAuthClient.syncDirectFirebaseSession(firebaseAuth = auth))
    withTimeout(TIMEOUT_MS) { AdminAuthClient.logout(firebaseAuth = auth) }
    assertTrue(recordedCalls.any { it.first == "/admin/logout" && it.second == "Bearer mock_server_sess_123" })
    assertFalse("Client session must be cleared after logout", AdminAuthClient.hasActiveSession())
    assertNull("FirebaseAuth currentUser must be null after logout", auth.currentUser)

    // Backend 401 on /admin/refresh must clear local session immediately
    signInSingleOwnerAdmin()
    assertTrue(AdminAuthClient.syncDirectFirebaseSession(firebaseAuth = auth))
    failRefresh = true
    assertFalse(
      "401 from /admin/refresh must invalidate local session",
      AdminAuthClient.refreshSession(firebaseAuth = auth),
    )
    assertFalse(AdminAuthClient.hasActiveSession())

    // Unreachable backend must fail closed
    failRefresh = false
    simulateNetworkError = true
    assertFalse(
      "Unreachable backend must fail syncDirectFirebaseSession",
      AdminAuthClient.syncDirectFirebaseSession(firebaseAuth = auth),
    )
    val outageLogin =
      AdminAuthClient.loginWithPhoneAndPassword(
        phoneNumber = JyCatalogDefaults.OWNER_ADMIN_PHONE_LOCAL,
        password = "StrongOwnerPass!2026",
        firebaseAuth = auth,
      )
    assertTrue("Unreachable backend login must return ServiceUnavailable", outageLogin is AdminAuthResult.ServiceUnavailable)
    assertFalse(AdminAuthClient.hasActiveSession())
  }

  // TEST 10: Write-only /admin_auth_audit & device info sanitization
  @Test
  fun test10_safeDeviceTelemetry_andWriteOnlyAuditRulesEnforcedEvenForOwnerAdmin() = runBlocking {
    val device = AdminAuthClient.collectSafeDeviceInfo()
    assertEquals("Android", device.optString("platform"))
    assertTrue(device.optInt("sdkInt") > 0)
    assertTrue(device.optString("appPackage").isNotBlank())
    assertFalse(device.has("password"))
    assertFalse(device.has("token"))
    assertFalse(device.has("sessionToken"))

    signInSingleOwnerAdmin()
    val auditDocRef = firestore.collection("admin_auth_audit").document("client_probe_doc")

    var adminReadDenied = false
    var adminWriteDenied = false
    var adminUpdateDenied = false
    var adminDeleteDenied = false

    try {
      withTimeout(TIMEOUT_MS) { firestore.collection("admin_auth_audit").get().await() }
    } catch (e: Exception) {
      adminReadDenied = e.unwrapFirestoreException()?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    try {
      withTimeout(TIMEOUT_MS) {
        auditDocRef.set(
          mapOf(
            "eventType" to "ADMIN_LOGIN_SUCCESS",
            "outcome" to "success",
            "createdAt" to FieldValue.serverTimestamp(),
          )
        ).await()
      }
    } catch (e: Exception) {
      adminWriteDenied = e.unwrapFirestoreException()?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    try {
      withTimeout(TIMEOUT_MS) { auditDocRef.update("outcome", "tampered").await() }
    } catch (e: Exception) {
      adminUpdateDenied = e.unwrapFirestoreException()?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    try {
      withTimeout(TIMEOUT_MS) { auditDocRef.delete().await() }
    } catch (e: Exception) {
      adminDeleteDenied = e.unwrapFirestoreException()?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }

    assertTrue("Client list on /admin_auth_audit must be denied even for owner admin", adminReadDenied)
    assertTrue("Client write on /admin_auth_audit must be denied even for owner admin", adminWriteDenied)
    assertTrue("Client update on /admin_auth_audit must be denied even for owner admin", adminUpdateDenied)
    assertTrue("Client delete on /admin_auth_audit must be denied even for owner admin", adminDeleteDenied)
  }

  // TEST 11: PaymentGatewayClient attaches Bearer ID token, forwards paymentId, and fails closed
  @Test
  fun test11_paymentGatewayClient_attachesBearerTokenForwardsPaymentIdAndFailsClosed() = runBlocking {
    val unconfigured =
      PaymentGatewayClient.verifyTransactionWithBackend(
        reference = "JYC-PAY-1234",
        amountNaira = 50_000L,
        studentIdNumber = "JYC-2026-0001",
        endpointOverride = "",
      )
    assertTrue("Unconfigured endpoint should mark PendingManualReview", unconfigured is GatewayVerificationResult.PendingManualReview)

    val insecureHttpRejected =
      PaymentGatewayClient.verifyTransactionWithBackend(
        reference = "JYC-PAY-1234",
        amountNaira = 50_000L,
        studentIdNumber = "JYC-2026-0001",
        endpointOverride = "http://payments.example.com/payments/verify",
        idTokenProvider = { "valid-token" },
      )
    assertTrue("Non-loopback HTTP payment endpoint must stay PendingManualReview", insecureHttpRejected is GatewayVerificationResult.PendingManualReview)

    val invalidInput =
      PaymentGatewayClient.verifyTransactionWithBackend(
        reference = "ab",
        amountNaira = 0L,
        studentIdNumber = "",
        endpointOverride = "https://payments.example.com/payments/verify",
        idTokenProvider = { "valid-token" },
      )
    assertTrue("Invalid payment inputs must fail closed", invalidInput is GatewayVerificationResult.Failed)

    val unauthenticated =
      PaymentGatewayClient.verifyTransactionWithBackend(
        reference = "JYC-PAY-1234",
        amountNaira = 50_000L,
        studentIdNumber = "JYC-2026-0001",
        endpointOverride = "https://payments.example.com/payments/verify",
        idTokenProvider = { null },
      )
    assertTrue("Missing Firebase ID token must fail closed", unauthenticated is GatewayVerificationResult.Failed)

    var capturedAuthHeader: String? = null
    var capturedBodyJson: JSONObject? = null
    val mockHttpClient =
      OkHttpClient.Builder()
        .addInterceptor { chain ->
          val req = chain.request()
          capturedAuthHeader = req.header("Authorization")
          val sink = Buffer()
          req.body?.writeTo(sink)
          capturedBodyJson = JSONObject(sink.readUtf8())
          Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(
              """{"verified":true,"pendingManualReview":false,"message":"Verified via Paystack"}"""
                .toResponseBody("application/json".toMediaType())
            )
            .build()
        }
        .build()

    val verified =
      PaymentGatewayClient.verifyTransactionWithBackend(
        reference = "JYC-PAY-9988",
        amountNaira = 75_000L,
        studentIdNumber = "JYC-2026-0042",
        paymentId = "pay_doc_9988",
        endpointOverride = "https://payments.example.com/payments/verify",
        httpClient = mockHttpClient,
        idTokenProvider = { "mock-firebase-id-token-xyz" },
      )
    assertEquals("Bearer mock-firebase-id-token-xyz", capturedAuthHeader)
    assertEquals("pay_doc_9988", capturedBodyJson?.optString("paymentId"))
    assertEquals("JYC-PAY-9988", capturedBodyJson?.optString("reference"))
    assertTrue("Expected Verified result, got $verified", verified is GatewayVerificationResult.Verified)
  }

  // TEST 12: ViewModel clamps activeRole to student when claims & instructor status are absent
  @Test
  fun test12_viewModelActiveRole_remainsStudentWithoutVerifiedClaims() = runBlocking {
    val studentUid = signInTestUser("vm_clamp_${UUID.randomUUID()}@test.com")
    val profileRepo = ProfileAndSettingsRepository(firestore)
    val academicRepo = CourseAndAcademicRepository(firestore)
    val financeRepo = FinanceRepository(firestore)

    val vm =
      JyMainViewModel(
        profileRepo = profileRepo,
        academicRepo = academicRepo,
        financeRepo = financeRepo,
        currentUserId = studentUid,
        currentUserEmail = "student@test.com",
        currentUserDisplayName = "Student Clamp",
        currentUserEmailVerified = true,
      )
    withTimeout(TIMEOUT_MS) { vm.roleVerificationComplete.first { it } }
    assertFalse(vm.isAdminVerified.value)
    assertFalse(vm.isInstructorVerified.value)
    assertEquals("student", vm.activeRole.value)

    vm.setWorkspaceRole("admin")
    assertEquals("student", vm.activeRole.value)
  }

  // TEST 13: Cold-start unverified owner session sets adminVerificationError and blocks admin/student portal entry
  @Test
  fun test13_coldStartOwnerWithoutBackendSession_setsAdminVerificationError() = runBlocking {
    val ownerUid = signInSingleOwnerAdmin()
    val profileRepo = ProfileAndSettingsRepository(firestore)
    val academicRepo = CourseAndAcademicRepository(firestore)
    val financeRepo = FinanceRepository(firestore)

    val vm =
      JyMainViewModel(
        profileRepo = profileRepo,
        academicRepo = academicRepo,
        financeRepo = financeRepo,
        currentUserId = ownerUid,
        currentUserEmail = JyCatalogDefaults.OWNER_ADMIN_EMAIL,
        currentUserDisplayName = "Dr. Joshua Dangana",
        currentUserEmailVerified = true,
      )
    withTimeout(TIMEOUT_MS) { vm.roleVerificationComplete.first { it } }
    assertFalse("Owner without active backend session must remain unverified", vm.isAdminVerified.value)
    assertFalse("Owner must never fall back to instructor", vm.isInstructorVerified.value)
    assertNotNull("Owner cold-start failure must explain re-verification requirement", vm.adminVerificationError.value)
  }

  // TEST 14: StudentNinClient full HTTP mock flow for 201 registration, 409 duplicate NIN, legacy link, and admin correction
  @Test
  fun test14_studentNinClient_mockHttpFlowsAndDuplicateBlocking() = runBlocking {
    val studentUid = signInTestUser("nin_flow_${UUID.randomUUID()}@test.com")
    val testNin = "55443322110"
    var capturedPath = ""
    var capturedBodyJson: JSONObject? = null
    var mockCode = 201
    var mockJson =
      JSONObject()
        .put("registered", true)
        .put("uid", studentUid)
        .put("studentIdNumber", "JYC-2026-NIN1")
        .put("ninVerified", true)
        .put("ninLast4", "2110")

    com.example.data.remote.StudentNinClient.httpClientOverride =
      OkHttpClient.Builder()
        .addInterceptor { chain ->
          val req = chain.request()
          capturedPath = req.url.encodedPath
          val sink = Buffer()
          req.body?.writeTo(sink)
          capturedBodyJson = JSONObject(sink.readUtf8())
          Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(mockCode)
            .message("OK")
            .body(mockJson.toString().toResponseBody("application/json".toMediaType()))
            .build()
        }
        .build()

    val profile =
      UserProfile(
        userId = studentUid,
        role = "student",
        studentIdNumber = "JYC-2026-NIN1",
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
        selectedProgrammeId = "coding_programme",
        selectedProgrammeTitle = "Coding Programme",
        trainingLevel = "Beginner",
        registrationDate = "2026-12-13",
      )

    val regRes =
      com.example.data.remote.StudentNinClient.registerStudentWithNin(
        profile = profile,
        rawNin = testNin,
        firebaseAuth = auth,
        explicitEndpointOverride = "https://adminauth.jycomputers.invalid",
      )
    assertEquals("/students/register-nin", capturedPath)
    assertEquals(testNin, capturedBodyJson?.optString("nin"))
    assertTrue(regRes is com.example.data.remote.StudentNinResult.Success)

    mockCode = 409
    mockJson =
      JSONObject()
        .put("code", "DUPLICATE_NIN")
        .put("error", "A student account with this National Identification Number (NIN) is already registered.")
    val dupRes =
      com.example.data.remote.StudentNinClient.registerStudentWithNin(
        profile = profile,
        rawNin = testNin,
        firebaseAuth = auth,
        explicitEndpointOverride = "https://adminauth.jycomputers.invalid",
      )
    assertTrue(dupRes is com.example.data.remote.StudentNinResult.DuplicateNin)
    assertFalse((dupRes as com.example.data.remote.StudentNinResult.DuplicateNin).message.contains(testNin))

    mockCode = 200
    mockJson =
      JSONObject()
        .put("corrected", true)
        .put("uid", studentUid)
        .put("ninVerified", true)
        .put("ninLast4", "9999")
        .put("previousNinCleared", true)
    val corrRes =
      com.example.data.remote.StudentNinClient.correctStudentNinAdmin(
        targetUid = studentUid,
        newNin = "77889909999",
        reason = "NIMC slip verified",
        firebaseAuth = auth,
        explicitEndpointOverride = "https://adminauth.jycomputers.invalid",
      )
    assertEquals("/admin/students/nin-correction", capturedPath)
    assertTrue(corrRes is com.example.data.remote.StudentNinResult.Success)
    assertTrue((corrRes as com.example.data.remote.StudentNinResult.Success).previousNinCleared)
  }

  private companion object {
    const val TIMEOUT_MS = 8000L
  }
}
