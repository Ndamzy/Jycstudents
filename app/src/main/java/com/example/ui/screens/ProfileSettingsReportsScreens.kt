package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.AcademicResult
import com.example.data.model.AttendanceRecord
import com.example.data.model.Certificate
import com.example.data.model.Enrollment
import com.example.data.model.InstitutionSettings
import com.example.data.model.JyCatalogDefaults
import com.example.data.model.Payment
import com.example.data.model.ServiceRequest
import com.example.data.model.TrainingSessionConfig
import com.example.data.model.UserProfile
import com.example.ui.components.Base64Avatar
import com.example.ui.components.JyBusinessFooter
import com.example.ui.components.JyGradientHeaderCard
import com.example.ui.components.OfficialContactCard
import com.example.ui.components.OfficialOpayBankCard
import com.example.ui.components.PassportCameraCaptureDialog
import com.example.ui.components.SectionHeader
import com.example.util.AppThemeMode
import com.example.util.ExportAndPdfUtil
import com.example.util.ImageCompressionUtil
import kotlinx.coroutines.launch

@Composable
fun StudentProfileScreen(
  profile: UserProfile?,
  settings: InstitutionSettings,
  currentEmail: String,
  themeMode: AppThemeMode,
  isBusy: Boolean,
  enrollments: List<Enrollment> = emptyList(),
  onUpdateProfile: (UserProfile) -> Unit,
  onLinkLegacyNin: (String, () -> Unit) -> Unit = { _, _ -> },
  onThemeModeChange: (AppThemeMode) -> Unit,
  onNotify: (String) -> Unit,
  onSignOut: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()

  var editing by remember { mutableStateOf(false) }
  var showCamera by remember { mutableStateOf(false) }
  var showLegacyNinDialog by remember { mutableStateOf(false) }
  var legacyNinInput by remember { mutableStateOf("") }
  var legacyNinError by remember { mutableStateOf<String?>(null) }
  var fullName by remember(profile) { mutableStateOf(profile?.fullName ?: "") }
  var phone by remember(profile) { mutableStateOf(profile?.phoneNumber ?: "") }
  var whatsapp by remember(profile) { mutableStateOf(profile?.whatsappNumber ?: "") }
  var address by remember(profile) { mutableStateOf(profile?.residentialAddress ?: "") }
  var lga by remember(profile) { mutableStateOf(profile?.localGovernmentArea ?: "") }
  var academicStatus by remember(profile) { mutableStateOf(profile?.academicStatus ?: "") }
  var nextOfKin by remember(profile) { mutableStateOf(profile?.nextOfKin ?: "") }
  var nextOfKinRel by remember(profile) { mutableStateOf(profile?.nextOfKinRelationship ?: "") }
  var nextOfKinPhone by remember(profile) { mutableStateOf(profile?.nextOfKinPhone ?: "") }
  var passportBase64 by remember(profile) { mutableStateOf(profile?.passportPhotoBase64 ?: "") }

  val photoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null && profile != null) {
        scope.launch {
          val res = ImageCompressionUtil.validateAndCompressUri(context, uri, maxDimension = 380, quality = 70)
          if (res.base64 != null) {
            passportBase64 = res.base64
            onUpdateProfile(profile.copy(passportPhotoBase64 = res.base64))
          } else {
            onNotify(res.errorMessage ?: "Invalid photograph")
          }
        }
      }
    }

  if (showCamera && profile != null) {
    PassportCameraCaptureDialog(
      onPhotoAccepted = { base64 ->
        passportBase64 = base64
        onUpdateProfile(profile.copy(passportPhotoBase64 = base64))
        showCamera = false
      },
      onDismiss = { showCamera = false },
    )
  }

  if (showLegacyNinDialog && profile != null) {
    AlertDialog(
      onDismissRequest = { if (!isBusy) showLegacyNinDialog = false },
      title = { Text("Verify / Link 11-Digit NIN") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(
            "Link your 11-digit National Identification Number to secure your existing JY-COMPUTERS student account (${profile.studentIdNumber}). Your enrollments, payments, and progress remain completely unchanged.",
            style = MaterialTheme.typography.bodySmall,
          )
          OutlinedTextField(
            value = legacyNinInput,
            onValueChange = { raw ->
              legacyNinInput = raw.filter { it.isDigit() }.take(11)
              legacyNinError = null
            },
            label = { Text("11-Digit NIN *") },
            placeholder = { Text("Enter 11 digits") },
            supportingText = { Text("${legacyNinInput.length}/11 digits") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("legacy_nin_input"),
          )
          if (legacyNinError != null) {
            Text(
              legacyNinError!!,
              color = MaterialTheme.colorScheme.error,
              style = MaterialTheme.typography.bodySmall,
            )
          }
          Surface(
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              "NDPR Privacy Notice: Only a keyed cryptographic hash and last 4 masked digits are stored on JY-COMPUTERS servers.",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
              modifier = Modifier.padding(10.dp),
            )
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            val valid = JyCatalogDefaults.normalizeAndValidateNin(legacyNinInput)
            if (valid == null) {
              legacyNinError = "Enter a valid 11-digit NIN."
            } else {
              onLinkLegacyNin(valid) {
                legacyNinInput = ""
                showLegacyNinDialog = false
              }
            }
          },
          enabled = !isBusy,
          modifier = Modifier.testTag("legacy_nin_submit_button"),
        ) {
          Text(if (isBusy) "Verifying..." else "Link NIN")
        }
      },
      dismissButton = {
        TextButton(onClick = { showLegacyNinDialog = false }, enabled = !isBusy) {
          Text("Cancel")
        }
      },
    )
  }

  Column(
    modifier =
      Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("profile_screen"),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    JyGradientHeaderCard(
      title = profile?.fullName?.ifBlank { "Account Profile" } ?: "Account Profile",
      subtitle = "${profile?.studentIdNumber ?: "Administrator"} • $currentEmail",
      badgeText = (profile?.role ?: "USER").uppercase(),
      showOfficialLogo = true,
    ) {
      Spacer(modifier = Modifier.height(12.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        Base64Avatar(
          base64 = passportBase64,
          name = profile?.fullName ?: currentEmail,
          size = 64.dp,
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column {
          Text(
            profile?.selectedProgrammeTitle?.ifBlank { "JY-Computers Portal" } ?: "JY-Computers Portal",
            color = androidx.compose.ui.graphics.Color.White,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            "Approval: ${(profile?.approvalStatus ?: "approved").uppercase()} • Progress: ${profile?.courseProgressPercent ?: 0}%",
            style = MaterialTheme.typography.bodySmall,
            color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f),
          )
        }
      }
    }

    if (profile != null) {
      if (profile.role == "student" && !profile.ninVerified) {
        Card(
          modifier = Modifier.fillMaxWidth().testTag("legacy_nin_link_card"),
          shape = RoundedCornerShape(18.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Filled.Security, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                "One-Time NIN Verification Available",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
              )
            }
            Text(
              "Your legacy student account (${profile.studentIdNumber}) remains active. Link your 11-digit NIN once to bind unique national ID protection without affecting enrollments or payments.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Button(
              onClick = { showLegacyNinDialog = true },
              modifier = Modifier.fillMaxWidth().testTag("open_legacy_nin_button"),
            ) {
              Icon(Icons.Filled.Lock, contentDescription = null)
              Spacer(modifier = Modifier.width(6.dp))
              Text("Verify / Link 11-Digit NIN")
            }
          }
        }
      }

      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Personal Information", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { editing = !editing }) {
              Icon(Icons.Filled.Edit, contentDescription = null)
              Spacer(modifier = Modifier.width(4.dp))
              Text(if (editing) "Cancel" else "Edit")
            }
          }

          if (!editing) {
            ProfileFieldRow("Registration Number", profile.studentIdNumber)
            ProfileFieldRow(
              "NIN Verification",
              if (profile.ninVerified) "Verified (${JyCatalogDefaults.maskNinLast4(profile.ninLast4)})"
              else "Not Yet Linked (Legacy Account)",
            )
            ProfileFieldRow("Selected Course", "${profile.selectedProgrammeTitle} (${profile.trainingLevel})")
            ProfileFieldRow("Training Campus", profile.trainingLocation)
            ProfileFieldRow("Training Mode", profile.trainingMode)
            ProfileFieldRow("Training Session", profile.trainingSessionLabel.ifBlank { "Scheduled at Campus" })
            ProfileFieldRow(
              "Training Dates",
              "${profile.startDate.ifBlank { profile.registrationDate }} -> ${profile.expectedEndDate.ifBlank { "-" }}",
            )
            ProfileFieldRow(
              "Training Status",
              JyCatalogDefaults.formatTrainingStatusLabel(profile.trainingStatus),
            )
            ProfileFieldRow("Approval / Account Status", "${profile.approvalStatus.uppercase()} / ${profile.status.uppercase()}")
            ProfileFieldRow("Gender / DOB", "${profile.gender} • ${profile.dateOfBirth}")
            ProfileFieldRow(
              "Phone / WhatsApp",
              "${profile.phoneNumber}${if (profile.whatsappNumber.isNotBlank()) " / ${profile.whatsappNumber}" else ""}",
            )
            ProfileFieldRow("Address", profile.residentialAddress)
            ProfileFieldRow("State / LGA", "${profile.stateOfOrigin} / ${profile.localGovernmentArea}")
            if (profile.highestQualification.isNotBlank() || profile.academicStatus.isNotBlank()) {
              ProfileFieldRow(
                "Academic Background",
                listOf(profile.highestQualification, profile.academicStatus).filter { it.isNotBlank() }.joinToString(" • "),
              )
            }
            ProfileFieldRow(
              "Next of Kin",
              "${profile.nextOfKin}${if (profile.nextOfKinRelationship.isNotBlank()) " [${profile.nextOfKinRelationship}]" else ""} (${profile.nextOfKinPhone})",
            )
            if (profile.guardianName.isNotBlank()) {
              ProfileFieldRow("Guardian", "${profile.guardianName} (${profile.guardianPhone})")
            }
            ProfileFieldRow("Registration Date", profile.registrationDate)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(
                onClick = {
                  photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Upload Photo")
              }
              OutlinedButton(
                onClick = { showCamera = true },
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Filled.CameraAlt, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Camera")
              }
            }
            if (profile.role == "student") {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                  onClick = {
                    val pdf = ExportAndPdfUtil.generateStudentProfilePdf(context, profile, enrollments, settings)
                    ExportAndPdfUtil.printPdfFile(context, pdf, "JY-COMPUTERS Registration_${profile.studentIdNumber}")
                  },
                  modifier = Modifier.weight(1f).testTag("profile_print_reg_pdf"),
                ) {
                  Icon(Icons.Filled.Print, contentDescription = null)
                  Spacer(modifier = Modifier.width(4.dp))
                  Text("Print Sheet")
                }
                OutlinedButton(
                  onClick = {
                    val pdf = ExportAndPdfUtil.generateStudentProfilePdf(context, profile, enrollments, settings)
                    ExportAndPdfUtil.shareFile(context, pdf, "application/pdf", "Share Registration Confirmation Sheet")
                  },
                  modifier = Modifier.weight(1f).testTag("profile_share_reg_pdf"),
                ) {
                  Icon(Icons.Filled.PictureAsPdf, contentDescription = null)
                  Spacer(modifier = Modifier.width(4.dp))
                  Text("Share PDF")
                }
              }
            }
          } else {
            OutlinedTextField(value = fullName, onValueChange = { fullName = it }, label = { Text("Full Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone Number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = whatsapp, onValueChange = { whatsapp = it }, label = { Text("WhatsApp Number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Residential Address") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = lga, onValueChange = { lga = it }, label = { Text("Local Government Area") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = academicStatus, onValueChange = { academicStatus = it }, label = { Text("Academic Status") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = nextOfKin, onValueChange = { nextOfKin = it }, label = { Text("Next of Kin") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = nextOfKinRel, onValueChange = { nextOfKinRel = it }, label = { Text("Next of Kin Relationship") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = nextOfKinPhone, onValueChange = { nextOfKinPhone = it }, label = { Text("Next of Kin Phone") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(
              onClick = {
                onUpdateProfile(
                  profile.copy(
                    fullName = fullName,
                    phoneNumber = phone,
                    whatsappNumber = whatsapp,
                    residentialAddress = address,
                    localGovernmentArea = lga,
                    academicStatus = academicStatus,
                    nextOfKin = nextOfKin,
                    nextOfKinRelationship = nextOfKinRel,
                    nextOfKinPhone = nextOfKinPhone,
                    passportPhotoBase64 = passportBase64,
                  )
                )
                editing = false
              },
              enabled = !isBusy,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Icon(Icons.Filled.Save, contentDescription = null)
              Spacer(modifier = Modifier.width(6.dp))
              Text("Save Permitted Profile Changes")
            }
          }
        }
      }
    }

    AboutAndContactCard(settings = settings, onNotify = onNotify)

    Card(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(18.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Appearance & Theme", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          AppThemeMode.entries.forEach { mode ->
            FilterChip(
              selected = themeMode == mode,
              onClick = { onThemeModeChange(mode) },
              label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
            )
          }
        }
      }
    }

    OutlinedButton(
      onClick = onSignOut,
      modifier = Modifier.fillMaxWidth().height(52.dp).testTag("sign_out_button"),
    ) {
      Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
      Spacer(modifier = Modifier.width(8.dp))
      Text("Sign Out")
    }
  }
}

