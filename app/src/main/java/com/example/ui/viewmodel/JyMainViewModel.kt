package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.AcademicResult
import com.example.data.model.ActivityLog
import com.example.data.model.Announcement
import com.example.data.model.AttendanceRecord
import com.example.data.model.Certificate
import com.example.data.model.Enrollment
import com.example.data.model.InstitutionSettings
import com.example.data.model.InstructorRole
import com.example.data.model.JyCatalogDefaults
import com.example.data.model.JyServiceItem
import com.example.data.model.LearningMaterial
import com.example.data.model.Payment
import com.example.data.model.Programme
import com.example.data.model.ServiceRequest
import com.example.data.model.StudentRegistrationDraft
import com.example.data.model.StudentRegistrationSubmission
import com.example.data.model.TrainingSessionConfig
import com.example.data.model.UserProfile
import com.example.data.remote.AdminAuthClient
import com.example.data.remote.GatewayVerificationResult
import com.example.data.remote.PaymentGatewayClient
import com.example.data.remote.StudentNinClient
import com.example.data.remote.StudentNinResult
import com.example.data.remote.unwrapFirestoreMessage
import com.example.data.repository.CourseAndAcademicRepository
import com.example.data.repository.FinanceRepository
import com.example.data.repository.ProfileAndSettingsRepository
import com.example.util.PreferencesManager
import com.google.firebase.firestore.FirebaseFirestoreException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
  data object Loading : UiState<Nothing>

  data class Success<T>(val data: T) : UiState<T>

  data class Error(val message: String) : UiState<Nothing>
}

