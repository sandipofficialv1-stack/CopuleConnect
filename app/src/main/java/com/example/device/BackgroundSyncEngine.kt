package com.example.device

import android.content.Context
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min
import kotlin.math.pow

/**
 * Authoritative internal presence lifecycle states mapped cleanly to existing UI labels.
 */
enum class PresenceState {
    ONLINE,
    CONNECTING,
    RECONNECTING,
    DEGRADED,
    OFFLINE;

    fun toWireOnlineStatus(): String = when (this) {
        ONLINE -> "ONLINE"
        CONNECTING -> "CONNECTING"
        RECONNECTING -> "RECONNECTING"
        DEGRADED -> "DEGRADED"
        OFFLINE -> "OFFLINE"
    }

    companion object {
        fun fromWire(value: String?): PresenceState {
            return when (value?.trim()?.uppercase()) {
                "ONLINE" -> ONLINE
                "CONNECTING" -> CONNECTING
                "RECONNECTING" -> RECONNECTING
                "DEGRADED" -> DEGRADED
                "OFFLINE" -> OFFLINE
                else -> OFFLINE
            }
        }
    }
}

/**
 * Multi-state network + backend reachability model distinguishing device transport availability
 * from internet validation and Firebase backend reachability so transient backend errors
 * never masquerade as NO_NETWORK.
 */
enum class NetworkReachabilityState(val label: String) {
    NO_NETWORK("No Network"),
    NETWORK_AVAILABLE("Network Available"),
    INTERNET_VALIDATED("Internet Validated"),
    BACKEND_CONNECTED("Connected"),
    BACKEND_UNREACHABLE("Backend Unreachable"),
    SYNCING("Syncing"),
    SYNC_DEGRADED("Sync Delayed"),
    OFFLINE("Offline");

    val wireName: String get() = name

    fun isTransportPresent(): Boolean = this != NO_NETWORK && this != OFFLINE
}

data class NetworkAssessment(
    val hasAnyTransport: Boolean,
    val hasValidatedInternet: Boolean,
    val isCaptiveOrSuspended: Boolean,
    val transportType: String,
    val withinTransitionGrace: Boolean = false,
    val backendReachable: Boolean = true,
    val backendFailureCount: Int = 0
) {
    /**
     * Device can attempt network I/O whenever a non-captive, non-suspended internet-capable transport exists,
     * even if Android's captive-portal validation probe is momentarily delayed.
     */
    val canAttemptBackendSync: Boolean
        get() = hasAnyTransport && !isCaptiveOrSuspended

    val isEffectivelyConnected: Boolean
        get() = hasAnyTransport && !isCaptiveOrSuspended && (hasValidatedInternet || withinTransitionGrace)

    fun toNetworkStatusLabel(): String = if (isEffectivelyConnected) "Connected" else "Disconnected"

    fun resolveReachabilityState(isSyncingNow: Boolean = false, isDozeOrDegraded: Boolean = false): NetworkReachabilityState {
        if (!hasAnyTransport) return NetworkReachabilityState.NO_NETWORK
        if (isCaptiveOrSuspended) return NetworkReachabilityState.OFFLINE
        if (isSyncingNow) return NetworkReachabilityState.SYNCING
        if (!backendReachable || backendFailureCount >= 3) return NetworkReachabilityState.BACKEND_UNREACHABLE
        if (!hasValidatedInternet) {
            return if (withinTransitionGrace) {
                NetworkReachabilityState.NETWORK_AVAILABLE
            } else {
                NetworkReachabilityState.SYNC_DEGRADED
            }
        }
        if (isDozeOrDegraded || backendFailureCount in 1..2) {
            return NetworkReachabilityState.SYNC_DEGRADED
        }
        return if (backendFailureCount == 0 && SyncHealthTracker.getLastServerAckMs() > 0L) {
            NetworkReachabilityState.BACKEND_CONNECTED
        } else {
            NetworkReachabilityState.INTERNET_VALIDATED
        }
    }
}

