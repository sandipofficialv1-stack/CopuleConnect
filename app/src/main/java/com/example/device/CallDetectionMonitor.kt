package com.example.device

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.example.data.CallDetectionEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

object CallDetectionEventBus {
    private val _events = MutableSharedFlow<CallDetectionEntry>(extraBufferCapacity = 32)
    val events: SharedFlow<CallDetectionEntry> = _events.asSharedFlow()

    private val recentSignatures = ConcurrentHashMap<String, Long>()
    private val lastVoipOutgoingAtMs = AtomicLong(0L)
    private val lastPhoneDialerNotifOutgoingAtMs = AtomicLong(0L)

    fun hasRecentVoipOutgoing(withinMs: Long = 6_000L): Boolean {
        val last = lastVoipOutgoingAtMs.get()
        return last > 0L && (System.currentTimeMillis() - last) <= withinMs
    }

    fun hasRecentPhoneDialerNotifOutgoing(withinMs: Long = 6_000L): Boolean {
        val last = lastPhoneDialerNotifOutgoingAtMs.get()
        return last > 0L && (System.currentTimeMillis() - last) <= withinMs
    }

    fun emit(entry: CallDetectionEntry) {
        val now = System.currentTimeMillis()
        val normDirection = if (entry.direction.equals("OUTGOING", ignoreCase = true)) "OUTGOING" else "INCOMING"
        val normalized = entry.copy(direction = normDirection)
        val sig = "${normalized.platform}|$normDirection|${normalized.status}|${normalized.callerName.lowercase()}|${normalized.phoneNumber}"
        if (normalized.status == "RINGING") {
            if (normDirection == "OUTGOING") {
                if (normalized.platform != "Phone Call") {
                    lastVoipOutgoingAtMs.set(now)
                } else if (normalized.callId.startsWith("notif_")) {
                    lastPhoneDialerNotifOutgoingAtMs.set(now)
                }
            }
            val prev = recentSignatures[sig]
            if (prev != null && (now - prev) < 4_500L) {
                return
            }
            recentSignatures[sig] = now
            if (recentSignatures.size > 120) {
                recentSignatures.entries.removeIf { (now - it.value) > 15_000L }
            }
        } else if (normalized.status == "ENDED") {
            recentSignatures.entries.removeIf { it.key.startsWith("${normalized.platform}|$normDirection|RINGING|") }
        }
        _events.tryEmit(normalized)
    }
}

class CallDetectionMonitor(private val context: Context) {

    private val telephonyManager =
        context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private val collector = DeviceTelemetryCollector(context)
    private val lookupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var isRegistered = false

    @Volatile
    private var activeCallId: String? = null

    @Volatile
    private var activeCallerName: String = ""

    @Volatile
    private var activeCallerNumber: String = ""

    @Volatile
    private var activeDirection: String = "INCOMING"

    @Volatile
    private var currentCallWasIncoming: Boolean = false

    @Volatile
    private var lastCallState: Int = TelephonyManager.CALL_STATE_IDLE

    private var outgoingResolveJob: Job? = null
    private var phoneStateReceiver: BroadcastReceiver? = null
    private var telephonyCallback: Any? = null
    @Suppress("DEPRECATION")
    private var legacyPhoneListener: PhoneStateListener? = null

