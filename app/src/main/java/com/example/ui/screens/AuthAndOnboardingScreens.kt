package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import com.example.data.model.Enrollment
import com.example.data.model.InstitutionSettings
import com.example.data.model.JyCatalogDefaults
import com.example.data.model.Programme
import com.example.data.model.StudentRegistrationDraft
import com.example.data.model.StudentRegistrationSubmission
import com.example.data.model.TrainingSessionConfig
import com.example.data.remote.AdminAuthClient
import com.example.data.remote.AdminAuthResult
import com.example.data.remote.GoogleAuthHelper
import com.example.data.remote.PhoneOtpSendResult
import com.example.ui.components.JyBusinessFooter
import com.example.ui.components.OfficialContactCard
import com.example.ui.components.OfficialJyLogoBadge
import com.example.ui.components.OfficialOpayBankCard
import com.example.ui.components.PassportCameraCaptureDialog
import com.example.ui.components.StatusPill
import com.example.ui.theme.JyCrimson
import com.example.ui.theme.JyCrimsonContainer
import com.example.ui.theme.JyDeepNavy
import com.example.ui.theme.JyEmerald
import com.example.ui.theme.JyEmeraldContainer
import com.example.ui.theme.JyGold
import com.example.ui.theme.JyGoldContainer
import com.example.ui.theme.JyRoyalBlue
import com.example.util.ImageCompressionUtil
import com.google.firebase.auth.PhoneAuthProvider
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private tailrec fun Context.findActivity(): Activity? =
  when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
  }

@Composable
fun SplashScreen(onFinished: () -> Unit) {
  var visible by remember { mutableStateOf(false) }
  val alpha by animateFloatAsState(
    targetValue = if (visible) 1f else 0f,
    animationSpec = tween(550),
    label = "splash",
  )
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager = remember { CredentialManager.create(context) }

  LaunchedEffect(Unit) {
    visible = true
    var settled = false
    GoogleAuthHelper.attemptAutoSignIn(
      context = context,
      credentialManager = credentialManager,
      scope = scope,
      onAuthSuccess = { settled = true },
      onUnauthenticated = { settled = true },
    )
    delay(1100)
    if (!settled) {
      delay(300)
    }
    onFinished()
  }

  Box(
    modifier =
      Modifier.fillMaxSize()
        .background(Brush.verticalGradient(listOf(JyDeepNavy, JyRoyalBlue)))
        .statusBarsPadding()
        .navigationBarsPadding(),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.alpha(alpha).padding(32.dp),
    ) {
      OfficialJyLogoBadge(size = 144.dp, cornerRadius = 24.dp)
      Spacer(modifier = Modifier.height(24.dp))
      Text(
        text = "JY-COMPUTERS",
        style = MaterialTheme.typography.displaySmall,
        color = Color.White,
        fontWeight = FontWeight.Bold,
      )
      Spacer(modifier = Modifier.height(6.dp))
      Text(
        text = JyCatalogDefaults.OFFICIAL_SLOGAN,
        style = MaterialTheme.typography.labelLarge,
        color = Color.White.copy(alpha = 0.90f),
        textAlign = TextAlign.Center,
      )
      Spacer(modifier = Modifier.height(28.dp))
      CircularProgressIndicator(
        color = Color.White,
        strokeWidth = 3.dp,
        modifier = Modifier.size(30.dp),
      )
    }
  }
}