/**
 * Pure Kotlin helper for evaluating transport switches, debounced network loss, and validation.
 */
object NetworkTransitionEvaluator {
    const val SWITCH_LOSS_DEBOUNCE_MS = 1_500L
    const val VALIDATION_GRACE_WINDOW_MS = 5_500L
    const val RECENT_SERVER_ACK_TRUST_MS = 18_000L

    fun shouldTreatAsConnected(
        hasAnyTransport: Boolean,
        hasValidatedInternet: Boolean,
        isCaptiveOrSuspended: Boolean,
        lastTransportChangeMs: Long,
        lastServerAckMs: Long,
        nowMs: Long
    ): Boolean {
        if (!hasAnyTransport || isCaptiveOrSuspended) return false
        if (hasValidatedInternet) return true
        val sinceChange = if (lastTransportChangeMs > 0L) (nowMs - lastTransportChangeMs).coerceAtLeast(0L) else Long.MAX_VALUE
        if (sinceChange <= VALIDATION_GRACE_WINDOW_MS) return true
        val sinceServerAck = if (lastServerAckMs > 0L) (nowMs - lastServerAckMs).coerceAtLeast(0L) else Long.MAX_VALUE
        return sinceServerAck <= RECENT_SERVER_ACK_TRUST_MS
    }

    fun resolveLocalPresenceState(
        assessment: NetworkAssessment,
        consecutiveSyncFailures: Int,
        isServiceRunning: Boolean
    ): PresenceState {
        if (!assessment.hasAnyTransport || assessment.isCaptiveOrSuspended) return PresenceState.OFFLINE
        if (!assessment.isEffectivelyConnected) return PresenceState.DEGRADED
        if (consecutiveSyncFailures >= 3) return PresenceState.RECONNECTING
        if (!isServiceRunning) return PresenceState.CONNECTING
        return PresenceState.ONLINE
    }

    fun resolveReachabilityState(
        hasAnyTransport: Boolean,
        hasValidatedInternet: Boolean,
        isCaptiveOrSuspended: Boolean,
        consecutiveBackendFailures: Int,
        lastServerAckMs: Long,
        nowMs: Long,
        recentAckWindowMs: Long = 120_000L
    ): NetworkReachabilityState {
        if (!hasAnyTransport) return NetworkReachabilityState.NO_NETWORK
        if (isCaptiveOrSuspended) return NetworkReachabilityState.OFFLINE
        if (consecutiveBackendFailures >= 3) return NetworkReachabilityState.BACKEND_UNREACHABLE
        if (!hasValidatedInternet) {
            return if (lastServerAckMs > 0L && (nowMs - lastServerAckMs) <= RECENT_SERVER_ACK_TRUST_MS) {
                NetworkReachabilityState.NETWORK_AVAILABLE
            } else {
                NetworkReachabilityState.SYNC_DEGRADED
            }
        }
        if (consecutiveBackendFailures in 1..2) return NetworkReachabilityState.SYNC_DEGRADED
        val hasRecentAck = lastServerAckMs > 0L && (nowMs - lastServerAckMs).coerceAtLeast(0L) <= recentAckWindowMs
        return if (hasRecentAck) {
            NetworkReachabilityState.BACKEND_CONNECTED
        } else {
            NetworkReachabilityState.INTERNET_VALIDATED
        }
    }
}

/**
 * Pure Kotlin round-trip clock-offset estimator so cached/historical Firestore packet timestamps
 * never poison clock skew math.
 */
object ClockOffsetEstimator {
    const val MAX_MEASUREMENT_RTT_MS = 8_000L
    const val MAX_VALID_OFFSET_MS = 30L * 86_400_000L

