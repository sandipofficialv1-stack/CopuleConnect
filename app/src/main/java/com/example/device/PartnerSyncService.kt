package com.example.device

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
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
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.CopuleConnectRepository
import com.example.data.PartnerConnection
import com.example.data.PartnerMessage
import com.example.data.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.util.concurrent.ConcurrentHashMap

@OptIn(ExperimentalCoroutinesApi::class)
class PartnerSyncService : Service() {

    companion object {
        private const val ACTION_STOP_EXPLICIT = "com.sandip.copuleconnect.ACTION_STOP_SYNC_SERVICE"
        private const val PREFS_PRESENCE = "copule_presence_prefs"
        private const val KEY_LAST_SCREEN_ON = "last_screen_on_millis"

        @Volatile
        private var explicitStopRequested = false

        @Volatile
        private var activeInstance: PartnerSyncService? = null

        fun isExplicitlyStopped(): Boolean = explicitStopRequested

        fun start(context: Context) {
            explicitStopRequested = false
            val appCtx = context.applicationContext
            SyncWatchdogJobService.schedule(appCtx)
            val intent = Intent(appCtx, PartnerSyncService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(appCtx, intent)
                } else {
                    appCtx.startService(intent)
                }
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            explicitStopRequested = true
            val appCtx = context.applicationContext
            SyncWatchdogJobService.cancel(appCtx)
            try {
                appCtx.stopService(Intent(appCtx, PartnerSyncService::class.java))
            } catch (_: Exception) {
            }
        }

        fun restoreLiveNotification(context: Context) {
            val inst = activeInstance
            if (inst != null && Firebase.auth.currentUser != null && !explicitStopRequested) {
                inst.restoreForegroundNotificationNow()
            } else if (Firebase.auth.currentUser != null && !explicitStopRequested) {
                start(context)
            }
        }

        fun refreshStatus(context: Context) {
            activeInstance?.refreshPartnerNotificationDisplay(force = true)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var collector: DeviceTelemetryCollector
    private lateinit var notificationHelper: PartnerNotificationHelper
    private lateinit var repository: CopuleConnectRepository

    private lateinit var presencePrefs: SharedPreferences
    private var presenceWakeLock: PowerManager.WakeLock? = null

    private var loopsStarted = false
    private var lastSyncedScreenOn: Boolean? = null
    private var lastSyncedFgApp: String? = null
    private var lastSyncedBattery: Int = -1
    private var lastSyncedCharging: Boolean? = null
    private var lastSyncedNetwork: String? = null
    private var lastFullPresencePushMs: Long = 0L
    private var lastUsageSnapshotMs: Long = 0L
    private var lastHeavySnapshotMs: Long = 0L
    private var myLastScreenOnMillis: Long = 0L
    private val activeTransfersInFlight = HashSet<String>()
    private val notifiedMessageIds = HashSet<String>()
    private val initializedConnIds = HashSet<String>()
    private val activeConnectionsById = ConcurrentHashMap<String, PartnerConnection>()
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
    private var snapshotSyncJob: Job? = null
    private var notificationElapsedTickerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        presencePrefs = getSharedPreferences(PREFS_PRESENCE, Context.MODE_PRIVATE)
        myLastScreenOnMillis = presencePrefs.getLong(KEY_LAST_SCREEN_ON, 0L)
        collector = DeviceTelemetryCollector(applicationContext)
        notificationHelper = PartnerNotificationHelper(applicationContext)
        val dbId = getString(R.string.firestore_database_id)
        repository = CopuleConnectRepository(FirebaseFirestore.getInstance(dbId))
        cachedBatteryPercent = collector.collectBatteryPercent()
        cachedBatteryCharging = collector.collectBatteryCharging()
        notificationHelper.ensureChannels()
        startForeground(
            PartnerNotificationHelper.FOREGROUND_SYNC_NOTIFICATION_ID,
            notificationHelper.buildLivePartnerNotification(
                partnerName = null,
                screenOn = true,
                foregroundAppName = "CopuleConnect",
                batteryPercent = cachedBatteryPercent ?: 100,
                batteryCharging = cachedBatteryCharging == true,
                networkDisconnected = false,
                lastScreenOnMillis = 0L,
                lastActiveMillis = 0L
            )
        )
        registerDeviceStateReceiver()
        registerNetworkCallback()
        SyncWatchdogJobService.schedule(applicationContext)
        scheduleKeepAliveWatchdog(delayMs = 60_000L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_EXPLICIT || explicitStopRequested) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val currentUser = Firebase.auth.currentUser
        if (currentUser == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        if (!loopsStarted) {
            loopsStarted = true
            startRealtimePartnerListeners(currentUser.uid)
        }
        return START_STICKY
    }

    private fun registerDeviceStateReceiver() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val action = intent?.action
                var powerOrChargingChanged = false
                when (action) {
                    Intent.ACTION_BATTERY_CHANGED -> {
                        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                        if (level >= 0 && scale > 0) {
                            cachedBatteryPercent = ((level * 100f) / scale).toInt().coerceIn(0, 100)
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
                if (action == Intent.ACTION_SCREEN_ON || action == Intent.ACTION_USER_PRESENT) {
                    val now = System.currentTimeMillis()
                    myLastScreenOnMillis = now
                    presencePrefs.edit().putLong(KEY_LAST_SCREEN_ON, now).apply()
                }
                if (Firebase.auth.currentUser == null) return
                if (!isSharingActive) return
                val isImmediateTrigger = powerOrChargingChanged ||
                    action == Intent.ACTION_SCREEN_ON ||
                    action == Intent.ACTION_SCREEN_OFF ||
                    action == Intent.ACTION_USER_PRESENT
                serviceScope.launch {
                    pushPresenceIfNeeded(force = isImmediateTrigger)
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(
            this,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        screenReceiver = receiver
    }

    private fun registerNetworkCallback() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                refreshPartnerNotificationDisplay(force = true)
                if (isSharingActive && Firebase.auth.currentUser != null) {
                    serviceScope.launch { pushPresenceIfNeeded(force = true) }
                }
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                if (isSharingActive && Firebase.auth.currentUser != null) {
                    serviceScope.launch { pushPresenceIfNeeded(force = false) }
                }
            }

            override fun onLost(network: Network) {
                refreshPartnerNotificationDisplay(force = true)
                if (isSharingActive && Firebase.auth.currentUser != null) {
                    serviceScope.launch { pushPresenceIfNeeded(force = true) }
                }
            }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        } catch (_: Exception) {
        }
    }

    private fun ensureTelemetryObserversRegistered() {
        if (!isSharingActive) return
        val mainHandler = Handler(Looper.getMainLooper())
        if (callLogObserver == null && collector.hasCallLogPermission()) {
            val observer = object : ContentObserver(mainHandler) {
                override fun onChange(selfChange: Boolean) {
                    scheduleRealtimeCallLogSync(delayMs = 750L, force = false)
                }
            }
            try {
                contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer)
                callLogObserver = observer
                scheduleRealtimeCallLogSync(delayMs = 250L, force = true)
            } catch (_: Exception) {
            }
        }
        if (contactsObserver == null && collector.hasContactsPermission()) {
            val observer = object : ContentObserver(mainHandler) {
                override fun onChange(selfChange: Boolean) {
                    scheduleRealtimeContactsSync(delayMs = 1_500L)
                }
            }
            try {
                contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer)
                contactsObserver = observer
                scheduleRealtimeContactsSync(delayMs = 400L)
            } catch (_: Exception) {
            }
        }
    }

    private fun unregisterTelemetryObservers() {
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

    private fun scheduleRealtimeCallLogSync(delayMs: Long, force: Boolean) {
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
            repository.syncCallLogsOnly(calls)
        }
    }

    private fun scheduleRealtimeContactsSync(delayMs: Long) {
        if (!isSharingActive) return
        contactsSyncDebounceJob?.cancel()
        contactsSyncDebounceJob = serviceScope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (!isActive || !isSharingActive || !collector.hasContactsPermission()) return@launch
            val contacts = collector.collectContacts()
            val sig = (contacts.size * 31) + contacts.take(15).hashCode() + contacts.takeLast(15).hashCode()
            if (sig == lastSyncedContactsSignature) return@launch
            lastSyncedContactsSignature = sig
            repository.syncContactsOnly(contacts)
        }
    }

