package com.example.device

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.FileProvider
import com.example.MainActivity
import com.example.R
import com.example.data.PartnerEvent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Collections

object HandledEventsTracker {
    private const val PREFS_NAME = "copule_handled_events_prefs"
    private const val RETENTION_MS = 7L * 86_400_000L
    private const val MAX_PERSISTED = 400
    private val handledIds: MutableSet<String> = Collections.synchronizedSet(HashSet())

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var loadedFromPrefs: Boolean = false

    fun init(context: Context) {
        appContext = context.applicationContext
        ensureLoadedLocked(appContext)
    }

    private fun ensureLoadedLocked(ctx: Context?) {
        val targetCtx = ctx?.applicationContext ?: appContext ?: return
        if (loadedFromPrefs) return
        synchronized(this) {
            if (loadedFromPrefs) return
            val prefs = targetCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val editor = prefs.edit()
            var dirty = false
            for ((key, value) in prefs.all) {
                val ts = (value as? Number)?.toLong() ?: 0L
                if (ts <= 0L || (now - ts) > RETENTION_MS) {
                    editor.remove(key)
                    dirty = true
                } else {
                    handledIds.add(key)
                }
            }
            if (dirty) editor.apply()
            loadedFromPrefs = true
        }
    }

    fun isHandled(context: Context?, eventId: String): Boolean {
        if (eventId.isBlank()) return false
        ensureLoadedLocked(context)
        return handledIds.contains(eventId)
    }

    fun markHandled(context: Context?, eventId: String) {
        if (eventId.isBlank()) return
        ensureLoadedLocked(context)
        handledIds.add(eventId)
        val targetCtx = context?.applicationContext ?: appContext ?: return
        val prefs = targetCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit().putLong(eventId, System.currentTimeMillis())
        if (prefs.all.size > MAX_PERSISTED) {
            val oldestKeys = prefs.all.entries
                .sortedBy { (it.value as? Number)?.toLong() ?: 0L }
                .take(prefs.all.size - MAX_PERSISTED + 40)
                .map { it.key }
            oldestKeys.forEach { editor.remove(it) }
        }
        editor.apply()
    }

    fun markIfNew(eventId: String): Boolean = markIfNew(null, eventId)

    fun markIfNew(context: Context?, eventId: String): Boolean {
        if (eventId.isBlank()) return false
        ensureLoadedLocked(context)
        val isNew = handledIds.add(eventId)
        if (isNew) {
            markHandled(context, eventId)
        }
        return isNew
    }
}

object LiveRingStateHub {
    private val _activeIncomingRing = MutableStateFlow<PartnerEvent?>(null)
    val activeIncomingRing: StateFlow<PartnerEvent?> = _activeIncomingRing.asStateFlow()

    private val _ringStopEvents = MutableSharedFlow<PartnerEvent>(extraBufferCapacity = 16)
    val ringStopEvents: SharedFlow<PartnerEvent> = _ringStopEvents.asSharedFlow()

    @Synchronized
    fun tryClaimRingStart(context: Context, event: PartnerEvent): Boolean {
        if (event.id.isBlank()) return false
        if (!HandledEventsTracker.markIfNew(context, event.id)) {
            return false
        }
        _activeIncomingRing.value = event
        return true
    }

    fun startIncomingRing(event: PartnerEvent) {
        _activeIncomingRing.value = event
    }

    fun isActiveRing(eventId: String): Boolean {
        val cur = _activeIncomingRing.value ?: return false
        return eventId.isNotBlank() && cur.id == eventId
    }

    fun clearIncomingRing(eventId: String? = null) {
        val cur = _activeIncomingRing.value ?: return
        if (eventId.isNullOrBlank() || cur.id == eventId) {
            _activeIncomingRing.value = null
        }
    }

    fun notifyRingStopReceived(event: PartnerEvent) {
        _ringStopEvents.tryEmit(event)
    }
}

enum class RingAudioAction {
    SILENT_NO_AUDIO_NO_VIBRATE,
    VIBRATE_ONLY,
    PLAY_RESPECT_RINGTONE_AND_VIBRATE,
    PLAY_FORCE_ALARM_FULL_AND_VIBRATE,
    PLAY_FORCE_MEDIA_FULL_AND_VIBRATE
}