    fun estimateFromRoundTrip(
        writeStartMs: Long,
        roundTripEndMs: Long,
        serverTimestampMs: Long
    ): Long? {
        if (writeStartMs <= 0L || roundTripEndMs < writeStartMs || serverTimestampMs <= 0L) return null
        val rttMs = roundTripEndMs - writeStartMs
        if (rttMs > MAX_MEASUREMENT_RTT_MS) return null
        val estimatedLocalMidpointMs = writeStartMs + (rttMs / 2L)
        val offset = estimatedLocalMidpointMs - serverTimestampMs
        return offset.takeIf { kotlin.math.abs(it) <= MAX_VALID_OFFSET_MS }
    }
}

/**
 * Pure Kotlin exponential backoff + jitter policy for Firestore stream retries and watchdog recovery.
 */
object SyncBackoffPolicy {
    fun computeDelayMs(
        attempt: Int,
        baseDelayMs: Long = 1_500L,
        maxDelayMs: Long = 45_000L,
        jitterFactor: Double = 0.25,
        randomUnit: Double = 0.5
    ): Long {
        val safeAttempt = attempt.coerceIn(0, 12)
        val raw = (baseDelayMs * 2.0.pow(safeAttempt)).toLong().coerceAtLeast(baseDelayMs)
        val capped = min(raw, maxDelayMs)
        val clampedRand = randomUnit.coerceIn(0.0, 1.0)
        val jitterRange = (capped * jitterFactor).toLong()
        val delta = ((clampedRand * 2.0 - 1.0) * jitterRange).toLong()
        return (capped + delta).coerceIn(500L, maxDelayMs)
    }
}

/**
 * Pure Kotlin monotonic session ordering guard preventing older/cached presence writes from
 * overwriting newer active sessions (e.g. stale multi-device or delayed out-of-order writes).
 */
object SessionOrderingPolicy {
    fun shouldAcceptIncomingPresence(
        existingSessionId: String,
        existingHeartbeatSeq: Long,
        existingTimestampMs: Long,
        incomingSessionId: String,
        incomingHeartbeatSeq: Long,
        incomingTimestampMs: Long,
        fromCache: Boolean
    ): Boolean {
        if (fromCache && existingTimestampMs > 0L && incomingTimestampMs <= existingTimestampMs) {
            return false
        }
        val sameSession = existingSessionId.isNotBlank() &&
            incomingSessionId.isNotBlank() &&
            existingSessionId == incomingSessionId
        if (sameSession && existingHeartbeatSeq > 0L && incomingHeartbeatSeq > 0L) {
            if (incomingHeartbeatSeq < existingHeartbeatSeq) {
                return false
            }
        }
        if (!sameSession && existingTimestampMs > 0L && incomingTimestampMs > 0L) {
            // Reject packets strictly older than the currently accepted session's latest snapshot
            // with 1500ms slack for minor timestamp serialization jitter.
            if (incomingTimestampMs + 1_500L < existingTimestampMs) {
                return false
            }
        }
        return true
    }
}

/**
 * Pure Kotlin evaluator determining whether active sync components have stalled and require recovery.
 */
object SyncHealthEvaluator {
    fun isHealthy(
        nowMs: Long,
        hasValidatedInternet: Boolean,
        isSharingActive: Boolean,
        loopsStarted: Boolean,
        listenersHealthy: Boolean,
        lastLoopTickMs: Long,
        lastServerAckMs: Long,
        lastHeartbeatSentMs: Long,
        consecutiveFailures: Int,
        loopStaleThresholdMs: Long = 120_000L,
        heartbeatStaleThresholdMs: Long = 180_000L
    ): Boolean {
        if (!loopsStarted || !listenersHealthy) return false
        if (consecutiveFailures >= 4 && hasValidatedInternet) return false
        if (lastLoopTickMs > 0L && (nowMs - lastLoopTickMs) > loopStaleThresholdMs) {
            return false
        }
        if (isSharingActive && hasValidatedInternet) {
            if (lastHeartbeatSentMs > 0L && (nowMs - lastHeartbeatSentMs) > heartbeatStaleThresholdMs) {
                return false
            }
            if (lastServerAckMs > 0L && (nowMs - lastServerAckMs) > heartbeatStaleThresholdMs) {
                return false
            }
        }
        return true
    }

