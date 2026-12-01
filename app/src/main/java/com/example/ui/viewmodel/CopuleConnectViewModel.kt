package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CopuleConnectRepository
import com.example.data.PartnerConnection
import com.example.data.PartnerEvent
import com.example.data.PartnerMessage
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

    private val handledEventIds = HashSet<String>()
    private var profileEnsureJob: Job? = null
    private var outgoingRingTimeoutJob: Job? = null
    private var incomingRingTimeoutJob: Job? = null
    private var nudgeDismissJob: Job? = null
    private var cooldownJob: Job? = null

    val userProfileState: StateFlow<UiState<UserProfile?>> = repository.observeUserProfile(currentUser.uid)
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

    val partnerProfile: StateFlow<UserProfile?> = activeConnection
        .flatMapLatest { conn ->
            val partnerUid = conn?.partnerUidFor(currentUser.uid)
            if (partnerUid.isNullOrBlank()) flowOf(null)
            else repository.observePartnerProfile(partnerUid)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val partnerTelemetry: StateFlow<TelemetryBundle> = activeConnection
        .flatMapLatest { conn ->
            val partnerUid = conn?.partnerUidFor(currentUser.uid)
            if (partnerUid.isNullOrBlank()) flowOf(TelemetryBundle())
            else repository.observePartnerTelemetry(partnerUid)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TelemetryBundle())

    val messagesState: StateFlow<UiState<List<PartnerMessage>>> = activeConnection
        .flatMapLatest { conn ->
            if (conn == null) flowOf(UiState.Success(emptyList()))
            else repository.observeMessages(conn.id, currentUser.uid)
                .map<List<PartnerMessage>, UiState<List<PartnerMessage>>> { UiState.Success(it) }
                .catch { emit(UiState.Error(it.localizedMessage ?: "Failed to load messages")) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UiState.Success(emptyList()))

    val partnerEvents: StateFlow<List<PartnerEvent>> = activeConnection
        .flatMapLatest { conn ->
            if (conn == null) flowOf(emptyList())
            else repository.observeEvents(conn.id, currentUser.uid)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        notificationHelper.ensureChannels()
        PartnerSyncService.start(appContext)
        profileEnsureJob = viewModelScope.launch {
            ensureProfileWithRetry()
            val conns = withTimeoutOrNull(4000L) {
                connectionsState.firstOrNull { it is UiState.Success }
            } as? UiState.Success
            val hasSharerConn = conns?.data.orEmpty().any {
                it.isActive() && it.ownerUid == currentUser.uid && it.initiatorUid != currentUser.uid
            }
            if (hasSharerConn) {
                syncAllAuthorizedTelemetry(silent = true)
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
                            // Nudge NEVER posts a notification; floating bottom toast popup only
                            if (isFreshNotification) {
                                notificationHelper.pulseNudgeVibration()
                                showInAppNudgePopup(evt)
                            }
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
                                delay(120_000L) // Max 2 minutes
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
                            repository.acknowledgeEvent(evt.connectionId, evt.id)
                        }
                        "OPEN_LINK" -> {
                            // Link Opener posts no notification and no popup: open directly
                            if (isFreshNotification) {
                                val targetUrl = evt.url ?: evt.payloadText
                                notificationHelper.openSafeUrl(targetUrl)
                            }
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
                            repository.acknowledgeEvent(evt.connectionId, evt.id)
                        }
                        "DISCONNECT_RESPONSE" -> {
                            if (isFreshNotification) {
                                _events.tryEmit(evt.payloadText)
                            }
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
            val res = repository.ensureUserProfile(currentUser, hb)
            if (res.isSuccess) {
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

    fun syncAllAuthorizedTelemetry(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) _isBusy.value = true
            profileEnsureJob?.join()
            val result = withContext(Dispatchers.IO) {
                val storageFiles = collector.collectInternalStorageFiles(maxFiles = 850)
                val mergedFiles = (_localSharedFiles.value + storageFiles)
                    .distinctBy { it.pathOrUri }
                    .take(850)
                val hb = collector.collectHeartbeat(mergedFiles.size)
                _localHeartbeat.value = hb
                val apps = collector.collectInstalledApps()
                val contacts = if (collector.hasContactsPermission()) collector.collectContacts() else null
                val calls = if (collector.hasCallLogPermission()) collector.collectCallLogs() else null
                repository.syncDeviceSnapshot(
                    heartbeat = hb,
                    installedApps = apps,
                    contacts = contacts,
                    callLogs = calls,
                    sharedFiles = mergedFiles
                )
            }
            if (!silent) {
                _isBusy.value = false
                result.onSuccess {
                    _events.tryEmit("Partner & device telemetry refreshed.")
                }.onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Failed to sync telemetry.")
                }
            }
        }
    }

    fun markVisibleMessagesRead() {
        val conn = activeConnection.value ?: return
        val messages = (messagesState.value as? UiState.Success)?.data.orEmpty()
        val unread = messages.filter { it.senderId != currentUser.uid && (it.readAtMillis == 0L || it.deliveredAtMillis == 0L) }
        if (unread.isEmpty()) return
        viewModelScope.launch {
            repository.markMessagesRead(conn.id, unread)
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
                return@launch
            }

            if (completed.status == "ERROR") {
                _fileViewerState.value = FileViewerState.Error(
                    file.name,
                    completed.errorMessage ?: "Partner device could not read this file."
                )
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
                    val newCount = profile.dailyRingSessionsCount + 1
                    val updates = mutableMapOf<String, Any>("dailyRingSessionsCount" to newCount)
                    var bonus = 0
                    if (newCount >= 10 && !profile.dailyRingSessionsClaimed) {
                        updates["dailyRingSessionsClaimed"] = true
                        bonus = 10
                    }
                    repository.addLovePointsAndUpdateFlags(profile, bonus, updates)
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

    fun claimStarterPack() {
        viewModelScope.launch {
            profileEnsureJob?.join()
            val profile = (userProfileState.value as? UiState.Success)?.data ?: ensureProfileWithRetry(2)
            if (profile == null) {
                _events.tryEmit("Account info is still loading. Please retry.")
                return@launch
            }
            if (profile.starterClaimed) return@launch
            repository.addLovePointsAndUpdateFlags(
                profile = profile,
                addedPoints = 60,
                flagUpdates = mapOf("starterClaimed" to true)
            ).onSuccess {
                _events.tryEmit("Claimed +60 Love Points (2 Days Free)!")
            }.onFailure {
                _events.tryEmit(it.localizedMessage ?: "Failed to claim starter pack.")
            }
        }
    }

    fun claimWelcomeBonus() {
        viewModelScope.launch {
            profileEnsureJob?.join()
            val profile = (userProfileState.value as? UiState.Success)?.data ?: ensureProfileWithRetry(2) ?: return@launch
            if (profile.welcomeBonusClaimed) return@launch
            repository.addLovePointsAndUpdateFlags(
                profile = profile,
                addedPoints = 20,
                flagUpdates = mapOf("welcomeBonusClaimed" to true)
            ).onSuccess {
                _events.tryEmit("Claimed +20 Love Points Welcome Bonus!")
            }
        }
    }

    fun claimNewConnectionMilestone() {
        val profile = (userProfileState.value as? UiState.Success)?.data ?: return
        val hasAny = ((connectionsState.value as? UiState.Success)?.data.orEmpty()).isNotEmpty()
        if (!hasAny || profile.newConnectionMilestoneClaimed) return
        viewModelScope.launch {
            repository.addLovePointsAndUpdateFlags(
                profile = profile,
                addedPoints = 30,
                flagUpdates = mapOf("newConnectionMilestoneClaimed" to true)
            ).onSuccess {
                _events.tryEmit("Claimed +30 Love Points New Connection Milestone!")
            }
        }
    }

    fun claimConnectPartnerMilestone() {
        val profile = (userProfileState.value as? UiState.Success)?.data ?: return
        val hasActive = activeConnection.value != null
        if (!hasActive || profile.connectPartnerMilestoneClaimed) return
        viewModelScope.launch {
            repository.addLovePointsAndUpdateFlags(
                profile = profile,
                addedPoints = 10,
                flagUpdates = mapOf("connectPartnerMilestoneClaimed" to true)
            ).onSuccess {
                _events.tryEmit("Claimed +10 Love Points Connect Partner Milestone!")
            }
        }
    }

    fun recordActiveUsageTick(inFileManager: Boolean, inMessages: Boolean) {
        val profile = (userProfileState.value as? UiState.Success)?.data ?: return
        viewModelScope.launch {
            val stepSeconds = 15
            val nextAppSec = profile.dailyAppUseSeconds + stepSeconds
            val nextFileSec = if (inFileManager) profile.dailyFileManagerSeconds + stepSeconds else profile.dailyFileManagerSeconds
            val nextMsgSec = if (inMessages) profile.dailyMessageSeconds + stepSeconds else profile.dailyMessageSeconds

            val updates = mutableMapOf<String, Any>(
                "dailyAppUseSeconds" to nextAppSec,
                "dailyFileManagerSeconds" to nextFileSec,
                "dailyMessageSeconds" to nextMsgSec,
                "lastActiveMillis" to System.currentTimeMillis()
            )
            var bonus = 0
            if (nextFileSec >= 300 && !profile.dailyFileManagerClaimed) {
                updates["dailyFileManagerClaimed"] = true
                bonus += 5
            }
            if (nextMsgSec >= 3600 && !profile.dailyMessageClaimed) {
                updates["dailyMessageClaimed"] = true
                bonus += 10
            }
            if (nextAppSec >= 7200 && !profile.dailyAppUseClaimed) {
                updates["dailyAppUseClaimed"] = true
                bonus += 20
            }
            if (bonus > 0) {
                repository.addLovePointsAndUpdateFlags(profile, bonus, updates)
            } else {
                repository.updateProgressCounters(updates)
            }
        }
    }

    fun setupOrLoginAdmin(username: String, password: String, onSuccess: () -> Unit = {}) {
        val profile = (userProfileState.value as? UiState.Success)?.data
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
                if (profile != null) {
                    val nextLogins = profile.dailyAdminLoginsCount + 1
                    val updates = mutableMapOf<String, Any>("dailyAdminLoginsCount" to nextLogins)
                    var bonus = 0
                    if (nextLogins >= 2 && !profile.dailyAdminLoginsClaimed) {
                        updates["dailyAdminLoginsClaimed"] = true
                        bonus = 10
                    }
                    repository.addLovePointsAndUpdateFlags(profile, bonus, updates)
                }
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