object RingAudioRoutingPolicy {
    fun resolve(
        respectDeviceMode: Boolean,
        interruptionFilter: Int,
        ringerMode: Int,
        ringStreamVolume: Int,
        hasDndAccess: Boolean,
        alarmStreamVolumeAfterMax: Int
    ): RingAudioAction {
        if (respectDeviceMode) {
            if (interruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) {
                return RingAudioAction.SILENT_NO_AUDIO_NO_VIBRATE
            }
            return when (ringerMode) {
                AudioManager.RINGER_MODE_SILENT -> RingAudioAction.SILENT_NO_AUDIO_NO_VIBRATE
                AudioManager.RINGER_MODE_VIBRATE -> RingAudioAction.VIBRATE_ONLY
                else -> if (ringStreamVolume <= 0) {
                    RingAudioAction.VIBRATE_ONLY
                } else {
                    RingAudioAction.PLAY_RESPECT_RINGTONE_AND_VIBRATE
                }
            }
        }

        val blockedByTotalSilence =
            interruptionFilter == NotificationManager.INTERRUPTION_FILTER_NONE && !hasDndAccess
        return if (alarmStreamVolumeAfterMax > 0 && !blockedByTotalSilence) {
            RingAudioAction.PLAY_FORCE_ALARM_FULL_AND_VIBRATE
        } else {
            RingAudioAction.PLAY_FORCE_MEDIA_FULL_AND_VIBRATE
        }
    }
}

object ActiveAudioController {
    private const val TAG = "ActiveAudioController"

    @Volatile
    private var activeMediaPlayer: MediaPlayer? = null

    @Volatile
    private var activeRingtone: Ringtone? = null

    @Volatile
    private var previousInterruptionFilter: Int? = null

    @Volatile
    private var previousAlarmVolume: Int? = null

    @Volatile
    private var previousAlarmMuted: Boolean? = null

    @Volatile
    private var previousMusicVolume: Int? = null

    @Volatile
    private var previousMusicMuted: Boolean? = null

    @Volatile
    private var previousRingerMode: Int? = null

    @Volatile
    private var activeAudioFocusRequest: Any? = null

    @Volatile
    private var activeAudioFocusListener: AudioManager.OnAudioFocusChangeListener? = null

    @Volatile
    private var ringWakeLock: PowerManager.WakeLock? = null