    /**
     * Extended end-to-end health evaluation covering BOTH Code Sharer (presence loop + writes)
     * and Code Connector (silent dead gRPC relay socket detection).
     */
    fun isPipelineHealthy(
        nowMs: Long,
        canAttemptBackendSync: Boolean,
        isSharingActive: Boolean,
        hasActiveConnection: Boolean,
        loopsStarted: Boolean,
        listenersHealthy: Boolean,
        lastPresenceLoopTickMs: Long,
        lastRelayActivityMs: Long,
        lastServerAckMs: Long,
        lastHeartbeatSentMs: Long,
        consecutiveFailures: Int,
        presenceLoopStaleMs: Long = 90_000L,
        heartbeatStaleMs: Long = 180_000L,
        silentSocketStaleMs: Long = 180_000L
    ): Boolean {
        if (!loopsStarted || !listenersHealthy) return false
        if (!canAttemptBackendSync) return true
        if (consecutiveFailures >= 3) return false
        if (isSharingActive) {
            if (lastPresenceLoopTickMs > 0L && (nowMs - lastPresenceLoopTickMs) > presenceLoopStaleMs) {
                return false
            }
            if (lastHeartbeatSentMs > 0L && (nowMs - lastHeartbeatSentMs) > heartbeatStaleMs) {
                return false
            }
            if (lastServerAckMs > 0L && (nowMs - lastServerAckMs) > heartbeatStaleMs) {
                return false
            }
        } else if (hasActiveConnection) {
            val latestInboundMs = maxOf(lastRelayActivityMs, lastServerAckMs)
            if (latestInboundMs > 0L && (nowMs - latestInboundMs) > silentSocketStaleMs) {
                return false
            }
        }
        return true
    }
}

/**
 * Process-wide reconnect tick bus that forces Firestore snapshot observers to re-subscribe
 * immediately upon network restoration or watchdog recovery instead of sitting on dead sockets.
 */
object SyncReconnectBus {
    private val _reconnectGeneration = MutableStateFlow(0L)
    val reconnectGeneration: StateFlow<Long> = _reconnectGeneration.asStateFlow()

    @Volatile
    var lastReason: String = "init"
        private set

    fun triggerReconnect(reason: String) {
        lastReason = reason
        _reconnectGeneration.value = System.currentTimeMillis()
    }
}

/**
 * Centralized, thread-safe sync health & session telemetry state persisted lightly across restarts.
 */
object SyncHealthTracker {
    private const val PREFS_NAME = "copule_sync_health"
    private const val KEY_DEVICE_ID = "stable_device_id"
    private const val KEY_RECOVERY_FAILURES = "recovery_failures"
    private const val KEY_NEXT_RECOVERY_AT = "next_recovery_at"
    private const val KEY_LAST_HEARTBEAT_SENT = "last_heartbeat_sent_ms"
    private const val KEY_LAST_SERVER_ACK = "last_server_ack_ms"
    private const val KEY_LAST_RECOVERY_REASON = "last_recovery_reason"

    val currentSessionId: String = UUID.randomUUID().toString().take(16)
    private val heartbeatSeqCounter = AtomicLong(0L)

    private val lastLoopTickMs = AtomicLong(0L)
    private val lastPresenceLoopTickMs = AtomicLong(0L)
    private val lastSupervisorTickMs = AtomicLong(0L)
    private val lastRelayActivityMs = AtomicLong(0L)
    private val lastHeartbeatSentMs = AtomicLong(0L)
    private val lastServerAckMs = AtomicLong(0L)
    private val lastTransportChangeMs = AtomicLong(0L)
    private val lastForegroundAppCollectedMs = AtomicLong(0L)
    private val lastForegroundAppSyncedMs = AtomicLong(0L)
    private val lastTelemetrySyncedMs = AtomicLong(0L)
    private val consecutiveSyncFailures = AtomicInteger(0)

    @Volatile
    private var listenersHealthy: Boolean = true

    @Volatile
    private var lastBackendErrorCategory: String = ""

