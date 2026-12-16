package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

const val MILLIS_PER_DAY = 86_400_000L
const val COINS_PER_DAY = 30L
const val MILLIS_PER_LOVE_POINT = MILLIS_PER_DAY / COINS_PER_DAY // 2_880_000L (48 minutes per coin)

fun deductExpiryMillisForCoins(
    currentExpiryMillis: Long,
    coinsDeducted: Int,
    newBalance: Int,
    nowMillis: Long = System.currentTimeMillis()
): Long {
    if (newBalance <= 0) return 0L
    if (coinsDeducted <= 0 || currentExpiryMillis <= 0L) return currentExpiryMillis.coerceAtLeast(0L)
    val deductionMillis = coinsDeducted.toLong() * MILLIS_PER_LOVE_POINT
    val adjusted = currentExpiryMillis - deductionMillis
    return adjusted.coerceAtLeast(nowMillis.coerceAtLeast(0L))
}

fun creditExpiryMillisForCoins(
    currentExpiryMillis: Long,
    coinsAdded: Int,
    nowMillis: Long = System.currentTimeMillis()
): Long {
    if (coinsAdded <= 0) return currentExpiryMillis.coerceAtLeast(0L)
    val base = maxOf(nowMillis, currentExpiryMillis)
    return base + coinsAdded.toLong() * MILLIS_PER_LOVE_POINT
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val avatarBase64: String = "",
    val email: String? = null,
    val signInMethod: String = "google.com",
    val connectionCode: String = "",
    val uidNumber: Long? = null,
    val accountStatus: String = "ACTIVE",
    val appVersion: String = "",
    val versionCode: Long = 0L,
    val banReason: String = "",
    val banExpiresAtMillis: Long = 0L,
    val lovePoints: Int = 0,
    val lovePointsExpiresAtMillis: Long = 0L,
    val starterClaimed: Boolean = false,
    val welcomeBonusClaimed: Boolean = false,
    val newConnectionMilestoneClaimed: Boolean = false,
    val connectPartnerMilestoneClaimed: Boolean = false,
    val dailyResetDay: String = "",
    val dailyFileManagerSeconds: Int = 0,
    val dailyFileManagerClaimed: Boolean = false,
    val dailyRingSessionsCount: Int = 0,
    val dailyRingSessionsClaimed: Boolean = false,
    val dailyAdminLoginsCount: Int = 0,
    val dailyAdminLoginsClaimed: Boolean = false,
    val dailyAppUseSeconds: Int = 0,
    val dailyAppUseClaimed: Boolean = false,
    val dailyMessageSeconds: Int = 0,
    val dailyMessageClaimed: Boolean = false,
    val adminUsername: String? = null,
    val adminPasswordHash: String? = null,
    val adminSalt: String? = null,
    val deviceName: String = "",
    val deviceModel: String = "",
    val androidVersion: String = "",
    val batteryPercent: Int = 100,
    val batteryCharging: Boolean = false,
    val screenOn: Boolean = true,
    val networkStatus: String = "Connected",
    val onlineStatus: String = "ONLINE",
    val hasValidatedInternet: Boolean = true,
    val serviceHealthy: Boolean = true,
    val heartbeatSeq: Long = 0L,
    val sessionId: String = "",
    val lastServerSyncMs: Long = 0L,
    val deviceId: String = "",
    val usageAccessGranted: Boolean = true,
    val networkReachability: String = "",
    val foregroundAppName: String = "CopuleConnect",
    val totalScreenTimeMinutes: Int = 0,
    val usedAppsCount: Int = 0,
    val permissionsGrantedMap: Map<String, Boolean> = emptyMap(),
    val lastActiveMillis: Long = 0L,
    val lastSyncMillis: Long = 0L,
    val lastForegroundAppSyncMillis: Long = 0L,
    val lastDeviceTelemetrySyncMillis: Long = 0L,
    val lastRelaySyncMillis: Long = 0L,
    val lastScreenOnMillis: Long = 0L,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun hasActiveLovePoints(nowMillis: Long = System.currentTimeMillis()): Boolean {
        return lovePoints > 0 && lovePointsExpiresAtMillis > nowMillis
    }

    fun remainingDaysAndHours(nowMillis: Long = System.currentTimeMillis()): String {
        val diff = (lovePointsExpiresAtMillis - nowMillis).coerceAtLeast(0L)
        if (lovePoints <= 0 || diff <= 0L) return "Expired (0 days)"
        val totalHours = diff / 3_600_000L
        val days = totalHours / 24L
        val hours = totalHours % 24L
        return "${days}d ${hours}h left"
    }

    fun estimatedClockOffsetMillis(): Long {
        val serverMs = updatedAt?.toDate()?.time ?: return 0L
        if (lastSyncMillis <= 0L || serverMs <= 0L) return 0L
        val diff = lastSyncMillis - serverMs
        return if (kotlin.math.abs(diff) <= 86_400_000L) diff else 0L
    }

    fun presenceAgeMillis(
        nowMillis: Long = System.currentTimeMillis(),
        observerProfile: UserProfile? = null,
        serverClockOffsetMs: Long? = null
    ): Long {
        val partnerServerMs = updatedAt?.toDate()?.time ?: 0L
        val referenceMs = maxOf(lastActiveMillis, partnerServerMs, lastRelaySyncMillis)
        if (referenceMs <= 0L) return 0L

        val directAgeMs = (nowMillis - referenceMs).coerceAtLeast(0L)
        val hasMeasuredServerOffset = partnerServerMs > 0L && serverClockOffsetMs != null
        val canUseProfileClock = !hasMeasuredServerOffset &&
            partnerServerMs > 0L &&
            observerProfile?.updatedAt != null &&
            observerProfile.lastSyncMillis > 0L &&
            kotlin.math.abs(observerProfile.lastSyncMillis - observerProfile.updatedAt.toDate().time) <= 120_000L

        return when {
            hasMeasuredServerOffset -> {
                val adjustedNowMs = nowMillis - (serverClockOffsetMs ?: 0L)
                val serverAdjustedAgeMs = (adjustedNowMs - partnerServerMs).coerceAtLeast(0L)
                minOf(directAgeMs, serverAdjustedAgeMs)
            }
            canUseProfileClock -> {
                val adjustedNowMs = nowMillis - observerProfile!!.estimatedClockOffsetMillis()
                val serverAdjustedAgeMs = (adjustedNowMs - partnerServerMs).coerceAtLeast(0L)
                minOf(directAgeMs, serverAdjustedAgeMs)
            }
            else -> directAgeMs
        }
    }

    fun isNetworkDisconnected(
        nowMillis: Long = System.currentTimeMillis(),
        observerProfile: UserProfile? = null,
        serverClockOffsetMs: Long? = null
    ): Boolean {
        if (!networkStatus.equals("Connected", ignoreCase = true)) return true
        if (onlineStatus.equals("OFFLINE", ignoreCase = true)) return true
        if (networkReachability.equals("NO_NETWORK", ignoreCase = true) ||
            networkReachability.equals("OFFLINE", ignoreCase = true)
        ) {
            return true
        }
        val partnerServerMs = updatedAt?.toDate()?.time ?: 0L
        val referenceMs = maxOf(lastActiveMillis, partnerServerMs, lastRelaySyncMillis)
        if (referenceMs <= 0L) return false

        val ageMs = presenceAgeMillis(nowMillis, observerProfile, serverClockOffsetMs)
        val hasLiveHeartbeatSession = networkReachability.isNotBlank() || heartbeatSeq > 0L
        val isTransientState = onlineStatus.equals("RECONNECTING", ignoreCase = true) ||
            onlineStatus.equals("CONNECTING", ignoreCase = true)
        val staleThresholdMs = when {
            !hasLiveHeartbeatSession || isTransientState -> if (screenOn) 38_000L else 70_000L
            screenOn -> 95_000L
            else -> 12L * 60_000L
        }
        return ageMs > staleThresholdMs
    }

    fun isSyncDegraded(
        nowMillis: Long = System.currentTimeMillis(),
        observerProfile: UserProfile? = null,
        serverClockOffsetMs: Long? = null
    ): Boolean {
        if (isNetworkDisconnected(nowMillis, observerProfile, serverClockOffsetMs)) return false
        if (onlineStatus.equals("DEGRADED", ignoreCase = true) ||
            onlineStatus.equals("RECONNECTING", ignoreCase = true) ||
            networkReachability.equals("SYNC_DEGRADED", ignoreCase = true) ||
            networkReachability.equals("BACKEND_UNREACHABLE", ignoreCase = true) ||
            networkReachability.equals("NETWORK_AVAILABLE", ignoreCase = true) ||
            !hasValidatedInternet ||
            !serviceHealthy
        ) {
            return true
        }
        val ageMs = presenceAgeMillis(nowMillis, observerProfile, serverClockOffsetMs)
        val softThresholdMs = if (screenOn) 45_000L else 180_000L
        return ageMs > softThresholdMs
    }

    fun resolvePresenceState(
        nowMillis: Long = System.currentTimeMillis(),
        observerProfile: UserProfile? = null,
        serverClockOffsetMs: Long? = null
    ): com.example.device.PresenceState {
        if (isNetworkDisconnected(nowMillis, observerProfile, serverClockOffsetMs)) {
            return com.example.device.PresenceState.OFFLINE
        }
        val parsed = com.example.device.PresenceState.fromWire(onlineStatus)
        if ((!hasValidatedInternet || !serviceHealthy || networkReachability.equals("BACKEND_UNREACHABLE", ignoreCase = true)) &&
            parsed == com.example.device.PresenceState.ONLINE
        ) {
            return com.example.device.PresenceState.DEGRADED
        }
        if (isSyncDegraded(nowMillis, observerProfile, serverClockOffsetMs) &&
            parsed == com.example.device.PresenceState.ONLINE
        ) {
            return com.example.device.PresenceState.DEGRADED
        }
        return if (parsed == com.example.device.PresenceState.OFFLINE) {
            com.example.device.PresenceState.ONLINE
        } else {
            parsed
        }
    }
}