    /**
     * Device telemetry & live presence syncing ONLY runs when this user is connected
     * in Code Sharer role (someone else connected using this user's code).
     * Unconnected users and pure Code Connectors run ZERO background telemetry sync.
     */
    private fun updateSharingSyncState(uid: String, shouldSync: Boolean) {
        if (shouldSync == isSharingActive && (!shouldSync || presenceWatcherJob?.isActive == true)) {
            if (shouldSync) ensureTelemetryObserversRegistered()
            return
        }
        isSharingActive = shouldSync
        if (!shouldSync) {
            releasePresenceWakeLock()
            unregisterTelemetryObservers()
            presenceWatcherJob?.cancel()
            presenceWatcherJob = null
            snapshotSyncJob?.cancel()
            snapshotSyncJob = null
            lastSyncedScreenOn = null
            lastSyncedFgApp = null
            lastSyncedBattery = -1
            lastSyncedCharging = null
            lastSyncedNetwork = null
            lastUsageSnapshotMs = 0L
            lastHeavySnapshotMs = 0L
            collector.resetPresenceCursor()
            return
        }
        acquireTimedPresenceWakeLock()
        ensureTelemetryObserversRegistered()

        presenceWatcherJob?.cancel()
        presenceWatcherJob = serviceScope.launch {
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            } catch (_: Exception) {
            }
            while (isActive && isSharingActive) {
                if (Firebase.auth.currentUser?.uid != uid) break
                pushPresenceIfNeeded(force = false)
                // Ultra-fast 600ms incremental delta check while screen ON -> instant switch with zero lag;
                // slows to 10s while screen is OFF.
                val intervalMs = if (collector.isScreenInteractive()) 600L else 10_000L
                delay(intervalMs)
            }
        }

