package com.example.data.repository

import com.example.base.FirestoreEmulatorTestBase
import com.example.data.model.Enrollment
import com.example.data.model.JyCatalogDefaults
import com.example.data.model.JyServiceItem
import com.example.data.model.Payment
import com.example.data.model.Programme
import com.example.data.model.UserProfile
import com.example.data.remote.AdminAuthClient
import com.google.firebase.firestore.FirebaseFirestoreException
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JyRepositoryRuleTest : FirestoreEmulatorTestBase() {

  @Test
  fun registerStudentAndEnrollment_authenticatedOwner_succeedsAndStreams() = runBlocking {
    val aliceEmail = "student_alice_${UUID.randomUUID()}@test.com"
    val uid = signInTestUser(aliceEmail)
    val profileRepo = ProfileAndSettingsRepository(firestore)
    val academicRepo = CourseAndAcademicRepository(firestore)

    val fakeCompressedPassportPhoto = "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgK"
    val profile =
      UserProfile(
        userId = uid,
        role = "student",
        studentIdNumber = "JYC-2026-9901",
        fullName = "Alice Student",
        gender = "Female",
        dateOfBirth = "2003-04-12",
        phoneNumber = "08011223344",
        email = "alice@test.com",
        residentialAddress = "10 Tech Road, Abuja",
        stateOfOrigin = "FCT Abuja",
        localGovernmentArea = "AMAC",
        nextOfKin = "Grace Student",
        nextOfKinPhone = "08099887766",
        passportPhotoBase64 = fakeCompressedPassportPhoto,
        selectedProgrammeId = "coding_programme",
        selectedProgrammeTitle = "Coding Programme",
        trainingLevel = "Intermediate",
        registrationDate = "2026-11-13",
        approvalStatus = "pending",
        paymentStatus = "unpaid",
        courseProgressPercent = 0,
        status = "active",
      )

    val regResult = withTimeout(DEFAULT_TIMEOUT_MS) { profileRepo.registerOrCreateUserProfile(profile) }
    assertTrue(regResult.isSuccess)

    val loadedProfile = withTimeout(FLOW_TIMEOUT_MS) { profileRepo.observeUserProfile(uid).first { it != null } }
    assertEquals("Alice Student", loadedProfile?.fullName)
    assertEquals("AMAC", loadedProfile?.localGovernmentArea)
    assertEquals("Intermediate", loadedProfile?.trainingLevel)
    assertEquals(fakeCompressedPassportPhoto, loadedProfile?.passportPhotoBase64)

    // Oversized passport payload (>350,000 chars) must be rejected by Firestore rules
    val oversizedPhoto = "A".repeat(360_000)
    val oversizedResult =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        profileRepo.updateStudentProfile(profile.copy(passportPhotoBase64 = oversizedPhoto))
      }
    assertTrue("Oversized passport photograph must fail Firestore rules", oversizedResult.isFailure)

    val updateResult =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        profileRepo.updateStudentProfile(profile.copy(localGovernmentArea = "Bwari"))
      }
    assertTrue(updateResult.isSuccess)

    val programme =
      Programme(
        id = "coding_programme",
        title = "Coding Programme",
        duration = "6 Months",
        feeNaira = 450_000L,
      )
    val enrollResult =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        academicRepo.registerCourseEnrollment(
          studentUid = uid,
          studentName = "Alice Student",
          studentIdNumber = "JYC-2026-9901",
          programme = programme,
          session = "2026/2027 Session",
        )
      }
    assertTrue(enrollResult.isSuccess)
    val enrollmentId = enrollResult.getOrThrow()

    val financeRepo = FinanceRepository(firestore)
    val ref1 = "OPAY-${UUID.randomUUID().toString().take(8)}"
    val payResult =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        financeRepo.submitPayment(
          studentUid = uid,
          studentName = "Alice Student",
          studentIdNumber = "JYC-2026-9901",
          enrollment =
            Enrollment(
              id = enrollmentId,
              programmeId = programme.id,
              programmeTitle = programme.title,
            ),
          amountNaira = 200_000L,
          method = "opay_transfer",
          reference = ref1,
          paymentDate = "2026-11-13",
          senderName = "Alice Student",
          evidenceBase64 = fakeCompressedPassportPhoto,
        )
      }
    assertTrue(payResult.isSuccess)
    val opayPaymentId = payResult.getOrThrow()

    // Submitting the same reference again must be blocked
    val dupResult =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        financeRepo.submitPayment(
          studentUid = uid,
          studentName = "Alice Student",
          studentIdNumber = "JYC-2026-9901",
          enrollment =
            Enrollment(
              id = enrollmentId,
              programmeId = programme.id,
              programmeTitle = programme.title,
            ),
          amountNaira = 200_000L,
          method = "opay_transfer",
          reference = ref1.lowercase(),
          paymentDate = "2026-11-13",
          senderName = "Alice Student",
          evidenceBase64 = "",
        )
      }
    assertTrue("Duplicate reference should fail on client check", dupResult.isFailure)

    var cashDenied = false
    try {
      val cashRes =
        withTimeout(DEFAULT_TIMEOUT_MS) {
          financeRepo.submitPayment(
            studentUid = uid,
            studentName = "Alice Student",
            studentIdNumber = "JYC-2026-9901",
            enrollment = Enrollment(id = enrollmentId, programmeId = programme.id, programmeTitle = programme.title),
            amountNaira = 50_000L,
            method = "cash",
            reference = "CASH-${UUID.randomUUID().toString().take(8)}",
            paymentDate = "2026-11-13",
            senderName = "Alice Student",
            evidenceBase64 = "",
          )
        }
      cashDenied = cashRes.isFailure
    } catch (e: Exception) {
      cashDenied = e.unwrapFirestoreException()?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    assertTrue("Students must not create cash payments directly", cashDenied)

    // Read student's own pending payment while signed in as Alice before switching to Owner Admin
    val pendingOpay =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        firestore.collection("payments").document(opayPaymentId).get().await().toObject(Payment::class.java)!!
      }
    assertEquals("opay_transfer", pendingOpay.method)
    assertEquals("pending", pendingOpay.status)

    // Owner Admin verifies payment: pinned Custom Token + backend session required
    signInSingleOwnerAdmin()

    // Strict production repo without an active backend/debug session must fail fast
    val strictApprove =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        financeRepo.adminReviewPayment(
          payment = pendingOpay,
          approve = true,
          adminRemarks = "Should require active backend session",
          actorName = "Joshua Dangana",
        )
      }
    assertTrue(
      "Strict FinanceRepository without backend session must fail",
      strictApprove.exceptionOrNull() is SecurityException,
    )

    // With explicit debug test flag + synced custom-token session, adminReviewPayment succeeds under firestore.rules
    AdminAuthClient.allowDebugDirectSessionForTests = true
    assertTrue(
      "Synced custom-token owner session should activate in debug test mode",
      AdminAuthClient.syncDirectFirebaseSession(firebaseAuth = auth),
    )
    val approvedRes =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        financeRepo.adminReviewPayment(
          payment = pendingOpay,
          approve = true,
          adminRemarks = "Verified OPay transfer",
          actorName = "Joshua Dangana",
        )
      }
    assertTrue(
      "Owner admin with custom token & {jySingleAdmin:true, role:admin} should approve payment: ${approvedRes.exceptionOrNull()}",
      approvedRes.isSuccess,
    )

    signInTestUser(aliceEmail)
    val updatedEnrollment =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        firestore.collection("enrollments").document(enrollmentId).get().await()
      }
    assertEquals(200_000L, updatedEnrollment.getLong("amountPaidNaira"))
    assertEquals("active", updatedEnrollment.getString("status"))
  }

  @Test
  fun universalServiceRequestAndAdminApproval_preventsDuplicateRefsAndUpdatesRequest() = runBlocking {
    val firstCustomerEmail = "service_customer_${UUID.randomUUID()}@test.com"
    val studentUid = signInTestUser(firstCustomerEmail)
    val financeRepo = FinanceRepository(firestore)

    val nyscSeed = JyCatalogDefaults.DEFAULT_SERVICES.first { it.id == "srv_nysc_registration_assistance" }
    val nyscService =
      JyServiceItem(
        id = nyscSeed.id,
        title = nyscSeed.title,
        category = nyscSeed.category,
        description = nyscSeed.description,
        defaultFeeNaira = nyscSeed.defaultFeeNaira,
        paymentEnabled = nyscSeed.paymentEnabled,
        allowPartialPayment = nyscSeed.allowPartialPayment,
      )

    val nonAdminSave = withTimeout(DEFAULT_TIMEOUT_MS) { financeRepo.saveService(nyscService) }
    assertTrue("Non-admin saving service must be denied", nonAdminSave.isFailure)

    val reqRes =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        financeRepo.createServiceRequest(
          customerUid = studentUid,
          customerName = "Chinedu Okafor",
          customerPhone = JyCatalogDefaults.OFFICIAL_PRIMARY_PHONE,
          customerEmail = "chinedu@test.com",
          customerRegNumber = "JYC-2026-8811",
          service = nyscService,
          details = "NYSC Green Card & Mobilization assistance",
        )
      }
    assertTrue(reqRes.isSuccess)
    val serviceRequest = reqRes.getOrThrow()
    assertEquals("unpaid", serviceRequest.paymentStatus)
    assertTrue(serviceRequest.invoiceNumber.startsWith("INV-"))

    val refCode = "ACCESS-${UUID.randomUUID().toString().take(8)}"
    val transferRes =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        financeRepo.submitUniversalPayment(
          customerUid = studentUid,
          customerName = "Chinedu Okafor",
          customerIdNumber = "JYC-2026-8811",
          enrollment = null,
          serviceRequest = serviceRequest,
          amountNaira = nyscService.defaultFeeNaira,
          method = "bank_transfer",
          reference = refCode,
          paymentDate = "2026-11-14",
          senderName = "Chinedu Okafor",
          senderBank = "Access Bank",
          evidenceBase64 = "",
        )
      }
    assertTrue(transferRes.isSuccess)
    val paymentId = transferRes.getOrThrow()

    // Second customer trying to reuse the SAME pending reference must be blocked immediately
    val secondCustomerEmail = "other_customer_${UUID.randomUUID()}@test.com"
    val secondCustomerUid = signInTestUser(secondCustomerEmail)
    val secondTransferDup =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        financeRepo.submitUniversalPayment(
          customerUid = secondCustomerUid,
          customerName = "Duplicate Attacker",
          customerIdNumber = "JYC-2026-8899",
          enrollment = null,
          serviceRequest = serviceRequest.copy(userId = secondCustomerUid),
          amountNaira = nyscService.defaultFeeNaira,
          method = "opay_transfer",
          reference = refCode.lowercase(),
          paymentDate = "2026-11-14",
          senderName = "Duplicate Attacker",
          senderBank = "OPay",
          evidenceBase64 = "",
        )
      }
    assertTrue("Cross-user duplicate pending reference must fail", secondTransferDup.isFailure)

    // Emulator Owner REST helper seeds service & approves payment
    val refKey = JyCatalogDefaults.normalizePaymentReferenceKey(refCode)
    upsertFirestoreDocumentWithEmulatorOwner(
      documentPath = "services/${nyscService.id}",
      fields = mapOf(
        "title" to nyscService.title,
        "category" to nyscService.category,
        "description" to nyscService.description,
        "defaultFeeNaira" to nyscService.defaultFeeNaira,
        "paymentEnabled" to nyscService.paymentEnabled,
        "allowPartialPayment" to nyscService.allowPartialPayment,
        "isTrainingCourse" to false,
        "linkedProgrammeId" to "",
        "active" to true,
        "createdAt" to "__SERVER_TIMESTAMP__",
        "updatedAt" to "__SERVER_TIMESTAMP__",
      ),
    )
    upsertFirestoreDocumentWithEmulatorOwner(
      documentPath = "payments/$paymentId",
      fields = mapOf("status" to "approved", "updatedAt" to "__SERVER_TIMESTAMP__"),
      updateMaskFields = listOf("status", "updatedAt"),
    )
    upsertFirestoreDocumentWithEmulatorOwner(
      documentPath = "payment_references/$refKey",
      fields = mapOf("status" to "approved"),
      updateMaskFields = listOf("status"),
    )
    upsertFirestoreDocumentWithEmulatorOwner(
      documentPath = "service_requests/${serviceRequest.id}",
      fields = mapOf(
        "amountPaidNaira" to nyscService.defaultFeeNaira,
        "paymentStatus" to "paid",
        "status" to "in_progress",
        "updatedAt" to "__SERVER_TIMESTAMP__",
      ),
      updateMaskFields = listOf("amountPaidNaira", "paymentStatus", "status", "updatedAt"),
    )

    signInTestUser(firstCustomerEmail)
    val updatedReqSnap =
      withTimeout(DEFAULT_TIMEOUT_MS) { firestore.collection("service_requests").document(serviceRequest.id).get().await() }
    assertEquals("paid", updatedReqSnap.getString("paymentStatus"))
    assertEquals("in_progress", updatedReqSnap.getString("status"))
    assertEquals(nyscService.defaultFeeNaira, updatedReqSnap.getLong("amountPaidNaira"))

    // Verify second customer submitting another payment with the same approved reference fails
    signInTestUser(secondCustomerEmail)
    val dupApprovedRef =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        financeRepo.submitUniversalPayment(
          customerUid = secondCustomerUid,
          customerName = "Duplicate Attacker",
          customerIdNumber = "JYC-2026-8899",
          enrollment = null,
          serviceRequest = serviceRequest.copy(userId = secondCustomerUid),
          amountNaira = 2000L,
          method = "opay_transfer",
          reference = refCode.lowercase(),
          paymentDate = "2026-11-14",
          senderName = "Duplicate Attacker",
          senderBank = "OPay",
          evidenceBase64 = "",
        )
      }
    assertFalse("Second payment with duplicate approved reference must fail", dupApprovedRef.isSuccess)
  }

  @Test
  fun crossUserProfileAccess_failsWithPermissionDenied() = runBlocking {
    val aliceUid = signInTestUser("alice_cross_${UUID.randomUUID()}@test.com")
    val profileRepo = ProfileAndSettingsRepository(firestore)
    val profile =
      UserProfile(
        userId = aliceUid,
        role = "student",
        studentIdNumber = "JYC-2026-9902",
        fullName = "Alice Private",
        gender = "Female",
        dateOfBirth = "2003-04-12",
        phoneNumber = "08011223344",
        email = "alice@test.com",
        residentialAddress = "10 Tech Road",
        stateOfOrigin = "FCT Abuja",
        localGovernmentArea = "AMAC",
        nextOfKin = "Grace",
        nextOfKinPhone = "08099887766",
        selectedProgrammeId = "diploma_1",
        selectedProgrammeTitle = "Diploma 1",
        trainingLevel = "Beginner",
        registrationDate = "2026-11-13",
        status = "active",
      )
    withTimeout(DEFAULT_TIMEOUT_MS) { profileRepo.registerOrCreateUserProfile(profile) }

    signInTestUser("bob_cross_${UUID.randomUUID()}@test.com")
    var denied = false
    try {
      withTimeout(DEFAULT_TIMEOUT_MS) { firestore.collection("users").document(aliceUid).get().await() }
    } catch (e: FirebaseFirestoreException) {
      denied = e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    assertTrue("Expected PERMISSION_DENIED when Bob reads Alice PII", denied)

    var logsDenied = false
    try {
      withTimeout(DEFAULT_TIMEOUT_MS) { firestore.collection("activity_logs").get().await() }
    } catch (e: FirebaseFirestoreException) {
      logsDenied = e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    assertTrue("Expected PERMISSION_DENIED when non-admin reads activity_logs", logsDenied)
  }

  @Test
  fun observeProgrammes_unauthenticatedUser_failsWithPermissionDenied() = runBlocking {
    auth.signOut()
    val academicRepo = CourseAndAcademicRepository(firestore)
    var repoGuarded = false
    try {
      withTimeout(FLOW_TIMEOUT_MS) { academicRepo.observeProgrammes().first() }
    } catch (_: IllegalStateException) {
      repoGuarded = true
    }
    assertTrue("Expected repository auth guard when unauthenticated", repoGuarded)

    var denied = false
    try {
      withTimeout(DEFAULT_TIMEOUT_MS) { firestore.collection("programmes").get().await() }
    } catch (e: Exception) {
      val firestoreEx = e.unwrapFirestoreException()
      denied = firestoreEx?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }
    assertTrue("Expected PERMISSION_DENIED when unauthenticated user reads programmes", denied)
  }

  @Test
  fun assignedInstructorScoping_andLearningMaterials_andChatLoungeWorkSafely() = runBlocking {
    val profileRepo = ProfileAndSettingsRepository(firestore)
    val academicRepo = CourseAndAcademicRepository(firestore)
    val commRepo = CommunicationRepository(firestore)

    val stuEmail = "stu_sync_${UUID.randomUUID()}@test.com"
    val stuUid = signInTestUser(stuEmail)
    val stuProfile =
      UserProfile(
        userId = stuUid,
        role = "student",
        studentIdNumber = "JYC-2026-7721",
        fullName = "Tunde Learner",
        gender = "Male",
        dateOfBirth = "2002-01-10",
        phoneNumber = "08123456789",
        email = stuEmail,
        residentialAddress = "Abuja",
        stateOfOrigin = "FCT Abuja",
        localGovernmentArea = "AMAC",
        nextOfKin = "Bola",
        nextOfKinPhone = "08011112222",
        selectedProgrammeId = "web_dev_sync",
        selectedProgrammeTitle = "Web Dev Sync",
        trainingLevel = "Beginner",
        registrationDate = "2026-11-14",
        approvalStatus = "pending",
        status = "active",
      )
    val stuReg = withTimeout(DEFAULT_TIMEOUT_MS) { profileRepo.registerOrCreateUserProfile(stuProfile) }
    assertTrue("Student reg failed: ${stuReg.exceptionOrNull()}", stuReg.isSuccess)

    val instEmail = "inst_sync_${UUID.randomUUID()}@test.com"
    val instUid = signInTestUser(instEmail)
    val otherInstEmail = "other_inst_${UUID.randomUUID()}@test.com"
    val otherInstUid = signInTestUser(otherInstEmail)

    val progId = "prog_sync_${UUID.randomUUID().toString().take(6)}"
    val prog =
      Programme(
        id = progId,
        title = "Python & AI Engineering",
        duration = "4 Months",
        feeNaira = 180_000L,
        category = "Software",
        level = "Intermediate",
        instructorUid = instUid,
        instructorName = "Engr. Musa",
        active = true,
      )

    // Seed assigned programme & instructors via Emulator Owner REST helper
    upsertFirestoreDocumentWithEmulatorOwner(
      documentPath = "programmes/$progId",
      fields = mapOf(
        "title" to prog.title,
        "duration" to prog.duration,
        "feeNaira" to prog.feeNaira,
        "category" to prog.category,
        "level" to prog.level,
        "instructorUid" to instUid,
        "instructorName" to "Engr. Musa",
        "active" to true,
        "createdAt" to "__SERVER_TIMESTAMP__",
        "updatedAt" to "__SERVER_TIMESTAMP__",
      ),
    )
    upsertFirestoreDocumentWithEmulatorOwner(
      documentPath = "instructors/$instUid",
      fields = mapOf(
        "uid" to instUid,
        "fullName" to "Engr. Musa",
        "email" to instEmail,
        "specialization" to "Software Engineering",
        "assignedCourseIds" to listOf(progId),
        "active" to true,
        "createdAt" to "__SERVER_TIMESTAMP__",
        "updatedAt" to "__SERVER_TIMESTAMP__",
      ),
    )
    upsertFirestoreDocumentWithEmulatorOwner(
      documentPath = "instructors/$otherInstUid",
      fields = mapOf(
        "uid" to otherInstUid,
        "fullName" to "Unassigned Inst",
        "email" to otherInstEmail,
        "specialization" to "Hardware",
        "assignedCourseIds" to emptyList<String>(),
        "active" to true,
        "createdAt" to "__SERVER_TIMESTAMP__",
        "updatedAt" to "__SERVER_TIMESTAMP__",
      ),
    )

    // Enroll student and verify duplicate enrollment check
    signInTestUser(stuEmail)
    val firstEnr =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        academicRepo.registerCourseEnrollment(
          studentUid = stuUid,
          studentName = "Tunde Learner",
          studentIdNumber = "JYC-2026-7721",
          programme = prog,
          session = "2026/2027 Session",
        )
      }
    assertTrue("First enrollment should succeed", firstEnr.isSuccess)

    val dupEnr =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        academicRepo.registerCourseEnrollment(
          studentUid = stuUid,
          studentName = "Tunde Learner",
          studentIdNumber = "JYC-2026-7721",
          programme = prog,
          session = "2026/2027 Session",
        )
      }
    assertTrue("Duplicate active enrollment must be rejected", dupEnr.isFailure)

    // Assigned instructor CAN observe enrollments, record attendance, save academic results (+ notification), and upload learning material
    signInTestUser(instEmail)
    val instEnrollments =
      withTimeout(FLOW_TIMEOUT_MS) {
        academicRepo.observeEnrollments("instructor", instUid).first { list -> list.any { it.programmeId == progId } }
      }
    assertTrue(instEnrollments.any { it.userId == stuUid && it.instructorUid == instUid })

    val attRes =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        academicRepo.recordAttendance(
          studentUid = stuUid,
          studentName = "Tunde Learner",
          studentIdNumber = "JYC-2026-7721",
          programme = prog,
          dateKey = "2026-11-14",
          status = "present",
        )
      }
    assertTrue("Assigned instructor recordAttendance failed: ${attRes.exceptionOrNull()}", attRes.isSuccess)

    val saveResultRes =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        academicRepo.saveAcademicResult(
          resultId = null,
          studentUid = stuUid,
          studentName = "Tunde Learner",
          studentIdNumber = "JYC-2026-7721",
          programme = prog,
          session = "2026/2027 Session",
          assignmentScore = 32L,
          examScore = 51L,
          remarks = "Solid practical work",
          published = true,
        )
      }
    assertTrue("Assigned instructor saveAcademicResult + notification failed: ${saveResultRes.exceptionOrNull()}", saveResultRes.isSuccess)

    val matRes =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        academicRepo.addLearningMaterial(
          programmeId = progId,
          programmeTitle = prog.title,
          title = "Week 1 Python Slides",
          description = "Core syntax and loops",
          resourceUrl = "https://jy-computers.com/notes/week1",
          authorName = "Engr. Musa",
        )
      }
    assertTrue("Assigned instructor addLearningMaterial failed: ${matRes.exceptionOrNull()}", matRes.isSuccess)

    // Unassigned instructor must be denied when attempting attendance, results, or learning materials on progId
    signInTestUser(otherInstEmail)
    val unassignedAtt =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        academicRepo.recordAttendance(
          studentUid = stuUid,
          studentName = "Tunde Learner",
          studentIdNumber = "JYC-2026-7721",
          programme = prog.copy(instructorUid = otherInstUid),
          dateKey = "2026-11-15",
          status = "present",
        )
      }
    assertTrue("Unassigned instructor recordAttendance must fail", unassignedAtt.isFailure)
    val unassignedRes =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        academicRepo.saveAcademicResult(
          resultId = null,
          studentUid = stuUid,
          studentName = "Tunde Learner",
          studentIdNumber = "JYC-2026-7721",
          programme = prog.copy(instructorUid = otherInstUid),
          session = "2026/2027 Session",
          assignmentScore = 30L,
          examScore = 50L,
          remarks = "Spoofed grade",
          published = true,
        )
      }
    assertTrue("Unassigned instructor saveAcademicResult must fail", unassignedRes.isFailure)
    val unassignedMat =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        academicRepo.addLearningMaterial(
          programmeId = progId,
          programmeTitle = prog.title,
          title = "Spoofed Slide",
          description = "Unauthorized upload",
          resourceUrl = "https://evil.example.com",
          authorName = "Unassigned Inst",
        )
      }
    assertTrue("Unassigned instructor addLearningMaterial must fail", unassignedMat.isFailure)

    // Verify general student lounge and 1-to-1 direct chat work for students
    signInTestUser(stuEmail)
    withTimeout(DEFAULT_TIMEOUT_MS) { commRepo.ensureGeneralLoungeExists() }
    val loungeDoc =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        firestore.collection("chat_rooms").document("general_student_lounge").get().await()
      }
    assertTrue("general_student_lounge should exist", loungeDoc.exists())

    val dmRes =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        commRepo.getOrCreateDirectRoom(
          currentUid = stuUid,
          currentName = "Tunde Learner",
          peerUid = instUid,
          peerName = "Engr. Musa",
        )
      }
    assertTrue("getOrCreateDirectRoom failed: ${dmRes.exceptionOrNull()}", dmRes.isSuccess)
    val sendDmRes =
      withTimeout(DEFAULT_TIMEOUT_MS) {
        commRepo.sendMessage(
          room = dmRes.getOrThrow(),
          senderName = "Tunde Learner",
          text = "Hello Instructor, ready for class!",
        )
      }
    assertTrue("DM sendMessage failed: ${sendDmRes.exceptionOrNull()}", sendDmRes.isSuccess)
  }

  private companion object {
    const val DEFAULT_TIMEOUT_MS = 5000L
    const val FLOW_TIMEOUT_MS = 4000L
  }
}
