package com.example

import com.example.update.AppUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Local unit tests for CopuleConnect.
 */
class ExampleUnitTest {
  @Test
  fun addition_isCorrect() {
    assertEquals(4, 2 + 2)
  }

  @Test
  fun versionCheck_matches213() {
    assertEquals("2.1.3", BuildConfig.VERSION_NAME)
    assertEquals(9, BuildConfig.VERSION_CODE)
    assertEquals(0 to "v2.1.3", AppUpdateManager.compareRemoteVersion("2.1.3"))
    assertEquals(0 to "v2.1.3", AppUpdateManager.compareRemoteVersion("v2.1.3"))
    assertEquals(0 to "v2.1.3", AppUpdateManager.compareRemoteVersion("v.2.1.3"))
    assertTrue(AppUpdateManager.compareRemoteVersion("2.1.2").first < 0)
    assertTrue(AppUpdateManager.compareRemoteVersion("2.2.0").first > 0)
  }
}
