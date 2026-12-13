package com.example

import com.example.data.model.InstitutionSettings
import com.example.data.model.JyCatalogDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies official Head Office (FCT Abuja) and Branch Office (Nasarawa State) location defaults
 * and InstitutionSettings model consistency.
 */
class BusinessLocationsUnitTest {

  @Test
  fun catalogDefaults_exposeHeadOfficeAndNasarawaBranchAccurately() {
    assertEquals("HEAD OFFICE – FCT ABUJA", JyCatalogDefaults.OFFICIAL_HEAD_OFFICE_LABEL)
    assertEquals(
      "Shop 4, Maiangwa Street, Dagbana, Jikwoyi Phase 3 Extension, FCT Abuja.",
      JyCatalogDefaults.OFFICIAL_HEAD_OFFICE_ADDRESS,
    )
    assertEquals(
      JyCatalogDefaults.OFFICIAL_HEAD_OFFICE_ADDRESS,
      JyCatalogDefaults.OFFICIAL_ADDRESS,
    )

    assertEquals("BRANCH OFFICE – NASARAWA STATE", JyCatalogDefaults.OFFICIAL_BRANCH_OFFICE_LABEL)
    assertEquals(
      "Shop 1, Down Floor, By Transformer, Old Dagbadna, Karu, Nasarawa State.",
      JyCatalogDefaults.OFFICIAL_BRANCH_OFFICE_ADDRESS,
    )
  }

  @Test
  fun institutionSettings_defaultsIncludeBothOfficesWithinFirestoreSizeLimits() {
    val defaults = InstitutionSettings()
    assertEquals(JyCatalogDefaults.OFFICIAL_HEAD_OFFICE_ADDRESS, defaults.physicalAddress)
    assertEquals(JyCatalogDefaults.OFFICIAL_BRANCH_OFFICE_ADDRESS, defaults.branchOfficeAddress)
    assertTrue(defaults.physicalAddress.length <= 250)
    assertTrue(defaults.branchOfficeAddress.length <= 250)
  }
}