    fun startRingtoneAndVibrate(context: Context, respectDeviceMode: Boolean = false) {
        stopRingtoneAndVibrate(context)
        isRingSessionActive = true
        val appCtx = context.applicationContext
        val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

        val initialFilter = nm?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL
        val hasDndAccess = nm?.isNotificationPolicyAccessGranted == true
        val initialRingerMode = am?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        val initialRingVol = am?.getStreamVolume(AudioManager.STREAM_RING) ?: 1

        var alarmVolAfterMax = 1
        if (!respectDeviceMode) {
            if (hasDndAccess) {
                try {
                    if (initialFilter != NotificationManager.INTERRUPTION_FILTER_ALL) {
                        previousInterruptionFilter = initialFilter
                        nm?.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                    }
                } catch (_: Exception) {
                }
            }

            if (am != null) {
                try {
                    val curMode = am.ringerMode
                    if (curMode != AudioManager.RINGER_MODE_NORMAL) {
                        previousRingerMode = curMode
                        try {
                            am.ringerMode = AudioManager.RINGER_MODE_NORMAL
                        } catch (_: Exception) {
                        }
                    }
                } catch (_: Exception) {
                }
                try {
                    val curVol = am.getStreamVolume(AudioManager.STREAM_ALARM)
                    val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        previousAlarmMuted = runCatching { am.isStreamMute(AudioManager.STREAM_ALARM) }.getOrNull()
                        runCatching { am.adjustStreamVolume(AudioManager.STREAM_ALARM, AudioManager.ADJUST_UNMUTE, 0) }
                    }
                    if (maxVol > 0) {
                        previousAlarmVolume = curVol
                        am.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)
                    }
                    alarmVolAfterMax = am.getStreamVolume(AudioManager.STREAM_ALARM)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed raising alarm stream volume: ${e.message}")
                    alarmVolAfterMax = 0
                }
            }
        }

        val effectiveFilter = if (!respectDeviceMode && hasDndAccess) {
            nm?.currentInterruptionFilter ?: initialFilter
        } else {
            initialFilter
        }
        val action = RingAudioRoutingPolicy.resolve(
            respectDeviceMode = respectDeviceMode,
            interruptionFilter = effectiveFilter,
            ringerMode = initialRingerMode,
            ringStreamVolume = initialRingVol,
            hasDndAccess = hasDndAccess,
            alarmStreamVolumeAfterMax = alarmVolAfterMax
        )

        when (action) {
            RingAudioAction.SILENT_NO_AUDIO_NO_VIBRATE -> return
            RingAudioAction.VIBRATE_ONLY -> {
                triggerVibration(
                    context = appCtx,
                    pattern = longArrayOf(0, 500, 300, 500),
                    repeat = 0,
                    forAlarmOverride = false
                )
                return
            }
            RingAudioAction.PLAY_FORCE_MEDIA_FULL_AND_VIBRATE -> {
                if (am != null) {
                    try {
                        val curMusic = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                        val maxMusic = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            previousMusicMuted = runCatching { am.isStreamMute(AudioManager.STREAM_MUSIC) }.getOrNull()
                            runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0) }
                        }
                        if (maxMusic > 0) {
                            previousMusicVolume = curMusic
                            am.setStreamVolume(AudioManager.STREAM_MUSIC, maxMusic, 0)
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed raising media fallback volume: ${e.message}")
                    }
                }
            }
            RingAudioAction.PLAY_RESPECT_RINGTONE_AND_VIBRATE,
            RingAudioAction.PLAY_FORCE_ALARM_FULL_AND_VIBRATE -> Unit
        }

        val audioUsage = when (action) {
            RingAudioAction.PLAY_RESPECT_RINGTONE_AND_VIBRATE -> AudioAttributes.USAGE_NOTIFICATION_RINGTONE
            RingAudioAction.PLAY_FORCE_MEDIA_FULL_AND_VIBRATE -> AudioAttributes.USAGE_MEDIA
            else -> AudioAttributes.USAGE_ALARM
        }
        val audioStreamType = when (action) {
            RingAudioAction.PLAY_RESPECT_RINGTONE_AND_VIBRATE -> AudioManager.STREAM_RING
            RingAudioAction.PLAY_FORCE_MEDIA_FULL_AND_VIBRATE -> AudioManager.STREAM_MUSIC
            else -> AudioManager.STREAM_ALARM
        }
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(audioUsage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        acquireRingWakeLock(appCtx)
        requestRingAudioFocus(am, audioAttributes, audioStreamType)

        val candidateUris = collectCandidateRingtoneUris(appCtx)
        var startedPlayer = false

        for (uri in candidateUris) {
            try {
                val player = MediaPlayer().apply {
                    setAudioAttributes(audioAttributes)
                    setWakeMode(appCtx, PowerManager.PARTIAL_WAKE_LOCK)
                    setDataSource(appCtx, uri)
                    isLooping = true
                    prepare()
                    if (!respectDeviceMode) {
                        setVolume(1.0f, 1.0f)
                    }
                    start()
                }
                activeMediaPlayer = player
                startedPlayer = true
                break
            } catch (e: Exception) {
                Log.w(TAG, "MediaPlayer failed for uri=$uri: ${e.message}")
            }
        }

        if (!startedPlayer) {
            for (uri in candidateUris) {
                try {
                    val ringtone = RingtoneManager.getRingtone(appCtx, uri)
                    if (ringtone != null) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            ringtone.isLooping = true
                        }
                        ringtone.audioAttributes = audioAttributes
                        ringtone.play()
                        activeRingtone = ringtone
                        startedPlayer = true
                        break
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Ringtone fallback failed for uri=$uri: ${e.message}")
                }
            }
        }

        triggerVibration(
            context = appCtx,
            pattern = longArrayOf(0, 500, 300, 500),
            repeat = 0,
            forAlarmOverride = !respectDeviceMode
        )
    }

    private fun collectCandidateRingtoneUris(context: Context): List<Uri> {
        val uris = LinkedHashSet<Uri>()
        listOf(
            RingtoneManager.TYPE_RINGTONE,
            RingtoneManager.TYPE_ALARM,
            RingtoneManager.TYPE_NOTIFICATION
        ).forEach { type ->
            runCatching { RingtoneManager.getActualDefaultRingtoneUri(context, type) }
                .getOrNull()
                ?.let { uris.add(it) }
            runCatching { RingtoneManager.getDefaultUri(type) }
                .getOrNull()
                ?.let { uris.add(it) }
        }
        return uris.toList()
    }

    private fun requestRingAudioFocus(
        am: AudioManager?,
        audioAttributes: AudioAttributes,
        streamType: Int
    ) {
        if (am == null) return
        val listener = AudioManager.OnAudioFocusChangeListener { }
        activeAudioFocusListener = listener
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(audioAttributes)
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener(listener)
                    .build()
                activeAudioFocusRequest = focusRequest
                am.requestAudioFocus(focusRequest)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(listener, streamType, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
        } catch (_: Exception) {
        }
    }

    private fun abandonRingAudioFocus(am: AudioManager?) {
        if (am == null) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = activeAudioFocusRequest as? AudioFocusRequest
                if (req != null) {
                    am.abandonAudioFocusRequest(req)
                }
            } else {
                val listener = activeAudioFocusListener
                if (listener != null) {
                    @Suppress("DEPRECATION")
                    am.abandonAudioFocus(listener)
                }
            }
        } catch (_: Exception) {
        } finally {
            activeAudioFocusRequest = null
            activeAudioFocusListener = null
        }
    }

    private fun acquireRingWakeLock(context: Context) {
        try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (ringWakeLock?.isHeld == true) return
            ringWakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "CopuleConnect:RingWakeLock"
            ).apply {
                setReferenceCounted(false)
                acquire(130_000L)
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseRingWakeLock() {
        try {
            ringWakeLock?.let {
                if (it.isHeld) it.release()
            }
        } catch (_: Exception) {
        } finally {
            ringWakeLock = null
        }
    }

    fun stopRingtoneAndVibrate(context: Context) {
        val appCtx = context.applicationContext
        try {
            activeMediaPlayer?.let { mp ->
                try {
                    if (mp.isPlaying) mp.stop()
                } catch (_: Exception) {
                }
                try {
                    mp.release()
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        } finally {
            activeMediaPlayer = null
        }

        try {
            activeRingtone?.stop()
        } catch (_: Exception) {
        } finally {
            activeRingtone = null
        }

        isRingSessionActive = false
        isCallDetectionVibrating = false
        try {
            getVibrator(appCtx)?.cancel()
        } catch (_: Exception) {
        }

        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        abandonRingAudioFocus(am)
        releaseRingWakeLock()

        previousMusicVolume?.let { prevVol ->
            previousMusicVolume = null
            try {
                am?.setStreamVolume(AudioManager.STREAM_MUSIC, prevVol, 0)
            } catch (_: Exception) {
            }
        }
        previousMusicMuted?.let { wasMuted ->
            previousMusicMuted = null
            if (wasMuted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                runCatching { am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0) }
            }
        }
        previousAlarmVolume?.let { prevVol ->
            previousAlarmVolume = null
            try {
                am?.setStreamVolume(AudioManager.STREAM_ALARM, prevVol, 0)
            } catch (_: Exception) {
            }
        }
        previousAlarmMuted?.let { wasMuted ->
            previousAlarmMuted = null
            if (wasMuted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                runCatching { am?.adjustStreamVolume(AudioManager.STREAM_ALARM, AudioManager.ADJUST_MUTE, 0) }
            }
        }
        previousRingerMode?.let { prevMode ->
            previousRingerMode = null
            try {
                am?.ringerMode = prevMode
            } catch (_: Exception) {
            }
        }
        previousInterruptionFilter?.let { prevFilter ->
            previousInterruptionFilter = null
            try {
                val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                if (nm?.isNotificationPolicyAccessGranted == true) {
                    nm.setInterruptionFilter(prevFilter)
                }
            } catch (_: Exception) {
            }
        }
    }

    @Volatile
    private var isRingSessionActive: Boolean = false

    @Volatile
    private var isCallDetectionVibrating: Boolean = false

    fun pulseNudgeVibration(context: Context) {
        triggerVibration(context, longArrayOf(0, 120, 80, 120), -1, forAlarmOverride = false)
    }

    fun startCallDetectionVibration(context: Context) {
        isCallDetectionVibrating = true
        if (!isRingSessionActive) {
            triggerVibration(context.applicationContext, longArrayOf(0, 450, 350, 450, 600), 0, forAlarmOverride = false)
        }
    }

    fun stopCallDetectionVibration(context: Context) {
        isCallDetectionVibrating = false
        if (!isRingSessionActive) {
            try {
                getVibrator(context.applicationContext)?.cancel()
            } catch (_: Exception) {
            }
        }
    }

    fun isCallDetectionVibrationActive(): Boolean = isCallDetectionVibrating

    private fun triggerVibration(
        context: Context,
        pattern: LongArray,
        repeat: Int,
        forAlarmOverride: Boolean
    ) {
        val vibrator = getVibrator(context) ?: return
        try {
            val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                VibrationEffect.createWaveform(pattern, repeat)
            } else {
                null
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && effect != null) {
                val usage = if (forAlarmOverride) {
                    VibrationAttributes.USAGE_ALARM
                } else {
                    VibrationAttributes.USAGE_RINGTONE
                }
                val attrs = VibrationAttributes.Builder().setUsage(usage).build()
                vibrator.vibrate(effect, attrs)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && effect != null) {
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(if (forAlarmOverride) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, audioAttrs)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, repeat)
            }
        } catch (_: Exception) {
        }
    }

    private fun getVibrator(context: Context): Vibrator? {
        val app = context.applicationContext
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }
}

