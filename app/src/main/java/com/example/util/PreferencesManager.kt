package com.example.util

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.JyCatalogDefaults
import com.example.data.model.StudentRegistrationDraft
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

enum class AppThemeMode {
  SYSTEM,
  LIGHT,
  DARK,
}

private val Context.dataStore by preferencesDataStore(name = "jy_preferences")

class PreferencesManager(private val context: Context) {
  private val themeKey = stringPreferencesKey("theme_mode")
  private val regDraftKey = stringPreferencesKey("student_registration_draft_v1")

  val themeMode: Flow<AppThemeMode> =
    context.dataStore.data.map { prefs ->
      when (prefs[themeKey]) {
        "LIGHT" -> AppThemeMode.LIGHT
        "DARK" -> AppThemeMode.DARK
        else -> AppThemeMode.SYSTEM
      }
    }

  val registrationDraft: Flow<StudentRegistrationDraft?> =
    context.dataStore.data.map { prefs ->
      val raw = prefs[regDraftKey] ?: return@map null
      decodeRegistrationDraft(raw)
    }

  suspend fun setThemeMode(mode: AppThemeMode) {
    context.dataStore.edit { prefs -> prefs[themeKey] = mode.name }
  }

  suspend fun saveRegistrationDraft(draft: StudentRegistrationDraft) {
    val json = encodeRegistrationDraft(draft)
    context.dataStore.edit { prefs -> prefs[regDraftKey] = json }
  }

  suspend fun clearRegistrationDraft() {
    context.dataStore.edit { prefs -> prefs.remove(regDraftKey) }
  }

  companion object {
    /**
     * Serializes draft state for recovery across steps/app restarts.
     * Deliberately excludes sensitive NIN or photo byte blobs.
     */
    fun encodeRegistrationDraft(draft: StudentRegistrationDraft): String =
      JSONObject()
        .apply {
          put("currentStep", draft.currentStep.coerceIn(1, 7))
          put("fullName", draft.fullName)
          put("gender", draft.gender)
          put("dateOfBirth", draft.dateOfBirth)
          put("phone", draft.phone)
          put("whatsappNumber", draft.whatsappNumber)
          put("email", draft.email)
          put("nationality", draft.nationality)
          put("residentialAddress", draft.residentialAddress)
          put("stateOfOrigin", draft.stateOfOrigin)
          put("localGovernmentArea", draft.localGovernmentArea)
          put("highestQualification", draft.highestQualification)
          put("institutionName", draft.institutionName)
          put("academicStatus", draft.academicStatus)
          put("areaOfSpecialization", draft.areaOfSpecialization)
          put("computerKnowledgeLevel", draft.computerKnowledgeLevel)
          put("previousTraining", draft.previousTraining)
          put("existingSkills", draft.existingSkills)
          put("nextOfKin", draft.nextOfKin)
          put("nextOfKinRelationship", draft.nextOfKinRelationship)
          put("nextOfKinPhone", draft.nextOfKinPhone)
          put("nextOfKinAltPhone", draft.nextOfKinAltPhone)
          put("guardianName", draft.guardianName)
          put("guardianPhone", draft.guardianPhone)
          put("programmeId", draft.programmeId)
          put("trainingLevel", draft.trainingLevel)
          put("startDate", draft.startDate)
          put("expectedEndDate", draft.expectedEndDate)
          put("trainingSessionId", draft.trainingSessionId)
          put("trainingLocation", draft.trainingLocation)
          put("trainingMode", draft.trainingMode)
          put("declarationAccepted", draft.declarationAccepted)
        }
        .toString()

    fun decodeRegistrationDraft(raw: String): StudentRegistrationDraft? =
      runCatching {
        val j = JSONObject(raw)
        StudentRegistrationDraft(
          currentStep = j.optInt("currentStep", 1).coerceIn(1, 7),
          fullName = j.optString("fullName", ""),
          gender = j.optString("gender", "Male"),
          dateOfBirth = j.optString("dateOfBirth", ""),
          phone = j.optString("phone", ""),
          whatsappNumber = j.optString("whatsappNumber", ""),
          email = j.optString("email", ""),
          nationality = j.optString("nationality", "Nigerian"),
          residentialAddress = j.optString("residentialAddress", ""),
          stateOfOrigin = j.optString("stateOfOrigin", "FCT Abuja"),
          localGovernmentArea = j.optString("localGovernmentArea", ""),
          highestQualification = j.optString("highestQualification", ""),
          institutionName = j.optString("institutionName", ""),
          academicStatus = j.optString("academicStatus", ""),
          areaOfSpecialization = j.optString("areaOfSpecialization", ""),
          computerKnowledgeLevel = j.optString("computerKnowledgeLevel", "Beginner"),
          previousTraining = j.optString("previousTraining", ""),
          existingSkills = j.optString("existingSkills", ""),
          nextOfKin = j.optString("nextOfKin", ""),
          nextOfKinRelationship = j.optString("nextOfKinRelationship", "Parent"),
          nextOfKinPhone = j.optString("nextOfKinPhone", ""),
          nextOfKinAltPhone = j.optString("nextOfKinAltPhone", ""),
          guardianName = j.optString("guardianName", ""),
          guardianPhone = j.optString("guardianPhone", ""),
          programmeId = j.optString("programmeId", ""),
          trainingLevel = j.optString("trainingLevel", "Beginner"),
          startDate = j.optString("startDate", ""),
          expectedEndDate = j.optString("expectedEndDate", ""),
          trainingSessionId = j.optString("trainingSessionId", ""),
          trainingLocation = j.optString("trainingLocation", JyCatalogDefaults.LOCATION_ABUJA),
          trainingMode = j.optString("trainingMode", JyCatalogDefaults.MODE_PHYSICAL),
          declarationAccepted = j.optBoolean("declarationAccepted", false),
        )
      }.getOrNull()
  }
}
