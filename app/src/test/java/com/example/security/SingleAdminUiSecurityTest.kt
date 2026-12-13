package com.example.security

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.data.model.JyCatalogDefaults
import com.example.data.model.UserProfile
import com.example.ui.navigation.AdminAccessDeniedScreen
import com.example.ui.navigation.OwnerReauthenticationRequiredScreen
import com.example.ui.screens.AccountRecoveryScreen
import com.example.ui.screens.AdminRolesAndLogsScreen
import com.example.ui.screens.AdminSettingsScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.theme.JyComputersTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SingleAdminUiSecurityTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun loginScreen_rendersOwnerPhoneAdminTabAndStudentGoogleTab() {
    composeTestRule.setContent {
      JyComputersTheme {
        LoginScreen(
          onBack = {},
          onOpenRecovery = {},
          onAuthSuccess = {},
        )
      }
    }
    composeTestRule.waitForIdle()

    // Student tab keeps Student Google Sign-In untouched
    composeTestRule.onNodeWithTag("google_sign_in_button").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithText("Student Sign In with Google").assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_phone_input").assertDoesNotExist()
    composeTestRule.onNodeWithTag("admin_password_input").assertDoesNotExist()

    // Switch to Administrator Login tab
    composeTestRule.onNodeWithTag("tab_admin_login").performScrollTo().performClick()
    composeTestRule.waitForIdle()

    // No Google Sign-In button and no public admin registration on Administrator tab
    composeTestRule.onNodeWithTag("google_sign_in_button").assertDoesNotExist()
    composeTestRule.onNodeWithTag("admin_google_sign_in_button").assertDoesNotExist()
    composeTestRule.onNodeWithText("Create Admin Account").assertDoesNotExist()
    composeTestRule.onNodeWithText("Register Administrator").assertDoesNotExist()

    composeTestRule.onNodeWithText(JyCatalogDefaults.OFFICIAL_SLOGAN).performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_phone_input").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_mode_otp_chip").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_mode_password_chip").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_send_otp_button").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("login_recovery_link").performScrollTo().assertIsDisplayed()

    // Unauthorized phone / legacy username in OTP mode fails closed
    composeTestRule.onNodeWithTag("admin_phone_input").performScrollTo().performTextInput("08031234567")
    composeTestRule.onNodeWithTag("admin_send_otp_button").performScrollTo().performClick()
    composeTestRule.waitUntil(timeoutMillis = 3000) {
      runCatching {
        composeTestRule.onNodeWithTag("admin_login_error_banner").performScrollTo().assertIsDisplayed()
        true
      }.getOrDefault(false)
    }

    // Switch to Owner Password mode, test password visibility toggle & fail-closed validation
    composeTestRule.onNodeWithTag("admin_mode_password_chip").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("admin_password_input").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_password_toggle").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_login_submit_button").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_password_input").performScrollTo().performTextInput("SecretCheck!")
    composeTestRule.onNodeWithTag("admin_password_toggle").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("admin_login_submit_button").performScrollTo().performClick()
    composeTestRule.waitUntil(timeoutMillis = 3000) {
      runCatching {
        composeTestRule.onNodeWithTag("admin_login_error_banner").performScrollTo().assertIsDisplayed()
        true
      }.getOrDefault(false)
    }
    composeTestRule
      .onNodeWithText("Invalid administrator phone number or verification credentials.")
      .performScrollTo()
      .assertIsDisplayed()
  }

  @Test
  fun adminAccessDeniedScreen_blocksNonAdminWithExactDeniedMessage() {
    var returned = false
    composeTestRule.setContent {
      JyComputersTheme {
        AdminAccessDeniedScreen(onReturnHome = { returned = true })
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("admin_access_denied_card").assertIsDisplayed()
    composeTestRule.onNodeWithText("Administrator Access Denied").assertIsDisplayed()
    composeTestRule
      .onNodeWithText("Access denied. You are not authorized to access the Administrator Module.")
      .assertIsDisplayed()
    composeTestRule.onNodeWithText("Return to My Portal").performClick()
    assertTrue(returned)
  }

  @Test
  fun adminRolesAndLogsScreen_hasNoGrantAdminButton() {
    val sampleStudent =
      UserProfile(
        userId = "stu_ui_1",
        role = "student",
        fullName = "Bola Student",
        email = "bola@test.com",
      )
    composeTestRule.setContent {
      JyComputersTheme {
        AdminRolesAndLogsScreen(
          allUsers = listOf(sampleStudent),
          programmes = emptyList(),
          activityLogs = emptyList(),
          onAssignRole = { _, _, _, _, _, _ -> },
          currentUserId = JyCatalogDefaults.SINGLE_ADMIN_UID,
          instructors = emptyList(),
        )
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("admin_roles_and_logs_screen").assertIsDisplayed()
    composeTestRule.onNodeWithText("Grant Admin").assertDoesNotExist()
    composeTestRule.onNodeWithText("Make Instructor").assertIsDisplayed()
  }

  @Test
  fun adminSettingsScreen_displaysSingleOwnerCustomTokenSecurityStatusCard() {
    composeTestRule.setContent {
      JyComputersTheme {
        AdminSettingsScreen(
          settings = com.example.data.model.InstitutionSettings(),
          isBusy = false,
          onSaveSettings = {},
          onSeedDefaults = {},
          onNotify = {},
        )
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("admin_security_status_card").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithText("Exclusive Owner Authorization").assertIsDisplayed()
    composeTestRule.onNodeWithText(JyCatalogDefaults.OWNER_ADMIN_PHONE_LOCAL).assertIsDisplayed()
    composeTestRule.onNodeWithText("jySingleAdmin=true, role=admin").assertIsDisplayed()
    composeTestRule.onNodeWithText("Phone OTP / Password + Firebase Custom Token").assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_totp_security_card").assertDoesNotExist()
    composeTestRule.onNodeWithTag("admin_head_office_address_input").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_branch_address_input").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun ownerReauthenticationRequiredScreen_displaysReasonAndSignOutAction() {
    var signedOut = false
    val reasonText =
      "Administrator authentication requires signing in via Administrator Login with owner phone '${JyCatalogDefaults.OWNER_ADMIN_PHONE_LOCAL}'."
    composeTestRule.setContent {
      JyComputersTheme {
        OwnerReauthenticationRequiredScreen(
          reason = reasonText,
          onSignOutAndReverify = { signedOut = true },
        )
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("owner_reauth_required_screen").assertIsDisplayed()
    composeTestRule.onNodeWithText("Administrator Verification Required").assertIsDisplayed()
    composeTestRule.onNodeWithText(reasonText).assertIsDisplayed()
    composeTestRule.onNodeWithTag("owner_reauth_signout_button").performClick()
    assertTrue(signedOut)
  }

  @Test
  fun accountRecoveryScreen_displaysOwnerPasswordRecoveryAndStudentGoogleRecovery() {
    composeTestRule.setContent {
      JyComputersTheme {
        AccountRecoveryScreen(onBack = {})
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("owner_password_recovery_card").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithText("Owner Administrator Password Recovery").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_recovery_new_password_input").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_recovery_confirm_password_input").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_recovery_key_input").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_recovery_google_submit_button").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_initial_setup_button").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("open_google_recovery_button").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun businessInfoAndSettings_displayHeadOfficeAbujaAndNasarawaBranch() {
    val settings = com.example.data.model.InstitutionSettings()
    composeTestRule.setContent {
      JyComputersTheme {
        androidx.compose.foundation.layout.Column(
          modifier = Modifier.verticalScroll(rememberScrollState())
        ) {
          com.example.ui.screens.AboutAndContactCard(settings = settings, onNotify = {})
          com.example.ui.components.JyBusinessFooter(settings = settings, onNotify = {})
        }
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("about_jy_card").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("official_contact_card").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("contact_head_office_block").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("contact_branch_office_block").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("jy_business_footer").performScrollTo().assertIsDisplayed()
    composeTestRule
      .onAllNodesWithText(JyCatalogDefaults.OFFICIAL_HEAD_OFFICE_ADDRESS, substring = true)
      .onFirst()
      .performScrollTo()
      .assertIsDisplayed()
    composeTestRule
      .onAllNodesWithText(JyCatalogDefaults.OFFICIAL_BRANCH_OFFICE_ADDRESS, substring = true)
      .onFirst()
      .performScrollTo()
      .assertIsDisplayed()
  }
}