@Composable
fun AboutAndContactCard(
  settings: InstitutionSettings,
  onNotify: (String) -> Unit,
) {
  val institutionName = settings.institutionName.ifBlank { "JY-COMPUTERS" }
  val slogan = settings.slogan.ifBlank { JyCatalogDefaults.OFFICIAL_SLOGAN }
  val headOfficeAddress =
    settings.physicalAddress.ifBlank { JyCatalogDefaults.OFFICIAL_HEAD_OFFICE_ADDRESS }
  val branchOfficeAddress =
    settings.branchOfficeAddress.ifBlank { JyCatalogDefaults.OFFICIAL_BRANCH_OFFICE_ADDRESS }

  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Card(
      shape = RoundedCornerShape(18.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
      modifier = Modifier.fillMaxWidth().testTag("about_jy_card"),
    ) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            "About $institutionName",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
          )
        }
        Text(
          "$institutionName — $slogan",
          style = MaterialTheme.typography.bodySmall,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.primary,
        )
        Text(
          "An ICT training hub, hardware & software solutions center, and digital services provider serving students and clients across FCT Abuja and Nasarawa State.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.Top) {
          Icon(
            Icons.Filled.LocationOn,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 2.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              JyCatalogDefaults.OFFICIAL_HEAD_OFFICE_LABEL,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.primary,
            )
            Text(headOfficeAddress, style = MaterialTheme.typography.bodySmall)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
              JyCatalogDefaults.OFFICIAL_BRANCH_OFFICE_LABEL,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.primary,
            )
            Text(branchOfficeAddress, style = MaterialTheme.typography.bodySmall)
          }
        }
      }
    }
    OfficialContactCard(settings = settings, onNotify = onNotify)
    OfficialOpayBankCard(settings = settings, onCopied = onNotify)
  }
}