    fun start() {
        if (isRegistered) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        isRegistered = true

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
                val stateStr = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
                @Suppress("DEPRECATION")
                val incomingNum = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER).orEmpty().trim()
                val mappedState = when (stateStr) {
                    TelephonyManager.EXTRA_STATE_RINGING -> TelephonyManager.CALL_STATE_RINGING
                    TelephonyManager.EXTRA_STATE_OFFHOOK -> TelephonyManager.CALL_STATE_OFFHOOK
                    else -> TelephonyManager.CALL_STATE_IDLE
                }
                handleTelephonyState(mappedState, incomingNum)
            }
        }
        try {
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED
            )
            phoneStateReceiver = receiver
        } catch (_: Exception) {
        }

        val tm = telephonyManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        handleTelephonyState(state, "")
                    }
                }
                tm.registerTelephonyCallback(context.mainExecutor, cb)
                telephonyCallback = cb
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        } else {
            @Suppress("DEPRECATION")
            try {
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        handleTelephonyState(state, phoneNumber.orEmpty().trim())
                    }
                }
                @Suppress("DEPRECATION")
                tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
                legacyPhoneListener = listener
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }
    }

    @Synchronized
    private fun handleTelephonyState(state: Int, intentNumber: String) {
        val cleanNum = intentNumber.trim()
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                outgoingResolveJob?.cancel()
                val resolvedName = if (cleanNum.isNotBlank()) {
                    collector.resolveContactNameForNumber(cleanNum)
                } else ""
                val callId = if (activeDirection == "INCOMING" && activeCallId != null) {
                    activeCallId!!
                } else {
                    "sim_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
                }
                val effectiveNum = cleanNum.ifBlank { activeCallerNumber }.ifBlank { "Private / Hidden" }
                val effectiveName = resolvedName.ifBlank { activeCallerName }.ifBlank {
                    if (effectiveNum != "Private / Hidden") effectiveNum else "Incoming Call"
                }

                val shouldEmit = lastCallState != TelephonyManager.CALL_STATE_RINGING ||
                    (cleanNum.isNotBlank() && cleanNum != activeCallerNumber) ||
                    (resolvedName.isNotBlank() && resolvedName != activeCallerName)

                currentCallWasIncoming = true
                activeDirection = "INCOMING"
                activeCallId = callId
                activeCallerNumber = effectiveNum
                activeCallerName = effectiveName
                lastCallState = TelephonyManager.CALL_STATE_RINGING

                if (shouldEmit) {
                    CallDetectionEventBus.emit(
                        CallDetectionEntry(
                            callId = callId,
                            callerName = effectiveName,
                            phoneNumber = effectiveNum,
                            platform = "Phone Call",
                            status = "RINGING",
                            timestampMillis = System.currentTimeMillis(),
                            direction = "INCOMING"
                        )
                    )
                }
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                if (currentCallWasIncoming || lastCallState == TelephonyManager.CALL_STATE_RINGING) {
                    // Partner answered an incoming call -> stop incoming ringing vibration, do NOT fire outgoing alert
                    val prevId = activeCallId
                    if (prevId != null && lastCallState == TelephonyManager.CALL_STATE_RINGING) {
                        CallDetectionEventBus.emit(
                            CallDetectionEntry(
                                callId = prevId,
                                callerName = activeCallerName.ifBlank { "Incoming Call" },
                                phoneNumber = activeCallerNumber.ifBlank { "Unavailable" },
                                platform = "Phone Call",
                                status = "ENDED",
                                timestampMillis = System.currentTimeMillis(),
                                direction = "INCOMING"
                            )
                        )
                    }
                    activeCallId = null
                    activeCallerName = ""
                    activeCallerNumber = ""
                    lastCallState = TelephonyManager.CALL_STATE_OFFHOOK
                    return
                }

                if (lastCallState != TelephonyManager.CALL_STATE_OFFHOOK) {
                    val startedAt = System.currentTimeMillis()
                    val callId = "sim_out_${startedAt}_${UUID.randomUUID().toString().take(6)}"
                    activeDirection = "OUTGOING"
                    activeCallId = callId
                    activeCallerNumber = cleanNum
                    activeCallerName = if (cleanNum.isNotBlank()) collector.resolveContactNameForNumber(cleanNum) else ""
                    lastCallState = TelephonyManager.CALL_STATE_OFFHOOK
                    launchOutgoingResolution(callId, startedAt, cleanNum)
                } else if (cleanNum.isNotBlank() && cleanNum != activeCallerNumber && activeDirection == "OUTGOING") {
                    val callId = activeCallId ?: return
                    val resolvedName = collector.resolveContactNameForNumber(cleanNum)
                    val effName = resolvedName.ifBlank { cleanNum }
                    activeCallerNumber = cleanNum
                    activeCallerName = effName
                    CallDetectionEventBus.emit(
                        CallDetectionEntry(
                            callId = callId,
                            callerName = effName,
                            phoneNumber = cleanNum,
                            platform = "Phone Call",
                            status = "RINGING",
                            timestampMillis = System.currentTimeMillis(),
                            direction = "OUTGOING"
                        )
                    )
                }
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                outgoingResolveJob?.cancel()
                outgoingResolveJob = null
                val prevId = activeCallId
                if (prevId != null) {
                    CallDetectionEventBus.emit(
                        CallDetectionEntry(
                            callId = prevId,
                            callerName = activeCallerName.ifBlank {
                                if (activeDirection == "OUTGOING") "Outgoing Call" else "Incoming Call"
                            },
                            phoneNumber = activeCallerNumber.ifBlank { "Unavailable" },
                            platform = "Phone Call",
                            status = "ENDED",
                            timestampMillis = System.currentTimeMillis(),
                            direction = activeDirection
                        )
                    )
                }
                activeCallId = null
                activeCallerName = ""
                activeCallerNumber = ""
                activeDirection = "INCOMING"
                currentCallWasIncoming = false
                lastCallState = TelephonyManager.CALL_STATE_IDLE
            }
        }
    }

    private fun launchOutgoingResolution(callId: String, startedAt: Long, initialNum: String) {
        outgoingResolveJob?.cancel()
        outgoingResolveJob = lookupScope.launch {
            if (initialNum.isNotBlank()) {
                val resolvedName = collector.resolveContactNameForNumber(initialNum).ifBlank { initialNum }
                if (!isActive || activeCallId != callId || lastCallState != TelephonyManager.CALL_STATE_OFFHOOK) return@launch
                activeCallerNumber = initialNum
                activeCallerName = resolvedName
                CallDetectionEventBus.emit(
                    CallDetectionEntry(
                        callId = callId,
                        callerName = resolvedName,
                        phoneNumber = initialNum,
                        platform = "Phone Call",
                        status = "RINGING",
                        timestampMillis = startedAt,
                        direction = "OUTGOING"
                    )
                )
                return@launch
            }

            // Brief delay lets Android populate CallLog or lets VoIP notification listeners tag WhatsApp/Messenger/Dialer
            delay(950L)
            if (!isActive || activeCallId != callId || lastCallState != TelephonyManager.CALL_STATE_OFFHOOK) return@launch

            // If a messaging/VoIP app (WhatsApp, Messenger, Telegram, etc.) already reported this outgoing call, avoid duplicate "Phone Call" alert
            if (CallDetectionEventBus.hasRecentVoipOutgoing(withinMs = 6_000L)) {
                activeCallId = null
                return@launch
            }

            var logInfo = collector.findRecentOutgoingPhoneCall(startedAt - 6_000L)
            if (logInfo == null && CallDetectionEventBus.hasRecentPhoneDialerNotifOutgoing(withinMs = 6_000L)) {
                delay(1_200L)
                if (!isActive || activeCallId != callId || lastCallState != TelephonyManager.CALL_STATE_OFFHOOK) return@launch
                logInfo = collector.findRecentOutgoingPhoneCall(startedAt - 6_000L)
                if (logInfo == null) {
                    // System dialer notification already delivered callee details cleanly
                    return@launch
                }
            }

            val num = logInfo?.first?.trim().orEmpty()
            val name = logInfo?.second?.trim().orEmpty()
            val effNum = num.ifBlank { "Dialed Number" }
            val effName = name.ifBlank { if (num.isNotBlank()) num else "Outgoing Call" }
            activeCallerNumber = effNum
            activeCallerName = effName

            CallDetectionEventBus.emit(
                CallDetectionEntry(
                    callId = callId,
                    callerName = effName,
                    phoneNumber = effNum,
                    platform = "Phone Call",
                    status = "RINGING",
                    timestampMillis = startedAt,
                    direction = "OUTGOING"
                )
            )

            // If CallLog wasn't written yet at 950ms, poll once more at ~2.5s to enrich with dialed number/contact name
            if (num.isBlank() && collector.hasCallLogPermission()) {
                delay(1_600L)
                if (!isActive || activeCallId != callId || lastCallState != TelephonyManager.CALL_STATE_OFFHOOK) return@launch
                if (CallDetectionEventBus.hasRecentVoipOutgoing(withinMs = 7_500L)) return@launch
                val laterInfo = collector.findRecentOutgoingPhoneCall(startedAt - 6_000L) ?: return@launch
                val laterNum = laterInfo.first.trim()
                val laterName = laterInfo.second.trim()
                if (laterNum.isNotBlank() || laterName.isNotBlank()) {
                    val updNum = laterNum.ifBlank { effNum }
                    val updName = laterName.ifBlank { if (laterNum.isNotBlank()) laterNum else effName }
                    activeCallerNumber = updNum
                    activeCallerName = updName
                    CallDetectionEventBus.emit(
                        CallDetectionEntry(
                            callId = callId,
                            callerName = updName,
                            phoneNumber = updNum,
                            platform = "Phone Call",
                            status = "RINGING",
                            timestampMillis = startedAt,
                            direction = "OUTGOING"
                        )
                    )
                }
            }
        }
    }

    fun stop() {
        if (!isRegistered) return
        isRegistered = false
        outgoingResolveJob?.cancel()
        outgoingResolveJob = null
        phoneStateReceiver?.let {
            try {
                context.unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        phoneStateReceiver = null

        val tm = telephonyManager
        if (tm != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (telephonyCallback as? TelephonyCallback)?.let { cb ->
                    try {
                        tm.unregisterTelephonyCallback(cb)
                    } catch (_: Exception) {
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                legacyPhoneListener?.let { listener ->
                    try {
                        @Suppress("DEPRECATION")
                        tm.listen(listener, PhoneStateListener.LISTEN_NONE)
                    } catch (_: Exception) {
                    }
                }
            }
        }
        telephonyCallback = null
        legacyPhoneListener = null
        activeCallId = null
        activeCallerName = ""
        activeCallerNumber = ""
        activeDirection = "INCOMING"
        currentCallWasIncoming = false
        lastCallState = TelephonyManager.CALL_STATE_IDLE
    }
}

object CallDetectionSyncHub {
    private const val PREFS_PREFIX = "copule_call_detection_"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_HISTORY = "history_json"
    private const val MAX_HISTORY = 40

    private val lock = Any()

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _isVibrationActive = MutableStateFlow(false)
    val isVibrationActive: StateFlow<Boolean> = _isVibrationActive.asStateFlow()

    private val _activeCall = MutableStateFlow<CallDetectionEntry?>(null)
    val activeCall: StateFlow<CallDetectionEntry?> = _activeCall.asStateFlow()

    private val _history = MutableStateFlow<List<CallDetectionEntry>>(emptyList())
    val history: StateFlow<List<CallDetectionEntry>> = _history.asStateFlow()

    @Volatile
    private var loadedUid: String? = null

    fun ensureLoaded(context: Context, uid: String) {
        if (uid.isBlank() || loadedUid == uid) return
        synchronized(lock) {
            if (loadedUid == uid) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_PREFIX + uid, Context.MODE_PRIVATE)
            _enabled.value = prefs.getBoolean(KEY_ENABLED, true)
            _history.value = parseHistory(prefs.getString(KEY_HISTORY, null))
            loadedUid = uid
        }
    }

    fun isEnabled(context: Context, uid: String): Boolean {
        ensureLoaded(context, uid)
        return _enabled.value
    }

    fun setEnabled(context: Context, uid: String, enabled: Boolean) {
        ensureLoaded(context, uid)
        synchronized(lock) {
            _enabled.value = enabled
            context.applicationContext.getSharedPreferences(PREFS_PREFIX + uid, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, enabled)
                .apply()
            if (!enabled) {
                _isVibrationActive.value = false
                _activeCall.value = null
            }
        }
    }

    fun recordIncomingCall(context: Context, uid: String, entry: CallDetectionEntry, activateVibration: Boolean) {
        recordDetectedCall(context, uid, entry, activateVibration)
    }

    fun recordDetectedCall(context: Context, uid: String, entry: CallDetectionEntry, activateVibration: Boolean) {
        ensureLoaded(context, uid)
        synchronized(lock) {
            val dir = if (entry.direction.equals("OUTGOING", ignoreCase = true)) "OUTGOING" else "INCOMING"
            val normalized = entry.copy(status = "RINGING", direction = dir)
            val filtered = _history.value.filterNot { item ->
                (item.callId == normalized.callId && normalized.callId.isNotBlank()) ||
                    (item.status == "RINGING" &&
                        item.platform == normalized.platform &&
                        item.direction == dir &&
                        kotlin.math.abs(normalized.timestampMillis - item.timestampMillis) <= 5_000L &&
                        (item.callerName.equals("Outgoing Call", ignoreCase = true) ||
                            item.phoneNumber in setOf("Unavailable", "Dialed Number")))
            }
            val nextHistory = (listOf(normalized) + filtered).take(MAX_HISTORY)
            _history.value = nextHistory
            saveHistoryLocked(context, uid, nextHistory)
            if (activateVibration) {
                _activeCall.value = normalized
                _isVibrationActive.value = true
            }
        }
    }

    fun recordCallEnded(context: Context, uid: String, entry: CallDetectionEntry) {
        ensureLoaded(context, uid)
        synchronized(lock) {
            val dir = if (entry.direction.equals("OUTGOING", ignoreCase = true)) "OUTGOING" else "INCOMING"
            val current = _history.value
            var matched = false
            val updated = current.map { item ->
                val sameId = entry.callId.isNotBlank() && item.callId == entry.callId
                val sameActivePlatform = item.platform == entry.platform &&
                    item.direction == dir &&
                    item.status == "RINGING" &&
                    (item.callerName.equals(entry.callerName, ignoreCase = true) ||
                        item.phoneNumber == entry.phoneNumber ||
                        entry.callerName.equals("Outgoing Call", ignoreCase = true) ||
                        item.callerName.equals("Outgoing Call", ignoreCase = true))
                if (sameId || sameActivePlatform) {
                    matched = true
                    item.copy(status = "ENDED")
                } else {
                    item
                }
            }
            val finalHistory = if (matched) {
                updated
            } else {
                (listOf(entry.copy(status = "ENDED", direction = dir)) + updated).take(MAX_HISTORY)
            }
            _history.value = finalHistory
            saveHistoryLocked(context, uid, finalHistory)

            val curActive = _activeCall.value
            if (curActive != null &&
                ((entry.callId.isNotBlank() && curActive.callId == entry.callId) ||
                    (curActive.platform == entry.platform && curActive.direction == dir))
            ) {
                _activeCall.value = null
                _isVibrationActive.value = false
            }
        }
    }

    fun markVibrationStopped() {
        _isVibrationActive.value = false
        _activeCall.value = null
    }

    fun clearHistory(context: Context, uid: String) {
        ensureLoaded(context, uid)
        synchronized(lock) {
            _history.value = emptyList()
            _activeCall.value = null
            _isVibrationActive.value = false
            context.applicationContext.getSharedPreferences(PREFS_PREFIX + uid, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_HISTORY)
                .apply()
        }
    }

    private fun saveHistoryLocked(context: Context, uid: String, list: List<CallDetectionEntry>) {
        val arr = org.json.JSONArray()
        list.forEach { e ->
            val obj = org.json.JSONObject()
            obj.put("id", e.callId)
            obj.put("name", e.callerName)
            obj.put("num", e.phoneNumber)
            obj.put("plat", e.platform)
            obj.put("st", e.status)
            obj.put("dir", e.direction)
            obj.put("ts", e.timestampMillis)
            arr.put(obj)
        }
        context.applicationContext.getSharedPreferences(PREFS_PREFIX + uid, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_HISTORY, arr.toString())
            .apply()
    }

    private fun parseHistory(raw: String?): List<CallDetectionEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = org.json.JSONArray(raw)
            val list = ArrayList<CallDetectionEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val dir = if (obj.optString("dir").equals("OUTGOING", ignoreCase = true)) "OUTGOING" else "INCOMING"
                list.add(
                    CallDetectionEntry(
                        callId = obj.optString("id"),
                        callerName = obj.optString("name").ifBlank { if (dir == "OUTGOING") "Outgoing Call" else "Unknown Caller" },
                        phoneNumber = obj.optString("num").ifBlank { "Unavailable" },
                        platform = obj.optString("plat").ifBlank { "Phone Call" },
                        status = obj.optString("st").ifBlank { "ENDED" },
                        timestampMillis = obj.optLong("ts", 0L),
                        direction = dir
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }
}