    @Volatile
    private var lastForegroundAppLabel: String = ""

    @Volatile
    private var cachedDeviceId: String? = null

    private val _reachabilityState = MutableStateFlow(NetworkReachabilityState.NETWORK_AVAILABLE)
    val reachabilityState: StateFlow<NetworkReachabilityState> = _reachabilityState.asStateFlow()

    fun setReachabilityState(state: NetworkReachabilityState) {
        _reachabilityState.value = state
    }

    fun nextHeartbeatSeq(): Long = heartbeatSeqCounter.incrementAndGet()

    fun currentHeartbeatSeq(): Long = heartbeatSeqCounter.get()

    fun getOrCreateDeviceId(context: Context): String {
        cachedDeviceId?.let { return it }
        val appCtx = context.applicationContext
        val prefs = runCatching { appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }.getOrNull()
        val existing = prefs?.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() }
        if (existing != null) {
            cachedDeviceId = existing
            return existing
        }
        val androidId = runCatching {
            Settings.Secure.getString(appCtx.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val seed = if (androidId.isNotBlank()) androidId else UUID.randomUUID().toString()
        val digest = MessageDigest.getInstance("SHA-256").digest("cc_$seed".toByteArray(Charsets.UTF_8))
        val id = "d_" + digest.joinToString("") { "%02x".format(it) }.take(16)
        prefs?.edit()?.putString(KEY_DEVICE_ID, id)?.apply()
        cachedDeviceId = id
        return id
    }

    fun markTransportChanged(nowMs: Long = System.currentTimeMillis()) {
        lastTransportChangeMs.set(nowMs)
    }

    fun lastTransportChangeMs(): Long = lastTransportChangeMs.get()

    fun markLoopTick(nowMs: Long = System.currentTimeMillis()) {
        lastLoopTickMs.set(nowMs)
    }

    fun getLastLoopTickMs(): Long = lastLoopTickMs.get()

    fun markPresenceLoopTick(nowMs: Long = System.currentTimeMillis()) {
        lastPresenceLoopTickMs.set(nowMs)
        lastLoopTickMs.set(nowMs)
    }

    fun getLastPresenceLoopTickMs(): Long = lastPresenceLoopTickMs.get()

    fun markSupervisorTick(nowMs: Long = System.currentTimeMillis()) {
        lastSupervisorTickMs.set(nowMs)
    }

    fun getLastSupervisorTickMs(): Long = lastSupervisorTickMs.get()

    fun markRelayActivity(nowMs: Long = System.currentTimeMillis()) {
        lastRelayActivityMs.set(nowMs)
    }

    fun getLastRelayActivityMs(): Long = lastRelayActivityMs.get()

    fun markForegroundAppCollected(appLabel: String, nowMs: Long = System.currentTimeMillis()) {
        lastForegroundAppLabel = appLabel
        lastForegroundAppCollectedMs.set(nowMs)
    }

    fun getLastForegroundAppCollectedMs(): Long = lastForegroundAppCollectedMs.get()

    fun getLastForegroundAppLabel(): String = lastForegroundAppLabel

    fun markForegroundAppSynced(nowMs: Long = System.currentTimeMillis()) {
        lastForegroundAppSyncedMs.set(nowMs)
    }

    fun getLastForegroundAppSyncedMs(): Long = lastForegroundAppSyncedMs.get()

    fun markTelemetrySynced(nowMs: Long = System.currentTimeMillis()) {
        lastTelemetrySyncedMs.set(nowMs)
    }

    fun getLastTelemetrySyncedMs(): Long = lastTelemetrySyncedMs.get()

    fun markHeartbeatSent(context: Context? = null, nowMs: Long = System.currentTimeMillis()) {
        lastHeartbeatSentMs.set(nowMs)
        lastServerAckMs.set(nowMs)
        lastForegroundAppSyncedMs.set(nowMs)
        consecutiveSyncFailures.set(0)
        lastBackendErrorCategory = ""
        listenersHealthy = true
        _reachabilityState.value = NetworkReachabilityState.BACKEND_CONNECTED
        context?.applicationContext?.let { ctx ->
            runCatching {
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                    .putLong(KEY_LAST_HEARTBEAT_SENT, nowMs)
                    .putLong(KEY_LAST_SERVER_ACK, nowMs)
                    .putInt(KEY_RECOVERY_FAILURES, 0)
                    .putLong(KEY_NEXT_RECOVERY_AT, 0L)
                    .apply()
            }
        }
    }

    fun markServerSuccess(nowMs: Long = System.currentTimeMillis()) {
        lastServerAckMs.set(nowMs)
        consecutiveSyncFailures.set(0)
        lastBackendErrorCategory = ""
        listenersHealthy = true
        if (_reachabilityState.value == NetworkReachabilityState.BACKEND_UNREACHABLE ||
            _reachabilityState.value == NetworkReachabilityState.NETWORK_AVAILABLE ||
            _reachabilityState.value == NetworkReachabilityState.INTERNET_VALIDATED ||
            _reachabilityState.value == NetworkReachabilityState.SYNCING
        ) {
            _reachabilityState.value = NetworkReachabilityState.BACKEND_CONNECTED
        }
    }

    fun markStreamFailure(healthy: Boolean = false, errorCategory: String = "STREAM_ERROR") {
        listenersHealthy = healthy
        lastBackendErrorCategory = errorCategory
        val fails = consecutiveSyncFailures.incrementAndGet()
        if (fails >= 3 && _reachabilityState.value.isTransportPresent()) {
            _reachabilityState.value = NetworkReachabilityState.BACKEND_UNREACHABLE
        }
    }

    fun markSyncFailure(errorCategory: String = "WRITE_FAILED") {
        lastBackendErrorCategory = errorCategory
        val fails = consecutiveSyncFailures.incrementAndGet()
        if (fails >= 3 && _reachabilityState.value.isTransportPresent()) {
            _reachabilityState.value = NetworkReachabilityState.BACKEND_UNREACHABLE
        }
    }

    fun getLastBackendErrorCategory(): String = lastBackendErrorCategory

    fun resetFailures() {
        consecutiveSyncFailures.set(0)
        lastBackendErrorCategory = ""
        listenersHealthy = true
    }

    fun isListenersHealthy(): Boolean = listenersHealthy

    fun getConsecutiveFailures(): Int = consecutiveSyncFailures.get()

    fun getLastServerAckMs(): Long = lastServerAckMs.get()

    fun getLastHeartbeatSentMs(): Long = lastHeartbeatSentMs.get()

    fun hasRecentServerAck(withinMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        val ack = lastServerAckMs.get()
        return ack > 0L && (nowMs - ack) <= withinMs
    }

    fun recordRecoveryFailure(context: Context, reason: String): Long {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val failures = (prefs.getInt(KEY_RECOVERY_FAILURES, 0) + 1).coerceAtMost(12)
        val delayMs = SyncBackoffPolicy.computeDelayMs(
            attempt = failures - 1,
            baseDelayMs = 4_000L,
            maxDelayMs = 15 * 60_000L
        )
        val nextAt = System.currentTimeMillis() + delayMs
        prefs.edit()
            .putInt(KEY_RECOVERY_FAILURES, failures)
            .putLong(KEY_NEXT_RECOVERY_AT, nextAt)
            .putString(KEY_LAST_RECOVERY_REASON, reason.take(80))
            .apply()
        return delayMs
    }

    fun clearRecoveryBackoff(context: Context) {
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putInt(KEY_RECOVERY_FAILURES, 0)
                .putLong(KEY_NEXT_RECOVERY_AT, 0L)
                .apply()
        }
    }

    fun remainingRecoveryBackoffMs(context: Context, nowMs: Long = System.currentTimeMillis()): Long {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nextAt = prefs.getLong(KEY_NEXT_RECOVERY_AT, 0L)
        return (nextAt - nowMs).coerceAtLeast(0L)
    }
}
