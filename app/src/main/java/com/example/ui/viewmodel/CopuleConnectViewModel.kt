package com.example.ui.viewmodel

import android.content.Context
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppBannerRecord
import com.example.data.ApplicationSettingsConfig
import com.example.data.BugReportRecord
import com.example.data.CallDetectionCodec
import com.example.data.CallDetectionEntry
import com.example.data.ConnectionLog
import com.example.data.CopuleConnectRepository
import com.example.data.DailyTaskReward
import com.example.data.DynamicRewardRule
import com.example.data.DynamicSubscriptionPackage
import com.example.data.FirestoreQuotaGuard
import com.example.data.LivePartnerStateHub
import com.example.data.LocalChatStore
import com.example.data.LocalRewardsStore
import com.example.data.PartnerConnection
import com.example.data.PartnerEvent
import com.example.data.PartnerMessage
import com.example.data.PaymentRequestRecord
import com.example.data.PendingUsageBuffer
import com.example.data.RelayJsonCodec
import com.example.data.RelayPacket
import com.example.data.RewardClaimRecord
import com.example.data.SharedFileEntry
import com.example.data.SubscriptionTier
import com.example.data.SupportTicketMessageRecord
import com.example.data.SupportTicketRecord
import com.example.data.TelemetryBundle
import com.example.data.UiState
import com.example.data.UpcomingFeatureConfig
import com.example.data.UserNotificationRecord
import com.example.data.UserProfile
import com.example.data.UserSubscriptionRecord
import com.example.data.WalletAndRewardsRepository
import com.example.device.AppForegroundTracker
import com.example.device.CallDetectionSyncHub
import com.example.device.CoupleConnectFcmManager
import com.example.device.DeviceTelemetryCollector
import com.example.device.HandledEventsTracker
import com.example.device.HeartbeatSnapshot
import com.example.device.KeyAuthClient
import com.example.device.LiveRingStateHub
import com.example.device.NetworkReachabilityState
import com.example.device.PartnerNotificationHelper
import com.example.device.PartnerOverlayManager
import com.example.device.PartnerSyncService
import com.example.device.PresenceState
import com.example.device.SyncComponent
import com.example.device.SyncDiagnosticEvent
import com.example.device.SyncDiagnosticLog
import com.example.device.SyncEventType
import com.example.device.SyncHealthTracker
import com.example.device.SyncReconnectBus
import com.example.ui.components.extractEmailOobCode
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.auth.userProfileChangeRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal data class AuthUserSession(
    val uid: String,
    val displayName: String? = null,
    val email: String? = null,
    val providerIds: List<String> = listOf("google.com")
)

sealed interface FileViewerState {
    data object Idle : FileViewerState
    data class Loading(val fileName: String, val statusText: String) : FileViewerState
    data class Ready(val fileName: String, val mimeType: String, val localFile: File) : FileViewerState
    data class Error(val fileName: String, val message: String) : FileViewerState
}

