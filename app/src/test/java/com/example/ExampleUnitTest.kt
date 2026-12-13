package com.example

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.data.LocalChatStore
import com.example.data.MILLIS_PER_DAY
import com.example.data.PartnerEvent
import com.example.data.PartnerMessage
import com.example.data.PermissionKey
import com.example.data.UserProfile
import com.example.data.creditExpiryMillisForCoins
import com.example.data.deductExpiryMillisForCoins
import com.example.ui.theme.AppAppearanceState
import com.example.ui.theme.DEFAULT_ACCENT_COLOR_ARGB
import com.example.ui.theme.LauncherAppPreset
import com.example.update.AppUpdateManager
import com.google.firebase.Timestamp
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
  fun versionCheck_matches289() {
    assertEquals("2.8.9", BuildConfig.VERSION_NAME)
    assertEquals(14, BuildConfig.VERSION_CODE)
    assertEquals(0 to "v2.8.9", AppUpdateManager.compareRemoteVersion("2.8.9"))
    assertEquals(0 to "v2.8.9", AppUpdateManager.compareRemoteVersion("v2.8.9"))
    assertEquals(0 to "v2.8.9", AppUpdateManager.compareRemoteVersion("v.2.8.9"))
    assertTrue(AppUpdateManager.compareRemoteVersion("2.7.9").first < 0)
    assertTrue(AppUpdateManager.compareRemoteVersion("2.9.0").first > 0)
  }

  @Test
  fun coinDayExpiry_deductsThirtyCoinsPerDay() {
    val now = 1_750_000_000_000L
    val fiveDaysLater = now + 5L * MILLIS_PER_DAY

    val after30CoinsSpent = deductExpiryMillisForCoins(
      currentExpiryMillis = fiveDaysLater,
      coinsDeducted = 30,
      newBalance = 120,
      nowMillis = now
    )
    assertEquals(now + 4L * MILLIS_PER_DAY, after30CoinsSpent)

    val after15CoinsSpent = deductExpiryMillisForCoins(
      currentExpiryMillis = fiveDaysLater,
      coinsDeducted = 15,
      newBalance = 135,
      nowMillis = now
    )
    assertEquals(now + 4L * MILLIS_PER_DAY + (MILLIS_PER_DAY / 2L), after15CoinsSpent)

    val zeroBalance = deductExpiryMillisForCoins(
      currentExpiryMillis = fiveDaysLater,
      coinsDeducted = 150,
      newBalance = 0,
      nowMillis = now
    )
    assertEquals(0L, zeroBalance)

    val credited = creditExpiryMillisForCoins(currentExpiryMillis = now, coinsAdded = 60, nowMillis = now)
    assertEquals(now + 2L * MILLIS_PER_DAY, credited)
    val deductedBack = deductExpiryMillisForCoins(credited, coinsDeducted = 30, newBalance = 30, nowMillis = now)
    assertEquals(now + MILLIS_PER_DAY, deductedBack)
  }

  @Test
  fun disappearingMessages_expireExactlyAfter24Hours() {
    val now = 1_750_000_000_000L
    val fresh = PartnerMessage(id = "m1", createdAt = Timestamp(Date(now - 86_399_000L)))
    val exact24h = PartnerMessage(id = "m2", createdAt = Timestamp(Date(now - 86_400_000L)))
    val older = PartnerMessage(id = "m3", createdAt = Timestamp(Date(now - 90_000_000L)))

    assertFalse(LocalChatStore.isMessageExpired(fresh, now))
    assertTrue(LocalChatStore.isMessageExpired(exact24h, now))
    assertTrue(LocalChatStore.isMessageExpired(older, now))
  }

  @Test
  fun permissionsPanel_excludesAccessibilityPermission() {
    assertFalse(PermissionKey.entries.any { it.key == "accessibility" })
  }

  @Test
  fun launcherAppPresets_coverAllSixDisguises() {
    assertEquals(6, LauncherAppPreset.entries.size)
    val expectedLabels = mapOf(
      LauncherAppPreset.MAIN to "CopuleConnect",
      LauncherAppPreset.TOOLS to "Tools",
      LauncherAppPreset.MAP to "Map",
      LauncherAppPreset.CALCULATOR to "Calculator",
      LauncherAppPreset.FILES to "Files",
      LauncherAppPreset.SETTINGS to "Settings"
    )
    expectedLabels.forEach { (preset, label) ->
      assertEquals(label, preset.displayLabel)
    }
    assertEquals(6, LauncherAppPreset.entries.map { it.aliasClassName }.toSet().size)
    assertEquals(LauncherAppPreset.MAIN, LauncherAppPreset.fromId("unknown"))
    assertEquals(LauncherAppPreset.CALCULATOR, LauncherAppPreset.fromId("calculator"))
  }

  @Test
  fun appAppearance_buildPalette_and_hsvConversion() {
    val defaultPalette = AppAppearanceState.buildAccentPalette(DEFAULT_ACCENT_COLOR_ARGB)
    assertEquals(Color(0xFFFF2878), defaultPalette.primary)

    val tealArgb = 0xFF00BFA5.toInt()
    val customPalette = AppAppearanceState.buildAccentPalette(tealArgb)
    assertNotEquals(defaultPalette.primary, customPalette.primary)
    assertNotEquals(defaultPalette.heroGrad1, customPalette.heroGrad1)
    assertEquals("#00BFA5", AppAppearanceState.formatHex(Color(tealArgb)))

    val (h, s, v) = AppAppearanceState.argbToHsv(tealArgb)
    val roundtrip = AppAppearanceState.hsvToColor(h, s, v).toArgb()
    assertEquals(tealArgb, roundtrip)
  }

  @Test
  fun partnerNetworkDisconnected_respectsExplicitStatusAndTightThresholds() {
    val now = 1_750_000_000_000L
    val explicitDisconnected = UserProfile(
      networkStatus = "Disconnected",
      screenOn = true,
      lastActiveMillis = now - 2_000L
    )
    assertTrue(explicitDisconnected.isNetworkDisconnected(nowMillis = now))

    val screenOnFresh = UserProfile(
      networkStatus = "Connected",
      screenOn = true,
      lastActiveMillis = now - 15_000L
    )
    assertFalse(screenOnFresh.isNetworkDisconnected(nowMillis = now))

    val screenOnStale = UserProfile(
      networkStatus = "Connected",
      screenOn = true,
      lastActiveMillis = now - 28_000L
    )
    assertTrue(screenOnStale.isNetworkDisconnected(nowMillis = now))

    val screenOffFresh = UserProfile(
      networkStatus = "Connected",
      screenOn = false,
      lastActiveMillis = now - 40_000L
    )
    assertFalse(screenOffFresh.isNetworkDisconnected(nowMillis = now))

    val screenOffStale = UserProfile(
      networkStatus = "Connected",
      screenOn = false,
      lastActiveMillis = now - 55_000L
    )
    assertTrue(screenOffStale.isNetworkDisconnected(nowMillis = now))
  }

  @Test
  fun partnerEvent_respectDeviceMode_defaultsTrue() {
    val evt = PartnerEvent(id = "ring_1", eventType = "RING_START")
    assertTrue(evt.respectDeviceMode)
  }
}