        snapshotSyncJob?.cancel()
        snapshotSyncJob = serviceScope.launch {
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            } catch (_: Exception) {
            }
            while (isActive && isSharingActive) {
                if (Firebase.auth.currentUser?.uid != uid) break
                ensureTelemetryObserversRegistered()
                val now = System.currentTimeMillis()
                val dueUsage = (now - lastUsageSnapshotMs) >= 180_000L
                val dueHeavy = (now - lastHeavySnapshotMs) >= 600_000L
                if (dueUsage || dueHeavy) {
                    lastUsageSnapshotMs = now
                    val hb = collector.collectHeartbeat()
                    yield()
                    val apps = if (dueHeavy) collector.collectInstalledApps() else null
                    if (dueHeavy) yield()
                    val contacts = if (dueHeavy && collector.hasContactsPermission()) collector.collectContacts() else null
                    if (dueHeavy) yield()
                    val calls = if (dueHeavy && collector.hasCallLogPermission()) collector.collectCallLogs() else null
                    if (dueHeavy) yield()
                    val files = if (dueHeavy) collector.collectInternalStorageFiles().ifEmpty { null } else null
                    if (dueHeavy) {
                        lastHeavySnapshotMs = now
                    }
                    repository.syncDeviceSnapshot(
                        heartbeat = hb,
                        installedApps = apps,
                        contacts = contacts,
                        callLogs = calls,
                        sharedFiles = files
                    )
                }
                delay(30_000L)
            }
        }
    }

    private suspend fun pushPresenceIfNeeded(force: Boolean) {
        if (!isSharingActive) return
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
        val now = System.currentTimeMillis()
        val changed = presence.screenOn != lastSyncedScreenOn ||
            presence.foregroundAppName != lastSyncedFgApp ||
            presence.batteryPercent != lastSyncedBattery ||
            presence.batteryCharging != lastSyncedCharging ||
            presence.networkStatus != lastSyncedNetwork
        val keepAliveInterval = if (presence.screenOn) 4_000L else 10_000L
        val keepAliveDue = (now - lastFullPresencePushMs) >= keepAliveInterval

        if (force || changed) {
            acquireTimedPresenceWakeLock()
            lastSyncedScreenOn = presence.screenOn
            lastSyncedFgApp = presence.foregroundAppName
            lastSyncedBattery = presence.batteryPercent
            lastSyncedCharging = presence.batteryCharging
            lastSyncedNetwork = presence.networkStatus
            lastFullPresencePushMs = now
            repository.updateLivePresence(presence)
            scheduleKeepAliveWatchdog(delayMs = 60_000L)
        } else if (keepAliveDue) {
            lastFullPresencePushMs = now
            repository.updateKeepAliveHeartbeat(presence.networkStatus)
            scheduleKeepAliveWatchdog(delayMs = 60_000L)
        }
    }

    private fun startRealtimePartnerListeners(uid: String) {
        val primaryConnFlow = repository.observeConnections(uid)

        // Track own profile name & connection code for Ring stop messages and owner slot tracking
        serviceScope.launch {
            repository.observeUserProfile(uid).collect { mine ->
                if (mine != null) {
                    latestMyDisplayName = mine.displayName.ifBlank { "Partner" }
                    latestMyCode = mine.connectionCode
                    if (mine.lastScreenOnMillis > myLastScreenOnMillis) {
                        myLastScreenOnMillis = mine.lastScreenOnMillis
                        presencePrefs.edit().putLong(KEY_LAST_SCREEN_ON, myLastScreenOnMillis).apply()
                    }
                }
            }
        }

        // Keep connectionCodes/{myCode} owner slot count synced + toggle Sharer-only sync supervisor
        serviceScope.launch {
            primaryConnFlow.collect { list ->
                val activeList = list.filter { it.isActive() }
                activeConnectionsById.clear()
                activeList.forEach { activeConnectionsById[it.id] = it }

                val hasActiveSharerLink = activeList.any { it.ownerUid == uid && it.initiatorUid != uid }
                updateSharingSyncState(uid, shouldSync = hasActiveSharerLink)

                val code = latestMyCode
                if (code.isNotBlank()) {
                    val activeOwned = activeList.filter { it.ownerUid == uid }
                    val count = activeOwned.size
                    val firstInitiator = activeOwned.firstOrNull()?.initiatorUid
                    val syncKey = "$code|$count|$firstInitiator"
                    if (syncKey != lastOwnerCodeSyncKey) {
                        lastOwnerCodeSyncKey = syncKey
                        repository.updateConnectionCodeOwnerStatus(code, count, firstInitiator)
                    }
                }
            }
        }

        // 1) Listen to active partner profile continuously and update Notification Center immediately
        serviceScope.launch {
            primaryConnFlow
                .flatMapLatest { list ->
                    val activeList = list.filter { it.isActive() }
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
                        flowOf(null)
                    } else {
                        latestPartnerName = active.partnerDisplayNameFor(uid)
                        repository.observePartnerProfile(active.partnerUidFor(uid))
                    }
                }
                .collect { partnerProf ->
                    latestPartnerProfile = partnerProf
                    refreshPartnerNotificationDisplay(force = true)
                    ensureLiveNotificationTicker()
                }
        }

        // 2) Listen to incoming partner events (Ring, Nudge, Link) across all active connections
        serviceScope.launch {
            primaryConnFlow
                .flatMapLatest { list ->
                    val activeList = list.filter { it.isActive() }
                    if (activeList.isEmpty()) flowOf(emptyList())
                    else merge(*activeList.map { repository.observeEvents(it.id, uid) }.toTypedArray())
                }
                .collect { events ->
                    val currentRingId = activeRingEventId
                    if (currentRingId != null && events.none { it.id == currentRingId && !it.acknowledged }) {
                        activeRingEventId = null
                        notificationHelper.stopRingtoneAndVibrate()
                        notificationHelper.cancelRingNotification()
                        PartnerOverlayManager.dismissRingOverlay(applicationContext)
                    }

                    for (evt in events) {
                        if (evt.targetUid != uid || evt.acknowledged) continue
                        if (!HandledEventsTracker.markIfNew(evt.id)) continue
                        val senderDisplayName = activeConnectionsById[evt.connectionId]?.partnerDisplayNameFor(uid)
                            ?: evt.senderName
                        when (evt.eventType) {
                            "NUDGE" -> {
                                // Nudge NEVER posts a system notification; toast-like popup + gentle vibration only
                                notificationHelper.pulseNudgeVibration()
                                if (AppForegroundTracker.isForeground) {
                                    AppForegroundTracker.inAppNudgeEvents.tryEmit(evt)
                                } else if (Settings.canDrawOverlays(applicationContext)) {
                                    PartnerOverlayManager.showNudgeOverlay(
                                        context = applicationContext,
                                        senderName = senderDisplayName,
                                        message = evt.payloadText
                                    )
                                } else {
                                    AppForegroundTracker.inAppNudgeEvents.tryEmit(evt)
                                }
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                            }
                            "RING_START" -> {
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
                                    if (activeRingEventId == evt.id) {
                                        activeRingEventId = null
                                        notificationHelper.stopRingtoneAndVibrate()
                                        notificationHelper.cancelRingNotification()
                                        PartnerOverlayManager.dismissRingOverlay(applicationContext)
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
                                // Max 2 minutes auto-stop
                                serviceScope.launch {
                                    delay(120_000L)
                                    if (activeRingEventId == evt.id) {
                                        stopCallback("Ring stopped automatically (2 min limit)")
                                    }
                                }
                            }
                            "RING_STOP" -> {
                                activeRingEventId = null
                                notificationHelper.stopRingtoneAndVibrate()
                                notificationHelper.cancelRingNotification()
                                PartnerOverlayManager.dismissRingOverlay(applicationContext)
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                            }
                            "OPEN_LINK" -> {
                                // No notification and no popup: open link directly in foreground or over other apps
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
                        }
                    }
                }
        }

        // 3) Listen to incoming partner messages across all active connections: mark Delivered + standard notification
        serviceScope.launch {
            primaryConnFlow
                .flatMapLatest { list ->
                    val activeList = list.filter { it.isActive() }
                    val activeIds = activeList.map { it.id }.toSet()
                    initializedConnIds.retainAll(activeIds)
                    if (activeList.isEmpty()) {
                        flowOf(Pair<PartnerConnection?, List<PartnerMessage>>(null, emptyList()))
                    } else {
                        merge(*activeList.map { conn ->
                            repository.observeMessages(conn.id, uid).map { msgs -> Pair<PartnerConnection?, List<PartnerMessage>>(conn, msgs) }
                        }.toTypedArray())
                    }
                }
                .collect { (conn, messages) ->
                    if (conn == null) return@collect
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
                }
        }

        // 4) Listen to incoming partner file fetch requests across active connections
        serviceScope.launch {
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
    }

    private fun ensureLiveNotificationTicker() {
        val partner = latestPartnerProfile
        val hideUsage = latestIsCodeSharerMode && !AppForegroundTracker.isAdminUnlocked
        if (hideUsage || partner == null) {
            notificationElapsedTickerJob?.cancel()
            notificationElapsedTickerJob = null
            return
        }
        if (notificationElapsedTickerJob?.isActive == true) return
        notificationElapsedTickerJob = serviceScope.launch {
            while (isActive) {
                delay(5_000L)
                val p = latestPartnerProfile
                val hide = latestIsCodeSharerMode && !AppForegroundTracker.isAdminUnlocked
                if (hide || p == null) break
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
        val networkDisconnected = partner?.isNetworkDisconnected(now) ?: false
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
                hidePartnerUsage = hideUsage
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
                hidePartnerUsage = false
            )
        }
        try {
            startForeground(PartnerNotificationHelper.FOREGROUND_SYNC_NOTIFICATION_ID, notif)
        } catch (_: Exception) {
            refreshPartnerNotificationDisplay(force = true)
        }
    }

    private fun refreshPartnerNotificationDisplay(force: Boolean = false) {
        val partner = latestPartnerProfile
        val name = latestPartnerName
        val hideUsage = latestIsCodeSharerMode && !AppForegroundTracker.isAdminUnlocked
        val now = System.currentTimeMillis()
        val networkDisconnected = partner?.isNetworkDisconnected(now) ?: false
        val signature = if (name == null || partner == null || hideUsage) {
            "IDLE|$hideUsage|${name.orEmpty()}"
        } else {
            val minuteBucket = if (!partner.screenOn || networkDisconnected) {
                val ref = if (!partner.screenOn && partner.lastScreenOnMillis > 0L) {
                    partner.lastScreenOnMillis
                } else {
                    partner.lastActiveMillis
                }
                if (ref > 0L) (now - ref) / 60_000L else -1L
            } else {
                0L
            }
            "LIVE|$name|${partner.screenOn}|${partner.foregroundAppName}|${partner.batteryPercent}|${partner.batteryCharging}|$networkDisconnected|$minuteBucket"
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
                hidePartnerUsage = hideUsage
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
                hidePartnerUsage = false
            )
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (!explicitStopRequested && Firebase.auth.currentUser != null) {
            SyncWatchdogJobService.schedule(applicationContext)
            scheduleKeepAliveWatchdog(delayMs = 1500L)
        }
    }

    private fun scheduleKeepAliveWatchdog(delayMs: Long = 60_000L) {
        if (explicitStopRequested || Firebase.auth.currentUser == null) return
        try {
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
            am.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + delayMs,
                pi
            )
        } catch (_: Exception) {
        }
    }

    private fun acquireTimedPresenceWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val wl = presenceWakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "CopuleConnect:PresenceWakeLock"
            ).apply {
                setReferenceCounted(false)
                presenceWakeLock = this
            }
            wl.acquire(15 * 60 * 1000L)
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
        if (activeInstance === this) {
            activeInstance = null
        }
        releasePresenceWakeLock()
        unregisterTelemetryObservers()
        screenReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        networkCallback?.let { cb ->
            try {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            } catch (_: Exception) {
            }
        }
        serviceScope.cancel()
        if (!explicitStopRequested && Firebase.auth.currentUser != null) {
            SyncWatchdogJobService.schedule(applicationContext)
            scheduleKeepAliveWatchdog(delayMs = 1500L)
        }
        super.onDestroy()
    }
}
