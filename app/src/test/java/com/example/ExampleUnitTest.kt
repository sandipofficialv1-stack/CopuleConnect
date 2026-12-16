package com.example

import android.app.NotificationManager
import android.media.AudioManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.data.CallDetectionCodec
import com.example.data.CallDetectionEntry
import com.example.data.ConnectionFirestoreGateway
import com.example.data.CopuleConnectRepository
import com.example.data.FirestoreTimeouts
import com.example.data.LocalChatStore
import com.example.data.MILLIS_PER_DAY
import com.example.data.PartnerConnection
import com.example.data.PartnerEvent
import com.example.data.PartnerMessage
import com.example.data.PermissionKey
import com.example.data.RemoteSnapshotData
import com.example.data.UserProfile
import com.example.data.creditExpiryMillisForCoins
import com.example.data.deductExpiryMillisForCoins
import com.example.device.RingAudioAction
import com.example.device.RingAudioRoutingPolicy
import com.example.ui.theme.AppAppearanceState
import com.example.ui.theme.DEFAULT_ACCENT_COLOR_ARGB
import com.example.ui.theme.LauncherAppPreset
import com.example.update.AppUpdateManager
import com.google.firebase.Timestamp
import java.util.Date
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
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
  fun versionCheck_matches353() {
    assertEquals("3.5.3", BuildConfig.VERSION_NAME)
    assertEquals(17, BuildConfig.VERSION_CODE)
    assertEquals(0 to "v3.5.3", AppUpdateManager.compareRemoteVersion("3.5.3"))
    assertEquals(0 to "v3.5.3", AppUpdateManager.compareRemoteVersion("v3.5.3"))
    assertEquals(0 to "v3.5.3", AppUpdateManager.compareRemoteVersion("v.3.5.3"))
    assertTrue(AppUpdateManager.compareRemoteVersion("3.4.9").first < 0)
    assertTrue(AppUpdateManager.compareRemoteVersion("3.6.0").first > 0)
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
  fun permissionsPanel_includesCallDetectionAndExcludesAccessibility() {
    assertFalse(PermissionKey.entries.any { it.key == "accessibility" })
    assertTrue(PermissionKey.entries.any { it.key == "phone_state" })
    assertTrue(PermissionKey.entries.any { it.key == "call_detection" })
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
      lastActiveMillis = now - 25_000L
    )
    assertFalse(screenOnFresh.isNetworkDisconnected(nowMillis = now))

    val screenOnStale = UserProfile(
      networkStatus = "Connected",
      screenOn = true,
      lastActiveMillis = now - 42_000L
    )
    assertTrue(screenOnStale.isNetworkDisconnected(nowMillis = now))

    val screenOffFresh = UserProfile(
      networkStatus = "Connected",
      screenOn = false,
      lastActiveMillis = now - 55_000L
    )
    assertFalse(screenOffFresh.isNetworkDisconnected(nowMillis = now))

    val screenOffStale = UserProfile(
      networkStatus = "Connected",
      screenOn = false,
      lastActiveMillis = now - 75_000L
    )
    assertTrue(screenOffStale.isNetworkDisconnected(nowMillis = now))
  }

  @Test
  fun callDetectionCodec_roundtripAndMaxLength() {
    val longName = "VeryLongContactNameForPartner".repeat(5)
    val entry = CallDetectionEntry(
      callId = "wa_12345",
      callerName = longName,
      phoneNumber = "+8801711223344",
      platform = "WhatsApp",
      status = "RINGING",
      timestampMillis = 1_750_000_000_123L
    )
    val encoded = CallDetectionCodec.encode(entry)
    assertTrue(encoded.length <= 500)
    val decoded = CallDetectionCodec.decode(encoded)
    assertEquals("wa_12345", decoded?.callId)
    assertEquals("+8801711223344", decoded?.phoneNumber)
    assertEquals("WhatsApp", decoded?.platform)
    assertEquals("RINGING", decoded?.status)
    assertEquals("INCOMING", decoded?.direction)
    assertEquals(1_750_000_000_123L, decoded?.timestampMillis)
  }

  @Test
  fun callDetectionCodec_preservesOutgoingDirectionAndDefaultsLegacyToIncoming() {
    val outgoing = CallDetectionEntry(
      callId = "sim_out_1",
      callerName = "Friend",
      phoneNumber = "+8801911002233",
      platform = "Phone Call",
      status = "RINGING",
      direction = "OUTGOING",
      timestampMillis = 1_750_000_111_000L
    )
    val encoded = CallDetectionCodec.encode(outgoing)
    assertTrue(encoded.length <= 500)
    val decoded = CallDetectionCodec.decode(encoded)
    assertEquals("OUTGOING", decoded?.direction)
    assertEquals("Friend", decoded?.callerName)
    assertEquals("+8801911002233", decoded?.phoneNumber)

    val legacyJson = """{"id":"legacy_1","name":"Mom","num":"+8801700000000","plat":"Messenger","st":"RINGING","ts":1750000000000}"""
    val legacyDecoded = CallDetectionCodec.decode(legacyJson)
    assertEquals("INCOMING", legacyDecoded?.direction)
    assertEquals("Messenger", legacyDecoded?.platform)
    assertEquals("Mom", legacyDecoded?.callerName)
  }

  @Test
  fun partnerNetworkDisconnected_compensatesDeviceClockSkewWithServerOffset() {
    val trueServerNow = 1_750_000_000_000L
    // Observer's local phone clock is 5 minutes ahead of server time
    val skewedObserverLocalNow = trueServerNow + 300_000L
    val measuredOffsetMs = skewedObserverLocalNow - trueServerNow

    // Partner synced 5 seconds ago by true server time, with partner's own clock matching server
    val partnerFresh = UserProfile(
      networkStatus = "Connected",
      screenOn = true,
      lastActiveMillis = trueServerNow - 5_000L,
      updatedAt = Timestamp(Date(trueServerNow - 5_000L))
    )
    // Without offset compensation, direct age = 305s -> false positive "Disconnected"
    assertTrue(partnerFresh.isNetworkDisconnected(nowMillis = skewedObserverLocalNow))
    // With measured serverClockOffsetMs, adjusted age = 5s -> accurately "Connected"
    assertFalse(
      partnerFresh.isNetworkDisconnected(
        nowMillis = skewedObserverLocalNow,
        serverClockOffsetMs = measuredOffsetMs
      )
    )

    // Partner synced 50 seconds ago by true server time -> still accurately "Disconnected" even with offset
    val partnerActuallyStale = partnerFresh.copy(
      lastActiveMillis = trueServerNow - 50_000L,
      updatedAt = Timestamp(Date(trueServerNow - 50_000L))
    )
    assertTrue(
      partnerActuallyStale.isNetworkDisconnected(
        nowMillis = skewedObserverLocalNow,
        serverClockOffsetMs = measuredOffsetMs
      )
    )
  }

  @Test
  fun partnerEvent_respectDeviceMode_defaultsTrue() {
    val evt = PartnerEvent(id = "ring_1", eventType = "RING_START")
    assertTrue(evt.respectDeviceMode)
  }

  @Test
  fun ringAudioRouting_toggleOn_followsNormalVibrateSilentAndDnd() {
    // Toggle ON + Normal mode + non-zero ring volume -> plays ringtone & vibrates
    assertEquals(
      RingAudioAction.PLAY_RESPECT_RINGTONE_AND_VIBRATE,
      RingAudioRoutingPolicy.resolve(
        respectDeviceMode = true,
        interruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL,
        ringerMode = AudioManager.RINGER_MODE_NORMAL,
        ringStreamVolume = 5,
        hasDndAccess = false,
        alarmStreamVolumeAfterMax = 7
      )
    )

    // Toggle ON + Vibrate mode -> vibrate only
    assertEquals(
      RingAudioAction.VIBRATE_ONLY,
      RingAudioRoutingPolicy.resolve(
        respectDeviceMode = true,
        interruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL,
        ringerMode = AudioManager.RINGER_MODE_VIBRATE,
        ringStreamVolume = 0,
        hasDndAccess = false,
        alarmStreamVolumeAfterMax = 7
      )
    )

    // Toggle ON + Normal mode with 0 ring volume -> vibrate only
    assertEquals(
      RingAudioAction.VIBRATE_ONLY,
      RingAudioRoutingPolicy.resolve(
        respectDeviceMode = true,
        interruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL,
        ringerMode = AudioManager.RINGER_MODE_NORMAL,
        ringStreamVolume = 0,
        hasDndAccess = false,
        alarmStreamVolumeAfterMax = 7
      )
    )

    // Toggle ON + Silent mode -> silent
    assertEquals(
      RingAudioAction.SILENT_NO_AUDIO_NO_VIBRATE,
      RingAudioRoutingPolicy.resolve(
        respectDeviceMode = true,
        interruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL,
        ringerMode = AudioManager.RINGER_MODE_SILENT,
        ringStreamVolume = 0,
        hasDndAccess = false,
        alarmStreamVolumeAfterMax = 7
      )
    )

    // Toggle ON + DND active -> silent
    assertEquals(
      RingAudioAction.SILENT_NO_AUDIO_NO_VIBRATE,
      RingAudioRoutingPolicy.resolve(
        respectDeviceMode = true,
        interruptionFilter = NotificationManager.INTERRUPTION_FILTER_PRIORITY,
        ringerMode = AudioManager.RINGER_MODE_NORMAL,
        ringStreamVolume = 5,
        hasDndAccess = true,
        alarmStreamVolumeAfterMax = 7
      )
    )
  }

  @Test
  fun ringAudioRouting_toggleOff_forcesFullVolumeInAllModes() {
    // Toggle OFF + Silent / Vibrate / Normal / Priority DND -> forces Alarm full volume + vibrate
    listOf(
      AudioManager.RINGER_MODE_SILENT,
      AudioManager.RINGER_MODE_VIBRATE,
      AudioManager.RINGER_MODE_NORMAL
    ).forEach { mode ->
      assertEquals(
        RingAudioAction.PLAY_FORCE_ALARM_FULL_AND_VIBRATE,
        RingAudioRoutingPolicy.resolve(
          respectDeviceMode = false,
          interruptionFilter = NotificationManager.INTERRUPTION_FILTER_PRIORITY,
          ringerMode = mode,
          ringStreamVolume = 0,
          hasDndAccess = false,
          alarmStreamVolumeAfterMax = 7
        )
      )
    }

    // Total Silence DND without DND access -> falls back to Media full volume + vibrate
    assertEquals(
      RingAudioAction.PLAY_FORCE_MEDIA_FULL_AND_VIBRATE,
      RingAudioRoutingPolicy.resolve(
        respectDeviceMode = false,
        interruptionFilter = NotificationManager.INTERRUPTION_FILTER_NONE,
        ringerMode = AudioManager.RINGER_MODE_SILENT,
        ringStreamVolume = 0,
        hasDndAccess = false,
        alarmStreamVolumeAfterMax = 7
      )
    )

    // Alarm stream blocked at 0 -> falls back to Media full volume + vibrate
    assertEquals(
      RingAudioAction.PLAY_FORCE_MEDIA_FULL_AND_VIBRATE,
      RingAudioRoutingPolicy.resolve(
        respectDeviceMode = false,
        interruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL,
        ringerMode = AudioManager.RINGER_MODE_SILENT,
        ringStreamVolume = 0,
        hasDndAccess = true,
        alarmStreamVolumeAfterMax = 0
      )
    )
  }

  @Test
  fun connectByCode_confirmsServerOrRetriesAfterStreamResetOnWriteTimeout() = runBlocking {
    val bobCode = "CC-xuf6xg4tts8jdaik62jcjs5sci0t"
    val aliceUid = "alice_uid_1"
    val bobUid = "bob_uid_2"
    val connId = "${aliceUid}_${bobUid}"
    val ts = Timestamp(Date(System.currentTimeMillis() - 10_000L))

    // Case 1: commit succeeded on server right before client timeout -> server probe confirms and succeeds
    val confirmedGateway = object : ConnectionFirestoreGateway {
      override suspend fun getUserDoc(uid: String) = RemoteSnapshotData(uid, false)
      override suspend fun commitEnsureProfileBatch(uid: String, userPayload: Map<String, Any?>?, code: String, codePayload: Map<String, Any?>?) = Unit
      override suspend fun queryOwnedActiveConnections(uid: String) = emptyList<RemoteSnapshotData>()
      override suspend fun deleteLegacyTelemetryDoc(uid: String, category: String) = Unit
      override suspend fun getConnectionCodeDoc(code: String, fromServer: Boolean): RemoteSnapshotData {
        val committed = connExists
        return RemoteSnapshotData(
          id = code,
          exists = true,
          data = mapOf(
            "code" to code,
            "ownerUid" to bobUid,
            "ownerName" to "Maaaa",
            "activeOwnerCount" to if (committed) 1L else 0L,
            "activeOwnerInitiatorUid" to if (committed) aliceUid else null,
            "createdAt" to ts
          )
        )
      }
      var connExists = false
      override suspend fun getConnectionDoc(connIdArg: String, fromServer: Boolean) =
        RemoteSnapshotData(
          id = connIdArg,
          exists = connExists,
          data = if (connExists) mapOf("status" to "ACTIVE", "initiatorUid" to aliceUid, "ownerUid" to bobUid, "createdAt" to ts) else emptyMap()
        )
      override suspend fun commitConnectBatch(connId: String, connPayload: Map<String, Any?>, code: String, codeUpdates: Map<String, Any?>) {
        connExists = true
        delay(600L)
      }
      override suspend fun commitSetConnectionStatusBatch(connId: String, connUpdates: Map<String, Any?>, code: String?, codeUpdates: Map<String, Any?>?) = Unit
      override suspend fun updateConnectionCodeOwnerStatus(code: String, uid: String, activeOwnerCount: Int, activeInitiatorUid: String?) = true
      override suspend fun hasConnectionOnServer(uid: String, requireActive: Boolean) = false
      override fun observeUserProfile(uid: String): Flow<UserProfile?> = flowOf(null)
      override fun observeConnections(uid: String): Flow<List<PartnerConnection>> = flowOf(emptyList())
    }
    val repo1 = CopuleConnectRepository(
      authProvider = { aliceUid },
      gateway = confirmedGateway,
      timeouts = FirestoreTimeouts(readTimeoutMs = 400L, writeTimeoutMs = 120L, profileSyncTimeoutMs = 300L)
    )
    val res1 = repo1.connectByCode(bobCode, "Maaaa", UserProfile(userId = aliceUid, displayName = "Alice", connectionCode = "CC-alice1234567890"), 0)
    assertTrue("Expected server confirmation on commit timeout", res1.isSuccess)
    assertEquals(connId, res1.getOrNull())

    // Case 2: first commit stalled on wedged stream -> resetNetworkStream called -> retry succeeds
    val attempts = AtomicInteger(0)
    val resets = AtomicInteger(0)
    val retryGateway = object : ConnectionFirestoreGateway {
      override suspend fun getUserDoc(uid: String) = RemoteSnapshotData(uid, false)
      override suspend fun commitEnsureProfileBatch(uid: String, userPayload: Map<String, Any?>?, code: String, codePayload: Map<String, Any?>?) = Unit
      override suspend fun queryOwnedActiveConnections(uid: String) = emptyList<RemoteSnapshotData>()
      override suspend fun deleteLegacyTelemetryDoc(uid: String, category: String) = Unit
      override suspend fun getConnectionCodeDoc(code: String, fromServer: Boolean) =
        RemoteSnapshotData(code, true, mapOf("code" to code, "ownerUid" to bobUid, "ownerName" to "Maaaa", "activeOwnerCount" to 0L, "createdAt" to ts))
      override suspend fun getConnectionDoc(connIdArg: String, fromServer: Boolean) = RemoteSnapshotData(connIdArg, false)
      override suspend fun commitConnectBatch(connId: String, connPayload: Map<String, Any?>, code: String, codeUpdates: Map<String, Any?>) {
        if (attempts.incrementAndGet() == 1) {
          delay(600L)
        }
      }
      override suspend fun resetNetworkStream() {
        resets.incrementAndGet()
      }
      override suspend fun commitSetConnectionStatusBatch(connId: String, connUpdates: Map<String, Any?>, code: String?, codeUpdates: Map<String, Any?>?) = Unit
      override suspend fun updateConnectionCodeOwnerStatus(code: String, uid: String, activeOwnerCount: Int, activeInitiatorUid: String?) = true
      override suspend fun hasConnectionOnServer(uid: String, requireActive: Boolean) = false
      override fun observeUserProfile(uid: String): Flow<UserProfile?> = flowOf(null)
      override fun observeConnections(uid: String): Flow<List<PartnerConnection>> = flowOf(emptyList())
    }
    val repo2 = CopuleConnectRepository(
      authProvider = { aliceUid },
      gateway = retryGateway,
      timeouts = FirestoreTimeouts(readTimeoutMs = 400L, writeTimeoutMs = 120L, profileSyncTimeoutMs = 300L)
    )
    val res2 = repo2.connectByCode(bobCode, "Maaaa", UserProfile(userId = aliceUid, displayName = "Alice", connectionCode = "CC-alice1234567890"), 0)
    assertTrue("Expected retry after stream reset to succeed", res2.isSuccess)
    assertEquals(1, resets.get())
    assertEquals(2, attempts.get())
  }
}
