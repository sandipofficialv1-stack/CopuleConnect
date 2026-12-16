package com.example.device

import android.app.AlarmManager
import android.app.ForegroundServiceStartNotAllowedException
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.CallDetectionCodec
import com.example.data.CallDetectionEntry
import com.example.data.ConnectionLog
import com.example.data.CopuleConnectRepository
import com.example.data.FirestoreQuotaGuard
import com.example.data.LivePartnerStateHub
import com.example.data.LocalChatStore
import com.example.data.LocalRewardsState
import com.example.data.LocalRewardsStore
import com.example.data.PartnerConnection
import com.example.data.PartnerMessage
import com.example.data.RelayJsonCodec
import com.example.data.RelayPacket
import com.example.data.TelemetryBundle
import com.example.data.UserProfile
import com.example.data.WalletAndRewardsRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@OptIn(ExperimentalCoroutinesApi::class)
class PartnerSyncService : Service() {

    companion object {
        private const val ACTION_STOP_EXPLICIT = "com.sandip.copuleconnect.ACTION_STOP_SYNC_SERVICE"
        private const val PREFS_PRESENCE = "copule_presence_prefs"
        private const val KEY_LAST_SCREEN_ON = "last_screen_on_millis"
        private const val KEY_EXPLICIT_STOP = "explicit_stop_requested"

        @Volatile
        private var explicitStopRequested = false

        @Volatile
        private var activeInstance: PartnerSyncService? = null

        private val _isRelayActiveFlow = MutableStateFlow(false)
        val isRelayActiveFlow: StateFlow<Boolean> = _isRelayActiveFlow.asStateFlow()

        fun isRunning(): Boolean = activeInstance != null

        fun isExplicitlyStopped(context: Context? = null): Boolean {
            if (explicitStopRequested) return true
            val appCtx = context?.applicationContext ?: return false
            return try {
                val persisted = appCtx.getSharedPreferences(PREFS_PRESENCE, Context.MODE_PRIVATE)
                    .getBoolean(KEY_EXPLICIT_STOP, false)
                explicitStopRequested = persisted
                persisted
            } catch (_: Exception) {
                false
            }
        }

        private fun persistExplicitStop(context: Context, stopped: Boolean) {
            explicitStopRequested = stopped
            try {
                context.applicationContext.getSharedPreferences(PREFS_PRESENCE, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_EXPLICIT_STOP, stopped)
                    .apply()
            } catch (_: Exception) {
            }
        }

        fun start(context: Context) {
            val appCtx = context.applicationContext
            persistExplicitStop(appCtx, false)
            SyncWatchdogJobService.schedule(appCtx)
            SyncWatchdogJobService.scheduleNetworkRecovery(appCtx)
            val intent = Intent(appCtx, PartnerSyncService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(appCtx, intent)
                } else {
                    appCtx.startService(intent)
                }
            } catch (e: Throwable) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
                    ConnectionLog.w("FGS start blocked by OS; scheduling backoff recovery", e)
                    SyncWatchdogJobService.scheduleBackoffRecovery(appCtx, "fgs_start_not_allowed")
                } else {
                    ConnectionLog.w("Service start failed; scheduling backoff recovery", e)
                    SyncWatchdogJobService.scheduleBackoffRecovery(appCtx, "service_start_failed")
                }
            }
        }

        fun recoverOrStart(context: Context, reason: String) {
            val appCtx = context.applicationContext
            val signedIn = try {
                Firebase.auth.currentUser != null
            } catch (_: Throwable) {
                false
            }
            if (!signedIn || isExplicitlyStopped(appCtx)) return
            val inst = activeInstance
            if (inst != null) {
                inst.performSelfHealingCheck(reason)
            } else {
                start(appCtx)
            }
        }

        fun performSelfHealingCheck(context: Context, reason: String) {
            recoverOrStart(context, reason)
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            persistExplicitStop(appCtx, true)
            SyncHealthTracker.clearRecoveryBackoff(appCtx)
            SyncWatchdogJobService.cancel(appCtx)
            try {
                appCtx.stopService(Intent(appCtx, PartnerSyncService::class.java))
            } catch (_: Exception) {
            }
        }

        fun restoreLiveNotification(context: Context) {
            val inst = activeInstance
            if (inst != null && Firebase.auth.currentUser != null && !isExplicitlyStopped(context)) {
                inst.restoreForegroundNotificationNow()
            } else if (Firebase.auth.currentUser != null && !isExplicitlyStopped(context)) {
                start(context)
            }
        }

        fun refreshStatus(context: Context) {
            activeInstance?.refreshPartnerNotificationDisplay(force = true)
        }

        fun wakePresenceSync(context: Context) {
            val inst = activeInstance
            if (inst != null && Firebase.auth.currentUser != null && !isExplicitlyStopped(context)) {
                inst.handleAlarmWakeSync()
            } else if (Firebase.auth.currentUser != null && !isExplicitlyStopped(context)) {
                recoverOrStart(context, reason = "wake_alarm")
            }
        }
    }

    private val serviceExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable !is CancellationException) {
            Log.e("PartnerSyncService", "Unhandled background coroutine error", throwable)
        }
    }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + serviceExceptionHandler)
    private lateinit var collector: DeviceTelemetryCollector
    private lateinit var notificationHelper: PartnerNotificationHelper
    private lateinit var repository: CopuleConnectRepository
    private var walletRepository: WalletAndRewardsRepository? = null

    private var rewardsStore: LocalRewardsStore? = null
    private var chatStore: LocalChatStore? = null

    private lateinit var presencePrefs: SharedPreferences
    private var presenceWakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var foregroundStarted = false
    private var loopsStarted = false
    private var lastSyncedScreenOn: Boolean? = null
    private var lastSyncedFgApp: String? = null
    private var lastSyncedBattery: Int = -1
    private var lastSyncedCharging: Boolean? = null
    private var lastSyncedNetwork: String? = null
    private var lastSyncedLovePoints: Int = -1
    private var lastSyncedDisplayName: String = ""
    private var lastSyncedAvatarHash: Int = 0
    private var lastSyncedPermsHash: Int = 0
    private var lastFullPresencePushMs: Long = 0L
    private var myLastScreenOnMillis: Long = 0L
    private val presencePushMutex = Mutex()
    private val telemetryUploadMutex = Mutex()

    private var cachedDeviceName: String = ""
    private var cachedDeviceModel: String = ""
    private var cachedAndroidVersion: String = ""
    private var cachedTotalScreenTimeMinutes: Int = 0
    private var cachedUsedAppsCount: Int = 0
    private var cachedPermissionsMap: Map<String, Boolean> = emptyMap()
    private var lastMetaRefreshMs: Long = 0L

    private val activeTransfersInFlight = ConcurrentHashMap.newKeySet<String>()
    private val notifiedMessageIds = ConcurrentHashMap.newKeySet<String>()
    private val initializedConnIds = ConcurrentHashMap.newKeySet<String>()
    private val activeConnectionsById = ConcurrentHashMap<String, PartnerConnection>()
    private val handledRelayKeys = ConcurrentHashMap.newKeySet<String>()
    private val chunkBuffers = ConcurrentHashMap<String, MutableMap<Int, RelayPacket>>()
    private val chunkBufferUpdatedAt = ConcurrentHashMap<String, Long>()
    private val requestedPresenceForConn = ConcurrentHashMap.newKeySet<String>()
    private var lastOwnerCodeSyncKey: String? = null
    private var lastRenderedNotificationSignature: String? = null

    @Volatile
    private var cachedBatteryPercent: Int? = null

    @Volatile
    private var cachedBatteryCharging: Boolean? = null

    @Volatile
    private var isSharingActive: Boolean = false

    @Volatile
    private var activeRingEventId: String? = null

    @Volatile
    private var latestPartnerName: String? = null

    @Volatile
    private var latestPartnerProfile: UserProfile? = null

    @Volatile
    private var latestMyDisplayName: String = "Partner"

    @Volatile
    private var latestMyCode: String = ""

    @Volatile
    private var latestMyProfile: UserProfile? = null

    @Volatile
    private var latestIsCodeSharerMode: Boolean = false

    private var screenReceiver: BroadcastReceiver? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var callLogObserver: ContentObserver? = null
    private var contactsObserver: ContentObserver? = null
    private var callLogSyncDebounceJob: Job? = null
    private var contactsSyncDebounceJob: Job? = null
    private var lastSyncedCallLogSignature: Int? = null
    private var lastSyncedContactsSignature: Int? = null
    private var presenceWatcherJob: Job? = null
    private var notificationElapsedTickerJob: Job? = null
    private var callDetectionMonitor: CallDetectionMonitor? = null
    private var callVibrationTimeoutJob: Job? = null
    private var networkLossDebounceJob: Job? = null
    private var listenerHealthSupervisorJob: Job? = null
    private val listenerJobs = mutableListOf<Job>()
    private val lastResyncAtMs = AtomicLong(0L)

    @Volatile
    private var wasNetworkOfflineOrDegraded: Boolean = false
    @Volatile
    private var lastClockOffsetMeasuredAtMs: Long = 0L
    @Volatile
    private var lastLoggedFgAppDiag: String = ""
    @Volatile
    private var lastLoggedValidatedState: Boolean? = null
    private val heartbeatLogCounter = AtomicLong(0L)
    private val presenceWakeSignal = Channel<Unit>(Channel.CONFLATED)

    private fun wakePresenceWatcher() {
        presenceWakeSignal.trySend(Unit)
    }

    private fun handleAlarmWakeSync() {
        val uid = try {
            Firebase.auth.currentUser?.uid
        } catch (_: Throwable) {
            null
        }
        if (uid.isNullOrBlank() || explicitStopRequested) return
        SyncHealthTracker.markSupervisorTick()
        val net = collector.assessNetwork()
        val activeConns = activeConnectionsById.values.filter { it.isActive() }
        val healthy = SyncHealthEvaluator.isPipelineHealthy(
            nowMs = System.currentTimeMillis(),
            canAttemptBackendSync = net.canAttemptBackendSync,
            isSharingActive = isSharingActive,
            hasActiveConnection = activeConns.isNotEmpty(),
            loopsStarted = loopsStarted && listenerJobs.any { it.isActive },
            listenersHealthy = SyncHealthTracker.isListenersHealthy(),
            lastPresenceLoopTickMs = SyncHealthTracker.getLastPresenceLoopTickMs(),
            lastRelayActivityMs = SyncHealthTracker.getLastRelayActivityMs(),
            lastServerAckMs = SyncHealthTracker.getLastServerAckMs(),
            lastHeartbeatSentMs = SyncHealthTracker.getLastHeartbeatSentMs(),
            consecutiveFailures = SyncHealthTracker.getConsecutiveFailures()
        )
        if (!loopsStarted || !healthy) {
            performSelfHealingCheck("alarm_wake")
        }
        if (isSharingActive) {
            wakePresenceWatcher()
            serviceScope.launch { pushPresenceIfNeeded(force = true) }
            schedulePresenceWakeAlarm(delayMs = 22_000L)
        } else {
            serviceScope.launch {
                val latestNet = collector.assessNetwork()
                if (latestNet.canAttemptBackendSync) {
                    activeConnectionsById.values
                        .filter { it.isActive() && (it.initiatorUid == uid || AppForegroundTracker.isAdminUnlocked) }
                        .forEach { conn ->
                            repository.sendTelemetryRequestRelay(conn, "presence")
                        }
                }
            }
            schedulePresenceWakeAlarm(delayMs = 60_000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        HandledEventsTracker.init(applicationContext)
        presencePrefs = getSharedPreferences(PREFS_PRESENCE, Context.MODE_PRIVATE)
        myLastScreenOnMillis = presencePrefs.getLong(KEY_LAST_SCREEN_ON, 0L)
        collector = DeviceTelemetryCollector(applicationContext)
        notificationHelper = PartnerNotificationHelper(applicationContext)
        val dbId = getString(R.string.firestore_database_id)
        repository = CopuleConnectRepository(FirebaseFirestore.getInstance(dbId))
        walletRepository = repository.createWalletRepositoryIfAvailable()
        cachedBatteryPercent = try { collector.collectBatteryPercent() } catch (_: Exception) { 100 }
        cachedBatteryCharging = try { collector.collectBatteryCharging() } catch (_: Exception) { false }
        cachedDeviceName = try { collector.collectDeviceName() } catch (_: Exception) { "Android Device" }
        cachedDeviceModel = try { collector.collectDeviceModel() } catch (_: Exception) { "Android" }
        cachedAndroidVersion = try { collector.collectAndroidVersion() } catch (_: Exception) { "Android" }
        try {
            notificationHelper.ensureChannels()
            val initialNotif = notificationHelper.buildLivePartnerNotification(
                partnerName = null,
                screenOn = true,
                foregroundAppName = "CopuleConnect",
                batteryPercent = cachedBatteryPercent ?: 100,
                batteryCharging = cachedBatteryCharging == true,
                networkDisconnected = false,
                lastScreenOnMillis = 0L,
                lastActiveMillis = 0L
            )
            startCompatForeground(initialNotif)
            foregroundStarted = true
        } catch (t: Throwable) {
            Log.w("PartnerSyncService", "startForeground not allowed or failed in onCreate", t)
            foregroundStarted = false
            if (!isExplicitlyStopped(applicationContext) && Firebase.auth.currentUser != null) {
                SyncWatchdogJobService.schedule(applicationContext)
            }
            stopSelf()
            return
        }
        SyncHealthTracker.clearRecoveryBackoff(applicationContext)
        SyncHealthTracker.markLoopTick()
        registerDeviceStateReceiver()
        registerNetworkCallback()
        SyncWatchdogJobService.schedule(applicationContext)
        SyncWatchdogJobService.scheduleNetworkRecovery(applicationContext)
        scheduleKeepAliveWatchdog(delayMs = 3 * 60_000L, wakeup = true)
    }

    private fun startCompatForeground(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                startForeground(
                    PartnerNotificationHelper.FOREGROUND_SYNC_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
                )
                return
            } catch (_: Throwable) {
                startForeground(
                    PartnerNotificationHelper.FOREGROUND_SYNC_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
                return
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                PartnerNotificationHelper.FOREGROUND_SYNC_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
            return
        }
        startForeground(PartnerNotificationHelper.FOREGROUND_SYNC_NOTIFICATION_ID, notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foregroundStarted) {
            try {
                stopSelf()
            } catch (_: Exception) {
            }
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP_EXPLICIT || explicitStopRequested) {
            try {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } catch (_: Exception) {
            }
            stopSelf()
            return START_NOT_STICKY
        }

        val currentUser = try {
            Firebase.auth.currentUser
        } catch (_: Throwable) {
            null
        }
        if (currentUser == null) {
            try {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } catch (_: Exception) {
            }
            stopSelf()
            return START_NOT_STICKY
        }

        SyncWatchdogJobService.schedule(applicationContext)
        scheduleKeepAliveWatchdog(delayMs = 3 * 60_000L, wakeup = true)
        CallDetectionSyncHub.ensureLoaded(applicationContext, currentUser.uid)
        if (!loopsStarted) {
            loopsStarted = true
            rewardsStore = LocalRewardsStore.get(applicationContext, currentUser.uid)
            chatStore = LocalChatStore.get(applicationContext, currentUser.uid)
            startRealtimePartnerListeners(currentUser.uid)
        } else if (isSharingActive) {
            serviceScope.launch { pushPresenceIfNeeded(force = false) }
        }
        return START_STICKY
    }

    private fun isDeviceInDozeIdleMode(): Boolean {
        return try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isDeviceIdleMode == true
        } catch (_: Throwable) {
            false
        }
    }

    private fun registerDeviceStateReceiver() {
        if (screenReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                try {
                    val action = intent?.action ?: return
                    var powerOrChargingChanged = false
                    var batteryPercentChanged = false
                    when (action) {
                        Intent.ACTION_BATTERY_CHANGED -> {
                            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                            if (level >= 0 && scale > 0) {
                                val nextPct = ((level * 100f) / scale).toInt().coerceIn(0, 100)
                                if (cachedBatteryPercent != nextPct) {
                                    cachedBatteryPercent = nextPct
                                    batteryPercentChanged = true
                                }
                            }
                            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                            val chargingNow = plugged > 0 ||
                                status == BatteryManager.BATTERY_STATUS_CHARGING ||
                                status == BatteryManager.BATTERY_STATUS_FULL
                            if (cachedBatteryCharging != chargingNow) {
                                cachedBatteryCharging = chargingNow
                                powerOrChargingChanged = true
                            }
                        }
                        Intent.ACTION_POWER_CONNECTED -> {
                            if (cachedBatteryCharging != true) {
                                cachedBatteryCharging = true
                                powerOrChargingChanged = true
                            }
                        }
                        Intent.ACTION_POWER_DISCONNECTED -> {
                            if (cachedBatteryCharging != false) {
                                cachedBatteryCharging = false
                                powerOrChargingChanged = true
                            }
                        }
                    }

                    val now = System.currentTimeMillis()
                    val screenOnOrUnlocked = action == Intent.ACTION_SCREEN_ON ||
                        action == Intent.ACTION_USER_PRESENT
                    val dozeExited = action == PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED &&
                        !isDeviceInDozeIdleMode()
                    val screenEvent = screenOnOrUnlocked || action == Intent.ACTION_SCREEN_OFF

                    if (screenOnOrUnlocked) {
                        myLastScreenOnMillis = now
                        presencePrefs.edit().putLong(KEY_LAST_SCREEN_ON, now).apply()
                    }
                    if (screenOnOrUnlocked || dozeExited) {
                        // Reset foreground scan cursor after sleep/Doze so first foreground app read is fresh
                        collector.resetPresenceCursor()
                        val uid = try {
                            Firebase.auth.currentUser?.uid
                        } catch (_: Throwable) {
                            null
                        }
                        if (!uid.isNullOrBlank() && !isExplicitlyStopped(applicationContext)) {
                            SyncWatchdogJobService.schedule(applicationContext)
                            SyncWatchdogJobService.scheduleNetworkRecovery(applicationContext)
                            scheduleKeepAliveWatchdog(delayMs = 3 * 60_000L, wakeup = true)
                            if (!loopsStarted || !listenerJobs.any { it.isActive }) {
                                performSelfHealingCheck(if (dozeExited) "doze_exit" else "screen_on_wake")
                            }
                            val activeConns = activeConnectionsById.values.filter { it.isActive() }
                            val staleServerAck = (now - SyncHealthTracker.getLastServerAckMs()) > 45_000L
                            val stalePresencePush = isSharingActive && (now - lastFullPresencePushMs) > 45_000L
                            val staleRelayRx = !isSharingActive && activeConns.isNotEmpty() &&
                                (now - SyncHealthTracker.getLastRelayActivityMs()) > 45_000L
                            val shouldResyncSockets = dozeExited ||
                                !SyncHealthTracker.isListenersHealthy() ||
                                SyncHealthTracker.getConsecutiveFailures() > 0 ||
                                staleServerAck ||
                                stalePresencePush ||
                                staleRelayRx

                            if (isSharingActive) {
                                if (presenceWatcherJob?.isActive != true) {
                                    updateSharingSyncState(uid, true)
                                } else {
                                    wakePresenceWatcher()
                                }
                                serviceScope.launch {
                                    if (shouldResyncSockets) {
                                        performFullNetworkRecoveryResync(
                                            if (dozeExited) "sharer_doze_exit" else "sharer_screen_on_wake"
                                        )
                                    } else {
                                        pushPresenceIfNeeded(force = true)
                                    }
                                }
                            } else {
                                refreshPartnerNotificationDisplay(force = true)
                                serviceScope.launch {
                                    if (shouldResyncSockets) {
                                        performFullNetworkRecoveryResync(
                                            if (dozeExited) "connector_doze_exit" else "connector_screen_on_wake"
                                        )
                                    } else {
                                        val net = collector.assessNetwork()
                                        if (net.canAttemptBackendSync) {
                                            activeConns
                                                .filter { it.initiatorUid == uid || AppForegroundTracker.isAdminUnlocked }
                                                .forEach { conn ->
                                                    repository.sendTelemetryRequestRelay(conn, "presence")
                                                }
                                        }
                                    }
                                }
                            }
                        }
                        return
                    }

                    if (!isSharingActive) return
                    if (action == Intent.ACTION_BATTERY_CHANGED && !batteryPercentChanged && !powerOrChargingChanged) {
                        // Ignore constant battery voltage/temperature broadcasts when % and charging didn't change
                        return
                    }
                    if (screenEvent) {
                        wakePresenceWatcher()
                    }
                    val isImmediateTrigger = powerOrChargingChanged || screenEvent
                    serviceScope.launch {
                        pushPresenceIfNeeded(force = isImmediateTrigger)
                    }
                } catch (_: Throwable) {
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        try {
            ContextCompat.registerReceiver(
                this,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            screenReceiver = receiver
        } catch (_: Exception) {
        }
    }

    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkLossDebounceJob?.cancel()
                SyncHealthTracker.markTransportChanged()
                FirestoreQuotaGuard.clearCooldown()
                val assessment = collector.assessNetwork()
                SyncDiagnosticLog.record(
                    component = SyncComponent.NETWORK,
                    eventType = SyncEventType.NETWORK_AVAILABLE,
                    success = true,
                    stage = assessment.transportType,
                    context = applicationContext
                )
                refreshPartnerNotificationDisplay(force = true)
                serviceScope.launch {
                    performFullNetworkRecoveryResync("network_available")
                }
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val assessment = collector.assessNetwork()
                if (assessment.hasValidatedInternet && lastLoggedValidatedState != true) {
                    lastLoggedValidatedState = true
                    SyncDiagnosticLog.record(
                        component = SyncComponent.NETWORK,
                        eventType = SyncEventType.INTERNET_VALIDATED,
                        success = true,
                        stage = assessment.transportType,
                        context = applicationContext
                    )
                }
                if (assessment.canAttemptBackendSync) {
                    networkLossDebounceJob?.cancel()
                    FirestoreQuotaGuard.clearCooldown()
                    refreshPartnerNotificationDisplay(force = false)
                    if (wasNetworkOfflineOrDegraded ||
                        lastSyncedNetwork != "Connected" ||
                        !SyncHealthTracker.isListenersHealthy()
                    ) {
                        serviceScope.launch {
                            performFullNetworkRecoveryResync("capabilities_restored")
                        }
                    }
                } else if (!assessment.hasAnyTransport || assessment.isCaptiveOrSuspended) {
                    scheduleDebouncedNetworkLossEvaluation()
                }
            }

            override fun onLost(network: Network) {
                SyncHealthTracker.markTransportChanged()
                scheduleDebouncedNetworkLossEvaluation()
            }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        } catch (_: Exception) {
        }
    }

    private fun scheduleDebouncedNetworkLossEvaluation() {
        networkLossDebounceJob?.cancel()
        networkLossDebounceJob = serviceScope.launch {
            delay(NetworkTransitionEvaluator.SWITCH_LOSS_DEBOUNCE_MS)
            val assessment = collector.assessNetwork()
            lastLoggedValidatedState = assessment.hasValidatedInternet
            refreshPartnerNotificationDisplay(force = true)
            if (!assessment.canAttemptBackendSync) {
                wasNetworkOfflineOrDegraded = true
                lastSyncedNetwork = assessment.toNetworkStatusLabel()
                SyncDiagnosticLog.record(
                    component = SyncComponent.NETWORK,
                    eventType = SyncEventType.NETWORK_LOST,
                    success = false,
                    errorCategory = if (!assessment.hasAnyTransport) "NO_NETWORK" else "CAPTIVE_OR_SUSPENDED",
                    stage = assessment.transportType,
                    context = applicationContext
                )
                ConnectionLog.w(
                    "NETWORK_DISCONNECTED hasTransport=${assessment.hasAnyTransport} " +
                        "validated=${assessment.hasValidatedInternet} captive=${assessment.isCaptiveOrSuspended}"
                )
                SyncWatchdogJobService.scheduleNetworkRecovery(applicationContext)
            } else if (!assessment.hasValidatedInternet) {
                wasNetworkOfflineOrDegraded = true
                SyncWatchdogJobService.scheduleNetworkRecovery(applicationContext)
            }
        }
    }

    private suspend fun performFullNetworkRecoveryResync(reason: String) {
        val uid = try {
            Firebase.auth.currentUser?.uid
        } catch (_: Throwable) {
            null
        } ?: return
        val now = System.currentTimeMillis()
        val prevResync = lastResyncAtMs.get()
        if ((now - prevResync) < 1_500L) return
        if (!lastResyncAtMs.compareAndSet(prevResync, now)) return

        val net = collector.assessNetwork()
        if (!net.canAttemptBackendSync) return

        wasNetworkOfflineOrDegraded = false
        FirestoreQuotaGuard.clearCooldown()
        SyncDiagnosticLog.record(
            component = SyncComponent.SERVICE,
            eventType = SyncEventType.SYNC_RECOVERY_STARTED,
            success = true,
            stage = reason,
            detail = "transport=${net.transportType} validated=${net.hasValidatedInternet}",
            context = applicationContext
        )
        ConnectionLog.d("NETWORK_RECOVERY_RESYNC reason=$reason transport=${net.transportType}")

        // Refresh Auth token best-effort so stale tokens after Doze/network drop don't break streams
        withTimeoutOrNull(3_000L) {
            try {
                Firebase.auth.currentUser?.getIdToken(false)?.await()
            } catch (_: Throwable) {
            }
        }

        SyncReconnectBus.triggerReconnect(reason)

        if (isSharingActive) {
            wakePresenceWatcher()
            pushPresenceIfNeeded(force = true)
        }
        activeConnectionsById.values
            .filter { it.isActive() && (it.initiatorUid == uid || AppForegroundTracker.isAdminUnlocked) }
            .forEach { conn ->
                serviceScope.launch {
                    repository.sendTelemetryRequestRelay(conn, "presence")
                }
            }
    }

    private fun ensureTelemetryObserversRegistered(uid: String) {
        if (!isSharingActive) return
        val mainHandler = Handler(Looper.getMainLooper())
        if (callLogObserver == null && collector.hasCallLogPermission()) {
            val observer = object : ContentObserver(mainHandler) {
                override fun onChange(selfChange: Boolean) {
                    scheduleRealtimeCallLogSync(uid, delayMs = 750L, force = false)
                }
            }
            try {
                contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer)
                callLogObserver = observer
            } catch (_: Exception) {
            }
        }
        if (contactsObserver == null && collector.hasContactsPermission()) {
            val observer = object : ContentObserver(mainHandler) {
                override fun onChange(selfChange: Boolean) {
                    scheduleRealtimeContactsSync(uid, delayMs = 1_500L)
                }
            }
            try {
                contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer)
                contactsObserver = observer
            } catch (_: Exception) {
            }
        }
        if (collector.hasPhoneStatePermission()) {
            val monitor = callDetectionMonitor ?: CallDetectionMonitor(applicationContext).also { callDetectionMonitor = it }
            monitor.start()
        }
    }

    private fun unregisterTelemetryObservers() {
        callDetectionMonitor?.stop()
        callDetectionMonitor = null
        callLogSyncDebounceJob?.cancel()
        callLogSyncDebounceJob = null
        contactsSyncDebounceJob?.cancel()
        contactsSyncDebounceJob = null
        callLogObserver?.let {
            try {
                contentResolver.unregisterContentObserver(it)
            } catch (_: Exception) {
            }
        }
        callLogObserver = null
        contactsObserver?.let {
            try {
                contentResolver.unregisterContentObserver(it)
            } catch (_: Exception) {
            }
        }
        contactsObserver = null
        lastSyncedCallLogSignature = null
        lastSyncedContactsSignature = null
    }

    private fun scheduleRealtimeCallLogSync(uid: String, delayMs: Long, force: Boolean) {
        if (!isSharingActive) return
        callLogSyncDebounceJob?.cancel()
        callLogSyncDebounceJob = serviceScope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (!isActive || !isSharingActive || !collector.hasCallLogPermission()) return@launch
            val calls = collector.collectCallLogs()
            val sig = buildString {
                append(calls.size)
                append('|')
                append(calls.count { it.isBlocked })
                calls.take(10).forEach { entry ->
                    append('|')
                    append(entry.timestampMillis)
                    append(':')
                    append(entry.number)
                    append(':')
                    append(entry.type)
                    append(':')
                    append(entry.durationSeconds)
                    append(':')
                    append(entry.isBlocked)
                }
            }.hashCode()
            if (!force && sig == lastSyncedCallLogSignature) return@launch
            lastSyncedCallLogSignature = sig
            val json = RelayJsonCodec.encodeTelemetry("callLog", TelemetryBundle(callLog = calls))
            activeConnectionsById.values
                .filter { it.isActive() && it.ownerUid == uid && it.initiatorUid != uid }
                .forEach { conn ->
                    repository.sendTelemetryResponseRelay(
                        connection = conn,
                        category = "callLog",
                        jsonPayload = json,
                        deterministicSingleDocId = "stream_${uid}_callLog"
                    )
                }
        }
    }

    private fun scheduleRealtimeContactsSync(uid: String, delayMs: Long) {
        if (!isSharingActive) return
        contactsSyncDebounceJob?.cancel()
        contactsSyncDebounceJob = serviceScope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (!isActive || !isSharingActive || !collector.hasContactsPermission()) return@launch
            val contacts = collector.collectContacts()
            val sig = (contacts.size * 31) + contacts.take(15).hashCode() + contacts.takeLast(15).hashCode()
            if (sig == lastSyncedContactsSignature) return@launch
            lastSyncedContactsSignature = sig
            val json = RelayJsonCodec.encodeTelemetry("contacts", TelemetryBundle(contacts = contacts))
            activeConnectionsById.values
                .filter { it.isActive() && it.ownerUid == uid && it.initiatorUid != uid }
                .forEach { conn ->
                    repository.sendTelemetryResponseRelay(
                        connection = conn,
                        category = "contacts",
                        jsonPayload = json,
                        deterministicSingleDocId = "stream_${uid}_contacts"
                    )
                }
        }
    }

    /**
     * Device live presence relay & observers ONLY run when this user is actively
     * connected in Code Sharer role (someone else connected using this user's code).
     * Heavy telemetry (App Usage, App List, Contacts, Call List, File Manager) is ONLY
     * collected & streamed on demand when partner requests it via REQ_TELEMETRY.
     */
    private fun updateSharingSyncState(uid: String, shouldSync: Boolean) {
        if (shouldSync == isSharingActive && (!shouldSync || presenceWatcherJob?.isActive == true)) {
            if (shouldSync) ensureTelemetryObserversRegistered(uid)
            return
        }
        isSharingActive = shouldSync
        if (!shouldSync) {
            releasePresenceWakeLock()
            unregisterTelemetryObservers()
            presenceWatcherJob?.cancel()
            presenceWatcherJob = null
            lastSyncedScreenOn = null
            lastSyncedFgApp = null
            lastSyncedBattery = -1
            lastSyncedCharging = null
            lastSyncedNetwork = null
            lastSyncedLovePoints = -1
            collector.resetPresenceCursor()
            return
        }
        ensureTelemetryObserversRegistered(uid)
        schedulePresenceWakeAlarm(delayMs = 22_000L)

        presenceWatcherJob?.cancel()
        presenceWatcherJob = serviceScope.launch {
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            } catch (_: Exception) {
            }
            var firstTick = true
            while (isActive && isSharingActive) {
                if (Firebase.auth.currentUser?.uid != uid) break
                SyncHealthTracker.markPresenceLoopTick()
                if (callDetectionMonitor == null && collector.hasPhoneStatePermission()) {
                    ensureTelemetryObserversRegistered(uid)
                }
                pushPresenceIfNeeded(force = firstTick)
                firstTick = false
                val interactive = collector.isScreenInteractive()
                if (!interactive) {
                    schedulePresenceWakeAlarm(delayMs = 22_000L)
                }
                val intervalMs = if (interactive) 1_000L else 22_000L
                withTimeoutOrNull(intervalMs) {
                    presenceWakeSignal.receive()
                }
            }
        }
    }

    private suspend fun pushPresenceIfNeeded(
        force: Boolean,
        targetConn: PartnerConnection? = null
    ) = presencePushMutex.withLock {
        val uid = Firebase.auth.currentUser?.uid ?: return@withLock
        if (!isSharingActive && targetConn == null) return@withLock
        if (FirestoreQuotaGuard.isWriteCoolingDown()) return@withLock
        val netAssessment = collector.assessNetwork()
        val presence = collector.collectLivePresence(
            previousLastScreenOnMillis = myLastScreenOnMillis,
            cachedBatteryPercent = cachedBatteryPercent,
            cachedBatteryCharging = cachedBatteryCharging
        )
        if (presence.screenOn && presence.lastScreenOnMillis > 0L) {
            myLastScreenOnMillis = presence.lastScreenOnMillis
            presencePrefs.edit().putLong(KEY_LAST_SCREEN_ON, myLastScreenOnMillis).apply()
        } else if (myLastScreenOnMillis == 0L && presence.lastScreenOnMillis > 0L) {
            myLastScreenOnMillis = presence.lastScreenOnMillis
            presencePrefs.edit().putLong(KEY_LAST_SCREEN_ON, myLastScreenOnMillis).apply()
        }

        val localPresenceState = NetworkTransitionEvaluator.resolveLocalPresenceState(
            assessment = netAssessment,
            consecutiveSyncFailures = SyncHealthTracker.getConsecutiveFailures(),
            isServiceRunning = foregroundStarted
        )
        val reachability = netAssessment.resolveReachabilityState()
        SyncHealthTracker.setReachabilityState(reachability)

        // Do not burn radio/CPU calling Firestore only when no working transport exists;
        // if hasAnyTransport && !hasValidatedInternet, still allow heartbeat probes to self-heal validation!
        if (targetConn == null && !netAssessment.canAttemptBackendSync) {
            lastSyncedNetwork = presence.networkStatus
            wasNetworkOfflineOrDegraded = true
            SyncWatchdogJobService.scheduleNetworkRecovery(applicationContext)
            return@withLock
        }

        val now = System.currentTimeMillis()
        if (cachedPermissionsMap.isEmpty() || force || (presence.screenOn && (now - lastMetaRefreshMs) >= 10_000L)) {
            cachedPermissionsMap = collector.collectPermissionsMap()
            if (collector.hasUsageAccess() && (lastMetaRefreshMs == 0L || (now - lastMetaRefreshMs) >= 60_000L)) {
                val (_, usageEntries, _) = collector.collectAppUsageToday()
                cachedTotalScreenTimeMinutes = usageEntries.sumOf { it.minutes }
                cachedUsedAppsCount = usageEntries.size
            }
            lastMetaRefreshMs = now
        }

        val rewards = rewardsStore?.state?.value ?: LocalRewardsState()
        val avatarHash = rewards.avatarBase64.hashCode()
        val permsHash = cachedPermissionsMap.hashCode()
        val changed = presence.screenOn != lastSyncedScreenOn ||
            presence.foregroundAppName != lastSyncedFgApp ||
            presence.batteryPercent != lastSyncedBattery ||
            presence.batteryCharging != lastSyncedCharging ||
            presence.networkStatus != lastSyncedNetwork ||
            rewards.lovePoints != lastSyncedLovePoints ||
            latestMyDisplayName != lastSyncedDisplayName ||
            avatarHash != lastSyncedAvatarHash ||
            permsHash != lastSyncedPermsHash
        val keepAliveInterval = if (presence.screenOn) 12_000L else 22_000L
        val keepAliveDue = (now - lastFullPresencePushMs) >= keepAliveInterval
        val deviceId = SyncHealthTracker.getOrCreateDeviceId(applicationContext)
        val wireOnlineStatus = localPresenceState.toWireOnlineStatus()
        val fgSyncTs = SyncHealthTracker.getLastForegroundAppCollectedMs().takeIf { it > 0L } ?: now
        val telemetrySyncTs = SyncHealthTracker.getLastTelemetrySyncedMs()

        if (targetConn != null) {
            val writeStartMs = System.currentTimeMillis()
            val res = repository.sendPresenceRelay(
                connection = targetConn,
                presence = presence,
                deviceName = cachedDeviceName,
                deviceModel = cachedDeviceModel,
                androidVersion = cachedAndroidVersion,
                totalScreenTimeMinutes = cachedTotalScreenTimeMinutes,
                usedAppsCount = cachedUsedAppsCount,
                permissionsMap = cachedPermissionsMap,
                rewards = rewards,
                displayName = latestMyDisplayName,
                onlineStatus = wireOnlineStatus,
                serviceHealthy = foregroundStarted,
                deviceId = deviceId,
                networkReachability = reachability.name,
                lastForegroundAppSyncMillis = fgSyncTs,
                lastDeviceTelemetrySyncMillis = telemetrySyncTs
            )
            if (res.isSuccess) {
                SyncHealthTracker.markHeartbeatSent(applicationContext, now)
                wasNetworkOfflineOrDegraded = false
                if (lastClockOffsetMeasuredAtMs == 0L || (now - lastClockOffsetMeasuredAtMs) >= 30 * 60_000L) {
                    lastClockOffsetMeasuredAtMs = now
                    serviceScope.launch {
                        repository.measureServerClockOffsetFromPresenceDoc(targetConn.id, uid, writeStartMs)
                    }
                }
            }
            return@withLock
        }

        if (force || changed || keepAliveDue) {
            val ownedConns = activeConnectionsById.values
                .filter { it.isActive() && it.ownerUid == uid && it.initiatorUid != uid }
            if (ownedConns.isEmpty()) return@withLock
            var anySuccess = false
            var firstWrittenConnId: String? = null
            val writeStartMs = System.currentTimeMillis()
            if (!presence.screenOn) {
                acquireShortPresenceWakeLock(2_500L)
            }
            try {
                for (conn in ownedConns) {
                    val res = repository.sendPresenceRelay(
                        connection = conn,
                        presence = presence,
                        deviceName = cachedDeviceName,
                        deviceModel = cachedDeviceModel,
                        androidVersion = cachedAndroidVersion,
                        totalScreenTimeMinutes = cachedTotalScreenTimeMinutes,
                        usedAppsCount = cachedUsedAppsCount,
                        permissionsMap = cachedPermissionsMap,
                        rewards = rewards,
                        displayName = latestMyDisplayName,
                        onlineStatus = wireOnlineStatus,
                        serviceHealthy = foregroundStarted,
                        deviceId = deviceId,
                        networkReachability = reachability.name,
                        lastForegroundAppSyncMillis = fgSyncTs,
                        lastDeviceTelemetrySyncMillis = telemetrySyncTs
                    )
                    if (res.isSuccess) {
                        anySuccess = true
                        if (firstWrittenConnId == null) firstWrittenConnId = conn.id
                    }
                }
            } finally {
                if (!presence.screenOn) {
                    releasePresenceWakeLock()
                }
            }
            if (anySuccess) {
                val recoveryNeeded = wasNetworkOfflineOrDegraded || SyncHealthTracker.getConsecutiveFailures() > 0
                wasNetworkOfflineOrDegraded = false
                SyncHealthTracker.markHeartbeatSent(applicationContext, now)
                lastSyncedScreenOn = presence.screenOn
                lastSyncedFgApp = presence.foregroundAppName
                lastSyncedBattery = presence.batteryPercent
                lastSyncedCharging = presence.batteryCharging
                lastSyncedNetwork = presence.networkStatus
                lastSyncedLovePoints = rewards.lovePoints
                lastSyncedDisplayName = latestMyDisplayName
                lastSyncedAvatarHash = avatarHash
                lastSyncedPermsHash = permsHash
                lastFullPresencePushMs = now

                val hbCount = heartbeatLogCounter.incrementAndGet()
                if (force || recoveryNeeded || hbCount == 1L || hbCount % 10L == 0L) {
                    SyncDiagnosticLog.record(
                        component = SyncComponent.HEARTBEAT,
                        eventType = SyncEventType.PRESENCE_HEARTBEAT_SUCCESS,
                        success = true,
                        stage = presence.foregroundAppName,
                        detail = "screen=${presence.screenOn} reach=${reachability.name}",
                        context = applicationContext
                    )
                }
                if (presence.foregroundAppName != lastLoggedFgAppDiag) {
                    lastLoggedFgAppDiag = presence.foregroundAppName
                    SyncDiagnosticLog.record(
                        component = SyncComponent.FOREGROUND_APP,
                        eventType = SyncEventType.FOREGROUND_APP_UPLOAD_SUCCESS,
                        success = true,
                        stage = presence.foregroundAppName
                    )
                }
                val connIdForRtt = firstWrittenConnId
                if (connIdForRtt != null && (lastClockOffsetMeasuredAtMs == 0L || (now - lastClockOffsetMeasuredAtMs) >= 30 * 60_000L)) {
                    lastClockOffsetMeasuredAtMs = now
                    serviceScope.launch {
                        repository.measureServerClockOffsetFromPresenceDoc(connIdForRtt, uid, writeStartMs)
                    }
                }
            } else {
                val errCat = SyncHealthTracker.getLastBackendErrorCategory().ifBlank { "WRITE_FAILED" }
                SyncDiagnosticLog.record(
                    component = SyncComponent.HEARTBEAT,
                    eventType = SyncEventType.PRESENCE_HEARTBEAT_FAILED,
                    success = false,
                    errorCategory = errCat,
                    stage = presence.foregroundAppName,
                    context = applicationContext
                )
                if (!presence.screenOn) {
                    SyncWatchdogJobService.scheduleBackoffRecovery(applicationContext, "presence_write_$errCat")
                }
            }
        }
    }

    private suspend fun fulfillTelemetryRequest(uid: String, packet: RelayPacket) {
        val conn = activeConnectionsById[packet.connectionId]
            ?: repository.getConnectionById(packet.connectionId)?.also { fetched ->
                if (fetched.isActive()) activeConnectionsById[fetched.id] = fetched
            }
            ?: return
        if (!conn.isActive()) return
        val category = packet.category
        if (category == "presence") {
            pushPresenceIfNeeded(force = true, targetConn = conn)
            return
        }

        if (category == "all") {
            pushPresenceIfNeeded(force = true, targetConn = conn)
            telemetryUploadMutex.withLock {
                runCatching {
                    val (dateLabel, entries, fg) = collector.collectAppUsageToday()
                    val totalMin = entries.sumOf { it.minutes }
                    cachedTotalScreenTimeMinutes = totalMin
                    cachedUsedAppsCount = entries.size
                    val b = TelemetryBundle(
                        usageDateLabel = dateLabel,
                        totalScreenTimeMinutes = totalMin,
                        foregroundAppName = fg,
                        usageApps = entries
                    )
                    repository.sendTelemetryResponseRelay(conn, "usage", RelayJsonCodec.encodeTelemetry("usage", b))
                }
                delay(150L)
                runCatching {
                    val b = TelemetryBundle(installedApps = collector.collectInstalledApps())
                    repository.sendTelemetryResponseRelay(conn, "appList", RelayJsonCodec.encodeTelemetry("appList", b))
                }
                delay(150L)
                runCatching {
                    val b = TelemetryBundle(contacts = if (collector.hasContactsPermission()) collector.collectContacts() else emptyList())
                    repository.sendTelemetryResponseRelay(conn, "contacts", RelayJsonCodec.encodeTelemetry("contacts", b))
                }
                delay(150L)
                runCatching {
                    val b = TelemetryBundle(callLog = if (collector.hasCallLogPermission()) collector.collectCallLogs() else emptyList())
                    repository.sendTelemetryResponseRelay(conn, "callLog", RelayJsonCodec.encodeTelemetry("callLog", b))
                }
                delay(150L)
                runCatching {
                    val b = TelemetryBundle(files = collector.collectInternalStorageFiles())
                    repository.sendTelemetryResponseRelay(conn, "files", RelayJsonCodec.encodeTelemetry("files", b))
                }
            }
            return
        }

        val bundle = when (category) {
            "usage" -> {
                val (dateLabel, entries, fg) = collector.collectAppUsageToday()
                val totalMin = entries.sumOf { it.minutes }
                cachedTotalScreenTimeMinutes = totalMin
                cachedUsedAppsCount = entries.size
                TelemetryBundle(
                    usageDateLabel = dateLabel,
                    totalScreenTimeMinutes = totalMin,
                    foregroundAppName = fg,
                    usageApps = entries
                )
            }
            "appList" -> TelemetryBundle(installedApps = collector.collectInstalledApps())
            "contacts" -> TelemetryBundle(
                contacts = if (collector.hasContactsPermission()) collector.collectContacts() else emptyList()
            )
            "callLog" -> TelemetryBundle(
                callLog = if (collector.hasCallLogPermission()) collector.collectCallLogs() else emptyList()
            )
            "files" -> TelemetryBundle(files = collector.collectInternalStorageFiles())
            else -> TelemetryBundle()
        }
        val json = RelayJsonCodec.encodeTelemetry(category, bundle)
        telemetryUploadMutex.withLock {
            repository.sendTelemetryResponseRelay(conn, category, json)
        }
    }

    private fun cancelRealtimeListeners() {
        listenerJobs.forEach { it.cancel() }
        listenerJobs.clear()
        listenerHealthSupervisorJob?.cancel()
        listenerHealthSupervisorJob = null
    }

    private fun performSelfHealingCheck(reason: String) {
        val uid = try {
            Firebase.auth.currentUser?.uid
        } catch (_: Throwable) {
            null
        }
        if (uid.isNullOrBlank() || isExplicitlyStopped(applicationContext)) return
        SyncHealthTracker.clearRecoveryBackoff(applicationContext)
        SyncWatchdogJobService.schedule(applicationContext)
        SyncWatchdogJobService.scheduleNetworkRecovery(applicationContext)
        scheduleKeepAliveWatchdog(delayMs = 3 * 60_000L, wakeup = true)
        if (!foregroundStarted) {
            start(applicationContext)
            return
        }
        if (!loopsStarted) {
            loopsStarted = true
            rewardsStore = rewardsStore ?: LocalRewardsStore.get(applicationContext, uid)
            chatStore = chatStore ?: LocalChatStore.get(applicationContext, uid)
            startRealtimePartnerListeners(uid)
            return
        }
        val net = collector.assessNetwork()
        val now = System.currentTimeMillis()
        val activeConns = activeConnectionsById.values.filter { it.isActive() }
        val healthy = SyncHealthEvaluator.isPipelineHealthy(
            nowMs = now,
            canAttemptBackendSync = net.canAttemptBackendSync,
            isSharingActive = isSharingActive,
            hasActiveConnection = activeConns.isNotEmpty(),
            loopsStarted = loopsStarted && listenerJobs.any { it.isActive },
            listenersHealthy = SyncHealthTracker.isListenersHealthy(),
            lastPresenceLoopTickMs = SyncHealthTracker.getLastPresenceLoopTickMs(),
            lastRelayActivityMs = SyncHealthTracker.getLastRelayActivityMs(),
            lastServerAckMs = SyncHealthTracker.getLastServerAckMs(),
            lastHeartbeatSentMs = SyncHealthTracker.getLastHeartbeatSentMs(),
            consecutiveFailures = SyncHealthTracker.getConsecutiveFailures()
        )
        if (!healthy) {
            ConnectionLog.w("SELF_HEAL_TRIGGERED reason=$reason listenersHealthy=${SyncHealthTracker.isListenersHealthy()} failures=${SyncHealthTracker.getConsecutiveFailures()}")
            startRealtimePartnerListeners(uid)
            serviceScope.launch {
                performFullNetworkRecoveryResync("self_heal_$reason")
            }
        } else if (isSharingActive && net.canAttemptBackendSync) {
            if (presenceWatcherJob?.isActive != true) {
                updateSharingSyncState(uid, true)
            } else {
                wakePresenceWatcher()
            }
            val lastHb = SyncHealthTracker.getLastHeartbeatSentMs()
            if (lastHb == 0L || (now - lastHb) > 45_000L) {
                serviceScope.launch { pushPresenceIfNeeded(force = true) }
            }
        } else if (net.canAttemptBackendSync) {
            serviceScope.launch {
                activeConns
                    .filter { it.initiatorUid == uid || AppForegroundTracker.isAdminUnlocked }
                    .forEach { conn ->
                        repository.sendTelemetryRequestRelay(conn, "presence")
                    }
            }
        }
    }

    private fun startRealtimePartnerListeners(uid: String) {
        cancelRealtimeListeners()
        LivePartnerStateHub.ensureLoaded(applicationContext, uid)
        _isRelayActiveFlow.value = true
        SyncHealthTracker.markLoopTick()
        val primaryConnFlow = repository.observeConnections(uid)
        val myProfileFlow = repository.observeUserProfile(uid)

        // Track own minimal profile name & connection code
        listenerJobs += serviceScope.launch {
            myProfileFlow.collect { mine ->
                latestMyProfile = mine
                if (mine != null) {
                    latestMyDisplayName = mine.displayName.ifBlank { "Partner" }
                    latestMyCode = mine.connectionCode
                }
            }
        }

        // Push presence immediately whenever local Love Points or avatar change
        listenerJobs += serviceScope.launch {
            rewardsStore?.state?.collect { state ->
                val avatarHash = state.avatarBase64.hashCode()
                if (isSharingActive && (state.lovePoints != lastSyncedLovePoints || avatarHash != lastSyncedAvatarHash)) {
                    try {
                        pushPresenceIfNeeded(force = true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
            }
        }

        // Keep connectionCodes/{myCode} owner slot count synced + toggle Sharer-only sync supervisor
        listenerJobs += serviceScope.launch {
            combine(myProfileFlow, primaryConnFlow) { mine, list ->
                (mine?.connectionCode ?: latestMyCode) to list
            }
                .collect { (code, list) ->
                    try {
                        val activeList = list.filter { it.isActive() }
                        activeConnectionsById.clear()
                        activeList.forEach { activeConnectionsById[it.id] = it }

                        val hasActiveSharerLink = activeList.any { it.ownerUid == uid && it.initiatorUid != uid }
                        updateSharingSyncState(uid, shouldSync = hasActiveSharerLink)

                        if (code.isNotBlank()) {
                            val activeOwned = activeList.filter { it.ownerUid == uid }
                            val count = activeOwned.size
                            val firstInitiator = activeOwned.firstOrNull()?.initiatorUid
                            val syncKey = "$code|$count|$firstInitiator"
                            if (syncKey != lastOwnerCodeSyncKey) {
                                val synced = repository.updateConnectionCodeOwnerStatus(code, count, firstInitiator)
                                if (synced) {
                                    lastOwnerCodeSyncKey = syncKey
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
        }

        // 1) Observe active partner live profile from LivePartnerStateHub and request initial presence
        listenerJobs += serviceScope.launch {
            combine(primaryConnFlow, LivePartnerStateHub.partnerProfiles) { list, profileMap ->
                list to profileMap
            }
                .collect { (list, profileMap) ->
                    try {
                        val activeList = list.filter { it.isActive() }
                        val activeIds = activeList.map { it.id }.toSet()
                        requestedPresenceForConn.retainAll(activeIds)

                        val isConnector = activeList.any { it.initiatorUid == uid }
                        val isSharer = activeList.any { it.ownerUid == uid && it.initiatorUid != uid }
                        latestIsCodeSharerMode = !isConnector && isSharer

                        val preferredId = AppForegroundTracker.selectedConnectionId
                        val active = activeList.firstOrNull { it.id == preferredId }
                            ?: activeList.firstOrNull { it.initiatorUid == uid }
                            ?: activeList.firstOrNull()

                        if (active == null) {
                            latestPartnerName = null
                            latestPartnerProfile = null
                            refreshPartnerNotificationDisplay(force = true)
                            ensureLiveNotificationTicker()
                        } else {
                            val partnerUid = active.partnerUidFor(uid)
                            val partnerProf = profileMap[partnerUid]
                            latestPartnerName = active.partnerDisplayNameFor(uid)
                            latestPartnerProfile = partnerProf
                            if (requestedPresenceForConn.add(active.id)) {
                                launch {
                                    repository.sendTelemetryRequestRelay(active, "presence")
                                    repository.sendTelemetryRequestRelay(active, "usage")
                                }
                            }
                            refreshPartnerNotificationDisplay(force = true)
                            ensureLiveNotificationTicker()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
        }

        // 1b) Listen to User Notifications in Firestore (Spark-compatible replacement for push server) -> show in device notification bar
        walletRepository?.let { wRepo ->
            listenerJobs += serviceScope.launch {
                try {
                    wRepo.observeUserNotifications(uid).collect { notifs ->
                        CoupleConnectFcmManager.maybeShowUserAlertNotifications(applicationContext, uid, notifs)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }

        // 1c) Hourly connected partner billing loop (30 LP / day spread hourly: 1, 1, 1, 2)
        listenerJobs += serviceScope.launch {
            while (isActive) {
                delay(5 * 60_000L)
                if (Firebase.auth.currentUser?.uid != uid) break
                try {
                    val hasActiveConn = activeConnectionsById.values.any { it.isActive() }
                    val store = rewardsStore
                    val wRepo = walletRepository
                    if (store != null) {
                        val debited = store.settleHourlyPartnerBilling(hasActivePartner = hasActiveConn)
                        if (debited > 0 && wRepo != null) {
                            val bucket = System.currentTimeMillis() / 3_600_000L
                            wRepo.debitLovePoints(
                                uid = uid,
                                amount = debited,
                                source = "HOURLY_PARTNER_USAGE",
                                reason = "Active connected partner hourly usage (30 LP/day)",
                                idempotencyKey = "hr_${uid}_$bucket"
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }

        // 1d) Call Detection sender stream: when Code Sharer device receives any incoming call (Phone, WhatsApp, Messenger, Telegram, etc.), forward to Code Connector partners
        listenerJobs += serviceScope.launch {
            CallDetectionEventBus.events.collect { entry ->
                if (Firebase.auth.currentUser?.uid != uid) return@collect
                if (!isSharingActive) return@collect
                val ownedConns = activeConnectionsById.values
                    .filter { it.isActive() && it.ownerUid == uid && it.initiatorUid != uid }
                if (ownedConns.isEmpty()) return@collect
                val eventType = if (entry.status == "ENDED") "CALL_ENDED" else "CALL_DETECTED"
                val encoded = CallDetectionCodec.encode(entry)
                ownedConns.forEach { conn ->
                    launch {
                        repository.sendEvent(
                            connection = conn,
                            senderName = latestMyDisplayName,
                            targetUid = conn.initiatorUid,
                            eventType = eventType,
                            payloadText = encoded,
                            respectDeviceMode = true
                        )
                    }
                }
            }
        }

        // 1e) 24-hour disappearing chat auto-cleanup loop (local storage + Firestore database)
        listenerJobs += serviceScope.launch {
            delay(15_000L)
            while (isActive) {
                if (Firebase.auth.currentUser?.uid != uid) break
                try {
                    val now = System.currentTimeMillis()
                    chatStore?.pruneExpiredMessages(nowMs = now)
                    val conns = activeConnectionsById.values.filter { it.isActive() }
                    for (conn in conns) {
                        repository.cleanupExpiredMessages(conn.id, nowMs = now)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                delay(10 * 60_000L)
            }
        }

        // 2) Ephemeral Relay Listener: ingest PRESENCE & RESP_TELEMETRY and fulfill REQ_TELEMETRY, deleting docs immediately
        listenerJobs += serviceScope.launch {
            primaryConnFlow
                .flatMapLatest { list ->
                    val activeList = list.filter { it.isActive() }
                    if (activeList.isEmpty()) flowOf(emptyList())
                    else merge(*activeList.map { repository.observeRelayPackets(it.id, uid) }.toTypedArray())
                }
                .collect { packets ->
                    try {
                        for (pkt in packets) {
                            if (pkt.targetUid != uid) continue
                            val updatedMs = pkt.updatedAt?.toDate()?.time ?: 0L
                            val dedupKey = "${pkt.connectionId}|${pkt.id}|${pkt.batchId}|${pkt.chunkIndex}|$updatedMs|${pkt.payloadJson.hashCode()}"
                            if (!handledRelayKeys.add(dedupKey)) continue
                            if (handledRelayKeys.size > 600) {
                                handledRelayKeys.clear()
                            }

                            when (pkt.packetType) {
                                "PRESENCE" -> {
                                    val resolvedConn = activeConnectionsById[pkt.connectionId]
                                        ?: repository.getConnectionById(pkt.connectionId)?.also { fetched ->
                                            if (fetched.isActive()) activeConnectionsById[fetched.id] = fetched
                                        }
                                    val displayName = resolvedConn?.partnerDisplayNameFor(uid)
                                        ?.ifBlank { "Partner" }
                                        ?: "Partner"
                                    val hasCustomNick = resolvedConn != null && (
                                        (resolvedConn.initiatorUid == uid && resolvedConn.partnerNickname.isNotBlank() && resolvedConn.partnerNickname != resolvedConn.ownerName) ||
                                            (resolvedConn.ownerUid == uid && resolvedConn.ownerPartnerNickname.isNotBlank())
                                        )
                                    val decoded = RelayJsonCodec.decodePresence(
                                        partnerUid = pkt.senderId,
                                        displayName = displayName,
                                        json = pkt.payloadJson,
                                        serverUpdatedAt = pkt.updatedAt,
                                        hasCustomNickname = hasCustomNick
                                    )
                                    if (decoded != null) {
                                        LivePartnerStateHub.updatePresence(
                                            partnerUid = pkt.senderId,
                                            profile = decoded,
                                            context = applicationContext,
                                            ownerUid = uid,
                                            rawJson = pkt.payloadJson,
                                            fromCache = pkt.fromCache
                                        )
                                    }
                                }
                                "REQ_TELEMETRY" -> {
                                    launch {
                                        repository.deleteRelayPacket(pkt.connectionId, pkt.id)
                                        fulfillTelemetryRequest(uid, pkt)
                                    }
                                }
                                "RESP_TELEMETRY" -> {
                                    if (pkt.totalChunks <= 1) {
                                        val bundle = RelayJsonCodec.decodeTelemetry(pkt.category, pkt.payloadJson)
                                        LivePartnerStateHub.updateTelemetryCategory(pkt.senderId, pkt.category, bundle)
                                        applyUsageSummaryToPresence(pkt.senderId, pkt.category, bundle)
                                        launch { repository.deleteRelayPacket(pkt.connectionId, pkt.id) }
                                    } else {
                                        val bufKey = "${pkt.connectionId}|${pkt.senderId}|${pkt.batchId}"
                                        val nowBuf = System.currentTimeMillis()
                                        chunkBufferUpdatedAt.entries.removeIf { (k, ts) ->
                                            val stale = (nowBuf - ts) > 90_000L
                                            if (stale) chunkBuffers.remove(k)
                                            stale
                                        }
                                        val map = chunkBuffers.getOrPut(bufKey) { ConcurrentHashMap() }
                                        chunkBufferUpdatedAt[bufKey] = nowBuf
                                        map[pkt.chunkIndex] = pkt
                                        if (map.size >= pkt.totalChunks) {
                                            chunkBufferUpdatedAt.remove(bufKey)
                                            val completed = chunkBuffers.remove(bufKey) ?: map
                                            val ordered = (0 until pkt.totalChunks).mapNotNull { idx -> completed[idx] }
                                            if (ordered.size == pkt.totalChunks) {
                                                val fullJson = ordered.joinToString("") { it.payloadJson }
                                                val bundle = RelayJsonCodec.decodeTelemetry(pkt.category, fullJson)
                                                LivePartnerStateHub.updateTelemetryCategory(pkt.senderId, pkt.category, bundle)
                                                applyUsageSummaryToPresence(pkt.senderId, pkt.category, bundle)
                                            }
                                            launch {
                                                completed.values.forEach { chunk ->
                                                    repository.deleteRelayPacket(chunk.connectionId, chunk.id)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
        }

        // 3) Listen to incoming partner events (Ring, Nudge, Link) across all active connections -> save locally & delete from Firestore
        listenerJobs += serviceScope.launch {
            primaryConnFlow
                .flatMapLatest { list ->
                    val activeList = list.filter { it.isActive() }
                    if (activeList.isEmpty()) flowOf(emptyList())
                    else merge(*activeList.map { repository.observeEvents(it.id, uid) }.toTypedArray())
                }
                .collect { events ->
                    try {
                        if (events.isNotEmpty()) {
                            events.groupBy { it.connectionId }.forEach { (connId, list) ->
                                chatStore?.upsertEvents(connId, list)
                            }
                        }

                    val currentRingId = activeRingEventId
                    if (currentRingId != null) {
                        val explicitlyAcked = events.any { it.id == currentRingId && it.acknowledged }
                        if (!LiveRingStateHub.isActiveRing(currentRingId) || explicitlyAcked) {
                            activeRingEventId = null
                            LiveRingStateHub.clearIncomingRing(currentRingId)
                            notificationHelper.stopRingtoneAndVibrate()
                            notificationHelper.cancelRingNotification()
                            PartnerOverlayManager.dismissRingOverlay(applicationContext)
                        }
                    }

                    val nowRingCheck = System.currentTimeMillis() - (LivePartnerStateHub.serverClockOffsetMs.value ?: 0L)
                    val latestStopMsByConn = HashMap<String, Long>()
                    for (e in events) {
                        if (e.targetUid == uid && e.eventType == "RING_STOP") {
                            val ts = e.createdAt?.toDate()?.time ?: 0L
                            val prev = latestStopMsByConn[e.connectionId] ?: 0L
                            if (ts > prev) latestStopMsByConn[e.connectionId] = ts
                        }
                    }

                    for (evt in events) {
                        if (evt.targetUid != uid || evt.acknowledged) continue
                        if (evt.eventType == "RING_START") {
                            val evtMs = evt.createdAt?.toDate()?.time ?: 0L
                            val stopMs = latestStopMsByConn[evt.connectionId] ?: 0L
                            val isStaleOrStopped = (evtMs > 0L && (nowRingCheck - evtMs) > 120_000L) ||
                                (evtMs > 0L && stopMs > 0L && evtMs <= stopMs)
                            if (isStaleOrStopped) {
                                HandledEventsTracker.markHandled(applicationContext, evt.id)
                                LiveRingStateHub.clearIncomingRing(evt.id)
                                chatStore?.markEventAcknowledged(evt.connectionId, evt.id)
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                                continue
                            }
                            if (!LiveRingStateHub.tryClaimRingStart(applicationContext, evt)) {
                                // Only delete if NOT currently actively ringing (meaning it was finished/stopped previously)
                                if (!LiveRingStateHub.isActiveRing(evt.id)) {
                                    chatStore?.markEventAcknowledged(evt.connectionId, evt.id)
                                    repository.acknowledgeEvent(evt.connectionId, evt.id)
                                }
                                continue
                            }
                            val senderDisplayName = activeConnectionsById[evt.connectionId]?.partnerDisplayNameFor(uid)
                                ?: evt.senderName
                            activeRingEventId = evt.id
                            notificationHelper.startRingtoneAndVibrate(respectDeviceMode = evt.respectDeviceMode)
                            notificationHelper.showRingNotification(
                                connectionId = evt.connectionId,
                                eventId = evt.id,
                                senderUid = evt.senderId,
                                senderName = senderDisplayName,
                                respectDeviceMode = evt.respectDeviceMode
                            )
                            val stopCallback: (String) -> Unit = { reason ->
                                if (activeRingEventId == evt.id || LiveRingStateHub.isActiveRing(evt.id)) {
                                    activeRingEventId = null
                                    LiveRingStateHub.clearIncomingRing(evt.id)
                                    HandledEventsTracker.markHandled(applicationContext, evt.id)
                                    notificationHelper.stopRingtoneAndVibrate()
                                    notificationHelper.cancelRingNotification()
                                    PartnerOverlayManager.dismissRingOverlay(applicationContext)
                                    chatStore?.markAllPendingRingsAcknowledged(evt.connectionId)
                                    serviceScope.launch {
                                        repository.acknowledgeEvent(evt.connectionId, evt.id)
                                        repository.sendEvent(
                                            connection = PartnerConnection(
                                                id = evt.connectionId,
                                                memberUids = evt.memberUids
                                            ),
                                            senderName = latestMyDisplayName,
                                            targetUid = evt.senderId,
                                            eventType = "RING_STOP",
                                            payloadText = reason
                                        )
                                    }
                                }
                            }
                            if (!AppForegroundTracker.isForeground && Settings.canDrawOverlays(applicationContext)) {
                                PartnerOverlayManager.showRingOverlay(
                                    context = applicationContext,
                                    senderName = senderDisplayName,
                                    onStopClicked = { stopCallback("Stopped by partner") }
                                )
                            }
                            serviceScope.launch {
                                delay(120_000L)
                                if (activeRingEventId == evt.id || LiveRingStateHub.isActiveRing(evt.id)) {
                                    stopCallback("Ring stopped automatically (2 min limit)")
                                }
                            }
                            continue
                        }
                        if (!HandledEventsTracker.markIfNew(applicationContext, evt.id)) {
                            if (evt.eventType == "RING_STOP") {
                                val prevRingId = activeRingEventId
                                activeRingEventId = null
                                LiveRingStateHub.clearIncomingRing()
                                LiveRingStateHub.notifyRingStopReceived(evt)
                                notificationHelper.stopRingtoneAndVibrate()
                                notificationHelper.cancelRingNotification()
                                PartnerOverlayManager.dismissRingOverlay(applicationContext)
                                chatStore?.markAllPendingRingsAcknowledged(evt.connectionId)
                                chatStore?.markEventAcknowledged(evt.connectionId, evt.id)
                                if (prevRingId != null) {
                                    repository.acknowledgeEvent(evt.connectionId, prevRingId)
                                }
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                            }
                            continue
                        }
                        val senderDisplayName = activeConnectionsById[evt.connectionId]?.partnerDisplayNameFor(uid)
                            ?: evt.senderName
                        when (evt.eventType) {
                            "NUDGE" -> {
                                PartnerOverlayManager.deliverIncomingNudge(
                                    context = applicationContext,
                                    notificationHelper = notificationHelper,
                                    event = evt,
                                    senderDisplayName = senderDisplayName
                                )
                                chatStore?.markEventAcknowledged(evt.connectionId, evt.id)
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                            }
                            "RING_STOP" -> {
                                val prevRingId = activeRingEventId
                                activeRingEventId = null
                                LiveRingStateHub.clearIncomingRing()
                                LiveRingStateHub.notifyRingStopReceived(evt)
                                notificationHelper.stopRingtoneAndVibrate()
                                notificationHelper.cancelRingNotification()
                                PartnerOverlayManager.dismissRingOverlay(applicationContext)
                                chatStore?.markAllPendingRingsAcknowledged(evt.connectionId)
                                chatStore?.markEventAcknowledged(evt.connectionId, evt.id)
                                if (prevRingId != null) {
                                    repository.acknowledgeEvent(evt.connectionId, prevRingId)
                                }
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                            }
                            "OPEN_LINK" -> {
                                val targetUrl = evt.url ?: evt.payloadText
                                val canLaunchDirectly = AppForegroundTracker.isForeground || Settings.canDrawOverlays(applicationContext)
                                if (canLaunchDirectly) {
                                    notificationHelper.openSafeUrl(targetUrl)
                                }
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                            }
                            "DISCONNECT_REQUEST" -> {
                                notificationHelper.showDisconnectRequestNotification(
                                    connectionId = evt.connectionId,
                                    title = "Disconnect Request from $senderDisplayName",
                                    messageText = evt.payloadText
                                )
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                            }
                            "DISCONNECT_RESPONSE" -> {
                                notificationHelper.showDisconnectRequestNotification(
                                    connectionId = evt.connectionId,
                                    title = "Disconnect Request Update ($senderDisplayName)",
                                    messageText = evt.payloadText
                                )
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                            }
                            "CALL_DETECTED" -> {
                                val evtMs = evt.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                                val isFresh = (System.currentTimeMillis() - evtMs) <= 60_000L
                                val canReceive = !latestIsCodeSharerMode || AppForegroundTracker.isAdminUnlocked
                                val parsed = CallDetectionCodec.decode(evt.payloadText, evtMs)
                                if (parsed != null && canReceive) {
                                    val enabled = CallDetectionSyncHub.isEnabled(applicationContext, uid)
                                    val shouldVibrate = enabled && isFresh
                                    CallDetectionSyncHub.recordDetectedCall(
                                        context = applicationContext,
                                        uid = uid,
                                        entry = parsed,
                                        activateVibration = shouldVibrate
                                    )
                                    if (shouldVibrate) {
                                        notificationHelper.startCallDetectionVibration()
                                        notificationHelper.showIncomingCallDetectionNotification(
                                            partnerName = senderDisplayName,
                                            callerName = parsed.callerName,
                                            phoneNumber = parsed.phoneNumber,
                                            platform = parsed.platform,
                                            direction = parsed.direction
                                        )
                                        callVibrationTimeoutJob?.cancel()
                                        callVibrationTimeoutJob = serviceScope.launch {
                                            delay(45_000L)
                                            CallDetectionSyncHub.markVibrationStopped()
                                            notificationHelper.stopCallDetectionVibration()
                                            notificationHelper.cancelCallDetectionNotification()
                                        }
                                    }
                                }
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                            }
                            "CALL_ENDED" -> {
                                val evtMs = evt.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                                val canReceive = !latestIsCodeSharerMode || AppForegroundTracker.isAdminUnlocked
                                val parsed = CallDetectionCodec.decode(evt.payloadText, evtMs)
                                if (parsed != null && canReceive) {
                                    CallDetectionSyncHub.recordCallEnded(applicationContext, uid, parsed)
                                    callVibrationTimeoutJob?.cancel()
                                    notificationHelper.stopCallDetectionVibration()
                                    notificationHelper.cancelCallDetectionNotification()
                                }
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                            }
                        }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
        }

        // 4) Listen to incoming partner messages -> save locally, mark delivered, auto-delete from Firestore once read/delivered
        listenerJobs += serviceScope.launch {
            primaryConnFlow
                .flatMapLatest { list ->
                    val activeList = list.filter { it.isActive() }
                    val activeIds = activeList.map { it.id }.toSet()
                    initializedConnIds.retainAll(activeIds)
                    if (activeList.isEmpty()) {
                        flowOf(Pair<PartnerConnection?, List<PartnerMessage>>(null, emptyList()))
                    } else {
                        merge(*activeList.map { conn ->
                            repository.observeMessages(conn.id, uid)
                                .map { msgs -> Pair<PartnerConnection?, List<PartnerMessage>>(conn, msgs) }
                        }.toTypedArray())
                    }
                }
                .collect { (conn, messages) ->
                    if (conn == null) return@collect
                    try {
                        if (messages.isNotEmpty()) {
                            chatStore?.upsertMessages(conn.id, messages)
                        }
                        val incoming = messages.filter { it.senderId != uid }
                        val undeliveredIds = incoming.filter { it.deliveredAtMillis == 0L }.map { it.id }
                        if (undeliveredIds.isNotEmpty()) {
                            repository.markMessagesDelivered(conn.id, undeliveredIds)
                        }

                        val firstLoadForConn = initializedConnIds.add(conn.id)
                        if (firstLoadForConn) {
                            incoming.forEach { notifiedMessageIds.add(it.id) }
                        } else {
                            val unreadNew = incoming.filter { it.readAtMillis == 0L && notifiedMessageIds.add(it.id) }
                            val latestNew = unreadNew.lastOrNull()
                            if (latestNew != null && !AppForegroundTracker.isMessagesOpen) {
                                val partnerDisplay = conn.partnerDisplayNameFor(uid)
                                notificationHelper.showMessageNotification(
                                    connectionId = conn.id,
                                    partnerUid = conn.partnerUidFor(uid),
                                    partnerName = partnerDisplay,
                                    messageText = latestNew.text
                                )
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
        }

        // 5) Listen to incoming partner file fetch requests across active connections
        listenerJobs += serviceScope.launch {
            primaryConnFlow
                .flatMapLatest { list ->
                    val activeList = list.filter { it.isActive() }
                    if (activeList.isEmpty()) flowOf(emptyList())
                    else merge(*activeList.map { repository.observePendingIncomingFileTransfers(it.id, uid) }.toTypedArray())
                }
                .collect { requests ->
                    for (req in requests) {
                        if (!activeTransfersInFlight.add(req.id)) continue
                        serviceScope.launch {
                            try {
                                val chunksResult = collector.readFileChunksBase64(req.pathOrUri)
                                chunksResult.onSuccess { chunks ->
                                    repository.fulfillFileTransfer(
                                        connectionId = req.connectionId,
                                        transferId = req.id,
                                        memberUids = req.memberUids,
                                        chunks = chunks,
                                        mimeType = req.mimeType,
                                        sizeBytes = req.sizeBytes
                                    )
                                }.onFailure { err ->
                                    repository.failFileTransfer(
                                        connectionId = req.connectionId,
                                        transferId = req.id,
                                        errorMsg = err.localizedMessage ?: "Failed to read file from partner storage."
                                    )
                                }
                            } finally {
                                activeTransfersInFlight.remove(req.id)
                            }
                        }
                    }
                }
        }

        // 6) Periodic in-process listener & heartbeat health supervisor (active in both Sharer and Connector modes)
        listenerHealthSupervisorJob = serviceScope.launch {
            while (isActive) {
                delay(45_000L)
                if (Firebase.auth.currentUser?.uid != uid) break
                SyncHealthTracker.markSupervisorTick()
                val net = collector.assessNetwork()
                val now = System.currentTimeMillis()
                val activeConns = activeConnectionsById.values.filter { it.isActive() }
                val healthy = SyncHealthEvaluator.isPipelineHealthy(
                    nowMs = now,
                    canAttemptBackendSync = net.canAttemptBackendSync,
                    isSharingActive = isSharingActive,
                    hasActiveConnection = activeConns.isNotEmpty(),
                    loopsStarted = loopsStarted && listenerJobs.any { it.isActive },
                    listenersHealthy = SyncHealthTracker.isListenersHealthy(),
                    lastPresenceLoopTickMs = SyncHealthTracker.getLastPresenceLoopTickMs(),
                    lastRelayActivityMs = SyncHealthTracker.getLastRelayActivityMs(),
                    lastServerAckMs = SyncHealthTracker.getLastServerAckMs(),
                    lastHeartbeatSentMs = SyncHealthTracker.getLastHeartbeatSentMs(),
                    consecutiveFailures = SyncHealthTracker.getConsecutiveFailures()
                )
                SyncHealthTracker.setReachabilityState(net.resolveReachabilityState(isDozeOrDegraded = !healthy))
                if (!healthy && net.canAttemptBackendSync) {
                    ConnectionLog.w("LISTENER_SUPERVISOR_UNHEALTHY triggering recovery")
                    performFullNetworkRecoveryResync("supervisor_stalled_pipeline")
                } else if (net.canAttemptBackendSync) {
                    val partner = latestPartnerProfile
                    val partnerAgeMs = partner?.let {
                        val ref = maxOf(it.lastSyncMillis, it.lastActiveMillis, it.lastRelaySyncMillis)
                        if (ref > 0L) (now - ref).coerceAtLeast(0L) else Long.MAX_VALUE
                    } ?: Long.MAX_VALUE
                    if (partner == null || partnerAgeMs > 28_000L) {
                        activeConns
                            .filter { it.initiatorUid == uid || AppForegroundTracker.isAdminUnlocked }
                            .forEach { conn ->
                                launch { repository.sendTelemetryRequestRelay(conn, "presence") }
                            }
                    }
                    refreshPartnerNotificationDisplay(force = false)
                }
            }
        }
    }

    private fun applyUsageSummaryToPresence(senderId: String, category: String, bundle: TelemetryBundle) {
        if (category != "usage" && category != "all") return
        val existing = LivePartnerStateHub.partnerProfiles.value[senderId] ?: return
        if (bundle.usageApps.isEmpty() && bundle.totalScreenTimeMinutes <= 0) return
        LivePartnerStateHub.updatePresence(
            senderId,
            existing.copy(
                totalScreenTimeMinutes = bundle.totalScreenTimeMinutes,
                usedAppsCount = bundle.usageApps.size
            )
        )
    }

    private fun ensureLiveNotificationTicker() {
        val partner = latestPartnerProfile
        val hideUsage = latestIsCodeSharerMode && !AppForegroundTracker.isAdminUnlocked
        val now = System.currentTimeMillis()
        val serverOffset = LivePartnerStateHub.serverClockOffsetMs.value
        val needsElapsedMinuteTick = partner != null &&
            (!partner.screenOn || partner.isNetworkDisconnected(now, latestMyProfile, serverOffset))
        if (hideUsage || !needsElapsedMinuteTick) {
            notificationElapsedTickerJob?.cancel()
            notificationElapsedTickerJob = null
            return
        }
        if (notificationElapsedTickerJob?.isActive == true) return
        notificationElapsedTickerJob = serviceScope.launch {
            while (isActive) {
                delay(30_000L)
                val p = latestPartnerProfile
                val hide = latestIsCodeSharerMode && !AppForegroundTracker.isAdminUnlocked
                if (hide || p == null) break
                val disconnected = p.isNetworkDisconnected(
                    System.currentTimeMillis(),
                    latestMyProfile,
                    LivePartnerStateHub.serverClockOffsetMs.value
                )
                if (p.screenOn && !disconnected) break
                refreshPartnerNotificationDisplay(force = false)
            }
        }
    }

    private fun restoreForegroundNotificationNow() {
        lastRenderedNotificationSignature = null
        val partner = latestPartnerProfile
        val name = latestPartnerName
        val hideUsage = latestIsCodeSharerMode && !AppForegroundTracker.isAdminUnlocked
        val now = System.currentTimeMillis()
        val serverOffset = LivePartnerStateHub.serverClockOffsetMs.value
        val networkDisconnected = partner?.isNetworkDisconnected(now, latestMyProfile, serverOffset) ?: false
        val syncDegraded = partner?.isSyncDegraded(now, latestMyProfile, serverOffset) ?: false
        val notif = if (name == null || partner == null || hideUsage) {
            notificationHelper.buildLivePartnerNotification(
                partnerName = name,
                screenOn = true,
                foregroundAppName = "CopuleConnect",
                batteryPercent = cachedBatteryPercent ?: 100,
                batteryCharging = cachedBatteryCharging == true,
                networkDisconnected = false,
                lastScreenOnMillis = 0L,
                lastActiveMillis = 0L,
                hidePartnerUsage = hideUsage,
                syncDegraded = false
            )
        } else {
            notificationHelper.buildLivePartnerNotification(
                partnerName = name,
                screenOn = partner.screenOn,
                foregroundAppName = partner.foregroundAppName,
                batteryPercent = partner.batteryPercent,
                batteryCharging = partner.batteryCharging,
                networkDisconnected = networkDisconnected,
                lastScreenOnMillis = partner.lastScreenOnMillis,
                lastActiveMillis = partner.lastActiveMillis,
                hidePartnerUsage = false,
                syncDegraded = syncDegraded
            )
        }
        try {
            if (!foregroundStarted) {
                refreshPartnerNotificationDisplay(force = true)
                return
            }
            startCompatForeground(notif)
        } catch (_: Throwable) {
            refreshPartnerNotificationDisplay(force = true)
        }
    }

    private fun refreshPartnerNotificationDisplay(force: Boolean = false) {
        val partner = latestPartnerProfile
        val name = latestPartnerName
        val hideUsage = latestIsCodeSharerMode && !AppForegroundTracker.isAdminUnlocked
        val now = System.currentTimeMillis()
        val serverOffset = LivePartnerStateHub.serverClockOffsetMs.value
        val networkDisconnected = partner?.isNetworkDisconnected(now, latestMyProfile, serverOffset) ?: false
        val syncDegraded = partner?.isSyncDegraded(now, latestMyProfile, serverOffset) ?: false
        val signature = if (name == null || partner == null || hideUsage) {
            "IDLE|$hideUsage|${name.orEmpty()}"
        } else {
            val minuteBucket = if (!partner.screenOn || networkDisconnected || syncDegraded) {
                val ref = if (!partner.screenOn && partner.lastScreenOnMillis > 0L) {
                    partner.lastScreenOnMillis
                } else {
                    partner.lastActiveMillis
                }
                if (ref > 0L) (now - ref) / 60_000L else -1L
            } else {
                0L
            }
            "LIVE|$name|${partner.screenOn}|${partner.foregroundAppName}|${partner.batteryPercent}|${partner.batteryCharging}|$networkDisconnected|$syncDegraded|$minuteBucket"
        }

        if (!force && signature == lastRenderedNotificationSignature) return
        lastRenderedNotificationSignature = signature

        if (name == null || partner == null || hideUsage) {
            notificationHelper.updateLivePartnerNotification(
                partnerName = name,
                screenOn = true,
                foregroundAppName = "CopuleConnect",
                batteryPercent = 100,
                batteryCharging = false,
                networkDisconnected = false,
                lastScreenOnMillis = 0L,
                lastActiveMillis = 0L,
                hidePartnerUsage = hideUsage,
                syncDegraded = false
            )
        } else {
            notificationHelper.updateLivePartnerNotification(
                partnerName = name,
                screenOn = partner.screenOn,
                foregroundAppName = partner.foregroundAppName,
                batteryPercent = partner.batteryPercent,
                batteryCharging = partner.batteryCharging,
                networkDisconnected = networkDisconnected,
                lastScreenOnMillis = partner.lastScreenOnMillis,
                lastActiveMillis = partner.lastActiveMillis,
                hidePartnerUsage = false,
                syncDegraded = syncDegraded
            )
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        try {
            if (!isExplicitlyStopped(applicationContext) && Firebase.auth.currentUser != null) {
                SyncWatchdogJobService.schedule(applicationContext)
                SyncWatchdogJobService.scheduleImmediateRecovery(applicationContext)
                scheduleKeepAliveWatchdog(delayMs = 2_500L, wakeup = true)
            }
        } catch (_: Throwable) {
        }
    }

    override fun onTimeout(startId: Int) {
        handleForegroundTimeout(startId)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        handleForegroundTimeout(startId)
    }

    private fun handleForegroundTimeout(startId: Int) {
        foregroundStarted = false
        releasePresenceWakeLock()
        try {
            if (!isExplicitlyStopped(applicationContext) && Firebase.auth.currentUser != null) {
                SyncWatchdogJobService.schedule(applicationContext)
                SyncWatchdogJobService.scheduleNetworkRecovery(applicationContext)
                SyncWatchdogJobService.scheduleBackoffRecovery(applicationContext, "fgs_timeout")
                scheduleKeepAliveWatchdog(delayMs = 5_000L, wakeup = true)
            }
        } catch (_: Throwable) {
        }
        try {
            stopSelf(startId)
        } catch (_: Throwable) {
        }
    }

    private fun schedulePresenceWakeAlarm(delayMs: Long = 22_000L) {
        try {
            if (explicitStopRequested || Firebase.auth.currentUser == null) return
            val wakeIntent = Intent(applicationContext, BootAndRestartReceiver::class.java).apply {
                action = BootAndRestartReceiver.ACTION_WAKE_PRESENCE_SYNC
            }
            val pi = PendingIntent.getBroadcast(
                applicationContext,
                4212,
                wakeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            am.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + delayMs,
                pi
            )
        } catch (_: Throwable) {
        }
    }

    private fun scheduleKeepAliveWatchdog(delayMs: Long = 3 * 60_000L, wakeup: Boolean = true) {
        try {
            if (explicitStopRequested || Firebase.auth.currentUser == null) return
            val restartIntent = Intent(applicationContext, BootAndRestartReceiver::class.java).apply {
                action = BootAndRestartReceiver.ACTION_RESTART_SYNC_SERVICE
            }
            val pi = PendingIntent.getBroadcast(
                applicationContext,
                4211,
                restartIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            if (wakeup) {
                am.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + delayMs,
                    pi
                )
            } else {
                am.set(
                    AlarmManager.ELAPSED_REALTIME,
                    SystemClock.elapsedRealtime() + delayMs,
                    pi
                )
            }
        } catch (_: Throwable) {
        }
    }

    private fun acquireShortPresenceWakeLock(timeoutMs: Long = 4_000L) {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val wl = presenceWakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "CopuleConnect:PresenceWakeLock"
            ).apply {
                setReferenceCounted(false)
                presenceWakeLock = this
            }
            wl.acquire(timeoutMs)
        } catch (_: Exception) {
        }
    }

    private fun releasePresenceWakeLock() {
        try {
            presenceWakeLock?.let {
                if (it.isHeld) it.release()
            }
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        _isRelayActiveFlow.value = false
        foregroundStarted = false
        loopsStarted = false
        if (activeInstance === this) {
            activeInstance = null
        }
        val uid = try {
            Firebase.auth.currentUser?.uid
        } catch (_: Throwable) {
            null
        }
        val conns = activeConnectionsById.values.toList()
        if (!uid.isNullOrBlank() && conns.isNotEmpty() && explicitStopRequested) {
            try {
                runBlocking(Dispatchers.IO) {
                    withTimeoutOrNull(1500L) {
                        conns.forEach { conn ->
                            repository.deletePresenceRelay(conn.id, uid)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        networkLossDebounceJob?.cancel()
        networkLossDebounceJob = null
        cancelRealtimeListeners()
        releasePresenceWakeLock()
        unregisterTelemetryObservers()
        screenReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        screenReceiver = null
        networkCallback?.let { cb ->
            try {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            } catch (_: Exception) {
            }
        }
        networkCallback = null
        serviceScope.cancel()
        try {
            if (!isExplicitlyStopped(applicationContext) && Firebase.auth.currentUser != null) {
                SyncWatchdogJobService.schedule(applicationContext)
                SyncWatchdogJobService.scheduleNetworkRecovery(applicationContext)
                SyncWatchdogJobService.scheduleImmediateRecovery(applicationContext)
                scheduleKeepAliveWatchdog(delayMs = 2_500L, wakeup = true)
            }
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }
}