@OptIn(ExperimentalCoroutinesApi::class)
class JyMainViewModel(
  private val profileRepo: ProfileAndSettingsRepository,
  private val academicRepo: CourseAndAcademicRepository,
  private val financeRepo: FinanceRepository,
  val currentUserId: String,
  val currentUserEmail: String,
  val currentUserDisplayName: String,
  val currentUserEmailVerified: Boolean = true,
  private val preferencesManager: PreferencesManager? = null,
) : ViewModel() {

  private val _isAdminVerified = MutableStateFlow(false)
  val isAdminVerified: StateFlow<Boolean> = _isAdminVerified.asStateFlow()

  private val _isInstructorVerified = MutableStateFlow(false)
  val isInstructorVerified: StateFlow<Boolean> = _isInstructorVerified.asStateFlow()

  private val _roleVerificationComplete = MutableStateFlow(false)
  val roleVerificationComplete: StateFlow<Boolean> = _roleVerificationComplete.asStateFlow()

  private val _adminVerificationError = MutableStateFlow<String?>(null)
  val adminVerificationError: StateFlow<String?> = _adminVerificationError.asStateFlow()

  private val _workspaceOverride = MutableStateFlow<String?>(null)
  val workspaceOverride: StateFlow<String?> = _workspaceOverride.asStateFlow()

  private val _actionBusy = MutableStateFlow(false)
  val actionBusy: StateFlow<Boolean> = _actionBusy.asStateFlow()

  private val _feedbackMessage = MutableStateFlow<String?>(null)
  val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

  private val _registrationError = MutableStateFlow<String?>(null)
  val registrationError: StateFlow<String?> = _registrationError.asStateFlow()

  val institutionSettings: StateFlow<InstitutionSettings> =
    profileRepo
      .observeInstitutionSettings()
      .catch { error -> handleStreamError("settings", error) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), InstitutionSettings())

  val userProfileState: StateFlow<UiState<UserProfile?>> =
    profileRepo
      .observeUserProfile(currentUserId)
      .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
      .catch { error ->
        val msg = handleStreamError("userProfile", error)
        emit(UiState.Error(msg))
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), UiState.Loading)

  val activeRole: StateFlow<String> =
    combine(_isAdminVerified, _isInstructorVerified, _workspaceOverride) {
        isAdmin,
        isInst,
        override ->
        val baseRole =
          when {
            isAdmin -> "admin"
            isInst -> "instructor"
            else -> "student"
          }
        if (isAdmin && override != null) override else baseRole
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), "student")

  val programmes: StateFlow<List<Programme>> =
    academicRepo
      .observeProgrammes()
      .catch { error -> handleStreamError("programmes", error) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

  val trainingSessions: StateFlow<List<TrainingSessionConfig>> =
    academicRepo
      .observeTrainingSessions()
      .catch { error -> handleStreamError("training_sessions", error) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

  val registrationDraft: StateFlow<StudentRegistrationDraft?> =
    (preferencesManager?.registrationDraft ?: flowOf(null))
      .catch { emit(null) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

  val enrollments: StateFlow<List<Enrollment>> =
    activeRole
      .flatMapLatest { role -> academicRepo.observeEnrollments(role, currentUserId) }
      .catch { error -> handleStreamError("enrollments", error) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

  val payments: StateFlow<List<Payment>> =
    activeRole
      .flatMapLatest { role -> financeRepo.observePayments(role == "admin", currentUserId) }
      .catch { error -> handleStreamError("payments", error) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

  val services: StateFlow<List<JyServiceItem>> =
    financeRepo
      .observeServices()
      .catch { error -> handleStreamError("services", error) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

  val serviceRequests: StateFlow<List<ServiceRequest>> =
    activeRole
      .flatMapLatest { role -> financeRepo.observeServiceRequests(role == "admin", currentUserId) }
      .catch { error -> handleStreamError("serviceRequests", error) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

  val attendance: StateFlow<List<AttendanceRecord>> =
    activeRole
      .flatMapLatest { role -> academicRepo.observeAttendance(role, currentUserId) }
      .catch { error -> handleStreamError("attendance", error) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

  val results: StateFlow<List<AcademicResult>> =
    activeRole
      .flatMapLatest { role -> academicRepo.observeResults(role, currentUserId) }
      .catch { error -> handleStreamError("results", error) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

  val certificates: StateFlow<List<Certificate>> =
    activeRole
      .flatMapLatest { role -> academicRepo.observeCertificates(role == "admin", currentUserId) }
      .catch { error -> handleStreamError("certificates", error) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

  init {
    viewModelScope.launch {
      try {
        if (currentUserId == JyCatalogDefaults.SINGLE_ADMIN_UID) {
          val synced = AdminAuthClient.syncDirectFirebaseSession()
          val admin = synced && profileRepo.isUidAdmin(currentUserId)
          _isAdminVerified.value = admin
          if (admin) {
            _adminVerificationError.value = null
            profileRepo.seedInitialInstitutionIfNeeded()
            profileRepo.ensureAdminDirectoryEntry(
              uid = currentUserId,
              fullName = currentUserDisplayName,
              email = currentUserEmail,
            )
            profileRepo.updateOnlinePresence(true)
          } else {
            _adminVerificationError.value =
              "Administrator verification required: sign in via Administrator Login with owner phone '${JyCatalogDefaults.OWNER_ADMIN_PHONE_LOCAL}' (with ADMIN_AUTH_ENDPOINT_URL configured and reachable)."
          }
        } else {
          _isAdminVerified.value = false
          _adminVerificationError.value = null
          _isInstructorVerified.value = profileRepo.isUidInstructor(currentUserId)
          profileRepo.updateOnlinePresence(true)
        }
      } finally {
        _roleVerificationComplete.value = true
      }
    }
  }

  val allUsersAdmin: StateFlow<List<UserProfile>> =
    _isAdminVerified
      .flatMapLatest { isAdmin ->
        if (isAdmin) profileRepo.observeAllUsersAdmin() else flowOf(emptyList())
      }
      .catch { error -> handleStreamError("allUsers", error) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

  val instructorsAdmin: StateFlow<List<InstructorRole>> =
    _isAdminVerified
      .flatMapLatest { isAdmin ->
        if (isAdmin) profileRepo.observeInstructorsAdmin() else flowOf(emptyList())
      }
      .catch { error -> handleStreamError("instructors", error) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

  val activityLogsAdmin: StateFlow<List<ActivityLog>> =
    _isAdminVerified
      .flatMapLatest { isAdmin ->
        if (isAdmin) profileRepo.observeActivityLogsAdmin() else flowOf(emptyList())
      }
      .catch { error -> handleStreamError("activityLogs", error) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

  val learningMaterials: StateFlow<List<LearningMaterial>> =
    academicRepo
      .observeLearningMaterials()
      .catch { error -> handleStreamError("learningMaterials", error) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

  fun setWorkspaceRole(role: String?) {
    if (_isAdminVerified.value) {
      _workspaceOverride.value = role
    }
  }

  fun validateActiveAdminSession(onExpired: () -> Unit) {
    if (!_isAdminVerified.value) return
    if (
      !JyCatalogDefaults.isPinnedAdminCustomTokenIdentity(
        uid = currentUserId,
        email = currentUserEmail,
        emailVerified = currentUserEmailVerified,
      )
    ) {
      _isAdminVerified.value = false
      onExpired()
      return
    }
    if (AdminAuthClient.isSessionExpiredDueToInactivity()) {
      viewModelScope.launch {
        AdminAuthClient.logout()
        _isAdminVerified.value = false
        _feedbackMessage.value = "Administrator session expired due to inactivity."
        onExpired()
      }
      return
    }
    viewModelScope.launch {
      val valid =
        AdminAuthClient.hasActiveSession() &&
          AdminAuthClient.refreshSession() &&
          profileRepo.isUidAdmin(currentUserId)
      if (!valid) {
        AdminAuthClient.logout()
        _isAdminVerified.value = false
        _feedbackMessage.value = "Administrator session ended or authorization could not be verified."
        onExpired()
      }
    }
  }

  fun clearFeedback() {
    _feedbackMessage.value = null
  }

  fun clearRegistrationError() {
    _registrationError.value = null
  }

  fun postFeedback(msg: String) {
    _feedbackMessage.value = msg
  }

  private fun actorDisplayName(): String =
    (userProfileState.value as? UiState.Success)?.data?.fullName?.ifBlank { currentUserDisplayName }
      ?: currentUserDisplayName

  private suspend fun generateUniqueStudentId(): String {
    val year = SimpleDateFormat("yyyy", Locale.getDefault()).format(Date())
    repeat(6) {
      val candidate = "JYC-$year-${Random.nextInt(1000, 9999)}"
      if (!profileRepo.isStudentIdTaken(candidate)) return candidate
    }
    return "JYC-$year-${(System.currentTimeMillis() % 9000 + 1000)}"
  }

  fun saveRegistrationDraft(draft: StudentRegistrationDraft) {
    val pm = preferencesManager ?: return
    viewModelScope.launch { pm.saveRegistrationDraft(draft) }
  }

  fun clearRegistrationDraft() {
    val pm = preferencesManager ?: return
    viewModelScope.launch { pm.clearRegistrationDraft() }
  }

  fun registerStudent(
    fullName: String,
    gender: String,
    dateOfBirth: String,
    phoneNumber: String,
    email: String,
    nin: String,
    residentialAddress: String,
    stateOfOrigin: String,
    localGovernmentArea: String,
    nextOfKin: String,
    nextOfKinPhone: String,
    passportPhotoBase64: String,
    programme: Programme,
    trainingLevel: String,
    targetUid: String? = null,
    onSuccess: () -> Unit = {},
  ) {
    registerStudentSubmission(
      submission =
        StudentRegistrationSubmission(
          fullName = fullName,
          gender = gender,
          dateOfBirth = dateOfBirth,
          phone = phoneNumber,
          email = email,
          nin = nin,
          residentialAddress = residentialAddress,
          stateOfOrigin = stateOfOrigin,
          localGovernmentArea = localGovernmentArea,
          nextOfKin = nextOfKin,
          nextOfKinPhone = nextOfKinPhone,
          passportPhotoBase64 = passportPhotoBase64,
          programme = programme,
          trainingLevel = trainingLevel,
        ),
      targetUid = targetUid,
      onSuccess = onSuccess,
    )
  }

  fun registerStudentSubmission(
    submission: StudentRegistrationSubmission,
    targetUid: String? = null,
    onSuccess: () -> Unit = {},
  ) {
    viewModelScope.launch {
      _registrationError.value = null
      _actionBusy.value = true
      try {
        val uid = targetUid ?: currentUserId
        val role =
          if (targetUid == null && _isInstructorVerified.value && !_isAdminVerified.value) "instructor"
          else "student"
        val initialApproval =
          if (_isAdminVerified.value) "approved" else "pending"
        val studentId = generateUniqueStudentId()
        val regDate = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val effectiveStart = submission.startDate.trim().ifBlank { regDate }
        val effectiveEnd =
          submission.expectedEndDate.trim().ifBlank {
            JyCatalogDefaults.computeExpectedEndDate(effectiveStart, submission.programme.duration)
          }

        if (submission.startDate.isNotBlank() && submission.expectedEndDate.isNotBlank()) {
          val dateErr = JyCatalogDefaults.validateTrainingDates(effectiveStart, effectiveEnd)
          if (dateErr != null) {
            _registrationError.value = dateErr
            _feedbackMessage.value = dateErr
            return@launch
          }
        }

        if (submission.trainingSessionId.isNotBlank()) {
          val capRes = academicRepo.checkSessionCapacityAvailable(submission.trainingSessionId, excludeUserId = uid)
          if (capRes.isFailure) {
            val msg = capRes.exceptionOrNull()?.localizedMessage ?: "Selected training session is full."
            _registrationError.value = msg
            _feedbackMessage.value = msg
            return@launch
          }
        }

        val profile =
          UserProfile(
            userId = uid,
            role = role,
            studentIdNumber = studentId,
            fullName = submission.fullName,
            gender = submission.gender,
            dateOfBirth = submission.dateOfBirth,
            phoneNumber = submission.phone,
            whatsappNumber = submission.whatsappNumber,
            email = submission.email,
            nationality = submission.nationality.ifBlank { "Nigerian" },
            residentialAddress = submission.residentialAddress,
            stateOfOrigin = submission.stateOfOrigin,
            localGovernmentArea = submission.localGovernmentArea,
            highestQualification = submission.highestQualification,
            institutionName = submission.institutionName,
            academicStatus = submission.academicStatus,
            areaOfSpecialization = submission.areaOfSpecialization,
            computerKnowledgeLevel = submission.computerKnowledgeLevel,
            previousTraining = submission.previousTraining,
            existingSkills = submission.existingSkills,
            nextOfKin = submission.nextOfKin,
            nextOfKinRelationship = submission.nextOfKinRelationship,
            nextOfKinPhone = submission.nextOfKinPhone,
            nextOfKinAltPhone = submission.nextOfKinAltPhone,
            guardianName = submission.guardianName,
            guardianPhone = submission.guardianPhone,
            passportPhotoBase64 = submission.passportPhotoBase64,
            selectedProgrammeId = submission.programme.id,
            selectedProgrammeTitle = submission.programme.title,
            courseCategory = submission.programme.category,
            trainingLevel = submission.trainingLevel,
            trainingDuration = submission.programme.duration,
            startDate = effectiveStart,
            expectedEndDate = effectiveEnd,
            trainingSessionId = submission.trainingSessionId,
            trainingSessionLabel = submission.trainingSessionLabel,
            trainingLocation = submission.trainingLocation.ifBlank { JyCatalogDefaults.LOCATION_ABUJA },
            trainingMode = submission.trainingMode.ifBlank { JyCatalogDefaults.MODE_PHYSICAL },
            trainingStatus = "upcoming",
            declarationAccepted = submission.declarationAccepted,
            registrationDate = regDate,
            approvalStatus = initialApproval,
            paymentStatus = "unpaid",
            courseProgressPercent = 0,
            status = "active",
          )

        if (role == "student") {
          val validNin = JyCatalogDefaults.normalizeAndValidateNin(submission.nin)
          if (validNin == null) {
            val msg = "A valid 11-digit National Identification Number (NIN) is compulsory for student registration."
            _registrationError.value = msg
            _feedbackMessage.value = msg
            return@launch
          }

          when (val ninRes = StudentNinClient.registerStudentWithNin(profile = profile, rawNin = validNin, targetUid = uid)) {
            is StudentNinResult.Success -> {
              if (submission.programme.id.isNotBlank()) {
                academicRepo.registerCourseEnrollment(
                  studentUid = uid,
                  studentName = submission.fullName,
                  studentIdNumber = ninRes.studentIdNumber.ifBlank { studentId },
                  programme = submission.programme,
                  session = institutionSettings.value.activeSession,
                  trainingLocation = profile.trainingLocation,
                  trainingMode = profile.trainingMode,
                  trainingSessionId = profile.trainingSessionId,
                  trainingSessionLabel = profile.trainingSessionLabel,
                  startDate = effectiveStart,
                  expectedEndDate = effectiveEnd,
                )
              }
              preferencesManager?.clearRegistrationDraft()
              _registrationError.value = null
              _feedbackMessage.value =
                "Registration completed! Reg No: ${ninRes.studentIdNumber.ifBlank { studentId }} (NIN verified)"
              onSuccess()
            }
            is StudentNinResult.DuplicateNin -> {
              _registrationError.value = ninRes.message
              _feedbackMessage.value = ninRes.message
            }
            is StudentNinResult.ServiceUnavailable -> {
              _registrationError.value = ninRes.message
              _feedbackMessage.value = ninRes.message
            }
            is StudentNinResult.Failed -> {
              _registrationError.value = ninRes.message
              _feedbackMessage.value = ninRes.message
            }
          }
        } else {
          val regRes = profileRepo.registerOrCreateUserProfile(profile, targetUid = uid, roleOverride = role)
          if (regRes.isSuccess) {
            if (submission.programme.id.isNotBlank()) {
              academicRepo.registerCourseEnrollment(
                studentUid = uid,
                studentName = submission.fullName,
                studentIdNumber = studentId,
                programme = submission.programme,
                session = institutionSettings.value.activeSession,
                trainingLocation = profile.trainingLocation,
                trainingMode = profile.trainingMode,
                trainingSessionId = profile.trainingSessionId,
                trainingSessionLabel = profile.trainingSessionLabel,
                startDate = effectiveStart,
                expectedEndDate = effectiveEnd,
              )
            }
            preferencesManager?.clearRegistrationDraft()
            _registrationError.value = null
            _feedbackMessage.value = "Registration completed! Reg No: $studentId"
            onSuccess()
          } else {
            val errMsg = "Registration failed: ${regRes.exceptionOrNull()?.localizedMessage ?: "Unknown error"}"
            _registrationError.value = errMsg
            _feedbackMessage.value = errMsg
          }
        }
      } finally {
        _actionBusy.value = false
      }
    }
  }

  fun linkLegacyStudentNin(
    nin: String,
    onSuccess: () -> Unit = {},
  ) {
    viewModelScope.launch {
      _actionBusy.value = true
      try {
        val validNin = JyCatalogDefaults.normalizeAndValidateNin(nin)
        if (validNin == null) {
          _feedbackMessage.value = "Please enter a valid 11-digit National Identification Number (NIN)."
          return@launch
        }
        when (val res = StudentNinClient.linkLegacyStudentNin(rawNin = validNin, targetUid = currentUserId)) {
          is StudentNinResult.Success -> {
            _feedbackMessage.value =
              "NIN verified and linked (${JyCatalogDefaults.maskNinLast4(res.ninLast4)}). Your existing records remain intact."
            onSuccess()
          }
          is StudentNinResult.DuplicateNin -> _feedbackMessage.value = res.message
          is StudentNinResult.ServiceUnavailable -> _feedbackMessage.value = res.message
          is StudentNinResult.Failed -> _feedbackMessage.value = res.message
        }
      } finally {
        _actionBusy.value = false
      }
    }
  }

  fun correctStudentNinAdmin(
    targetUid: String,
    studentName: String,
    newNin: String,
    reason: String,
    onSuccess: () -> Unit = {},
  ) {
    viewModelScope.launch {
      _actionBusy.value = true
      try {
        val adminCheck = AdminAuthClient.verifyCurrentAdminAccess()
        if (adminCheck.isFailure) {
          _feedbackMessage.value =
            adminCheck.exceptionOrNull()?.localizedMessage
              ?: "Owner Administrator verification required to correct student NIN."
          return@launch
        }
        val validNin = JyCatalogDefaults.normalizeAndValidateNin(newNin)
        if (validNin == null) {
          _feedbackMessage.value = "Please enter a valid 11-digit National Identification Number (NIN)."
          return@launch
        }
        if (reason.trim().length < 3) {
          _feedbackMessage.value = "Provide a brief administrative reason for the NIN correction."
          return@launch
        }
        when (val res = StudentNinClient.correctStudentNinAdmin(targetUid = targetUid, newNin = validNin, reason = reason)) {
          is StudentNinResult.Success -> {
            _feedbackMessage.value =
              "Updated NIN for $studentName (${JyCatalogDefaults.maskNinLast4(res.ninLast4)})."
            onSuccess()
          }
          is StudentNinResult.DuplicateNin -> _feedbackMessage.value = res.message
          is StudentNinResult.ServiceUnavailable -> _feedbackMessage.value = res.message
          is StudentNinResult.Failed -> _feedbackMessage.value = res.message
        }
      } finally {
        _actionBusy.value = false
      }
    }
  }

  fun updateProfile(updated: UserProfile, onSuccess: () -> Unit = {}) {
    viewModelScope.launch {
      _actionBusy.value = true
      val res = profileRepo.updateStudentProfile(updated)
      _feedbackMessage.value =
        if (res.isSuccess) {
          onSuccess()
          "Profile updated successfully."
        } else {
          "Update failed: ${res.exceptionOrNull()?.localizedMessage ?: "Error"}"
        }
      _actionBusy.value = false
    }
  }

  fun editStudentAdmin(updated: UserProfile, onSuccess: () -> Unit = {}) {
    viewModelScope.launch {
      _actionBusy.value = true
      val res = profileRepo.adminEditStudentProfile(updated, actorName = actorDisplayName())
      _feedbackMessage.value =
        if (res.isSuccess) {
          onSuccess()
          "Updated ${updated.fullName}'s student record."
        } else {
          "Failed to update student: ${res.exceptionOrNull()?.localizedMessage}"
        }
      _actionBusy.value = false
    }
  }

  fun approveOrRejectStudentAdmin(targetUid: String, studentName: String, approvalStatus: String) {
    viewModelScope.launch {
      _actionBusy.value = true
      val res =
        profileRepo.adminUpdateApprovalStatus(
          targetUid = targetUid,
          studentName = studentName,
          approvalStatus = approvalStatus,
          actorName = actorDisplayName(),
        )
      _feedbackMessage.value =
        if (res.isSuccess) "$studentName registration marked ${approvalStatus.uppercase()}."
        else "Approval update failed: ${res.exceptionOrNull()?.localizedMessage}"
      _actionBusy.value = false
    }
  }

  fun updateStudentProgressAdmin(
    targetUid: String,
    studentName: String,
    progressPercent: Int,
    statusOverride: String? = null,
  ) {
    viewModelScope.launch {
      _actionBusy.value = true
      val res =
        profileRepo.adminUpdateStudentProgress(
          targetUid = targetUid,
          studentName = studentName,
          progressPercent = progressPercent,
          statusOverride = statusOverride,
          actorName = actorDisplayName(),
        )
      _feedbackMessage.value =
        if (res.isSuccess) "Course progress for $studentName updated to ${progressPercent.coerceIn(0, 100)}%."
        else "Progress update failed: ${res.exceptionOrNull()?.localizedMessage}"
      _actionBusy.value = false
    }
  }

  fun assignStudentToCourseAdmin(student: UserProfile, programme: Programme, onDone: () -> Unit = {}) {
    viewModelScope.launch {
      _actionBusy.value = true
      val enrRes =
        academicRepo.registerCourseEnrollment(
          studentUid = student.userId,
          studentName = student.fullName,
          studentIdNumber = student.studentIdNumber,
          programme = programme,
          session = institutionSettings.value.activeSession,
        )
      if (enrRes.isSuccess) {
        profileRepo.adminEditStudentProfile(
          student.copy(
            selectedProgrammeId = programme.id,
            selectedProgrammeTitle = programme.title,
          ),
          actorName = actorDisplayName(),
        )
        profileRepo.logAdminActivity(
          actorName = actorDisplayName(),
          action = "ASSIGN_COURSE",
          targetId = student.userId,
          details = "Assigned ${student.fullName} to ${programme.title}",
        )
        _feedbackMessage.value = "Assigned ${student.fullName} to ${programme.title}."
        onDone()
      } else {
        _feedbackMessage.value =
          "Course assignment failed: ${enrRes.exceptionOrNull()?.localizedMessage}"
      }
      _actionBusy.value = false
    }
  }

  fun updateStudentStatusAdmin(targetUid: String, status: String, studentName: String = "") {
    viewModelScope.launch {
      _actionBusy.value = true
      val res =
        profileRepo.adminUpdateStudentStatus(
          targetUid = targetUid,
          newStatus = status,
          studentName = studentName,
          actorName = actorDisplayName(),
        )
      _feedbackMessage.value =
        if (res.isSuccess) "Account status updated to $status."
        else "Failed to update status: ${res.exceptionOrNull()?.localizedMessage}"
      _actionBusy.value = false
    }
  }

  fun deleteStudentAdmin(targetUid: String, studentName: String = "") {
    viewModelScope.launch {
      _actionBusy.value = true
      val res =
        profileRepo.adminDeleteStudent(
          targetUid = targetUid,
          studentName = studentName,
          actorName = actorDisplayName(),
        )
      _feedbackMessage.value =
        if (res.isSuccess) "Student record deleted."
        else "Delete failed: ${res.exceptionOrNull()?.localizedMessage}"
      _actionBusy.value = false
    }
  }

  fun assignUserRoleAdmin(
    targetUid: String,
    fullName: String,
    email: String,
    role: String,
    specialization: String,
    assignedCourseIds: List<String>,
  ) {
    viewModelScope.launch {
      _actionBusy.value = true
      val res =
        profileRepo.adminAssignRole(
          targetUid = targetUid,
          fullName = fullName,
          email = email,
          role = role,
          specialization = specialization,
          assignedCourseIds = assignedCourseIds,
          actorName = actorDisplayName(),
        )
      _feedbackMessage.value =
        if (res.isSuccess) "Updated role for $fullName to ${role.uppercase()}."
        else "Role update failed: ${res.exceptionOrNull()?.localizedMessage}"
      _actionBusy.value = false
    }
  }

  fun saveProgramme(programme: Programme, onDone: () -> Unit = {}) {
    viewModelScope.launch {
      _actionBusy.value = true
      val res = academicRepo.saveProgramme(programme)
      if (res.isSuccess && _isAdminVerified.value) {
        profileRepo.logAdminActivity(
          actorName = actorDisplayName(),
          action = "SAVE_COURSE",
          targetId = res.getOrDefault(programme.id),
          details = "Saved course '${programme.title}' (${JyCatalogDefaults.formatNaira(programme.feeNaira)})",
        )
      }
      _feedbackMessage.value =
        if (res.isSuccess) {
          onDone()
          "Course '${programme.title}' saved."
        } else {
          "Failed to save course: ${res.exceptionOrNull()?.localizedMessage}"
        }
      _actionBusy.value = false
    }
  }

  fun toggleProgrammeActiveAdmin(programme: Programme) {
    viewModelScope.launch {
      _actionBusy.value = true
      val next = !programme.active
      val res = academicRepo.toggleProgrammeActive(programme.id, next)
      if (res.isSuccess) {
        profileRepo.logAdminActivity(
          actorName = actorDisplayName(),
          action = "TOGGLE_COURSE",
          targetId = programme.id,
          details = "Set '${programme.title}' availability to ${if (next) "AVAILABLE" else "DISABLED"}",
        )
      }
      _feedbackMessage.value =
        if (res.isSuccess) "${programme.title} marked ${if (next) "Available" else "Unavailable"}."
        else "Update failed: ${res.exceptionOrNull()?.localizedMessage}"
      _actionBusy.value = false
    }
  }

  fun deleteProgramme(programmeId: String) {
    viewModelScope.launch {
      _actionBusy.value = true
      val res = academicRepo.deleteProgramme(programmeId)
      if (res.isSuccess && _isAdminVerified.value) {
        profileRepo.logAdminActivity(
          actorName = actorDisplayName(),
          action = "DELETE_COURSE",
          targetId = programmeId,
          details = "Deleted course $programmeId",
        )
      }
      _feedbackMessage.value =
        if (res.isSuccess) "Course removed."
        else "Failed to delete course: ${res.exceptionOrNull()?.localizedMessage}"
      _actionBusy.value = false
    }
  }

  fun updateStudentScheduleAndStatusAdmin(
    student: UserProfile,
    startDate: String,
    expectedEndDate: String,
    trainingSessionId: String,
    trainingSessionLabel: String,
    trainingLocation: String,
    trainingMode: String,
    trainingStatus: String,
    practicalAssignmentsCompleted: Int,
    reasonNote: String = "",
    onDone: () -> Unit = {},
  ) {
    viewModelScope.launch {
      _actionBusy.value = true
      if (trainingSessionId.isNotBlank() && trainingSessionId != student.trainingSessionId) {
        val capRes = academicRepo.checkSessionCapacityAvailable(trainingSessionId, excludeUserId = student.userId)
        if (capRes.isFailure) {
          _feedbackMessage.value = capRes.exceptionOrNull()?.localizedMessage ?: "Target session is full."
          _actionBusy.value = false
          return@launch
        }
      }
      val res =
        profileRepo.adminUpdateStudentScheduleAndStatus(
          student = student,
          startDate = startDate,
          expectedEndDate = expectedEndDate,
          trainingSessionId = trainingSessionId,
          trainingSessionLabel = trainingSessionLabel,
          trainingLocation = trainingLocation,
          trainingMode = trainingMode,
          trainingStatus = trainingStatus,
          practicalAssignmentsCompleted = practicalAssignmentsCompleted,
          reasonNote = reasonNote,
          actorName = actorDisplayName(),
        )
      _feedbackMessage.value =
        if (res.isSuccess) {
          onDone()
          "Updated schedule & status for ${student.fullName} (${JyCatalogDefaults.formatTrainingStatusLabel(trainingStatus)})."
        } else {
          "Schedule update failed: ${res.exceptionOrNull()?.localizedMessage}"
        }
      _actionBusy.value = false
    }
  }

  fun saveTrainingSessionAdmin(session: TrainingSessionConfig, onDone: () -> Unit = {}) {
    viewModelScope.launch {
      _actionBusy.value = true
      val res = academicRepo.saveTrainingSession(session)
      if (res.isSuccess && _isAdminVerified.value) {
        profileRepo.logAdminActivity(
          actorName = actorDisplayName(),
          action = "SAVE_TRAINING_SESSION",
          targetId = res.getOrDefault(session.id),
          details = "Saved session '${session.label}' (${session.location}, cap=${session.maxCapacity})",
        )
      }
      _feedbackMessage.value =
        if (res.isSuccess) {
          onDone()
          "Training session '${session.label}' saved."
        } else {
          "Failed to save session: ${res.exceptionOrNull()?.localizedMessage}"
        }
      _actionBusy.value = false
    }
  }

  fun toggleTrainingSessionActiveAdmin(session: TrainingSessionConfig) {
    viewModelScope.launch {
      _actionBusy.value = true
      val next = !session.active
      val res = academicRepo.toggleTrainingSessionActive(session.id, next)
      _feedbackMessage.value =
        if (res.isSuccess) "${session.label} marked ${if (next) "Active" else "Paused"}."
        else "Session update failed: ${res.exceptionOrNull()?.localizedMessage}"
      _actionBusy.value = false
    }
  }

  fun enrollInProgramme(
    programme: Programme,
    trainingLocation: String = JyCatalogDefaults.LOCATION_ABUJA,
    trainingMode: String = JyCatalogDefaults.MODE_PHYSICAL,
    trainingSessionId: String = "",
    trainingSessionLabel: String = "",
    startDate: String = JyCatalogDefaults.todayIsoDate(),
    expectedEndDate: String = "",
    onDone: () -> Unit = {},
  ) {
    val profile = (userProfileState.value as? UiState.Success)?.data
    if (profile == null) {
      _feedbackMessage.value = "Complete your student registration profile before registering for a course."
      return
    }
    viewModelScope.launch {
      _actionBusy.value = true
      val res =
        academicRepo.registerCourseEnrollment(
          studentUid = currentUserId,
          studentName = profile.fullName,
          studentIdNumber = profile.studentIdNumber,
          programme = programme,
          session = institutionSettings.value.activeSession,
          trainingLocation = trainingLocation,
          trainingMode = trainingMode,
          trainingSessionId = trainingSessionId,
          trainingSessionLabel = trainingSessionLabel,
          startDate = startDate,
          expectedEndDate = expectedEndDate,
        )
      _feedbackMessage.value =
        if (res.isSuccess) {
          onDone()
          "Enrolled in ${programme.title}. Tuition invoice created."
        } else {
          "Enrollment failed: ${res.exceptionOrNull()?.localizedMessage}"
        }
      _actionBusy.value = false
    }
  }

  fun updateEnrollmentStatusAdmin(enrollmentId: String, status: String) {
    viewModelScope.launch {
      _actionBusy.value = true
      val res = academicRepo.updateEnrollmentStatus(enrollmentId, status)
      _feedbackMessage.value =
        if (res.isSuccess) "Enrolment status updated to ${status.uppercase()}."
        else "Update failed: ${res.exceptionOrNull()?.localizedMessage}"
      _actionBusy.value = false
    }
  }

  fun saveServiceAdmin(service: JyServiceItem, onDone: () -> Unit = {}) {
    viewModelScope.launch {
      _actionBusy.value = true
      val res = financeRepo.saveService(service)
      if (res.isSuccess && _isAdminVerified.value) {
        profileRepo.logAdminActivity(
          actorName = actorDisplayName(),
          action = "SAVE_SERVICE",
          targetId = res.getOrDefault(service.id),
          details = "Saved service '${service.title}' (${JyCatalogDefaults.formatNaira(service.defaultFeeNaira)})",
        )
      }
      _feedbackMessage.value =
        if (res.isSuccess) {
          onDone()
          "Service '${service.title}' saved."
        } else {
          "Failed to save service: ${res.exceptionOrNull()?.localizedMessage}"
        }
      _actionBusy.value = false
    }
  }

  fun toggleServicePaymentAdmin(service: JyServiceItem) {
    viewModelScope.launch {
      _actionBusy.value = true
      val next = !service.paymentEnabled
      val res = financeRepo.toggleServicePayment(service.id, next)
      if (res.isSuccess && _isAdminVerified.value) {
        profileRepo.logAdminActivity(
          actorName = actorDisplayName(),
          action = "TOGGLE_SERVICE_PAYMENT",
          targetId = service.id,
          details = "Set payment for '${service.title}' to ${if (next) "ENABLED" else "DISABLED"}",
        )
      }
      _feedbackMessage.value =
        if (res.isSuccess) "${service.title} payment ${if (next) "enabled" else "disabled"}."
        else "Update failed: ${res.exceptionOrNull()?.localizedMessage}"
      _actionBusy.value = false
    }
  }

  fun deleteServiceAdmin(serviceId: String) {
    viewModelScope.launch {
      _actionBusy.value = true
      val res = financeRepo.deleteService(serviceId)
      if (res.isSuccess && _isAdminVerified.value) {
        profileRepo.logAdminActivity(
          actorName = actorDisplayName(),
          action = "DELETE_SERVICE",
          targetId = serviceId,
          details = "Removed service $serviceId",
        )
      }
      _feedbackMessage.value =
        if (res.isSuccess) "Service removed."
        else "Failed to delete service: ${res.exceptionOrNull()?.localizedMessage}"
      _actionBusy.value = false
    }
  }

  fun createServiceRequest(
    service: JyServiceItem,
    details: String,
    customFeeNaira: Long? = null,
    customerPhoneOverride: String = "",
    onCreated: (ServiceRequest) -> Unit = {},
  ) {
    val profile = (userProfileState.value as? UiState.Success)?.data
    val name = profile?.fullName?.ifBlank { currentUserDisplayName } ?: currentUserDisplayName
    val phone = customerPhoneOverride.trim().ifBlank { profile?.phoneNumber.orEmpty() }
    val email = profile?.email?.ifBlank { currentUserEmail } ?: currentUserEmail
    val regNo = profile?.studentIdNumber?.ifBlank { "JYC-CLIENT" } ?: "JYC-CLIENT"
    viewModelScope.launch {
      _actionBusy.value = true
      val res =
        financeRepo.createServiceRequest(
          customerUid = currentUserId,
          customerName = name,
          customerPhone = phone,
          customerEmail = email,
          customerRegNumber = regNo,
          service = service,
          details = details,
          customFeeNaira = customFeeNaira,
        )
      val created = res.getOrNull()
      if (created != null) {
        _feedbackMessage.value =
          "Service request ${created.requestNumber} & invoice ${created.invoiceNumber} created."
        onCreated(created)
      } else {
        _feedbackMessage.value =
          "Failed to create service request: ${res.exceptionOrNull()?.localizedMessage}"
      }
      _actionBusy.value = false
    }
  }

  fun updateServiceRequestAdmin(
    requestId: String,
    status: String,
    totalFeeNaira: Long? = null,
    adminNotes: String = "",
    onDone: () -> Unit = {},
  ) {
    viewModelScope.launch {
      _actionBusy.value = true
      val res =
        financeRepo.updateServiceRequestAdmin(
          requestId = requestId,
          status = status,
          totalFeeNaira = totalFeeNaira,
          adminNotes = adminNotes,
          actorName = actorDisplayName(),
        )
      _feedbackMessage.value =
        if (res.isSuccess) {
          onDone()
          "Service request updated."
        } else {
          "Update failed: ${res.exceptionOrNull()?.localizedMessage}"
        }
      _actionBusy.value = false
    }
  }

  fun submitManualOpayPayment(
    enrollment: Enrollment,
    amountNaira: Long,
    reference: String,
    paymentDate: String,
    senderName: String,
    evidenceBase64: String,
    onDone: () -> Unit = {},
  ) {
    submitUniversalTransferPayment(
      enrollment = enrollment,
      serviceRequest = null,
      amountNaira = amountNaira,
      method = "opay_transfer",
      reference = reference,
      paymentDate = paymentDate,
      senderName = senderName,
      senderBank = JyCatalogDefaults.OFFICIAL_OPAY_BANK,
      evidenceBase64 = evidenceBase64,
      onDone = onDone,
    )
  }

  fun submitUniversalTransferPayment(
    enrollment: Enrollment? = null,
    serviceRequest: ServiceRequest? = null,
    amountNaira: Long,
    method: String,
    reference: String,
    paymentDate: String,
    senderName: String,
    senderBank: String,
    evidenceBase64: String,
    onDone: () -> Unit = {},
  ) {
    val profile = (userProfileState.value as? UiState.Success)?.data
    val name = profile?.fullName?.ifBlank { currentUserDisplayName } ?: currentUserDisplayName
    val studentId =
      profile?.studentIdNumber?.ifBlank { serviceRequest?.requestNumber ?: "JYC-PENDING" }
        ?: (serviceRequest?.requestNumber ?: "JYC-PENDING")
    viewModelScope.launch {
      _actionBusy.value = true
      val res =
        financeRepo.submitUniversalPayment(
          customerUid = currentUserId,
          customerName = name,
          customerIdNumber = studentId,
          enrollment = enrollment,
          serviceRequest = serviceRequest,
          amountNaira = amountNaira,
          method = method,
          reference = reference,
          paymentDate = paymentDate,
          senderName = senderName,
          senderBank = senderBank,
          evidenceBase64 = evidenceBase64,
        )
      _feedbackMessage.value =
        if (res.isSuccess) {
          onDone()
          "Payment submitted for admin verification (Ref: $reference)."
        } else {
          "Payment submission failed: ${res.exceptionOrNull()?.localizedMessage}"
        }
      _actionBusy.value = false
    }
  }

  fun submitOnlinePayment(
    enrollment: Enrollment,
    amountNaira: Long,
    onDone: (String) -> Unit = {},
  ) {
    submitUniversalOnlinePayment(
      enrollment = enrollment,
      serviceRequest = null,
      amountNaira = amountNaira,
      onDone = onDone,
    )
  }

  fun submitUniversalOnlinePayment(
    enrollment: Enrollment? = null,
    serviceRequest: ServiceRequest? = null,
    amountNaira: Long,
    onDone: (String) -> Unit = {},
  ) {
    val profile = (userProfileState.value as? UiState.Success)?.data
    val name = profile?.fullName?.ifBlank { currentUserDisplayName } ?: currentUserDisplayName
    val studentId =
      profile?.studentIdNumber?.ifBlank { serviceRequest?.requestNumber ?: "JYC-PENDING" }
        ?: (serviceRequest?.requestNumber ?: "JYC-PENDING")
    val ref = PaymentGatewayClient.generateTransactionReference()
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    viewModelScope.launch {
      _actionBusy.value = true
      val res =
        financeRepo.submitUniversalPayment(
          customerUid = currentUserId,
          customerName = name,
          customerIdNumber = studentId,
          enrollment = enrollment,
          serviceRequest = serviceRequest,
          amountNaira = amountNaira,
          method = "online_gateway",
          reference = ref,
          paymentDate = today,
          senderName = name,
          senderBank = "Online Gateway",
          evidenceBase64 = "",
        )
      if (res.isSuccess) {
        val paymentId = res.getOrThrow()
        val verify =
          PaymentGatewayClient.verifyTransactionWithBackend(
            reference = ref,
            amountNaira = amountNaira,
            studentIdNumber = studentId,
            paymentId = paymentId,
          )
        _feedbackMessage.value =
          when (verify) {
            is GatewayVerificationResult.Verified -> "Payment verified: ${verify.message}"
            is GatewayVerificationResult.PendingManualReview ->
              "Reference $ref generated. ${verify.reason}"
            is GatewayVerificationResult.Failed ->
              "Reference $ref saved (verification pending): ${verify.error}"
          }
        onDone(ref)
      } else {
        _feedbackMessage.value =
          "Online payment failed: ${res.exceptionOrNull()?.localizedMessage}"
      }
      _actionBusy.value = false
    }
  }

  fun recordAdminPayment(
    enrollment: Enrollment? = null,
    serviceRequest: ServiceRequest? = null,
    amountNaira: Long,
    method: String,
    reference: String,
    paymentDate: String,
    remarks: String,
    onDone: () -> Unit = {},
  ) {
    viewModelScope.launch {
      _actionBusy.value = true
      val res =
        financeRepo.recordAdminPayment(
          enrollment = enrollment,
          serviceRequest = serviceRequest,
          amountNaira = amountNaira,
          method = method,
          reference = reference,
          paymentDate = paymentDate,
          remarks = remarks,
          actorName = actorDisplayName(),
        )
      val targetLabel = enrollment?.studentName ?: serviceRequest?.customerName ?: "Customer"
      _feedbackMessage.value =
        if (res.isSuccess) {
          onDone()
          "Recorded ${JyCatalogDefaults.formatNaira(amountNaira)} payment for $targetLabel."
        } else {
          "Failed to record payment: ${res.exceptionOrNull()?.localizedMessage}"
        }
      _actionBusy.value = false
    }
  }

  fun reviewPaymentAdmin(payment: Payment, approve: Boolean, remarks: String) {
    viewModelScope.launch {
      _actionBusy.value = true
      val res = financeRepo.adminReviewPayment(payment, approve, remarks, actorName = actorDisplayName())
      _feedbackMessage.value =
        if (res.isSuccess) {
          if (approve) "Payment ${payment.reference} approved & ledger updated."
          else "Payment ${payment.reference} rejected."
        } else {
          "Review failed: ${res.exceptionOrNull()?.localizedMessage}"
        }
      _actionBusy.value = false
    }
  }

  fun markAttendance(
    studentUid: String,
    studentName: String,
    studentIdNumber: String,
    programme: Programme,
    dateKey: String,
    status: String,
    remarks: String = "",
  ) {
    viewModelScope.launch {
      val res =
        academicRepo.recordAttendance(
          studentUid = studentUid,
          studentName = studentName,
          studentIdNumber = studentIdNumber,
          programme = programme,
          dateKey = dateKey,
          status = status,
          remarks = remarks,
        )
      if (res.isFailure) {
        _feedbackMessage.value =
          "Failed to mark attendance: ${res.exceptionOrNull()?.localizedMessage}"
      } else {
        _feedbackMessage.value = "Marked $studentName as ${status.uppercase()} for $dateKey."
      }
    }
  }

  fun saveResult(
    resultId: String?,
    studentUid: String,
    studentName: String,
    studentIdNumber: String,
    programme: Programme,
    assignmentScore: Long,
    examScore: Long,
    remarks: String,
    published: Boolean,
    onDone: () -> Unit = {},
  ) {
    viewModelScope.launch {
      _actionBusy.value = true
      val res =
        academicRepo.saveAcademicResult(
          resultId = resultId,
          studentUid = studentUid,
          studentName = studentName,
          studentIdNumber = studentIdNumber,
          programme = programme,
          session = institutionSettings.value.activeSession,
          assignmentScore = assignmentScore,
          examScore = examScore,
          remarks = remarks,
          published = published,
        )
      _feedbackMessage.value =
        if (res.isSuccess) {
          onDone()
          if (published) "Result published for $studentName." else "Draft result saved for $studentName."
        } else {
          "Failed to save result: ${res.exceptionOrNull()?.localizedMessage}"
        }
      _actionBusy.value = false
    }
  }

  fun issueCertificate(
    studentUid: String,
    studentName: String,
    studentIdNumber: String,
    programmeId: String,
    programmeTitle: String,
    courseDuration: String = "",
    trainingLocation: String = JyCatalogDefaults.LOCATION_ABUJA,
    graduationDate: String,
    onDone: () -> Unit = {},
  ) {
    val settings = institutionSettings.value
    viewModelScope.launch {
      _actionBusy.value = true
      val studentRecord = allUsersAdmin.value.firstOrNull { it.userId == studentUid }
      val enrRecord =
        enrollments.value.firstOrNull { it.userId == studentUid && it.programmeId == programmeId }
      val confirmed =
        (studentRecord?.trainingStatus == "completed" ||
          studentRecord?.status == "graduated" ||
          enrRecord?.trainingStatus == "completed" ||
          enrRecord?.status in listOf("completed", "graduated"))
      if (!confirmed && (studentRecord != null || enrRecord != null)) {
        _feedbackMessage.value =
          "Confirm training completion for $studentName before issuing a certificate."
        _actionBusy.value = false
        return@launch
      }
      val resolvedDuration =
        courseDuration.ifBlank {
          programmes.value.firstOrNull { it.id == programmeId }?.duration
            ?: studentRecord?.trainingDuration.orEmpty()
        }
      val resolvedLocation =
        trainingLocation.ifBlank {
          enrRecord?.trainingLocation?.ifBlank { null }
            ?: studentRecord?.trainingLocation?.ifBlank { null }
            ?: JyCatalogDefaults.LOCATION_ABUJA
        }
      val res =
        academicRepo.issueCertificate(
          studentUid = studentUid,
          studentName = studentName,
          studentIdNumber = studentIdNumber,
          programmeId = programmeId,
          programmeTitle = programmeTitle,
          courseDuration = resolvedDuration,
          trainingLocation = resolvedLocation,
          graduationDate = graduationDate,
          signatoryName = settings.signatoryName,
          signatoryTitle = settings.signatoryTitle,
        )
      if (res.isSuccess && _isAdminVerified.value) {
        profileRepo.logAdminActivity(
          actorName = actorDisplayName(),
          action = "ISSUE_CERTIFICATE",
          targetId = res.getOrDefault(""),
          details = "Issued certificate for $studentName ($programmeTitle)",
        )
      }
      _feedbackMessage.value =
        if (res.isSuccess) {
          onDone()
          "Certificate issued for $studentName!"
        } else {
          "Certificate issuance failed: ${res.exceptionOrNull()?.localizedMessage}"
        }
      _actionBusy.value = false
    }
  }

  fun verifyCertificateByCode(
    code: String,
    onResult: (Certificate?, String?) -> Unit,
  ) {
    viewModelScope.launch {
      val res = academicRepo.verifyCertificateByCode(code)
      if (res.isSuccess) {
        val cert = res.getOrNull()
        onResult(cert, if (cert == null) "No JY-Computers certificate found matching '$code'." else null)
      } else {
        onResult(null, res.exceptionOrNull()?.localizedMessage ?: "Verification lookup failed.")
      }
    }
  }

  fun addLearningMaterial(
    programme: Programme,
    title: String,
    description: String,
    resourceUrl: String,
    onDone: () -> Unit = {},
  ) {
    val profile = (userProfileState.value as? UiState.Success)?.data
    val author = profile?.fullName?.ifBlank { currentUserDisplayName } ?: currentUserDisplayName
    viewModelScope.launch {
      _actionBusy.value = true
      val res =
        academicRepo.addLearningMaterial(
          programmeId = programme.id,
          programmeTitle = programme.title,
          title = title,
          description = description,
          resourceUrl = resourceUrl,
          authorName = author,
        )
      _feedbackMessage.value =
        if (res.isSuccess) {
          onDone()
          "Learning material shared."
        } else {
          "Failed to share material: ${res.exceptionOrNull()?.localizedMessage}"
        }
      _actionBusy.value = false
    }
  }

  fun saveInstitutionSettings(settings: InstitutionSettings) {
    viewModelScope.launch {
      _actionBusy.value = true
      val res = profileRepo.saveInstitutionSettings(settings)
      if (res.isSuccess && _isAdminVerified.value) {
        profileRepo.logAdminActivity(
          actorName = actorDisplayName(),
          action = "SAVE_SETTINGS",
          targetId = "institution",
          details = "Updated institution & payment settings",
        )
      }
      _feedbackMessage.value =
        if (res.isSuccess) "Administrative settings saved."
        else "Failed to save settings: ${res.exceptionOrNull()?.localizedMessage}"
      _actionBusy.value = false
    }
  }

  fun seedDefaultProgrammesNow() {
    viewModelScope.launch {
      _actionBusy.value = true
      val res = profileRepo.seedInitialInstitutionIfNeeded()
      _feedbackMessage.value =
        if (res.isSuccess) "Default JY-Computers programmes & settings initialized."
        else "Seed failed: ${res.exceptionOrNull()?.localizedMessage}"
      _actionBusy.value = false
    }
  }

  private fun handleStreamError(stream: String, error: Throwable): String {
    val firestoreError =
      generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
    if (firestoreError == null && error is CancellationException) throw error
    val msg = unwrapFirestoreMessage(error, "Failed to load $stream")
    Log.w(TAG, "Stream error [$stream]: $msg", error)
    return msg
  }

  private companion object {
    const val TAG = "JyMainViewModel"
    const val STOP_TIMEOUT = 5000L
  }
}
