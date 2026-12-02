package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CopuleConnectRepository
import com.example.data.DailyTaskReward
import com.example.data.FirestoreQuotaGuard
import com.example.data.LivePartnerStateHub
import com.example.data.LocalChatStore
import com.example.data.LocalRewardsStore
import com.example.data.PartnerConnection
import com.example.data.PartnerEvent
import com.example.data.PartnerMessage
import com.example.data.PendingUsageBuffer
import com.example.data.RelayJsonCodec
import com.example.data.SharedFileEntry
import com.example.data.TelemetryBundle
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.device.AppForegroundTracker
import com.example.device.DeviceTelemetryCollector
import com.example.device.HandledEventsTracker
import com.example.device.HeartbeatSnapshot
import com.example.device.KeyAuthClient
import com.example.device.PartnerNotificationHelper
import com.example.device.PartnerOverlayManager
import com.example.device.PartnerSyncService
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap

sealed interface FileViewerState {
    data object Idle : FileViewerState
    data class Loading(val fileName: String, val statusText: String) : FileViewerState
    data class Ready(val fileName: String, val mimeType: String, val localFile: File) : FileViewerState
    data class Error(val fileName: String, val message: String) : FileViewerState
}

@OptIn(ExperimentalCoroutinesApi::class)
class CopuleConnectViewModel(
    private val repository: CopuleConnectRepository,
    private val currentUser: FirebaseUser,
    private val appContext: Context
) : ViewModel() {

    private val collector = DeviceTelemetryCollector(appContext)
    private val notificationHelper = PartnerNotificationHelper(appContext)
    private val rewardsStore = LocalRewardsStore.get(appContext, currentUser.uid)
    private val chatStore = LocalChatStore.get(appContext, currentUser.uid)

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events = _events.asSharedFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _selectedConnectionId = MutableStateFlow<String?>(null)

    private val _localHeartbeat = MutableStateFlow(collector.collectFastPermissionsHeartbeat())
    val localHeartbeat: StateFlow<HeartbeatSnapshot> = _localHeartbeat.asStateFlow()

    private val _localSharedFiles = MutableStateFlow<List<SharedFileEntry>>(emptyList())
    val localSharedFiles: StateFlow<List<SharedFileEntry>> = _localSharedFiles.asStateFlow()

    private val _adminUnlocked = MutableStateFlow(false)
    val adminUnlocked: StateFlow<Boolean> = _adminUnlocked.asStateFlow()

    private val _adminKeyAuthUsername = MutableStateFlow<String?>(null)
    val adminKeyAuthUsername: StateFlow<String?> = _adminKeyAuthUsername.asStateFlow()

    private val _ringCooldownSeconds = MutableStateFlow(0)
    val ringCooldownSeconds: StateFlow<Int> = _ringCooldownSeconds.asStateFlow()

    private val _isOutgoingRinging = MutableStateFlow(false)
    val isOutgoingRinging: StateFlow<Boolean> = _isOutgoingRinging.asStateFlow()

    private val _ringStatusMessage = MutableStateFlow<String?>(null)
    val ringStatusMessage: StateFlow<String?> = _ringStatusMessage.asStateFlow()

    private val _incomingRingEvent = MutableStateFlow<PartnerEvent?>(null)
    val incomingRingEvent: StateFlow<PartnerEvent?> = _incomingRingEvent.asStateFlow()

    private val _activeNudgePopup = MutableStateFlow<PartnerEvent?>(null)
    val activeNudgePopup: StateFlow<PartnerEvent?> = _activeNudgePopup.asStateFlow()

    private val _fileViewerState = MutableStateFlow<FileViewerState>(FileViewerState.Idle)
    val fileViewerState: StateFlow<FileViewerState> = _fileViewerState.asStateFlow()

    private val _profileSyncError = MutableStateFlow<String?>(null)
    val profileSyncError: StateFlow<String?> = _profileSyncError.asStateFlow()

    private val _claimingRewardKey = MutableStateFlow<String?>(null)
    val claimingRewardKey: StateFlow<String?> = _claimingRewardKey.asStateFlow()

    private val _lastEnsureLocalSyncMs = MutableStateFlow(System.currentTimeMillis())

    // Kept empty for screen-signature compatibility; live counters are persisted in LocalRewardsStore.
    val pendingUsageBuffer: StateFlow<PendingUsageBuffer> =
        MutableStateFlow(PendingUsageBuffer()).asStateFlow()

    private val handledEventIds = HashSet<String>()
    private val lastTelemetryRequestAt = ConcurrentHashMap<String, Long>()
    private var profileEnsureJob: Job? = null
    private var outgoingRingTimeoutJob: Job? = null
    private var incomingRingTimeoutJob: Job? = null
    private var nudgeDismissJob: Job? = null
    private var cooldownJob: Job? = null

    private fun resolveSignInMethod(): String {
        val providers = currentUser.providerData.map { it.providerId }
        return when {
            "password" in providers -> "password"
            "google.com" in providers -> "google.com"
            else -> providers.firstOrNull { it != "firebase" } ?: "google.com"
        }
    }

    val userProfileState: StateFlow<UiState<UserProfile?>> = combine(
        repository.observeUserProfile(currentUser.uid),
        rewardsStore.state,
        _localHeartbeat,
        _lastEnsureLocalSyncMs
    ) { baseProfile, rewards, hb, lastSyncMs ->
        if (baseProfile == null) {
            null
        } else {
            baseProfile.copy(
                email = baseProfile.email?.takeIf { it.isNotBlank() } ?: currentUser.email,
                signInMethod = resolveSignInMethod(),
                lovePoints = rewards.lovePoints,
                lovePointsExpiresAtMillis = rewards.lovePointsExpiresAtMillis,
                starterClaimed = rewards.starterClaimed,
                welcomeBonusClaimed = rewards.welcomeBonusClaimed,
                newConnectionMilestoneClaimed = rewards.newConnectionMilestoneClaimed,
                connectPartnerMilestoneClaimed = rewards.connectPartnerMilestoneClaimed,
                dailyResetDay = rewards.dailyResetDay,
                dailyFileManagerSeconds = rewards.dailyFileManagerSeconds,
                dailyFileManagerClaimed = rewards.dailyFileManagerClaimed,
                dailyRingSessionsCount = rewards.dailyRingSessionsCount,
                dailyRingSessionsClaimed = rewards.dailyRingSessionsClaimed,
                dailyAdminLoginsCount = rewards.dailyAdminLoginsCount,
                dailyAdminLoginsClaimed = rewards.dailyAdminLoginsClaimed,
                dailyAppUseSeconds = rewards.dailyAppUseSeconds,
                dailyAppUseClaimed = rewards.dailyAppUseClaimed,
                dailyMessageSeconds = rewards.dailyMessageSeconds,
                dailyMessageClaimed = rewards.dailyMessageClaimed,
                deviceName = hb.deviceName,
                deviceModel = hb.deviceModel,
                androidVersion = hb.androidVersion,
                batteryPercent = hb.batteryPercent,
                batteryCharging = hb.batteryCharging,
                screenOn = hb.screenOn,
                networkStatus = hb.networkStatus,
                onlineStatus = "ONLINE",
                foregroundAppName = hb.foregroundAppName,
                permissionsGrantedMap = hb.permissionsGrantedMap,
                lastActiveMillis = System.currentTimeMillis(),
                lastSyncMillis = lastSyncMs,
                lastScreenOnMillis = hb.lastScreenOnMillis
            )
        }
    }
        .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
        .catch { emit(UiState.Error(it.localizedMessage ?: "Failed to load profile")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UiState.Loading)

    val connectionsState: StateFlow<UiState<List<PartnerConnection>>> = repository.observeConnections(currentUser.uid)
        .map<List<PartnerConnection>, UiState<List<PartnerConnection>>> { UiState.Success(it) }
        .catch { emit(UiState.Error(it.localizedMessage ?: "Failed to load connections")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UiState.Loading)

    /**
     * Hidden automatic role mode:
     * - Anyone who entered another user's code (initiatorUid == myUid) is in Code Connector Mode.
     * - Anyone whose code was entered by someone else (ownerUid == myUid && initiatorUid != myUid)
     *   and is NOT Admin-logged-in is in Code Sharer Mode.
     */
    val isCodeSharerMode: StateFlow<Boolean> = combine(connectionsState, _adminUnlocked) { state, unlocked ->
        if (unlocked) {
            false
        } else {
            val active = (state as? UiState.Success)?.data.orEmpty().filter { it.isActive() }
            val isConnector = active.any { it.initiatorUid == currentUser.uid }
            val isSharer = active.any { it.ownerUid == currentUser.uid && it.initiatorUid != currentUser.uid }
            !isConnector && isSharer
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isSharingToPartner: StateFlow<Boolean> = connectionsState
        .map { state ->
            val active = (state as? UiState.Success)?.data.orEmpty().filter { it.isActive() }
            active.any { it.ownerUid == currentUser.uid && it.initiatorUid != currentUser.uid }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val activeConnection: StateFlow<PartnerConnection?> = combine(connectionsState, _selectedConnectionId) { state, selectedId ->
        val all = (state as? UiState.Success)?.data.orEmpty()
        val active = all.filter { it.isActive() }
        active.firstOrNull { it.id == selectedId } ?: active.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val partnerProfile: StateFlow<UserProfile?> = combine(
        activeConnection,
        LivePartnerStateHub.partnerProfiles
    ) { conn, map ->
        val partnerUid = conn?.partnerUidFor(currentUser.uid)
        if (partnerUid.isNullOrBlank()) null else map[partnerUid]
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val partnerTelemetry: StateFlow<TelemetryBundle> = combine(
        activeConnection,
        LivePartnerStateHub.partnerTelemetries
    ) { conn, map ->
        val partnerUid = conn?.partnerUidFor(currentUser.uid)
        if (partnerUid.isNullOrBlank()) TelemetryBundle() else map[partnerUid] ?: TelemetryBundle()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TelemetryBundle())

    val messagesState: StateFlow<UiState<List<PartnerMessage>>> = activeConnection
        .flatMapLatest { conn ->
            if (conn == null) {
                flowOf(UiState.Success(emptyList()))
            } else {
                val localFlow = chatStore.messagesByConn.map { it[conn.id] ?: chatStore.loadMessages(conn.id) }
                val remoteFlow = repository.observeMessages(conn.id, currentUser.uid)
                    .map { msgs ->
                        if (msgs.isNotEmpty()) {
                            chatStore.upsertMessages(conn.id, msgs)
                        }
                        msgs
                    }
                    .catch { emit(emptyList()) }
                combine(localFlow, remoteFlow) { local, remote ->
                    val merged = LinkedHashMap<String, PartnerMessage>()
                    local.forEach { if (it.id.isNotBlank()) merged[it.id] = it }
                    remote.forEach { msg ->
                        if (msg.id.isNotBlank()) {
                            val prev = merged[msg.id]
                            merged[msg.id] = if (prev != null) {
                                msg.copy(
                                    deliveredAtMillis = maxOf(prev.deliveredAtMillis, msg.deliveredAtMillis),
                                    readAtMillis = maxOf(prev.readAtMillis, msg.readAtMillis),
                                    createdAt = msg.createdAt ?: prev.createdAt,
                                    updatedAt = msg.updatedAt ?: prev.updatedAt
                                )
                            } else {
                                msg
                            }
                        }
                    }
                    UiState.Success(
                        merged.values.sortedBy { it.createdAt?.toDate()?.time ?: Long.MAX_VALUE }
                    ) as UiState<List<PartnerMessage>>
                }.catch { emit(UiState.Error(it.localizedMessage ?: "Failed to load messages")) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UiState.Success(emptyList()))

    val partnerEvents: StateFlow<List<PartnerEvent>> = activeConnection
        .flatMapLatest { conn ->
            if (conn == null) {
                flowOf(emptyList())
            } else {
                val localFlow = chatStore.eventsByConn.map { it[conn.id] ?: chatStore.loadEvents(conn.id) }
                val remoteFlow = repository.observeEvents(conn.id, currentUser.uid)
                    .map { evts ->
                        if (evts.isNotEmpty()) {
                            chatStore.upsertEvents(conn.id, evts)
                        }
                        evts
                    }
                    .catch { emit(emptyList()) }
                combine(localFlow, remoteFlow) { local, remote ->
                    val merged = LinkedHashMap<String, PartnerEvent>()
                    remote.forEach { if (it.id.isNotBlank()) merged[it.id] = it }
                    local.forEach { if (it.id.isNotBlank() && !merged.containsKey(it.id)) merged[it.id] = it }
                    merged.values.sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        notificationHelper.ensureChannels()
        PartnerSyncService.start(appContext)
        profileEnsureJob = viewModelScope.launch {
            rewardsStore.ensureDailyFresh()
            ensureProfileWithRetry()
            val conns = withTimeoutOrNull(4000L) {
                connectionsState.firstOrNull { it is UiState.Success }
            } as? UiState.Success
            val activeViewer = conns?.data.orEmpty().firstOrNull { it.isActive() && it.initiatorUid == currentUser.uid }
            if (activeViewer != null) {
                requestPartnerTelemetry("presence", force = true)
                requestPartnerTelemetry("usage", force = false)
            }
        }

        viewModelScope.launch {
            AppForegroundTracker.inAppNudgeEvents.collect { evt ->
                showInAppNudgePopup(evt)
            }
        }

        // React to incoming real-time events targeted at the current user
        viewModelScope.launch {
            partnerEvents.collect { eventsList ->
                val activeRing = _incomingRingEvent.value
                if (activeRing != null && eventsList.none { it.id == activeRing.id && !it.acknowledged }) {
                    incomingRingTimeoutJob?.cancel()
                    notificationHelper.stopRingtoneAndVibrate()
                    notificationHelper.cancelRingNotification()
                    PartnerOverlayManager.dismissRingOverlay(appContext)
                    _incomingRingEvent.value = null
                }

                val newestForMe = eventsList
                    .filter { it.targetUid == currentUser.uid && !it.acknowledged && !handledEventIds.contains(it.id) }
                for (evt in newestForMe) {
                    handledEventIds.add(evt.id)
                    val isFreshNotification = HandledEventsTracker.markIfNew(evt.id)
                    when (evt.eventType) {
                        "NUDGE" -> {
                            if (isFreshNotification) {
                                notificationHelper.pulseNudgeVibration()
                                showInAppNudgePopup(evt)
                            }
                            chatStore.markEventAcknowledged(evt.connectionId, evt.id)
                            repository.acknowledgeEvent(evt.connectionId, evt.id)
                        }
                        "RING_START" -> {
                            _incomingRingEvent.value = evt
                            if (isFreshNotification) {
                                val senderDisplayName = ((connectionsState.value as? UiState.Success)?.data
                                    ?.firstOrNull { it.id == evt.connectionId }
                                    ?.partnerDisplayNameFor(currentUser.uid))
                                    ?: evt.senderName
                                notificationHelper.startRingtoneAndVibrate(respectDeviceMode = evt.respectDeviceMode)
                                notificationHelper.showRingNotification(
                                    connectionId = evt.connectionId,
                                    eventId = evt.id,
                                    senderUid = evt.senderId,
                                    senderName = senderDisplayName,
                                    respectDeviceMode = evt.respectDeviceMode
                                )
                            }
                            incomingRingTimeoutJob?.cancel()
                            incomingRingTimeoutJob = launch {
                                delay(120_000L)
                                if (_incomingRingEvent.value?.id == evt.id) {
                                    stopIncomingRing(autoStopped = true)
                                }
                            }
                        }
                        "RING_STOP" -> {
                            outgoingRingTimeoutJob?.cancel()
                            incomingRingTimeoutJob?.cancel()
                            if (_isOutgoingRinging.value) {
                                _isOutgoingRinging.value = false
                                val partnerDisplayName = ((connectionsState.value as? UiState.Success)?.data
                                    ?.firstOrNull { it.id == evt.connectionId }
                                    ?.partnerDisplayNameFor(currentUser.uid))
                                    ?: evt.senderName
                                _ringStatusMessage.value = if (evt.payloadText.contains("2 min", ignoreCase = true)) {
                                    evt.payloadText
                                } else {
                                    "Stopped by $partnerDisplayName"
                                }
                                startCooldownTimer()
                            }
                            notificationHelper.stopRingtoneAndVibrate()
                            notificationHelper.cancelRingNotification()
                            PartnerOverlayManager.dismissRingOverlay(appContext)
                            _incomingRingEvent.value = null
                            chatStore.markEventAcknowledged(evt.connectionId, evt.id)
                            repository.acknowledgeEvent(evt.connectionId, evt.id)
                        }
                        "OPEN_LINK" -> {
                            if (isFreshNotification) {
                                val targetUrl = evt.url ?: evt.payloadText
                                notificationHelper.openSafeUrl(targetUrl)
                            }
                            chatStore.markEventAcknowledged(evt.connectionId, evt.id)
                            repository.acknowledgeEvent(evt.connectionId, evt.id)
                        }
                        "DISCONNECT_REQUEST" -> {
                            if (isFreshNotification) {
                                val senderDisplay = ((connectionsState.value as? UiState.Success)?.data
                                    ?.firstOrNull { it.id == evt.connectionId }
                                    ?.partnerDisplayNameFor(currentUser.uid))
                                    ?: evt.senderName
                                _events.tryEmit("Disconnect request received from $senderDisplay. Open Connected Partners to Approve or Reject.")
                            }
                            chatStore.markEventAcknowledged(evt.connectionId, evt.id)
                            repository.acknowledgeEvent(evt.connectionId, evt.id)
                        }
                        "DISCONNECT_RESPONSE" -> {
                            if (isFreshNotification) {
                                _events.tryEmit(evt.payloadText)
                            }
                            chatStore.markEventAcknowledged(evt.connectionId, evt.id)
                            repository.acknowledgeEvent(evt.connectionId, evt.id)
                        }
                    }
                }
            }
        }
    }

    private suspend fun ensureProfileWithRetry(maxAttempts: Int = 3): UserProfile? {
        val hb = withContext(Dispatchers.IO) {
            collector.collectFastPermissionsHeartbeat(_localSharedFiles.value.size)
        }
        _localHeartbeat.value = hb
        var lastError: Throwable? = null
        repeat(maxAttempts) { attempt ->
            val res = repository.ensureUserProfile(currentUser, hb, rewardsStore)
            if (res.isSuccess) {
                _lastEnsureLocalSyncMs.value = System.currentTimeMillis()
                _profileSyncError.value = null
                return res.getOrNull()
            }
            lastError = res.exceptionOrNull()
            if (attempt < maxAttempts - 1) {
                delay(650L * (attempt + 1))
            }
        }
        _profileSyncError.value = lastError?.localizedMessage ?: "Failed to load or initialize account profile."
        return null
    }

    fun retryProfileSetup() {
        profileEnsureJob?.cancel()
        profileEnsureJob = viewModelScope.launch {
            _isBusy.value = true
            val prof = ensureProfileWithRetry(maxAttempts = 2)
            _isBusy.value = false
            if (prof != null) {
                _events.tryEmit("Account info synced.")
            } else {
                _events.tryEmit(_profileSyncError.value ?: "Unable to sync account info. Please try again.")
            }
        }
    }

    fun selectConnection(connectionId: String) {
        _selectedConnectionId.value = connectionId
        AppForegroundTracker.selectedConnectionId = connectionId
        PartnerSyncService.restoreLiveNotification(appContext)
        requestPartnerTelemetry("presence", force = true)
    }

    fun refreshPermissionsAndHeartbeat(syncToCloud: Boolean = false) {
        viewModelScope.launch {
            val hb = withContext(Dispatchers.IO) { collector.collectFastPermissionsHeartbeat(_localSharedFiles.value.size) }
            _localHeartbeat.value = hb
            if (syncToCloud || isSharingToPartner.value) {
                syncAllAuthorizedTelemetry(silent = true)
            }
        }
    }

    fun requestPartnerTelemetry(category: String, force: Boolean = false) {
        val conn = activeConnection.value ?: return
        if (!conn.isActive()) return
        if (isCodeSharerMode.value && !adminUnlocked.value && category != "presence") return
        val key = "${conn.id}:$category"
        val now = System.currentTimeMillis()
        val last = lastTelemetryRequestAt[key] ?: 0L
        if (!force && (now - last) < 4_000L) return
        lastTelemetryRequestAt[key] = now
        viewModelScope.launch {
            repository.sendTelemetryRequestRelay(conn, category)
        }
    }

    fun syncAllAuthorizedTelemetry(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) _isBusy.value = true
            profileEnsureJob?.join()
            val hb = withContext(Dispatchers.IO) {
                collector.collectHeartbeat(_localSharedFiles.value.size)
            }
            _localHeartbeat.value = hb

            val conn = activeConnection.value
            val isViewer = conn != null && (conn.initiatorUid == currentUser.uid || _adminUnlocked.value)
            if (conn != null && conn.isActive()) {
                if (isViewer) {
                    repository.sendTelemetryRequestRelay(conn, "all")
                }
                if (conn.ownerUid == currentUser.uid && conn.initiatorUid != currentUser.uid) {
                    val presence = withContext(Dispatchers.IO) { collector.collectLivePresence() }
                    repository.sendPresenceRelay(
                        connection = conn,
                        presence = presence,
                        deviceName = hb.deviceName,
                        deviceModel = hb.deviceModel,
                        androidVersion = hb.androidVersion,
                        totalScreenTimeMinutes = hb.totalScreenTimeMinutes,
                        usedAppsCount = hb.usedAppsCount,
                        permissionsMap = hb.permissionsGrantedMap,
                        rewards = rewardsStore.state.value
                    )
                }
            }
            if (!silent) {
                _isBusy.value = false
                _events.tryEmit("Requested live partner & device telemetry refresh.")
            }
        }
    }

    fun markVisibleMessagesRead() {
        val conn = activeConnection.value ?: return
        val messages = (messagesState.value as? UiState.Success)?.data.orEmpty()
        val unread = messages.filter { it.senderId != currentUser.uid && (it.readAtMillis == 0L || it.deliveredAtMillis == 0L) }
        if (unread.isEmpty()) return
        val now = System.currentTimeMillis()
        unread.forEach { chatStore.markMessageReadLocally(conn.id, it.id, now) }
        viewModelScope.launch {
            repository.markMessagesRead(conn.id, unread, now)
        }
    }

    fun openPartnerFile(file: SharedFileEntry) {
        val conn = activeConnection.value ?: return
        viewModelScope.launch {
            val cached = withContext(Dispatchers.IO) {
                collector.findCachedPartnerFile(file.id, file.name)
            }
            if (cached != null) {
                _fileViewerState.value = FileViewerState.Ready(file.name, file.mimeType, cached)
                return@launch
            }

            if (file.sizeBytes > 5_200_000L) {
                _fileViewerState.value = FileViewerState.Error(
                    file.name,
                    "This file is larger than 5.2 MB, which exceeds direct cloud transfer size."
                )
                return@launch
            }

            _fileViewerState.value = FileViewerState.Loading(file.name, "Requesting file from partner device...")
            val reqResult = repository.requestPartnerFileTransfer(conn, file)
            val transferId = reqResult.getOrElse { err ->
                _fileViewerState.value = FileViewerState.Error(
                    file.name,
                    err.localizedMessage ?: "Failed to request file."
                )
                return@launch
            }

            val completed = withTimeoutOrNull(35_000L) {
                repository.observeFileTransfer(conn.id, transferId).firstOrNull { req ->
                    if (req != null && req.status == "UPLOADING") {
                        _fileViewerState.value = FileViewerState.Loading(file.name, "Downloading from partner device...")
                    }
                    req != null && (req.status == "READY" || req.status == "ERROR")
                }
            }

            if (completed == null) {
                _fileViewerState.value = FileViewerState.Error(
                    file.name,
                    "Partner device did not respond in time. Ensure CopuleConnect is active on partner's phone with Storage permission granted."
                )
                launch { repository.cleanupFileTransfer(conn.id, transferId, 0) }
                return@launch
            }

            if (completed.status == "ERROR") {
                _fileViewerState.value = FileViewerState.Error(
                    file.name,
                    completed.errorMessage ?: "Partner device could not read this file."
                )
                launch { repository.cleanupFileTransfer(conn.id, transferId, completed.chunkCount) }
                return@launch
            }

            _fileViewerState.value = FileViewerState.Loading(file.name, "Assembling file in File Manager...")
            val chunksRes = repository.downloadFileTransferChunks(conn.id, transferId, completed.chunkCount)
            chunksRes.onSuccess { chunks ->
                val localFile = withContext(Dispatchers.IO) {
                    collector.writePartnerCacheFile(file.id, file.name, chunks)
                }
                _fileViewerState.value = FileViewerState.Ready(file.name, completed.mimeType, localFile)
                launch { repository.cleanupFileTransfer(conn.id, transferId, completed.chunkCount) }
            }.onFailure { err ->
                _fileViewerState.value = FileViewerState.Error(
                    file.name,
                    err.localizedMessage ?: "Failed to download file chunks."
                )
                launch { repository.cleanupFileTransfer(conn.id, transferId, completed.chunkCount) }
            }
        }
    }

    fun dismissFileViewer() {
        _fileViewerState.value = FileViewerState.Idle
    }

    fun openFileWithSystem(file: File, mimeType: String) {
        if (!notificationHelper.openCachedFileWithSystem(file, mimeType)) {
            _events.tryEmit("No external viewer app found for ${file.name}.")
        }
    }

    fun openSafeUrl(rawUrl: String): Boolean {
        val ok = notificationHelper.openSafeUrl(rawUrl)
        if (!ok) {
            _events.tryEmit("Invalid or unsupported link.")
        }
        return ok
    }

    fun connectByCode(code: String, nickname: String, onSuccess: () -> Unit) {
        val activeSharingCount = ((connectionsState.value as? UiState.Success)?.data.orEmpty())
            .count { it.initiatorUid == currentUser.uid && it.isActive() }
        viewModelScope.launch {
            _isBusy.value = true
            profileEnsureJob?.join()
            val profile = (userProfileState.value as? UiState.Success)?.data
                ?: ensureProfileWithRetry(maxAttempts = 2)
            if (profile == null) {
                _isBusy.value = false
                _events.tryEmit(_profileSyncError.value ?: "Account profile is still syncing. Please retry.")
                return@launch
            }
            val res = repository.connectByCode(
                rawCode = code,
                nicknameInput = nickname,
                myProfile = profile,
                currentActiveSharingCount = activeSharingCount,
                isAdmin = _adminUnlocked.value
            )
            _isBusy.value = false
            res.onSuccess { connId ->
                _selectedConnectionId.value = connId
                AppForegroundTracker.selectedConnectionId = connId
                PartnerSyncService.restoreLiveNotification(appContext)
                requestPartnerTelemetry("presence", force = true)
                _events.tryEmit("Connected with partner successfully!")
                onSuccess()
            }.onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "Connection failed.")
            }
        }
    }

    fun disconnectPartner(connection: PartnerConnection) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.setConnectionStatus(connection, active = false)
                .onSuccess {
                    LivePartnerStateHub.clearPartner(connection.partnerUidFor(currentUser.uid))
                    PartnerSyncService.refreshStatus(appContext)
                    _events.tryEmit("Partner disconnected.")
                }
                .onFailure { _events.tryEmit(it.localizedMessage ?: "Failed to disconnect.") }
            _isBusy.value = false
        }
    }

    fun reconnectPartner(connection: PartnerConnection) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.setConnectionStatus(connection, active = true)
                .onSuccess {
                    _selectedConnectionId.value = connection.id
                    AppForegroundTracker.selectedConnectionId = connection.id
                    PartnerSyncService.restoreLiveNotification(appContext)
                    requestPartnerTelemetry("presence", force = true)
                    _events.tryEmit("Connection reactivated.")
                }
                .onFailure { _events.tryEmit(it.localizedMessage ?: "Failed to reconnect.") }
            _isBusy.value = false
        }
    }

    fun updatePartnerNickname(connection: PartnerConnection, nickname: String) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.updatePartnerNickname(connection, nickname)
                .onSuccess {
                    PartnerSyncService.refreshStatus(appContext)
                    _events.tryEmit("Partner nickname updated.")
                }
                .onFailure {
                    _events.tryEmit(it.localizedMessage ?: "Failed to update nickname.")
                }
            _isBusy.value = false
        }
    }

    fun requestDisconnect(connection: PartnerConnection) {
        val myName = (userProfileState.value as? UiState.Success)?.data?.displayName
            ?.ifBlank { currentUser.displayName ?: "Partner" }
            ?: (currentUser.displayName?.ifBlank { "Partner" } ?: "Partner")
        viewModelScope.launch {
            _isBusy.value = true
            repository.requestDisconnect(connection, myName)
                .onSuccess {
                    _events.tryEmit("Disconnect request sent. Waiting for partner approval.")
                }
                .onFailure {
                    _events.tryEmit(it.localizedMessage ?: "Failed to send disconnect request.")
                }
            _isBusy.value = false
        }
    }

    fun respondDisconnectRequest(connection: PartnerConnection, approve: Boolean) {
        val myName = (userProfileState.value as? UiState.Success)?.data?.displayName
            ?.ifBlank { currentUser.displayName ?: "Partner" }
            ?: (currentUser.displayName?.ifBlank { "Partner" } ?: "Partner")
        viewModelScope.launch {
            _isBusy.value = true
            repository.respondDisconnectRequest(connection, myName, approve)
                .onSuccess {
                    if (approve) {
                        LivePartnerStateHub.clearPartner(connection.partnerUidFor(currentUser.uid))
                    }
                    PartnerSyncService.refreshStatus(appContext)
                    _events.tryEmit(
                        if (approve) "Disconnect request approved. Partner disconnected."
                        else "Disconnect request rejected."
                    )
                }
                .onFailure {
                    _events.tryEmit(it.localizedMessage ?: "Failed to respond to disconnect request.")
                }
            _isBusy.value = false
        }
    }

    fun sendMessage(text: String) {
        val conn = activeConnection.value ?: return
        val profile = (userProfileState.value as? UiState.Success)?.data ?: return
        val myName = profile.displayName.ifBlank { currentUser.displayName ?: "Partner" }
        viewModelScope.launch {
            repository.sendMessage(conn, myName, text)
                .onSuccess { sentMsg ->
                    chatStore.upsertMessages(conn.id, listOf(sentMsg))
                }
                .onFailure { _events.tryEmit(it.localizedMessage ?: "Failed to send message.") }
        }
    }

    fun sendNudge(text: String) {
        val conn = activeConnection.value ?: return
        val profile = (userProfileState.value as? UiState.Success)?.data ?: return
        val myName = profile.displayName.ifBlank { currentUser.displayName ?: "Partner" }
        val targetUid = conn.partnerUidFor(currentUser.uid)
        val cleanText = text.trim().ifBlank { "Sending you a warm CopuleConnect nudge!" }
        viewModelScope.launch {
            _isBusy.value = true
            repository.sendEvent(conn, myName, targetUid, "NUDGE", cleanText)
                .onSuccess { _events.tryEmit("Nudge popup sent to ${conn.partnerDisplayNameFor(currentUser.uid)}!") }
                .onFailure { _events.tryEmit(it.localizedMessage ?: "Failed to send nudge.") }
            _isBusy.value = false
        }
    }

    fun triggerRingPartner(respectPartnerMode: Boolean = false) {
        if (_ringCooldownSeconds.value > 0 || _isOutgoingRinging.value) return
        val conn = activeConnection.value ?: return
        val profile = (userProfileState.value as? UiState.Success)?.data ?: return
        val myName = profile.displayName.ifBlank { currentUser.displayName ?: "Partner" }
        val targetUid = conn.partnerUidFor(currentUser.uid)
        val partnerDisplay = conn.partnerDisplayNameFor(currentUser.uid)
        viewModelScope.launch {
            _isOutgoingRinging.value = true
            _ringStatusMessage.value = if (respectPartnerMode) {
                "Ringing $partnerDisplay (respecting sound/DND mode)..."
            } else {
                "Ringing $partnerDisplay at full volume (max 2m)..."
            }
            repository.sendEvent(
                connection = conn,
                senderName = myName,
                targetUid = targetUid,
                eventType = "RING_START",
                payloadText = "$myName is ringing your phone!",
                respectDeviceMode = respectPartnerMode
            )
                .onSuccess {
                    _events.tryEmit("Ringing $partnerDisplay (max 2m)...")
                    rewardsStore.incrementCounters(ringDelta = 1)
                    outgoingRingTimeoutJob?.cancel()
                    outgoingRingTimeoutJob = launch {
                        delay(120_000L)
                        if (_isOutgoingRinging.value) {
                            stopOutgoingRing(statusMessage = "Ring stopped automatically (2 min limit)")
                        }
                    }
                }
                .onFailure {
                    _isOutgoingRinging.value = false
                    _ringStatusMessage.value = null
                    _events.tryEmit(it.localizedMessage ?: "Failed to ring partner.")
                }
        }
    }

    fun stopOutgoingRing(statusMessage: String = "Ring stopped by you") {
        outgoingRingTimeoutJob?.cancel()
        val conn = activeConnection.value ?: return
        val profile = (userProfileState.value as? UiState.Success)?.data
        val myName = profile?.displayName?.ifBlank { currentUser.displayName ?: "Partner" } ?: "Partner"
        val targetUid = conn.partnerUidFor(currentUser.uid)
        _isOutgoingRinging.value = false
        _ringStatusMessage.value = statusMessage
        viewModelScope.launch {
            repository.sendEvent(conn, myName, targetUid, "RING_STOP", statusMessage)
            startCooldownTimer()
        }
    }

    private fun startCooldownTimer() {
        cooldownJob?.cancel()
        cooldownJob = viewModelScope.launch {
            for (s in 15 downTo 1) {
                _ringCooldownSeconds.value = s
                delay(1000L)
            }
            _ringCooldownSeconds.value = 0
        }
    }

    fun stopIncomingRing(autoStopped: Boolean = false) {
        incomingRingTimeoutJob?.cancel()
        notificationHelper.stopRingtoneAndVibrate()
        notificationHelper.cancelRingNotification()
        PartnerOverlayManager.dismissRingOverlay(appContext)
        val evt = _incomingRingEvent.value
        _incomingRingEvent.value = null
        if (evt != null) {
            val profile = (userProfileState.value as? UiState.Success)?.data
            val myName = profile?.displayName?.ifBlank { currentUser.displayName ?: "Partner" } ?: "Partner"
            val reason = if (autoStopped) {
                "Ring stopped automatically (2 min limit)"
            } else {
                "Stopped by partner"
            }
            chatStore.markEventAcknowledged(evt.connectionId, evt.id)
            viewModelScope.launch {
                repository.acknowledgeEvent(evt.connectionId, evt.id)
                repository.sendEvent(
                    connection = PartnerConnection(id = evt.connectionId, memberUids = evt.memberUids),
                    senderName = myName,
                    targetUid = evt.senderId,
                    eventType = "RING_STOP",
                    payloadText = reason
                )
            }
        }
    }

    private fun showInAppNudgePopup(evt: PartnerEvent) {
        nudgeDismissJob?.cancel()
        _activeNudgePopup.value = evt
        nudgeDismissJob = viewModelScope.launch {
            delay(4500L)
            if (_activeNudgePopup.value?.id == evt.id) {
                _activeNudgePopup.value = null
            }
        }
    }

    fun dismissNudgePopup() {
        nudgeDismissJob?.cancel()
        _activeNudgePopup.value = null
    }

    fun sendLinkOpener(rawUrl: String) {
        val normalized = notificationHelper.sanitizeAndNormalizeWebUrl(rawUrl)
        if (normalized == null) {
            _events.tryEmit("Please enter a valid web domain or https:// URL.")
            return
        }
        val conn = activeConnection.value ?: return
        val profile = (userProfileState.value as? UiState.Success)?.data ?: return
        val myName = profile.displayName.ifBlank { currentUser.displayName ?: "Partner" }
        val targetUid = conn.partnerUidFor(currentUser.uid)
        viewModelScope.launch {
            _isBusy.value = true
            repository.sendEvent(conn, myName, targetUid, "OPEN_LINK", "Opening $normalized", url = normalized)
                .onSuccess {
                    _events.tryEmit("Link sent to open on ${conn.partnerDisplayNameFor(currentUser.uid)}'s device!")
                }
                .onFailure { _events.tryEmit(it.localizedMessage ?: "Failed to send link.") }
            _isBusy.value = false
        }
    }

    private suspend fun ensureProfileReadyForClaim(): UserProfile? {
        profileEnsureJob?.join()
        val existing = (userProfileState.value as? UiState.Success)?.data
        if (existing != null) return existing
        return ensureProfileWithRetry(2)
    }

    fun claimStarterPack() {
        if (_claimingRewardKey.value != null) return
        viewModelScope.launch {
            _claimingRewardKey.value = "starterClaimed"
            try {
                rewardsStore.ensureDailyFresh()
                rewardsStore.claimMilestone(
                    claimField = "starterClaimed",
                    addedPoints = 60,
                    alreadyClaimedMessage = "Starter 2-day bonus already claimed."
                ).onSuccess {
                    _events.tryEmit("Claimed +60 Love Points (2 Days Free)!")
                }.onFailure {
                    _events.tryEmit(it.localizedMessage ?: "Starter 2-day bonus already claimed.")
                }
            } finally {
                _claimingRewardKey.value = null
            }
        }
    }

    fun claimWelcomeBonus() {
        if (_claimingRewardKey.value != null) return
        viewModelScope.launch {
            _claimingRewardKey.value = "welcomeBonusClaimed"
            try {
                rewardsStore.ensureDailyFresh()
                rewardsStore.claimMilestone(
                    claimField = "welcomeBonusClaimed",
                    addedPoints = 20,
                    alreadyClaimedMessage = "Welcome Bonus already claimed."
                ).onSuccess {
                    _events.tryEmit("Claimed +20 Love Points Welcome Bonus!")
                }.onFailure {
                    _events.tryEmit(it.localizedMessage ?: "Welcome Bonus already claimed.")
                }
            } finally {
                _claimingRewardKey.value = null
            }
        }
    }

    fun claimNewConnectionMilestone() {
        if (_claimingRewardKey.value != null) return
        viewModelScope.launch {
            _claimingRewardKey.value = "newConnectionMilestoneClaimed"
            try {
                val profile = ensureProfileReadyForClaim()
                if (profile != null && profile.newConnectionMilestoneClaimed) {
                    _events.tryEmit("New Connection Milestone already claimed.")
                    return@launch
                }
                val hasAnyLocal = ((connectionsState.value as? UiState.Success)?.data.orEmpty()).isNotEmpty()
                val hasAny = hasAnyLocal || repository.hasConnectionOnServer(requireActive = false)
                if (!hasAny) {
                    _events.tryEmit("Connect with a partner first to unlock New Connection!")
                    return@launch
                }
                rewardsStore.claimMilestone(
                    claimField = "newConnectionMilestoneClaimed",
                    addedPoints = 30,
                    alreadyClaimedMessage = "New Connection Milestone already claimed."
                ).onSuccess {
                    _events.tryEmit("Claimed +30 Love Points New Connection Milestone!")
                }.onFailure {
                    _events.tryEmit(it.localizedMessage ?: "Failed to claim New Connection Milestone.")
                }
            } finally {
                _claimingRewardKey.value = null
            }
        }
    }

    fun claimConnectPartnerMilestone() {
        if (_claimingRewardKey.value != null) return
        viewModelScope.launch {
            _claimingRewardKey.value = "connectPartnerMilestoneClaimed"
            try {
                val profile = ensureProfileReadyForClaim()
                if (profile != null && profile.connectPartnerMilestoneClaimed) {
                    _events.tryEmit("Connect Partner Milestone already claimed.")
                    return@launch
                }
                val hasActiveLocal = ((connectionsState.value as? UiState.Success)?.data.orEmpty()).any { it.isActive() }
                val hasActive = hasActiveLocal || repository.hasConnectionOnServer(requireActive = true)
                if (!hasActive) {
                    _events.tryEmit("Maintain an active partner link to unlock Connect Partner!")
                    return@launch
                }
                rewardsStore.claimMilestone(
                    claimField = "connectPartnerMilestoneClaimed",
                    addedPoints = 10,
                    alreadyClaimedMessage = "Connect Partner Milestone already claimed."
                ).onSuccess {
                    _events.tryEmit("Claimed +10 Love Points Connect Partner Milestone!")
                }.onFailure {
                    _events.tryEmit(it.localizedMessage ?: "Failed to claim Connect Partner Milestone.")
                }
            } finally {
                _claimingRewardKey.value = null
            }
        }
    }

    fun claimDailyTask(task: DailyTaskReward) {
        if (_claimingRewardKey.value != null) return
        viewModelScope.launch {
            _claimingRewardKey.value = task.claimedField
            try {
                rewardsStore.ensureDailyFresh()
                rewardsStore.claimDailyTask(task)
                    .onSuccess {
                        _events.tryEmit("Claimed +${task.rewardPoints} Love Points for ${task.title}!")
                    }
                    .onFailure {
                        _events.tryEmit(it.localizedMessage ?: "Complete ${task.title} before claiming.")
                    }
            } finally {
                _claimingRewardKey.value = null
            }
        }
    }

    fun claimDailyFileManagerTask() = claimDailyTask(DailyTaskReward.FILE_MANAGER)

    fun claimDailyRingSessionsTask() = claimDailyTask(DailyTaskReward.RING_PARTNER)

    fun claimDailyAdminLoginsTask() = claimDailyTask(DailyTaskReward.ADMIN_LOGIN)

    fun claimDailyAppUseTask() = claimDailyTask(DailyTaskReward.APP_USE)

    fun claimDailyMessageTask() = claimDailyTask(DailyTaskReward.MESSAGE_USE)

    fun recordUsageDelta(appDeltaSec: Int, fileDeltaSec: Int, msgDeltaSec: Int, forceSync: Boolean = false) {
        if (appDeltaSec <= 0 && fileDeltaSec <= 0 && msgDeltaSec <= 0) return
        viewModelScope.launch {
            rewardsStore.incrementCounters(
                appDeltaSec = appDeltaSec.coerceAtLeast(0),
                fileDeltaSec = fileDeltaSec.coerceAtLeast(0),
                msgDeltaSec = msgDeltaSec.coerceAtLeast(0)
            )
        }
    }

    fun recordActiveUsageTick(inFileManager: Boolean, inMessages: Boolean) {
        recordUsageDelta(
            appDeltaSec = 15,
            fileDeltaSec = if (inFileManager) 15 else 0,
            msgDeltaSec = if (inMessages) 15 else 0
        )
    }

    fun setupOrLoginAdmin(username: String, password: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = withContext(Dispatchers.IO) {
                KeyAuthClient.login(appContext, username, password)
            }
            result.onSuccess { authRes ->
                _adminUnlocked.value = true
                AppForegroundTracker.isAdminUnlocked = true
                _adminKeyAuthUsername.value = authRes.username
                PartnerSyncService.restoreLiveNotification(appContext)
                rewardsStore.incrementCounters(adminDelta = 1)
                _events.tryEmit("KeyAuth Admin verified (${authRes.username}). All features & unlimited connections unlocked.")
                onSuccess()
            }.onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "Admin login failed.")
            }
            _isBusy.value = false
        }
    }

    fun lockAdmin() {
        _adminUnlocked.value = false
        AppForegroundTracker.isAdminUnlocked = false
        _adminKeyAuthUsername.value = null
        PartnerSyncService.refreshStatus(appContext)
    }

    fun notifyMessage(msg: String) {
        _events.tryEmit(msg)
    }
}