@Composable
private fun ProfileFieldRow(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value.ifBlank { "-" }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
  }
}

@Composable
fun AdminSettingsScreen(
  settings: InstitutionSettings,
  isBusy: Boolean,
  onSaveSettings: (InstitutionSettings) -> Unit,
  onSeedDefaults: () -> Unit,
  onOpenServices: () -> Unit = {},
  onRequireRelogin: () -> Unit = {},
  onNotify: (String) -> Unit,
) {
  var name by remember(settings) { mutableStateOf(settings.institutionName) }
  var motto by remember(settings) { mutableStateOf(settings.motto) }
  var slogan by remember(settings) { mutableStateOf(settings.slogan.ifBlank { JyCatalogDefaults.OFFICIAL_SLOGAN }) }
  var phone by remember(settings) { mutableStateOf(settings.contactPhone.ifBlank { JyCatalogDefaults.OFFICIAL_PRIMARY_PHONE }) }
  var altPhone by remember(settings) { mutableStateOf(settings.alternativePhone.ifBlank { JyCatalogDefaults.OFFICIAL_ALT_PHONE }) }
  var whatsapp by remember(settings) { mutableStateOf(settings.whatsappNumber.ifBlank { JyCatalogDefaults.OFFICIAL_PRIMARY_PHONE }) }
  var email by remember(settings) { mutableStateOf(settings.email.ifBlank { JyCatalogDefaults.OFFICIAL_EMAIL }) }
  var website by remember(settings) { mutableStateOf(settings.website.ifBlank { JyCatalogDefaults.OFFICIAL_WEBSITE }) }
  var address by remember(settings) {
    mutableStateOf(settings.physicalAddress.ifBlank { JyCatalogDefaults.OFFICIAL_HEAD_OFFICE_ADDRESS })
  }
  var branchAddress by remember(settings) {
    mutableStateOf(settings.branchOfficeAddress.ifBlank { JyCatalogDefaults.OFFICIAL_BRANCH_OFFICE_ADDRESS })
  }
  var opayBank by remember(settings) { mutableStateOf(settings.opayBankName.ifBlank { JyCatalogDefaults.OFFICIAL_OPAY_BANK }) }
  var opayAccName by remember(settings) { mutableStateOf(settings.opayAccountName.ifBlank { JyCatalogDefaults.OFFICIAL_OPAY_ACCOUNT_NAME }) }
  var opayAccNum by remember(settings) { mutableStateOf(settings.opayAccountNumber.ifBlank { JyCatalogDefaults.OFFICIAL_OPAY_ACCOUNT_NUMBER }) }
  var opayInstr by remember(settings) { mutableStateOf(settings.opayInstructions.ifBlank { JyCatalogDefaults.OFFICIAL_OPAY_INSTRUCTIONS }) }
  var onlineUrl by remember(settings) { mutableStateOf(settings.onlinePaymentUrl) }
  var paymentsEnabled by remember(settings) { mutableStateOf(settings.paymentsEnabled) }
  var allowPartial by remember(settings) { mutableStateOf(settings.allowPartialPayment) }
  var session by remember(settings) { mutableStateOf(settings.activeSession) }
  var sigName by remember(settings) { mutableStateOf(settings.signatoryName) }
  var sigTitle by remember(settings) { mutableStateOf(settings.signatoryTitle) }

  @Suppress("UNUSED_VARIABLE")
  val unusedRelogin = onRequireRelogin

  Column(
    modifier =
      Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("admin_settings_screen"),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    AboutAndContactCard(settings = settings, onNotify = onNotify)

    SectionHeader("Owner Administrator Security")
    Card(
      shape = RoundedCornerShape(16.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
      modifier = Modifier.fillMaxWidth().testTag("admin_security_status_card"),
    ) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Filled.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Spacer(modifier = Modifier.width(8.dp))
          Text("Exclusive Owner Authorization", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        ProfileFieldRow("Authorized Owner", JyCatalogDefaults.OWNER_ADMIN_EMAIL)
        ProfileFieldRow("Admin Phone", JyCatalogDefaults.OWNER_ADMIN_PHONE_LOCAL)
        ProfileFieldRow("Pinned UID", JyCatalogDefaults.SINGLE_ADMIN_UID)
        ProfileFieldRow("Required Claims", "jySingleAdmin=true, role=admin")
        ProfileFieldRow("Sign-In Method", "Phone OTP / Password + Firebase Custom Token")
      }
    }

    SectionHeader("Institution & Official Contact Details")
    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Institution Name") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = slogan, onValueChange = { slogan = it }, label = { Text("Business Slogan") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = motto, onValueChange = { motto = it }, label = { Text("Motto / Tagline") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Primary Contact Number (Calls & WhatsApp)") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = altPhone, onValueChange = { altPhone = it }, label = { Text("Alternative Contact Number (Calls)") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = whatsapp, onValueChange = { whatsapp = it }, label = { Text("WhatsApp Contact Number") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Official Email") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = website, onValueChange = { website = it }, label = { Text("Official Website") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(
      value = address,
      onValueChange = { address = it },
      label = { Text("Head Office Address – FCT Abuja") },
      modifier = Modifier.fillMaxWidth().testTag("admin_head_office_address_input"),
    )
    OutlinedTextField(
      value = branchAddress,
      onValueChange = { branchAddress = it },
      label = { Text("Branch Office Address – Nasarawa State") },
      modifier = Modifier.fillMaxWidth().testTag("admin_branch_address_input"),
    )
    OutlinedTextField(value = session, onValueChange = { session = it }, label = { Text("Active Academic Session") }, modifier = Modifier.fillMaxWidth())

    SectionHeader("Central Business Payment Settings")
    OutlinedTextField(value = opayBank, onValueChange = { opayBank = it }, label = { Text("Bank Name") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = opayAccName, onValueChange = { opayAccName = it }, label = { Text("Account Name") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = opayAccNum, onValueChange = { opayAccNum = it }, label = { Text("Account Number") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = opayInstr, onValueChange = { opayInstr = it }, label = { Text("Payment Instructions") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = onlineUrl, onValueChange = { onlineUrl = it }, label = { Text("Online Checkout URL (Optional Public Link)") }, modifier = Modifier.fillMaxWidth())

    Card(
      shape = RoundedCornerShape(14.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Enable App Payments", fontWeight = FontWeight.SemiBold)
            Text("Allow customers & students to submit payments in app", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Switch(checked = paymentsEnabled, onCheckedChange = { paymentsEnabled = it })
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Allow Partial Payments", fontWeight = FontWeight.SemiBold)
            Text("Permit instalment payments where allowed by the service", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Switch(checked = allowPartial, onCheckedChange = { allowPartial = it })
        }
        OutlinedButton(onClick = onOpenServices, modifier = Modifier.fillMaxWidth()) {
          Icon(Icons.Filled.Storefront, contentDescription = null)
          Spacer(modifier = Modifier.width(6.dp))
          Text("Manage Service Fees & Payment Toggles")
        }
      }
    }

    SectionHeader("Certificate Signatory")
    OutlinedTextField(value = sigName, onValueChange = { sigName = it }, label = { Text("Authorized Signatory Name") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = sigTitle, onValueChange = { sigTitle = it }, label = { Text("Signatory Title") }, modifier = Modifier.fillMaxWidth())

    Button(
      onClick = {
        onSaveSettings(
          settings.copy(
            institutionName = name,
            motto = motto,
            slogan = slogan,
            contactPhone = phone,
            alternativePhone = altPhone,
            whatsappNumber = whatsapp,
            email = email,
            website = website,
            physicalAddress = address,
            branchOfficeAddress = branchAddress,
            opayBankName = opayBank,
            opayAccountName = opayAccName,
            opayAccountNumber = opayAccNum,
            opayInstructions = opayInstr,
            onlinePaymentUrl = onlineUrl,
            paymentsEnabled = paymentsEnabled,
            allowPartialPayment = allowPartial,
            activeSession = session,
            signatoryName = sigName,
            signatoryTitle = sigTitle,
          )
        )
      },
      enabled = !isBusy,
      modifier = Modifier.fillMaxWidth().height(52.dp).testTag("save_admin_settings_button"),
    ) {
      Icon(Icons.Filled.Save, contentDescription = null)
      Spacer(modifier = Modifier.width(8.dp))
      Text("Save Institutional & Payment Settings")
    }

    OutlinedButton(
      onClick = onSeedDefaults,
      enabled = !isBusy,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Icon(Icons.Filled.Settings, contentDescription = null)
      Spacer(modifier = Modifier.width(8.dp))
      Text("Initialize Default Programmes, Services & Chat")
    }
    Spacer(modifier = Modifier.height(24.dp))
  }
}

@Composable
fun ReportsAndAnalyticsScreen(
  settings: InstitutionSettings,
  allUsers: List<UserProfile>,
  enrollments: List<Enrollment>,
  payments: List<Payment>,
  serviceRequests: List<ServiceRequest> = emptyList(),
  attendance: List<AttendanceRecord>,
  results: List<AcademicResult>,
  certificates: List<Certificate>,
  trainingSessions: List<TrainingSessionConfig> = emptyList(),
  onNotify: (String) -> Unit = {},
) {
  val context = LocalContext.current
  val reportTypes =
    listOf(
      "Student Registration",
      "Active Students",
      "Graduated Students",
      "Training Schedules & Shifts",
      "Course Enrolment",
      "Service Requests & Invoices",
      "Revenue by Service Category",
      "Payment Records",
      "Outstanding Balances",
      "Attendance Report",
      "Academic Performance",
    )
  val periodFilters = listOf("All Time", "Daily", "Weekly", "Monthly", "Annual")
  var selectedReport by remember { mutableStateOf(reportTypes.first()) }
  var selectedPeriod by remember { mutableStateOf("All Time") }

  val nowMs = remember { System.currentTimeMillis() }
  fun inSelectedPeriod(tsSeconds: Long?): Boolean {
    if (selectedPeriod == "All Time" || tsSeconds == null) return true
    val ageMs = nowMs - (tsSeconds * 1000L)
    return when (selectedPeriod) {
      "Daily" -> ageMs <= 24L * 3600L * 1000L
      "Weekly" -> ageMs <= 7L * 24L * 3600L * 1000L
      "Monthly" -> ageMs <= 30L * 24L * 3600L * 1000L
      "Annual" -> ageMs <= 365L * 24L * 3600L * 1000L
      else -> true
    }
  }

  val students = remember(allUsers) { allUsers.filter { it.role == "student" || it.studentIdNumber.isNotBlank() } }

  val (headers, rows) =
    remember(selectedReport, selectedPeriod, students, enrollments, payments, serviceRequests, attendance, results, certificates, trainingSessions) {
      when (selectedReport) {
        "Student Registration" ->
          listOf("Reg No", "Full Name", "Course", "Campus", "Approval") to
            students.filter { inSelectedPeriod(it.createdAt?.seconds) }.map {
              listOf(it.studentIdNumber, it.fullName, it.selectedProgrammeTitle, it.trainingLocation, it.approvalStatus)
            }
        "Active Students" ->
          listOf("Reg No", "Full Name", "Course", "Progress", "Phone") to
            students.filter { it.status == "active" && inSelectedPeriod(it.createdAt?.seconds) }.map {
              listOf(it.studentIdNumber, it.fullName, it.selectedProgrammeTitle, "${it.courseProgressPercent}%", it.phoneNumber)
            }
        "Graduated Students" ->
          listOf("Reg No", "Full Name", "Course", "End Date", "Status") to
            students.filter { (it.status == "graduated" || it.trainingStatus == "completed") && inSelectedPeriod(it.createdAt?.seconds) }.map {
              listOf(it.studentIdNumber, it.fullName, it.selectedProgrammeTitle, it.expectedEndDate.ifBlank { it.registrationDate }, it.trainingStatus)
            }
        "Training Schedules & Shifts" ->
          listOf("Student", "Campus", "Session", "Dates", "Status") to
            students.filter { inSelectedPeriod(it.createdAt?.seconds) }.map {
              listOf(
                it.fullName,
                it.trainingLocation,
                it.trainingSessionLabel.ifBlank { "-" },
                "${it.startDate.ifBlank { "-" }}->${it.expectedEndDate.ifBlank { "-" }}",
                JyCatalogDefaults.formatTrainingStatusLabel(it.trainingStatus),
              )
            }
        "Course Enrolment" ->
          listOf("Student", "Course", "Campus", "Status") to
            enrollments.filter { inSelectedPeriod(it.createdAt?.seconds) }.map {
              listOf(it.studentName, it.programmeTitle, it.trainingLocation, it.status)
            }
        "Service Requests & Invoices" ->
          listOf("Invoice", "Client", "Service", "Status", "Balance") to
            serviceRequests.filter { inSelectedPeriod(it.createdAt?.seconds) }.map {
              listOf(
                it.invoiceNumber,
                it.customerName,
                it.serviceTitle,
                it.paymentStatus,
                JyCatalogDefaults.formatNaira(it.outstandingNaira),
              )
            }
        "Revenue by Service Category" -> {
          val approved = payments.filter { it.status == "approved" && inSelectedPeriod(it.createdAt?.seconds) }
          listOf("Category", "Confirmed", "Revenue") to
            JyCatalogDefaults.SERVICE_CATEGORIES.map { cat ->
              val catPays = approved.filter { it.serviceCategory.equals(cat, ignoreCase = true) }
              listOf(
                cat,
                catPays.size.toString(),
                JyCatalogDefaults.formatNaira(catPays.sumOf { it.amountNaira }),
              )
            }
        }
        "Payment Records" ->
          listOf("Reference", "Client", "Service", "Amount", "Status") to
            payments.filter { inSelectedPeriod(it.createdAt?.seconds) }.map {
              listOf(it.reference, it.studentName, it.programmeTitle, JyCatalogDefaults.formatNaira(it.amountNaira), it.status)
            }
        "Outstanding Balances" ->
          listOf("Customer", "Item", "Fee", "Balance") to
            (
              enrollments
                .filter { it.outstandingNaira > 0 && inSelectedPeriod(it.createdAt?.seconds) }
                .map {
                  listOf(
                    it.studentName,
                    it.programmeTitle,
                    JyCatalogDefaults.formatNaira(it.totalFeeNaira),
                    JyCatalogDefaults.formatNaira(it.outstandingNaira),
                  )
                } +
                serviceRequests
                  .filter { it.outstandingNaira > 0 && inSelectedPeriod(it.createdAt?.seconds) }
                  .map {
                    listOf(
                      it.customerName,
                      it.serviceTitle,
                      JyCatalogDefaults.formatNaira(it.totalFeeNaira),
                      JyCatalogDefaults.formatNaira(it.outstandingNaira),
                    )
                  }
              )
        "Attendance Report" ->
          listOf("Date", "Student", "Course", "Status") to
            attendance.filter { inSelectedPeriod(it.createdAt?.seconds) }.map {
              listOf(it.dateKey, it.studentName, it.programmeTitle, it.status)
            }
        else ->
          listOf("Student", "Course", "Score", "Grade") to
            results.filter { inSelectedPeriod(it.createdAt?.seconds) }.map {
              listOf(it.studentName, it.programmeTitle, "${it.totalScore}/100", it.grade)
            }
      }
    }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("reports_screen"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      JyGradientHeaderCard(
        title = "Reports & Data Export",
        subtitle = "$selectedReport • $selectedPeriod Filter",
        badgeText = "${rows.size} Rows",
        showOfficialLogo = true,
      )
    }

    item {
      LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(reportTypes) { rt ->
          FilterChip(
            selected = selectedReport == rt,
            onClick = { selectedReport = rt },
            label = { Text(rt) },
          )
        }
      }
      Spacer(modifier = Modifier.height(6.dp))
      LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(periodFilters) { p ->
          FilterChip(
            selected = selectedPeriod == p,
            onClick = { selectedPeriod = p },
            label = { Text(p) },
          )
        }
      }
    }

    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
          onClick = {
            val file = ExportAndPdfUtil.generateReportPdf(context, "$selectedReport ($selectedPeriod)", headers, rows, settings)
            ExportAndPdfUtil.printPdfFile(context, file, "JY-COMPUTERS $selectedReport")
          },
          modifier = Modifier.weight(1f).testTag("export_pdf_button"),
        ) {
          Icon(Icons.Filled.Print, contentDescription = null)
          Spacer(modifier = Modifier.width(4.dp))
          Text("Print")
        }
        OutlinedButton(
          onClick = {
            val file = ExportAndPdfUtil.generateReportPdf(context, "$selectedReport ($selectedPeriod)", headers, rows, settings)
            ExportAndPdfUtil.shareFile(context, file, "application/pdf", "Share $selectedReport PDF")
          },
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.Filled.PictureAsPdf, contentDescription = null)
          Spacer(modifier = Modifier.width(4.dp))
          Text("PDF")
        }
        OutlinedButton(
          onClick = {
            val file = ExportAndPdfUtil.generateCsvReport(context, "${selectedReport}_$selectedPeriod", headers, rows)
            ExportAndPdfUtil.shareFile(context, file, "text/csv", "Download $selectedReport Excel/CSV")
          },
          modifier = Modifier.weight(1f).testTag("export_csv_button"),
        ) {
          Icon(Icons.Filled.TableChart, contentDescription = null)
          Spacer(modifier = Modifier.width(4.dp))
          Text("CSV")
        }
      }
    }

    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
      ) {
        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
          headers.forEach { h ->
            Text(
              h,
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.Bold,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    }

    items(rows) { row ->
      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      ) {
        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
          row.forEach { cell ->
            Text(
              cell.ifBlank { "-" },
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    }

    item {
      JyBusinessFooter(settings = settings, onNotify = onNotify)
    }
  }
}
