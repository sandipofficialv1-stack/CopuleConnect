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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object CallDetectionEventBus {
    private val _events = MutableSharedFlow<CallDetectionEntry>(extraBufferCapacity = 32)
    val events: SharedFlow<CallDetectionEntry> = _events.asSharedFlow()

    private val recentSignatures = ConcurrentHashMap<String, Long>()

    fun emit(entry: CallDetectionEntry) {
        val now = System.currentTimeMillis()
        val sig = "${entry.platform}|${entry.status}|${entry.callerName.lowercase()}|${entry.phoneNumber}"
        if (entry.status == "RINGING") {
            val prev = recentSignatures[sig]
            if (prev != null && (now - prev) < 4_500L) {
                return
            }
            recentSignatures[sig] = now
            if (recentSignatures.size > 120) {
                recentSignatures.entries.removeIf { (now - it.value) > 15_000L }
            }
        } else if (entry.status == "ENDED") {
            recentSignatures.entries.removeIf { it.key.startsWith("${entry.platform}|RINGING|") }
        }
        _events.tryEmit(entry)
    }
}

class CallDetectionMonitor(private val context: Context) {

    private val telephonyManager =
        context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private val collector = DeviceTelemetryCollector(context)

    @Volatile
    private var isRegistered = false

    @Volatile
    private var activeCallId: String? = null

    @Volatile
    private var activeCallerName: String = ""

    @Volatile
    private var activeCallerNumber: String = ""

    @Volatile
    private var lastCallState: Int = TelephonyManager.CALL_STATE_IDLE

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
    private fun handleTelephonyState(state: Int, incomingNumber: String) {
        val cleanNum = incomingNumber.trim()
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                val resolvedName = if (cleanNum.isNotBlank()) {
                    collector.resolveContactNameForNumber(cleanNum)
                } else ""
                val callId = activeCallId ?: "sim_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
                val effectiveNum = cleanNum.ifBlank { activeCallerNumber }.ifBlank { "Private / Hidden" }
                val effectiveName = resolvedName.ifBlank { activeCallerName }.ifBlank {
                    if (effectiveNum != "Private / Hidden") effectiveNum else "Incoming Call"
                }

                val shouldEmit = lastCallState != TelephonyManager.CALL_STATE_RINGING ||
                    (cleanNum.isNotBlank() && cleanNum != activeCallerNumber) ||
                    (resolvedName.isNotBlank() && resolvedName != activeCallerName)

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
                            timestampMillis = System.currentTimeMillis()
                        )
                    )
                }
            }
            TelephonyManager.CALL_STATE_OFFHOOK,
            TelephonyManager.CALL_STATE_IDLE -> {
                val prevId = activeCallId
                if (prevId != null && lastCallState == TelephonyManager.CALL_STATE_RINGING) {
                    CallDetectionEventBus.emit(
                        CallDetectionEntry(
                            callId = prevId,
                            callerName = activeCallerName.ifBlank { "Incoming Call" },
                            phoneNumber = activeCallerNumber.ifBlank { "Unavailable" },
                            platform = "Phone Call",
                            status = "ENDED",
                            timestampMillis = System.currentTimeMillis()
                        )
                    )
                }
                activeCallId = null
                activeCallerName = ""
                activeCallerNumber = ""
                lastCallState = state
            }
        }
    }

    fun stop() {
        if (!isRegistered) return
        isRegistered = false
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
        ensureLoaded(context, uid)
        synchronized(lock) {
            val normalized = entry.copy(status = "RINGING")
            val nextHistory = (listOf(normalized) + _history.value.filterNot {
                it.callId == normalized.callId && normalized.callId.isNotBlank()
            }).take(MAX_HISTORY)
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
            val current = _history.value
            var matched = false
            val updated = current.map { item ->
                val sameId = entry.callId.isNotBlank() && item.callId == entry.callId
                val sameCaller = item.platform == entry.platform &&
                    item.status == "RINGING" &&
                    (item.callerName.equals(entry.callerName, ignoreCase = true) ||
                        item.phoneNumber == entry.phoneNumber)
                if (sameId || sameCaller) {
                    matched = true
                    item.copy(status = "ENDED")
                } else {
                    item
                }
            }
            val finalHistory = if (matched) {
                updated
            } else {
                (listOf(entry.copy(status = "ENDED")) + updated).take(MAX_HISTORY)
            }
            _history.value = finalHistory
            saveHistoryLocked(context, uid, finalHistory)

            val curActive = _activeCall.value
            if (curActive != null &&
                ((entry.callId.isNotBlank() && curActive.callId == entry.callId) ||
                    curActive.platform == entry.platform)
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
                list.add(
                    CallDetectionEntry(
                        callId = obj.optString("id"),
                        callerName = obj.optString("name").ifBlank { "Unknown Caller" },
                        phoneNumber = obj.optString("num").ifBlank { "Unavailable" },
                        platform = obj.optString("plat").ifBlank { "Phone Call" },
                        status = obj.optString("st").ifBlank { "ENDED" },
                        timestampMillis = obj.optLong("ts", 0L)
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }
}

