package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.Enrollment
import com.example.data.model.InstitutionSettings
import com.example.data.model.InstructorRole
import com.example.data.model.JyCatalogDefaults
import com.example.data.model.LearningMaterial
import com.example.data.model.Programme
import com.example.data.model.TrainingSessionConfig
import com.example.data.model.UserProfile
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.JyBusinessFooter
import com.example.ui.components.OfficialOpayBankCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.JyCrimson
import com.example.ui.theme.JyCrimsonContainer
import com.example.ui.theme.JyEmerald
import com.example.ui.theme.JyEmeraldContainer
import com.example.ui.theme.JyGold
import com.example.ui.theme.JyGoldContainer
import com.example.util.ExportAndPdfUtil
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CourseCatalogueScreen(
  programmes: List<Programme>,
  enrollments: List<Enrollment>,
  materials: List<LearningMaterial>,
  activeRole: String,
  onSaveProgramme: (Programme) -> Unit,
  onToggleProgrammeActive: (Programme) -> Unit,
  onDeleteProgramme: (String) -> Unit,
  onAddLearningMaterial: (Programme, String, String, String) -> Unit,
  onGoToRegister: () -> Unit,
  instructors: List<InstructorRole> = emptyList(),
) {
  var selectedTab by remember { mutableIntStateOf(0) }
  var selectedCategory by remember { mutableStateOf("All") }
  var editingProgramme by remember { mutableStateOf<Programme?>(null) }
  var showAddMaterialDialog by remember { mutableStateOf(false) }

  val isAdmin = activeRole == "admin"
  val canShareMaterial = activeRole == "admin" || activeRole == "instructor"
  val context = LocalContext.current

  val enrollmentCounts =
    remember(enrollments) { enrollments.groupingBy { it.programmeId }.eachCount() }

  val displayProgrammes =
    remember(programmes, selectedCategory, isAdmin) {
      val base =
        programmes.ifEmpty {
          JyCatalogDefaults.DEFAULT_PROGRAMMES.map {
            Programme(
              id = it.id,
              title = it.title,
              description = it.description,
              duration = it.duration,
              feeNaira = it.feeNaira,
              category = it.category,
              level = it.level,
              scheduleText = it.scheduleText,
              outlineTopics = it.outlineTopics,
              practicalAssignmentsCount = it.practicalAssignmentsCount,
              certificateEligible = it.certificateEligible,
              registrationFeeNaira = it.registrationFeeNaira,
              requiresFullUpfront = it.requiresFullUpfront,
              active = true,
            )
          }
        }
      val visible = if (isAdmin) base else base.filter { it.active }
      if (selectedCategory == "All") visible else visible.filter { it.category == selectedCategory }
    }

  val categoryOptions =
    remember(programmes) {
      val defaults =
        listOf(
          "All",
          "Foundation",
          "Office Productivity",
          "Data & Databases",
          "Design & Publishing",
          "Diploma",
          "Hardware",
          "Software",
        )
      val extras = programmes.map { it.category }.filter { it.isNotBlank() && it !in defaults }.distinct()
      defaults + extras
    }

  if (editingProgramme != null) {
    ProgrammeEditorDialog(
      initial = editingProgramme!!,
      instructors = instructors,
      onDismiss = { editingProgramme = null },
      onSave = { updated ->
        onSaveProgramme(updated)
        editingProgramme = null
      },
    )
  }

  if (showAddMaterialDialog && programmes.isNotEmpty()) {
    AddLearningMaterialDialog(
      programmes = programmes,
      onDismiss = { showAddMaterialDialog = false },
      onSubmit = { prog, title, desc, url ->
        onAddLearningMaterial(prog, title, desc, url)
        showAddMaterialDialog = false
      },
    )
  }

  Scaffold(
    floatingActionButton = {
      if (selectedTab == 0 && isAdmin) {
        FloatingActionButton(
          onClick = { editingProgramme = Programme(active = true, level = "All Levels") },
          modifier = Modifier.testTag("add_programme_fab"),
        ) {
          Icon(Icons.Filled.Add, contentDescription = "Add Course")
        }
      } else if (selectedTab == 1 && canShareMaterial) {
        FloatingActionButton(
          onClick = { showAddMaterialDialog = true },
          modifier = Modifier.testTag("add_material_fab"),
        ) {
          Icon(Icons.Filled.Add, contentDescription = "Share Learning Material")
        }
      }
    }
  ) { padding ->
    Column(modifier = Modifier.fillMaxSize().padding(padding)) {
      TabRow(selectedTabIndex = selectedTab) {
        Tab(
          selected = selectedTab == 0,
          onClick = { selectedTab = 0 },
          text = { Text("Courses (${displayProgrammes.size})") },
        )
        Tab(
          selected = selectedTab == 1,
          onClick = { selectedTab = 1 },
          text = { Text("Study Materials (${materials.size})") },
        )
      }

      if (selectedTab == 0) {
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              items(categoryOptions) { cat ->
                FilterChip(
                  selected = selectedCategory == cat,
                  onClick = { selectedCategory = cat },
                  label = { Text(cat) },
                )
              }
            }
          }

          items(displayProgrammes, key = { it.id }) { prog ->
            val enrolledCount = enrollmentCounts[prog.id] ?: 0
            val requiresUpfront =
              JyCatalogDefaults.isComputerBasicsProgramme(prog.id, prog.title, prog.requiresFullUpfront)
            Card(
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(18.dp),
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            ) {
              Column(modifier = Modifier.padding(16.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                  ) {
                    item {
                      StatusPill(
                        text = prog.category,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                      )
                    }
                    item {
                      StatusPill(
                        text = prog.level.ifBlank { "All Levels" },
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                      )
                    }
                    item {
                      StatusPill(
                        text = if (requiresUpfront) "100% UPFRONT" else "70% MIN DEPOSIT",
                        containerColor = if (requiresUpfront) JyGoldContainer else JyEmeraldContainer,
                        contentColor = if (requiresUpfront) JyGold else JyEmerald,
                      )
                    }
                    if (isAdmin) {
                      item {
                        StatusPill(
                          text = if (prog.active) "AVAILABLE" else "DISABLED",
                          containerColor = if (prog.active) JyEmeraldContainer else JyCrimsonContainer,
                          contentColor = if (prog.active) JyEmerald else JyCrimson,
                        )
                      }
                    }
                  }
                  Spacer(modifier = Modifier.width(8.dp))
                  Text(
                    text = JyCatalogDefaults.formatNaira(prog.feeNaira),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(prog.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                  prog.description,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (prog.outlineTopics.isNotEmpty()) {
                  Spacer(modifier = Modifier.height(6.dp))
                  Text(
                    "Syllabus: ${prog.outlineTopics.joinToString(" • ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Icon(Icons.Filled.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(
                    "Duration: ${prog.duration} • Practicals: ${prog.practicalAssignmentsCount} • ${if (prog.certificateEligible) "Certificate Eligible" else "Workshop"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.SemiBold,
                  )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Icon(Icons.Filled.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(
                    "Locations: Abuja & Nasarawa • Modes: Physical / Home • $enrolledCount enrolled",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  OutlinedButton(onClick = onGoToRegister) {
                    Icon(Icons.Filled.School, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isAdmin) "Enrolment" else "Register Course")
                  }
                  if (isAdmin) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                      Switch(
                        checked = prog.active,
                        onCheckedChange = { onToggleProgrammeActive(prog) },
                      )
                      IconButton(onClick = { editingProgramme = prog }) {
                        Icon(Icons.Filled.Edit, contentDescription = "Edit course")
                      }
                      IconButton(onClick = { onDeleteProgramme(prog.id) }) {
                        Icon(
                          Icons.Filled.Delete,
                          contentDescription = "Remove course",
                          tint = MaterialTheme.colorScheme.error,
                        )
                      }
                    }
                  }
                }
              }
            }
          }
        }
      } else {
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          if (materials.isEmpty()) {
            item {
              EmptyStateCard(
                title = "No Study Materials Yet",
                message = "Instructors can tap + to share course notes, slides, and reference links.",
                icon = Icons.Filled.LibraryBooks,
              )
            }
          } else {
            items(materials, key = { it.id }) { mat ->
              Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              ) {
                Column(modifier = Modifier.padding(16.dp)) {
                  StatusPill(
                    text = mat.programmeTitle,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                  )
                  Spacer(modifier = Modifier.height(6.dp))
                  Text(mat.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                  Spacer(modifier = Modifier.height(4.dp))
                  Text(mat.description, style = MaterialTheme.typography.bodyMedium)
                  Spacer(modifier = Modifier.height(6.dp))
                  Text(
                    "Shared by ${mat.authorName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  if (mat.resourceUrl.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(
                      onClick = {
                        val url =
                          if (mat.resourceUrl.startsWith("http")) mat.resourceUrl
                          else "https://${mat.resourceUrl}"
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                      }
                    ) {
                      Icon(Icons.Filled.OpenInNew, contentDescription = null)
                      Spacer(modifier = Modifier.width(6.dp))
                      Text("Open Resource")
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseRegistrationScreen(
  settings: InstitutionSettings,
  activeRole: String,
  allUsers: List<UserProfile>,
  programmes: List<Programme>,
  enrollments: List<Enrollment>,
  trainingSessions: List<TrainingSessionConfig> = emptyList(),
  isBusy: Boolean,
  onEnroll: (Programme) -> Unit = {},
  onEnrollWithSchedule: ((Programme, String, String, String, String, String, String) -> Unit)? = null,
  onAssignStudentToCourse: (UserProfile, Programme) -> Unit,
  onUpdateEnrollmentStatus: (String, String) -> Unit,
  onNotify: (String) -> Unit,
  onGoToPayment: (Enrollment) -> Unit,
) {
  val context = LocalContext.current
  val isAdmin = activeRole == "admin"
  val enrolledIds = remember(enrollments) { enrollments.map { it.programmeId }.toSet() }
  val students = remember(allUsers) { allUsers.filter { it.role == "student" || it.studentIdNumber.isNotBlank() } }

  val effectiveProgrammes =
    remember(programmes) {
      programmes.ifEmpty {
        JyCatalogDefaults.DEFAULT_PROGRAMMES.map {
          Programme(
            id = it.id,
            title = it.title,
            description = it.description,
            duration = it.duration,
            feeNaira = it.feeNaira,
            category = it.category,
            level = it.level,
            scheduleText = it.scheduleText,
            outlineTopics = it.outlineTopics,
            practicalAssignmentsCount = it.practicalAssignmentsCount,
            certificateEligible = it.certificateEligible,
            registrationFeeNaira = it.registrationFeeNaira,
            requiresFullUpfront = it.requiresFullUpfront,
            active = true,
          )
        }
      }
    }

  val effectiveSessions =
    remember(trainingSessions) {
      trainingSessions
        .filter { it.active }
        .ifEmpty {
          JyCatalogDefaults.DEFAULT_TRAINING_SESSIONS.map {
            TrainingSessionConfig(
              id = it.id,
              label = it.label,
              startTime = it.startTime,
              endTime = it.endTime,
              location = it.location,
              maxCapacity = it.maxCapacity,
              daysOfWeek = it.daysOfWeek,
              scheduleSummary = it.scheduleSummary,
              active = true,
            )
          }
        }
    }

  var selectedStudent by remember(students) { mutableStateOf(students.firstOrNull()) }
  var selectedCourse by remember(effectiveProgrammes) { mutableStateOf(effectiveProgrammes.firstOrNull()) }
  var stuExpanded by remember { mutableStateOf(false) }
  var courseExpanded by remember { mutableStateOf(false) }

  // Schedule selector for student course registration
  var chosenLocation by remember { mutableStateOf(JyCatalogDefaults.LOCATION_ABUJA) }
  var chosenMode by remember { mutableStateOf(JyCatalogDefaults.MODE_PHYSICAL) }
  var chosenStartDate by remember { mutableStateOf(JyCatalogDefaults.todayIsoDate()) }
  var chosenEndDate by remember(effectiveProgrammes) {
    mutableStateOf(
      JyCatalogDefaults.computeExpectedEndDate(
        JyCatalogDefaults.todayIsoDate(),
        effectiveProgrammes.firstOrNull()?.duration ?: "1 Month",
      )
    )
  }
  var chosenSessionId by remember(effectiveSessions) {
    mutableStateOf(
      effectiveSessions.firstOrNull { it.location == JyCatalogDefaults.LOCATION_ABUJA }?.id
        ?: effectiveSessions.firstOrNull()?.id.orEmpty()
    )
  }
  var showStartPicker by remember { mutableStateOf(false) }
  var showEndPicker by remember { mutableStateOf(false) }

  val locationSessions =
    remember(effectiveSessions, chosenLocation) {
      effectiveSessions.filter { it.location == chosenLocation }.ifEmpty { effectiveSessions }
    }
  val activeChosenSession =
    remember(locationSessions, chosenSessionId) {
      locationSessions.firstOrNull { it.id == chosenSessionId } ?: locationSessions.firstOrNull()
    }

  if (showStartPicker) {
    val state = rememberDatePickerState(JyCatalogDefaults.parseIsoDateMillis(chosenStartDate) ?: System.currentTimeMillis())
    DatePickerDialog(
      onDismissRequest = { showStartPicker = false },
      confirmButton = {
        TextButton(
          onClick = {
            state.selectedDateMillis?.let { millis ->
              chosenStartDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
              chosenEndDate =
                JyCatalogDefaults.computeExpectedEndDate(
                  chosenStartDate,
                  selectedCourse?.duration ?: "1 Month",
                )
            }
            showStartPicker = false
          }
        ) { Text("Select") }
      },
      dismissButton = { TextButton(onClick = { showStartPicker = false }) { Text("Cancel") } },
    ) { DatePicker(state = state) }
  }

  if (showEndPicker) {
    val state = rememberDatePickerState(JyCatalogDefaults.parseIsoDateMillis(chosenEndDate) ?: System.currentTimeMillis())
    DatePickerDialog(
      onDismissRequest = { showEndPicker = false },
      confirmButton = {
        TextButton(
          onClick = {
            state.selectedDateMillis?.let { millis ->
              chosenEndDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
            }
            showEndPicker = false
          }
        ) { Text("Select") }
      },
      dismissButton = { TextButton(onClick = { showEndPicker = false }) { Text("Cancel") } },
    ) { DatePicker(state = state) }
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("course_registration_list"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      OfficialOpayBankCard(settings = settings, onCopied = onNotify)
    }

    if (isAdmin && students.isNotEmpty() && effectiveProgrammes.isNotEmpty()) {
      item {
        Card(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(18.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader("Assign Student to Course (Admin)")
            ExposedDropdownMenuBox(expanded = stuExpanded, onExpandedChange = { stuExpanded = it }) {
              OutlinedTextField(
                value = selectedStudent?.let { "${it.fullName} (${it.studentIdNumber})" } ?: "Select Student",
                onValueChange = {},
                readOnly = true,
                label = { Text("Student") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = stuExpanded) },
                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
              )
              ExposedDropdownMenu(expanded = stuExpanded, onDismissRequest = { stuExpanded = false }) {
                students.forEach { st ->
                  DropdownMenuItem(
                    text = { Text("${st.fullName} (${st.studentIdNumber})") },
                    onClick = {
                      selectedStudent = st
                      stuExpanded = false
                    },
                  )
                }
              }
            }
            ExposedDropdownMenuBox(expanded = courseExpanded, onExpandedChange = { courseExpanded = it }) {
              OutlinedTextField(
                value = selectedCourse?.let { "${it.title} (${JyCatalogDefaults.formatNaira(it.feeNaira)})" } ?: "Select Course",
                onValueChange = {},
                readOnly = true,
                label = { Text("Training Course") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = courseExpanded) },
                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
              )
              ExposedDropdownMenu(expanded = courseExpanded, onDismissRequest = { courseExpanded = false }) {
                effectiveProgrammes.forEach { prog ->
                  DropdownMenuItem(
                    text = { Text("${prog.title} • ${prog.duration} (${JyCatalogDefaults.formatNaira(prog.feeNaira)})") },
                    onClick = {
                      selectedCourse = prog
                      courseExpanded = false
                    },
                  )
                }
              }
            }
            Button(
              onClick = {
                val st = selectedStudent ?: return@Button
                val pr = selectedCourse ?: return@Button
                onAssignStudentToCourse(st, pr)
              },
              enabled = !isBusy && selectedStudent != null && selectedCourse != null,
              modifier = Modifier.fillMaxWidth().testTag("admin_assign_course_button"),
            ) {
              Text("Assign & Create Course Enrolment")
            }
          }
        }
      }
    }

    if (enrollments.isNotEmpty()) {
      item {
        Text(
          if (isAdmin) "All Course Enrolments (${enrollments.size})" else "Your Active Enrolments",
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
        )
      }
      items(enrollments, key = { it.id }) { enr ->
        val payStatusText =
          JyCatalogDefaults.derivePaymentDisplayStatus(
            totalFeeNaira = enr.totalFeeNaira,
            amountPaidNaira = enr.amountPaidNaira,
          )
        Card(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(16.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
          Column(modifier = Modifier.padding(16.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(enr.programmeTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (isAdmin) {
                  Text("${enr.studentName} (${enr.studentIdNumber})", style = MaterialTheme.typography.bodySmall)
                }
              }
              StatusPill(
                text = JyCatalogDefaults.formatTrainingStatusLabel(
                  enr.trainingStatus.ifBlank { enr.status }
                ).uppercase(),
                containerColor = JyEmeraldContainer,
                contentColor = JyEmerald,
              )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
              "Location: ${enr.trainingLocation.ifBlank { JyCatalogDefaults.LOCATION_ABUJA }} • Mode: ${enr.trainingMode.ifBlank { JyCatalogDefaults.MODE_PHYSICAL }}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (enr.trainingSessionLabel.isNotBlank() || enr.startDate.isNotBlank()) {
              Text(
                listOfNotNull(
                  enr.trainingSessionLabel.takeIf { it.isNotBlank() },
                  if (enr.startDate.isNotBlank()) "${enr.startDate} → ${enr.expectedEndDate}" else null,
                ).joinToString(" • "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Text(
              "Fee: ${JyCatalogDefaults.formatNaira(enr.totalFeeNaira)} • Paid: ${JyCatalogDefaults.formatNaira(enr.amountPaidNaira)} • Balance: ${JyCatalogDefaults.formatNaira(enr.outstandingNaira)} ($payStatusText)",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (enr.balanceDueDate.isNotBlank() && enr.outstandingNaira > 0L) {
              Text(
                "Balance Due Date: ${enr.balanceDueDate} • Min Initial: ${JyCatalogDefaults.formatNaira(enr.minimumInitialPaymentNaira)}",
                style = MaterialTheme.typography.labelSmall,
                color = JyGold,
              )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(
                onClick = {
                  val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
                  val inv = "INV-TRN-${enr.id.take(6).uppercase()}"
                  val pdf =
                    ExportAndPdfUtil.generateInvoicePdf(
                      context = context,
                      customerName = enr.studentName,
                      customerPhone = "",
                      invoiceNumber = inv,
                      serviceTitle = enr.programmeTitle,
                      serviceCategory = "Training Courses",
                      requestNumber = enr.studentIdNumber,
                      totalFeeNaira = enr.totalFeeNaira,
                      amountPaidNaira = enr.amountPaidNaira,
                      invoiceDate = today,
                      settings = settings,
                    )
                  ExportAndPdfUtil.shareFile(context, pdf, "application/pdf", "Share Tuition Invoice")
                },
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Invoice PDF")
              }
              if (enr.outstandingNaira > 0 && settings.paymentsEnabled) {
                Button(
                  onClick = { onGoToPayment(enr) },
                  modifier = Modifier.weight(1f).testTag("pay_enrollment_${enr.id}"),
                ) {
                  Icon(Icons.Filled.Payments, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(4.dp))
                  Text("Pay Now")
                }
              }
            }
            if (isAdmin && enr.status != "completed" && enr.status != "graduated") {
              Spacer(modifier = Modifier.height(8.dp))
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onUpdateEnrollmentStatus(enr.id, "completed") }) {
                  Text("Confirm Training Completed")
                }
                OutlinedButton(onClick = { onUpdateEnrollmentStatus(enr.id, "graduated") }) {
                  Text("Mark Graduated")
                }
              }
            }
          }
        }
      }
    }

    if (!isAdmin) {
      item {
        Card(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(18.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("Preferred Schedule for New Course")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              items(JyCatalogDefaults.TRAINING_LOCATIONS) { loc ->
                FilterChip(
                  selected = chosenLocation == loc,
                  onClick = {
                    chosenLocation = loc
                    effectiveSessions.firstOrNull { it.location == loc }?.let { chosenSessionId = it.id }
                  },
                  label = { Text(loc.substringBefore("–").trim()) },
                )
              }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              items(JyCatalogDefaults.TRAINING_MODES) { mode ->
                FilterChip(
                  selected = chosenMode == mode,
                  onClick = { chosenMode = mode },
                  label = { Text(mode.substringBefore("(").trim()) },
                )
              }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedTextField(
                value = chosenStartDate,
                onValueChange = { chosenStartDate = it },
                label = { Text("Start Date") },
                trailingIcon = {
                  IconButton(onClick = { showStartPicker = true }) {
                    Icon(Icons.Filled.CalendarMonth, contentDescription = "Pick start date")
                  }
                },
                singleLine = true,
                modifier = Modifier.weight(1f),
              )
              OutlinedTextField(
                value = chosenEndDate,
                onValueChange = { chosenEndDate = it },
                label = { Text("Expected End") },
                trailingIcon = {
                  IconButton(onClick = { showEndPicker = true }) {
                    Icon(Icons.Filled.CalendarMonth, contentDescription = "Pick end date")
                  }
                },
                singleLine = true,
                modifier = Modifier.weight(1f),
              )
            }
            locationSessions.forEach { sess ->
              val occ = enrollments.count { it.trainingSessionId == sess.id && it.status == "active" }
              val hasSpace = JyCatalogDefaults.hasSessionCapacity(sess.maxCapacity, occ)
              Surface(
                color =
                  if (activeChosenSession?.id == sess.id) MaterialTheme.colorScheme.primaryContainer
                  else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                shape = RoundedCornerShape(10.dp),
                modifier =
                  Modifier.fillMaxWidth().clickable(enabled = hasSpace || chosenMode == JyCatalogDefaults.MODE_HOME) {
                    chosenSessionId = sess.id
                  },
              ) {
                Row(
                  modifier = Modifier.padding(10.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(sess.label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                  StatusPill(
                    text = if (hasSpace) "$occ/${sess.maxCapacity}" else "FULL",
                    containerColor = if (hasSpace) JyEmeraldContainer else JyCrimsonContainer,
                    contentColor = if (hasSpace) JyEmerald else JyCrimson,
                  )
                }
              }
            }
          }
        }
      }

      item {
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          "Available Courses to Register",
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
        )
      }

      items(effectiveProgrammes.filter { it.active }, key = { "reg_${it.id}" }) { prog ->
        val alreadyEnrolled = prog.id in enrolledIds
        val reqUpfront = JyCatalogDefaults.isComputerBasicsProgramme(prog.id, prog.title, prog.requiresFullUpfront)
        Card(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(16.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
          Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(prog.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
              Text(
                "${prog.duration} • ${prog.level} • ${JyCatalogDefaults.formatNaira(prog.feeNaira)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
              )
              Text(
                if (reqUpfront) "100% Upfront Required" else "Min 70% Initial Deposit • Balance within 1 month",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Button(
              onClick = {
                val computedEnd =
                  chosenEndDate.ifBlank { JyCatalogDefaults.computeExpectedEndDate(chosenStartDate, prog.duration) }
                val dateErr = JyCatalogDefaults.validateTrainingDates(chosenStartDate, computedEnd)
                if (dateErr != null) {
                  onNotify(dateErr)
                } else if (onEnrollWithSchedule != null) {
                  onEnrollWithSchedule(
                    prog,
                    chosenLocation,
                    chosenMode,
                    activeChosenSession?.id.orEmpty(),
                    activeChosenSession?.label.orEmpty(),
                    chosenStartDate,
                    computedEnd,
                  )
                } else {
                  onEnroll(prog)
                }
              },
              enabled = !alreadyEnrolled && !isBusy,
              modifier = Modifier.testTag("enroll_${prog.id}_button"),
            ) {
              Text(if (alreadyEnrolled) "Enrolled" else "Register")
            }
          }
        }
      }
    }

    item {
      JyBusinessFooter(settings = settings, onNotify = onNotify)
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProgrammeEditorDialog(
  initial: Programme,
  instructors: List<InstructorRole> = emptyList(),
  onDismiss: () -> Unit,
  onSave: (Programme) -> Unit,
) {
  var title by remember { mutableStateOf(initial.title) }
  var description by remember { mutableStateOf(initial.description) }
  var duration by remember { mutableStateOf(initial.duration.ifBlank { "3 Months" }) }
  var feeStr by remember { mutableStateOf(if (initial.feeNaira > 0) initial.feeNaira.toString() else "50000") }
  var regFeeStr by remember { mutableStateOf(initial.registrationFeeNaira.toString()) }
  var practicalsStr by remember { mutableStateOf(initial.practicalAssignmentsCount.toString()) }
  var outlineText by remember { mutableStateOf(initial.outlineTopics.joinToString("\n")) }
  var certificateEligible by remember { mutableStateOf(initial.certificateEligible) }
  var requiresFullUpfront by remember { mutableStateOf(initial.requiresFullUpfront) }
  var category by remember { mutableStateOf(initial.category.ifBlank { "Foundation" }) }
  var level by remember { mutableStateOf(initial.level.ifBlank { "All Levels" }) }
  var levelExpanded by remember { mutableStateOf(false) }
  var instructorUid by remember { mutableStateOf(initial.instructorUid) }
  var instructorName by remember { mutableStateOf(initial.instructorName.ifBlank { "JY-Computers Faculty" }) }
  var instExpanded by remember { mutableStateOf(false) }
  var scheduleText by remember { mutableStateOf(initial.scheduleText.ifBlank { "Mon - Fri • 9:00 AM - 11:00 AM" }) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (initial.id.isBlank()) "Create Training Course" else "Edit Course") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Course Title") }, singleLine = true)
        OutlinedTextField(value = duration, onValueChange = { duration = it }, label = { Text("Duration (e.g. 6 Months)") }, singleLine = true)
        OutlinedTextField(value = feeStr, onValueChange = { feeStr = it.filter { c -> c.isDigit() } }, label = { Text("Course Fee (₦)") }, singleLine = true)
        OutlinedTextField(value = regFeeStr, onValueChange = { regFeeStr = it.filter { c -> c.isDigit() } }, label = { Text("Registration Fee (₦)") }, singleLine = true)
        OutlinedTextField(value = practicalsStr, onValueChange = { practicalsStr = it.filter { c -> c.isDigit() } }, label = { Text("Practical Assignments Count") }, singleLine = true)
        OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category (Foundation/Office Productivity/Data & Databases/Design & Publishing/Diploma/Hardware/Software)") }, singleLine = true)
        ExposedDropdownMenuBox(expanded = levelExpanded, onExpandedChange = { levelExpanded = it }) {
          OutlinedTextField(
            value = level,
            onValueChange = {},
            readOnly = true,
            label = { Text("Course Level") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = levelExpanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
          )
          ExposedDropdownMenu(expanded = levelExpanded, onDismissRequest = { levelExpanded = false }) {
            (JyCatalogDefaults.TRAINING_LEVELS + "All Levels").forEach { lvl ->
              DropdownMenuItem(
                text = { Text(lvl) },
                onClick = {
                  level = lvl
                  levelExpanded = false
                },
              )
            }
          }
        }
        if (instructors.isNotEmpty()) {
          ExposedDropdownMenuBox(expanded = instExpanded, onExpandedChange = { instExpanded = it }) {
            OutlinedTextField(
              value = instructorName,
              onValueChange = {},
              readOnly = true,
              label = { Text("Assigned Instructor") },
              trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = instExpanded) },
              modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
            )
            ExposedDropdownMenu(expanded = instExpanded, onDismissRequest = { instExpanded = false }) {
              DropdownMenuItem(
                text = { Text("JY-Computers Faculty (Unassigned)") },
                onClick = {
                  instructorUid = ""
                  instructorName = "JY-Computers Faculty"
                  instExpanded = false
                },
              )
              instructors.forEach { inst ->
                DropdownMenuItem(
                  text = { Text("${inst.fullName} (${inst.specialization.ifBlank { "Instructor" }})") },
                  onClick = {
                    instructorUid = inst.uid
                    instructorName = inst.fullName
                    instExpanded = false
                  },
                )
              }
            }
          }
        } else {
          OutlinedTextField(value = instructorName, onValueChange = { instructorName = it }, label = { Text("Instructor Name") }, singleLine = true)
        }
        OutlinedTextField(value = scheduleText, onValueChange = { scheduleText = it }, label = { Text("Class Schedule") }, singleLine = true)
        OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Course Description") })
        OutlinedTextField(
          value = outlineText,
          onValueChange = { outlineText = it },
          label = { Text("Syllabus Outline Topics (one per line)") },
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Certificate Eligible", style = MaterialTheme.typography.bodyMedium)
          Switch(checked = certificateEligible, onCheckedChange = { certificateEligible = it })
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Require 100% Upfront Payment", style = MaterialTheme.typography.bodyMedium)
          Switch(checked = requiresFullUpfront, onCheckedChange = { requiresFullUpfront = it })
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = {
          val fee = feeStr.toLongOrNull() ?: 0L
          val regFee = regFeeStr.toLongOrNull() ?: 0L
          val practicals = (practicalsStr.toIntOrNull() ?: 5).coerceIn(0, 100)
          val topics = outlineText.lines().map { it.trim() }.filter { it.isNotBlank() }
          if (title.isNotBlank() && duration.isNotBlank()) {
            onSave(
              initial.copy(
                title = title,
                description = description,
                duration = duration,
                feeNaira = fee,
                registrationFeeNaira = regFee,
                practicalAssignmentsCount = practicals,
                outlineTopics = topics,
                certificateEligible = certificateEligible,
                requiresFullUpfront = requiresFullUpfront,
                category = category,
                level = level,
                instructorUid = instructorUid,
                instructorName = instructorName,
                scheduleText = scheduleText,
              )
            )
          }
        }
      ) { Text("Save") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddLearningMaterialDialog(
  programmes: List<Programme>,
  onDismiss: () -> Unit,
  onSubmit: (Programme, String, String, String) -> Unit,
) {
  var selected by remember { mutableStateOf(programmes.first()) }
  var expanded by remember { mutableStateOf(false) }
  var title by remember { mutableStateOf("") }
  var description by remember { mutableStateOf("") }
  var url by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Share Learning Material") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
          OutlinedTextField(
            value = selected.title,
            onValueChange = {},
            readOnly = true,
            label = { Text("Course") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
          )
          ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            programmes.forEach { prog ->
              DropdownMenuItem(
                text = { Text(prog.title) },
                onClick = {
                  selected = prog
                  expanded = false
                },
              )
            }
          }
        }
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Material Title") }, singleLine = true)
        OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Summary / Notes") })
        OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("Resource URL (optional)") }, singleLine = true)
      }
    },
    confirmButton = {
      TextButton(
        onClick = {
          if (title.isNotBlank() && description.isNotBlank()) {
            onSubmit(selected, title, description, url)
          }
        }
      ) { Text("Share") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}