class PartnerNotificationHelper(private val context: Context) {

    companion object {
        const val CHANNEL_MESSAGES = "copule_messages"
        const val CHANNEL_ALERTS = "copule_alerts"
        const val CHANNEL_RING_RESPECT = "copule_ring_respect"
        const val CHANNEL_NUDGE = "copule_nudge_alerts"
        const val CHANNEL_CALL_DETECTION = "copule_call_detection"
        const val CHANNEL_SYNC = "copule_sync"
        const val ACTION_RESTORE_LIVE_NOTIFICATION = "com.sandip.copuleconnect.ACTION_RESTORE_LIVE_NOTIFICATION"
        const val FOREGROUND_SYNC_NOTIFICATION_ID = 4210
        const val RING_NOTIFICATION_ID = 4215
        const val MESSAGE_NOTIFICATION_ID = 4220
        const val DISCONNECT_NOTIFICATION_ID = 4225
        const val CALL_DETECTION_NOTIFICATION_ID = 4230
        private val nudgeNotifCounter = java.util.concurrent.atomic.AtomicInteger(4300)

        fun formatElapsedNoAgo(millis: Long, nowMillis: Long = System.currentTimeMillis()): String {
            if (millis <= 0L) return "just now"
            val diffSec = ((nowMillis - millis) / 1000L).coerceAtLeast(0L)
            return when {
                diffSec < 60L -> "<1 minute"
                diffSec < 3600L -> {
                    val mins = diffSec / 60L
                    "$mins ${if (mins == 1L) "minute" else "minutes"}"
                }
                else -> {
                    val totalMins = diffSec / 60L
                    val hours = totalMins / 60L
                    val remMins = totalMins % 60L
                    val hourWord = if (hours == 1L) "hour" else "hours"
                    val minWord = if (remMins == 1L) "minute" else "minutes"
                    "$hours $hourWord $remMins $minWord"
                }
            }
        }

        fun formatElapsedDuration(millis: Long, nowMillis: Long = System.currentTimeMillis()): String {
            if (millis <= 0L) return "just now"
            val diffSec = ((nowMillis - millis) / 1000L).coerceAtLeast(0L)
            return when {
                diffSec < 60L -> "<1 min ago"
                else -> "${formatElapsedNoAgo(millis, nowMillis)} ago"
            }
        }
    }

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val msgChannel = NotificationChannel(
                    CHANNEL_MESSAGES,
                    "Partner Messages",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Live messages from connected CopuleConnect partners"
                    enableVibration(true)
                }
                val alertChannel = NotificationChannel(
                    CHANNEL_ALERTS,
                    "Ring Partner Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Force Ring alerts and urgent companion updates"
                    enableVibration(true)
                    if (try { nm.isNotificationPolicyAccessGranted } catch (_: Throwable) { false }) {
                        setBypassDnd(true)
                    }
                }
                val respectChannel = NotificationChannel(
                    CHANNEL_RING_RESPECT,
                    "Ring Partner (Sound Mode)",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Ring alerts that respect device Silent, Vibrate, and DND settings"
                    enableVibration(true)
                }
                val nudgeChannel = NotificationChannel(
                    CHANNEL_NUDGE,
                    "Partner Nudges",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Heads-up partner nudges when overlay popups are unavailable"
                    enableVibration(true)
                }
                val callDetectionChannel = NotificationChannel(
                    CHANNEL_CALL_DETECTION,
                    "Call Detection (Vibration Only)",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Silent vibration-only alerts when your partner receives an incoming call"
                    setSound(null, null)
                    enableVibration(true)
                }
                val syncChannel = NotificationChannel(
                    CHANNEL_SYNC,
                    "CopuleConnect Live Status",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Real-time partner screen, active app, network, and battery indicator"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(msgChannel)
                nm.createNotificationChannel(alertChannel)
                nm.createNotificationChannel(respectChannel)
                nm.createNotificationChannel(nudgeChannel)
                nm.createNotificationChannel(callDetectionChannel)
                nm.createNotificationChannel(syncChannel)
            } catch (_: Throwable) {
            }
        }
    }

    private fun formatElapsed(millis: Long): String = formatElapsedDuration(millis)

    fun buildLivePartnerNotification(
        partnerName: String?,
        screenOn: Boolean,
        foregroundAppName: String,
        batteryPercent: Int,
        batteryCharging: Boolean = false,
        networkDisconnected: Boolean = false,
        lastScreenOnMillis: Long,
        lastActiveMillis: Long,
        hidePartnerUsage: Boolean = false,
        syncDegraded: Boolean = false
    ): Notification {
        ensureChannels()
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            FOREGROUND_SYNC_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val restoreIntent = Intent(context, RingActionReceiver::class.java).apply {
            action = ACTION_RESTORE_LIVE_NOTIFICATION
        }
        val restorePi = PendingIntent.getBroadcast(
            context,
            FOREGROUND_SYNC_NOTIFICATION_ID + 2,
            restoreIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val now = System.currentTimeMillis()
        val batteryLabel = if (batteryCharging) {
            "\u26A1 Charging $batteryPercent%"
        } else {
            "\uD83D\uDD0B $batteryPercent%"
        }
        val netLabel = when {
            networkDisconnected -> "Network: Disconnected"
            syncDegraded -> "Sync: Delayed (Reconnecting)"
            else -> "Network: Connected"
        }

        val title: String
        val body: String
        if (hidePartnerUsage) {
            title = "CopuleConnect Active"
            body = if (partnerName.isNullOrBlank()) {
                "CopuleConnect is active"
            } else {
                "Connected with $partnerName • Messaging active"
            }
        } else if (partnerName.isNullOrBlank()) {
            title = "CopuleConnect Active"
            body = "Ready for real-time partner status, alerts & messages"
        } else if (!screenOn) {
            val lastOnRef = if (lastScreenOnMillis > 0L) lastScreenOnMillis else lastActiveMillis
            val screenOffDuration = formatElapsedNoAgo(lastOnRef, now)
            title = "$partnerName • Screen Off"
            body = if (networkDisconnected || syncDegraded) {
                "Screen Off ($screenOffDuration) • Last active ${formatElapsedNoAgo(lastActiveMillis, now)} • $batteryLabel • $netLabel"
            } else {
                "Screen Off ($screenOffDuration) • $batteryLabel • $netLabel"
            }
        } else {
            val cleanFg = foregroundAppName.ifBlank { "Home Screen" }
            val presenceLabel = if (cleanFg.equals("Home Screen", ignoreCase = true)) {
                "Home Screen"
            } else {
                "Using: $cleanFg"
            }
            title = "$partnerName • $presenceLabel"
            val activeText = formatElapsedNoAgo(lastActiveMillis, now)
            body = "$batteryLabel • Last active $activeText • $netLabel"
        }

        return NotificationCompat.Builder(context, CHANNEL_SYNC)
            .setSmallIcon(R.drawable.ic_stat_copule)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(pi)
            .setDeleteIntent(restorePi)
            .build()
    }

    fun updateLivePartnerNotification(
        partnerName: String?,
        screenOn: Boolean,
        foregroundAppName: String,
        batteryPercent: Int,
        batteryCharging: Boolean = false,
        networkDisconnected: Boolean = false,
        lastScreenOnMillis: Long,
        lastActiveMillis: Long,
        hidePartnerUsage: Boolean = false,
        syncDegraded: Boolean = false
    ) {
        val notification = buildLivePartnerNotification(
            partnerName = partnerName,
            screenOn = screenOn,
            foregroundAppName = foregroundAppName,
            batteryPercent = batteryPercent,
            batteryCharging = batteryCharging,
            networkDisconnected = networkDisconnected,
            lastScreenOnMillis = lastScreenOnMillis,
            lastActiveMillis = lastActiveMillis,
            hidePartnerUsage = hidePartnerUsage,
            syncDegraded = syncDegraded
        )
        try {
            NotificationManagerCompat.from(context).notify(FOREGROUND_SYNC_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    fun showMessageNotification(
        connectionId: String,
        partnerUid: String,
        partnerName: String,
        messageText: String
    ) {
        ensureChannels()
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_messages", true)
            putExtra("connection_id", connectionId)
        }
        val contentPi = PendingIntent.getActivity(
            context,
            MESSAGE_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val remoteInput = RemoteInput.Builder(MessageReplyReceiver.KEY_TEXT_REPLY)
            .setLabel("Reply to $partnerName...")
            .build()

        val replyIntent = Intent(context, MessageReplyReceiver::class.java).apply {
            action = MessageReplyReceiver.ACTION_DIRECT_REPLY
            putExtra(MessageReplyReceiver.EXTRA_CONNECTION_ID, connectionId)
            putExtra(MessageReplyReceiver.EXTRA_PARTNER_UID, partnerUid)
            putExtra(MessageReplyReceiver.EXTRA_PARTNER_NAME, partnerName)
            putExtra(MessageReplyReceiver.EXTRA_NOTIFICATION_ID, MESSAGE_NOTIFICATION_ID)
        }
        val replyFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val replyPi = PendingIntent.getBroadcast(
            context,
            MESSAGE_NOTIFICATION_ID + 1,
            replyIntent,
            replyFlags
        )

        val replyAction = NotificationCompat.Action.Builder(
            R.drawable.ic_stat_copule,
            "Reply",
            replyPi
        ).addRemoteInput(remoteInput).setAllowGeneratedReplies(true).build()

        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_copule)
            .setContentTitle(partnerName)
            .setContentText(messageText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(messageText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .addAction(replyAction)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(MESSAGE_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    fun showRingNotification(
        connectionId: String,
        eventId: String,
        senderUid: String,
        senderName: String,
        respectDeviceMode: Boolean = false
    ) {
        ensureChannels()
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            context,
            RING_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(context, RingActionReceiver::class.java).apply {
            action = RingActionReceiver.ACTION_STOP_RING
            putExtra(RingActionReceiver.EXTRA_CONNECTION_ID, connectionId)
            putExtra(RingActionReceiver.EXTRA_EVENT_ID, eventId)
            putExtra(RingActionReceiver.EXTRA_SENDER_UID, senderUid)
            putExtra(RingActionReceiver.EXTRA_NOTIFICATION_ID, RING_NOTIFICATION_ID)
        }
        val stopPi = PendingIntent.getBroadcast(
            context,
            RING_NOTIFICATION_ID + 1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val channel = if (respectDeviceMode) CHANNEL_RING_RESPECT else CHANNEL_ALERTS
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_copule)
            .setContentTitle("Ring Partner Alert")
            .setContentText("$senderName is ringing your phone!")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(if (respectDeviceMode) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_ALARM)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(0, "Stop Ring", stopPi)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(RING_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    fun cancelRingNotification() {
        try {
            NotificationManagerCompat.from(context).cancel(RING_NOTIFICATION_ID)
        } catch (_: Exception) {
        }
    }

    fun showDisconnectRequestNotification(
        connectionId: String,
        title: String,
        messageText: String
    ) {
        ensureChannels()
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_connected_partners", true)
            putExtra("connection_id", connectionId)
        }
        val pi = PendingIntent.getActivity(
            context,
            DISCONNECT_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_copule)
            .setContentTitle(title)
            .setContentText(messageText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(messageText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(DISCONNECT_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    fun showNudgeNotificationFallback(
        eventId: String,
        senderName: String,
        messageText: String
    ) {
        ensureChannels()
        val notifId = 4300 + (nudgeNotifCounter.incrementAndGet() % 50)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_NUDGE)
            .setSmallIcon(R.drawable.ic_stat_copule)
            .setContentTitle("Nudge from $senderName")
            .setContentText(messageText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(messageText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setOnlyAlertOnce(false)
            .setAutoCancel(true)
            .setTimeoutAfter(8_000L)
            .setGroup("nudge_${eventId}_${notifId}")
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }

    fun showNotification(
        title: String,
        body: String,
        channelId: String = CHANNEL_ALERTS,
        id: Int = (System.currentTimeMillis() % 100000).toInt(),
        targetUrl: String? = null
    ) {
        ensureChannels()
        val parsedUri = if (!targetUrl.isNullOrBlank()) {
            try {
                Uri.parse(targetUrl)
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
        val intent = if (parsedUri != null) {
            Intent(Intent.ACTION_VIEW, parsedUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }
        val pi = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_copule)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
        }
    }

    fun startRingtoneAndVibrate(respectDeviceMode: Boolean = false) =
        ActiveAudioController.startRingtoneAndVibrate(context, respectDeviceMode)

    fun stopRingtoneAndVibrate() = ActiveAudioController.stopRingtoneAndVibrate(context)

    fun pulseNudgeVibration() = ActiveAudioController.pulseNudgeVibration(context)

    fun startCallDetectionVibration() = ActiveAudioController.startCallDetectionVibration(context)

    fun stopCallDetectionVibration() = ActiveAudioController.stopCallDetectionVibration(context)

    fun showIncomingCallDetectionNotification(
        partnerName: String,
        callerName: String,
        phoneNumber: String,
        platform: String,
        direction: String = "INCOMING"
    ) {
        ensureChannels()
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_call_detection", true)
        }
        val pi = PendingIntent.getActivity(
            context,
            CALL_DETECTION_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val details = buildString {
            append(callerName.ifBlank { "Unknown Caller" })
            if (phoneNumber.isNotBlank() && !phoneNumber.equals("Unavailable", ignoreCase = true) && phoneNumber != callerName) {
                append(" (").append(phoneNumber).append(")")
            }
            append(" • ").append(platform)
        }
        val directionLabel = if (direction.equals("OUTGOING", ignoreCase = true)) "Outgoing" else "Incoming"
        val notification = NotificationCompat.Builder(context, CHANNEL_CALL_DETECTION)
            .setSmallIcon(R.drawable.ic_stat_copule)
            .setContentTitle("$partnerName: $directionLabel $platform Call")
            .setContentText(details)
            .setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setSound(null)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setTimeoutAfter(45_000L)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(CALL_DETECTION_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    fun cancelCallDetectionNotification() {
        try {
            NotificationManagerCompat.from(context).cancel(CALL_DETECTION_NOTIFICATION_ID)
        } catch (_: Exception) {
        }
    }

    fun sanitizeAndNormalizeWebUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        if (lower.startsWith("javascript:") || lower.startsWith("data:") || lower.startsWith("file:") || lower.startsWith("content:") || lower.startsWith("intent:")) {
            return null
        }
        val candidate = if (lower.startsWith("http://") || lower.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val parsed = Uri.parse(candidate)
        val scheme = parsed.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        if (parsed.host.isNullOrBlank() || !parsed.host!!.contains('.')) return null
        return parsed.toString()
    }

    fun openSafeUrl(raw: String): Boolean {
        val safe = sanitizeAndNormalizeWebUrl(raw) ?: return false
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safe)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openCachedFileWithSystem(file: File, mimeType: String): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "Open ${file.name}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        } catch (_: Exception) {
            false
        }
    }
}
