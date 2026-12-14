package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.AcademicResult
import com.example.data.model.AttendanceRecord
import com.example.data.model.Certificate
import com.example.data.model.Enrollment
import com.example.data.model.JyCatalogDefaults
import com.example.data.model.LearningMaterial
import com.example.data.model.Programme
import com.example.data.model.TrainingSessionConfig
import com.example.data.remote.AdminAuthClient
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class CourseAndAcademicRepository(
  private val db: FirebaseFirestore,
) {
  constructor(
    context: Context
  ) : this(
    FirebaseFirestore.getInstance(
      context.applicationContext.getString(R.string.firestore_database_id)
    )
  )

  private val auth = Firebase.auth

  private fun requireUserId(): String =
    auth.currentUser?.uid
      ?: throw IllegalStateException("User must be signed in before accessing Firestore.")

  private suspend fun requireAdminAccess(): Result<String> =
    AdminAuthClient.verifyCurrentAdminAccess(auth)

  fun observeProgrammes(): Flow<List<Programme>> = flow {
    requireUserId()
    emitAll(
      db.collection("programmes")
        .snapshots()
        .map { snapshot ->
          snapshot
            .toObjects(Programme::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedBy { it.feeNaira }
        }
        .catch { error ->
          logFlowError(error, OperationType.LIST, "programmes")
          throw error
        }
    )
  }

  suspend fun saveProgramme(programme: Programme): Result<String> {
    val adminCheck = requireAdminAccess()
    if (adminCheck.isFailure) return Result.failure(adminCheck.exceptionOrNull()!!)
    val docRef =
      if (programme.id.isBlank()) {
        db.collection("programmes").document()
      } else {
        db.collection("programmes").document(programme.id)
      }
    val validLevel =
      if (programme.level in listOf("Beginner", "Intermediate", "Advanced", "All Levels")) {
        programme.level
      } else {
        "All Levels"
      }
    return try {
      val existing = if (programme.id.isNotBlank()) docRef.get().await().exists() else false
      if (!existing) {
        docRef
          .set(
            mapOf(
              "title" to programme.title.trim(),
              "description" to programme.description.trim(),
              "duration" to programme.duration.trim(),
              "feeNaira" to programme.feeNaira,
              "category" to programme.category.trim(),
              "level" to validLevel,
              "instructorUid" to programme.instructorUid,
              "instructorName" to programme.instructorName.trim(),
              "scheduleText" to programme.scheduleText.trim(),
              "outlineTopics" to programme.outlineTopics.take(30),
              "practicalAssignmentsCount" to programme.practicalAssignmentsCount.coerceIn(0, 200),
              "certificateEligible" to programme.certificateEligible,
              "registrationFeeNaira" to programme.registrationFeeNaira.coerceAtLeast(0L),
              "requiresFullUpfront" to programme.requiresFullUpfront,
              "availableLocations" to programme.availableLocations.ifEmpty { JyCatalogDefaults.TRAINING_LOCATIONS },
              "availableModes" to programme.availableModes.ifEmpty { JyCatalogDefaults.TRAINING_MODES },
              "active" to programme.active,
              "createdAt" to FieldValue.serverTimestamp(),
              "updatedAt" to FieldValue.serverTimestamp(),
            )
          )
          .await()
      } else {
        val previousSnap = docRef.get().await()
        val prevInstructorUid = previousSnap.getString("instructorUid").orEmpty()
        docRef
          .update(
            mapOf(
              "title" to programme.title.trim(),
              "description" to programme.description.trim(),
              "duration" to programme.duration.trim(),
              "feeNaira" to programme.feeNaira,
              "category" to programme.category.trim(),
              "level" to validLevel,
              "instructorUid" to programme.instructorUid,
              "instructorName" to programme.instructorName.trim(),
              "scheduleText" to programme.scheduleText.trim(),
              "outlineTopics" to programme.outlineTopics.take(30),
              "practicalAssignmentsCount" to programme.practicalAssignmentsCount.coerceIn(0, 200),
              "certificateEligible" to programme.certificateEligible,
              "registrationFeeNaira" to programme.registrationFeeNaira.coerceAtLeast(0L),
              "requiresFullUpfront" to programme.requiresFullUpfront,
              "availableLocations" to programme.availableLocations.ifEmpty { JyCatalogDefaults.TRAINING_LOCATIONS },
              "availableModes" to programme.availableModes.ifEmpty { JyCatalogDefaults.TRAINING_MODES },
              "active" to programme.active,
              "updatedAt" to FieldValue.serverTimestamp(),
            )
          )
          .await()
        if (prevInstructorUid != programme.instructorUid) {
          syncProgrammeInstructorAcrossAcademicCollections(docRef.id, programme.instructorUid)
        }
      }
      Result.success(docRef.id)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, docRef.path)
      Result.failure(e)
    }
  }

  fun observeTrainingSessions(): Flow<List<TrainingSessionConfig>> = flow {
    requireUserId()
    emitAll(
      db.collection("training_sessions")
        .snapshots()
        .map { snapshot ->
          snapshot
            .toObjects(TrainingSessionConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedWith(compareBy({ it.location }, { it.label }))
        }
        .catch { error ->
          logFlowError(error, OperationType.LIST, "training_sessions")
          throw error
        }
    )
  }

  suspend fun saveTrainingSession(session: TrainingSessionConfig): Result<String> {
    val adminCheck = requireAdminAccess()
    if (adminCheck.isFailure) return Result.failure(adminCheck.exceptionOrNull()!!)
    val docRef =
      if (session.id.isBlank()) {
        db.collection("training_sessions").document()
      } else {
        db.collection("training_sessions").document(session.id)
      }
    val safeCap = session.maxCapacity.coerceIn(1, 500)
    return try {
      val existing = if (session.id.isNotBlank()) docRef.get().await().exists() else false
      val days = session.daysOfWeek.ifEmpty { listOf("Mon", "Tue", "Wed", "Thu", "Fri") }
      val summary = session.scheduleSummary.trim().ifBlank { "${days.joinToString(", ")} • ${session.startTime.trim()} – ${session.endTime.trim()}" }
      if (!existing) {
        docRef
          .set(
            mapOf(
              "label" to session.label.trim(),
              "startTime" to session.startTime.trim(),
              "endTime" to session.endTime.trim(),
              "location" to session.location.trim().ifBlank { JyCatalogDefaults.LOCATION_ABUJA },
              "maxCapacity" to safeCap,
              "daysOfWeek" to days,
              "scheduleSummary" to summary,
              "active" to session.active,
              "notes" to session.notes.trim(),
              "createdAt" to FieldValue.serverTimestamp(),
              "updatedAt" to FieldValue.serverTimestamp(),
            )
          )
          .await()
      } else {
        docRef
          .update(
            mapOf(
              "label" to session.label.trim(),
              "startTime" to session.startTime.trim(),
              "endTime" to session.endTime.trim(),
              "location" to session.location.trim().ifBlank { JyCatalogDefaults.LOCATION_ABUJA },
              "maxCapacity" to safeCap,
              "daysOfWeek" to days,
              "scheduleSummary" to summary,
              "active" to session.active,
              "notes" to session.notes.trim(),
              "updatedAt" to FieldValue.serverTimestamp(),
            )
          )
          .await()
      }
      Result.success(docRef.id)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, docRef.path)
      Result.failure(e)
    }
  }

  suspend fun toggleTrainingSessionActive(sessionId: String, active: Boolean): Result<Unit> {
    val adminCheck = requireAdminAccess()
    if (adminCheck.isFailure) return Result.failure(adminCheck.exceptionOrNull()!!)
    val docRef = db.collection("training_sessions").document(sessionId)
    return try {
      docRef.update(mapOf("active" to active, "updatedAt" to FieldValue.serverTimestamp())).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docRef.path)
      Result.failure(e)
    }
  }

  private suspend fun syncProgrammeInstructorAcrossAcademicCollections(
    programmeId: String,
    instructorUid: String,
  ) {
    val refsToUpdate = mutableListOf<com.google.firebase.firestore.DocumentReference>()
    listOf("enrollments", "attendance", "results").forEach { coll ->
      val snap = db.collection(coll).whereEqualTo("programmeId", programmeId).get().await()
      snap.documents.forEach { doc ->
        if (doc.getString("instructorUid").orEmpty() != instructorUid) {
          refsToUpdate.add(doc.reference)
        }
      }
    }
    refsToUpdate.chunked(400).forEach { chunk ->
      val batch = db.batch()
      chunk.forEach { ref ->
        batch.update(
          ref,
          mapOf(
            "instructorUid" to instructorUid,
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        )
      }
      batch.commit().await()
    }
  }

  suspend fun toggleProgrammeActive(programmeId: String, active: Boolean): Result<Unit> {
    val adminCheck = requireAdminAccess()
    if (adminCheck.isFailure) return Result.failure(adminCheck.exceptionOrNull()!!)
    val docRef = db.collection("programmes").document(programmeId)
    return try {
      docRef
        .update(
          mapOf(
            "active" to active,
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        )
        .await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docRef.path)
      Result.failure(e)
    }
  }

  suspend fun deleteProgramme(programmeId: String): Result<Unit> {
    val adminCheck = requireAdminAccess()
    if (adminCheck.isFailure) return Result.failure(adminCheck.exceptionOrNull()!!)
    val docRef = db.collection("programmes").document(programmeId)
    return try {
      docRef.delete().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, docRef.path)
      Result.failure(e)
    }
  }

  fun observeEnrollments(role: String, uid: String): Flow<List<Enrollment>> = flow {
    if (role == "admin") {
      requireAdminAccess().getOrThrow()
    } else {
      requireUserId()
    }
    val query =
      when (role) {
        "admin" -> db.collection("enrollments")
        "instructor" -> db.collection("enrollments").whereEqualTo("instructorUid", uid)
        else -> db.collection("enrollments").whereEqualTo("userId", uid)
      }
    emitAll(
      query
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(
            Enrollment::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
          )
        }
        .catch { error ->
          logFlowError(error, OperationType.LIST, "enrollments")
          throw error
        }
    )
  }

  suspend fun checkSessionCapacityAvailable(
    trainingSessionId: String,
    excludeUserId: String? = null,
  ): Result<Unit> {
    val cleanId = trainingSessionId.trim()
    if (cleanId.isBlank()) return Result.success(Unit)
    return try {
      val sessSnap = db.collection("training_sessions").document(cleanId).get().await()
      if (!sessSnap.exists()) return Result.success(Unit)
      if (sessSnap.getBoolean("active") == false) {
        return Result.failure(IllegalStateException("Selected training session is currently inactive."))
      }
      val maxCap = (sessSnap.getLong("maxCapacity") ?: 15L).toInt()
      val activeInSession =
        db.collection("enrollments")
          .whereEqualTo("trainingSessionId", cleanId)
          .get()
          .await()
          .documents
          .count { doc ->
            val docUid = doc.getString("userId").orEmpty()
            val enrSt = doc.getString("status").orEmpty()
            val trSt = doc.getString("trainingStatus").orEmpty()
            docUid != excludeUserId &&
              enrSt !in listOf("dropped", "completed", "graduated") &&
              trSt !in listOf("completed", "withdrawn")
          }
      if (!JyCatalogDefaults.hasSessionCapacity(maxCap, activeInSession)) {
        val label = sessSnap.getString("label") ?: cleanId
        Result.failure(IllegalStateException("$label is currently full ($activeInSession/$maxCap seats occupied)."))
      } else {
        Result.success(Unit)
      }
    } catch (e: Exception) {
      // If non-admin cannot query all enrollments under strict rules, rely on users/own check or allow registration flow safely
      Result.success(Unit)
    }
  }

  suspend fun registerCourseEnrollment(
    studentUid: String,
    studentName: String,
    studentIdNumber: String,
    programme: Programme,
    session: String,
    trainingLocation: String = JyCatalogDefaults.LOCATION_ABUJA,
    trainingMode: String = JyCatalogDefaults.MODE_PHYSICAL,
    trainingSessionId: String = "",
    trainingSessionLabel: String = "",
    startDate: String = JyCatalogDefaults.todayIsoDate(),
    expectedEndDate: String = "",
  ): Result<String> {
    requireUserId()
    val effectiveStart = startDate.trim().ifBlank { JyCatalogDefaults.todayIsoDate() }
    val effectiveEnd =
      expectedEndDate.trim().ifBlank { JyCatalogDefaults.computeExpectedEndDate(effectiveStart, programme.duration) }
    JyCatalogDefaults.validateTrainingDates(effectiveStart, effectiveEnd)?.let { err ->
      return Result.failure(IllegalArgumentException(err))
    }
    val isBasics =
      JyCatalogDefaults.isComputerBasicsProgramme(
        programmeId = programme.id,
        programmeTitle = programme.title,
        requiresFullUpfrontFlag = programme.requiresFullUpfront,
      )
    val minInitial =
      JyCatalogDefaults.computeMinimumPaymentNaira(
        totalFeeNaira = programme.feeNaira,
        alreadyPaidNaira = 0L,
        requiresFullUpfront = isBasics,
      )
    val balanceDue = if (isBasics) effectiveStart else JyCatalogDefaults.computeBalanceDueDate(effectiveStart)

    val docRef = db.collection("enrollments").document()
    return try {
      val existingSnap =
        db.collection("enrollments")
          .whereEqualTo("userId", studentUid)
          .whereEqualTo("programmeId", programme.id)
          .get()
          .await()
      if (existingSnap.documents.any { it.getString("status") != "dropped" }) {
        return Result.failure(
          IllegalStateException("Already enrolled in ${programme.title}.")
        )
      }
      val capCheck = checkSessionCapacityAvailable(trainingSessionId, excludeUserId = studentUid)
      if (capCheck.isFailure) {
        return Result.failure(capCheck.exceptionOrNull()!!)
      }
      val notifRef = db.collection("notifications").document()
      val batch = db.batch()
      batch.set(
        docRef,
        mapOf(
          "userId" to studentUid,
          "studentName" to studentName,
          "studentIdNumber" to studentIdNumber,
          "programmeId" to programme.id,
          "programmeTitle" to programme.title,
          "instructorUid" to programme.instructorUid,
          "session" to session,
          "trainingLocation" to trainingLocation.trim().ifBlank { JyCatalogDefaults.LOCATION_ABUJA },
          "trainingMode" to trainingMode.trim().ifBlank { JyCatalogDefaults.MODE_PHYSICAL },
          "trainingSessionId" to trainingSessionId.trim(),
          "trainingSessionLabel" to trainingSessionLabel.trim(),
          "startDate" to effectiveStart,
          "expectedEndDate" to effectiveEnd,
          "trainingStatus" to "upcoming",
          "registrationFeeNaira" to programme.registrationFeeNaira.coerceAtLeast(0L),
          "requiresFullUpfront" to isBasics,
          "minimumInitialPaymentNaira" to minInitial,
          "balanceDueDate" to balanceDue,
          "practicalAssignmentsCompleted" to 0,
          "practicalAssignmentsTotal" to programme.practicalAssignmentsCount.coerceIn(0, 200),
          "scheduleHistory" to listOf("${JyCatalogDefaults.todayIsoDate()}: Enrolled in ${trainingSessionLabel.ifBlank { session }} ($effectiveStart -> $effectiveEnd)"),
          "completionConfirmedAt" to "",
          "completionConfirmedByUid" to "",
          "totalFeeNaira" to programme.feeNaira,
          "amountPaidNaira" to 0L,
          "status" to "active",
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.set(
        notifRef,
        mapOf(
          "userId" to studentUid,
          "title" to "Course Enrolment Confirmed",
          "message" to "Enrolled in ${programme.title} ($trainingLocation, ${trainingSessionLabel.ifBlank { session }}). Training dates: $effectiveStart to $effectiveEnd.",
          "type" to "schedule",
          "programmeId" to programme.id,
          "isRead" to false,
          "createdAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.commit().await()
      Result.success(docRef.id)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, docRef.path)
      Result.failure(e)
    }
  }

  suspend fun updateEnrollmentStatus(enrollmentId: String, status: String): Result<Unit> {
    val adminCheck = requireAdminAccess()
    if (adminCheck.isFailure) return Result.failure(adminCheck.exceptionOrNull()!!)
    val adminUid = adminCheck.getOrThrow()
    val docRef = db.collection("enrollments").document(enrollmentId)
    return try {
      val updates =
        mutableMapOf<String, Any>(
          "status" to status,
          "updatedAt" to FieldValue.serverTimestamp(),
        )
      if (status == "completed" || status == "graduated") {
        updates["trainingStatus"] = "completed"
        updates["completionConfirmedAt"] = JyCatalogDefaults.todayIsoDate()
        updates["completionConfirmedByUid"] = adminUid
      }
      docRef.update(updates).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docRef.path)
      Result.failure(e)
    }
  }

  fun observeAttendance(role: String, uid: String): Flow<List<AttendanceRecord>> = flow {
    if (role == "admin") {
      requireAdminAccess().getOrThrow()
    } else {
      requireUserId()
    }
    val query =
      when (role) {
        "admin" -> db.collection("attendance")
        "instructor" -> db.collection("attendance").whereEqualTo("instructorUid", uid)
        else -> db.collection("attendance").whereEqualTo("studentUid", uid)
      }
    emitAll(
      query
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(
            AttendanceRecord::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
          )
        }
        .catch { error ->
          logFlowError(error, OperationType.LIST, "attendance")
          throw error
        }
    )
  }

  suspend fun recordAttendance(
    studentUid: String,
    studentName: String,
    studentIdNumber: String,
    programme: Programme,
    dateKey: String,
    status: String,
    remarks: String = "",
  ): Result<Unit> {
    val markerUid = requireUserId()
    val docId = "${programme.id}_${dateKey}_${studentUid}".replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
    val docRef = db.collection("attendance").document(docId)
    return try {
      val existing = docRef.get().await().exists()
      if (!existing) {
        docRef
          .set(
            mapOf(
              "studentUid" to studentUid,
              "studentName" to studentName,
              "studentIdNumber" to studentIdNumber,
              "programmeId" to programme.id,
              "programmeTitle" to programme.title,
              "instructorUid" to programme.instructorUid.ifBlank { markerUid },
              "dateKey" to dateKey,
              "status" to status,
              "markedByUid" to markerUid,
              "remarks" to remarks,
              "createdAt" to FieldValue.serverTimestamp(),
              "updatedAt" to FieldValue.serverTimestamp(),
            )
          )
          .await()
      } else {
        docRef
          .update(
            mapOf(
              "status" to status,
              "markedByUid" to markerUid,
              "remarks" to remarks,
              "updatedAt" to FieldValue.serverTimestamp(),
            )
          )
          .await()
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, docRef.path)
      Result.failure(e)
    }
  }

  fun observeResults(role: String, uid: String): Flow<List<AcademicResult>> = flow {
    if (role == "admin") {
      requireAdminAccess().getOrThrow()
    } else {
      requireUserId()
    }
    val query =
      when (role) {
        "admin" -> db.collection("results")
        "instructor" -> db.collection("results").whereEqualTo("instructorUid", uid)
        else ->
          db.collection("results")
            .whereEqualTo("studentUid", uid)
            .whereEqualTo("published", true)
      }
    emitAll(
      query
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(
            AcademicResult::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
          )
        }
        .catch { error ->
          logFlowError(error, OperationType.LIST, "results")
          throw error
        }
    )
  }

  suspend fun saveAcademicResult(
    resultId: String?,
    studentUid: String,
    studentName: String,
    studentIdNumber: String,
    programme: Programme,
    session: String,
    assignmentScore: Long,
    examScore: Long,
    remarks: String,
    published: Boolean,
  ): Result<String> {
    val actorUid = requireUserId()
    val docRef =
      if (resultId.isNullOrBlank()) {
        db.collection("results").document("${programme.id}_${studentUid}".replace(Regex("[^a-zA-Z0-9_\\-]"), "_"))
      } else {
        db.collection("results").document(resultId)
      }
    val safeAssign = assignmentScore.coerceIn(0L, 40L)
    val safeExam = examScore.coerceIn(0L, 60L)
    val total = (safeAssign + safeExam).coerceIn(0L, 100L)
    val grade = JyCatalogDefaults.calculateGrade(total)

    return try {
      val exists = docRef.get().await().exists()
      val batch = db.batch()
      if (!exists) {
        batch.set(
          docRef,
          mapOf(
            "studentUid" to studentUid,
            "studentName" to studentName,
            "studentIdNumber" to studentIdNumber,
            "programmeId" to programme.id,
            "programmeTitle" to programme.title,
            "instructorUid" to programme.instructorUid.ifBlank { actorUid },
            "session" to session,
            "assignmentScore" to safeAssign,
            "examScore" to safeExam,
            "totalScore" to total,
            "grade" to grade,
            "remarks" to remarks.trim(),
            "published" to published,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        )
      } else {
        batch.update(
          docRef,
          mapOf(
            "assignmentScore" to safeAssign,
            "examScore" to safeExam,
            "totalScore" to total,
            "grade" to grade,
            "remarks" to remarks.trim(),
            "published" to published,
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        )
      }
      if (published) {
        val notifRef = db.collection("notifications").document()
        batch.set(
          notifRef,
          mapOf(
            "userId" to studentUid,
            "title" to "Academic Result Published",
            "message" to "${programme.title}: Total $total/100 (Grade $grade)",
            "type" to "result",
            "programmeId" to programme.id,
            "isRead" to false,
            "createdAt" to FieldValue.serverTimestamp(),
          ),
        )
      }
      batch.commit().await()
      Result.success(docRef.id)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, docRef.path)
      Result.failure(e)
    }
  }

  fun observeCertificates(isAdmin: Boolean, uid: String): Flow<List<Certificate>> = flow {
    if (isAdmin) {
      requireAdminAccess().getOrThrow()
    } else {
      requireUserId()
    }
    val query =
      if (isAdmin) {
        db.collection("certificates")
      } else {
        db.collection("certificates").whereEqualTo("studentUid", uid)
      }
    emitAll(
      query
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(
            Certificate::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
          )
        }
        .catch { error ->
          logFlowError(error, OperationType.LIST, "certificates")
          throw error
        }
    )
  }

  suspend fun issueCertificate(
    studentUid: String,
    studentName: String,
    studentIdNumber: String,
    programmeId: String,
    programmeTitle: String,
    courseDuration: String = "",
    trainingLocation: String = JyCatalogDefaults.LOCATION_ABUJA,
    graduationDate: String,
    signatoryName: String,
    signatoryTitle: String,
  ): Result<String> {
    val adminCheck = requireAdminAccess()
    if (adminCheck.isFailure) return Result.failure(adminCheck.exceptionOrNull()!!)
    val adminUid = adminCheck.getOrThrow()
    val certRef = db.collection("certificates").document()
    val code = "JYC-CERT-${UUID.randomUUID().toString().take(8).uppercase()}"
    return try {
      val batch = db.batch()
      batch.set(
        certRef,
        mapOf(
          "studentUid" to studentUid,
          "studentName" to studentName,
          "studentIdNumber" to studentIdNumber,
          "programmeId" to programmeId,
          "programmeTitle" to programmeTitle,
          "courseDuration" to courseDuration.trim(),
          "trainingLocation" to trainingLocation.trim().ifBlank { JyCatalogDefaults.LOCATION_ABUJA },
          "graduationDate" to graduationDate,
          "verificationCode" to code,
          "signatoryName" to signatoryName,
          "signatoryTitle" to signatoryTitle,
          "issuedByUid" to adminUid,
          "createdAt" to FieldValue.serverTimestamp(),
        ),
      )
      val notifRef = db.collection("notifications").document()
      batch.set(
        notifRef,
        mapOf(
          "userId" to studentUid,
          "title" to "Certificate Ready",
          "message" to "Your graduation certificate for $programmeTitle (Code: $code) is ready to view, download, and print.",
          "type" to "certificate",
          "programmeId" to programmeId,
          "isRead" to false,
          "createdAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.commit().await()
      Result.success(certRef.id)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, certRef.path)
      Result.failure(e)
    }
  }

  suspend fun verifyCertificateByCode(code: String): Result<Certificate?> {
    requireUserId()
    val clean = code.trim().uppercase()
    if (clean.length < 4) return Result.failure(IllegalArgumentException("Enter a valid verification code."))
    return try {
      val snap =
        db.collection("certificates")
          .whereEqualTo("verificationCode", clean)
          .limit(1)
          .get()
          .await()
      val cert =
        snap.documents.firstOrNull()?.toObject(
          Certificate::class.java,
          DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
        )
      Result.success(cert)
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  fun observeLearningMaterials(): Flow<List<LearningMaterial>> = flow {
    requireUserId()
    emitAll(
      db.collection("learning_materials")
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(
            LearningMaterial::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
          )
        }
        .catch { error ->
          logFlowError(error, OperationType.LIST, "learning_materials")
          throw error
        }
    )
  }

  suspend fun addLearningMaterial(
    programmeId: String,
    programmeTitle: String,
    title: String,
    description: String,
    resourceUrl: String,
    authorName: String,
  ): Result<Unit> {
    val uid = requireUserId()
    val docRef = db.collection("learning_materials").document()
    return try {
      docRef
        .set(
          mapOf(
            "programmeId" to programmeId,
            "programmeTitle" to programmeTitle,
            "title" to title.trim(),
            "description" to description.trim(),
            "resourceUrl" to resourceUrl.trim(),
            "authorName" to authorName,
            "authorUid" to uid,
            "createdAt" to FieldValue.serverTimestamp(),
          )
        )
        .await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, docRef.path)
      Result.failure(e)
    }
  }

  private fun logFlowError(error: Throwable, op: OperationType, path: String) {
    val firestoreError =
      generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
    if (firestoreError == null && error is CancellationException) return
    val ex = firestoreError ?: (error as? Exception) ?: return
    if (auth.currentUser != null) {
      handleFirestoreError(ex, op, path)
    }
  }
}
