package com.example

import com.example.data.LivePartnerStateHub
import com.example.data.UserProfile
import com.example.device.ClockOffsetEstimator
import com.example.device.NetworkAssessment
import com.example.device.NetworkReachabilityState
import com.example.device.NetworkTransitionEvaluator
import com.example.device.PresenceState
import com.example.device.SessionOrderingPolicy
import com.example.device.SyncBackoffPolicy
import com.example.device.SyncComponent
import com.example.device.SyncDiagnosticLog
import com.example.device.SyncEventType
import com.example.device.SyncHealthEvaluator
import com.example.device.SyncReconnectBus
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class BackgroundSyncPresenceUnitTest {

    @Test
    fun presenceState_wireRoundtripAndNormalization() {
        PresenceState.entries.forEach { state ->
            assertEquals(state, PresenceState.fromWire(state.toWireOnlineStatus()))
            assertEquals(state, PresenceState.fromWire(" ${state.toWireOnlineStatus().lowercase()} "))
        }
        assertEquals(PresenceState.OFFLINE, PresenceState.fromWire("unknown_status"))
        assertEquals(PresenceState.OFFLINE, PresenceState.fromWire(null))
    }

    @Test
    fun networkTransitionEvaluator_distinguishesValidatedCaptiveGraceAndAck() {
        val now = 1_750_000_000_000L

        // Validated internet is always connected
        assertTrue(
            NetworkTransitionEvaluator.shouldTreatAsConnected(
                hasAnyTransport = true,
                hasValidatedInternet = true,
                isCaptiveOrSuspended = false,
                lastTransportChangeMs = 0L,
                lastServerAckMs = 0L,
                nowMs = now
            )
        )

        // Captive portal or suspended transport is never connected
        assertFalse(
            NetworkTransitionEvaluator.shouldTreatAsConnected(
                hasAnyTransport = true,
                hasValidatedInternet = true,
                isCaptiveOrSuspended = true,
                lastTransportChangeMs = now - 500L,
                lastServerAckMs = now - 500L,
                nowMs = now
            )
        )

        // Unvalidated Wi-Fi right after transport switch stays connected inside 5.5s grace window
        assertTrue(
            NetworkTransitionEvaluator.shouldTreatAsConnected(
                hasAnyTransport = true,
                hasValidatedInternet = false,
                isCaptiveOrSuspended = false,
                lastTransportChangeMs = now - 3_000L,
                lastServerAckMs = 0L,
                nowMs = now
            )
        )

        // Unvalidated network stays connected while server ack was recent (<= 18s)
        assertTrue(
            NetworkTransitionEvaluator.shouldTreatAsConnected(
                hasAnyTransport = true,
                hasValidatedInternet = false,
                isCaptiveOrSuspended = false,
                lastTransportChangeMs = now - 30_000L,
                lastServerAckMs = now - 12_000L,
                nowMs = now
            )
        )

        // Unvalidated network with expired grace AND stale server ack is treated as disconnected/degraded
        assertFalse(
            NetworkTransitionEvaluator.shouldTreatAsConnected(
                hasAnyTransport = true,
                hasValidatedInternet = false,
                isCaptiveOrSuspended = false,
                lastTransportChangeMs = now - 25_000L,
                lastServerAckMs = now - 25_000L,
                nowMs = now
            )
        )
    }

    @Test
    fun networkTransitionEvaluator_resolvesLocalPresenceLifecycleStates() {
        assertEquals(
            PresenceState.OFFLINE,
            NetworkTransitionEvaluator.resolveLocalPresenceState(
                assessment = NetworkAssessment(
                    hasAnyTransport = false,
                    hasValidatedInternet = false,
                    isCaptiveOrSuspended = false,
                    transportType = "NONE"
                ),
                consecutiveSyncFailures = 0,
                isServiceRunning = true
            )
        )
        assertEquals(
            PresenceState.DEGRADED,
            NetworkTransitionEvaluator.resolveLocalPresenceState(
                assessment = NetworkAssessment(
                    hasAnyTransport = true,
                    hasValidatedInternet = false,
                    isCaptiveOrSuspended = false,
                    transportType = "WIFI",
                    withinTransitionGrace = false
                ),
                consecutiveSyncFailures = 0,
                isServiceRunning = true
            )
        )
        assertEquals(
            PresenceState.RECONNECTING,
            NetworkTransitionEvaluator.resolveLocalPresenceState(
                assessment = NetworkAssessment(
                    hasAnyTransport = true,
                    hasValidatedInternet = true,
                    isCaptiveOrSuspended = false,
                    transportType = "WIFI"
                ),
                consecutiveSyncFailures = 3,
                isServiceRunning = true
            )
        )
        assertEquals(
            PresenceState.CONNECTING,
            NetworkTransitionEvaluator.resolveLocalPresenceState(
                assessment = NetworkAssessment(
                    hasAnyTransport = true,
                    hasValidatedInternet = true,
                    isCaptiveOrSuspended = false,
                    transportType = "WIFI"
                ),
                consecutiveSyncFailures = 0,
                isServiceRunning = false
            )
        )
        assertEquals(
            PresenceState.ONLINE,
            NetworkTransitionEvaluator.resolveLocalPresenceState(
                assessment = NetworkAssessment(
                    hasAnyTransport = true,
                    hasValidatedInternet = true,
                    isCaptiveOrSuspended = false,
                    transportType = "CELLULAR"
                ),
                consecutiveSyncFailures = 0,
                isServiceRunning = true
            )
        )
    }

    @Test
    fun syncBackoffPolicy_scalesExponentiallyAndHonorsBounds() {
        val a0 = SyncBackoffPolicy.computeDelayMs(attempt = 0, baseDelayMs = 1_500L, maxDelayMs = 45_000L, randomUnit = 0.5)
        val a1 = SyncBackoffPolicy.computeDelayMs(attempt = 1, baseDelayMs = 1_500L, maxDelayMs = 45_000L, randomUnit = 0.5)
        val a2 = SyncBackoffPolicy.computeDelayMs(attempt = 2, baseDelayMs = 1_500L, maxDelayMs = 45_000L, randomUnit = 0.5)
        val a10 = SyncBackoffPolicy.computeDelayMs(attempt = 10, baseDelayMs = 1_500L, maxDelayMs = 45_000L, randomUnit = 1.0)
        assertEquals(1_500L, a0)
        assertEquals(3_000L, a1)
        assertEquals(6_000L, a2)
        assertEquals(45_000L, a10)
    }

    @Test
    fun sessionOrderingPolicy_rejectsCachedAndOutOfOrderStalePresence() {
        val baseTs = 1_750_000_000_000L

        // Same-timestamp cached snapshot must not overwrite already-accepted presence
        assertFalse(
            SessionOrderingPolicy.shouldAcceptIncomingPresence(
                existingSessionId = "sess_1",
                existingHeartbeatSeq = 10L,
                existingTimestampMs = baseTs,
                incomingSessionId = "sess_1",
                incomingHeartbeatSeq = 10L,
                incomingTimestampMs = baseTs,
                fromCache = true
            )
        )

        // Lower heartbeatSeq in same session is rejected
        assertFalse(
            SessionOrderingPolicy.shouldAcceptIncomingPresence(
                existingSessionId = "sess_1",
                existingHeartbeatSeq = 15L,
                existingTimestampMs = baseTs,
                incomingSessionId = "sess_1",
                incomingHeartbeatSeq = 14L,
                incomingTimestampMs = baseTs + 500L,
                fromCache = false
            )
        )

        // Higher heartbeatSeq in same session is accepted
        assertTrue(
            SessionOrderingPolicy.shouldAcceptIncomingPresence(
                existingSessionId = "sess_1",
                existingHeartbeatSeq = 15L,
                existingTimestampMs = baseTs,
                incomingSessionId = "sess_1",
                incomingHeartbeatSeq = 16L,
                incomingTimestampMs = baseTs + 1_000L,
                fromCache = false
            )
        )

        // Strictly older snapshot from a previous session is rejected
        assertFalse(
            SessionOrderingPolicy.shouldAcceptIncomingPresence(
                existingSessionId = "sess_new",
                existingHeartbeatSeq = 2L,
                existingTimestampMs = baseTs,
                incomingSessionId = "sess_old",
                incomingHeartbeatSeq = 99L,
                incomingTimestampMs = baseTs - 3_000L,
                fromCache = false
            )
        )

        // Newer restarted session resets heartbeatSeq and is accepted based on fresher timestamp
        assertTrue(
            SessionOrderingPolicy.shouldAcceptIncomingPresence(
                existingSessionId = "sess_old",
                existingHeartbeatSeq = 99L,
                existingTimestampMs = baseTs,
                incomingSessionId = "sess_restarted",
                incomingHeartbeatSeq = 1L,
                incomingTimestampMs = baseTs + 5_000L,
                fromCache = false
            )
        )
    }

    @Test
    fun syncHealthEvaluator_detectsStalledLoopsDeadListenersAndStaleHeartbeats() {
        val now = 1_750_000_000_000L
        assertTrue(
            SyncHealthEvaluator.isHealthy(
                nowMs = now,
                hasValidatedInternet = true,
                isSharingActive = true,
                loopsStarted = true,
                listenersHealthy = true,
                lastLoopTickMs = now - 30_000L,
                lastServerAckMs = now - 20_000L,
                lastHeartbeatSentMs = now - 20_000L,
                consecutiveFailures = 0
            )
        )

        // Dead listener stream triggers recovery
        assertFalse(
            SyncHealthEvaluator.isHealthy(
                nowMs = now,
                hasValidatedInternet = true,
                isSharingActive = false,
                loopsStarted = true,
                listenersHealthy = false,
                lastLoopTickMs = now - 10_000L,
                lastServerAckMs = now - 10_000L,
                lastHeartbeatSentMs = 0L,
                consecutiveFailures = 0
            )
        )

        // Stalled sharer heartbeat while online (>180s) triggers recovery
        assertFalse(
            SyncHealthEvaluator.isHealthy(
                nowMs = now,
                hasValidatedInternet = true,
                isSharingActive = true,
                loopsStarted = true,
                listenersHealthy = true,
                lastLoopTickMs = now - 10_000L,
                lastServerAckMs = now - 200_000L,
                lastHeartbeatSentMs = now - 200_000L,
                consecutiveFailures = 0
            )
        )
    }

    @Test
    fun userProfile_resolvePresenceState_handlesExplicitOfflineDegradedAndReconnecting() {
        val now = 1_750_000_000_000L
        val explicitOffline = UserProfile(
            networkStatus = "Connected",
            onlineStatus = "OFFLINE",
            screenOn = true,
            lastActiveMillis = now - 2_000L
        )
        assertTrue(explicitOffline.isNetworkDisconnected(nowMillis = now))
        assertEquals(PresenceState.OFFLINE, explicitOffline.resolvePresenceState(nowMillis = now))

        val degradedUnvalidated = UserProfile(
            networkStatus = "Connected",
            onlineStatus = "ONLINE",
            hasValidatedInternet = false,
            screenOn = true,
            lastActiveMillis = now - 5_000L
        )
        assertEquals(PresenceState.DEGRADED, degradedUnvalidated.resolvePresenceState(nowMillis = now))

        val reconnectingFresh = UserProfile(
            networkStatus = "Connected",
            onlineStatus = "RECONNECTING",
            hasValidatedInternet = true,
            screenOn = true,
            lastActiveMillis = now - 4_000L
        )
        assertEquals(PresenceState.RECONNECTING, reconnectingFresh.resolvePresenceState(nowMillis = now))

        val staleReconnecting = reconnectingFresh.copy(lastActiveMillis = now - 45_000L)
        assertEquals(PresenceState.OFFLINE, staleReconnecting.resolvePresenceState(nowMillis = now))
    }

    @Test
    fun syncHealthEvaluator_ignoresHeartbeatStalenessWhileOffline() {
        val now = 1_750_000_000_000L
        assertTrue(
            SyncHealthEvaluator.isHealthy(
                nowMs = now,
                hasValidatedInternet = false,
                isSharingActive = true,
                loopsStarted = true,
                listenersHealthy = true,
                lastLoopTickMs = now - 15_000L,
                lastServerAckMs = now - 300_000L,
                lastHeartbeatSentMs = now - 300_000L,
                consecutiveFailures = 5
            )
        )
    }

    @Test
    fun livePartnerStateHub_and_syncReconnectBus_preventStaleOverwriteAndIncrementGeneration() {
        val partnerUid = "test_partner_ordering_uid"
        LivePartnerStateHub.clearPartner(partnerUid)
        val now = 1_750_000_000_000L
        val fresh = UserProfile(
            id = partnerUid,
            userId = partnerUid,
            foregroundAppName = "YouTube",
            networkStatus = "Connected",
            onlineStatus = "ONLINE",
            sessionId = "s_live",
            heartbeatSeq = 20L,
            lastActiveMillis = now,
            updatedAt = Timestamp(Date(now))
        )
        LivePartnerStateHub.updatePresence(partnerUid, fresh, fromCache = false)
        assertEquals("YouTube", LivePartnerStateHub.partnerProfiles.value[partnerUid]?.foregroundAppName)

        // Stale heartbeatSeq from cache must NOT replace YouTube with WhatsApp
        val stale = fresh.copy(
            foregroundAppName = "WhatsApp",
            heartbeatSeq = 18L,
            lastActiveMillis = now - 5_000L,
            updatedAt = Timestamp(Date(now - 5_000L))
        )
        LivePartnerStateHub.updatePresence(partnerUid, stale, fromCache = true)
        assertEquals("YouTube", LivePartnerStateHub.partnerProfiles.value[partnerUid]?.foregroundAppName)
        LivePartnerStateHub.clearPartner(partnerUid)

        SyncReconnectBus.triggerReconnect("unit_test_reconnect")
        assertEquals("unit_test_reconnect", SyncReconnectBus.lastReason)
        assertTrue(SyncReconnectBus.reconnectGeneration.value > 0L)
    }

    @Test
    fun networkReachabilityState_distinguishesTransportValidationAndBackendFailure() {
        val noTransport = NetworkAssessment(
            hasAnyTransport = false,
            hasValidatedInternet = false,
            isCaptiveOrSuspended = false,
            transportType = "NONE",
            backendReachable = true,
            backendFailureCount = 0
        )
        assertFalse(noTransport.canAttemptBackendSync)
        assertEquals(NetworkReachabilityState.NO_NETWORK, noTransport.resolveReachabilityState())

        val unvalidatedWifi = NetworkAssessment(
            hasAnyTransport = true,
            hasValidatedInternet = false,
            isCaptiveOrSuspended = false,
            transportType = "WIFI",
            withinTransitionGrace = true,
            backendReachable = true,
            backendFailureCount = 0
        )
        assertTrue(unvalidatedWifi.canAttemptBackendSync)
        assertEquals(NetworkReachabilityState.NETWORK_AVAILABLE, unvalidatedWifi.resolveReachabilityState())

        val validatedWifi = NetworkAssessment(
            hasAnyTransport = true,
            hasValidatedInternet = true,
            isCaptiveOrSuspended = false,
            transportType = "WIFI",
            backendReachable = true,
            backendFailureCount = 0
        )
        assertTrue(
            validatedWifi.resolveReachabilityState() == NetworkReachabilityState.INTERNET_VALIDATED ||
                validatedWifi.resolveReachabilityState() == NetworkReachabilityState.BACKEND_CONNECTED
        )
        assertEquals(
            NetworkReachabilityState.SYNC_DEGRADED,
            validatedWifi.copy(backendReachable = true, backendFailureCount = 2).resolveReachabilityState()
        )
        assertEquals(
            NetworkReachabilityState.BACKEND_UNREACHABLE,
            validatedWifi.copy(backendReachable = false, backendFailureCount = 3).resolveReachabilityState()
        )
    }

    @Test
    fun clockOffsetEstimator_estimatesFromValidRoundTripAndRejectsStalePackets() {
        // Device clock is +5,000ms ahead of server; RTT is 200ms
        val writeStart = 1_750_000_005_000L
        val roundTripEnd = 1_750_000_005_200L
        val serverTimestamp = 1_750_000_000_100L
        val offset = ClockOffsetEstimator.estimateFromRoundTrip(writeStart, roundTripEnd, serverTimestamp)
        assertEquals(5_000L, offset)

        // Reject RTT > MAX_MEASUREMENT_RTT_MS (e.g. stale delayed response)
        assertNull(
            ClockOffsetEstimator.estimateFromRoundTrip(
                writeStartMs = writeStart,
                roundTripEndMs = writeStart + 12_000L,
                serverTimestampMs = serverTimestamp
            )
        )
        assertNull(ClockOffsetEstimator.estimateFromRoundTrip(0L, roundTripEnd, serverTimestamp))
    }

    @Test
    fun syncHealthEvaluator_isPipelineHealthy_detectsStalledPresenceLoopAndConnectorSilentSocket() {
        val now = 1_750_000_000_000L
        // Sharer with healthy presence loop
        assertTrue(
            SyncHealthEvaluator.isPipelineHealthy(
                nowMs = now,
                canAttemptBackendSync = true,
                isSharingActive = true,
                hasActiveConnection = true,
                loopsStarted = true,
                listenersHealthy = true,
                lastPresenceLoopTickMs = now - 15_000L,
                lastRelayActivityMs = now - 20_000L,
                lastServerAckMs = now - 20_000L,
                lastHeartbeatSentMs = now - 20_000L,
                consecutiveFailures = 0
            )
        )

        // Sharer whose presenceLoop stalled (> 90s) is caught even if supervisor runs separately
        assertFalse(
            SyncHealthEvaluator.isPipelineHealthy(
                nowMs = now,
                canAttemptBackendSync = true,
                isSharingActive = true,
                hasActiveConnection = true,
                loopsStarted = true,
                listenersHealthy = true,
                lastPresenceLoopTickMs = now - 110_000L,
                lastRelayActivityMs = now - 20_000L,
                lastServerAckMs = now - 20_000L,
                lastHeartbeatSentMs = now - 20_000L,
                consecutiveFailures = 0
            )
        )

        // Connector with silent dead gRPC relay socket (> 180s without inbound relay activity) is caught
        assertFalse(
            SyncHealthEvaluator.isPipelineHealthy(
                nowMs = now,
                canAttemptBackendSync = true,
                isSharingActive = false,
                hasActiveConnection = true,
                loopsStarted = true,
                listenersHealthy = true,
                lastPresenceLoopTickMs = 0L,
                lastRelayActivityMs = now - 210_000L,
                lastServerAckMs = now - 210_000L,
                lastHeartbeatSentMs = 0L,
                consecutiveFailures = 0
            )
        )
    }

    @Test
    fun userProfile_dozeScreenOffAndRelayCodec_distinguishDegradedFromDisconnected() {
        val now = 1_750_000_000_000L
        // Screen-off partner in Doze mode (8 min since last heartbeat, live session active) must NOT show Disconnected
        val dozePartner = UserProfile(
            networkStatus = "Connected",
            onlineStatus = "ONLINE",
            screenOn = false,
            heartbeatSeq = 42L,
            networkReachability = NetworkReachabilityState.BACKEND_CONNECTED.wireName,
            hasValidatedInternet = true,
            usageAccessGranted = true,
            lastForegroundAppSyncMillis = now - 480_000L,
            lastDeviceTelemetrySyncMillis = now - 480_000L,
            lastActiveMillis = now - 480_000L
        )
        assertFalse(dozePartner.isNetworkDisconnected(nowMillis = now))
        assertTrue(dozePartner.isSyncDegraded(nowMillis = now))

        // After > 12 min screen-off with zero heartbeat, marks disconnected
        val trulyTimedOut = dozePartner.copy(lastActiveMillis = now - 780_000L)
        assertTrue(trulyTimedOut.isNetworkDisconnected(nowMillis = now))

        // Explicit NO_NETWORK always marks disconnected
        val noNetPartner = dozePartner.copy(
            lastActiveMillis = now - 3_000L,
            networkReachability = NetworkReachabilityState.NO_NETWORK.wireName
        )
        assertTrue(noNetPartner.isNetworkDisconnected(nowMillis = now))
    }

    @Test
    fun syncDiagnosticLog_capsBufferAndRedactsPii() {
        SyncDiagnosticLog.clear()
        val redacted = SyncDiagnosticLog.sanitizeText(
            "User john.doe@example.com phone +8801712345678 failed token=AIzaSyDummySecretValue12345"
        )
        assertFalse(redacted.contains("john.doe@example.com"))
        assertFalse(redacted.contains("01712345678"))
        assertFalse(redacted.contains("AIzaSyDummySecretValue12345"))

        for (i in 1..250) {
            SyncDiagnosticLog.record(
                component = SyncComponent.SERVICE,
                eventType = SyncEventType.SYNC_WATCHDOG_TRIGGERED,
                success = true,
                stage = "tick_$i",
                detail = "user=test@example.com"
            )
        }
        val recorded = SyncDiagnosticLog.events.value
        assertEquals(SyncDiagnosticLog.MAX_ENTRIES, recorded.size)
        assertFalse(recorded.last().detail.contains("test@example.com"))
        SyncDiagnosticLog.clear()
    }
}
