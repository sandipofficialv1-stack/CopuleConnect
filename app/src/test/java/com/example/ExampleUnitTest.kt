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
  fun versionCheck_matches150() {
    assertEquals("1.5.0", BuildConfig.VERSION_NAME)
    assertEquals(6, BuildConfig.VERSION_CODE)
    assertEquals(0 to "v1.5.0", AppUpdateManager.compareRemoteVersion("1.5.0"))
    assertEquals(0 to "v1.5.0", AppUpdateManager.compareRemoteVersion("v1.5.0"))
    assertEquals(0 to "v1.5.0", AppUpdateManager.compareRemoteVersion("v.1.5.0"))
    assertTrue(AppUpdateManager.compareRemoteVersion("1.4.0").first < 0)
    assertTrue(AppUpdateManager.compareRemoteVersion("1.6.0").first > 0)
  }
}