@Composable
fun WelcomeScreen(
  onContinueToLogin: () -> Unit,
  onOpenRecovery: () -> Unit,
) {
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }
  val defaultSettings = remember { InstitutionSettings() }

  Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
    Column(
      modifier =
        Modifier.fillMaxSize()
          .background(MaterialTheme.colorScheme.background)
          .padding(padding)
          .verticalScroll(rememberScrollState())
          .statusBarsPadding()
          .navigationBarsPadding()
          .padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Column(modifier = Modifier.widthIn(max = 560.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.fillMaxWidth(),
        ) {
          OfficialJyLogoBadge(size = 56.dp, cornerRadius = 12.dp)
          Spacer(modifier = Modifier.width(12.dp))
          Column {
            Text(
              "JY-COMPUTERS",
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.primary,
            )
            Text(
              JyCatalogDefaults.OFFICIAL_SLOGAN,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Card(
          shape = RoundedCornerShape(24.dp),
          elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Image(
            painter = painterResource(id = R.drawable.img_welcome_hero),
            contentDescription = "JY-Computers students collaborating in computer lab",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().height(210.dp),
          )
        }

        Spacer(modifier = Modifier.height(24.dp))
        Text(
          text = "Your Complete Digital Campus & ICT Hub",
          style = MaterialTheme.typography.headlineMedium,
          fontWeight = FontWeight.Bold,
          textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
          text =
            "Register for certified computer training programmes, book IT, Web, Repairs, Cyber Café, NYSC, CAC & printing services, and pay directly via OPay or Bank Transfer.",
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(20.dp))

        val highlights =
          listOf(
            Triple(Icons.Filled.School, "Certified IT & Repair Courses", "Basic, Certificate, Diploma, Coding & Hardware"),
            Triple(Icons.Filled.Payments, "Official OPay Business Account", "OPay • Jy-computers • 6118366524 • All Services"),
            Triple(Icons.Filled.MenuBook, "ICT, Web, NYSC, CAC & Printing", "Instant invoices & confirmed PDF receipts"),
            Triple(
              Icons.Filled.LocationOn,
              "Abuja Head Office & Nasarawa Branch",
              "Head Office: Jikwoyi Phase 3 Ext., Abuja • Branch: Old Dagbadna, Karu, Nasarawa State",
            ),
          )
        highlights.forEach { (icon, title, desc) ->
          Card(
            modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Box(
                modifier =
                  Modifier.size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
              ) {
                Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.primary)
              }
              Spacer(modifier = Modifier.width(12.dp))
              Column {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                  desc,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(20.dp))
        Button(
          onClick = onContinueToLogin,
          modifier = Modifier.fillMaxWidth().height(54.dp).testTag("welcome_continue_button"),
          shape = RoundedCornerShape(16.dp),
        ) {
          Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null)
          Spacer(modifier = Modifier.width(8.dp))
          Text("Sign In to JY-Computers Portal", style = MaterialTheme.typography.labelLarge)
        }
        Spacer(modifier = Modifier.height(8.dp))
        TextButton(
          onClick = onOpenRecovery,
          modifier = Modifier.testTag("welcome_recovery_button"),
        ) {
          Icon(Icons.Filled.HelpOutline, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Need help accessing your account?")
        }
        Spacer(modifier = Modifier.height(12.dp))
        OfficialContactCard(
          settings = defaultSettings,
          onNotify = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
        )
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
  onBack: () -> Unit,
  onOpenRecovery: () -> Unit,
  onAuthSuccess: () -> Unit,
) {
  BackHandler(onBack = onBack)
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager = remember { CredentialManager.create(context) }
  var selectedPortalTab by remember { mutableIntStateOf(0) } // 0 = Student Login, 1 = Administrator Login
  var isLoading by remember { mutableStateOf(false) }
  var errorMsg by remember { mutableStateOf<String?>(null) }
  var infoMsg by remember { mutableStateOf<String?>(null) }
  var adminPhoneNumber by remember { mutableStateOf("") }
  var adminVerificationMode by remember { mutableIntStateOf(0) } // 0 = SMS OTP, 1 = Owner Password
  var adminPassword by remember { mutableStateOf("") }
  var showAdminPassword by remember { mutableStateOf(false) }
  var otpCode by remember { mutableStateOf("") }
  var otpVerificationId by remember { mutableStateOf<String?>(null) }
  var otpResendToken by remember { mutableStateOf<PhoneAuthProvider.ForceResendingToken?>(null) }

  fun handleAdminAuthResult(result: AdminAuthResult) {
    isLoading = false
    when (result) {
      is AdminAuthResult.Success -> {
        adminPassword = ""
        otpCode = ""
        otpVerificationId = null
        otpResendToken = null
        onAuthSuccess()
      }
      is AdminAuthResult.SetupRequired -> errorMsg = result.message
      is AdminAuthResult.ServiceUnavailable -> errorMsg = result.message
      is AdminAuthResult.LockedOut -> errorMsg = result.message
      is AdminAuthResult.Failed -> errorMsg = result.message
    }
  }

  fun requestAdminSmsOtp(forceResend: Boolean = false) {
    errorMsg = null
    infoMsg = null
    isLoading = true
    scope.launch {
      when (
        val sendResult =
          AdminAuthClient.requestOwnerPhoneOtp(
            phoneNumber = adminPhoneNumber,
            activity = context.findActivity(),
            resendToken = if (forceResend) otpResendToken else null,
          )
      ) {
        is PhoneOtpSendResult.CodeSent -> {
          otpVerificationId = sendResult.verificationId
          otpResendToken = sendResult.resendToken
          isLoading = false
          infoMsg = "Verification code sent to your authorized phone number."
        }
        is PhoneOtpSendResult.AutoVerifiedCredential -> {
          infoMsg = "Phone verified automatically. Completing administrator sign-in..."
          val loginRes =
            AdminAuthClient.verifyPhoneCredentialAndLogin(
              phoneNumber = adminPhoneNumber,
              credential = sendResult.credential,
            )
          handleAdminAuthResult(loginRes)
        }
        is PhoneOtpSendResult.Failed -> {
          isLoading = false
          errorMsg = sendResult.message
        }
      }
    }
  }

  fun submitAdminOtpVerification() {
    val verificationId = otpVerificationId ?: run {
      errorMsg = "Request an SMS verification code first."
      return
    }
    errorMsg = null
    infoMsg = null
    isLoading = true
    scope.launch {
      val loginRes =
        AdminAuthClient.verifyPhoneOtpAndLogin(
          phoneNumber = adminPhoneNumber,
          verificationId = verificationId,
          smsCode = otpCode,
        )
      handleAdminAuthResult(loginRes)
    }
  }

  fun submitAdminPasswordLogin() {
    errorMsg = null
    infoMsg = null
    isLoading = true
    scope.launch {
      val result =
        AdminAuthClient.loginWithPhoneAndPassword(
          phoneNumber = adminPhoneNumber,
          password = adminPassword,
        )
      handleAdminAuthResult(result)
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Text(if (selectedPortalTab == 1) "Administrator Login" else "Student Portal Login")
        },
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.testTag("login_back_button")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
      )
    }
  ) { padding ->
    Box(
      modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
      contentAlignment = Alignment.Center,
    ) {
      Column(
        modifier = Modifier.widthIn(max = 480.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        OfficialJyLogoBadge(size = 104.dp, cornerRadius = 20.dp)
        Spacer(modifier = Modifier.height(10.dp))
        Text(
          JyCatalogDefaults.OFFICIAL_SLOGAN,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
          fontWeight = FontWeight.SemiBold,
          textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
          if (selectedPortalTab == 1) "Administrator Login" else "Student Sign In",
          style = MaterialTheme.typography.headlineMedium,
          fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          if (selectedPortalTab == 1) {
            "Restricted exclusively to the single JY-COMPUTERS Owner Administrator."
          } else {
            "Sign in with your Google account to access the Student Portal, courses, payments, and services."
          },
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(16.dp))

        TabRow(selectedTabIndex = selectedPortalTab) {
          Tab(
            selected = selectedPortalTab == 0,
            onClick = {
              selectedPortalTab = 0
              errorMsg = null
              infoMsg = null
            },
            text = { Text("Student Login") },
            icon = { Icon(Icons.Filled.School, contentDescription = null) },
            modifier = Modifier.testTag("tab_student_login"),
          )
          Tab(
            selected = selectedPortalTab == 1,
            onClick = {
              selectedPortalTab = 1
              errorMsg = null
              infoMsg = null
            },
            text = { Text("Administrator Login") },
            icon = { Icon(Icons.Filled.AdminPanelSettings, contentDescription = null) },
            modifier = Modifier.testTag("tab_admin_login"),
          )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Card(
          shape = RoundedCornerShape(20.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                Icons.Filled.Security,
                contentDescription = "Protected authentication",
                tint = MaterialTheme.colorScheme.primary,
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                if (selectedPortalTab == 1) "Owner Administrator Credentials"
                else "Student & Enrolment Access",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
              )
            }
            Spacer(modifier = Modifier.height(8.dp))

            if (selectedPortalTab == 0) {
              Text(
                "Sign in to access your Student Dashboard, course registration, OPay tuition details, or complete new student registration. Student Google accounts never grant administrator privileges.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
              )
              Spacer(modifier = Modifier.height(20.dp))

              Button(
                onClick = {
                  errorMsg = null
                  infoMsg = null
                  isLoading = true
                  GoogleAuthHelper.onGoogleSignInClicked(
                    context = context,
                    credentialManager = credentialManager,
                    scope = scope,
                    onAuthSuccess = {
                      isLoading = false
                      onAuthSuccess()
                    },
                    onAuthError = { msg ->
                      isLoading = false
                      errorMsg = msg
                    },
                    onAuthCancelled = {
                      isLoading = false
                      errorMsg = "Sign-in was cancelled. Please select a Google account to continue."
                    },
                  )
                },
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth().height(54.dp).testTag("google_sign_in_button"),
                shape = RoundedCornerShape(14.dp),
              ) {
                if (isLoading) {
                  CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp,
                  )
                  Spacer(modifier = Modifier.width(10.dp))
                  Text("Signing in...")
                } else {
                  Text("Student Sign In with Google", style = MaterialTheme.typography.labelLarge)
                }
              }
            } else {
              Text(
                "Enter your authorized owner administrator phone number and complete SMS OTP or password verification. Public administrator sign-up is permanently disabled.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
              )
              Spacer(modifier = Modifier.height(16.dp))

              OutlinedTextField(
                value = adminPhoneNumber,
                onValueChange = {
                  adminPhoneNumber = it
                  errorMsg = null
                },
                label = { Text("Administrator Phone Number") },
                placeholder = { Text("07031677024 or +2347031677024") },
                leadingIcon = { Icon(Icons.Filled.Phone, contentDescription = null) },
                singleLine = true,
                enabled = !isLoading,
                keyboardOptions =
                  KeyboardOptions(
                    keyboardType = KeyboardType.Phone,
                    imeAction = ImeAction.Next,
                  ),
                modifier = Modifier.fillMaxWidth().testTag("admin_phone_input"),
              )
              Spacer(modifier = Modifier.height(12.dp))

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                FilterChip(
                  selected = adminVerificationMode == 0,
                  onClick = {
                    adminVerificationMode = 0
                    errorMsg = null
                  },
                  label = { Text("SMS OTP") },
                  leadingIcon = { Icon(Icons.Filled.Sms, contentDescription = null, modifier = Modifier.size(16.dp)) },
                  enabled = !isLoading,
                  modifier = Modifier.weight(1f).testTag("admin_mode_otp_chip"),
                )
                FilterChip(
                  selected = adminVerificationMode == 1,
                  onClick = {
                    adminVerificationMode = 1
                    errorMsg = null
                    infoMsg = null
                  },
                  label = { Text("Owner Password") },
                  leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp)) },
                  enabled = !isLoading,
                  modifier = Modifier.weight(1f).testTag("admin_mode_password_chip"),
                )
              }
              Spacer(modifier = Modifier.height(12.dp))

              if (adminVerificationMode == 0) {
                if (otpVerificationId != null) {
                  OutlinedTextField(
                    value = otpCode,
                    onValueChange = { next ->
                      otpCode = next.filter { it.isDigit() }.take(8)
                      errorMsg = null
                    },
                    label = { Text("SMS Verification Code (OTP)") },
                    placeholder = { Text("Enter 6-digit code") },
                    leadingIcon = { Icon(Icons.Filled.Sms, contentDescription = null) },
                    singleLine = true,
                    enabled = !isLoading,
                    keyboardOptions =
                      KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done,
                      ),
                    keyboardActions =
                      KeyboardActions(onDone = { if (!isLoading) submitAdminOtpVerification() }),
                    modifier = Modifier.fillMaxWidth().testTag("admin_otp_input"),
                  )
                  Spacer(modifier = Modifier.height(14.dp))

                  Button(
                    onClick = { submitAdminOtpVerification() },
                    enabled = !isLoading,
                    modifier =
                      Modifier.fillMaxWidth().height(54.dp).testTag("admin_verify_otp_button"),
                    shape = RoundedCornerShape(14.dp),
                  ) {
                    if (isLoading) {
                      CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp,
                      )
                      Spacer(modifier = Modifier.width(10.dp))
                      Text("Verifying OTP...")
                    } else {
                      Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null)
                      Spacer(modifier = Modifier.width(8.dp))
                      Text("Verify OTP & Sign In", style = MaterialTheme.typography.labelLarge)
                    }
                  }
                  Spacer(modifier = Modifier.height(6.dp))
                  TextButton(
                    onClick = { requestAdminSmsOtp(forceResend = true) },
                    enabled = !isLoading,
                    modifier = Modifier.testTag("admin_resend_otp_button"),
                  ) {
                    Text("Resend SMS Verification Code")
                  }
                } else {
                  Button(
                    onClick = { requestAdminSmsOtp(forceResend = false) },
                    enabled = !isLoading,
                    modifier =
                      Modifier.fillMaxWidth().height(54.dp).testTag("admin_send_otp_button"),
                    shape = RoundedCornerShape(14.dp),
                  ) {
                    if (isLoading) {
                      CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp,
                      )
                      Spacer(modifier = Modifier.width(10.dp))
                      Text("Sending OTP...")
                    } else {
                      Icon(Icons.Filled.Sms, contentDescription = null)
                      Spacer(modifier = Modifier.width(8.dp))
                      Text("Send SMS Verification Code", style = MaterialTheme.typography.labelLarge)
                    }
                  }
                }
              } else {
                OutlinedTextField(
                  value = adminPassword,
                  onValueChange = {
                    adminPassword = it
                    errorMsg = null
                  },
                  label = { Text("Owner Administrator Password") },
                  placeholder = { Text("Enter owner password") },
                  leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                  trailingIcon = {
                    IconButton(
                      onClick = { showAdminPassword = !showAdminPassword },
                      modifier = Modifier.testTag("admin_password_toggle"),
                    ) {
                      Icon(
                        imageVector =
                          if (showAdminPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription =
                          if (showAdminPassword) "Hide password" else "Show password",
                      )
                    }
                  },
                  singleLine = true,
                  enabled = !isLoading,
                  visualTransformation =
                    if (showAdminPassword) VisualTransformation.None else PasswordVisualTransformation(),
                  keyboardOptions =
                    KeyboardOptions(
                      keyboardType = KeyboardType.Password,
                      imeAction = ImeAction.Done,
                    ),
                  keyboardActions =
                    KeyboardActions(onDone = { if (!isLoading) submitAdminPasswordLogin() }),
                  modifier = Modifier.fillMaxWidth().testTag("admin_password_input"),
                )
                Spacer(modifier = Modifier.height(18.dp))

                Button(
                  onClick = { submitAdminPasswordLogin() },
                  enabled = !isLoading,
                  modifier =
                    Modifier.fillMaxWidth().height(54.dp).testTag("admin_login_submit_button"),
                  shape = RoundedCornerShape(14.dp),
                ) {
                  if (isLoading) {
                    CircularProgressIndicator(
                      modifier = Modifier.size(22.dp),
                      color = MaterialTheme.colorScheme.onPrimary,
                      strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Signing In...")
                  } else {
                    Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Sign In", style = MaterialTheme.typography.labelLarge)
                  }
                }
              }
            }

            if (infoMsg != null) {
              Spacer(modifier = Modifier.height(14.dp))
              Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().testTag("admin_login_info_banner"),
              ) {
                Text(
                  text = infoMsg!!,
                  color = MaterialTheme.colorScheme.onPrimaryContainer,
                  style = MaterialTheme.typography.bodySmall,
                  modifier = Modifier.padding(12.dp),
                )
              }
            }

            if (errorMsg != null) {
              Spacer(modifier = Modifier.height(14.dp))
              Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().testTag("admin_login_error_banner"),
              ) {
                Text(
                  text = errorMsg!!,
                  color = MaterialTheme.colorScheme.onErrorContainer,
                  style = MaterialTheme.typography.bodySmall,
                  modifier = Modifier.padding(12.dp),
                )
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(16.dp))
        TextButton(
          onClick = onOpenRecovery,
          modifier = Modifier.testTag("login_recovery_link"),
        ) {
          Text("Forgot Password / Owner Access Help")
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountRecoveryScreen(onBack: () -> Unit) {
  BackHandler(onBack = onBack)
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager = remember { CredentialManager.create(context) }
  val snackbarHostState = remember { SnackbarHostState() }
  val defaultSettings = remember { InstitutionSettings() }

  var newPassword by remember { mutableStateOf("") }
  var confirmPassword by remember { mutableStateOf("") }
  var recoveryKey by remember { mutableStateOf("") }
  var showPasswords by remember { mutableStateOf(false) }
  var isBusy by remember { mutableStateOf(false) }
  var statusMessage by remember { mutableStateOf<String?>(null) }
  var errorMessage by remember { mutableStateOf<String?>(null) }
  var generatedRecoveryKey by remember { mutableStateOf<String?>(null) }

  fun validatePasswordsLocally(): Boolean {
    if (newPassword.length < 10) {
      errorMessage = "Password must be at least 10 characters with uppercase, lowercase, number, and symbol."
      return false
    }
    if (newPassword != confirmPassword) {
      errorMessage = "New password and confirmation do not match."
      return false
    }
    return true
  }

  Scaffold(
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      TopAppBar(
        title = { Text("Account & Password Recovery") },
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.testTag("recovery_back_button")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
      )
    },
  ) { padding ->
    Column(
      modifier =
        Modifier.fillMaxSize()
          .padding(padding)
          .verticalScroll(rememberScrollState())
          .padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Column(modifier = Modifier.widthIn(max = 520.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        OfficialJyLogoBadge(size = 84.dp)
        Spacer(modifier = Modifier.height(16.dp))

        Card(
          shape = RoundedCornerShape(20.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          modifier = Modifier.fillMaxWidth().testTag("owner_password_recovery_card"),
        ) {
          Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
              "Owner Administrator Password Recovery",
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold,
            )
            Text(
              "Restricted to verified owner ${JyCatalogDefaults.OWNER_ADMIN_EMAIL} (UID ${JyCatalogDefaults.SINGLE_ADMIN_UID}). Resetting the password requires owner Google account verification or a valid server recovery key.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
              value = newPassword,
              onValueChange = {
                newPassword = it
                errorMessage = null
              },
              label = { Text("New Administrator Password") },
              leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
              trailingIcon = {
                IconButton(onClick = { showPasswords = !showPasswords }) {
                  Icon(
                    imageVector =
                      if (showPasswords) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = if (showPasswords) "Hide password" else "Show password",
                  )
                }
              },
              singleLine = true,
              enabled = !isBusy,
              visualTransformation =
                if (showPasswords) VisualTransformation.None else PasswordVisualTransformation(),
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
              modifier = Modifier.fillMaxWidth().testTag("admin_recovery_new_password_input"),
            )

            OutlinedTextField(
              value = confirmPassword,
              onValueChange = {
                confirmPassword = it
                errorMessage = null
              },
              label = { Text("Confirm New Password") },
              leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
              singleLine = true,
              enabled = !isBusy,
              visualTransformation =
                if (showPasswords) VisualTransformation.None else PasswordVisualTransformation(),
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
              modifier = Modifier.fillMaxWidth().testTag("admin_recovery_confirm_password_input"),
            )

            OutlinedTextField(
              value = recoveryKey,
              onValueChange = {
                recoveryKey = it
                errorMessage = null
              },
              label = { Text("Recovery Key (Optional if using Owner Google Verification)") },
              singleLine = true,
              enabled = !isBusy,
              modifier = Modifier.fillMaxWidth().testTag("admin_recovery_key_input"),
            )

            Button(
              onClick = {
                errorMessage = null
                statusMessage = null
                generatedRecoveryKey = null
                if (!validatePasswordsLocally()) return@Button
                isBusy = true
                scope.launch {
                  val tokenRes =
                    GoogleAuthHelper.obtainOwnerGoogleFirebaseIdToken(
                      context = context,
                      credentialManager = credentialManager,
                    )
                  tokenRes.fold(
                    onSuccess = { idToken ->
                      val recoverRes =
                        AdminAuthClient.recoverAdminPassword(
                          newPassword = newPassword,
                          ownerFirebaseIdToken = idToken,
                          recoveryKey = recoveryKey,
                        )
                      isBusy = false
                      recoverRes.fold(
                        onSuccess = { msg ->
                          newPassword = ""
                          confirmPassword = ""
                          recoveryKey = ""
                          statusMessage = msg
                        },
                        onFailure = { err ->
                          errorMessage = err.localizedMessage ?: "Password reset failed."
                        },
                      )
                    },
                    onFailure = { err ->
                      isBusy = false
                      errorMessage =
                        err.localizedMessage
                          ?: "Owner Google verification failed (${JyCatalogDefaults.OWNER_ADMIN_EMAIL})."
                    },
                  )
                }
              },
              enabled = !isBusy,
              modifier =
                Modifier.fillMaxWidth().height(50.dp).testTag("admin_recovery_google_submit_button"),
            ) {
              Text("Verify Owner Google & Reset Password")
            }

            if (recoveryKey.isNotBlank()) {
              OutlinedButton(
                onClick = {
                  errorMessage = null
                  statusMessage = null
                  if (!validatePasswordsLocally()) return@OutlinedButton
                  isBusy = true
                  scope.launch {
                    val res =
                      AdminAuthClient.recoverAdminPassword(
                        newPassword = newPassword,
                        recoveryKey = recoveryKey,
                      )
                    isBusy = false
                    res.fold(
                      onSuccess = { msg ->
                        newPassword = ""
                        confirmPassword = ""
                        recoveryKey = ""
                        statusMessage = msg
                      },
                      onFailure = { err ->
                        errorMessage = err.localizedMessage ?: "Invalid recovery key."
                      },
                    )
                  }
                },
                enabled = !isBusy,
                modifier =
                  Modifier.fillMaxWidth().height(48.dp).testTag("admin_recovery_key_submit_button"),
              ) {
                Text("Reset Password with Recovery Key")
              }
            }

            OutlinedButton(
              onClick = {
                errorMessage = null
                statusMessage = null
                generatedRecoveryKey = null
                if (!validatePasswordsLocally()) return@OutlinedButton
                isBusy = true
                scope.launch {
                  val tokenRes =
                    GoogleAuthHelper.obtainOwnerGoogleFirebaseIdToken(
                      context = context,
                      credentialManager = credentialManager,
                    )
                  tokenRes.fold(
                    onSuccess = { idToken ->
                      val setupRes =
                        AdminAuthClient.setupInitialAdminPassword(
                          ownerFirebaseIdToken = idToken,
                          newPassword = newPassword,
                        )
                      isBusy = false
                      setupRes.fold(
                        onSuccess = { key ->
                          newPassword = ""
                          confirmPassword = ""
                          generatedRecoveryKey = key
                          statusMessage =
                            "Initial password configured for owner phone '${JyCatalogDefaults.OWNER_ADMIN_PHONE_LOCAL}'. Save your recovery key securely."
                        },
                        onFailure = { err ->
                          errorMessage = err.localizedMessage ?: "Initial setup unavailable."
                        },
                      )
                    },
                    onFailure = { err ->
                      isBusy = false
                      errorMessage = err.localizedMessage ?: "Owner Google verification failed."
                    },
                  )
                }
              },
              enabled = !isBusy,
              modifier = Modifier.fillMaxWidth().testTag("admin_initial_setup_button"),
            ) {
              Text("First-Time Owner Password Setup (Unprovisioned Only)")
            }

            if (statusMessage != null) {
              Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().testTag("admin_recovery_success_banner"),
              ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Text(
                    text = statusMessage!!,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.bodySmall,
                  )
                  if (!generatedRecoveryKey.isNullOrBlank()) {
                    Text(
                      text = "One-Time Recovery Key: $generatedRecoveryKey",
                      color = MaterialTheme.colorScheme.onPrimaryContainer,
                      style = MaterialTheme.typography.labelMedium,
                      fontWeight = FontWeight.Bold,
                    )
                  }
                }
              }
            }

            if (errorMessage != null) {
              Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().testTag("admin_recovery_error_banner"),
              ) {
                Text(
                  text = errorMessage!!,
                  color = MaterialTheme.colorScheme.onErrorContainer,
                  style = MaterialTheme.typography.bodySmall,
                  modifier = Modifier.padding(12.dp),
                )
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Card(
          shape = RoundedCornerShape(20.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(20.dp)) {
            Text(
              "Student Google Account Recovery",
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
              "Student accounts authenticate using Google Identity Services. If you cannot access your Google account, use Google's official recovery flow below.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
              onClick = {
                try {
                  val intent =
                    Intent(
                      Intent.ACTION_VIEW,
                      Uri.parse("https://accounts.google.com/signin/recovery"),
                    )
                  context.startActivity(intent)
                } catch (_: Exception) {
                  scope.launch {
                    snackbarHostState.showSnackbar("Open https://accounts.google.com/signin/recovery in your browser.")
                  }
                }
              },
              modifier = Modifier.fillMaxWidth().height(50.dp).testTag("open_google_recovery_button"),
            ) {
              Text("Open Google Account Recovery")
            }
          }
        }

        Spacer(modifier = Modifier.height(16.dp))

        OfficialContactCard(
          settings = defaultSettings,
          onNotify = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
        )
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudentRegistrationScreen(
  defaultEmail: String,
  defaultName: String,
  settings: InstitutionSettings,
  programmes: List<Programme>,
  isBusy: Boolean,
  isAdminAddingStudent: Boolean = false,
  trainingSessions: List<TrainingSessionConfig> = emptyList(),
  enrollments: List<Enrollment> = emptyList(),
  draft: StudentRegistrationDraft? = null,
  onSaveDraft: (StudentRegistrationDraft) -> Unit = {},
  onClearDraft: () -> Unit = {},
  serverError: String? = null,
  onClearServerError: () -> Unit = {},
  onNotify: (String) -> Unit = {},
  onSubmit: (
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
  ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
  onSubmitSubmission: ((StudentRegistrationSubmission) -> Unit)? = null,
  onSignOutOrCancel: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val scrollState = rememberScrollState()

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

  var currentStep by remember { mutableIntStateOf(1) }
  var draftBannerDismissed by remember { mutableStateOf(false) }

  // Step 1: Personal, Photo & NIN
  var fullName by remember { mutableStateOf(defaultName) }
  var gender by remember { mutableStateOf("Male") }
  var dateOfBirth by remember { mutableStateOf("") }
  var phoneNumber by remember { mutableStateOf("") }
  var whatsappNumber by remember { mutableStateOf("") }
  var email by remember { mutableStateOf(defaultEmail) }
  var nationality by remember { mutableStateOf("Nigerian") }
  var nin by remember { mutableStateOf("") }
  var residentialAddress by remember { mutableStateOf("") }
  var stateOfOrigin by remember { mutableStateOf("FCT Abuja") }
  var lga by remember { mutableStateOf("") }
  var passportBase64 by remember { mutableStateOf("") }
  var photoError by remember { mutableStateOf<String?>(null) }
  var showCameraCapture by remember { mutableStateOf(false) }

  // Step 2: Academic & Background
  var highestQualification by remember { mutableStateOf(JyCatalogDefaults.HIGHEST_QUALIFICATIONS[1]) }
  var institutionName by remember { mutableStateOf("") }
  var academicStatus by remember { mutableStateOf(JyCatalogDefaults.ACADEMIC_STATUSES.first()) }
  var areaOfSpecialization by remember { mutableStateOf("") }
  var computerKnowledgeLevel by remember { mutableStateOf("Beginner") }
  var previousTraining by remember { mutableStateOf("") }
  var existingSkills by remember { mutableStateOf("") }

  // Step 3: Next of Kin & Guardian
  var nextOfKin by remember { mutableStateOf("") }
  var nextOfKinRelationship by remember { mutableStateOf(JyCatalogDefaults.NEXT_OF_KIN_RELATIONSHIPS.first()) }
  var nextOfKinPhone by remember { mutableStateOf("") }
  var nextOfKinAltPhone by remember { mutableStateOf("") }
  var guardianName by remember { mutableStateOf("") }
  var guardianPhone by remember { mutableStateOf("") }

  // Step 4: Course Selection
  var courseCategoryFilter by remember { mutableStateOf("All") }
  var selectedProgramme by remember(effectiveProgrammes) { mutableStateOf(effectiveProgrammes.first()) }
  var trainingLevel by remember { mutableStateOf("Beginner") }

  // Step 5: Dates, Branch, Mode & Session
  var trainingLocation by remember { mutableStateOf(JyCatalogDefaults.LOCATION_ABUJA) }
  var trainingMode by remember { mutableStateOf(JyCatalogDefaults.MODE_PHYSICAL) }
  val todayIso = remember { JyCatalogDefaults.todayIsoDate() }
  var startDate by remember { mutableStateOf(todayIso) }
  var expectedEndDate by remember(effectiveProgrammes) {
    mutableStateOf(JyCatalogDefaults.computeExpectedEndDate(todayIso, effectiveProgrammes.first().duration))
  }
  var selectedSessionId by remember(effectiveSessions) {
    mutableStateOf(
      effectiveSessions.firstOrNull { it.location == JyCatalogDefaults.LOCATION_ABUJA }?.id
        ?: effectiveSessions.firstOrNull()?.id.orEmpty()
    )
  }

  // Step 7: Declaration
  var declarationAccepted by remember { mutableStateOf(false) }

  var genderExpanded by remember { mutableStateOf(false) }
  var stateExpanded by remember { mutableStateOf(false) }
  var qualExpanded by remember { mutableStateOf(false) }
  var acadStatusExpanded by remember { mutableStateOf(false) }
  var nokRelExpanded by remember { mutableStateOf(false) }
  var progExpanded by remember { mutableStateOf(false) }
  var levelExpanded by remember { mutableStateOf(false) }
  var showDobPicker by remember { mutableStateOf(false) }
  var showStartDatePicker by remember { mutableStateOf(false) }
  var showEndDatePicker by remember { mutableStateOf(false) }
  var validationError by remember { mutableStateOf<String?>(null) }

  val regDate = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date()) }
  val previewStudentId = remember { "JYC-${SimpleDateFormat("yyyy", Locale.getDefault()).format(Date())}-AUTO" }

  fun buildDraft(): StudentRegistrationDraft =
    StudentRegistrationDraft(
      currentStep = currentStep,
      fullName = fullName,
      gender = gender,
      dateOfBirth = dateOfBirth,
      phone = phoneNumber,
      whatsappNumber = whatsappNumber,
      email = email,
      nationality = nationality,
      residentialAddress = residentialAddress,
      stateOfOrigin = stateOfOrigin,
      localGovernmentArea = lga,
      highestQualification = highestQualification,
      institutionName = institutionName,
      academicStatus = academicStatus,
      areaOfSpecialization = areaOfSpecialization,
      computerKnowledgeLevel = computerKnowledgeLevel,
      previousTraining = previousTraining,
      existingSkills = existingSkills,
      nextOfKin = nextOfKin,
      nextOfKinRelationship = nextOfKinRelationship,
      nextOfKinPhone = nextOfKinPhone,
      nextOfKinAltPhone = nextOfKinAltPhone,
      guardianName = guardianName,
      guardianPhone = guardianPhone,
      programmeId = selectedProgramme.id,
      trainingLevel = trainingLevel,
      startDate = startDate,
      expectedEndDate = expectedEndDate,
      trainingSessionId = selectedSessionId,
      trainingLocation = trainingLocation,
      trainingMode = trainingMode,
      declarationAccepted = declarationAccepted,
    )

  fun applyDraft(d: StudentRegistrationDraft) {
    currentStep = d.currentStep.coerceIn(1, 7)
    if (d.fullName.isNotBlank()) fullName = d.fullName
    if (d.gender.isNotBlank()) gender = d.gender
    if (d.dateOfBirth.isNotBlank()) dateOfBirth = d.dateOfBirth
    if (d.phone.isNotBlank()) phoneNumber = d.phone
    whatsappNumber = d.whatsappNumber
    if (d.email.isNotBlank()) email = d.email
    if (d.nationality.isNotBlank()) nationality = d.nationality
    residentialAddress = d.residentialAddress
    if (d.stateOfOrigin.isNotBlank()) stateOfOrigin = d.stateOfOrigin
    lga = d.localGovernmentArea
    if (d.highestQualification.isNotBlank()) highestQualification = d.highestQualification
    institutionName = d.institutionName
    if (d.academicStatus.isNotBlank()) academicStatus = d.academicStatus
    areaOfSpecialization = d.areaOfSpecialization
    if (d.computerKnowledgeLevel.isNotBlank()) computerKnowledgeLevel = d.computerKnowledgeLevel
    previousTraining = d.previousTraining
    existingSkills = d.existingSkills
    nextOfKin = d.nextOfKin
    if (d.nextOfKinRelationship.isNotBlank()) nextOfKinRelationship = d.nextOfKinRelationship
    nextOfKinPhone = d.nextOfKinPhone
    nextOfKinAltPhone = d.nextOfKinAltPhone
    guardianName = d.guardianName
    guardianPhone = d.guardianPhone
    val matchedProg = effectiveProgrammes.firstOrNull { it.id == d.programmeId }
    if (matchedProg != null) selectedProgramme = matchedProg
    if (d.trainingLevel.isNotBlank()) trainingLevel = d.trainingLevel
    if (d.trainingLocation.isNotBlank()) trainingLocation = d.trainingLocation
    if (d.trainingMode.isNotBlank()) trainingMode = d.trainingMode
    if (d.startDate.isNotBlank()) startDate = d.startDate
    if (d.expectedEndDate.isNotBlank()) {
      expectedEndDate = d.expectedEndDate
    } else {
      expectedEndDate = JyCatalogDefaults.computeExpectedEndDate(startDate, selectedProgramme.duration)
    }
    if (d.trainingSessionId.isNotBlank()) selectedSessionId = d.trainingSessionId
    declarationAccepted = d.declarationAccepted
    draftBannerDismissed = true
  }

  val photoPickerLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) {
        scope.launch {
          val result = ImageCompressionUtil.validateAndCompressUri(context, uri)
          if (result.base64 != null) {
            passportBase64 = result.base64
            photoError = null
          } else {
            photoError = result.errorMessage ?: "Invalid image selection."
          }
        }
      }
    }

  if (showCameraCapture) {
    PassportCameraCaptureDialog(
      onPhotoAccepted = { base64 ->
        passportBase64 = base64
        photoError = null
        showCameraCapture = false
      },
      onDismiss = { showCameraCapture = false },
    )
  }

  if (showDobPicker) {
    val pickerState = rememberDatePickerState()
    DatePickerDialog(
      onDismissRequest = { showDobPicker = false },
      confirmButton = {
        TextButton(
          onClick = {
            pickerState.selectedDateMillis?.let { millis ->
              dateOfBirth = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
            }
            showDobPicker = false
          }
        ) { Text("Select") }
      },
      dismissButton = { TextButton(onClick = { showDobPicker = false }) { Text("Cancel") } },
    ) {
      DatePicker(state = pickerState)
    }
  }

  if (showStartDatePicker) {
    val pickerState =
      rememberDatePickerState(
        initialSelectedDateMillis = JyCatalogDefaults.parseIsoDateMillis(startDate) ?: System.currentTimeMillis()
      )
    DatePickerDialog(
      onDismissRequest = { showStartDatePicker = false },
      confirmButton = {
        TextButton(
          onClick = {
            pickerState.selectedDateMillis?.let { millis ->
              val picked = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
              startDate = picked
              expectedEndDate = JyCatalogDefaults.computeExpectedEndDate(picked, selectedProgramme.duration)
              validationError = null
            }
            showStartDatePicker = false
          }
        ) { Text("Select") }
      },
      dismissButton = { TextButton(onClick = { showStartDatePicker = false }) { Text("Cancel") } },
    ) {
      DatePicker(state = pickerState)
    }
  }

  if (showEndDatePicker) {
    val pickerState =
      rememberDatePickerState(
        initialSelectedDateMillis = JyCatalogDefaults.parseIsoDateMillis(expectedEndDate) ?: System.currentTimeMillis()
      )
    DatePickerDialog(
      onDismissRequest = { showEndDatePicker = false },
      confirmButton = {
        TextButton(
          onClick = {
            pickerState.selectedDateMillis?.let { millis ->
              expectedEndDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
              validationError = null
            }
            showEndDatePicker = false
          }
        ) { Text("Select") }
      },
      dismissButton = { TextButton(onClick = { showEndDatePicker = false }) { Text("Cancel") } },
    ) {
      DatePicker(state = pickerState)
    }
  }

  val locationSessions =
    remember(effectiveSessions, trainingLocation) {
      effectiveSessions.filter { it.location == trainingLocation }.ifEmpty { effectiveSessions }
    }
  val selectedSession =
    remember(locationSessions, selectedSessionId) {
      locationSessions.firstOrNull { it.id == selectedSessionId } ?: locationSessions.firstOrNull()
    }

  val requiresUpfront =
    JyCatalogDefaults.isComputerBasicsProgramme(
      selectedProgramme.id,
      selectedProgramme.title,
      selectedProgramme.requiresFullUpfront,
    )
  val minInitialPay =
    JyCatalogDefaults.computeMinimumPaymentNaira(
      totalFeeNaira = selectedProgramme.feeNaira,
      alreadyPaidNaira = 0L,
      requiresFullUpfront = requiresUpfront,
    )
  val balanceDueDate =
    remember(startDate) { JyCatalogDefaults.computeBalanceDueDate(startDate) }

  val stepTitles =
    listOf(
      "Personal Info & NIN",
      "Academic Background",
      "Next of Kin & Guardian",
      "Course Selection",
      "Dates, Branch & Session",
      "Payment Information",
      "Review & Declaration",
    )

  fun validateStep(step: Int): String? =
    when (step) {
      1 ->
        when {
          passportBase64.isBlank() ->
            "Passport photograph is required. Upload from device or capture with camera."
          fullName.trim().length < 2 -> "Enter your full name."
          dateOfBirth.isBlank() -> "Select or enter your date of birth."
          phoneNumber.trim().length < 7 -> "Enter a valid phone number."
          !email.contains("@") -> "Enter a valid email address."
          JyCatalogDefaults.normalizeAndValidateNin(nin) == null ->
            "Enter a valid 11-digit National Identification Number (NIN)."
          residentialAddress.trim().length < 4 -> "Enter your residential address."
          lga.trim().length < 2 -> "Enter your Local Government Area (LGA)."
          else -> null
        }
      2 ->
        if (highestQualification.isBlank()) "Select your highest academic qualification." else null
      3 ->
        when {
          nextOfKin.trim().length < 2 -> "Enter next of kin full name."
          nextOfKinPhone.trim().length < 7 -> "Enter next of kin phone number."
          else -> null
        }
      4 ->
        if (selectedProgramme.id.isBlank()) "Select a training course." else null
      5 -> {
        val dateErr = JyCatalogDefaults.validateTrainingDates(startDate, expectedEndDate)
        val sess = selectedSession
        val sessOccupancy =
          if (sess != null) enrollments.count { it.trainingSessionId == sess.id && it.status == "active" } else 0
        when {
          dateErr != null -> dateErr
          trainingMode == JyCatalogDefaults.MODE_PHYSICAL &&
            sess != null &&
            !JyCatalogDefaults.hasSessionCapacity(sess.maxCapacity, sessOccupancy) ->
            "${sess.label} at ${sess.location} is full (${sessOccupancy}/${sess.maxCapacity}). Select another session."
          else -> null
        }
      }
      7 ->
        if (!declarationAccepted) "Accept the training declaration to submit registration." else null
      else -> null
    }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Row(verticalAlignment = Alignment.CenterVertically) {
            OfficialJyLogoBadge(size = 34.dp, cornerRadius = 8.dp)
            Spacer(modifier = Modifier.width(10.dp))
            Column {
              Text(if (isAdminAddingStudent) "Register New Student" else "Student Registration")
              Text(
                "Step $currentStep of 7 • ${stepTitles[currentStep - 1]}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        },
        actions = {
          TextButton(
            onClick = {
              onSaveDraft(buildDraft())
              onNotify("Registration draft saved locally (NIN excluded).")
            },
            modifier = Modifier.testTag("reg_save_draft_button"),
          ) {
            Text("Save Draft")
          }
          TextButton(onClick = onSignOutOrCancel) {
            Text(if (isAdminAddingStudent) "Cancel" else "Sign Out")
          }
        },
      )
    }
  ) { padding ->
    Column(
      modifier =
        Modifier.fillMaxSize()
          .padding(padding)
          .verticalScroll(scrollState)
          .padding(16.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Column(modifier = Modifier.widthIn(max = 600.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Step Progress Header
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          shape = RoundedCornerShape(16.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                "Step $currentStep of 7: ${stepTitles[currentStep - 1]}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
              )
              Text(
                "${(currentStep * 100) / 7}%",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
              )
            }
            LinearProgressIndicator(
              progress = { currentStep / 7f },
              modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(999.dp)),
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              items((1..7).toList()) { stepNum ->
                FilterChip(
                  selected = currentStep == stepNum,
                  onClick = {
                    validationError = null
                    currentStep = stepNum
                    onSaveDraft(buildDraft())
                  },
                  label = { Text("$stepNum. ${stepTitles[stepNum - 1].substringBefore(" ")}") },
                )
              }
            }
          }
        }

        if (draft != null && !draftBannerDismissed && !isAdminAddingStudent) {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag("reg_resume_draft_banner"),
          ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                "Saved Registration Draft Found (Step ${draft.currentStep} of 7)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
              )
              Text(
                "Resume your saved details (for security, 11-digit NIN and live photo are re-confirmed at submission).",
                style = MaterialTheme.typography.bodySmall,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { applyDraft(draft) }) { Text("Resume Draft") }
                OutlinedButton(
                  onClick = {
                    onClearDraft()
                    draftBannerDismissed = true
                  }
                ) { Text("Discard") }
              }
            }
          }
        }

        when (currentStep) {
          1 -> {
            // Passport Photograph (Mandatory) Card — Upload OR Live Camera Capture
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              shape = RoundedCornerShape(18.dp),
              elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  val previewBitmap = remember(passportBase64) {
                    ImageCompressionUtil.decodeBase64ToBitmap(passportBase64)
                  }
                  Box(
                    modifier =
                      Modifier.size(88.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .border(
                          1.5.dp,
                          if (passportBase64.isBlank()) MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                          else MaterialTheme.colorScheme.primary,
                          RoundedCornerShape(14.dp),
                        ),
                    contentAlignment = Alignment.Center,
                  ) {
                    if (previewBitmap != null) {
                      Image(
                        bitmap = previewBitmap.asImageBitmap(),
                        contentDescription = "Passport photograph preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                      )
                    } else {
                      Icon(
                        Icons.Filled.Person,
                        contentDescription = "No passport photo uploaded",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp),
                      )
                    }
                  }
                  Spacer(modifier = Modifier.width(14.dp))
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      "Passport Photograph *",
                      style = MaterialTheme.typography.titleMedium,
                      fontWeight = FontWeight.Bold,
                    )
                    Text(
                      "Required: Upload JPG/PNG (max 2MB) or capture live passport photo.\nReg No: $previewStudentId • $regDate",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }

                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  OutlinedButton(
                    onClick = {
                      photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                      )
                    },
                    modifier = Modifier.weight(1f).testTag("upload_passport_button"),
                  ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (passportBase64.isBlank()) "Upload Photo" else "Replace Photo")
                  }
                  Button(
                    onClick = { showCameraCapture = true },
                    modifier = Modifier.weight(1f).testTag("capture_passport_button"),
                  ) {
                    Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Capture Passport Photograph", maxLines = 1)
                  }
                }

                if (passportBase64.isNotBlank()) {
                  TextButton(
                    onClick = { passportBase64 = "" },
                    modifier = Modifier.align(Alignment.End).testTag("remove_passport_button"),
                  ) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Remove Photograph", color = MaterialTheme.colorScheme.error)
                  }
                }

                if (photoError != null) {
                  Text(
                    photoError!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                  )
                }
              }
            }

            OutlinedTextField(
              value = fullName,
              onValueChange = { fullName = it },
              label = { Text("Full Name *") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("reg_full_name_input"),
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              ExposedDropdownMenuBox(
                expanded = genderExpanded,
                onExpandedChange = { genderExpanded = it },
                modifier = Modifier.weight(1f),
              ) {
                OutlinedTextField(
                  value = gender,
                  onValueChange = {},
                  readOnly = true,
                  label = { Text("Gender *") },
                  trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = genderExpanded) },
                  modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                )
                ExposedDropdownMenu(expanded = genderExpanded, onDismissRequest = { genderExpanded = false }) {
                  listOf("Male", "Female", "Other").forEach { option ->
                    DropdownMenuItem(
                      text = { Text(option) },
                      onClick = {
                        gender = option
                        genderExpanded = false
                      },
                    )
                  }
                }
              }

              OutlinedTextField(
                value = dateOfBirth,
                onValueChange = { dateOfBirth = it },
                label = { Text("Date of Birth *") },
                placeholder = { Text("YYYY-MM-DD") },
                trailingIcon = {
                  IconButton(onClick = { showDobPicker = true }) {
                    Icon(Icons.Filled.CalendarMonth, contentDescription = "Pick date of birth")
                  }
                },
                singleLine = true,
                modifier = Modifier.weight(1.2f).testTag("reg_dob_input"),
              )
            }

            OutlinedTextField(
              value = phoneNumber,
              onValueChange = { phoneNumber = it },
              label = { Text("Phone Number *") },
              placeholder = { Text("080XXXXXXXX") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("reg_phone_input"),
            )

            OutlinedTextField(
              value = whatsappNumber,
              onValueChange = { whatsappNumber = it },
              label = { Text("WhatsApp Number (Optional)") },
              placeholder = { Text("Leave blank if same as phone") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
              value = email,
              onValueChange = { email = it },
              label = { Text("Email Address *") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("reg_email_input"),
            )

            OutlinedTextField(
              value = nationality,
              onValueChange = { nationality = it },
              label = { Text("Nationality") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
              value = nin,
              onValueChange = { raw ->
                nin = raw.filter { it.isDigit() }.take(11)
                if (serverError != null) onClearServerError()
              },
              label = { Text("National Identification Number (NIN — 11 Digits) *") },
              placeholder = { Text("Enter 11-digit NIN") },
              leadingIcon = { Icon(Icons.Filled.Security, contentDescription = null) },
              supportingText = {
                Text("${nin.length}/11 digits • Compulsory for unique single-account verification")
              },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("reg_nin_input"),
            )

            Surface(
              color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().testTag("reg_nin_privacy_notice"),
            ) {
              Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                Icon(
                  Icons.Filled.Lock,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onSecondaryContainer,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  "NDPR Privacy Notice: Your 11-digit NIN is used solely to prevent duplicate student accounts. It is processed via a keyed cryptographic hash on the JY-COMPUTERS server and is never stored or displayed in plain text.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
              }
            }

            OutlinedTextField(
              value = residentialAddress,
              onValueChange = { residentialAddress = it },
              label = { Text("Residential Address *") },
              modifier = Modifier.fillMaxWidth().testTag("reg_address_input"),
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              ExposedDropdownMenuBox(
                expanded = stateExpanded,
                onExpandedChange = { stateExpanded = it },
                modifier = Modifier.weight(1f),
              ) {
                OutlinedTextField(
                  value = stateOfOrigin,
                  onValueChange = {},
                  readOnly = true,
                  label = { Text("State of Origin *") },
                  trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = stateExpanded) },
                  modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                )
                ExposedDropdownMenu(expanded = stateExpanded, onDismissRequest = { stateExpanded = false }) {
                  JyCatalogDefaults.NIGERIAN_STATES.forEach { state ->
                    DropdownMenuItem(
                      text = { Text(state) },
                      onClick = {
                        stateOfOrigin = state
                        stateExpanded = false
                      },
                    )
                  }
                }
              }

              OutlinedTextField(
                value = lga,
                onValueChange = { lga = it },
                label = { Text("Local Govt Area (LGA) *") },
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("reg_lga_input"),
              )
            }
          }

          2 -> {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              shape = RoundedCornerShape(18.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Academic & Technical Background", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                ExposedDropdownMenuBox(expanded = qualExpanded, onExpandedChange = { qualExpanded = it }) {
                  OutlinedTextField(
                    value = highestQualification,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Highest Academic Qualification *") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = qualExpanded) },
                    modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                  )
                  ExposedDropdownMenu(expanded = qualExpanded, onDismissRequest = { qualExpanded = false }) {
                    JyCatalogDefaults.HIGHEST_QUALIFICATIONS.forEach { q ->
                      DropdownMenuItem(
                        text = { Text(q) },
                        onClick = {
                          highestQualification = q
                          qualExpanded = false
                        },
                      )
                    }
                  }
                }

                OutlinedTextField(
                  value = institutionName,
                  onValueChange = { institutionName = it },
                  label = { Text("School / Institution Name (Optional)") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )

                ExposedDropdownMenuBox(expanded = acadStatusExpanded, onExpandedChange = { acadStatusExpanded = it }) {
                  OutlinedTextField(
                    value = academicStatus,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Current Status") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = acadStatusExpanded) },
                    modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                  )
                  ExposedDropdownMenu(expanded = acadStatusExpanded, onDismissRequest = { acadStatusExpanded = false }) {
                    JyCatalogDefaults.ACADEMIC_STATUSES.forEach { st ->
                      DropdownMenuItem(
                        text = { Text(st) },
                        onClick = {
                          academicStatus = st
                          acadStatusExpanded = false
                        },
                      )
                    }
                  }
                }

                OutlinedTextField(
                  value = areaOfSpecialization,
                  onValueChange = { areaOfSpecialization = it },
                  label = { Text("Field of Study / Specialization (Optional)") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )

                Text("Prior Computer Knowledge Level", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  JyCatalogDefaults.TRAINING_LEVELS.forEach { lvl ->
                    FilterChip(
                      selected = computerKnowledgeLevel == lvl,
                      onClick = { computerKnowledgeLevel = lvl },
                      label = { Text(lvl) },
                    )
                  }
                }

                OutlinedTextField(
                  value = previousTraining,
                  onValueChange = { previousTraining = it },
                  label = { Text("Previous ICT Training Attended (Optional)") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                  value = existingSkills,
                  onValueChange = { existingSkills = it },
                  label = { Text("Existing Computer Skills (Optional)") },
                  placeholder = { Text("e.g., Typing, MS Word, Graphics, None") },
                  modifier = Modifier.fillMaxWidth(),
                )
              }
            }
          }

          3 -> {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              shape = RoundedCornerShape(18.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Next of Kin & Guardian Information", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                  value = nextOfKin,
                  onValueChange = { nextOfKin = it },
                  label = { Text("Next of Kin Full Name *") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth().testTag("reg_nok_input"),
                )
                ExposedDropdownMenuBox(expanded = nokRelExpanded, onExpandedChange = { nokRelExpanded = it }) {
                  OutlinedTextField(
                    value = nextOfKinRelationship,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Relationship with Next of Kin") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = nokRelExpanded) },
                    modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                  )
                  ExposedDropdownMenu(expanded = nokRelExpanded, onDismissRequest = { nokRelExpanded = false }) {
                    JyCatalogDefaults.NEXT_OF_KIN_RELATIONSHIPS.forEach { rel ->
                      DropdownMenuItem(
                        text = { Text(rel) },
                        onClick = {
                          nextOfKinRelationship = rel
                          nokRelExpanded = false
                        },
                      )
                    }
                  }
                }
                OutlinedTextField(
                  value = nextOfKinPhone,
                  onValueChange = { nextOfKinPhone = it },
                  label = { Text("Next of Kin Phone Number *") },
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth().testTag("reg_nok_phone_input"),
                )
                OutlinedTextField(
                  value = nextOfKinAltPhone,
                  onValueChange = { nextOfKinAltPhone = it },
                  label = { Text("Next of Kin Alternative Phone (Optional)") },
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text("Parent / Sponsor / Guardian (Optional)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                  value = guardianName,
                  onValueChange = { guardianName = it },
                  label = { Text("Parent / Guardian Full Name") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                  value = guardianPhone,
                  onValueChange = { guardianPhone = it },
                  label = { Text("Parent / Guardian Phone Number") },
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )
              }
            }
          }

          4 -> {
            val categories = remember(effectiveProgrammes) {
              listOf("All") + effectiveProgrammes.map { it.category }.distinct()
            }
            val visibleCourses = remember(effectiveProgrammes, courseCategoryFilter) {
              if (courseCategoryFilter == "All") effectiveProgrammes
              else effectiveProgrammes.filter { it.category == courseCategoryFilter }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              items(categories) { cat ->
                FilterChip(
                  selected = courseCategoryFilter == cat,
                  onClick = { courseCategoryFilter = cat },
                  label = { Text(cat) },
                )
              }
            }

            ExposedDropdownMenuBox(
              expanded = progExpanded,
              onExpandedChange = { progExpanded = it },
              modifier = Modifier.fillMaxWidth(),
            ) {
              OutlinedTextField(
                value = "${selectedProgramme.title} (${selectedProgramme.duration} • ${JyCatalogDefaults.formatNaira(selectedProgramme.feeNaira)})",
                onValueChange = {},
                readOnly = true,
                label = { Text("Selected Training Course *") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = progExpanded) },
                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
              )
              ExposedDropdownMenu(expanded = progExpanded, onDismissRequest = { progExpanded = false }) {
                visibleCourses.forEach { prog ->
                  DropdownMenuItem(
                    text = {
                      Text("${prog.title} — ${prog.duration} (${JyCatalogDefaults.formatNaira(prog.feeNaira)})")
                    },
                    onClick = {
                      selectedProgramme = prog
                      expectedEndDate = JyCatalogDefaults.computeExpectedEndDate(startDate, prog.duration)
                      progExpanded = false
                    },
                  )
                }
              }
            }

            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              shape = RoundedCornerShape(18.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(selectedProgramme.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                  StatusPill(
                    text = if (requiresUpfront) "100% UPFRONT" else "70% MIN INITIAL",
                    containerColor = if (requiresUpfront) JyGoldContainer else JyEmeraldContainer,
                    contentColor = if (requiresUpfront) JyGold else JyEmerald,
                  )
                }
                Text(selectedProgramme.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                  "Duration: ${selectedProgramme.duration} • Practicals: ${selectedProgramme.practicalAssignmentsCount} • ${if (selectedProgramme.certificateEligible) "Certificate Eligible" else "Non-Certificate"}",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                )
                if (selectedProgramme.outlineTopics.isNotEmpty()) {
                  Text("Syllabus & Modules:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                  selectedProgramme.outlineTopics.forEach { topic ->
                    Text("• $topic", style = MaterialTheme.typography.bodySmall)
                  }
                }
              }
            }

            ExposedDropdownMenuBox(
              expanded = levelExpanded,
              onExpandedChange = { levelExpanded = it },
              modifier = Modifier.fillMaxWidth(),
            ) {
              OutlinedTextField(
                value = trainingLevel,
                onValueChange = {},
                readOnly = true,
                label = { Text("Training Level *") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = levelExpanded) },
                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
              )
              ExposedDropdownMenu(expanded = levelExpanded, onDismissRequest = { levelExpanded = false }) {
                JyCatalogDefaults.TRAINING_LEVELS.forEach { lvl ->
                  DropdownMenuItem(
                    text = { Text(lvl) },
                    onClick = {
                      trainingLevel = lvl
                      levelExpanded = false
                    },
                  )
                }
              }
            }
          }

          5 -> {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              shape = RoundedCornerShape(18.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Training Campus Location *", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                JyCatalogDefaults.TRAINING_LOCATIONS.forEach { loc ->
                  val selected = trainingLocation == loc
                  Surface(
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(12.dp),
                    modifier =
                      Modifier.fillMaxWidth().clickable {
                        trainingLocation = loc
                        val firstForLoc = effectiveSessions.firstOrNull { it.location == loc }
                        if (firstForLoc != null) selectedSessionId = firstForLoc.id
                      },
                  ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                      Icon(Icons.Filled.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                      Spacer(modifier = Modifier.width(8.dp))
                      Column {
                        Text(loc, fontWeight = FontWeight.SemiBold)
                        Text(
                          if (loc == JyCatalogDefaults.LOCATION_ABUJA) JyCatalogDefaults.OFFICIAL_HEAD_OFFICE_ADDRESS
                          else JyCatalogDefaults.OFFICIAL_BRANCH_OFFICE_ADDRESS,
                          style = MaterialTheme.typography.bodySmall,
                        )
                      }
                    }
                  }
                }

                Text("Training Delivery Mode *", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  JyCatalogDefaults.TRAINING_MODES.forEach { mode ->
                    FilterChip(
                      selected = trainingMode == mode,
                      onClick = { trainingMode = mode },
                      label = { Text(mode) },
                    )
                  }
                }

                HorizontalDivider()
                Text("Training Dates (${selectedProgramme.duration})", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)

                OutlinedTextField(
                  value = startDate,
                  onValueChange = {
                    startDate = it
                    val autoEnd = JyCatalogDefaults.computeExpectedEndDate(it, selectedProgramme.duration)
                    if (autoEnd.isNotBlank()) expectedEndDate = autoEnd
                  },
                  label = { Text("Start Date (YYYY-MM-DD) *") },
                  trailingIcon = {
                    IconButton(onClick = { showStartDatePicker = true }) {
                      Icon(Icons.Filled.CalendarMonth, contentDescription = "Pick training start date")
                    }
                  },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                  value = expectedEndDate,
                  onValueChange = { expectedEndDate = it },
                  label = { Text("Expected End Date (Auto-calculated, Editable) *") },
                  trailingIcon = {
                    IconButton(onClick = { showEndDatePicker = true }) {
                      Icon(Icons.Filled.CalendarMonth, contentDescription = "Pick expected end date")
                    }
                  },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )

                HorizontalDivider()
                Text("Training Session Timetable", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                locationSessions.forEach { sess ->
                  val occupied = enrollments.count { it.trainingSessionId == sess.id && it.status == "active" }
                  val hasSpace = JyCatalogDefaults.hasSessionCapacity(sess.maxCapacity, occupied)
                  val isSelected = selectedSession?.id == sess.id
                  Surface(
                    color =
                      when {
                        !hasSpace && trainingMode == JyCatalogDefaults.MODE_PHYSICAL -> JyCrimsonContainer.copy(alpha = 0.55f)
                        isSelected -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                      },
                    shape = RoundedCornerShape(12.dp),
                    modifier =
                      Modifier.fillMaxWidth().clickable(enabled = hasSpace || trainingMode == JyCatalogDefaults.MODE_HOME) {
                        selectedSessionId = sess.id
                      },
                  ) {
                    Row(
                      modifier = Modifier.padding(12.dp),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Column(modifier = Modifier.weight(1f)) {
                        Text(sess.label, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                        Text("${sess.scheduleSummary} • ${sess.location}", style = MaterialTheme.typography.bodySmall)
                      }
                      StatusPill(
                        text = if (hasSpace) "${occupied}/${sess.maxCapacity} Seats" else "FULL",
                        containerColor = if (hasSpace) JyEmeraldContainer else JyCrimsonContainer,
                        contentColor = if (hasSpace) JyEmerald else JyCrimson,
                      )
                    }
                  }
                }
              }
            }
          }

          6 -> {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              shape = RoundedCornerShape(18.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Icon(Icons.Filled.Payments, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                  Spacer(modifier = Modifier.width(8.dp))
                  Text("Tuition Fee & Payment Policy", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Text("Course: ${selectedProgramme.title} (${selectedProgramme.duration})", fontWeight = FontWeight.SemiBold)
                Text("Tuition Fee: ${JyCatalogDefaults.formatNaira(selectedProgramme.feeNaira)}")
                if (selectedProgramme.registrationFeeNaira > 0L) {
                  Text("Standard Form / Registration Reference Fee: ${JyCatalogDefaults.formatNaira(selectedProgramme.registrationFeeNaira)}", style = MaterialTheme.typography.bodySmall)
                }
                Surface(
                  color = if (requiresUpfront) JyGoldContainer else JyEmeraldContainer,
                  shape = RoundedCornerShape(12.dp),
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                      if (requiresUpfront) "Policy: 100% Full Upfront Tuition Required"
                      else "Policy: Minimum 70% Initial Deposit Required",
                      fontWeight = FontWeight.Bold,
                      color = if (requiresUpfront) JyGold else JyEmerald,
                    )
                    Text(
                      if (requiresUpfront) {
                        "Basic Computer / Computer Appreciation / Computer Fundamentals courses require full payment (${JyCatalogDefaults.formatNaira(minInitialPay)}) upfront."
                      } else {
                        "Minimum initial payment: ${JyCatalogDefaults.formatNaira(minInitialPay)} (70%). Any remaining balance must be settled within 1 month (by $balanceDueDate)."
                      },
                      style = MaterialTheme.typography.bodySmall,
                    )
                  }
                }
                Text(
                  "After completing registration, open the Payments tab to submit your OPay or Bank Transfer proof and obtain your verified official receipt.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            OfficialOpayBankCard(settings = settings, onCopied = onNotify, amountPayableNaira = minInitialPay)
          }

          else -> {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              shape = RoundedCornerShape(18.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Icon(Icons.Filled.WorkspacePremium, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                  Spacer(modifier = Modifier.width(8.dp))
                  Text("Review Registration Summary", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Text("Applicant: $fullName ($gender • DOB: $dateOfBirth)", style = MaterialTheme.typography.bodySmall)
                Text("Phone / Email: $phoneNumber • $email", style = MaterialTheme.typography.bodySmall)
                Text(
                  "NIN Verification: ${if (nin.length == 11) "11-digit NIN provided (•••••••${nin.takeLast(4)} — stored only as HMAC)" else "Required"}",
                  style = MaterialTheme.typography.bodySmall,
                  fontWeight = FontWeight.Medium,
                )
                Text("Origin & Address: $stateOfOrigin / $lga • $residentialAddress", style = MaterialTheme.typography.bodySmall)
                Text("Academic: $highestQualification ($academicStatus) • Level: $computerKnowledgeLevel", style = MaterialTheme.typography.bodySmall)
                Text("Next of Kin: $nextOfKin ($nextOfKinRelationship • $nextOfKinPhone)", style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                Text("Course: ${selectedProgramme.title} (${selectedProgramme.duration} • $trainingLevel)", fontWeight = FontWeight.SemiBold)
                Text("Campus & Mode: $trainingLocation • $trainingMode", style = MaterialTheme.typography.bodySmall)
                Text("Dates: $startDate to $expectedEndDate", style = MaterialTheme.typography.bodySmall)
                if (selectedSession != null) {
                  Text("Session: ${selectedSession.label}", style = MaterialTheme.typography.bodySmall)
                }
                Text(
                  "Tuition: ${JyCatalogDefaults.formatNaira(selectedProgramme.feeNaira)} (Min Initial: ${JyCatalogDefaults.formatNaira(minInitialPay)})",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.primary,
                  fontWeight = FontWeight.Bold,
                )
              }
            }

            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier.fillMaxWidth().clickable { declarationAccepted = !declarationAccepted },
            ) {
              Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Checkbox(
                  checked = declarationAccepted,
                  onCheckedChange = { declarationAccepted = it },
                  modifier = Modifier.testTag("reg_declaration_checkbox"),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  "I confirm all personal, academic, and training details are accurate, and I accept JY-COMPUTERS training rules, practical assessment requirements, and tuition payment policy.",
                  style = MaterialTheme.typography.bodySmall,
                )
              }
            }
          }
        }

        val activeError = validationError ?: serverError
        if (activeError != null) {
          Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("reg_error_banner"),
          ) {
            Text(
              activeError,
              color = MaterialTheme.colorScheme.onErrorContainer,
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.padding(12.dp),
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          if (currentStep > 1) {
            OutlinedButton(
              onClick = {
                validationError = null
                currentStep -= 1
                onSaveDraft(buildDraft())
              },
              modifier = Modifier.weight(1f).height(52.dp).testTag("reg_step_back_button"),
            ) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
              Spacer(modifier = Modifier.width(6.dp))
              Text("Back")
            }
          }

          if (currentStep < 7) {
            Button(
              onClick = {
                onClearServerError()
                val err = validateStep(currentStep)
                if (err != null) {
                  validationError = err
                } else {
                  validationError = null
                  currentStep += 1
                  onSaveDraft(buildDraft())
                }
              },
              modifier = Modifier.weight(1f).height(52.dp).testTag("reg_step_next_button"),
              shape = RoundedCornerShape(14.dp),
            ) {
              Text("Next Step (${currentStep + 1}/7)")
              Spacer(modifier = Modifier.width(6.dp))
              Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
            }
          } else {
            Button(
              onClick = {
                onClearServerError()
                val firstFailedStep = (1..7).firstOrNull { validateStep(it) != null }
                if (firstFailedStep != null) {
                  validationError = validateStep(firstFailedStep)
                  if (firstFailedStep < 7) currentStep = firstFailedStep
                  return@Button
                }
                validationError = null
                val submission =
                  StudentRegistrationSubmission(
                    fullName = fullName.trim(),
                    gender = gender,
                    dateOfBirth = dateOfBirth.trim(),
                    phone = phoneNumber.trim(),
                    whatsappNumber = whatsappNumber.trim(),
                    email = email.trim(),
                    nationality = nationality.trim().ifBlank { "Nigerian" },
                    nin = nin.trim(),
                    residentialAddress = residentialAddress.trim(),
                    stateOfOrigin = stateOfOrigin,
                    localGovernmentArea = lga.trim(),
                    highestQualification = highestQualification,
                    institutionName = institutionName.trim(),
                    academicStatus = academicStatus,
                    areaOfSpecialization = areaOfSpecialization.trim(),
                    computerKnowledgeLevel = computerKnowledgeLevel,
                    previousTraining = previousTraining.trim(),
                    existingSkills = existingSkills.trim(),
                    nextOfKin = nextOfKin.trim(),
                    nextOfKinRelationship = nextOfKinRelationship,
                    nextOfKinPhone = nextOfKinPhone.trim(),
                    nextOfKinAltPhone = nextOfKinAltPhone.trim(),
                    guardianName = guardianName.trim(),
                    guardianPhone = guardianPhone.trim(),
                    passportPhotoBase64 = passportBase64,
                    programme = selectedProgramme,
                    trainingLevel = trainingLevel,
                    startDate = startDate.trim(),
                    expectedEndDate = expectedEndDate.trim(),
                    trainingSessionId = selectedSession?.id.orEmpty(),
                    trainingSessionLabel = selectedSession?.label.orEmpty(),
                    trainingLocation = trainingLocation,
                    trainingMode = trainingMode,
                    declarationAccepted = declarationAccepted,
                  )
                if (onSubmitSubmission != null) {
                  onSubmitSubmission(submission)
                } else {
                  onSubmit(
                    submission.fullName,
                    submission.gender,
                    submission.dateOfBirth,
                    submission.phone,
                    submission.email,
                    submission.nin,
                    submission.residentialAddress,
                    submission.stateOfOrigin,
                    submission.localGovernmentArea,
                    submission.nextOfKin,
                    submission.nextOfKinPhone,
                    submission.passportPhotoBase64,
                    submission.programme,
                    submission.trainingLevel,
                  )
                }
              },
              enabled = !isBusy,
              modifier = Modifier.weight(1f).height(52.dp).testTag("submit_registration_button"),
              shape = RoundedCornerShape(14.dp),
            ) {
              if (isBusy) {
                CircularProgressIndicator(
                  modifier = Modifier.size(22.dp),
                  color = MaterialTheme.colorScheme.onPrimary,
                  strokeWidth = 2.dp,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Saving...")
              } else {
                Icon(Icons.Filled.CheckCircle, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Complete Registration")
              }
            }
          }
        }

        JyBusinessFooter(settings = settings, onNotify = onNotify)
        Spacer(modifier = Modifier.height(24.dp))
      }
    }
  }
}
