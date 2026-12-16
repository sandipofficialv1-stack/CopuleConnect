package com.example.device

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class SyncComponent {
    NETWORK,
    HEARTBEAT,
    FIRESTORE,
    RELAY,
    TELEMETRY,
    FOREGROUND_APP,
    SERVICE
}

enum class SyncEventType {
    NETWORK_AVAILABLE,
    INTERNET_VALIDATED,
    NETWORK_LOST,
    BACKEND_CONNECTED,
    BACKEND_UNREACHABLE,
    PRESENCE_HEARTBEAT_SUCCESS,
    PRESENCE_HEARTBEAT_FAILED,
    FOREGROUND_APP_COLLECTED,
    FOREGROUND_APP_UPLOAD_SUCCESS,
    FOREGROUND_APP_UPLOAD_FAILED,
    TELEMETRY_SYNC_SUCCESS,
    TELEMETRY_SYNC_FAILED,
    FIRESTORE_LISTENER_CONNECTED,
    FIRESTORE_LISTENER_ERROR,
    RELAY_CONNECTED,
    RELAY_DISCONNECTED,
    SYNC_WATCHDOG_TRIGGERED,
    SYNC_RECOVERY_STARTED,
    SYNC_RECOVERY_SUCCESS,
    SYNC_RECOVERY_FAILED,
    SERVICE_FALLBACK_SYNC,
    CLOCK_OFFSET_MEASURED
}

data class SyncDiagnosticEvent(
    val id: Long,
    val component: SyncComponent,
    val eventType: SyncEventType,
    val timestampMs: Long,
    val success: Boolean,
    val errorCategory: String = "",
    val retryCount: Int = 0,
    val sessionId: String = "",
    val stage: String = "",
    val detail: String = ""
)

/**
 * Redacted, zero-PII structured synchronization diagnostic store for internal health verification
 * and Super Admin inspection. Never stores user messages, contacts, call numbers, emails, or tokens.
 */
object SyncDiagnosticLog {
    const val MAX_ENTRIES = 220
    private const val PREFS_NAME = "copule_sync_diagnostics"
    private const val KEY_SUMMARY = "latest_redacted_summary"

    private val seq = AtomicLong(0L)
    private val lock = Any()
    private val buffer = ArrayDeque<SyncDiagnosticEvent>(MAX_ENTRIES)

    private val _events = MutableStateFlow<List<SyncDiagnosticEvent>>(emptyList())
    val events: StateFlow<List<SyncDiagnosticEvent>> = _events.asStateFlow()

    @Volatile
    private var lastPersistMs: Long = 0L

    private val emailRegex = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val longDigitsRegex = Regex("\\+?\\d[\\d\\s\\-()]{5,}\\d")
    private val authTokenRegex = Regex("(Bearer|token|secret|key)[=:\\s]+[A-Za-z0-9._\\-]{8,}", RegexOption.IGNORE_CASE)

