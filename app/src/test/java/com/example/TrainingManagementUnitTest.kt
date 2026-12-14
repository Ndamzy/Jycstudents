package com.example

import com.example.data.model.Certificate
import com.example.data.model.Enrollment
import com.example.data.model.JyCatalogDefaults
import com.example.data.model.StudentRegistrationDraft
import com.example.data.model.TrainingSessionConfig
import com.example.data.model.UserProfile
import com.example.ui.navigation.AppRoutes
import com.example.util.PreferencesManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TrainingManagementUnitTest {

  @Test
  fun computeExpectedEndDate_handlesWeeksMonthsAndYears() {
    assertEquals("2026-12-22", JyCatalogDefaults.computeExpectedEndDate("2026-12-01", "3 Weeks"))
    assertEquals("2027-01-01", JyCatalogDefaults.computeExpectedEndDate("2026-12-01", "1 Month"))
    assertEquals("2027-02-01", JyCatalogDefaults.computeExpectedEndDate("2026-12-01", "2 Months"))
    assertEquals("2027-06-01", JyCatalogDefaults.computeExpectedEndDate("2026-12-01", "6 Months"))
    assertEquals("2027-12-01", JyCatalogDefaults.computeExpectedEndDate("2026-12-01", "1 Year"))
    assertEquals("", JyCatalogDefaults.computeExpectedEndDate("invalid-date", "3 Months"))
  }

  @Test
  fun validateTrainingDates_enforcesValidIsoOrder() {
    assertNull(JyCatalogDefaults.validateTrainingDates("2026-12-01", "2027-03-01"))
    assertNull(JyCatalogDefaults.validateTrainingDates("2026-12-01", "2026-12-01"))
    assertNotNull(JyCatalogDefaults.validateTrainingDates("2026-12-10", "2026-12-01"))
    assertNotNull(JyCatalogDefaults.validateTrainingDates("2026-02-30", "2026-04-01"))
    assertNotNull(JyCatalogDefaults.validateTrainingDates("2026-12-01", "not-a-date"))
  }

  @Test
  fun computeBalanceDueDate_defaultsToOneMonthAfterStart() {
    assertEquals("2027-01-15", JyCatalogDefaults.computeBalanceDueDate("2026-12-15"))
    assertEquals("2026-03-01", JyCatalogDefaults.computeBalanceDueDate("2026-02-01"))
  }

  @Test
  fun tuitionPolicy_enforces100PercentForComputerBasicsAnd70PercentForOtherCourses() {
    assertTrue(JyCatalogDefaults.isComputerBasicsProgramme("basic_computer_course"))
    assertTrue(JyCatalogDefaults.isComputerBasicsProgramme("computer_appreciation"))
    assertTrue(JyCatalogDefaults.isComputerBasicsProgramme("computer_fundamentals"))
    assertFalse(JyCatalogDefaults.isComputerBasicsProgramme("coding_programme"))
    assertFalse(JyCatalogDefaults.isComputerBasicsProgramme("diploma_2"))

    // 100% upfront for Computer Basics (₦25,000)
    assertEquals(25_000L, JyCatalogDefaults.computeMinimumPaymentNaira(25_000L, 0L, requiresFullUpfront = true))

    // 70% initial deposit minimum for Coding Programme (₦450,000 -> ₦315,000)
    assertEquals(315_000L, JyCatalogDefaults.computeMinimumPaymentNaira(450_000L, 0L, requiresFullUpfront = false))

    // Subsequent balance installment allowed after initial 70% deposit
    assertEquals(1L, JyCatalogDefaults.computeMinimumPaymentNaira(450_000L, 315_000L, requiresFullUpfront = false))

    // Fully paid has 0 minimum payment remaining
    assertEquals(0L, JyCatalogDefaults.computeMinimumPaymentNaira(450_000L, 450_000L, requiresFullUpfront = false))
  }

  @Test
  fun derivePaymentDisplayStatus_returnsExactLabels() {
    assertEquals(
      "Fully Paid",
      JyCatalogDefaults.derivePaymentDisplayStatus(totalFeeNaira = 50_000L, amountPaidNaira = 50_000L),
    )
    assertEquals(
      "Pending Verification",
      JyCatalogDefaults.derivePaymentDisplayStatus(
        totalFeeNaira = 50_000L,
        amountPaidNaira = 0L,
        hasPendingVerification = true,
      ),
    )
    assertEquals(
      "Partially Paid",
      JyCatalogDefaults.derivePaymentDisplayStatus(
        totalFeeNaira = 50_000L,
        amountPaidNaira = 35_000L,
        hasPendingVerification = false,
      ),
    )
    assertEquals(
      "Rejected",
      JyCatalogDefaults.derivePaymentDisplayStatus(
        totalFeeNaira = 50_000L,
        amountPaidNaira = 0L,
        hasPendingVerification = false,
        hasRejectedOnly = true,
      ),
    )
    assertEquals(
      "Unpaid",
      JyCatalogDefaults.derivePaymentDisplayStatus(totalFeeNaira = 50_000L, amountPaidNaira = 0L),
    )
  }

  @Test
  fun sessionCapacityAndDefaultCatalog_respectLimitsAnd26Programmes() {
    assertTrue(JyCatalogDefaults.hasSessionCapacity(maxCapacity = 15, activeEnrolledCount = 14))
    assertFalse(JyCatalogDefaults.hasSessionCapacity(maxCapacity = 15, activeEnrolledCount = 15))
    assertFalse(JyCatalogDefaults.hasSessionCapacity(maxCapacity = 0, activeEnrolledCount = 0))

    assertTrue(JyCatalogDefaults.DEFAULT_PROGRAMMES.size >= 26)
    assertEquals(6, JyCatalogDefaults.DEFAULT_TRAINING_SESSIONS.size)
    assertEquals(setOf("abuja_morning", "abuja_afternoon", "abuja_evening", "nasarawa_morning", "nasarawa_afternoon", "nasarawa_evening"),
      JyCatalogDefaults.DEFAULT_TRAINING_SESSIONS.map { it.id }.toSet())
  }

  @Test
  fun registrationDraftRoundTrip_preservesAllStepsWithoutStoringNin() {
    val draft =
      StudentRegistrationDraft(
        currentStep = 4,
        fullName = "Amina Bello",
        gender = "Female",
        dateOfBirth = "2001-09-12",
        phone = "08031234567",
        whatsappNumber = "08031234567",
        email = "amina@example.com",
        nationality = "Nigerian",
        residentialAddress = "Karu, Nasarawa State",
        stateOfOrigin = "Nasarawa",
        localGovernmentArea = "Karu",
        highestQualification = "HND / B.Sc.",
        institutionName = "Federal Polytechnic Nasarawa",
        academicStatus = "Graduated",
        areaOfSpecialization = "Computer Science",
        computerKnowledgeLevel = "Intermediate",
        previousTraining = "MS Office Basics",
        existingSkills = "Typing",
        nextOfKin = "Musa Bello",
        nextOfKinRelationship = "Parent",
        nextOfKinPhone = "08039990000",
        nextOfKinAltPhone = "08038880000",
        guardianName = "Musa Bello",
        guardianPhone = "08039990000",
        programmeId = "coding_programme",
        trainingLevel = "Intermediate",
        startDate = "2026-12-20",
        expectedEndDate = "2027-06-20",
        trainingSessionId = "nasarawa_morning",
        trainingLocation = JyCatalogDefaults.LOCATION_NASARAWA,
        trainingMode = JyCatalogDefaults.MODE_PHYSICAL,
        declarationAccepted = true,
      )

    val json = PreferencesManager.encodeRegistrationDraft(draft)
    assertFalse("Draft JSON must never contain a raw NIN field", json.contains("\"nin\"", ignoreCase = true))
    val decoded = PreferencesManager.decodeRegistrationDraft(json)
    assertEquals(draft, decoded)
  }

  @Test
  fun backwardCompatibleModelsAndAdminRoutes_preserveSecurityInvariants() {
    val legacyUser = UserProfile(userId = "u1", fullName = "Legacy User")
    assertEquals("upcoming", legacyUser.trainingStatus)
    assertEquals(JyCatalogDefaults.LOCATION_ABUJA, legacyUser.trainingLocation)
    assertEquals(JyCatalogDefaults.MODE_PHYSICAL, legacyUser.trainingMode)

    val enrollment = Enrollment(id = "e1", totalFeeNaira = 80_000L, amountPaidNaira = 56_000L)
    assertEquals(24_000L, enrollment.outstandingNaira)

    val cert = Certificate(id = "c1", courseDuration = "6 Months", trainingLocation = JyCatalogDefaults.LOCATION_NASARAWA)
    assertEquals("6 Months", cert.courseDuration)

    val session = TrainingSessionConfig(id = "s1", maxCapacity = 15, active = true)
    assertEquals(15, session.maxCapacity)

    assertTrue(AppRoutes.ADMIN_ONLY_ROUTES.contains(AppRoutes.REGISTRATION))
    assertTrue(AppRoutes.ADMIN_ONLY_ROUTES.contains(AppRoutes.ADMIN_SESSIONS))
    assertTrue(AppRoutes.ADMIN_ONLY_ROUTES.contains(AppRoutes.ADMIN_STUDENTS))
  }
}
