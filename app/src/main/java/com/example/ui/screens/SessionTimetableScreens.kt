package com.example.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.Enrollment
import com.example.data.model.JyCatalogDefaults
import com.example.data.model.Programme
import com.example.data.model.TrainingSessionConfig
import com.example.data.model.UserProfile
import com.example.ui.components.Base64Avatar
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.JyGradientHeaderCard
import com.example.ui.components.MetricStatCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.JyCrimson
import com.example.ui.theme.JyCrimsonContainer
import com.example.ui.theme.JyEmerald
import com.example.ui.theme.JyEmeraldContainer
import com.example.ui.theme.JyGold
import com.example.ui.theme.JyGoldContainer
import com.example.ui.theme.JyRoyalBlue
import com.example.ui.theme.JyTeal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdminSessionsTimetableScreen(
  trainingSessions: List<TrainingSessionConfig>,
  allUsers: List<UserProfile>,
  enrollments: List<Enrollment>,
  programmes: List<Programme>,
  isBusy: Boolean,
  onSaveSession: (TrainingSessionConfig) -> Unit,
  onToggleSessionActive: (TrainingSessionConfig) -> Unit,
  onUpdateStudentScheduleAndStatus: (
    student: UserProfile,
    startDate: String,
    expectedEndDate: String,
    trainingSessionId: String,
    trainingSessionLabel: String,
    trainingLocation: String,
    trainingMode: String,
    trainingStatus: String,
    practicalAssignmentsCompleted: Int,
    reasonNote: String,
  ) -> Unit,
  onConfirmTrainingCompleted: (UserProfile) -> Unit,
) {
  var viewMode by remember { mutableStateOf("daily") } // "daily" or "weekly"
  var locationFilter by remember { mutableStateOf("All") }
  var editingSession by remember { mutableStateOf<TrainingSessionConfig?>(null) }
  var schedulingStudent by remember { mutableStateOf<UserProfile?>(null) }

  val effectiveSessions =
    remember(trainingSessions) {
      trainingSessions.ifEmpty {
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

  val students =
    remember(allUsers) {
      allUsers.filter { it.role == "student" || it.studentIdNumber.isNotBlank() }
    }

  val activeOccupancyMap =
    remember(students) {
      students
        .filter { it.status != "suspended" && it.trainingStatus !in listOf("completed", "withdrawn") }
        .filter { it.trainingSessionId.isNotBlank() }
        .groupingBy { it.trainingSessionId }
        .eachCount()
    }

  val filteredSessions =
    remember(effectiveSessions, locationFilter) {
      if (locationFilter == "All") effectiveSessions
      else effectiveSessions.filter { it.location == locationFilter }
    }

  val unassignedStudents =
    remember(students, effectiveSessions, locationFilter) {
      val knownIds = effectiveSessions.map { it.id }.toSet()
      students.filter { st ->
        (st.trainingSessionId.isBlank() || st.trainingSessionId !in knownIds) &&
          (locationFilter == "All" || st.trainingLocation == locationFilter)
      }
    }

  if (editingSession != null) {
    TrainingSessionEditorDialog(
      initial = editingSession!!,
      isBusy = isBusy,
      onDismiss = { editingSession = null },
      onSave = { updated ->
        onSaveSession(updated)
        editingSession = null
      },
    )
  }

  if (schedulingStudent != null) {
    val st = schedulingStudent!!
    val enr = enrollments.firstOrNull { it.userId == st.userId && it.programmeId == st.selectedProgrammeId }
      ?: enrollments.firstOrNull { it.userId == st.userId }
    val progDuration =
      programmes.firstOrNull { it.id == st.selectedProgrammeId }?.duration
        ?: st.trainingDuration.ifBlank { "1 Month" }
    AdminStudentScheduleDialog(
      student = st,
      programmeDuration = progDuration,
      practicalsTotal = enr?.practicalAssignmentsTotal ?: 0,
      trainingSessions = effectiveSessions,
      occupancyMap = activeOccupancyMap,
      isBusy = isBusy,
      onDismiss = { schedulingStudent = null },
      onSave = { start, end, sessId, sessLabel, loc, mode, status, practicals, reason ->
        onUpdateStudentScheduleAndStatus(st, start, end, sessId, sessLabel, loc, mode, status, practicals, reason)
        schedulingStudent = null
      },
    )
  }

  Scaffold(
    floatingActionButton = {
      FloatingActionButton(
        onClick = {
          editingSession =
            TrainingSessionConfig(
              location = if (locationFilter == "All") JyCatalogDefaults.LOCATION_ABUJA else locationFilter,
              maxCapacity = 15,
              daysOfWeek = listOf("Mon", "Tue", "Wed", "Thu", "Fri"),
              active = true,
            )
        },
        modifier = Modifier.testTag("add_training_session_fab"),
      ) {
        Icon(Icons.Filled.Add, contentDescription = "Add Training Session")
      }
    }
  ) { padding ->
    LazyColumn(
      modifier = Modifier.fillMaxSize().padding(padding).testTag("admin_sessions_timetable_list"),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        JyGradientHeaderCard(
          title = "Training Sessions & Timetable",
          subtitle = "Abuja Head Office & Nasarawa Branch Capacity, Shifts & Student Rosters",
          badgeText = "${effectiveSessions.count { it.active }} Active Shifts",
          showOfficialLogo = true,
        )
      }

      item {
        val totalSeats = filteredSessions.filter { it.active }.sumOf { it.maxCapacity }
        val totalOccupied = filteredSessions.sumOf { activeOccupancyMap[it.id] ?: 0 }
        val ongoingLearners = students.count { it.trainingStatus == "ongoing" || it.trainingStatus == "upcoming" }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          MetricStatCard(
            label = "Active Slots",
            value = filteredSessions.count { it.active }.toString(),
            icon = Icons.Filled.Schedule,
            accentColor = JyRoyalBlue,
            modifier = Modifier.weight(1f),
          )
          MetricStatCard(
            label = "Seat Usage",
            value = "$totalOccupied / $totalSeats",
            icon = Icons.Filled.Group,
            accentColor = JyTeal,
            modifier = Modifier.weight(1f),
          )
          MetricStatCard(
            label = "In Training",
            value = ongoingLearners.toString(),
            icon = Icons.Filled.CalendarMonth,
            accentColor = JyEmerald,
            modifier = Modifier.weight(1f),
          )
        }
      }

      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
              selected = viewMode == "daily",
              onClick = { viewMode = "daily" },
              label = { Text("Daily Slots & Rosters") },
              modifier = Modifier.testTag("timetable_mode_daily"),
            )
            FilterChip(
              selected = viewMode == "weekly",
              onClick = { viewMode = "weekly" },
              label = { Text("Weekly Grid") },
              modifier = Modifier.testTag("timetable_mode_weekly"),
            )
          }
          LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("All") + JyCatalogDefaults.TRAINING_LOCATIONS) { loc ->
              FilterChip(
                selected = locationFilter == loc,
                onClick = { locationFilter = loc },
                label = { Text(if (loc == "All") "All Campuses" else loc) },
              )
            }
          }
        }
      }

      if (viewMode == "weekly") {
        val weekDays = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        items(weekDays) { day ->
          val daySessions = filteredSessions.filter { it.active && (day in it.daysOfWeek || it.daysOfWeek.isEmpty()) }
          Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text(day, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
              if (daySessions.isEmpty()) {
                Text("No scheduled classes on $day.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              } else {
                daySessions.forEach { sess ->
                  val count = activeOccupancyMap[sess.id] ?: 0
                  Row(
                    modifier = Modifier.fillMaxWidth().clickable { editingSession = sess }.padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text("${sess.startTime} – ${sess.endTime} • ${sess.location}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                      Text(sess.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    StatusPill(
                      text = "$count/${sess.maxCapacity} Seats",
                      containerColor = if (count >= sess.maxCapacity) JyCrimsonContainer else JyEmeraldContainer,
                      contentColor = if (count >= sess.maxCapacity) JyCrimson else JyEmerald,
                    )
                  }
                }
              }
            }
          }
        }
      } else {
        if (filteredSessions.isEmpty()) {
          item {
            EmptyStateCard(
              title = "No Training Sessions Configured",
              message = "Tap + to add a training time slot for Abuja or Nasarawa campus.",
            )
          }
        } else {
          items(filteredSessions, key = { it.id }) { sess ->
            val occupied = activeOccupancyMap[sess.id] ?: 0
            val roster = students.filter { it.trainingSessionId == sess.id }
            val isFull = !JyCatalogDefaults.hasSessionCapacity(sess.maxCapacity, occupied)
            val fillRatio = if (sess.maxCapacity > 0) (occupied.toFloat() / sess.maxCapacity.toFloat()).coerceIn(0f, 1f) else 1f

            Card(
              modifier = Modifier.fillMaxWidth().testTag("session_card_${sess.id}"),
              shape = RoundedCornerShape(18.dp),
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.Top,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(sess.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                      Icon(Icons.Filled.LocationOn, contentDescription = null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
                      Spacer(modifier = Modifier.width(4.dp))
                      Text(sess.location, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(
                      "${sess.scheduleSummary.ifBlank { "${sess.daysOfWeek.joinToString(", ")} • ${sess.startTime} – ${sess.endTime}" }}",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StatusPill(
                      text = if (isFull) "FULL ($occupied/${sess.maxCapacity})" else "$occupied/${sess.maxCapacity} Seats",
                      containerColor = if (isFull) JyCrimsonContainer else JyEmeraldContainer,
                      contentColor = if (isFull) JyCrimson else JyEmerald,
                    )
                    StatusPill(
                      text = if (sess.active) "ACTIVE" else "PAUSED",
                      containerColor = if (sess.active) MaterialTheme.colorScheme.primaryContainer else JyGoldContainer,
                      contentColor = if (sess.active) MaterialTheme.colorScheme.onPrimaryContainer else JyGold,
                    )
                  }
                }

                LinearProgressIndicator(
                  progress = { fillRatio },
                  modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(999.dp)),
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  OutlinedButton(
                    onClick = { editingSession = sess },
                    modifier = Modifier.weight(1f),
                  ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Edit Capacity / Time")
                  }
                  OutlinedButton(
                    onClick = { onToggleSessionActive(sess) },
                    enabled = !isBusy,
                  ) {
                    Text(if (sess.active) "Pause" else "Activate")
                  }
                }

                if (roster.isNotEmpty()) {
                  SectionHeader("Assigned Students (${roster.size})")
                  roster.forEach { st ->
                    Card(
                      shape = RoundedCornerShape(12.dp),
                      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                      modifier = Modifier.fillMaxWidth(),
                    ) {
                      Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                          Base64Avatar(st.passportPhotoBase64, st.fullName, size = 34.dp)
                          Spacer(modifier = Modifier.width(8.dp))
                          Column(modifier = Modifier.weight(1f)) {
                            Text("${st.fullName} (${st.studentIdNumber})", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                              "${st.selectedProgrammeTitle} • ${st.trainingMode} • ${st.startDate.ifBlank { "-" }} -> ${st.expectedEndDate.ifBlank { "-" }}",
                              style = MaterialTheme.typography.labelSmall,
                              color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                          }
                          StatusPill(
                            text = JyCatalogDefaults.formatTrainingStatusLabel(st.trainingStatus).uppercase(),
                            containerColor =
                              when (st.trainingStatus) {
                                "completed" -> JyEmeraldContainer
                                "suspended", "withdrawn" -> JyCrimsonContainer
                                else -> MaterialTheme.colorScheme.primaryContainer
                              },
                            contentColor =
                              when (st.trainingStatus) {
                                "completed" -> JyEmerald
                                "suspended", "withdrawn" -> JyCrimson
                                else -> MaterialTheme.colorScheme.onPrimaryContainer
                              },
                          )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                          TextButton(onClick = { schedulingStudent = st }) {
                            Text("Reschedule / Status")
                          }
                          if (st.trainingStatus != "completed") {
                            TextButton(
                              onClick = { onConfirmTrainingCompleted(st) },
                              enabled = !isBusy,
                            ) {
                              Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp), tint = JyEmerald)
                              Spacer(modifier = Modifier.width(4.dp))
                              Text("Confirm Completed", color = JyEmerald)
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

        if (unassignedStudents.isNotEmpty()) {
          item {
            SectionHeader("Students Awaiting Session Assignment (${unassignedStudents.size})")
          }
          items(unassignedStudents, key = { "unassigned_${it.userId}" }) { st ->
            Card(
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(14.dp),
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
              Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text("${st.fullName} (${st.studentIdNumber})", fontWeight = FontWeight.SemiBold)
                  Text(
                    "${st.selectedProgrammeTitle} • ${st.trainingLocation} • ${st.trainingMode}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                OutlinedButton(onClick = { schedulingStudent = st }) {
                  Text("Assign Shift")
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
fun TrainingSessionEditorDialog(
  initial: TrainingSessionConfig,
  isBusy: Boolean,
  onDismiss: () -> Unit,
  onSave: (TrainingSessionConfig) -> Unit,
) {
  var label by remember { mutableStateOf(initial.label) }
  var startTime by remember { mutableStateOf(initial.startTime) }
  var endTime by remember { mutableStateOf(initial.endTime) }
  var location by remember { mutableStateOf(initial.location.ifBlank { JyCatalogDefaults.LOCATION_ABUJA }) }
  var maxCapStr by remember { mutableStateOf(initial.maxCapacity.coerceAtLeast(1).toString()) }
  var days by remember { mutableStateOf(initial.daysOfWeek.toSet()) }
  var active by remember { mutableStateOf(initial.active) }
  var notes by remember { mutableStateOf(initial.notes) }
  var locExpanded by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (initial.id.isBlank()) "Create Training Session" else "Edit Training Session") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = label,
          onValueChange = { label = it },
          label = { Text("Session Label (e.g. MORNING SESSION (9:00 AM – 11:00 AM)) *") },
          modifier = Modifier.fillMaxWidth(),
        )
        ExposedDropdownMenuBox(expanded = locExpanded, onExpandedChange = { locExpanded = it }) {
          OutlinedTextField(
            value = location,
            onValueChange = {},
            readOnly = true,
            label = { Text("Campus Location *") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = locExpanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
          )
          ExposedDropdownMenu(expanded = locExpanded, onDismissRequest = { locExpanded = false }) {
            JyCatalogDefaults.TRAINING_LOCATIONS.forEach { loc ->
              DropdownMenuItem(
                text = { Text(loc) },
                onClick = {
                  location = loc
                  locExpanded = false
                },
              )
            }
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = startTime,
            onValueChange = { startTime = it },
            label = { Text("Start Time") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          OutlinedTextField(
            value = endTime,
            onValueChange = { endTime = it },
            label = { Text("End Time") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
        }
        OutlinedTextField(
          value = maxCapStr,
          onValueChange = { maxCapStr = it.filter { c -> c.isDigit() } },
          label = { Text("Maximum Student Capacity *") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Text("Training Days", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          items(listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat")) { d ->
            FilterChip(
              selected = d in days,
              onClick = { days = if (d in days) days - d else days + d },
              label = { Text(d) },
            )
          }
        }
        OutlinedTextField(
          value = notes,
          onValueChange = { notes = it },
          label = { Text("Notes (Optional)") },
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Session Active for New Enrolments")
          Switch(checked = active, onCheckedChange = { active = it })
        }
      }
    },
    confirmButton = {
      Button(
        enabled = !isBusy && label.isNotBlank() && (maxCapStr.toIntOrNull() ?: 0) > 0,
        onClick = {
          val orderedDays = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat").filter { it in days }
          val summary =
            if (orderedDays.isNotEmpty()) "${orderedDays.joinToString(", ")} • $startTime – $endTime"
            else "$startTime – $endTime"
          onSave(
            initial.copy(
              label = label.trim(),
              startTime = startTime.trim(),
              endTime = endTime.trim(),
              location = location,
              maxCapacity = (maxCapStr.toIntOrNull() ?: 15).coerceIn(1, 200),
              daysOfWeek = orderedDays,
              scheduleSummary = summary,
              active = active,
              notes = notes.trim(),
            )
          )
        },
      ) { Text("Save Session") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminStudentScheduleDialog(
  student: UserProfile,
  programmeDuration: String,
  practicalsTotal: Int,
  trainingSessions: List<TrainingSessionConfig>,
  occupancyMap: Map<String, Int>,
  isBusy: Boolean,
  onDismiss: () -> Unit,
  onSave: (
    startDate: String,
    expectedEndDate: String,
    trainingSessionId: String,
    trainingSessionLabel: String,
    trainingLocation: String,
    trainingMode: String,
    trainingStatus: String,
    practicalAssignmentsCompleted: Int,
    reasonNote: String,
  ) -> Unit,
) {
  var startDate by remember { mutableStateOf(student.startDate.ifBlank { JyCatalogDefaults.todayIsoDate() }) }
  var expectedEndDate by remember {
    mutableStateOf(
      student.expectedEndDate.ifBlank {
        JyCatalogDefaults.computeExpectedEndDate(startDate, programmeDuration.ifBlank { "1 Month" })
      }
    )
  }
  var location by remember { mutableStateOf(student.trainingLocation.ifBlank { JyCatalogDefaults.LOCATION_ABUJA }) }
  var mode by remember { mutableStateOf(student.trainingMode.ifBlank { JyCatalogDefaults.MODE_PHYSICAL }) }
  var sessionId by remember { mutableStateOf(student.trainingSessionId) }
  var trainingStatus by remember { mutableStateOf(student.trainingStatus.ifBlank { "upcoming" }) }
  var practicalsDone by remember { mutableIntStateOf(student.practicalAssignmentsCompleted) }
  var reasonNote by remember { mutableStateOf("") }
  var errorText by remember { mutableStateOf<String?>(null) }
  var showStartPicker by remember { mutableStateOf(false) }
  var showEndPicker by remember { mutableStateOf(false) }

  val filteredSessions =
    remember(trainingSessions, location) {
      trainingSessions.filter { it.location == location }.ifEmpty { trainingSessions }
    }
  val selectedSession =
    remember(filteredSessions, sessionId) {
      filteredSessions.firstOrNull { it.id == sessionId } ?: filteredSessions.firstOrNull()
    }

  if (showStartPicker) {
    val state = rememberDatePickerState(JyCatalogDefaults.parseIsoDateMillis(startDate) ?: System.currentTimeMillis())
    DatePickerDialog(
      onDismissRequest = { showStartPicker = false },
      confirmButton = {
        TextButton(
          onClick = {
            state.selectedDateMillis?.let { millis ->
              startDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
              expectedEndDate =
                JyCatalogDefaults.computeExpectedEndDate(
                  startDate,
                  programmeDuration.ifBlank { "1 Month" },
                )
              errorText = null
            }
            showStartPicker = false
          }
        ) { Text("Select") }
      },
      dismissButton = { TextButton(onClick = { showStartPicker = false }) { Text("Cancel") } },
    ) { DatePicker(state = state) }
  }

  if (showEndPicker) {
    val state = rememberDatePickerState(JyCatalogDefaults.parseIsoDateMillis(expectedEndDate) ?: System.currentTimeMillis())
    DatePickerDialog(
      onDismissRequest = { showEndPicker = false },
      confirmButton = {
        TextButton(
          onClick = {
            state.selectedDateMillis?.let { millis ->
              expectedEndDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
              errorText = null
            }
            showEndPicker = false
          }
        ) { Text("Select") }
      },
      dismissButton = { TextButton(onClick = { showEndPicker = false }) { Text("Cancel") } },
    ) { DatePicker(state = state) }
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Manage Schedule & Training Status") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          "${student.fullName} (${student.studentIdNumber})\nCourse: ${student.selectedProgrammeTitle}",
          style = MaterialTheme.typography.bodySmall,
          fontWeight = FontWeight.SemiBold,
        )

        Text("Training Campus", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        JyCatalogDefaults.TRAINING_LOCATIONS.forEach { loc ->
          FilterChip(
            selected = location == loc,
            onClick = {
              location = loc
              sessionId = trainingSessions.firstOrNull { it.location == loc }?.id ?: sessionId
            },
            label = { Text(loc) },
          )
        }

        Text("Training Mode", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          items(JyCatalogDefaults.TRAINING_MODES) { m ->
            FilterChip(
              selected = mode == m,
              onClick = { mode = m },
              label = { Text(m) },
            )
          }
        }

        Text("Assigned Training Session", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        filteredSessions.forEach { sess ->
          val occupied = occupancyMap[sess.id] ?: 0
          val effectiveOccupied = if (student.trainingSessionId == sess.id) (occupied - 1).coerceAtLeast(0) else occupied
          val hasRoom = JyCatalogDefaults.hasSessionCapacity(sess.maxCapacity, effectiveOccupied)
          FilterChip(
            selected = selectedSession?.id == sess.id,
            enabled = hasRoom || student.trainingSessionId == sess.id,
            onClick = { sessionId = sess.id },
            label = { Text("${sess.label} ($occupied/${sess.maxCapacity})") },
          )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(onClick = { showStartPicker = true }, modifier = Modifier.weight(1f)) {
            Text("Start: $startDate", style = MaterialTheme.typography.labelSmall)
          }
          OutlinedButton(onClick = { showEndPicker = true }, modifier = Modifier.weight(1f)) {
            Text("End: $expectedEndDate", style = MaterialTheme.typography.labelSmall)
          }
        }

        Text("Training Status (Explicit Confirmation Only)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          items(JyCatalogDefaults.TRAINING_STATUS_OPTIONS) { st ->
            FilterChip(
              selected = trainingStatus == st,
              onClick = { trainingStatus = st },
              label = { Text(JyCatalogDefaults.formatTrainingStatusLabel(st)) },
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            "Practicals Completed: $practicalsDone${if (practicalsTotal > 0) " / $practicalsTotal" else ""}",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(onClick = { practicalsDone = (practicalsDone - 1).coerceAtLeast(0) }) { Text("-") }
            OutlinedButton(onClick = { practicalsDone = practicalsDone + 1 }) { Text("+") }
          }
        }

        OutlinedTextField(
          value = reasonNote,
          onValueChange = { reasonNote = it },
          label = { Text("Reason / Extension Note (Logged to History)") },
          placeholder = { Text("e.g. Extended 2 weeks for capstone project") },
          modifier = Modifier.fillMaxWidth(),
        )

        if (errorText != null) {
          Text(errorText!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
      }
    },
    confirmButton = {
      Button(
        enabled = !isBusy,
        onClick = {
          val dateErr = JyCatalogDefaults.validateTrainingDates(startDate, expectedEndDate)
          if (dateErr != null) {
            errorText = dateErr
          } else {
            val targetSess = selectedSession
            onSave(
              startDate,
              expectedEndDate,
              targetSess?.id ?: sessionId,
              targetSess?.label ?: student.trainingSessionLabel,
              location,
              mode,
              trainingStatus,
              practicalsDone,
              reasonNote.trim(),
            )
          }
        },
      ) { Text("Save Schedule") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}
