package com.example.data.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@IgnoreExtraProperties
data class InstitutionSettings(
  @DocumentId val id: String = "institution",
  val institutionName: String = "JY-COMPUTERS",
  val motto: String = "LEARN • PRACTICE • EXCEL — Empowering People Through Technology",
  val slogan: String = JyCatalogDefaults.OFFICIAL_SLOGAN,
  val contactPhone: String = JyCatalogDefaults.OFFICIAL_PRIMARY_PHONE,
  val alternativePhone: String = JyCatalogDefaults.OFFICIAL_ALT_PHONE,
  val whatsappNumber: String = JyCatalogDefaults.OFFICIAL_PRIMARY_PHONE,
  val email: String = JyCatalogDefaults.OFFICIAL_EMAIL,
  val website: String = JyCatalogDefaults.OFFICIAL_WEBSITE,
  val physicalAddress: String = JyCatalogDefaults.OFFICIAL_HEAD_OFFICE_ADDRESS,
  val branchOfficeAddress: String = JyCatalogDefaults.OFFICIAL_BRANCH_OFFICE_ADDRESS,
  val opayBankName: String = JyCatalogDefaults.OFFICIAL_OPAY_BANK,
  val opayAccountName: String = JyCatalogDefaults.OFFICIAL_OPAY_ACCOUNT_NAME,
  val opayAccountNumber: String = JyCatalogDefaults.OFFICIAL_OPAY_ACCOUNT_NUMBER,
  val opayInstructions: String = JyCatalogDefaults.OFFICIAL_OPAY_INSTRUCTIONS,
  val onlinePaymentUrl: String = "",
  val paymentsEnabled: Boolean = true,
  val allowPartialPayment: Boolean = true,
  val activeSession: String = "2026/2027 Session",
  val signatoryName: String = "Dr. Joshua Dangana",
  val signatoryTitle: String = "Director of Academic Studies",
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class Programme(
  @DocumentId val id: String = "",
  val title: String = "",
  val description: String = "",
  val duration: String = "",
  val feeNaira: Long = 0L,
  val category: String = "Foundation",
  val level: String = "All Levels",
  val instructorUid: String = "",
  val instructorName: String = "Faculty Instructor",
  val scheduleText: String = "Mon - Thu • 9:00 AM",
  val outlineTopics: List<String> = emptyList(),
  val practicalAssignmentsCount: Int = 5,
  val certificateEligible: Boolean = true,
  val registrationFeeNaira: Long = 2_000L,
  val requiresFullUpfront: Boolean = false,
  val availableLocations: List<String> = JyCatalogDefaults.TRAINING_LOCATIONS,
  val availableModes: List<String> = JyCatalogDefaults.TRAINING_MODES,
  val active: Boolean = true,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class TrainingSessionConfig(
  @DocumentId val id: String = "",
  val label: String = "",
  val startTime: String = "9:00 AM",
  val endTime: String = "11:00 AM",
  val location: String = JyCatalogDefaults.LOCATION_ABUJA,
  val maxCapacity: Int = 15,
  val daysOfWeek: List<String> = listOf("Mon", "Tue", "Wed", "Thu", "Fri"),
  val scheduleSummary: String = "Mon - Fri",
  val active: Boolean = true,
  val notes: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class UserProfile(
  @DocumentId val id: String = "",
  val userId: String = "",
  val role: String = "student",
  val studentIdNumber: String = "",
  val fullName: String = "",
  val gender: String = "Male",
  val dateOfBirth: String = "",
  val phoneNumber: String = "",
  val whatsappNumber: String = "",
  val email: String = "",
  val nationality: String = "Nigerian",
  val residentialAddress: String = "",
  val stateOfOrigin: String = "",
  val localGovernmentArea: String = "",
  val highestQualification: String = "",
  val institutionName: String = "",
  val academicStatus: String = "",
  val areaOfSpecialization: String = "",
  val computerKnowledgeLevel: String = "Beginner",
  val previousTraining: String = "",
  val existingSkills: String = "",
  val nextOfKin: String = "",
  val nextOfKinRelationship: String = "",
  val nextOfKinPhone: String = "",
  val nextOfKinAltPhone: String = "",
  val guardianName: String = "",
  val guardianPhone: String = "",
  val passportPhotoBase64: String = "",
  val selectedProgrammeId: String = "",
  val selectedProgrammeTitle: String = "",
  val courseCategory: String = "",
  val trainingLevel: String = "Beginner",
  val trainingDuration: String = "",
  val startDate: String = "",
  val expectedEndDate: String = "",
  val trainingSessionId: String = "",
  val trainingSessionLabel: String = "",
  val trainingLocation: String = JyCatalogDefaults.LOCATION_ABUJA,
  val trainingMode: String = JyCatalogDefaults.MODE_PHYSICAL,
  val trainingStatus: String = "upcoming",
  val scheduleHistory: List<String> = emptyList(),
  val declarationAccepted: Boolean = false,
  val practicalAssignmentsCompleted: Int = 0,
  val registrationDate: String = "",
  val approvalStatus: String = "pending",
  val paymentStatus: String = "unpaid",
  val courseProgressPercent: Int = 0,
  val status: String = "active",
  val ninHmac: String = "",
  val ninLast4: String = "",
  val ninVerified: Boolean = false,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class DirectoryEntry(
  @DocumentId val id: String = "",
  val userId: String = "",
  val fullName: String = "",
  val studentIdNumber: String = "",
  val role: String = "student",
  val selectedProgrammeTitle: String = "",
  val isOnline: Boolean = true,
  @ServerTimestamp val lastSeenAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class InstructorRole(
  @DocumentId val id: String = "",
  val uid: String = "",
  val fullName: String = "",
  val email: String = "",
  val specialization: String = "",
  val assignedCourseIds: List<String> = emptyList(),
  val active: Boolean = true,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class Enrollment(
  @DocumentId val id: String = "",
  val userId: String = "",
  val studentName: String = "",
  val studentIdNumber: String = "",
  val programmeId: String = "",
  val programmeTitle: String = "",
  val instructorUid: String = "",
  val session: String = "",
  val trainingLocation: String = JyCatalogDefaults.LOCATION_ABUJA,
  val trainingMode: String = JyCatalogDefaults.MODE_PHYSICAL,
  val trainingSessionId: String = "",
  val trainingSessionLabel: String = "",
  val startDate: String = "",
  val expectedEndDate: String = "",
  val trainingStatus: String = "upcoming",
  val registrationFeeNaira: Long = 0L,
  val requiresFullUpfront: Boolean = false,
  val minimumInitialPaymentNaira: Long = 0L,
  val balanceDueDate: String = "",
  val practicalAssignmentsCompleted: Int = 0,
  val practicalAssignmentsTotal: Int = 0,
  val scheduleHistory: List<String> = emptyList(),
  val completionConfirmedAt: String = "",
  val completionConfirmedByUid: String = "",
  val totalFeeNaira: Long = 0L,
  val amountPaidNaira: Long = 0L,
  val status: String = "active",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  val outstandingNaira: Long
    get() = (totalFeeNaira - amountPaidNaira).coerceAtLeast(0L)
}

@IgnoreExtraProperties
data class JyServiceItem(
  @DocumentId val id: String = "",
  val title: String = "",
  val category: String = "Cyber Café & Online Services",
  val description: String = "",
  val defaultFeeNaira: Long = 0L,
  val paymentEnabled: Boolean = true,
  val allowPartialPayment: Boolean = true,
  val isTrainingCourse: Boolean = false,
  val linkedProgrammeId: String = "",
  val active: Boolean = true,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class ServiceRequest(
  @DocumentId val id: String = "",
  val userId: String = "",
  val customerName: String = "",
  val customerPhone: String = "",
  val customerEmail: String = "",
  val customerRegNumber: String = "",
  val requestNumber: String = "",
  val invoiceNumber: String = "",
  val serviceId: String = "",
  val serviceTitle: String = "",
  val serviceCategory: String = "",
  val details: String = "",
  val totalFeeNaira: Long = 0L,
  val amountPaidNaira: Long = 0L,
  val paymentStatus: String = "unpaid",
  val status: String = "pending",
  val adminNotes: String = "",
  val invoiceDate: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  val outstandingNaira: Long
    get() = (totalFeeNaira - amountPaidNaira).coerceAtLeast(0L)
}

@IgnoreExtraProperties
data class Payment(
  @DocumentId val id: String = "",
  val userId: String = "",
  val studentName: String = "",
  val studentIdNumber: String = "",
  val enrollmentId: String = "",
  val serviceRequestId: String = "",
  val requestNumber: String = "",
  val invoiceNumber: String = "",
  val programmeId: String = "",
  val programmeTitle: String = "",
  val serviceCategory: String = "Training Courses",
  val amountNaira: Long = 0L,
  val method: String = "opay_transfer",
  val reference: String = "",
  val referenceNormalized: String = "",
  val paymentDate: String = "",
  val senderName: String = "",
  val senderBank: String = "",
  val evidenceBase64: String = "",
  val status: String = "pending",
  val adminRemarks: String = "",
  val verifiedByUid: String = "",
  val verifiedByName: String = "",
  val verifiedAt: Timestamp? = null,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class AttendanceRecord(
  @DocumentId val id: String = "",
  val studentUid: String = "",
  val studentName: String = "",
  val studentIdNumber: String = "",
  val programmeId: String = "",
  val programmeTitle: String = "",
  val instructorUid: String = "",
  val dateKey: String = "",
  val status: String = "present",
  val markedByUid: String = "",
  val remarks: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class AcademicResult(
  @DocumentId val id: String = "",
  val studentUid: String = "",
  val studentName: String = "",
  val studentIdNumber: String = "",
  val programmeId: String = "",
  val programmeTitle: String = "",
  val instructorUid: String = "",
  val session: String = "",
  val assignmentScore: Long = 0L,
  val examScore: Long = 0L,
  val totalScore: Long = 0L,
  val grade: String = "F",
  val remarks: String = "",
  val published: Boolean = false,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class Certificate(
  @DocumentId val id: String = "",
  val studentUid: String = "",
  val studentName: String = "",
  val studentIdNumber: String = "",
  val programmeId: String = "",
  val programmeTitle: String = "",
  val courseDuration: String = "",
  val trainingLocation: String = JyCatalogDefaults.LOCATION_ABUJA,
  val graduationDate: String = "",
  val verificationCode: String = "",
  val signatoryName: String = "",
  val signatoryTitle: String = "",
  val issuedByUid: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class Announcement(
  @DocumentId val id: String = "",
  val title: String = "",
  val body: String = "",
  val category: String = "general",
  val targetRole: String = "all",
  val eventDate: String = "",
  val authorName: String = "",
  val authorUid: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class LearningMaterial(
  @DocumentId val id: String = "",
  val programmeId: String = "",
  val programmeTitle: String = "",
  val title: String = "",
  val description: String = "",
  val resourceUrl: String = "",
  val authorName: String = "",
  val authorUid: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class AppNotification(
  @DocumentId val id: String = "",
  val userId: String = "",
  val title: String = "",
  val message: String = "",
  val type: String = "announcement",
  val programmeId: String = "",
  val isRead: Boolean = false,
  @ServerTimestamp val createdAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class ChatRoom(
  @DocumentId val id: String = "",
  val roomType: String = "group",
  val title: String = "",
  val programmeId: String = "",
  val memberUids: List<String> = emptyList(),
  val isGroupPublic: Boolean = false,
  val typingUids: List<String> = emptyList(),
  val lastMessage: String = "",
  val lastSenderName: String = "",
  val lastMessageAt: Timestamp? = null,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class ChatMessage(
  @DocumentId val id: String = "",
  val roomId: String = "",
  val senderUid: String = "",
  val senderName: String = "",
  val text: String = "",
  val imageBase64: String = "",
  val attachmentName: String = "",
  val memberUids: List<String> = emptyList(),
  val isGroupPublic: Boolean = false,
  val readBy: List<String> = emptyList(),
  val reported: Boolean = false,
  val deleted: Boolean = false,
  @ServerTimestamp val createdAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class ChatReport(
  @DocumentId val id: String = "",
  val reporterUid: String = "",
  val reportedUid: String = "",
  val roomId: String = "",
  val messageId: String = "",
  val reason: String = "",
  val messagePreview: String = "",
  val status: String = "open",
  @ServerTimestamp val createdAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class BlockedUser(
  @DocumentId val id: String = "",
  val blockedUid: String = "",
  val blockedName: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
)

@IgnoreExtraProperties
data class ActivityLog(
  @DocumentId val id: String = "",
  val actorUid: String = "",
  val actorName: String = "",
  val action: String = "",
  val targetId: String = "",
  val details: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
)

object JyCatalogDefaults {
  const val SINGLE_ADMIN_UID = "msUb7EcbUye0HyBqCNMe7FCIKvA3"
  const val SINGLE_ADMIN_ROLE_LABEL = "Single Owner Administrator"
  const val OWNER_ADMIN_EMAIL = "joshua.dangana@gmail.com"
  const val OWNER_ADMIN_PHONE_LOCAL = "07031677024"
  const val OWNER_ADMIN_PHONE_E164 = "+2347031677024"
  const val ADMIN_CLAIM_KEY = "jySingleAdmin"
  const val REQUIRED_ADMIN_ROLE = "admin"
  const val ADMIN_SIGN_IN_PROVIDER = "custom"

  private val NIGERIAN_MOBILE_NATIONAL_REGEX = Regex("^[789][01]\\d{8}$")
  private val ALLOWED_PHONE_CHARS_REGEX = Regex("^[+\\d\\s()\\-\\.]+$")
  private val PHONE_SEPARATORS_REGEX = Regex("[\\s()\\-\\.]")
  private val DIGITS_ONLY_REGEX = Regex("^\\d+$")

  fun normalizeNigerianAdminPhone(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || !ALLOWED_PHONE_CHARS_REGEX.matches(trimmed)) return null
    val stripped = trimmed.replace(PHONE_SEPARATORS_REGEX, "")
    val digits =
      when {
        stripped.startsWith("+") -> stripped.substring(1)
        stripped.startsWith("00234") -> "234" + stripped.substring(5)
        else -> stripped
      }
    if (!DIGITS_ONLY_REGEX.matches(digits)) return null

    val national =
      when {
        digits.startsWith("2340") && digits.length == 14 -> digits.substring(4)
        digits.startsWith("234") && digits.length == 13 -> digits.substring(3)
        digits.startsWith("0") && digits.length == 11 -> digits.substring(1)
        digits.length == 10 && NIGERIAN_MOBILE_NATIONAL_REGEX.matches(digits) -> digits
        else -> return null
      }

    if (!NIGERIAN_MOBILE_NATIONAL_REGEX.matches(national)) return null
    return "+234$national"
  }

  fun formatNigerianLocalPhone(phone: String?): String? {
    val normalized = normalizeNigerianAdminPhone(phone) ?: return null
    return "0" + normalized.substring(4)
  }

  private val NIN_11_REGEX = Regex("^\\d{11}$")
  private val NIN_LAST4_REGEX = Regex("^\\d{4}$")

  fun normalizeAndValidateNin(rawNin: String?): String? {
    if (rawNin.isNullOrBlank()) return null
    val trimmed = rawNin.trim()
    return if (NIN_11_REGEX.matches(trimmed)) trimmed else null
  }

  fun maskNinLast4(ninLast4: String?): String {
    val clean = ninLast4?.trim().orEmpty()
    return if (NIN_LAST4_REGEX.matches(clean)) "•••••••$clean" else "Not Verified"
  }

  fun isAuthorizedAdminPhone(raw: String?): Boolean {
    val normalized = normalizeNigerianAdminPhone(raw) ?: return false
    return java.security.MessageDigest.isEqual(
      normalized.toByteArray(Charsets.UTF_8),
      OWNER_ADMIN_PHONE_E164.toByteArray(Charsets.UTF_8),
    )
  }

  fun isOwnerAdminIdentity(
    uid: String,
    email: String? = null,
    emailVerified: Boolean = true,
  ): Boolean =
    uid.trim() == SINGLE_ADMIN_UID &&
      emailVerified &&
      !email.isNullOrBlank() &&
      email.trim().equals(OWNER_ADMIN_EMAIL, ignoreCase = true)

  fun isPinnedAdminCustomTokenIdentity(
    uid: String,
    email: String? = null,
    emailVerified: Boolean = true,
  ): Boolean =
    uid.trim() == SINGLE_ADMIN_UID &&
      (email.isNullOrBlank() ||
        (emailVerified && email.trim().equals(OWNER_ADMIN_EMAIL, ignoreCase = true)))

  fun hasVerifiedAdminClaims(
    claims: Map<String, Any?>,
    signInProvider: String?,
  ): Boolean =
    claims[ADMIN_CLAIM_KEY] == true &&
      claims["role"] == REQUIRED_ADMIN_ROLE &&
      signInProvider == ADMIN_SIGN_IN_PROVIDER

  const val OFFICIAL_PRIMARY_PHONE = "08156879310"
  const val OFFICIAL_ALT_PHONE = "09167689248"
  const val OFFICIAL_WHATSAPP_WA_ME = "https://wa.me/2348156879310"
  const val OFFICIAL_EMAIL = "jycomputers2019@gmail.com"
  const val OFFICIAL_WEBSITE = "www.jy-computers.com"
  const val OFFICIAL_HEAD_OFFICE_LABEL = "HEAD OFFICE – FCT ABUJA"
  const val OFFICIAL_HEAD_OFFICE_ADDRESS =
    "Shop 4, Maiangwa Street, Dagbana, Jikwoyi Phase 3 Extension, FCT Abuja."
  const val OFFICIAL_BRANCH_OFFICE_LABEL = "BRANCH OFFICE – NASARAWA STATE"
  const val OFFICIAL_BRANCH_OFFICE_ADDRESS =
    "Shop 1, Down Floor, By Transformer, Old Dagbadna, Karu, Nasarawa State."
  const val OFFICIAL_ADDRESS = OFFICIAL_HEAD_OFFICE_ADDRESS
  const val OFFICIAL_SLOGAN = "Your Trusted Partner for ICT Excellence."

  const val OFFICIAL_OPAY_ACCOUNT_NAME = "Jy-computers"
  const val OFFICIAL_OPAY_ACCOUNT_NUMBER = "6118366524"
  const val OFFICIAL_OPAY_BANK = "OPay"
  const val OFFICIAL_OPAY_INSTRUCTIONS =
    "Transfer the exact payable amount to Bank: OPay | Account Name: Jy-computers | Account Number: 6118366524. After transfer, enter your transaction reference and upload payment evidence for administrator verification."

  const val LOCATION_ABUJA = "Head Office – FCT Abuja"
  const val LOCATION_NASARAWA = "Branch Office – Nasarawa State"
  const val MODE_PHYSICAL = "Physical Training (On-Site)"
  const val MODE_HOME = "Home Training (Private)"

  val TRAINING_LOCATIONS = listOf(LOCATION_ABUJA, LOCATION_NASARAWA)
  val TRAINING_MODES = listOf(MODE_PHYSICAL, MODE_HOME)
  val TRAINING_STATUS_OPTIONS = listOf("upcoming", "ongoing", "completed", "suspended", "withdrawn")
  val TRAINING_LEVELS = listOf("Beginner", "Intermediate", "Advanced")
  val HIGHEST_QUALIFICATIONS =
    listOf("Primary School", "Secondary / SSCE", "OND / NCE", "HND / B.Sc.", "Postgraduate", "Other")
  val ACADEMIC_STATUSES =
    listOf("Active Student", "Graduated", "Awaiting Admission", "NYSC / Service", "Working Professional")
  val NEXT_OF_KIN_RELATIONSHIPS =
    listOf("Parent", "Guardian", "Sibling", "Spouse", "Relative", "Friend", "Sponsor")

  val DEFAULT_TRAINING_SESSIONS =
    listOf(
      TrainingSessionSeed(
        id = "abuja_morning",
        label = "MORNING SESSION (9:00 AM – 11:00 AM)",
        startTime = "9:00 AM",
        endTime = "11:00 AM",
        location = LOCATION_ABUJA,
        maxCapacity = 15,
        daysOfWeek = listOf("Mon", "Tue", "Wed", "Thu", "Fri"),
        scheduleSummary = "Mon - Fri • 9:00 AM – 11:00 AM",
      ),
      TrainingSessionSeed(
        id = "abuja_afternoon",
        label = "AFTERNOON SESSION (11:00 AM – 1:00 PM)",
        startTime = "11:00 AM",
        endTime = "1:00 PM",
        location = LOCATION_ABUJA,
        maxCapacity = 15,
        daysOfWeek = listOf("Mon", "Tue", "Wed", "Thu", "Fri"),
        scheduleSummary = "Mon - Fri • 11:00 AM – 1:00 PM",
      ),
      TrainingSessionSeed(
        id = "abuja_evening",
        label = "EVENING SESSION (1:00 PM – 3:00 PM)",
        startTime = "1:00 PM",
        endTime = "3:00 PM",
        location = LOCATION_ABUJA,
        maxCapacity = 15,
        daysOfWeek = listOf("Mon", "Tue", "Wed", "Thu", "Fri"),
        scheduleSummary = "Mon - Fri • 1:00 PM – 3:00 PM",
      ),
      TrainingSessionSeed(
        id = "nasarawa_morning",
        label = "MORNING SESSION (9:00 AM – 11:00 AM)",
        startTime = "9:00 AM",
        endTime = "11:00 AM",
        location = LOCATION_NASARAWA,
        maxCapacity = 15,
        daysOfWeek = listOf("Mon", "Tue", "Wed", "Thu", "Fri"),
        scheduleSummary = "Mon - Fri • 9:00 AM – 11:00 AM",
      ),
      TrainingSessionSeed(
        id = "nasarawa_afternoon",
        label = "AFTERNOON SESSION (11:00 AM – 1:00 PM)",
        startTime = "11:00 AM",
        endTime = "1:00 PM",
        location = LOCATION_NASARAWA,
        maxCapacity = 15,
        daysOfWeek = listOf("Mon", "Tue", "Wed", "Thu", "Fri"),
        scheduleSummary = "Mon - Fri • 11:00 AM – 1:00 PM",
      ),
      TrainingSessionSeed(
        id = "nasarawa_evening",
        label = "EVENING SESSION (1:00 PM – 3:00 PM)",
        startTime = "1:00 PM",
        endTime = "3:00 PM",
        location = LOCATION_NASARAWA,
        maxCapacity = 15,
        daysOfWeek = listOf("Mon", "Tue", "Wed", "Thu", "Fri"),
        scheduleSummary = "Mon - Fri • 1:00 PM – 3:00 PM",
      ),
    )

  val SERVICE_CATEGORIES =
    listOf(
      "Training Courses",
      "Repairs & Maintenance",
      "Web & IT Solutions",
      "Cyber Café & Online Services",
      "Design & Printing",
    )

  val NIGERIAN_BANKS =
    listOf(
      "OPay",
      "Access Bank",
      "First Bank of Nigeria",
      "Guaranty Trust Bank (GTBank)",
      "United Bank for Africa (UBA)",
      "Zenith Bank",
      "Moniepoint MFB",
      "PalmPay",
      "Kuda Bank",
      "Fidelity Bank",
      "Stanbic IBTC Bank",
      "Sterling Bank",
      "Union Bank",
      "Wema Bank",
      "FCMB",
      "Polaris Bank",
      "Other Nigerian Bank",
    )

  val DEFAULT_SERVICES =
    listOf(
      ServiceSeed(
        id = "srv_basic_computer_training",
        title = "Basic Computer Training",
        category = "Training Courses",
        description = "Essential digital literacy, Windows, Microsoft Office suite, and internet skills.",
        defaultFeeNaira = 25_000L,
        isTrainingCourse = true,
        linkedProgrammeId = "basic_computer_course",
      ),
      ServiceSeed(
        id = "srv_certificate_course_training",
        title = "Certificate Course Training",
        category = "Training Courses",
        description = "Office automation, spreadsheets, presentation design, and productivity workflows.",
        defaultFeeNaira = 47_000L,
        isTrainingCourse = true,
        linkedProgrammeId = "certificate_course",
      ),
      ServiceSeed(
        id = "srv_diploma_1_training",
        title = "Diploma 1 Course Training",
        category = "Training Courses",
        description = "Intermediate computing covering databases, desktop publishing, and IT operations.",
        defaultFeeNaira = 50_000L,
        isTrainingCourse = true,
        linkedProgrammeId = "diploma_1",
      ),
      ServiceSeed(
        id = "srv_diploma_2_training",
        title = "Diploma 2 Course Training",
        category = "Training Courses",
        description = "Advanced diploma in enterprise software systems, networking, and web design.",
        defaultFeeNaira = 80_000L,
        isTrainingCourse = true,
        linkedProgrammeId = "diploma_2",
      ),
      ServiceSeed(
        id = "srv_computer_repairs_training",
        title = "Computer Repairs Training",
        category = "Training Courses",
        description = "Hands-on laptop and desktop hardware diagnostics, BIOS, and motherboard repairs.",
        defaultFeeNaira = 200_000L,
        isTrainingCourse = true,
        linkedProgrammeId = "computer_repairs",
      ),
      ServiceSeed(
        id = "srv_computer_repairs_maintenance",
        title = "Computer Repairs and Maintenance",
        category = "Repairs & Maintenance",
        description = "Laptop/desktop hardware diagnostics, screen/keyboard replacement, OS reinstall, and servicing.",
        defaultFeeNaira = 15_000L,
      ),
      ServiceSeed(
        id = "srv_website_development",
        title = "Website Development",
        category = "Web & IT Solutions",
        description = "Custom responsive business, school, e-commerce, and institutional websites.",
        defaultFeeNaira = 150_000L,
      ),
      ServiceSeed(
        id = "srv_website_management",
        title = "Website Management",
        category = "Web & IT Solutions",
        description = "Ongoing website hosting care, backups, SSL security, content updates, and uptime monitoring.",
        defaultFeeNaira = 30_000L,
      ),
      ServiceSeed(
        id = "srv_it_support_consultancy",
        title = "IT Support and Consultancy",
        category = "Web & IT Solutions",
        description = "Enterprise ICT advisory, software deployment, office workstation setup, and tech support.",
        defaultFeeNaira = 25_000L,
      ),
      ServiceSeed(
        id = "srv_computer_networking",
        title = "Computer Networking",
        category = "Repairs & Maintenance",
        description = "LAN/Wi-Fi structured cabling, router/switch setup, CCTV networking, and office intranet.",
        defaultFeeNaira = 45_000L,
      ),
      ServiceSeed(
        id = "srv_cyber_cafe_services",
        title = "Cyber Café Services",
        category = "Cyber Café & Online Services",
        description = "High-speed browsing, scanning, lamination, passport photography, and email assistance.",
        defaultFeeNaira = 2_000L,
        allowPartialPayment = false,
      ),
      ServiceSeed(
        id = "srv_nysc_registration_assistance",
        title = "NYSC Registration Assistance",
        category = "Cyber Café & Online Services",
        description = "Complete NYSC mobilization portal registration, biometric capture, and remita processing.",
        defaultFeeNaira = 5_000L,
        allowPartialPayment = false,
      ),
      ServiceSeed(
        id = "srv_green_card_callup_printing",
        title = "Green Card and Call-up Letter Printing",
        category = "Cyber Café & Online Services",
        description = "Official NYSC Green Card and Call-up Letter retrieval, colour printing, and lamination.",
        defaultFeeNaira = 2_500L,
        allowPartialPayment = false,
      ),
      ServiceSeed(
        id = "srv_nerd_academic_upload",
        title = "NERD Academic Document Upload",
        category = "Cyber Café & Online Services",
        description = "Accurate scanning, formatting, and verified portal upload for NERD academic documents.",
        defaultFeeNaira = 4_000L,
        allowPartialPayment = false,
      ),
      ServiceSeed(
        id = "srv_cac_registration_assistance",
        title = "CAC Registration Assistance",
        category = "Cyber Café & Online Services",
        description = "Business name reservation, CAC pre-incorporation filing, and certificate retrieval support.",
        defaultFeeNaira = 35_000L,
      ),
      ServiceSeed(
        id = "srv_bulk_printing",
        title = "Bulk Printing",
        category = "Design & Printing",
        description = "High-volume black & white or full-colour printing, binding, and institutional handouts.",
        defaultFeeNaira = 10_000L,
      ),
      ServiceSeed(
        id = "srv_document_processing",
        title = "Document Processing",
        category = "Design & Printing",
        description = "Professional typesetting, CV/project formatting, PDF editing, and official letters.",
        defaultFeeNaira = 3_000L,
        allowPartialPayment = false,
      ),
      ServiceSeed(
        id = "srv_online_registration_services",
        title = "Online Registration Services",
        category = "Cyber Café & Online Services",
        description = "JAMB, WAEC, NECO, NIN, visa forms, scholarship portals, and official online applications.",
        defaultFeeNaira = 5_000L,
        allowPartialPayment = false,
      ),
      ServiceSeed(
        id = "srv_graphics_design",
        title = "Graphics Design",
        category = "Design & Printing",
        description = "Logos, flyers, banners, ID cards, business branding, and social media graphics.",
        defaultFeeNaira = 15_000L,
      ),
    )

  val DEFAULT_PROGRAMMES =
    listOf(
      ProgrammeSeed(
        id = "basic_computer_course",
        title = "Basic Computer Course",
        description =
          "Essential digital literacy: operating systems, Microsoft Office suite, internet productivity, and safe computing.",
        duration = "1 Month",
        feeNaira = 25_000L,
        category = "Foundation",
        level = "Beginner",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("Windows OS & File Management", "Typing & Keyboard Mastery", "MS Word Essentials", "Intro to Excel & Internet Safety"),
        practicalAssignmentsCount = 4,
        certificateEligible = true,
        registrationFeeNaira = 2_000L,
        requiresFullUpfront = true,
      ),
      ProgrammeSeed(
        id = "computer_appreciation",
        title = "Computer Appreciation",
        description =
          "Hands-on introduction to computer hardware, Windows desktop navigation, file storage, and basic typing fluency.",
        duration = "3 Weeks",
        feeNaira = 20_000L,
        category = "Foundation",
        level = "Beginner",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("Computer Components & Peripherals", "Windows Operating Environment", "Folder Organization & USB Storage", "Safe Internet Browsing"),
        practicalAssignmentsCount = 3,
        certificateEligible = true,
        registrationFeeNaira = 2_000L,
        requiresFullUpfront = true,
      ),
      ProgrammeSeed(
        id = "computer_fundamentals",
        title = "Computer Fundamentals",
        description =
          "Core computing concepts covering operating systems, productivity applications, digital communication, and cybersecurity hygiene.",
        duration = "1 Month",
        feeNaira = 25_000L,
        category = "Foundation",
        level = "Beginner",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("System Architecture Basics", "Desktop Productivity Tools", "Printing & Scanning Operations", "Data Backup & Virus Protection"),
        practicalAssignmentsCount = 4,
        certificateEligible = true,
        registrationFeeNaira = 2_000L,
        requiresFullUpfront = true,
      ),
      ProgrammeSeed(
        id = "certificate_course",
        title = "Certificate Course",
        description =
          "Comprehensive office automation, spreadsheets, presentation design, email collaboration, and cloud document workflows.",
        duration = "2 Months",
        feeNaira = 47_000L,
        category = "Foundation",
        level = "Beginner",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("MS Word Document Automation", "MS Excel Formulas & Tables", "MS PowerPoint Presentations", "Internet & Cloud Collaboration"),
        practicalAssignmentsCount = 6,
        certificateEligible = true,
        registrationFeeNaira = 2_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "microsoft_word",
        title = "Microsoft Word",
        description =
          "Professional word processing: formatting, styles, tables, mail merge, official letters, and project typesetting.",
        duration = "1 Month",
        feeNaira = 20_000L,
        category = "Office Productivity",
        level = "Beginner",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("Document Layout & Page Setup", "Tables, Headers & Citations", "Mail Merge & Templates", "Official Report Formatting"),
        practicalAssignmentsCount = 4,
        certificateEligible = true,
        registrationFeeNaira = 2_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "microsoft_excel",
        title = "Microsoft Excel",
        description =
          "Spreadsheet mastery covering formulas, financial functions, VLOOKUP/XLOOKUP, PivotTables, charts, and business reporting.",
        duration = "1 Month",
        feeNaira = 25_000L,
        category = "Office Productivity",
        level = "Intermediate",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("Workbooks & Cell Referencing", "Logical, Lookup & Financial Formulas", "Data Validation & Conditional Formatting", "PivotTables & Executive Charts"),
        practicalAssignmentsCount = 6,
        certificateEligible = true,
        registrationFeeNaira = 2_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "microsoft_powerpoint",
        title = "Microsoft PowerPoint",
        description =
          "Visual storytelling and executive presentation design using slide masters, animations, charts, and multimedia.",
        duration = "3 Weeks",
        feeNaira = 20_000L,
        category = "Office Productivity",
        level = "Beginner",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("Slide Masters & Visual Hierarchy", "SmartArt & Data Visuals", "Transitions & Presenter View", "Executive Pitch Deck Project"),
        practicalAssignmentsCount = 4,
        certificateEligible = true,
        registrationFeeNaira = 2_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "microsoft_access",
        title = "Microsoft Access",
        description =
          "Relational database creation, tables, relationships, SQL queries, forms, and printable management reports.",
        duration = "1 Month",
        feeNaira = 25_000L,
        category = "Data & Databases",
        level = "Intermediate",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("Relational Tables & Primary Keys", "Forms & Data Entry Validation", "Parameterized Queries", "Automated Report Generation"),
        practicalAssignmentsCount = 5,
        certificateEligible = true,
        registrationFeeNaira = 2_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "microsoft_publisher",
        title = "Microsoft Publisher",
        description =
          "Desktop page layout for brochures, flyers, certificates, business cards, and print-ready institutional publications.",
        duration = "3 Weeks",
        feeNaira = 20_000L,
        category = "Design & Publishing",
        level = "Beginner",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("Print Margins & Color Modes", "Brochure & Flyer Layouts", "Certificate & ID Card Templates", "Pre-Press Export & Printing"),
        practicalAssignmentsCount = 4,
        certificateEligible = true,
        registrationFeeNaira = 2_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "internet_email_operations",
        title = "Internet & Email Operations",
        description =
          "Practical web navigation, official email etiquette, cloud drives, online forms, and digital security best practices.",
        duration = "2 Weeks",
        feeNaira = 15_000L,
        category = "Foundation",
        level = "Beginner",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("Search Techniques & Online Portals", "Professional Email & Attachments", "Google Drive & Cloud Sync", "Phishing & Password Hygiene"),
        practicalAssignmentsCount = 3,
        certificateEligible = true,
        registrationFeeNaira = 1_500L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "graphics_design",
        title = "Graphics Design",
        description =
          "Visual branding, logos, social media creatives, flyers, banners, and colour theory using CorelDRAW and Photoshop.",
        duration = "2 Months",
        feeNaira = 60_000L,
        category = "Design & Publishing",
        level = "Intermediate",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("Typography & Brand Identity", "Vector Illustration in CorelDRAW", "Photo Retouching in Photoshop", "Print & Social Export Workflows"),
        practicalAssignmentsCount = 8,
        certificateEligible = true,
        registrationFeeNaira = 3_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "desktop_publishing",
        title = "Desktop Publishing",
        description =
          "Multi-page document layout, CorelDRAW, MS Publisher, book typesetting, and commercial print preparation.",
        duration = "2 Months",
        feeNaira = 45_000L,
        category = "Design & Publishing",
        level = "Beginner",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("Typography & Grid Systems", "Book & Magazine Pagination", "Official Forms & Certificates", "Color Separation & Print Proofing"),
        practicalAssignmentsCount = 6,
        certificateEligible = true,
        registrationFeeNaira = 2_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "data_processing",
        title = "Data Processing",
        description =
          "Structured data entry, cleaning, spreadsheet analytics, visualization dashboards, and accurate institutional reporting.",
        duration = "2 Months",
        feeNaira = 50_000L,
        category = "Data & Databases",
        level = "Intermediate",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("Data Capture & Quality Control", "Advanced Excel Cleaning & Functions", "Statistical Summaries & Charts", "Automated Reporting Workflows"),
        practicalAssignmentsCount = 6,
        certificateEligible = true,
        registrationFeeNaira = 2_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "database_management",
        title = "Database Management",
        description =
          "Database schema normalization, SQL querying, MS Access & MySQL administration, backups, and integrity controls.",
        duration = "3 Months",
        feeNaira = 75_000L,
        category = "Data & Databases",
        level = "Intermediate",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("Entity-Relationship Modeling", "SQL Queries & Joins", "Indexing & Performance Basics", "Backup, Recovery & Access Control"),
        practicalAssignmentsCount = 7,
        certificateEligible = true,
        registrationFeeNaira = 3_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "diploma_1",
        title = "Diploma 1",
        description =
          "Intermediate computing covering database management, desktop publishing, graphics basics, and IT operations.",
        duration = "3 Months",
        feeNaira = 50_000L,
        category = "Diploma",
        level = "Intermediate",
        scheduleText = "Mon, Wed & Fri • Morning/Afternoon/Evening",
        outlineTopics = listOf("Office Automation Suite", "Desktop Publishing & Graphics", "Database Management Basics", "Capstone Office Project"),
        practicalAssignmentsCount = 8,
        certificateEligible = true,
        registrationFeeNaira = 2_500L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "diploma_2",
        title = "Diploma 2",
        description =
          "Advanced diploma in enterprise software systems, networking fundamentals, web design, and project management.",
        duration = "6 Months",
        feeNaira = 80_000L,
        category = "Diploma",
        level = "Advanced",
        scheduleText = "Mon - Thu • Morning/Afternoon/Evening",
        outlineTopics = listOf("Enterprise Data & Systems", "Web Design & Publishing", "Networking Essentials", "Systems Administration Project"),
        practicalAssignmentsCount = 10,
        certificateEligible = true,
        registrationFeeNaira = 3_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "web_design_development",
        title = "Web Design & Development",
        description =
          "Responsive HTML5, CSS3, Tailwind, JavaScript, UI/UX principles, domain hosting, and live business website deployment.",
        duration = "4 Months",
        feeNaira = 180_000L,
        category = "Software",
        level = "All Levels",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("HTML5 & Semantic Structure", "Modern CSS3 & Responsive Grids", "JavaScript DOM & APIs", "Hosting, SEO & Live Deployment"),
        practicalAssignmentsCount = 8,
        certificateEligible = true,
        registrationFeeNaira = 5_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "computer_hardware_maintenance",
        title = "Computer Hardware Maintenance",
        description =
          "PC assembly, laptop disassembly, RAM/SSD upgrades, power supply diagnostics, thermal servicing, and BIOS setup.",
        duration = "3 Months",
        feeNaira = 120_000L,
        category = "Hardware",
        level = "Intermediate",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("Motherboard & PSU Architecture", "Safe Laptop Disassembly & Servicing", "Storage, Memory & Cooling Upgrades", "POST & BIOS Diagnostics"),
        practicalAssignmentsCount = 8,
        certificateEligible = true,
        registrationFeeNaira = 3_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "software_installation_troubleshooting",
        title = "Software Installation & Troubleshooting",
        description =
          "Operating system deployment, partitioning, device drivers, dual-booting, malware removal, and system recovery tools.",
        duration = "2 Months",
        feeNaira = 80_000L,
        category = "Hardware",
        level = "Intermediate",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("Bootable Media & UEFI Partitioning", "Windows/Linux Clean Installs", "Driver & Office Suite Deployment", "Startup Repair & Data Recovery"),
        practicalAssignmentsCount = 6,
        certificateEligible = true,
        registrationFeeNaira = 2_500L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "networking_fundamentals",
        title = "Networking Fundamentals",
        description =
          "TCP/IP addressing, RJ45 cabling, router and switch configuration, Wi-Fi security, and small-office LAN troubleshooting.",
        duration = "3 Months",
        feeNaira = 150_000L,
        category = "Hardware",
        level = "Intermediate",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("OSI Model & IPv4 Subnetting", "Ethernet Crimping & Patch Panels", "Router, Switch & DHCP Setup", "Network Diagnostics & Security"),
        practicalAssignmentsCount = 8,
        certificateEligible = true,
        registrationFeeNaira = 5_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "computer_repairs",
        title = "Computer Repairs",
        description =
          "Hands-on PC and laptop hardware diagnostics, component replacement, BIOS configuration, and preventive maintenance.",
        duration = "6 Months",
        feeNaira = 200_000L,
        category = "Hardware",
        level = "Intermediate",
        scheduleText = "Tue, Thu & Fri • Morning/Afternoon/Evening",
        outlineTopics = listOf("Electronics & Multimeter Testing", "Laptop Display & Hinges Repair", "Motherboard Power Diagnostics", "Workshop Bench Practicum"),
        practicalAssignmentsCount = 10,
        certificateEligible = true,
        registrationFeeNaira = 5_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "advanced_computer_repairs",
        title = "Advanced Computer Repairs",
        description =
          "Master motherboard micro-soldering, schematic reading, power rail repair, BGA rework, and commercial workshop management.",
        duration = "1 Year",
        feeNaira = 350_000L,
        category = "Hardware",
        level = "Advanced",
        scheduleText = "Mon - Fri • 1:00 PM - 3:00 PM",
        outlineTopics = listOf("Schematic & Boardview Analysis", "Micro-Soldering & SMD Rework", "VCORE & Charging IC Diagnostics", "Commercial Lab Operations"),
        practicalAssignmentsCount = 14,
        certificateEligible = true,
        registrationFeeNaira = 10_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "computer_troubleshooting",
        title = "Computer Troubleshooting",
        description =
          "Systematic OS recovery, malware remediation, driver diagnostics, network fault isolation, and data recovery.",
        duration = "6 Months",
        feeNaira = 250_000L,
        category = "Hardware",
        level = "Intermediate",
        scheduleText = "Wed & Fri • 9:00 AM - 12:30 PM",
        outlineTopics = listOf("Kernel & BSOD Root-Cause Analysis", "Disk Imaging & Data Recovery", "Enterprise Endpoint Hardening", "Field Support Case Studies"),
        practicalAssignmentsCount = 10,
        certificateEligible = true,
        registrationFeeNaira = 5_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "coding_programme",
        title = "Coding Programme",
        description =
          "Full-stack software engineering with Python, JavaScript, Git, REST APIs, relational/NoSQL databases, and deployment.",
        duration = "6 Months",
        feeNaira = 450_000L,
        category = "Software",
        level = "All Levels",
        scheduleText = "Mon, Wed & Fri • 10:00 AM - 1:00 PM",
        outlineTopics = listOf("Python & Algorithmic Thinking", "JavaScript & Frontend Engineering", "REST APIs & Database Systems", "Git Collaboration & Cloud Deploy"),
        practicalAssignmentsCount = 12,
        certificateEligible = true,
        registrationFeeNaira = 10_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "android_app_development",
        title = "Android App Development",
        description =
          "Native Kotlin & Jetpack Compose engineering, Material 3 UI, Firebase backend integration, and Google Play release.",
        duration = "6 Months",
        feeNaira = 450_000L,
        category = "Software",
        level = "All Levels",
        scheduleText = "Tue, Thu & Sat • 10:00 AM - 1:00 PM",
        outlineTopics = listOf("Kotlin & StateFlow Architecture", "Jetpack Compose Material 3 UI", "Firebase Auth & Firestore Sync", "Signed APK/AAB & Play Release"),
        practicalAssignmentsCount = 12,
        certificateEligible = true,
        registrationFeeNaira = 10_000L,
        requiresFullUpfront = false,
      ),
      ProgrammeSeed(
        id = "advanced_ict_training",
        title = "Advanced ICT Training",
        description =
          "Comprehensive multi-track mastery blending enterprise IT administration, cloud collaboration, analytics, and cybersecurity.",
        duration = "6 Months",
        feeNaira = 250_000L,
        category = "Software",
        level = "Advanced",
        scheduleText = "Morning, Afternoon & Evening Sessions",
        outlineTopics = listOf("Enterprise Productivity & Automation", "Systems & Network Administration", "Data Analytics & Reporting", "ICT Governance & Capstone"),
        practicalAssignmentsCount = 12,
        certificateEligible = true,
        registrationFeeNaira = 5_000L,
        requiresFullUpfront = false,
      ),
    )

  val NIGERIAN_STATES =
    listOf(
      "Abia", "Adamawa", "Akwa Ibom", "Anambra", "Bauchi", "Bayelsa", "Benue", "Borno",
      "Cross River", "Delta", "Ebonyi", "Edo", "Ekiti", "Enugu", "FCT Abuja", "Gombe",
      "Imo", "Jigawa", "Kaduna", "Kano", "Katsina", "Kebbi", "Kogi", "Kwara", "Lagos",
      "Nasarawa", "Niger", "Ogun", "Ondo", "Osun", "Oyo", "Plateau", "Rivers", "Sokoto",
      "Taraba", "Yobe", "Zamfara", "International",
    )

  fun todayIsoDate(nowMillis: Long = System.currentTimeMillis()): String {
    val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
    return fmt.format(java.util.Date(nowMillis))
  }

  fun parseIsoDateMillis(isoDate: String?): Long? {
    val clean = isoDate?.trim().orEmpty()
    if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(clean)) return null
    val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
      isLenient = false
    }
    return runCatching { fmt.parse(clean)?.time }.getOrNull()
  }

  fun computeExpectedEndDate(startDateIso: String, durationLabel: String): String {
    val startMs = parseIsoDateMillis(startDateIso) ?: return ""
    val cal = java.util.Calendar.getInstance(java.util.Locale.US).apply { timeInMillis = startMs }
    val normalized = durationLabel.trim().lowercase(java.util.Locale.US)
    val qty = Regex("(\\d+)").find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
    when {
      normalized.contains("year") -> cal.add(java.util.Calendar.YEAR, qty.coerceIn(1, 5))
      normalized.contains("month") -> cal.add(java.util.Calendar.MONTH, qty.coerceIn(1, 36))
      normalized.contains("week") -> cal.add(java.util.Calendar.DAY_OF_YEAR, qty.coerceIn(1, 104) * 7)
      normalized.contains("day") -> cal.add(java.util.Calendar.DAY_OF_YEAR, qty.coerceIn(1, 365))
      else -> cal.add(java.util.Calendar.MONTH, 1)
    }
    val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
    return fmt.format(cal.time)
  }

  fun validateTrainingDates(startDateIso: String, expectedEndDateIso: String): String? {
    val startMs = parseIsoDateMillis(startDateIso)
      ?: return "Select a valid training start date (YYYY-MM-DD)."
    val endMs = parseIsoDateMillis(expectedEndDateIso)
      ?: return "Select a valid expected end date (YYYY-MM-DD)."
    if (endMs < startMs) {
      return "Expected end date cannot be earlier than the training start date."
    }
    return null
  }

  fun computeBalanceDueDate(startDateIso: String?): String {
    val baseMs = parseIsoDateMillis(startDateIso) ?: System.currentTimeMillis()
    val cal = java.util.Calendar.getInstance(java.util.Locale.US).apply {
      timeInMillis = baseMs
      add(java.util.Calendar.MONTH, 1)
    }
    return java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(cal.time)
  }

  fun isComputerBasicsProgramme(
    programmeId: String,
    programmeTitle: String = "",
    requiresFullUpfrontFlag: Boolean = false,
  ): Boolean {
    if (requiresFullUpfrontFlag) return true
    val pid = programmeId.trim().lowercase(java.util.Locale.US)
    val title = programmeTitle.trim().lowercase(java.util.Locale.US)
    return pid in setOf("basic_computer_course", "computer_appreciation", "computer_fundamentals") ||
      title.contains("basic computer") ||
      title.contains("computer appreciation") ||
      title.contains("computer fundamentals")
  }

  fun computeMinimumPaymentNaira(
    totalFeeNaira: Long,
    alreadyPaidNaira: Long,
    requiresFullUpfront: Boolean,
  ): Long {
    val outstanding = (totalFeeNaira - alreadyPaidNaira).coerceAtLeast(0L)
    if (outstanding == 0L || totalFeeNaira <= 0L) return 0L
    if (requiresFullUpfront) return outstanding
    if (alreadyPaidNaira > 0L) return 1L.coerceAtMost(outstanding)
    val seventyPercent = ((totalFeeNaira * 70L) + 99L) / 100L
    return seventyPercent.coerceAtMost(outstanding)
  }

  fun derivePaymentDisplayStatus(
    totalFeeNaira: Long,
    amountPaidNaira: Long,
    hasPendingVerification: Boolean = false,
    hasRejectedOnly: Boolean = false,
  ): String =
    when {
      totalFeeNaira > 0L && amountPaidNaira >= totalFeeNaira -> "Fully Paid"
      hasPendingVerification -> "Pending Verification"
      amountPaidNaira > 0L -> "Partially Paid"
      hasRejectedOnly -> "Rejected"
      else -> "Unpaid"
    }

  fun hasSessionCapacity(maxCapacity: Int, activeEnrolledCount: Int): Boolean {
    if (maxCapacity <= 0) return false
    return activeEnrolledCount < maxCapacity
  }

  fun formatTrainingStatusLabel(rawStatus: String?): String =
    when (rawStatus?.trim()?.lowercase(java.util.Locale.US)) {
      "upcoming" -> "Upcoming"
      "ongoing" -> "Ongoing"
      "completed" -> "Completed"
      "suspended" -> "Suspended"
      "withdrawn" -> "Withdrawn"
      else -> "Upcoming"
    }

  fun normalizePaymentReferenceKey(reference: String): String =
    reference.trim().uppercase().replace(Regex("[^A-Z0-9_\\-]"), "_")

  fun calculateGrade(totalScore: Long): String =
    when {
      totalScore >= 75 -> "A"
      totalScore >= 65 -> "B"
      totalScore >= 55 -> "C"
      totalScore >= 45 -> "D"
      totalScore >= 40 -> "E"
      else -> "F"
    }

  fun formatNaira(amount: Long): String {
    return "₦%,d".format(amount)
  }
}

data class ServiceSeed(
  val id: String,
  val title: String,
  val category: String,
  val description: String,
  val defaultFeeNaira: Long,
  val paymentEnabled: Boolean = true,
  val allowPartialPayment: Boolean = true,
  val isTrainingCourse: Boolean = false,
  val linkedProgrammeId: String = "",
)

data class ProgrammeSeed(
  val id: String,
  val title: String,
  val description: String,
  val duration: String,
  val feeNaira: Long,
  val category: String,
  val level: String = "All Levels",
  val scheduleText: String,
  val outlineTopics: List<String> = emptyList(),
  val practicalAssignmentsCount: Int = 5,
  val certificateEligible: Boolean = true,
  val registrationFeeNaira: Long = 2_000L,
  val requiresFullUpfront: Boolean = false,
)

data class TrainingSessionSeed(
  val id: String,
  val label: String,
  val startTime: String,
  val endTime: String,
  val location: String,
  val maxCapacity: Int,
  val daysOfWeek: List<String>,
  val scheduleSummary: String,
)

/**
 * Local draft persisted via DataStore across the 7-step registration wizard.
 * Security invariant: NEVER stores the raw 11-digit NIN or sensitive credentials.
 */
data class StudentRegistrationDraft(
  val currentStep: Int = 1,
  val fullName: String = "",
  val gender: String = "Male",
  val dateOfBirth: String = "",
  val phone: String = "",
  val whatsappNumber: String = "",
  val email: String = "",
  val nationality: String = "Nigerian",
  val residentialAddress: String = "",
  val stateOfOrigin: String = "FCT Abuja",
  val localGovernmentArea: String = "",
  val highestQualification: String = "",
  val institutionName: String = "",
  val academicStatus: String = "",
  val areaOfSpecialization: String = "",
  val computerKnowledgeLevel: String = "Beginner",
  val previousTraining: String = "",
  val existingSkills: String = "",
  val nextOfKin: String = "",
  val nextOfKinRelationship: String = "Parent",
  val nextOfKinPhone: String = "",
  val nextOfKinAltPhone: String = "",
  val guardianName: String = "",
  val guardianPhone: String = "",
  val programmeId: String = "",
  val trainingLevel: String = "Beginner",
  val startDate: String = "",
  val expectedEndDate: String = "",
  val trainingSessionId: String = "",
  val trainingLocation: String = JyCatalogDefaults.LOCATION_ABUJA,
  val trainingMode: String = JyCatalogDefaults.MODE_PHYSICAL,
  val declarationAccepted: Boolean = false,
)

data class StudentRegistrationSubmission(
  val fullName: String,
  val gender: String,
  val dateOfBirth: String,
  val phone: String,
  val whatsappNumber: String = "",
  val email: String,
  val nationality: String = "Nigerian",
  val nin: String,
  val residentialAddress: String,
  val stateOfOrigin: String,
  val localGovernmentArea: String,
  val highestQualification: String = "",
  val institutionName: String = "",
  val academicStatus: String = "",
  val areaOfSpecialization: String = "",
  val computerKnowledgeLevel: String = "Beginner",
  val previousTraining: String = "",
  val existingSkills: String = "",
  val nextOfKin: String,
  val nextOfKinRelationship: String = "",
  val nextOfKinPhone: String,
  val nextOfKinAltPhone: String = "",
  val guardianName: String = "",
  val guardianPhone: String = "",
  val passportPhotoBase64: String,
  val programme: Programme,
  val trainingLevel: String,
  val startDate: String = "",
  val expectedEndDate: String = "",
  val trainingSessionId: String = "",
  val trainingSessionLabel: String = "",
  val trainingLocation: String = JyCatalogDefaults.LOCATION_ABUJA,
  val trainingMode: String = JyCatalogDefaults.MODE_PHYSICAL,
  val declarationAccepted: Boolean = true,
)