@OptIn(ExperimentalCoroutinesApi::class)
class CopuleConnectViewModel internal constructor(
    private val repository: CopuleConnectRepository,
    private val authSession: AuthUserSession,
    private val appContext: Context,
    private val startBackgroundService: Boolean = false,
    private val profileEnsureJoinTimeoutMs: Long = 350L,
    private val profileEnsureRetryTimeoutMs: Long = 500L,
    injectedProfileEnsureJob: Job? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    constructor(
        repository: CopuleConnectRepository,
        currentUser: FirebaseUser,
        appContext: Context
    ) : this(
        repository = repository,
        authSession = AuthUserSession(
            uid = currentUser.uid,
            displayName = currentUser.displayName,
            email = currentUser.email,
            providerIds = currentUser.providerData.map { it.providerId }
        ),
        appContext = appContext,
        startBackgroundService = true,
        profileEnsureJoinTimeoutMs = 4_500L,
        profileEnsureRetryTimeoutMs = 6_500L,
        injectedProfileEnsureJob = null,
        ioDispatcher = Dispatchers.IO
    )

    private val collector = DeviceTelemetryCollector(appContext)
    private val notificationHelper = PartnerNotificationHelper(appContext)
    private val rewardsStore = LocalRewardsStore.get(appContext, authSession.uid)
    private val chatStore = LocalChatStore.get(appContext, authSession.uid)
    private val walletRepo: WalletAndRewardsRepository? = repository.createWalletRepositoryIfAvailable()

    val appSettings: StateFlow<ApplicationSettingsConfig> =
        (walletRepo?.observeApplicationSettings() ?: flowOf(ApplicationSettingsConfig()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ApplicationSettingsConfig())

    val upcomingFeatures: StateFlow<List<UpcomingFeatureConfig>> =
        (walletRepo?.observeUpcomingFeatures() ?: flowOf(emptyList()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dynamicPackages: StateFlow<List<DynamicSubscriptionPackage>> =
        (walletRepo?.observeDynamicPackages() ?: flowOf(emptyList()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dynamicRewards: StateFlow<List<DynamicRewardRule>> =
        (walletRepo?.observeDynamicRewards() ?: flowOf(emptyList()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val userNotifications: StateFlow<List<UserNotificationRecord>> =
        (walletRepo?.observeUserNotifications(authSession.uid) ?: flowOf(emptyList()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val myPaymentRequests: StateFlow<List<PaymentRequestRecord>> =
        (walletRepo?.observeMyPaymentRequests(authSession.uid) ?: flowOf(emptyList()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val appBanners: StateFlow<List<AppBannerRecord>> =
        (walletRepo?.observeAppBanners() ?: flowOf(emptyList()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mySubscriptions: StateFlow<List<UserSubscriptionRecord>> =
        (walletRepo?.observeMySubscriptions(authSession.uid) ?: flowOf(emptyList()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mySupportTickets: StateFlow<List<SupportTicketRecord>> =
        (walletRepo?.observeMySupportTickets(authSession.uid) ?: flowOf(emptyList()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val myRewardClaims: StateFlow<List<RewardClaimRecord>> =
        (walletRepo?.observeMyRewardClaims(authSession.uid) ?: flowOf(emptyList()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val myBugReports: StateFlow<List<BugReportRecord>> =
        (walletRepo?.observeMyBugReports(authSession.uid) ?: flowOf(emptyList()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedSupportTicketId = MutableStateFlow<String?>(null)
    val selectedSupportTicketId: StateFlow<String?> = _selectedSupportTicketId.asStateFlow()

    val activeTicketMessages: StateFlow<List<SupportTicketMessageRecord>> = _selectedSupportTicketId
        .flatMapLatest { ticketId ->
            val repo = walletRepo
            if (repo == null || ticketId.isNullOrBlank()) flowOf(emptyList())
            else repo.observeSupportTicketMessages(ticketId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val bannerPrefs by lazy {
        appContext.getSharedPreferences("dismissed_banners_${authSession.uid}", Context.MODE_PRIVATE)
    }
    private val _dismissedBannerIds = MutableStateFlow<Set<String>>(
        runCatching { bannerPrefs.getStringSet("ids", emptySet())?.toSet() ?: emptySet() }.getOrDefault(emptySet())
    )
    val dismissedBannerIds: StateFlow<Set<String>> = _dismissedBannerIds.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events = _events.asSharedFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _selectedConnectionId = MutableStateFlow<String?>(null)

    private val _localHeartbeat = MutableStateFlow(
        try {
            collector.collectFastPermissionsHeartbeat()
        } catch (_: Throwable) {
            com.example.device.HeartbeatSnapshot(
                deviceName = "Android Device",
                deviceModel = "Android",
                androidVersion = "Android",
                batteryPercent = 100,
                batteryCharging = false,
                screenOn = true,
                networkStatus = "Connected",
                foregroundAppName = "CopuleConnect",
                totalScreenTimeMinutes = 0,
                usedAppsCount = 0,
                permissionsGrantedMap = emptyMap(),
                usageDateLabel = "",
                usageApps = emptyList()
            )
        }
    )
    val localHeartbeat: StateFlow<HeartbeatSnapshot> = _localHeartbeat.asStateFlow()

    private val _localSharedFiles = MutableStateFlow<List<SharedFileEntry>>(emptyList())
    val localSharedFiles: StateFlow<List<SharedFileEntry>> = _localSharedFiles.asStateFlow()

    private val _adminUnlocked = MutableStateFlow(false)
    val adminUnlocked: StateFlow<Boolean> = _adminUnlocked.asStateFlow()

    private val _adminKeyAuthUsername = MutableStateFlow<String?>(null)
    val adminKeyAuthUsername: StateFlow<String?> = _adminKeyAuthUsername.asStateFlow()

    private var adminLoginJob: Job? = null

    private val _ringCooldownSeconds = MutableStateFlow(0)
    val ringCooldownSeconds: StateFlow<Int> = _ringCooldownSeconds.asStateFlow()

    private val _isOutgoingRinging = MutableStateFlow(false)
    val isOutgoingRinging: StateFlow<Boolean> = _isOutgoingRinging.asStateFlow()

    private val _ringStatusMessage = MutableStateFlow<String?>(null)
    val ringStatusMessage: StateFlow<String?> = _ringStatusMessage.asStateFlow()

    val incomingRingEvent: StateFlow<PartnerEvent?> = LiveRingStateHub.activeIncomingRing

    private val _activeNudgePopup = MutableStateFlow<PartnerEvent?>(null)
    val activeNudgePopup: StateFlow<PartnerEvent?> = _activeNudgePopup.asStateFlow()

    private val _fileViewerState = MutableStateFlow<FileViewerState>(FileViewerState.Idle)
    val fileViewerState: StateFlow<FileViewerState> = _fileViewerState.asStateFlow()

    private val _profileSyncError = MutableStateFlow<String?>(null)
    val profileSyncError: StateFlow<String?> = _profileSyncError.asStateFlow()

    private val _claimingRewardKey = MutableStateFlow<String?>(null)
    val claimingRewardKey: StateFlow<String?> = _claimingRewardKey.asStateFlow()

    private val _lastEnsureLocalSyncMs = MutableStateFlow(System.currentTimeMillis())
    private val _localDisplayNameOverride = MutableStateFlow<String?>(null)
    private val _optimisticMyProfile = MutableStateFlow<UserProfile?>(null)

    val isPasswordAccount: Boolean = "password" in authSession.providerIds
    private val _isEmailVerified = MutableStateFlow(
        runCatching { Firebase.auth.currentUser?.isEmailVerified }.getOrNull() ?: !isPasswordAccount
    )
    val isEmailVerified: StateFlow<Boolean> = _isEmailVerified.asStateFlow()

    val partnerProfilesMap: StateFlow<Map<String, UserProfile>> = LivePartnerStateHub.partnerProfiles
    val serverClockOffsetMs: StateFlow<Long?> = LivePartnerStateHub.serverClockOffsetMs
    val syncDiagnostics: StateFlow<List<SyncDiagnosticEvent>> = SyncDiagnosticLog.events
    val localReachabilityState: StateFlow<NetworkReachabilityState> = SyncHealthTracker.reachabilityState

    fun exportSyncDiagnosticsSummary(): String = SyncDiagnosticLog.buildRedactedSummaryText(maxEvents = 80)

    fun clearSyncDiagnostics() {
        SyncDiagnosticLog.clear()
    }

    val callDetectionEnabled: StateFlow<Boolean> = CallDetectionSyncHub.enabled
    val isCallVibrationActive: StateFlow<Boolean> = CallDetectionSyncHub.isVibrationActive
    val activeDetectedCall: StateFlow<CallDetectionEntry?> = CallDetectionSyncHub.activeCall
    val detectedCallsHistory: StateFlow<List<CallDetectionEntry>> = CallDetectionSyncHub.history

    // Kept empty for screen-signature compatibility; live counters are persisted in LocalRewardsStore.
    val pendingUsageBuffer: StateFlow<PendingUsageBuffer> =
        MutableStateFlow(PendingUsageBuffer()).asStateFlow()

    private val handledEventIds = ConcurrentHashMap.newKeySet<String>()
    private val handledFallbackRelayKeys = ConcurrentHashMap.newKeySet<String>()
    private val fallbackChunkBuffers = ConcurrentHashMap<String, MutableMap<Int, RelayPacket>>()
    private val fallbackChunkUpdatedAt = ConcurrentHashMap<String, Long>()
    private val fallbackPresenceMutex = Mutex()
    private val fallbackTelemetryMutex = Mutex()
    private var lastFallbackPresencePushMs = 0L
    private var lastFallbackScreenOn: Boolean? = null
    private var lastFallbackFgApp: String? = null
    private var lastFallbackBattery = -1
    private var lastFallbackCharging: Boolean? = null
    private var lastFallbackNetwork: String? = null
    private var lastFallbackLovePoints = -1
    private var lastFallbackDisplayName = ""
    private var lastFallbackAvatarHash = 0
    private var lastFallbackPermsHash = 0
    private val lastTelemetryRequestAt = ConcurrentHashMap<String, Long>()
    private val connectionInFlight = AtomicBoolean(false)
    private var lastAutoRequestedConnId: String? = null
    private var profileEnsureJob: Job? = null
    private var outgoingRingTimeoutJob: Job? = null
    private var incomingRingTimeoutJob: Job? = null
    private var callVibrationTimeoutJob: Job? = null
    private var nudgeDismissJob: Job? = null
    private var cooldownJob: Job? = null

    private fun resolveSignInMethod(): String {
        val providers = authSession.providerIds
        return when {
            "password" in providers -> "password"
            "google.com" in providers -> "google.com"
            else -> providers.firstOrNull { it != "firebase" } ?: "google.com"
        }
    }

    private val mergedBaseProfileFlow = combine(
        repository.observeUserProfile(authSession.uid),
        _optimisticMyProfile
    ) { remoteProfile, optimisticProfile ->
        remoteProfile ?: optimisticProfile
    }

    val userProfileState: StateFlow<UiState<UserProfile?>> = combine(
        mergedBaseProfileFlow,
        rewardsStore.state,
        _localHeartbeat,
        _lastEnsureLocalSyncMs,
        _localDisplayNameOverride
    ) { baseProfile, rewards, hb, lastSyncMs, nameOverride ->
        if (baseProfile == null) {
            null
        } else {
            val effectiveName = nameOverride?.takeIf { it.isNotBlank() } ?: baseProfile.displayName
            val localPresenceState = when {
                !hb.networkStatus.equals("Connected", ignoreCase = true) -> PresenceState.OFFLINE
                !hb.hasValidatedInternet -> PresenceState.DEGRADED
                else -> PresenceState.ONLINE
            }
            baseProfile.copy(
                displayName = effectiveName,
                avatarBase64 = rewards.avatarBase64,
                email = baseProfile.email?.takeIf { it.isNotBlank() } ?: authSession.email,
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
                onlineStatus = localPresenceState.toWireOnlineStatus(),
                hasValidatedInternet = hb.hasValidatedInternet,
                serviceHealthy = PartnerSyncService.isRunning(),
                sessionId = SyncHealthTracker.currentSessionId,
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

    val connectionsState: StateFlow<UiState<List<PartnerConnection>>> = repository.observeConnections(authSession.uid)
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
            val isConnector = active.any { it.initiatorUid == authSession.uid }
            val isSharer = active.any { it.ownerUid == authSession.uid && it.initiatorUid != authSession.uid }
            !isConnector && isSharer
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isSharingToPartner: StateFlow<Boolean> = connectionsState
        .map { state ->
            val active = (state as? UiState.Success)?.data.orEmpty().filter { it.isActive() }
            active.any { it.ownerUid == authSession.uid && it.initiatorUid != authSession.uid }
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
        val partnerUid = conn?.partnerUidFor(authSession.uid)
        if (partnerUid.isNullOrBlank()) null else map[partnerUid]
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val partnerTelemetry: StateFlow<TelemetryBundle> = combine(
        activeConnection,
        LivePartnerStateHub.partnerTelemetries
    ) { conn, map ->
        val partnerUid = conn?.partnerUidFor(authSession.uid)
        if (partnerUid.isNullOrBlank()) TelemetryBundle() else map[partnerUid] ?: TelemetryBundle()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TelemetryBundle())

    val messagesState: StateFlow<UiState<List<PartnerMessage>>> = activeConnection
        .flatMapLatest { conn ->
            if (conn == null) {
                flowOf(UiState.Success(emptyList()))
            } else {
                val localFlow = chatStore.messagesByConn.map { it[conn.id] ?: chatStore.loadMessages(conn.id) }
                val remoteFlow = repository.observeMessages(conn.id, authSession.uid)
                    .map { msgs ->
                        if (msgs.isNotEmpty()) {
                            chatStore.upsertMessages(conn.id, msgs)
                        }
                        chatStore.pruneExpiredMessages(conn.id)
                        msgs
                    }
                combine(localFlow, remoteFlow) { local, remote ->
                    val nowMs = System.currentTimeMillis()
                    val merged = LinkedHashMap<String, PartnerMessage>()
                    local.forEach {
                        if (it.id.isNotBlank() && !LocalChatStore.isMessageExpired(it, nowMs)) {
                            merged[it.id] = it
                        }
                    }
                    remote.forEach { msg ->
                        if (msg.id.isNotBlank() && !LocalChatStore.isMessageExpired(msg, nowMs)) {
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
                val remoteFlow = repository.observeEvents(conn.id, authSession.uid)
                    .map { evts ->
                        if (evts.isNotEmpty()) {
                            chatStore.upsertEvents(conn.id, evts)
                        }
                        evts
                    }
                combine(localFlow, remoteFlow) { local, remote ->
                    val merged = LinkedHashMap<String, PartnerEvent>()
                    remote.forEach { if (it.id.isNotBlank()) merged[it.id] = it }
                    local.forEach { if (it.id.isNotBlank() && !merged.containsKey(it.id)) merged[it.id] = it }
                    merged.values.sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
            }
        }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        runCatching { LivePartnerStateHub.ensureLoaded(appContext, authSession.uid) }
        CallDetectionSyncHub.ensureLoaded(appContext, authSession.uid)
        if (startBackgroundService) {
            notificationHelper.ensureChannels()
            CoupleConnectFcmManager.ensureChannels(appContext)
            PartnerSyncService.start(appContext)
        }
        profileEnsureJob = injectedProfileEnsureJob ?: viewModelScope.launch {
            try {
                rewardsStore.ensureDailyFresh()
                ensureProfileWithRetry()
                runCatching {
                    CoupleConnectFcmManager.syncCurrentTokenForUserAndAdmin(appContext)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _profileSyncError.value = e.localizedMessage ?: "Failed to initialize profile."
            }
        }
        if (injectedProfileEnsureJob == null) {
            viewModelScope.launch {
                try {
                    val conns = withTimeoutOrNull(4000L) {
                        connectionsState.firstOrNull { it is UiState.Success }
                    } as? UiState.Success
                    val activeViewer = conns?.data.orEmpty().firstOrNull { it.isActive() && it.initiatorUid == authSession.uid }
                    if (activeViewer != null) {
                        requestPartnerTelemetry("presence", force = true)
                        requestPartnerTelemetry("usage", force = false)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }

        viewModelScope.launch {
            try {
                activeConnection.collect { conn ->
                    if (conn == null || !conn.isActive()) {
                        lastAutoRequestedConnId = null
                        return@collect
                    }
                    chatStore.pruneExpiredMessages(conn.id)
                    launch { repository.cleanupExpiredMessages(conn.id) }
                    if (conn.id != lastAutoRequestedConnId) {
                        lastAutoRequestedConnId = conn.id
                        requestPartnerTelemetry("presence", force = true)
                        if (conn.initiatorUid == authSession.uid || _adminUnlocked.value) {
                            requestPartnerTelemetry("usage", force = false)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }

        if (injectedProfileEnsureJob == null) {
            // Auto-retry initial/stale partner presence so UI never remains stuck on "Syncing..."
            viewModelScope.launch {
                try {
                    combine(activeConnection, isCodeSharerMode, _adminUnlocked) { conn, sharer, unlocked ->
                        conn to (!sharer || unlocked)
                    }.collectLatest { (conn, canRequest) ->
                        if (conn == null || !conn.isActive() || !canRequest) return@collectLatest
                        val partnerUid = conn.partnerUidFor(authSession.uid)
                        val existing = LivePartnerStateHub.partnerProfiles.value[partnerUid]
                        val existingAge = existing?.let {
                            val ref = maxOf(it.lastSyncMillis, it.lastActiveMillis)
                            if (ref > 0L) System.currentTimeMillis() - ref else Long.MAX_VALUE
                        } ?: Long.MAX_VALUE
                        if (existing != null && existingAge <= 15_000L) return@collectLatest

                        val delays = longArrayOf(0L, 2_500L, 4_500L, 8_000L)
                        for (d in delays) {
                            if (d > 0L) delay(d)
                            val cur = LivePartnerStateHub.partnerProfiles.value[partnerUid]
                            val curAge = cur?.let {
                                val ref = maxOf(it.lastSyncMillis, it.lastActiveMillis)
                                if (ref > 0L) System.currentTimeMillis() - ref else Long.MAX_VALUE
                            } ?: Long.MAX_VALUE
                            if (cur != null && curAge <= 15_000L) return@collectLatest
                            requestPartnerTelemetry("presence", force = true)
                        }
                        while (isActive) {
                            delay(12_000L)
                            if (LivePartnerStateHub.partnerProfiles.value[partnerUid] != null) break
                            requestPartnerTelemetry("presence", force = true)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }

            // In-App Fallback Relay Engine: takes over seamlessly whenever PartnerSyncService is stopped/restricted by OEM
            viewModelScope.launch {
                try {
                    combine(connectionsState, PartnerSyncService.isRelayActiveFlow) { state, serviceActive ->
                        val activeList = (state as? UiState.Success)?.data.orEmpty().filter { it.isActive() }
                        serviceActive to activeList
                    }
                        .flatMapLatest { (serviceActive, activeList) ->
                            if (serviceActive || activeList.isEmpty()) {
                                flowOf(Pair(activeList, emptyList<RelayPacket>()))
                            } else {
                                merge(
                                    *activeList.map { conn ->
                                        repository.observeRelayPackets(conn.id, authSession.uid)
                                    }.toTypedArray()
                                ).map { packets -> Pair(activeList, packets) }
                            }
                        }
                        .collect { (activeList, packets) ->
                            if (packets.isEmpty()) return@collect
                            val connMap = activeList.associateBy { it.id }
                            for (pkt in packets) {
                                if (pkt.targetUid != authSession.uid) continue
                                val updatedMs = pkt.updatedAt?.toDate()?.time ?: 0L
                                val dedupKey = "${pkt.connectionId}|${pkt.id}|${pkt.batchId}|${pkt.chunkIndex}|$updatedMs|${pkt.payloadJson.hashCode()}"
                                if (!handledFallbackRelayKeys.add(dedupKey)) continue
                                if (handledFallbackRelayKeys.size > 600) handledFallbackRelayKeys.clear()

                                when (pkt.packetType) {
                                    "PRESENCE" -> {
                                        val resolvedConn = connMap[pkt.connectionId]
                                            ?: repository.getConnectionById(pkt.connectionId)
                                        val displayName = resolvedConn?.partnerDisplayNameFor(authSession.uid)
                                            ?.ifBlank { "Partner" }
                                            ?: "Partner"
                                        val hasCustomNick = resolvedConn != null && (
                                            (resolvedConn.initiatorUid == authSession.uid && resolvedConn.partnerNickname.isNotBlank() && resolvedConn.partnerNickname != resolvedConn.ownerName) ||
                                                (resolvedConn.ownerUid == authSession.uid && resolvedConn.ownerPartnerNickname.isNotBlank())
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
                                                context = appContext,
                                                ownerUid = authSession.uid,
                                                rawJson = pkt.payloadJson,
                                                fromCache = pkt.fromCache
                                            )
                                        }
                                    }
                                    "REQ_TELEMETRY" -> {
                                        launch(ioDispatcher) {
                                            repository.deleteRelayPacket(pkt.connectionId, pkt.id)
                                            val conn = connMap[pkt.connectionId]
                                                ?: repository.getConnectionById(pkt.connectionId)
                                            if (conn != null && conn.isActive()) {
                                                fulfillFallbackTelemetryRequest(conn, pkt.category)
                                            }
                                        }
                                    }
                                    "RESP_TELEMETRY" -> {
                                        if (pkt.totalChunks <= 1) {
                                            val bundle = RelayJsonCodec.decodeTelemetry(pkt.category, pkt.payloadJson)
                                            LivePartnerStateHub.updateTelemetryCategory(pkt.senderId, pkt.category, bundle)
                                            applyFallbackUsageSummaryToPresence(pkt.senderId, pkt.category, bundle)
                                            launch(ioDispatcher) { repository.deleteRelayPacket(pkt.connectionId, pkt.id) }
                                        } else {
                                            val bufKey = "${pkt.connectionId}|${pkt.senderId}|${pkt.batchId}"
                                            val nowBuf = System.currentTimeMillis()
                                            fallbackChunkUpdatedAt.entries.removeIf { (k, ts) ->
                                                val stale = (nowBuf - ts) > 90_000L
                                                if (stale) fallbackChunkBuffers.remove(k)
                                                stale
                                            }
                                            val map = fallbackChunkBuffers.getOrPut(bufKey) { ConcurrentHashMap() }
                                            fallbackChunkUpdatedAt[bufKey] = nowBuf
                                            map[pkt.chunkIndex] = pkt
                                            if (map.size >= pkt.totalChunks) {
                                                fallbackChunkUpdatedAt.remove(bufKey)
                                                val completed = fallbackChunkBuffers.remove(bufKey) ?: map
                                                val ordered = (0 until pkt.totalChunks).mapNotNull { idx -> completed[idx] }
                                                if (ordered.size == pkt.totalChunks) {
                                                    val fullJson = ordered.joinToString("") { it.payloadJson }
                                                    val bundle = RelayJsonCodec.decodeTelemetry(pkt.category, fullJson)
                                                    LivePartnerStateHub.updateTelemetryCategory(pkt.senderId, pkt.category, bundle)
                                                    applyFallbackUsageSummaryToPresence(pkt.senderId, pkt.category, bundle)
                                                }
                                                launch(ioDispatcher) {
                                                    completed.values.forEach { chunk ->
                                                        repository.deleteRelayPacket(chunk.connectionId, chunk.id)
                                                    }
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

            // In-App Fallback Presence Heartbeat while Code Sharer has app visible & FGS is inactive
            viewModelScope.launch {
                try {
                    combine(
                        connectionsState,
                        PartnerSyncService.isRelayActiveFlow
                    ) { state, serviceActive ->
                        val activeList = (state as? UiState.Success)?.data.orEmpty().filter { it.isActive() }
                        serviceActive to activeList
                    }.collectLatest { (serviceActive, activeList) ->
                        if (serviceActive) return@collectLatest
                        val hasSharerLink = activeList.any { it.ownerUid == authSession.uid && it.initiatorUid != authSession.uid }
                        if (!hasSharerLink) return@collectLatest
                        while (isActive) {
                            if (AppForegroundTracker.isForeground) {
                                pushFallbackPresenceIfNeeded(activeList, force = false)
                            }
                            delay(1_500L)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }

        if (injectedProfileEnsureJob == null) {
            viewModelScope.launch {
                delay(15_000L)
                while (true) {
                    try {
                        chatStore.pruneExpiredMessages()
                        val conns = (connectionsState.value as? UiState.Success)?.data.orEmpty()
                        conns.filter { it.isActive() }.forEach { conn ->
                            repository.cleanupExpiredMessages(conn.id)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                    delay(15 * 60_000L)
                }
            }
        }

        if (walletRepo != null && injectedProfileEnsureJob == null) {
            viewModelScope.launch {
                try {
                    walletRepo.observeWallet(authSession.uid).collect { remoteWallet ->
                        if (remoteWallet != null) {
                            rewardsStore.syncFromRemoteWallet(remoteWallet)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }

            viewModelScope.launch {
                try {
                    userNotifications.collect { notifs ->
                        if (startBackgroundService && notifs.isNotEmpty()) {
                            CoupleConnectFcmManager.maybeShowUserAlertNotifications(appContext, authSession.uid, notifs)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }

            viewModelScope.launch {
                while (true) {
                    delay(5 * 60_000L)
                    try {
                        val hasActive = (connectionsState.value as? UiState.Success)?.data?.any { it.isActive() } == true
                        val debited = rewardsStore.settleHourlyPartnerBilling(hasActivePartner = hasActive)
                        if (debited > 0) {
                            val bucket = System.currentTimeMillis() / 3_600_000L
                            walletRepo.debitLovePoints(
                                uid = authSession.uid,
                                amount = debited,
                                source = "HOURLY_PARTNER_USAGE",
                                reason = "Active connected partner hourly usage (30 LP/day)",
                                idempotencyKey = "hr_${authSession.uid}_$bucket"
                            )?.onSuccess { updated ->
                                rewardsStore.syncFromRemoteWallet(updated)
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
            }
        }

        viewModelScope.launch {
            try {
                AppForegroundTracker.inAppNudgeEvents.collect { evt ->
                    showInAppNudgePopup(evt)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }

        viewModelScope.launch {
            try {
                LiveRingStateHub.ringStopEvents.collect { evt ->
                    if (evt.targetUid == authSession.uid) {
                        handleIncomingRingStopUi(evt)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }

        // React to incoming real-time events targeted at the current user
        viewModelScope.launch {
            try {
                partnerEvents.collect { eventsList ->
                    val activeRing = LiveRingStateHub.activeIncomingRing.value
                    if (activeRing != null && eventsList.any { it.id == activeRing.id && it.acknowledged }) {
                        incomingRingTimeoutJob?.cancel()
                        notificationHelper.stopRingtoneAndVibrate()
                        notificationHelper.cancelRingNotification()
                        PartnerOverlayManager.dismissRingOverlay(appContext)
                        LiveRingStateHub.clearIncomingRing(activeRing.id)
                    }

                    val nowRingMs = System.currentTimeMillis() - (LivePartnerStateHub.serverClockOffsetMs.value ?: 0L)
                    val latestStopMsByConn = HashMap<String, Long>()
                    for (e in eventsList) {
                        if (e.targetUid == authSession.uid && e.eventType == "RING_STOP") {
                            val ts = e.createdAt?.toDate()?.time ?: 0L
                            val prev = latestStopMsByConn[e.connectionId] ?: 0L
                            if (ts > prev) latestStopMsByConn[e.connectionId] = ts
                        }
                    }

                    val newestForMe = eventsList
                        .filter { it.targetUid == authSession.uid && !it.acknowledged && !handledEventIds.contains(it.id) }
                    for (evt in newestForMe) {
                        handledEventIds.add(evt.id)
                        when (evt.eventType) {
                            "NUDGE" -> {
                                val isFreshNotification = HandledEventsTracker.markIfNew(appContext, evt.id)
                                if (isFreshNotification) {
                                    val senderDisplayName = ((connectionsState.value as? UiState.Success)?.data
                                        ?.firstOrNull { it.id == evt.connectionId }
                                        ?.partnerDisplayNameFor(authSession.uid))
                                        ?: evt.senderName
                                    PartnerOverlayManager.deliverIncomingNudge(
                                        context = appContext,
                                        notificationHelper = notificationHelper,
                                        event = evt,
                                        senderDisplayName = senderDisplayName
                                    )
                                }
                                chatStore.markEventAcknowledged(evt.connectionId, evt.id)
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                            }
                            "RING_START" -> {
                                val evtMs = evt.createdAt?.toDate()?.time ?: 0L
                                val stopMs = latestStopMsByConn[evt.connectionId] ?: 0L
                                val isStaleOrStopped = (evtMs > 0L && (nowRingMs - evtMs) > 120_000L) ||
                                    (evtMs > 0L && stopMs > 0L && evtMs <= stopMs)
                                if (isStaleOrStopped) {
                                    HandledEventsTracker.markHandled(appContext, evt.id)
                                    LiveRingStateHub.clearIncomingRing(evt.id)
                                    chatStore.markEventAcknowledged(evt.connectionId, evt.id)
                                    repository.acknowledgeEvent(evt.connectionId, evt.id)
                                } else if (!LiveRingStateHub.tryClaimRingStart(appContext, evt)) {
                                    // Keep active ring untouched if PartnerSyncService just claimed it; clean up only if already finished
                                    if (!LiveRingStateHub.isActiveRing(evt.id)) {
                                        chatStore.markEventAcknowledged(evt.connectionId, evt.id)
                                        repository.acknowledgeEvent(evt.connectionId, evt.id)
                                    }
                                } else {
                                    val senderDisplayName = ((connectionsState.value as? UiState.Success)?.data
                                        ?.firstOrNull { it.id == evt.connectionId }
                                        ?.partnerDisplayNameFor(authSession.uid))
                                        ?: evt.senderName
                                    notificationHelper.startRingtoneAndVibrate(respectDeviceMode = evt.respectDeviceMode)
                                    notificationHelper.showRingNotification(
                                        connectionId = evt.connectionId,
                                        eventId = evt.id,
                                        senderUid = evt.senderId,
                                        senderName = senderDisplayName,
                                        respectDeviceMode = evt.respectDeviceMode
                                    )
                                    if (!AppForegroundTracker.isForeground && Settings.canDrawOverlays(appContext)) {
                                        PartnerOverlayManager.showRingOverlay(
                                            context = appContext,
                                            senderName = senderDisplayName,
                                            onStopClicked = { stopIncomingRing() }
                                        )
                                    }
                                    incomingRingTimeoutJob?.cancel()
                                    incomingRingTimeoutJob = launch {
                                        delay(120_000L)
                                        if (LiveRingStateHub.isActiveRing(evt.id)) {
                                            stopIncomingRing(autoStopped = true)
                                        }
                                    }
                                }
                            }
                            "RING_STOP" -> {
                                val prevRingId = LiveRingStateHub.activeIncomingRing.value?.id
                                HandledEventsTracker.markIfNew(appContext, evt.id)
                                handleIncomingRingStopUi(evt)
                                notificationHelper.stopRingtoneAndVibrate()
                                notificationHelper.cancelRingNotification()
                                PartnerOverlayManager.dismissRingOverlay(appContext)
                                LiveRingStateHub.clearIncomingRing()
                                chatStore.markAllPendingRingsAcknowledged(evt.connectionId)
                                chatStore.markEventAcknowledged(evt.connectionId, evt.id)
                                if (prevRingId != null) {
                                    repository.acknowledgeEvent(evt.connectionId, prevRingId)
                                }
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                            }
                            "OPEN_LINK" -> {
                                val isFreshNotification = HandledEventsTracker.markIfNew(appContext, evt.id)
                                if (isFreshNotification) {
                                    val targetUrl = evt.url ?: evt.payloadText
                                    notificationHelper.openSafeUrl(targetUrl)
                                }
                                chatStore.markEventAcknowledged(evt.connectionId, evt.id)
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                            }
                            "DISCONNECT_REQUEST" -> {
                                val isFreshNotification = HandledEventsTracker.markIfNew(appContext, evt.id)
                                if (isFreshNotification) {
                                    val senderDisplay = ((connectionsState.value as? UiState.Success)?.data
                                        ?.firstOrNull { it.id == evt.connectionId }
                                        ?.partnerDisplayNameFor(authSession.uid))
                                        ?: evt.senderName
                                    _events.tryEmit("Disconnect request received from $senderDisplay. Open Connected Partners to Approve or Reject.")
                                }
                                chatStore.markEventAcknowledged(evt.connectionId, evt.id)
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                            }
                            "DISCONNECT_RESPONSE" -> {
                                val isFreshNotification = HandledEventsTracker.markIfNew(appContext, evt.id)
                                if (isFreshNotification) {
                                    _events.tryEmit(evt.payloadText)
                                }
                                chatStore.markEventAcknowledged(evt.connectionId, evt.id)
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                            }
                            "CALL_DETECTED" -> {
                                val isFreshNotification = HandledEventsTracker.markIfNew(appContext, evt.id)
                                val evtMs = evt.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                                val isFresh = isFreshNotification && (System.currentTimeMillis() - evtMs) <= 60_000L
                                val canReceive = !isCodeSharerMode.value || _adminUnlocked.value
                                val parsed = CallDetectionCodec.decode(evt.payloadText, evtMs)
                                val senderDisplayName = ((connectionsState.value as? UiState.Success)?.data
                                    ?.firstOrNull { it.id == evt.connectionId }
                                    ?.partnerDisplayNameFor(authSession.uid))
                                    ?: evt.senderName
                                if (parsed != null && canReceive && isFreshNotification) {
                                    val enabled = CallDetectionSyncHub.isEnabled(appContext, authSession.uid)
                                    val shouldVibrate = enabled && isFresh
                                    CallDetectionSyncHub.recordIncomingCall(
                                        context = appContext,
                                        uid = authSession.uid,
                                        entry = parsed,
                                        activateVibration = shouldVibrate
                                    )
                                    if (shouldVibrate) {
                                        notificationHelper.startCallDetectionVibration()
                                        notificationHelper.showIncomingCallDetectionNotification(
                                            partnerName = senderDisplayName,
                                            callerName = parsed.callerName,
                                            phoneNumber = parsed.phoneNumber,
                                            platform = parsed.platform
                                        )
                                        callVibrationTimeoutJob?.cancel()
                                        callVibrationTimeoutJob = launch {
                                            delay(45_000L)
                                            CallDetectionSyncHub.markVibrationStopped()
                                            notificationHelper.stopCallDetectionVibration()
                                            notificationHelper.cancelCallDetectionNotification()
                                        }
                                    }
                                }
                                chatStore.markEventAcknowledged(evt.connectionId, evt.id)
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
                            }
                            "CALL_ENDED" -> {
                                val isFreshNotification = HandledEventsTracker.markIfNew(appContext, evt.id)
                                val evtMs = evt.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                                val canReceive = !isCodeSharerMode.value || _adminUnlocked.value
                                val parsed = CallDetectionCodec.decode(evt.payloadText, evtMs)
                                if (parsed != null && canReceive && isFreshNotification) {
                                    CallDetectionSyncHub.recordCallEnded(appContext, authSession.uid, parsed)
                                    callVibrationTimeoutJob?.cancel()
                                    notificationHelper.stopCallDetectionVibration()
                                    notificationHelper.cancelCallDetectionNotification()
                                }
                                chatStore.markEventAcknowledged(evt.connectionId, evt.id)
                                repository.acknowledgeEvent(evt.connectionId, evt.id)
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

    private suspend fun ensureProfileWithRetry(maxAttempts: Int = 3): UserProfile? {
        val hb = withContext(ioDispatcher) {
            collector.collectFastPermissionsHeartbeat(_localSharedFiles.value.size)
        }
        _localHeartbeat.value = hb
        var lastError: Throwable? = null
        repeat(maxAttempts) { attempt ->
            val res = repository.ensureUserProfile(
                targetUid = authSession.uid,
                rawDisplayName = authSession.displayName,
                rawEmail = authSession.email,
                signInMethodRaw = resolveSignInMethod(),
                heartbeat = hb,
                rewardsStore = rewardsStore
            )
            if (res.isSuccess) {
                _lastEnsureLocalSyncMs.value = System.currentTimeMillis()
                _profileSyncError.value = null
                var resolved = res.getOrNull()
                val activeWalletRepo = walletRepo
                if (activeWalletRepo != null && resolved != null) {
                    if (resolved.uidNumber == null) {
                        val uidNumRes = activeWalletRepo.ensureNumericUid(authSession.uid, authSession.email)
                        val allocated = uidNumRes.getOrNull()
                        if (allocated != null) {
                            resolved = resolved.copy(uidNumber = allocated)
                        }
                    }
                    runCatching {
                        activeWalletRepo.syncAndMigrateWallet(authSession.uid, rewardsStore)
                    }
                }
                if (resolved != null) {
                    _optimisticMyProfile.value = resolved
                }
                return resolved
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
        _isBusy.value = true
        profileEnsureJob = viewModelScope.launch {
            try {
                val prof = ensureProfileWithRetry(maxAttempts = 2)
                if (prof != null) {
                    _events.tryEmit("Account info synced.")
                } else {
                    _events.tryEmit(_profileSyncError.value ?: "Unable to sync account info. Please try again.")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun selectConnection(connectionId: String) {
        _selectedConnectionId.value = connectionId
        AppForegroundTracker.selectedConnectionId = connectionId
        if (startBackgroundService) {
            PartnerSyncService.restoreLiveNotification(appContext)
        }
        requestPartnerTelemetry("presence", force = true)
    }

    private fun applyFallbackUsageSummaryToPresence(senderId: String, category: String, bundle: TelemetryBundle) {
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

    private suspend fun pushFallbackPresenceIfNeeded(
        activeConns: List<PartnerConnection>,
        force: Boolean,
        targetConn: PartnerConnection? = null
    ) {
        val conns = if (targetConn != null) listOf(targetConn) else activeConns
        val targetConns = conns.filter { it.isActive() && it.ownerUid == authSession.uid && it.initiatorUid != authSession.uid }
        if (targetConns.isEmpty()) return
        fallbackPresenceMutex.withLock {
            val now = System.currentTimeMillis()
            val failures = SyncHealthTracker.getConsecutiveFailures()
            val rawNet = withContext(ioDispatcher) { collector.assessNetwork() }
            val netAssessment = rawNet.copy(
                backendReachable = failures < 3,
                backendFailureCount = failures
            )
            val reachState = netAssessment.resolveReachabilityState()
            if (!netAssessment.canAttemptBackendSync) {
                SyncDiagnosticLog.record(
                    component = SyncComponent.HEARTBEAT,
                    eventType = SyncEventType.NETWORK_LOST,
                    success = false,
                    stage = "fallback_presence",
                    detail = "skipped: no transport (${reachState.wireName})",
                    context = appContext
                )
                return
            }
            val presence = withContext(ioDispatcher) { collector.collectLivePresence() }
            val permsMap = withContext(ioDispatcher) { collector.collectPermissionsMap(_localSharedFiles.value.size) }
            val rewards = rewardsStore.state.value
            val hb = _localHeartbeat.value
            val myName = (userProfileState.value as? UiState.Success)?.data?.displayName
                ?.ifBlank { authSession.displayName ?: "Partner" }
                ?: (authSession.displayName?.ifBlank { "Partner" } ?: "Partner")
            val avatarHash = rewards.avatarBase64.hashCode()
            val permsHash = permsMap.hashCode()
            val changed = force ||
                lastFallbackScreenOn != presence.screenOn ||
                lastFallbackFgApp != presence.foregroundAppName ||
                lastFallbackBattery != presence.batteryPercent ||
                lastFallbackCharging != presence.batteryCharging ||
                lastFallbackNetwork != presence.networkStatus ||
                lastFallbackLovePoints != rewards.lovePoints ||
                lastFallbackDisplayName != myName ||
                lastFallbackAvatarHash != avatarHash ||
                lastFallbackPermsHash != permsHash ||
                (now - lastFallbackPresencePushMs) >= 12_000L
            if (!changed) return

            var anySucceeded = false
            var firstFailure: Throwable? = null
            val deviceId = SyncHealthTracker.getOrCreateDeviceId(appContext)
            val fallbackStatus = when {
                !netAssessment.canAttemptBackendSync -> PresenceState.OFFLINE.toWireOnlineStatus()
                reachState == NetworkReachabilityState.BACKEND_UNREACHABLE ||
                    reachState == NetworkReachabilityState.SYNC_DEGRADED ||
                    !netAssessment.hasValidatedInternet -> PresenceState.DEGRADED.toWireOnlineStatus()
                else -> PresenceState.ONLINE.toWireOnlineStatus()
            }
            val fgUpdatedAt = SyncHealthTracker.getLastForegroundAppCollectedMs().takeIf { it > 0L } ?: now
            val telemetrySyncedAt = SyncHealthTracker.getLastTelemetrySyncedMs()
            for (conn in targetConns) {
                val res = repository.sendPresenceRelay(
                    connection = conn,
                    presence = presence,
                    deviceName = hb.deviceName,
                    deviceModel = hb.deviceModel,
                    androidVersion = hb.androidVersion,
                    totalScreenTimeMinutes = hb.totalScreenTimeMinutes,
                    usedAppsCount = hb.usedAppsCount,
                    permissionsMap = permsMap,
                    rewards = rewards,
                    displayName = myName,
                    onlineStatus = fallbackStatus,
                    serviceHealthy = PartnerSyncService.isRunning(),
                    deviceId = deviceId,
                    networkReachability = reachState.wireName,
                    lastForegroundAppSyncMillis = fgUpdatedAt,
                    lastDeviceTelemetrySyncMillis = telemetrySyncedAt
                )
                if (res.isSuccess) {
                    anySucceeded = true
                } else if (firstFailure == null) {
                    firstFailure = res.exceptionOrNull()
                }
            }
            if (anySucceeded) {
                SyncHealthTracker.markHeartbeatSent(appContext, now)
                SyncDiagnosticLog.record(
                    component = SyncComponent.HEARTBEAT,
                    eventType = SyncEventType.PRESENCE_HEARTBEAT_SUCCESS,
                    success = true,
                    stage = "fallback_presence",
                    detail = "fg=${presence.foregroundAppName} net=${reachState.wireName}",
                    context = appContext
                )
                lastFallbackScreenOn = presence.screenOn
                lastFallbackFgApp = presence.foregroundAppName
                lastFallbackBattery = presence.batteryPercent
                lastFallbackCharging = presence.batteryCharging
                lastFallbackNetwork = presence.networkStatus
                lastFallbackLovePoints = rewards.lovePoints
                lastFallbackDisplayName = myName
                lastFallbackAvatarHash = avatarHash
                lastFallbackPermsHash = permsHash
                lastFallbackPresencePushMs = now
            } else if (firstFailure != null) {
                val cat = SyncDiagnosticLog.classifyThrowable(firstFailure)
                SyncHealthTracker.markStreamFailure(healthy = true, errorCategory = cat)
                SyncDiagnosticLog.record(
                    component = SyncComponent.HEARTBEAT,
                    eventType = SyncEventType.PRESENCE_HEARTBEAT_FAILED,
                    success = false,
                    errorCategory = cat,
                    stage = "fallback_presence",
                    detail = "fallback presence failed",
                    context = appContext
                )
            }
        }
    }

    private suspend fun fulfillFallbackTelemetryRequest(conn: PartnerConnection, category: String) {
        if (category == "presence") {
            pushFallbackPresenceIfNeeded(listOf(conn), force = true, targetConn = conn)
            return
        }
        if (category == "all") {
            pushFallbackPresenceIfNeeded(listOf(conn), force = true, targetConn = conn)
            fallbackTelemetryMutex.withLock {
                runCatching {
                    val (dateLabel, entries, fg) = collector.collectAppUsageToday()
                    val b = TelemetryBundle(
                        usageDateLabel = dateLabel,
                        totalScreenTimeMinutes = entries.sumOf { it.minutes },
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
                TelemetryBundle(
                    usageDateLabel = dateLabel,
                    totalScreenTimeMinutes = entries.sumOf { it.minutes },
                    foregroundAppName = fg,
                    usageApps = entries
                )
            }
            "appList" -> TelemetryBundle(installedApps = collector.collectInstalledApps())
            "contacts" -> TelemetryBundle(contacts = if (collector.hasContactsPermission()) collector.collectContacts() else emptyList())
            "callLog" -> TelemetryBundle(callLog = if (collector.hasCallLogPermission()) collector.collectCallLogs() else emptyList())
            "files" -> TelemetryBundle(files = collector.collectInternalStorageFiles())
            else -> TelemetryBundle()
        }
        fallbackTelemetryMutex.withLock {
            repository.sendTelemetryResponseRelay(conn, category, RelayJsonCodec.encodeTelemetry(category, bundle))
        }
    }

    fun refreshPermissionsAndHeartbeat(syncToCloud: Boolean = false) {
        viewModelScope.launch {
            try {
                val hb = withContext(ioDispatcher) { collector.collectFastPermissionsHeartbeat(_localSharedFiles.value.size) }
                _localHeartbeat.value = hb
                if (startBackgroundService) {
                    PartnerSyncService.wakePresenceSync(appContext)
                }
                if (syncToCloud || (isSharingToPartner.value && !PartnerSyncService.isRelayActiveFlow.value)) {
                    val activeConns = (connectionsState.value as? UiState.Success)?.data.orEmpty().filter { it.isActive() }
                    pushFallbackPresenceIfNeeded(activeConns, force = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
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
            try {
                repository.sendTelemetryRequestRelay(conn, category)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun syncAllAuthorizedTelemetry(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) _isBusy.value = true
            try {
                withTimeoutOrNull(profileEnsureJoinTimeoutMs) {
                    profileEnsureJob?.join()
                }
                val failures = SyncHealthTracker.getConsecutiveFailures()
                val rawNet = withContext(ioDispatcher) { collector.assessNetwork() }
                val netAssessment = rawNet.copy(
                    backendReachable = failures < 3,
                    backendFailureCount = failures
                )
                if (!silent && (!SyncHealthTracker.isListenersHealthy() || failures > 0)) {
                    SyncReconnectBus.triggerReconnect("manual_sync_refresh")
                }
                val hb = withContext(ioDispatcher) {
                    collector.collectHeartbeat(_localSharedFiles.value.size)
                }
                _localHeartbeat.value = hb

                val conn = activeConnection.value
                val isViewer = conn != null && (conn.initiatorUid == authSession.uid || _adminUnlocked.value)
                if (conn != null && conn.isActive()) {
                    if (isViewer) {
                        val reqRes = repository.sendTelemetryRequestRelay(conn, "all")
                        reqRes.onSuccess {
                            SyncDiagnosticLog.record(
                                component = SyncComponent.TELEMETRY,
                                eventType = SyncEventType.TELEMETRY_SYNC_SUCCESS,
                                success = true,
                                stage = "manual_refresh",
                                detail = "requested full telemetry sync"
                            )
                        }.onFailure { err ->
                            SyncDiagnosticLog.record(
                                component = SyncComponent.TELEMETRY,
                                eventType = SyncEventType.TELEMETRY_SYNC_FAILED,
                                success = false,
                                errorCategory = SyncDiagnosticLog.classifyThrowable(err),
                                stage = "manual_refresh",
                                detail = "telemetry request failed"
                            )
                        }
                    }
                    if (conn.ownerUid == authSession.uid && conn.initiatorUid != authSession.uid) {
                        val presence = withContext(ioDispatcher) { collector.collectLivePresence() }
                        val myName = (userProfileState.value as? UiState.Success)?.data?.displayName
                            ?.ifBlank { authSession.displayName.orEmpty() }
                            ?: authSession.displayName.orEmpty()
                        val reachState = netAssessment.resolveReachabilityState()
                        val presenceStatus = when {
                            !netAssessment.canAttemptBackendSync -> PresenceState.OFFLINE.toWireOnlineStatus()
                            !presence.hasValidatedInternet || reachState == NetworkReachabilityState.SYNC_DEGRADED -> PresenceState.DEGRADED.toWireOnlineStatus()
                            else -> PresenceState.ONLINE.toWireOnlineStatus()
                        }
                        val now = System.currentTimeMillis()
                        val fgUpdatedAt = SyncHealthTracker.getLastForegroundAppCollectedMs().takeIf { it > 0L } ?: now
                        repository.sendPresenceRelay(
                            connection = conn,
                            presence = presence,
                            deviceName = hb.deviceName,
                            deviceModel = hb.deviceModel,
                            androidVersion = hb.androidVersion,
                            totalScreenTimeMinutes = hb.totalScreenTimeMinutes,
                            usedAppsCount = hb.usedAppsCount,
                            permissionsMap = hb.permissionsGrantedMap,
                            rewards = rewardsStore.state.value,
                            displayName = myName,
                            onlineStatus = presenceStatus,
                            serviceHealthy = PartnerSyncService.isRunning(),
                            deviceId = SyncHealthTracker.getOrCreateDeviceId(appContext),
                            networkReachability = reachState.wireName,
                            lastForegroundAppSyncMillis = fgUpdatedAt,
                            lastDeviceTelemetrySyncMillis = SyncHealthTracker.getLastTelemetrySyncedMs()
                        ).onSuccess {
                            SyncHealthTracker.markHeartbeatSent(appContext, now)
                        }
                    }
                }
                if (!silent) {
                    _events.tryEmit("Requested live partner & device telemetry refresh.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SyncDiagnosticLog.record(
                    component = SyncComponent.TELEMETRY,
                    eventType = SyncEventType.TELEMETRY_SYNC_FAILED,
                    success = false,
                    errorCategory = SyncDiagnosticLog.classifyThrowable(e),
                    stage = "manual_refresh",
                    detail = "syncAllAuthorizedTelemetry error"
                )
                if (!silent) {
                    _events.tryEmit(e.localizedMessage ?: "Failed to refresh telemetry.")
                }
            } finally {
                if (!silent) {
                    _isBusy.value = false
                }
            }
        }
    }

    fun markVisibleMessagesRead() {
        val conn = activeConnection.value ?: return
        val messages = (messagesState.value as? UiState.Success)?.data.orEmpty()
        val unread = messages.filter { it.senderId != authSession.uid && (it.readAtMillis == 0L || it.deliveredAtMillis == 0L) }
        if (unread.isEmpty()) return
        val now = System.currentTimeMillis()
        unread.forEach { chatStore.markMessageReadLocally(conn.id, it.id, now) }
        viewModelScope.launch {
            try {
                repository.markMessagesRead(conn.id, unread, now)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun openPartnerFile(file: SharedFileEntry) {
        val conn = activeConnection.value ?: return
        viewModelScope.launch {
            try {
                val cached = withContext(ioDispatcher) {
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
                    val localFile = withContext(ioDispatcher) {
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
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _fileViewerState.value = FileViewerState.Error(
                    file.name,
                    t.localizedMessage ?: "Could not open partner file."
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

    private fun fallbackMinimalProfile(): UserProfile {
        val cleanName = authSession.displayName?.trim()?.takeIf { it.isNotEmpty() }
            ?: authSession.email?.substringBefore("@")?.takeIf { it.isNotEmpty() }
            ?: "Partner"
        return UserProfile(
            id = authSession.uid,
            userId = authSession.uid,
            displayName = cleanName.take(80),
            email = authSession.email?.trim()?.take(140)
        )
    }

    fun connectByCode(code: String, nickname: String, onSuccess: () -> Unit) {
        ConnectionLog.d("CONNECT_BUTTON_CLICKED")
        if (_isBusy.value || !connectionInFlight.compareAndSet(false, true)) {
            ConnectionLog.w("CONNECT_BUTTON_CLICKED ignored=duplicate_request")
            return
        }
        val activeSharingCount = ((connectionsState.value as? UiState.Success)?.data.orEmpty())
            .count { it.initiatorUid == authSession.uid && it.isActive() }
        _isBusy.value = true
        viewModelScope.launch {
            try {
                ConnectionLog.d("PROFILE_SYNC_STARTED")
                var profile = (userProfileState.value as? UiState.Success)?.data
                if (profile == null) {
                    withTimeoutOrNull(profileEnsureJoinTimeoutMs) {
                        profileEnsureJob?.join()
                    }
                    profile = (userProfileState.value as? UiState.Success)?.data
                        ?: withTimeoutOrNull(profileEnsureRetryTimeoutMs) {
                            ensureProfileWithRetry(maxAttempts = 1)
                        }
                }
                val usedFallback = profile == null
                val resolvedProfile = profile ?: fallbackMinimalProfile()
                ConnectionLog.d("PROFILE_SYNC_COMPLETED usedFallback=$usedFallback")

                val res = repository.connectByCode(
                    rawCode = code,
                    nicknameInput = nickname,
                    myProfile = resolvedProfile,
                    currentActiveSharingCount = activeSharingCount,
                    isAdmin = _adminUnlocked.value
                )
                res.onSuccess { connId ->
                    _selectedConnectionId.value = connId
                    AppForegroundTracker.selectedConnectionId = connId
                    if (startBackgroundService) {
                        PartnerSyncService.restoreLiveNotification(appContext)
                    }
                    launch {
                        val settled = withTimeoutOrNull(5_000L) {
                            activeConnection.firstOrNull { it?.id == connId && it.isActive() }
                        }
                        if (settled != null) {
                            requestPartnerTelemetry("presence", force = true)
                            requestPartnerTelemetry("usage", force = false)
                        }
                    }
                    ConnectionLog.d("CONNECTION_COMPLETED")
                    _events.tryEmit("Connected with partner successfully!")
                    onSuccess()
                }.onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Connection failed.")
                }
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) {
                    ConnectionLog.e("CONNECTION_FAILED stage=CONNECT_FLOW firebaseCode=TIMEOUT", e)
                    _events.tryEmit("Connection timeout. Please check your internet connection and try again.")
                } else {
                    throw e
                }
            } catch (e: Exception) {
                ConnectionLog.e(
                    "CONNECTION_FAILED stage=VIEWMODEL_CONNECT firebaseCode=UNEXPECTED_${e::class.java.simpleName}",
                    e
                )
                _events.tryEmit(e.localizedMessage ?: "Unexpected error during connection.")
            } finally {
                _isBusy.value = false
                connectionInFlight.set(false)
            }
        }
    }

    fun disconnectPartner(connection: PartnerConnection) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repository.setConnectionStatus(connection, active = false)
                    .onSuccess {
                        LivePartnerStateHub.clearPartner(
                            connection.partnerUidFor(authSession.uid),
                            appContext,
                            authSession.uid
                        )
                        if (startBackgroundService) {
                            PartnerSyncService.refreshStatus(appContext)
                        }
                        _events.tryEmit("Partner disconnected.")
                    }
                    .onFailure { _events.tryEmit(it.localizedMessage ?: "Failed to disconnect.") }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun reconnectPartner(connection: PartnerConnection) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repository.setConnectionStatus(connection, active = true)
                    .onSuccess {
                        _selectedConnectionId.value = connection.id
                        AppForegroundTracker.selectedConnectionId = connection.id
                        if (startBackgroundService) {
                            PartnerSyncService.restoreLiveNotification(appContext)
                        }
                        launch {
                            val settled = withTimeoutOrNull(5_000L) {
                                activeConnection.firstOrNull { it?.id == connection.id && it.isActive() }
                            }
                            if (settled != null) {
                                requestPartnerTelemetry("presence", force = true)
                                requestPartnerTelemetry("usage", force = false)
                            }
                        }
                        _events.tryEmit("Connection reactivated.")
                    }
                    .onFailure { _events.tryEmit(it.localizedMessage ?: "Failed to reconnect.") }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun updatePartnerNickname(connection: PartnerConnection, nickname: String) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repository.updatePartnerNickname(connection, nickname)
                    .onSuccess {
                        if (startBackgroundService) {
                            PartnerSyncService.refreshStatus(appContext)
                        }
                        _events.tryEmit("Partner nickname updated.")
                    }
                    .onFailure {
                        _events.tryEmit(it.localizedMessage ?: "Failed to update nickname.")
                    }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun requestDisconnect(connection: PartnerConnection) {
        val myName = (userProfileState.value as? UiState.Success)?.data?.displayName
            ?.ifBlank { authSession.displayName ?: "Partner" }
            ?: (authSession.displayName?.ifBlank { "Partner" } ?: "Partner")
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repository.requestDisconnect(connection, myName)
                    .onSuccess {
                        _events.tryEmit("Disconnect request sent. Waiting for partner approval.")
                    }
                    .onFailure {
                        _events.tryEmit(it.localizedMessage ?: "Failed to send disconnect request.")
                    }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun respondDisconnectRequest(connection: PartnerConnection, approve: Boolean) {
        val myName = (userProfileState.value as? UiState.Success)?.data?.displayName
            ?.ifBlank { authSession.displayName ?: "Partner" }
            ?: (authSession.displayName?.ifBlank { "Partner" } ?: "Partner")
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repository.respondDisconnectRequest(connection, myName, approve)
                    .onSuccess {
                        if (approve) {
                            LivePartnerStateHub.clearPartner(
                                connection.partnerUidFor(authSession.uid),
                                appContext,
                                authSession.uid
                            )
                        }
                        if (startBackgroundService) {
                            PartnerSyncService.refreshStatus(appContext)
                        }
                        _events.tryEmit(
                            if (approve) "Disconnect request approved. Partner disconnected."
                            else "Disconnect request rejected."
                        )
                    }
                    .onFailure {
                        _events.tryEmit(it.localizedMessage ?: "Failed to respond to disconnect request.")
                    }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun sendMessage(text: String) {
        val messageCost = 7
        val conn = activeConnection.value ?: return
        val profile = (userProfileState.value as? UiState.Success)?.data ?: return
        val rewardsState = rewardsStore.state.value
        if (!rewardsState.hasActiveLovePoints() || rewardsState.lovePoints < messageCost) {
            _events.tryEmit("Insufficient Love Points: $messageCost Love Points required per message.")
            return
        }
        val myName = profile.displayName.ifBlank { authSession.displayName ?: "Partner" }
        viewModelScope.launch {
            val localDebit = rewardsStore.debitPoints(messageCost)
            if (localDebit.isFailure) {
                _events.tryEmit("Insufficient Love Points: $messageCost Love Points required per message.")
                return@launch
            }
            repository.sendMessage(conn, myName, text)
                .onSuccess { sentMsg ->
                    chatStore.upsertMessages(conn.id, listOf(sentMsg))
                    walletRepo?.debitLovePoints(
                        uid = authSession.uid,
                        amount = messageCost,
                        source = "MESSAGE_COST",
                        reason = "Sent message to ${conn.partnerDisplayNameFor(authSession.uid)}",
                        idempotencyKey = "msg_${sentMsg.id}"
                    )?.onSuccess { updated ->
                        rewardsStore.syncFromRemoteWallet(updated)
                    }
                }
                .onFailure { err ->
                    rewardsStore.refundPointsLocally(messageCost)
                    _events.tryEmit(err.localizedMessage ?: "Failed to send message.")
                }
        }
    }

    fun sendNudge(text: String) {
        val conn = activeConnection.value ?: return
        val profile = (userProfileState.value as? UiState.Success)?.data ?: return
        val myName = profile.displayName.ifBlank { authSession.displayName ?: "Partner" }
        val targetUid = conn.partnerUidFor(authSession.uid)
        val cleanText = text.trim().ifBlank { "Sending you a warm CopuleConnect nudge!" }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repository.sendEvent(conn, myName, targetUid, "NUDGE", cleanText)
                    .onSuccess { sentEvt ->
                        chatStore.upsertEvents(conn.id, listOf(sentEvt))
                        _events.tryEmit("Nudge popup sent to ${conn.partnerDisplayNameFor(authSession.uid)}!")
                    }
                    .onFailure { _events.tryEmit(it.localizedMessage ?: "Failed to send nudge.") }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun triggerRingPartner(respectPartnerMode: Boolean = true) {
        if (_ringCooldownSeconds.value > 0 || _isOutgoingRinging.value) return
        val conn = activeConnection.value ?: return
        val profile = (userProfileState.value as? UiState.Success)?.data ?: return
        val partnerDisplay = conn.partnerDisplayNameFor(authSession.uid)
        val partner = partnerProfile.value
        val nowMs = System.currentTimeMillis()
        val clockOffset = LivePartnerStateHub.serverClockOffsetMs.value
        val isPartnerDisconnected = partner == null || partner.isNetworkDisconnected(
            nowMs,
            profile,
            clockOffset
        )
        if (isPartnerDisconnected) {
            SyncDiagnosticLog.record(
                component = SyncComponent.RELAY,
                eventType = SyncEventType.TELEMETRY_SYNC_FAILED,
                success = false,
                errorCategory = "PARTNER_DISCONNECTED",
                stage = "ring_start",
                detail = "ring blocked: reach=${partner?.networkReachability.orEmpty()}"
            )
            _ringStatusMessage.value = "Cannot ring $partnerDisplay while their network is disconnected."
            _events.tryEmit("$partnerDisplay's network is disconnected. Ring Partner requires an active connection.")
            return
        }
        val isDegraded = partner.isSyncDegraded(nowMs, profile, clockOffset)
        val myName = profile.displayName.ifBlank { authSession.displayName ?: "Partner" }
        val targetUid = conn.partnerUidFor(authSession.uid)
        viewModelScope.launch {
            _isOutgoingRinging.value = true
            _ringStatusMessage.value = when {
                isDegraded -> "Ringing $partnerDisplay (connection delayed — attempting delivery)..."
                respectPartnerMode -> "Ringing $partnerDisplay (respecting sound/DND mode)..."
                else -> "Ringing $partnerDisplay at full volume (max 2m)..."
            }
            repository.sendEvent(
                connection = conn,
                senderName = myName,
                targetUid = targetUid,
                eventType = "RING_START",
                payloadText = "$myName is ringing your phone!",
                respectDeviceMode = respectPartnerMode
            )
                .onSuccess { sentEvt ->
                    SyncDiagnosticLog.record(
                        component = SyncComponent.RELAY,
                        eventType = SyncEventType.TELEMETRY_SYNC_SUCCESS,
                        success = true,
                        stage = "ring_start",
                        detail = "ring_start dispatched degraded=$isDegraded"
                    )
                    chatStore.upsertEvents(conn.id, listOf(sentEvt))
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
                .onFailure { err ->
                    SyncDiagnosticLog.record(
                        component = SyncComponent.RELAY,
                        eventType = SyncEventType.TELEMETRY_SYNC_FAILED,
                        success = false,
                        errorCategory = SyncDiagnosticLog.classifyThrowable(err),
                        stage = "ring_start",
                        detail = "ring_start failed"
                    )
                    _isOutgoingRinging.value = false
                    _ringStatusMessage.value = null
                    _events.tryEmit(err.localizedMessage ?: "Failed to ring partner.")
                }
        }
    }

    fun stopOutgoingRing(statusMessage: String = "Ring stopped by you") {
        outgoingRingTimeoutJob?.cancel()
        val conn = activeConnection.value ?: return
        val profile = (userProfileState.value as? UiState.Success)?.data
        val myName = profile?.displayName?.ifBlank { authSession.displayName ?: "Partner" } ?: "Partner"
        val targetUid = conn.partnerUidFor(authSession.uid)
        _isOutgoingRinging.value = false
        _ringStatusMessage.value = statusMessage
        viewModelScope.launch {
            repository.sendEvent(conn, myName, targetUid, "RING_STOP", statusMessage)
                .onSuccess { sentEvt -> chatStore.upsertEvents(conn.id, listOf(sentEvt)) }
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

    private fun handleIncomingRingStopUi(evt: PartnerEvent) {
        outgoingRingTimeoutJob?.cancel()
        incomingRingTimeoutJob?.cancel()
        if (_isOutgoingRinging.value) {
            _isOutgoingRinging.value = false
            val partnerDisplayName = ((connectionsState.value as? UiState.Success)?.data
                ?.firstOrNull { it.id == evt.connectionId }
                ?.partnerDisplayNameFor(authSession.uid))
                ?: evt.senderName
            _ringStatusMessage.value = if (evt.payloadText.contains("2 min", ignoreCase = true)) {
                evt.payloadText
            } else {
                "Stopped by $partnerDisplayName"
            }
            startCooldownTimer()
        }
        LiveRingStateHub.clearIncomingRing()
    }

    fun stopIncomingRing(autoStopped: Boolean = false) {
        incomingRingTimeoutJob?.cancel()
        val evt = LiveRingStateHub.activeIncomingRing.value
        LiveRingStateHub.clearIncomingRing(evt?.id)
        notificationHelper.stopRingtoneAndVibrate()
        notificationHelper.cancelRingNotification()
        PartnerOverlayManager.dismissRingOverlay(appContext)
        if (evt != null) {
            HandledEventsTracker.markHandled(appContext, evt.id)
            val profile = (userProfileState.value as? UiState.Success)?.data
            val myName = profile?.displayName?.ifBlank { authSession.displayName ?: "Partner" } ?: "Partner"
            val reason = if (autoStopped) {
                "Ring stopped automatically (2 min limit)"
            } else {
                "Stopped by partner"
            }
            chatStore.markAllPendingRingsAcknowledged(evt.connectionId)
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

    fun toggleCallDetection(enabled: Boolean) {
        CallDetectionSyncHub.setEnabled(appContext, authSession.uid, enabled)
        if (!enabled) {
            callVibrationTimeoutJob?.cancel()
            notificationHelper.stopCallDetectionVibration()
            notificationHelper.cancelCallDetectionNotification()
        }
        _events.tryEmit(
            if (enabled) "Call Detection vibration enabled."
            else "Call Detection turned off."
        )
    }

    fun stopCallDetectionVibration() {
        callVibrationTimeoutJob?.cancel()
        CallDetectionSyncHub.markVibrationStopped()
        notificationHelper.stopCallDetectionVibration()
        notificationHelper.cancelCallDetectionNotification()
    }

    fun clearDetectedCallsHistory() {
        callVibrationTimeoutJob?.cancel()
        notificationHelper.stopCallDetectionVibration()
        notificationHelper.cancelCallDetectionNotification()
        CallDetectionSyncHub.clearHistory(appContext, authSession.uid)
        _events.tryEmit("Call detection history cleared.")
    }

    fun sendLinkOpener(rawUrl: String) {
        val normalized = notificationHelper.sanitizeAndNormalizeWebUrl(rawUrl)
        if (normalized == null) {
            _events.tryEmit("Please enter a valid web domain or https:// URL.")
            return
        }
        val conn = activeConnection.value ?: return
        val profile = (userProfileState.value as? UiState.Success)?.data ?: return
        val myName = profile.displayName.ifBlank { authSession.displayName ?: "Partner" }
        val targetUid = conn.partnerUidFor(authSession.uid)
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repository.sendEvent(conn, myName, targetUid, "OPEN_LINK", "Opening $normalized", url = normalized)
                    .onSuccess { sentEvt ->
                        chatStore.upsertEvents(conn.id, listOf(sentEvt))
                        _events.tryEmit("Link sent to open on ${conn.partnerDisplayNameFor(authSession.uid)}'s device!")
                    }
                    .onFailure { _events.tryEmit(it.localizedMessage ?: "Failed to send link.") }
            } finally {
                _isBusy.value = false
            }
        }
    }

    private suspend fun ensureProfileReadyForClaim(): UserProfile? {
        withTimeoutOrNull(profileEnsureJoinTimeoutMs) {
            profileEnsureJob?.join()
        }
        val existing = (userProfileState.value as? UiState.Success)?.data
        if (existing != null) return existing
        return withTimeoutOrNull(profileEnsureRetryTimeoutMs) {
            ensureProfileWithRetry(1)
        }
    }

    fun claimStarterPack() {
        if (_claimingRewardKey.value != null) return
        viewModelScope.launch {
            _claimingRewardKey.value = "starterClaimed"
            try {
                rewardsStore.ensureDailyFresh()
                val res = rewardsStore.claimMilestone(
                    claimField = "starterClaimed",
                    addedPoints = 60,
                    alreadyClaimedMessage = "Starter 2-day bonus already claimed."
                )
                if (res.isSuccess) {
                    walletRepo?.claimRewardTransaction(
                        uid = authSession.uid,
                        rewardKey = "STARTER_BUNDLE",
                        dayKey = "once",
                        coins = 60,
                        expiryDays = 2,
                        walletFlagField = "starterClaimed"
                    )?.onSuccess { updated -> rewardsStore.syncFromRemoteWallet(updated) }
                    _events.tryEmit("Claimed +60 Love Points (2 Days Free)!")
                } else {
                    _events.tryEmit(res.exceptionOrNull()?.localizedMessage ?: "Starter 2-day bonus already claimed.")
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
                val res = rewardsStore.claimMilestone(
                    claimField = "welcomeBonusClaimed",
                    addedPoints = 20,
                    alreadyClaimedMessage = "Welcome Bonus already claimed."
                )
                if (res.isSuccess) {
                    walletRepo?.claimRewardTransaction(
                        uid = authSession.uid,
                        rewardKey = "WELCOME_BONUS",
                        dayKey = "once",
                        coins = 20,
                        expiryDays = 7,
                        walletFlagField = "welcomeBonusClaimed"
                    )?.onSuccess { updated -> rewardsStore.syncFromRemoteWallet(updated) }
                    _events.tryEmit("Claimed +20 Love Points Welcome Bonus!")
                } else {
                    _events.tryEmit(res.exceptionOrNull()?.localizedMessage ?: "Welcome Bonus already claimed.")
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
                val res = rewardsStore.claimMilestone(
                    claimField = "newConnectionMilestoneClaimed",
                    addedPoints = 30,
                    alreadyClaimedMessage = "New Connection Milestone already claimed."
                )
                if (res.isSuccess) {
                    walletRepo?.claimRewardTransaction(
                        uid = authSession.uid,
                        rewardKey = "NEW_CONNECTION_MILESTONE",
                        dayKey = "once",
                        coins = 30,
                        expiryDays = 7,
                        walletFlagField = "newConnectionMilestoneClaimed"
                    )?.onSuccess { updated -> rewardsStore.syncFromRemoteWallet(updated) }
                    _events.tryEmit("Claimed +30 Love Points New Connection Milestone!")
                } else {
                    _events.tryEmit(res.exceptionOrNull()?.localizedMessage ?: "Failed to claim New Connection Milestone.")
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
                val res = rewardsStore.claimMilestone(
                    claimField = "connectPartnerMilestoneClaimed",
                    addedPoints = 10,
                    alreadyClaimedMessage = "Connect Partner Milestone already claimed."
                )
                if (res.isSuccess) {
                    walletRepo?.claimRewardTransaction(
                        uid = authSession.uid,
                        rewardKey = "CONNECT_PARTNER_MILESTONE",
                        dayKey = "once",
                        coins = 10,
                        expiryDays = 7,
                        walletFlagField = "connectPartnerMilestoneClaimed"
                    )?.onSuccess { updated -> rewardsStore.syncFromRemoteWallet(updated) }
                    _events.tryEmit("Claimed +10 Love Points Connect Partner Milestone!")
                } else {
                    _events.tryEmit(res.exceptionOrNull()?.localizedMessage ?: "Failed to claim Connect Partner Milestone.")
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
                val res = rewardsStore.claimDailyTask(task)
                if (res.isSuccess) {
                    val today = LocalRewardsStore.todayKey()
                    walletRepo?.claimRewardTransaction(
                        uid = authSession.uid,
                        rewardKey = task.name,
                        dayKey = today,
                        coins = task.rewardPoints,
                        expiryDays = 2,
                        walletFlagField = task.claimedField
                    )?.onSuccess { updated -> rewardsStore.syncFromRemoteWallet(updated) }
                    _events.tryEmit("Claimed +${task.rewardPoints} Love Points for ${task.title}!")
                } else {
                    _events.tryEmit(res.exceptionOrNull()?.localizedMessage ?: "Complete ${task.title} before claiming.")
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
            try {
                rewardsStore.incrementCounters(
                    appDeltaSec = appDeltaSec.coerceAtLeast(0),
                    fileDeltaSec = fileDeltaSec.coerceAtLeast(0),
                    msgDeltaSec = msgDeltaSec.coerceAtLeast(0)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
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
        adminLoginJob?.cancel()
        adminLoginJob = viewModelScope.launch {
            _isBusy.value = true
            try {
                val result = withTimeoutOrNull(20_000L) {
                    withContext(ioDispatcher) {
                        KeyAuthClient.login(appContext, username, password)
                    }
                }
                if (result == null) {
                    _events.tryEmit("KeyAuth verification timed out. Check your internet connection and try again.")
                } else {
                    result.onSuccess { authRes ->
                        _adminUnlocked.value = true
                        AppForegroundTracker.isAdminUnlocked = true
                        _adminKeyAuthUsername.value = authRes.username
                        if (startBackgroundService) {
                            PartnerSyncService.restoreLiveNotification(appContext)
                        }
                        withTimeoutOrNull(2_000L) {
                            rewardsStore.incrementCounters(adminDelta = 1)
                        }
                        _events.tryEmit("KeyAuth Admin verified (${authRes.username}). All features & unlimited connections unlocked.")
                        onSuccess()
                    }.onFailure { err ->
                        _events.tryEmit(err.localizedMessage ?: "Admin login failed.")
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _events.tryEmit(t.localizedMessage ?: "Admin login failed.")
            } finally {
                _isBusy.value = false
                adminLoginJob = null
            }
        }
    }

    fun lockAdmin() {
        adminLoginJob?.cancel()
        adminLoginJob = null
        _isBusy.value = false
        _adminUnlocked.value = false
        AppForegroundTracker.isAdminUnlocked = false
        _adminKeyAuthUsername.value = null
        if (startBackgroundService) {
            PartnerSyncService.refreshStatus(appContext)
        }
    }

    fun notifyMessage(msg: String) {
        _events.tryEmit(msg)
    }

    fun refreshCategoryTelemetry(category: String) {
        requestPartnerTelemetry(category, force = true)
        _events.tryEmit("Refreshing partner $category data...")
    }

    fun submitPaymentRequest(
        tier: SubscriptionTier,
        paymentMethod: String,
        transactionRef: String,
        senderPhone: String
    ) {
        val repo = walletRepo
        if (repo == null) {
            _events.tryEmit("Database unavailable.")
            return
        }
        val cleanMethod = paymentMethod.trim()
        if (cleanMethod != "bKash" && cleanMethod != "Nagad") {
            _events.tryEmit("Only bKash or Nagad Send Money is accepted.")
            return
        }
        val cleanRef = transactionRef.trim()
        if (cleanRef.isEmpty()) {
            _events.tryEmit("Please enter transaction ID / reference.")
            return
        }
        val cleanPhone = senderPhone.trim()
        if (cleanPhone.length < 6) {
            _events.tryEmit("Please enter your sender $cleanMethod phone number.")
            return
        }
        val profile = (userProfileState.value as? UiState.Success)?.data
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.submitPaymentRequest(
                    uid = authSession.uid,
                    userEmail = authSession.email ?: profile?.email.orEmpty(),
                    uidNumber = profile?.uidNumber,
                    tier = tier,
                    paymentMethod = cleanMethod,
                    transactionRef = cleanRef,
                    senderPhone = senderPhone
                ).onSuccess {
                    _events.tryEmit("Payment request submitted! Awaiting Super Admin verification.")
                }.onFailure {
                    _events.tryEmit(it.localizedMessage ?: "Failed to submit payment request.")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun dismissBanner(bannerId: String) {
        if (bannerId.isBlank()) return
        val next = _dismissedBannerIds.value + bannerId
        _dismissedBannerIds.value = next
        runCatching {
            bannerPrefs.edit().putStringSet("ids", next).apply()
        }
    }

    fun selectSupportTicket(ticketId: String?) {
        _selectedSupportTicketId.value = ticketId
    }

    fun submitSupportTicket(subject: String, message: String, category: String = "GENERAL") {
        val repo = walletRepo ?: return
        if (subject.trim().isEmpty() || message.trim().isEmpty()) {
            _events.tryEmit("Enter both subject and message.")
            return
        }
        val profile = (userProfileState.value as? UiState.Success)?.data
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.submitSupportTicket(
                    uid = authSession.uid,
                    userEmail = authSession.email ?: profile?.email.orEmpty(),
                    uidNumber = profile?.uidNumber,
                    subject = subject,
                    message = message,
                    category = category
                ).onSuccess { ticketId ->
                    _selectedSupportTicketId.value = ticketId
                    _events.tryEmit("Support ticket submitted!")
                }.onFailure {
                    _events.tryEmit(it.localizedMessage ?: "Failed to submit support ticket.")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun sendSupportTicketMessage(ticketId: String, message: String) {
        val repo = walletRepo ?: return
        if (ticketId.isBlank() || message.trim().isEmpty()) return
        val profile = (userProfileState.value as? UiState.Success)?.data
        val senderName = profile?.displayName?.ifBlank { authSession.displayName ?: "User" }
            ?: (authSession.displayName ?: "User")
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.sendUserSupportReply(
                    uid = authSession.uid,
                    senderName = senderName,
                    ticketId = ticketId,
                    message = message
                ).onSuccess {
                    _events.tryEmit("Reply sent to Super Admin Support.")
                }.onFailure {
                    _events.tryEmit(it.localizedMessage ?: "Failed to send support reply.")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun toggleSupportTicketClosed(ticketId: String, reopen: Boolean) {
        val repo = walletRepo ?: return
        if (ticketId.isBlank()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.closeOrReopenSupportTicket(
                    uid = authSession.uid,
                    ticketId = ticketId,
                    reopen = reopen
                ).onSuccess {
                    _events.tryEmit(if (reopen) "Ticket reopened." else "Ticket closed (retained 24h).")
                }.onFailure {
                    _events.tryEmit(it.localizedMessage ?: "Failed to update ticket status.")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun claimDynamicReward(rule: DynamicRewardRule) {
        val repo = walletRepo ?: return
        if (_claimingRewardKey.value != null) return
        val key = "dyn_${rule.rewardKey.ifBlank { rule.id }}"
        val dayKey = if (rule.repeatableDaily) LocalRewardsStore.todayKey() else "once"
        viewModelScope.launch {
            _claimingRewardKey.value = key
            try {
                repo.claimRewardTransaction(
                    uid = authSession.uid,
                    rewardKey = key,
                    dayKey = dayKey,
                    coins = rule.coins.coerceIn(1, 500),
                    expiryDays = rule.expiryDays.coerceIn(1, 365),
                    walletFlagField = null
                ).onSuccess { updated ->
                    rewardsStore.syncFromRemoteWallet(updated)
                    _events.tryEmit("Claimed +${rule.coins} Love Points (${rule.title})!")
                }.onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Reward already claimed.")
                }
            } finally {
                _claimingRewardKey.value = null
            }
        }
    }

    fun submitBugReport(title: String, description: String) {
        val repo = walletRepo ?: return
        val profile = (userProfileState.value as? UiState.Success)?.data
        viewModelScope.launch {
            _isBusy.value = true
            try {
                repo.submitBugReport(
                    uid = authSession.uid,
                    userEmail = authSession.email ?: profile?.email.orEmpty(),
                    uidNumber = profile?.uidNumber,
                    title = title,
                    description = description
                ).onSuccess {
                    _events.tryEmit("Bug report submitted to Super Admin Bug Fixer!")
                }.onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Failed to submit bug report.")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun markNotificationRead(notifId: String) {
        viewModelScope.launch {
            walletRepo?.markNotificationRead(notifId)
        }
    }

    fun refreshEmailVerificationStatus() {
        val user = Firebase.auth.currentUser ?: return
        viewModelScope.launch {
            runCatching { user.reload().await() }
            val verified = Firebase.auth.currentUser?.isEmailVerified == true
            _isEmailVerified.value = verified
            if (verified) {
                _events.tryEmit("Email verified successfully!")
            } else {
                _events.tryEmit("Email not verified yet. Open the link in your inbox or paste the code.")
            }
        }
    }

    fun sendEmailVerification() {
        val user = Firebase.auth.currentUser ?: run {
            _events.tryEmit("Not signed in.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                user.sendEmailVerification().await()
                _events.tryEmit("Verification link sent to ${user.email ?: "your email"}.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.tryEmit(e.localizedMessage ?: "Failed to send verification link.")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun verifyEmailWithCodeOrLink(rawInput: String) {
        val user = Firebase.auth.currentUser ?: run {
            _events.tryEmit("Not signed in.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val oobCode = extractEmailOobCode(rawInput)
                if (oobCode.isNotEmpty()) {
                    Firebase.auth.applyActionCode(oobCode).await()
                }
                user.reload().await()
                val verified = Firebase.auth.currentUser?.isEmailVerified == true
                _isEmailVerified.value = verified
                if (verified) {
                    _events.tryEmit("Email verified permanently!")
                } else {
                    _events.tryEmit("Still unverified. Click the email link or paste a valid oobCode / URL.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.tryEmit(e.localizedMessage ?: "Invalid or expired verification code.")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun updateMyProfileIdentity(
        newName: String,
        newAvatarBase64: String?,
        removePhoto: Boolean
    ) {
        val cleanName = newName.trim().take(80)
        if (cleanName.length < 2) {
            _events.tryEmit("Display name must be at least 2 characters.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val nowMs = System.currentTimeMillis()
                _localDisplayNameOverride.value = cleanName

                Firebase.auth.currentUser?.let { fbUser ->
                    runCatching {
                        fbUser.updateProfile(
                            userProfileChangeRequest { displayName = cleanName }
                        ).await()
                    }
                }

                if (removePhoto) {
                    rewardsStore.updateAvatar("", nowMs)
                    walletRepo?.updateWalletAvatar(authSession.uid, "", nowMs)
                } else if (newAvatarBase64 != null) {
                    rewardsStore.updateAvatar(newAvatarBase64, nowMs)
                    walletRepo?.updateWalletAvatar(authSession.uid, newAvatarBase64, nowMs)
                }

                repository.updateUserIdentity(authSession.uid, cleanName)
                    .onFailure { err ->
                        _events.tryEmit(err.localizedMessage ?: "Updated locally; server name sync pending.")
                    }

                // Push updated profile photo + displayName to ALL active connected partners immediately
                val hb = _localHeartbeat.value
                val presence = withContext(ioDispatcher) { collector.collectLivePresence() }
                val rewardsNow = rewardsStore.state.value
                val activeConns = (connectionsState.value as? UiState.Success)?.data
                    .orEmpty()
                    .filter { it.isActive() }
                val reachWire = withContext(ioDispatcher) { collector.assessNetwork().resolveReachabilityState().wireName }
                val nowSync = System.currentTimeMillis()
                val fgSyncedAt = SyncHealthTracker.getLastForegroundAppCollectedMs().takeIf { it > 0L } ?: nowSync
                for (conn in activeConns) {
                    runCatching {
                        repository.sendPresenceRelay(
                            connection = conn,
                            presence = presence,
                            deviceName = hb.deviceName,
                            deviceModel = hb.deviceModel,
                            androidVersion = hb.androidVersion,
                            totalScreenTimeMinutes = hb.totalScreenTimeMinutes,
                            usedAppsCount = hb.usedAppsCount,
                            permissionsMap = hb.permissionsGrantedMap,
                            rewards = rewardsNow,
                            displayName = cleanName,
                            networkReachability = reachWire,
                            lastForegroundAppSyncMillis = fgSyncedAt,
                            lastDeviceTelemetrySyncMillis = SyncHealthTracker.getLastTelemetrySyncedMs()
                        )
                    }
                }

                if (isSharingToPartner.value && startBackgroundService) {
                    runCatching { PartnerSyncService.restoreLiveNotification(appContext) }
                }
                _events.tryEmit("Profile updated and synced to partners!")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.tryEmit(e.localizedMessage ?: "Failed to update profile.")
            } finally {
                _isBusy.value = false
            }
        }
    }

    /**
     * Cleanly disconnects all active partner links owned or initiated by this user before signing out,
     * notifying partners and freeing connection code slots safely inside NonCancellable.
     */
    fun signOutCleanly(onComplete: () -> Unit) {
        val profile = (userProfileState.value as? UiState.Success)?.data
        val senderName = profile?.displayName?.ifBlank { authSession.displayName ?: "Partner" }
            ?: (authSession.displayName ?: "Partner")
        viewModelScope.launch {
            _isBusy.value = true
            try {
                withTimeoutOrNull(4_500L) {
                    repository.disconnectAllOnSignOut(senderName)
                }
            } finally {
                _isBusy.value = false
                onComplete()
            }
        }
    }
}
