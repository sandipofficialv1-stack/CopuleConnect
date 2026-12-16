package com.example.admin

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AdminAuditLogRecord
import com.example.data.AdminDeviceRecord
import com.example.data.AdminManagedUserRow
import com.example.data.AdminNotificationEvent
import com.example.data.AdminNotificationPrefs
import com.example.data.AdminRoleRecord
import com.example.data.AdminSessionRecord
import com.example.data.AppBannerRecord
import com.example.data.ApplicationSettingsConfig
import com.example.data.BackupRecord
import com.example.data.BugReportRecord
import com.example.data.DailyAnalyticsRecord
import com.example.data.DynamicRewardRule
import com.example.data.DynamicSubscriptionPackage
import com.example.data.ErrorLogRecord
import com.example.data.NotificationCampaign
import com.example.data.PartnerConnection
import com.example.data.PaymentRequestRecord
import com.example.data.RewardClaimRecord
import com.example.data.SupportTicketMessageRecord
import com.example.data.SupportTicketRecord
import com.example.data.UpcomingFeatureConfig
import com.example.data.UserActivityLogRecord
import com.example.data.UserModerationLogRecord
import com.example.data.UserProfile
import com.example.data.UserSubscriptionRecord
import com.example.data.WalletState
import com.example.data.WalletTransactionRecord
import com.example.device.CoupleConnectFcmManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

sealed interface SuperAdminAuthState {
    data object CheckingSession : SuperAdminAuthState
    data object NormalMode : SuperAdminAuthState
    data class SuperAdminActive(val session: SuperAdminPersistedSession) : SuperAdminAuthState
}

enum class AnalyticsRangeFilter(val label: String, val days: Int) {
    TODAY("Today", 1),
    SEVEN_DAYS("7d", 7),
    THIRTY_DAYS("30d", 30),
    NINETY_DAYS("90d", 90)
}

