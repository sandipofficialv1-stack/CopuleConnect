package com.example

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import com.example.data.InstalledAppEntry
import com.example.data.RelayJsonCodec
import com.example.data.TelemetryBundle
import com.example.device.HandledEventsTracker
import com.example.ui.theme.AppAppearanceState
import com.example.ui.theme.DEFAULT_ACCENT_COLOR_ARGB
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("CopuleConnect", appName)
  }

  @Test
  fun `relayJsonCodec preserves installed app icon and version`() {
    val bundle = TelemetryBundle(
      installedApps = listOf(
        InstalledAppEntry(
          name = "Spotify",
          packageName = "com.spotify.music",
          versionName = "8.9.10",
          systemApp = false,
          iconBase64 = "ZmFrZUljb25EYXRh"
        )
      )
    )
    val encoded = RelayJsonCodec.encodeTelemetry("appList", bundle)
    val decoded = RelayJsonCodec.decodeTelemetry("appList", encoded)
    assertEquals(1, decoded.installedApps.size)
    assertEquals("Spotify", decoded.installedApps[0].name)
    assertEquals("8.9.10", decoded.installedApps[0].versionName)
    assertEquals("ZmFrZUljb25EYXRh", decoded.installedApps[0].iconBase64)
  }

  @Test
  fun `appAppearanceState persists color and particles toggle`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    AppAppearanceState.ensureInitialized(context)
    assertFalse(AppAppearanceState.particleAnimationEnabled)

    val customBlue = Color(0xFF2979FF)
    AppAppearanceState.saveAccentColor(context, customBlue)
    AppAppearanceState.setParticleAnimationEnabled(context, true)

    assertEquals(customBlue.toArgb(), AppAppearanceState.accentColor.toArgb())
    assertTrue(AppAppearanceState.particleAnimationEnabled)

    val prefs = context.getSharedPreferences("copule_appearance_prefs", Context.MODE_PRIVATE)
    assertEquals(customBlue.toArgb(), prefs.getInt("accent_color_argb", DEFAULT_ACCENT_COLOR_ARGB))
    assertTrue(prefs.getBoolean("particles_enabled", false))

    // Restore defaults cleanly
    AppAppearanceState.resetAccentColor(context)
    AppAppearanceState.setParticleAnimationEnabled(context, false)
  }

  @Test
  fun `handledEventsTracker deduplicates and persists event ids`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    HandledEventsTracker.init(context)
    val id = "ring_event_test_123"
    assertTrue(HandledEventsTracker.markIfNew(context, id))
    assertFalse(HandledEventsTracker.markIfNew(context, id))
    assertTrue(HandledEventsTracker.isHandled(context, id))
  }
}