    fun sanitizeText(raw: String, maxLen: Int = 120): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(emailRegex, "[redacted_email]")
            .replace(longDigitsRegex, "[redacted_num]")
            .replace(authTokenRegex, "[redacted_token]")
            .replace('\n', ' ')
            .replace('\r', ' ')
            .trim()
            .take(maxLen)
    }

    fun classifyThrowable(error: Throwable?): String {
        if (error == null) return "NONE"
        val msg = error.message.orEmpty().lowercase(Locale.US)
        val cls = error::class.java.simpleName.uppercase(Locale.US)
        return when {
            cls.contains("TIMEOUT") || msg.contains("timeout") || msg.contains("deadline") -> "TIMEOUT"
            msg.contains("unavailable") || msg.contains("unknownhost") || msg.contains("dns") || msg.contains("network") -> "BACKEND_UNREACHABLE"
            msg.contains("permission_denied") || msg.contains("unauthenticated") -> "AUTH_OR_PERMISSION"
            msg.contains("resource_exhausted") || msg.contains("quota") -> "QUOTA"
            cls.contains("FOREGROUND") -> "OS_FGS_RESTRICTION"
            else -> cls.take(32).ifBlank { "ERROR" }
        }
    }

    fun record(
        component: SyncComponent,
        eventType: SyncEventType,
        success: Boolean,
        errorCategory: String = "",
        retryCount: Int = 0,
        sessionId: String = SyncHealthTracker.currentSessionId,
        stage: String = "",
        detail: String = "",
        context: Context? = null,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        val entry = SyncDiagnosticEvent(
            id = seq.incrementAndGet(),
            component = component,
            eventType = eventType,
            timestampMs = timestampMs,
            success = success,
            errorCategory = sanitizeText(errorCategory, 40),
            retryCount = retryCount.coerceAtLeast(0),
            sessionId = sanitizeText(sessionId, 24),
            stage = sanitizeText(stage, 48),
            detail = sanitizeText(detail, 120)
        )
        val snapshot: List<SyncDiagnosticEvent> = synchronized(lock) {
            if (buffer.size >= MAX_ENTRIES) {
                buffer.removeFirst()
            }
            buffer.addLast(entry)
            buffer.toList()
        }
        _events.value = snapshot

        if (context != null && (!success || eventType == SyncEventType.SYNC_RECOVERY_STARTED || (timestampMs - lastPersistMs) >= 30_000L)) {
            lastPersistMs = timestampMs
            runCatching {
                context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_SUMMARY, buildRedactedSummaryText(maxEvents = 40))
                    .apply()
            }
        }
    }

    fun loadPersistedSummary(context: Context): String {
        return runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_SUMMARY, "")
                .orEmpty()
        }.getOrDefault("")
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
        }
        _events.value = emptyList()
    }

    fun buildRedactedSummaryText(maxEvents: Int = 80): String {
        val list = _events.value.takeLast(maxEvents)
        val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        val now = System.currentTimeMillis()
        return buildString {
            appendLine("CopuleConnect Sync Diagnostics (Redacted, Zero PII)")
            appendLine("Session=${SyncHealthTracker.currentSessionId} | Reachability=${SyncHealthTracker.reachabilityState.value}")
            appendLine("BackendFailures=${SyncHealthTracker.getConsecutiveFailures()} | LastErr=${SyncHealthTracker.getLastBackendErrorCategory().ifBlank { "NONE" }}")
            appendLine("LastServerAckAgeMs=${ageOrNone(now, SyncHealthTracker.getLastServerAckMs())} | LastHbAgeMs=${ageOrNone(now, SyncHealthTracker.getLastHeartbeatSentMs())}")
            appendLine("PresenceLoopAgeMs=${ageOrNone(now, SyncHealthTracker.getLastPresenceLoopTickMs())} | RelayRxAgeMs=${ageOrNone(now, SyncHealthTracker.getLastRelayActivityMs())}")
            appendLine("FgAppAgeMs=${ageOrNone(now, SyncHealthTracker.getLastForegroundAppSyncedMs())} | TelemetryAgeMs=${ageOrNone(now, SyncHealthTracker.getLastTelemetrySyncedMs())}")
            appendLine("--- Events (${list.size}) ---")
            list.asReversed().forEach { e ->
                val ts = fmt.format(Date(e.timestampMs))
                val status = if (e.success) "OK" else "FAIL"
                append("$ts [$status] ${e.component}/${e.eventType}")
                if (e.stage.isNotBlank()) append(" stage=${e.stage}")
                if (e.errorCategory.isNotBlank()) append(" err=${e.errorCategory}")
                if (e.retryCount > 0) append(" retry=${e.retryCount}")
                if (e.detail.isNotBlank()) append(" (${e.detail})")
                appendLine()
            }
        }
    }

    private fun ageOrNone(nowMs: Long, ts: Long): String {
        return if (ts <= 0L) "NEVER" else "${(nowMs - ts).coerceAtLeast(0L)}ms"
    }
}