@OptIn(ExperimentalCoroutinesApi::class)
class SuperAdminViewModel internal constructor(
    private val appContext: Context,
    private val repository: SuperAdminRepository?,
    private val sessionStore: SecureAdminSessionStore,
    skipInitialServerVerification: Boolean = false
) : ViewModel() {

    constructor(
        db: FirebaseFirestore,
        appContext: Context,
        auth: FirebaseAuth = FirebaseAuth.getInstance()
    ) : this(
        appContext = appContext.applicationContext,
        repository = SuperAdminRepository(
            db = db,
            auth = auth,
            backendGateway = SparkDirectSuperAdminGateway(appContext.applicationContext, db, auth)
        ),
        sessionStore = SecureAdminSessionStore(appContext.applicationContext),
        skipInitialServerVerification = false
    )

    private val _authState = MutableStateFlow<SuperAdminAuthState>(
        if (skipInitialServerVerification) SuperAdminAuthState.NormalMode else SuperAdminAuthState.CheckingSession
    )
    val authState: StateFlow<SuperAdminAuthState> = _authState.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _loginError = MutableStateFlow<String?>(null)
    val loginError: StateFlow<String?> = _loginError.asStateFlow()

    private var loginJob: Job? = null

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val toastEvents = _toastEvents.asSharedFlow()

    private val _analyticsRange = MutableStateFlow(AnalyticsRangeFilter.SEVEN_DAYS)
    val analyticsRange: StateFlow<AnalyticsRangeFilter> = _analyticsRange.asStateFlow()

    private val _selectedTicketId = MutableStateFlow<String?>(null)
    val selectedTicketId: StateFlow<String?> = _selectedTicketId.asStateFlow()

    private val _pendingTargetId = MutableStateFlow<String?>(null)
    val pendingTargetId: StateFlow<String?> = _pendingTargetId.asStateFlow()

    private val activeSessionFlow: StateFlow<SuperAdminPersistedSession?> =
        authState.flatMapLatest { st ->
            flowOf((st as? SuperAdminAuthState.SuperAdminActive)?.session)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val users: StateFlow<List<UserProfile>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeUsers()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val wallets: StateFlow<List<WalletState>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeWallets()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val walletTransactions: StateFlow<List<WalletTransactionRecord>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeWalletTransactions()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val userSubscriptions: StateFlow<List<UserSubscriptionRecord>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeUserSubscriptions()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val connections: StateFlow<List<PartnerConnection>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeConnections()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val managedUsers: StateFlow<List<AdminManagedUserRow>> = combine(
        users,
        wallets,
        userSubscriptions,
        connections
    ) { userList, walletList, subsList, connList ->
        val walletMap = walletList.associateBy { it.userId.ifBlank { it.id } }
        val activeSubMap = subsList.filter { it.status == "ACTIVE" }.associateBy { it.userId }
        userList.map { user ->
            val uid = user.userId.ifBlank { user.id }
            val activeConns = connList.count { it.isActive() && uid in it.memberUids }
            AdminManagedUserRow(
                user = user,
                wallet = walletMap[uid],
                activeSubscription = activeSubMap[uid],
                activeConnectionCount = activeConns
            )
        }.sortedByDescending { it.user.uidNumber ?: 0L }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val paymentRequests: StateFlow<List<PaymentRequestRecord>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observePaymentRequests()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rewards: StateFlow<List<DynamicRewardRule>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeDynamicRewards()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rewardClaims: StateFlow<List<RewardClaimRecord>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeRewardClaims()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val packages: StateFlow<List<DynamicSubscriptionPackage>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeDynamicPackages()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val appBanners: StateFlow<List<AppBannerRecord>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeAppBanners()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val campaigns: StateFlow<List<NotificationCampaign>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeCampaigns()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val appSettings: StateFlow<ApplicationSettingsConfig> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(ApplicationSettingsConfig()) else repository.observeApplicationSettings()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ApplicationSettingsConfig())

    val upcomingFeatures: StateFlow<List<UpcomingFeatureConfig>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeUpcomingFeatures()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val supportTickets: StateFlow<List<SupportTicketRecord>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeSupportTickets()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val selectedTicketMessages: StateFlow<List<SupportTicketMessageRecord>> = combine(
        activeSessionFlow,
        _selectedTicketId
    ) { sess, ticketId -> sess to ticketId }.flatMapLatest { (sess, ticketId) ->
        if (sess == null || repository == null || ticketId.isNullOrBlank()) flowOf(emptyList())
        else repository.observeTicketMessages(ticketId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val bugReports: StateFlow<List<BugReportRecord>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeBugReports()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val adminNotifications: StateFlow<List<AdminNotificationEvent>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeAdminNotifications()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val unreadAdminNotificationCount: StateFlow<Int> = adminNotifications.map { list ->
        list.count { !it.read }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val adminNotificationPrefs: StateFlow<AdminNotificationPrefs> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(AdminNotificationPrefs())
        else repository.observeAdminNotificationPrefs(sess.adminUid)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AdminNotificationPrefs())

    val adminRoles: StateFlow<List<AdminRoleRecord>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeAdminRoles()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val adminDevices: StateFlow<List<AdminDeviceRecord>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeAdminDevices()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val adminSessions: StateFlow<List<AdminSessionRecord>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeAdminSessions()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val moderationLogs: StateFlow<List<UserModerationLogRecord>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeModerationLogs()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val userActivityLogs: StateFlow<List<UserActivityLogRecord>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeUserActivityLogs()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val backupRecords: StateFlow<List<BackupRecord>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeBackupRecords()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val errorLogs: StateFlow<List<ErrorLogRecord>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeErrorLogs()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val auditLogs: StateFlow<List<AdminAuditLogRecord>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeAuditLogs()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dailyAnalytics: StateFlow<List<DailyAnalyticsRecord>> = activeSessionFlow.flatMapLatest { sess ->
        if (sess == null || repository == null) flowOf(emptyList()) else repository.observeDailyAnalytics()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        if (!skipInitialServerVerification) {
            verifyPersistedSessionOnLaunch()
            observeLiveAdminNotificationsForDeviceTray()
        }
    }

    private fun observeLiveAdminNotificationsForDeviceTray() {
        val repo = repository ?: return
        viewModelScope.launch {
            var seededSessionId: String? = null
            val seenIds = HashSet<String>()
            activeSessionFlow.flatMapLatest { sess ->
                if (sess == null) {
                    seededSessionId = null
                    seenIds.clear()
                    flowOf(null to emptyList<AdminNotificationEvent>())
                } else {
                    repo.observeAdminNotifications().map { list -> sess.sessionId to list }
                }
            }.collect { (sessionId, events) ->
                if (sessionId == null) return@collect
                if (seededSessionId != sessionId) {
                    seededSessionId = sessionId
                    seenIds.clear()
                    events.forEach { if (it.id.isNotBlank()) seenIds.add(it.id) }
                    return@collect
                }
                val prefs = adminNotificationPrefs.value
                val nowMs = System.currentTimeMillis()
                events.forEach { ev ->
                    if (ev.id.isBlank() || !seenIds.add(ev.id) || ev.read) return@forEach
                    val categoryEnabled = when (ev.category.uppercase()) {
                        "PAYMENTS" -> prefs.payments
                        "WALLET" -> prefs.wallet
                        "SUBSCRIPTIONS" -> prefs.subscriptions
                        "SUPPORT" -> prefs.support
                        "USERS" -> prefs.users
                        else -> prefs.system
                    }
                    if (!categoryEnabled) return@forEach
                    val freshEnough = ev.id.startsWith("test_") ||
                        ev.createdAtMillis <= 0L ||
                        (nowMs - ev.createdAtMillis) <= 300_000L
                    if (!freshEnough) return@forEach

                    CoupleConnectFcmManager.showSystemNotification(
                        context = appContext,
                        notificationId = ev.id.hashCode(),
                        channelId = CoupleConnectFcmManager.CHANNEL_ADMIN_ALERTS,
                        title = ev.title.ifBlank { "Super Admin Alert" },
                        body = ev.body.ifBlank { "New Super Admin activity recorded." },
                        publicTitle = "CoupleConnect Admin Notice",
                        publicBody = "New administrative activity requires your review.",
                        lockScreenSafe = prefs.lockScreenSafe,
                        adminSection = ev.adminSection.ifBlank { "ADMIN_NOTIFICATIONS" },
                        adminTargetId = ev.targetId.ifBlank { null },
                        highPriority = ev.priority != "NORMAL"
                    )
                }
            }
        }
    }

    fun verifyPersistedSessionOnLaunch() {
        viewModelScope.launch {
            val saved = sessionStore.loadSession()
            if (saved == null ||
                saved.sessionToken.isBlank() ||
                saved.expiresAtMillis <= System.currentTimeMillis() ||
                repository == null
            ) {
                sessionStore.clearSession()
                _authState.value = SuperAdminAuthState.NormalMode
                return@launch
            }
            val verifiedResult = withTimeoutOrNull(10_000L) {
                repository.verifyActiveServerSession(appContext, saved)
            }
            val verifiedSession = verifiedResult?.getOrNull()
            if (verifiedSession != null && verifiedSession.adminUid == saved.adminUid) {
                sessionStore.saveSession(verifiedSession)
                _authState.value = SuperAdminAuthState.SuperAdminActive(verifiedSession)
            } else {
                sessionStore.clearSession()
                _authState.value = SuperAdminAuthState.NormalMode
            }
        }
    }

    internal fun setTestSessionActive(session: SuperAdminPersistedSession?) {
        _authState.value = if (session == null) {
            SuperAdminAuthState.NormalMode
        } else {
            SuperAdminAuthState.SuperAdminActive(session)
        }
    }

    fun loginSuperAdmin(licenseKey: String, onSuccess: () -> Unit = {}) {
        val repo = repository
        if (repo == null) {
            _loginError.value = "Super Admin repository unavailable."
            return
        }
        if (licenseKey.isBlank()) {
            _loginError.value = "Enter your KeyAuth License Key."
            return
        }
        loginJob?.cancel()
        loginJob = viewModelScope.launch {
            _isBusy.value = true
            _loginError.value = null
            try {
                val result = withTimeoutOrNull(25_000L) {
                    repo.loginSuperAdmin(appContext, licenseKey)
                }
                if (result == null) {
                    _loginError.value = "Verification timed out. Check your internet connection and try again."
                } else {
                    result
                        .onSuccess { sess ->
                            sessionStore.saveSession(sess)
                            _authState.value = SuperAdminAuthState.SuperAdminActive(sess)
                            onSuccess()
                        }
                        .onFailure { err ->
                            _loginError.value = err.localizedMessage ?: "Super Admin verification failed."
                        }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _loginError.value = t.localizedMessage ?: "Super Admin verification failed."
            } finally {
                _isBusy.value = false
                loginJob = null
            }
        }
    }

    fun cancelLoginAttempt() {
        loginJob?.cancel()
        loginJob = null
        _isBusy.value = false
    }

    fun clearLoginError() {
        _loginError.value = null
    }

    fun logoutSuperAdmin() {
        val current = (_authState.value as? SuperAdminAuthState.SuperAdminActive)?.session
        viewModelScope.launch {
            _isBusy.value = true
            try {
                if (current != null && repository != null) {
                    withTimeoutOrNull(4_000L) {
                        repository.logoutSuperAdmin(
                            context = appContext,
                            sessionId = current.sessionId,
                            adminUid = current.adminUid,
                            adminUsername = current.keyAuthUsername
                        )
                    }
                }
            } finally {
                sessionStore.clearSession()
                _authState.value = SuperAdminAuthState.NormalMode
                _isBusy.value = false
            }
        }
    }

    fun setAnalyticsRange(range: AnalyticsRangeFilter) {
        _analyticsRange.value = range
    }

    fun selectTicket(ticketId: String?) {
        _selectedTicketId.value = ticketId
    }

    fun setPendingTargetId(targetId: String?) {
        _pendingTargetId.value = targetId
    }

    fun emitFeedback(message: String) {
        _toastEvents.tryEmit(message)
    }

    private inline fun withActiveAdmin(crossinline block: suspend (SuperAdminPersistedSession, SuperAdminRepository) -> Unit) {
        val sess = (_authState.value as? SuperAdminAuthState.SuperAdminActive)?.session ?: return
        val repo = repository ?: return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                block(sess, repo)
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun setAdminRole(targetUid: String, makeSuperAdmin: Boolean) = withActiveAdmin { sess, repo ->
        repo.setAdminRole(targetUid, makeSuperAdmin, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit(if (makeSuperAdmin) "Granted Super Admin to $targetUid" else "Revoked Super Admin from $targetUid") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to update admin role.") }
    }

    fun setUserModeration(targetUid: String, newStatus: String, durationHours: Double, reason: String) = withActiveAdmin { sess, repo ->
        repo.setUserModerationWithDuration(sess.sessionId, targetUid, newStatus, durationHours, reason, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Updated user status to $newStatus") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Moderation update failed.") }
    }

    fun separateWalletAction(targetUid: String, actionType: String, amount: Int, validityDays: Int, reason: String) = withActiveAdmin { sess, repo ->
        repo.separateWalletAction(sess.sessionId, targetUid, actionType, amount, validityDays, reason, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Wallet $actionType applied: balance=${it.balance} LP") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Wallet action failed.") }
    }

    fun manageUserMembership(
        targetUid: String,
        action: String,
        packageId: String,
        tierName: String,
        durationDays: Int,
        bonusCoins: Int,
        subscriptionId: String = "",
        reason: String = ""
    ) = withActiveAdmin { sess, repo ->
        repo.manageUserMembership(sess.sessionId, targetUid, action, packageId, tierName, durationDays, bonusCoins, subscriptionId, reason)
            .onSuccess { _toastEvents.tryEmit("Membership $action complete for $targetUid") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Membership update failed.") }
    }

    fun approvePayment(req: PaymentRequestRecord, note: String) = withActiveAdmin { sess, repo ->
        repo.approvePaymentRequest(req, note, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Approved payment ${req.transactionRef}") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Approval failed.") }
    }

    fun rejectPayment(req: PaymentRequestRecord, note: String) = withActiveAdmin { sess, repo ->
        repo.rejectPaymentRequest(req, note, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Rejected payment ${req.transactionRef}") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Rejection failed.") }
    }

    fun upsertReward(rule: DynamicRewardRule) = withActiveAdmin { sess, repo ->
        repo.upsertRewardRule(rule, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Saved reward ${rule.title}") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to save reward.") }
    }

    fun deleteReward(docId: String) = withActiveAdmin { sess, repo ->
        repo.deleteRewardRule(docId, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Deleted reward rule.") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to delete reward.") }
    }

    fun upsertPackage(pkg: DynamicSubscriptionPackage) = withActiveAdmin { sess, repo ->
        repo.upsertSubscriptionPackage(pkg, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Saved package ${pkg.name}") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to save package.") }
    }

    fun deletePackage(docId: String) = withActiveAdmin { sess, repo ->
        repo.deleteSubscriptionPackage(docId, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Deleted package.") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to delete package.") }
    }

    fun upsertBanner(banner: AppBannerRecord) = withActiveAdmin { sess, repo ->
        repo.upsertAppBanner(banner, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Saved banner ${banner.title}") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to save banner.") }
    }

    fun deleteBanner(docId: String) = withActiveAdmin { sess, repo ->
        repo.deleteAppBanner(docId, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Deleted banner.") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to delete banner.") }
    }

    fun sendNotificationCampaign(title: String, body: String, targetMode: String, targetUid: String?) = withActiveAdmin { sess, repo ->
        val allIds = users.value.map { it.userId.ifBlank { it.id } }.filter { it.isNotBlank() }
        repo.sendNotificationCampaign(title, body, targetMode, targetUid, allIds, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Notification campaign dispatched!") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Notification send failed.") }
    }

    fun forceDisconnect(conn: PartnerConnection) = withActiveAdmin { sess, repo ->
        repo.adminForceDisconnect(conn, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Force-disconnected ${conn.ownerCode}") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Force disconnect failed.") }
    }

    fun resetCodeLock(code: String) = withActiveAdmin { sess, repo ->
        repo.adminResetCodeLock(code, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Reset active lock for $code") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to reset code lock.") }
    }

    fun saveAppSettings(settings: ApplicationSettingsConfig) = withActiveAdmin { sess, repo ->
        repo.saveApplicationSettings(settings, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Saved global application settings.") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to save settings.") }
    }

    fun upsertUpcomingFeature(feature: UpcomingFeatureConfig) = withActiveAdmin { sess, repo ->
        repo.upsertUpcomingFeature(feature, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Saved upcoming feature: ${feature.title}") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to save feature.") }
    }

    fun deleteUpcomingFeature(docId: String) = withActiveAdmin { sess, repo ->
        repo.deleteUpcomingFeature(docId, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Deleted upcoming feature.") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to delete feature.") }
    }

    fun sendAdminTicketMessage(ticket: SupportTicketRecord, newStatus: String, reply: String) = withActiveAdmin { sess, repo ->
        repo.sendAdminTicketMessage(sess.sessionId, ticket, newStatus, reply, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Ticket message sent ($newStatus).") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to send ticket reply.") }
    }

    fun updateTicketLifecycle(ticketId: String, status: String) = withActiveAdmin { sess, repo ->
        repo.updateTicketLifecycle(sess.sessionId, ticketId, status, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Ticket status set to $status") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to update ticket status.") }
    }

    fun markAdminNotificationRead(eventId: String) = withActiveAdmin { _, repo ->
        repo.markAdminNotificationRead(eventId)
    }

    fun markAllAdminNotificationsRead() = withActiveAdmin { _, repo ->
        val unreadIds = adminNotifications.value.filter { !it.read }.map { it.id }
        if (unreadIds.isNotEmpty()) {
            repo.markAllAdminNotificationsRead(unreadIds)
                .onSuccess { _toastEvents.tryEmit("Marked ${unreadIds.size} alerts as read.") }
        }
    }

    fun saveAdminNotificationPrefs(prefs: AdminNotificationPrefs) = withActiveAdmin { sess, repo ->
        repo.saveAdminNotificationPrefs(prefs, sess.adminUid)
            .onSuccess { _toastEvents.tryEmit("Saved notification preferences.") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to save preferences.") }
    }

    fun sendTestAdminNotification() = withActiveAdmin { sess, repo ->
        repo.sendTestAdminNotification(sess.sessionId, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Test Super Admin alert posted & triggered.") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Test alert failed.") }
    }

    fun triggerBackupSnapshot(notes: String) = withActiveAdmin { sess, repo ->
        repo.triggerBackupSnapshot(sess.sessionId, notes, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Backup snapshot recorded.") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Backup failed.") }
    }

    fun syncGithubVersionConfig() = withActiveAdmin { sess, repo ->
        repo.syncGithubVersionConfig(sess.sessionId)
            .onSuccess { (ver, _) -> _toastEvents.tryEmit("Synced GitHub config (latest v$ver)") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "GitHub version sync failed.") }
    }

    fun revokeAdminSession(sessionId: String) = withActiveAdmin { sess, repo ->
        repo.revokeAdminSession(sessionId, sess.adminUid, sess.keyAuthUsername)
            .onSuccess {
                _toastEvents.tryEmit("Session revoked.")
                if (sessionId == sess.sessionId) {
                    sessionStore.clearSession()
                    _authState.value = SuperAdminAuthState.NormalMode
                }
            }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to revoke session.") }
    }

    fun sendUserUpdateNotification(targetUid: String) = withActiveAdmin { sess, repo ->
        val targetVersion = "v" + appSettings.value.latestVersion.ifBlank { "3.5.3" }
        repo.sendUserUpdateNotification(targetUid, targetVersion, sess.adminUid, sess.keyAuthUsername)
            .onSuccess { _toastEvents.tryEmit("Update alert ($targetVersion) sent to user!") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to send update alert.") }
    }

    fun updateBugReport(
        bug: BugReportRecord,
        newStatus: String,
        adminNote: String,
        grantCoins: Int
    ) = withActiveAdmin { sess, repo ->
        repo.updateBugReportAndReward(bug, newStatus, adminNote, grantCoins, sess.adminUid, sess.keyAuthUsername)
            .onSuccess {
                val rewardSuffix = if (grantCoins > 0) " (+$grantCoins LP)" else ""
                _toastEvents.tryEmit("Bug report updated ($newStatus)$rewardSuffix")
            }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to update bug report.") }
    }

    fun refreshDailyAnalytics() = withActiveAdmin { sess, repo ->
        repo.computeAndSaveDailyAnalytics(
            users = users.value,
            wallets = wallets.value,
            connections = connections.value,
            payments = paymentRequests.value,
            adminUid = sess.adminUid,
            adminUsername = sess.keyAuthUsername
        )
            .onSuccess { _toastEvents.tryEmit("Analytics snapshot refreshed.") }
            .onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Failed to refresh analytics.") }
    }

    fun buildSummaryJsonReport(): String {
        val root = JSONObject()
        root.put("generatedAtMillis", System.currentTimeMillis())
        root.put("totalUsers", users.value.size)
        root.put("activeConnections", connections.value.count { it.isActive() })
        root.put("totalCoins", wallets.value.sumOf { it.balance.toLong() })
        root.put("pendingPayments", paymentRequests.value.count { it.status == "PENDING" })
        root.put("approvedRevenueBdt", paymentRequests.value.filter { it.status == "APPROVED" }.sumOf { it.amountBdt })
        val auditArr = JSONArray()
        auditLogs.value.take(30).forEach { log ->
            auditArr.put(
                JSONObject().apply {
                    put("action", log.action)
                    put("admin", log.adminUsername)
                    put("target", "${log.targetType}:${log.targetId}")
                    put("summary", log.summary)
                }
            )
        }
        root.put("recentAuditLogs", auditArr)
        return root.toString(2)
    }
}