@Keep
@IgnoreExtraProperties
data class ConnectionCodeEntry(
    @DocumentId val id: String = "",
    val code: String = "",
    val ownerUid: String = "",
    val ownerName: String = "",
    val ownerDeviceName: String = "",
    val activeOwnerCount: Int = 0,
    val activeOwnerInitiatorUid: String? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PartnerConnection(
    @DocumentId val id: String = "",
    val initiatorUid: String = "",
    val initiatorName: String = "",
    val ownerUid: String = "",
    val ownerName: String = "",
    val partnerNickname: String = "",
    val ownerPartnerNickname: String = "",
    val ownerCode: String = "",
    val memberUids: List<String> = emptyList(),
    val status: String = "ACTIVE",
    val adminOverride: Boolean = false,
    val disconnectRequestStatus: String = "NONE", // NONE, PENDING, APPROVED, REJECTED
    val disconnectRequestedBy: String = "",
    val disconnectRequestedAtMillis: Long = 0L,
    val disconnectRespondedAtMillis: Long = 0L,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun isActive(): Boolean = status == "ACTIVE"

    fun partnerUidFor(myUid: String): String =
        if (initiatorUid == myUid) ownerUid else initiatorUid

    fun partnerDisplayNameFor(myUid: String): String =
        if (initiatorUid == myUid) {
            partnerNickname.ifBlank { ownerName }
        } else {
            ownerPartnerNickname.ifBlank { initiatorName }
        }

    fun roleLabelFor(myUid: String): String =
        if (initiatorUid == myUid) "Sharing Link" else "Owner Link"
}

@Keep
@IgnoreExtraProperties
data class PartnerMessage(
    @DocumentId val id: String = "",
    val connectionId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val memberUids: List<String> = emptyList(),
    val text: String = "",
    val deliveredAtMillis: Long = 0L,
    val readAtMillis: Long = 0L,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PartnerEvent(
    @DocumentId val id: String = "",
    val connectionId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val targetUid: String = "",
    val memberUids: List<String> = emptyList(),
    val eventType: String = "NUDGE", // RING_START, RING_STOP, NUDGE, OPEN_LINK, CALL_DETECTED, CALL_ENDED, SYSTEM
    val payloadText: String = "",
    val url: String? = null,
    val respectDeviceMode: Boolean = true,
    val acknowledged: Boolean = false,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RelayPacket(
    @DocumentId val id: String = "",
    val connectionId: String = "",
    val senderId: String = "",
    val targetUid: String = "",
    val memberUids: List<String> = emptyList(),
    val packetType: String = "PRESENCE", // PRESENCE, REQ_TELEMETRY, RESP_TELEMETRY
    val category: String = "presence",   // presence, usage, appList, contacts, callLog, files, all
    val batchId: String = "",
    val chunkIndex: Int = 0,
    val totalChunks: Int = 1,
    val payloadJson: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null,
    @get:com.google.firebase.firestore.Exclude val fromCache: Boolean = false
)

@Keep
data class AppUsageEntry(
    val name: String = "",
    val packageName: String = "",
    val minutes: Int = 0,
    val lastUsedMillis: Long = 0L,
    val iconBase64: String = ""
)

@Keep
data class InstalledAppEntry(
    val name: String = "",
    val packageName: String = "",
    val versionName: String = "",
    val systemApp: Boolean = false,
    val iconBase64: String = ""
)

@Keep
data class ContactEntry(
    val name: String = "",
    val phone: String = "",
    val source: String = "Device",
    val savedIn: String = "Device / Phone",
    val accountCategory: String = "Device"
)

@Keep
data class CallLogEntry(
    val name: String = "",
    val number: String = "",
    val type: String = "Incoming", // Incoming, Outgoing, Missed, Rejected, Blocked, Voicemail
    val timestampMillis: Long = 0L,
    val durationSeconds: Int = 0,
    val isBlocked: Boolean = false,
    val blockReason: String = ""
)

@Keep
data class SharedFileEntry(
    val id: String = "",
    val name: String = "",
    val pathOrUri: String = "",
    val relativeFolder: String = "",
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    val modifiedMillis: Long = 0L
)

@Keep
@IgnoreExtraProperties
data class FileTransferRequest(
    @DocumentId val id: String = "",
    val connectionId: String = "",
    val requesterUid: String = "",
    val targetUid: String = "",
    val memberUids: List<String> = emptyList(),
    val fileId: String = "",
    val fileName: String = "",
    val pathOrUri: String = "",
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    val status: String = "REQUESTED", // REQUESTED, UPLOADING, READY, ERROR
    val chunkCount: Int = 0,
    val errorMessage: String? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
data class TelemetryBundle(
    val usageDateLabel: String = "",
    val totalScreenTimeMinutes: Int = 0,
    val foregroundAppName: String = "CopuleConnect",
    val usageApps: List<AppUsageEntry> = emptyList(),
    val installedApps: List<InstalledAppEntry> = emptyList(),
    val contacts: List<ContactEntry> = emptyList(),
    val callLog: List<CallLogEntry> = emptyList(),
    val files: List<SharedFileEntry> = emptyList()
)

enum class PermissionKey(
    val key: String,
    val title: String,
    val description: String,
    val settingsLocation: String
) {
    USAGE_ACCESS(
        key = "usage_access",
        title = "Usage Access",
        description = "Reads real non-system application usage history, daily screen time, and active app.",
        settingsLocation = "Location: Settings > Apps > Special app access > Usage access > CopuleConnect"
    ),
    NOTIFICATIONS(
        key = "notifications",
        title = "Notifications",
        description = "Delivers partner messages, nudges, Ring Partner alerts, and ongoing sharing indicators.",
        settingsLocation = "Location: Settings > Apps > CopuleConnect > Notifications"
    ),
    CONTACTS(
        key = "contacts",
        title = "Contacts",
        description = "Allows authorized sharing of device contacts with your connected partner.",
        settingsLocation = "Location: Settings > Apps > CopuleConnect > Permissions > Contacts"
    ),
    FILES(
        key = "files",
        title = "Storage & Files Access",
        description = "Direct Android storage permission so File Manager displays and opens partner internal storage files seamlessly.",
        settingsLocation = "Location: Settings > Apps > Special app access > All files access > CopuleConnect"
    ),
    OVERLAY_POPUPS(
        key = "overlay_popups",
        title = "Display Over Other Apps",
        description = "Allows partner Nudges, Ring Partner alerts, and shared Link Opener actions to display and launch over other apps.",
        settingsLocation = "Location: Settings > Apps > Special app access > Display over other apps > CopuleConnect"
    ),
    FOREGROUND_SERVICES(
        key = "foreground_services",
        title = "Foreground Services",
        description = "Keeps real-time partner status notifications, Ring Partner alerts, and messages active.",
        settingsLocation = "Location: Declared in manifest with dataSync & mediaPlayback types."
    ),
    BATTERY_OPTIMIZATION(
        key = "battery_optimization",
        title = "Unrestricted Battery",
        description = "Prevents aggressive battery throttling from closing CopuleConnect alerts and connection.",
        settingsLocation = "Location: Settings > Apps > CopuleConnect > Battery > Unrestricted"
    ),
    DND_ACCESS(
        key = "dnd_access",
        title = "Do Not Disturb Access (Ring Partner)",
        description = "Allows Ring Partner alerts to notify clearly even when Do Not Disturb is active.",
        settingsLocation = "Location: Settings > Apps > Special app access > Do Not Disturb access > CopuleConnect"
    ),
    RING_ALERTS(
        key = "ring_alerts",
        title = "Ring Partner Alerts",
        description = "Plays your phone's configured ringtone and vibration when your connected partner triggers Ring Partner.",
        settingsLocation = "Location: Settings > Apps > CopuleConnect > Notifications > Ring Partner"
    ),
    LINK_OPENER(
        key = "link_opener",
        title = "Link Opener",
        description = "Enables safe http/https URL resolution to open partner-shared links in your default browser.",
        settingsLocation = "Location: Settings > Apps > CopuleConnect > Open by default"
    ),
    CALL_LOG(
        key = "call_log",
        title = "Call List (Call Log)",
        description = "Allows authorized sharing of recent call history with saved contact names with your connected partner.",
        settingsLocation = "Location: Settings > Apps > CopuleConnect > Permissions > Call logs"
    ),
    PHONE_STATE(
        key = "phone_state",
        title = "Phone Call Status",
        description = "Detects incoming cellular calls (caller number & saved name) so your connected partner receives live Call Detection vibration.",
        settingsLocation = "Location: Settings > Apps > CopuleConnect > Permissions > Phone"
    ),
    CALL_DETECTION(
        key = "call_detection",
        title = "Call Detection (All Apps)",
        description = "Allows CopuleConnect to detect incoming calls from Messenger, WhatsApp, Telegram, IMO, and all apps for partner vibration alerts.",
        settingsLocation = "Location: Settings > Apps > Special app access > Notification access > CopuleConnect"
    )
}

@Keep
data class CallDetectionEntry(
    val callId: String = "",
    val callerName: String = "",
    val phoneNumber: String = "",
    val platform: String = "Phone Call",
    val status: String = "RINGING", // RINGING, ENDED
    val timestampMillis: Long = System.currentTimeMillis(),
    val direction: String = "INCOMING" // INCOMING, OUTGOING
)

object CallDetectionCodec {
    private fun escapeJson(value: String): String {
        val sb = StringBuilder(value.length + 8)
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    private fun buildJson(
        id: String,
        name: String,
        num: String,
        plat: String,
        st: String,
        ts: Long,
        dir: String
    ): String {
        return buildString(208) {
            append('{')
            append("\"id\":\"").append(escapeJson(id)).append("\",")
            append("\"name\":\"").append(escapeJson(name)).append("\",")
            append("\"num\":\"").append(escapeJson(num)).append("\",")
            append("\"plat\":\"").append(escapeJson(plat)).append("\",")
            append("\"st\":\"").append(escapeJson(st)).append("\",")
            append("\"dir\":\"").append(escapeJson(dir)).append("\",")
            append("\"ts\":").append(ts)
            append('}')
        }
    }

    fun encode(entry: CallDetectionEntry): String {
        val id = entry.callId.take(48)
        val plat = entry.platform.take(40)
        val st = entry.status.take(16)
        val dir = if (entry.direction.equals("OUTGOING", ignoreCase = true)) "OUTGOING" else "INCOMING"
        val ts = entry.timestampMillis
        val full = buildJson(id, entry.callerName.take(80), entry.phoneNumber.take(40), plat, st, ts, dir)
        if (full.length <= 500) return full
        val compact = buildJson(id, entry.callerName.take(40), entry.phoneNumber.take(24), plat, st, ts, dir)
        if (compact.length <= 500) return compact
        return buildJson(id.take(24), entry.callerName.take(20), entry.phoneNumber.take(16), plat.take(20), st, ts, dir).take(500)
    }

    private fun parseJsonFields(json: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        var i = 0
        val n = json.length
        fun skipWs() {
            while (i < n && json[i].isWhitespace()) i++
        }
        fun readString(): String? {
            if (i >= n || json[i] != '"') return null
            i++ // skip opening quote
            val sb = StringBuilder()
            while (i < n) {
                val ch = json[i++]
                if (ch == '"') return sb.toString()
                if (ch == '\\') {
                    if (i >= n) return null
                    when (val esc = json[i++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (i + 4 <= n) {
                                val code = json.substring(i, i + 4).toIntOrNull(16)
                                if (code != null) {
                                    sb.append(code.toChar())
                                    i += 4
                                }
                            }
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(ch)
                }
            }
            return null
        }

        skipWs()
        if (i >= n || json[i] != '{') return emptyMap()
        i++
        while (i < n) {
            skipWs()
            if (i < n && json[i] == '}') break
            val key = readString() ?: return result
            skipWs()
            if (i >= n || json[i] != ':') return result
            i++
            skipWs()
            if (i >= n) return result
            val value = if (json[i] == '"') {
                readString() ?: return result
            } else {
                val start = i
                while (i < n && json[i] != ',' && json[i] != '}' && !json[i].isWhitespace()) {
                    i++
                }
                json.substring(start, i)
            }
            result[key] = value
            skipWs()
            if (i < n && json[i] == ',') i++
        }
        return result
    }

    fun decode(json: String, fallbackTimeMs: Long = System.currentTimeMillis()): CallDetectionEntry? {
        if (json.isBlank()) return null
        return try {
            val fields = parseJsonFields(json)
            if (fields.isEmpty()) return null
            val status = fields["st"].orEmpty().ifBlank { "RINGING" }
            val plat = fields["plat"].orEmpty().ifBlank { "Phone Call" }
            val dir = if (fields["dir"].orEmpty().equals("OUTGOING", ignoreCase = true)) "OUTGOING" else "INCOMING"
            val rawName = fields["name"].orEmpty().trim()
            val rawNum = fields["num"].orEmpty().trim()
            val ts = fields["ts"]?.toLongOrNull()?.takeIf { it > 0L } ?: fallbackTimeMs
            val callId = fields["id"].orEmpty().ifBlank { "${plat}_${rawName}_${rawNum}_$ts" }
            val defaultName = if (dir == "OUTGOING") "Outgoing Call" else "Unknown Caller"
            CallDetectionEntry(
                callId = callId,
                callerName = rawName.ifBlank { defaultName },
                phoneNumber = rawNum.ifBlank { "Unavailable" },
                platform = plat,
                status = status,
                timestampMillis = ts,
                direction = dir
            )
        } catch (_: Exception) {
            null
        }
    }
}

data class SubscriptionTier(
    val name: String,
    val durationLabel: String,
    val lovePoints: Int,
    val priceText: String,
    val fileManagerIncluded: Boolean,
    val adminLoginsLabel: String,
    val goldAccent: Boolean = false
)

val SUBSCRIPTION_TIERS = listOf(
    SubscriptionTier("Besic", "2 Days", 60, "৳49", false, "No Admin Login"),
    SubscriptionTier("Silver", "3 Days", 90, "৳99", false, "2 Admin Logins"),
    SubscriptionTier("Gold", "5 Days", 150, "৳119", false, "5 Admin Logins"),
    SubscriptionTier("Platinum", "7 Days", 210, "৳149", true, "10 Admin Logins"),
    SubscriptionTier("Heroic", "10 Days", 300, "৳129", true, "20 Admin Logins"),
    SubscriptionTier("Elite", "20 Days", 600, "৳299", true, "70 Admin Logins"),
    SubscriptionTier("Master", "1 Month", 300, "৳349", true, "200 Admin Logins", goldAccent = true),
    SubscriptionTier("Elite Master", "6 Months", 5400, "৳1699", true, "Unlimited Admin", goldAccent = true),
    SubscriptionTier("Grand Master", "1 Year", 10800, "৳3490", true, "Unlimited Admin", goldAccent = true)
)

enum class DailyTaskReward(
    val title: String,
    val countField: String,
    val claimedField: String,
    val targetValue: Int,
    val rewardPoints: Int
) {
    FILE_MANAGER(
        title = "File Manager (5m)",
        countField = "dailyFileManagerSeconds",
        claimedField = "dailyFileManagerClaimed",
        targetValue = 300,
        rewardPoints = 5
    ),
    RING_PARTNER(
        title = "Ring Partner (10x >2m)",
        countField = "dailyRingSessionsCount",
        claimedField = "dailyRingSessionsClaimed",
        targetValue = 10,
        rewardPoints = 10
    ),
    ADMIN_LOGIN(
        title = "Login Admin (2x)",
        countField = "dailyAdminLoginsCount",
        claimedField = "dailyAdminLoginsClaimed",
        targetValue = 2,
        rewardPoints = 10
    ),
    APP_USE(
        title = "Use App (>2h)",
        countField = "dailyAppUseSeconds",
        claimedField = "dailyAppUseClaimed",
        targetValue = 7200,
        rewardPoints = 20
    ),
    MESSAGE_USE(
        title = "Use Message (>1h)",
        countField = "dailyMessageSeconds",
        claimedField = "dailyMessageClaimed",
        targetValue = 3600,
        rewardPoints = 10
    )
}

data class PendingUsageBuffer(
    val dayKey: String = "",
    val appDeltaSec: Int = 0,
    val fileDeltaSec: Int = 0,
    val msgDeltaSec: Int = 0
)


