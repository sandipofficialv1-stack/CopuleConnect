package com.example.admin

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import com.example.data.AdminAuditLogRecord
import com.example.data.AdminDeviceRecord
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
import com.example.update.AppUpdateManager
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class SuperAdminRepository internal constructor(
    private val db: FirebaseFirestore?,
    private val auth: com.google.firebase.auth.FirebaseAuth?,
    private val backendGateway: SuperAdminBackendGateway,
    private val callerAuthProvider: suspend () -> Result<String>,
    private val idTokenProvider: suspend () -> Result<String>
) {
    constructor(
        db: FirebaseFirestore,
        auth: com.google.firebase.auth.FirebaseAuth = com.google.firebase.auth.FirebaseAuth.getInstance(),
        backendGateway: SuperAdminBackendGateway = FirebaseFunctionsSuperAdminGateway(
            FirebaseFunctionsSuperAdminGateway.DEFAULT_PROJECT_ID
        )
    ) : this(
        db = db,
        auth = auth,
        backendGateway = backendGateway,
        callerAuthProvider = {
            val user = auth.currentUser
            if (user == null || user.uid.isBlank()) {
                Result.failure(IllegalStateException("Google / Firebase authentication required first."))
            } else {
                Result.success(user.uid)
            }
        },
        idTokenProvider = {
            val user = auth.currentUser
            if (user == null || user.uid.isBlank()) {
                Result.failure(IllegalStateException("Google / Firebase authentication required first."))
            } else {
                runCatching {
                    user.getIdToken(false).await().token.orEmpty()
                }.mapCatching { tok ->
                    if (tok.isBlank()) throw IllegalStateException("Failed to acquire Firebase ID token.")
                    tok
                }
            }
        }
    )

    private val requiredDb: FirebaseFirestore
        get() = requireNotNull(db) { "FirebaseFirestore instance required." }

    private val usersCol get() = requiredDb.collection("users")
    private val walletsCol get() = requiredDb.collection("wallets")
    private val walletTxCol get() = requiredDb.collection("walletTransactions")
    private val userSubsCol get() = requiredDb.collection("userSubscriptions")
    private val connectionsCol get() = requiredDb.collection("connections")
    private val codesCol get() = requiredDb.collection("connectionCodes")
    private val rewardsCol get() = requiredDb.collection("rewards")
    private val rewardClaimsCol get() = requiredDb.collection("rewardClaims")
    private val packagesCol get() = requiredDb.collection("subscriptionPackages")
    private val paymentRequestsCol get() = requiredDb.collection("paymentRequests")
    private val campaignsCol get() = requiredDb.collection("notificationCampaigns")
    private val userNotifsCol get() = requiredDb.collection("userNotifications")
    private val appSettingsDoc get() = requiredDb.collection("applicationSettings").document("global")
    private val upcomingCol get() = requiredDb.collection("upcomingFeatures")
    private val bannersCol get() = requiredDb.collection("appBanners")
    private val supportCol get() = requiredDb.collection("supportTickets")
    private val bugReportsCol get() = requiredDb.collection("bugReports")
    private val errorLogsCol get() = requiredDb.collection("errorLogs")
    private val adminRolesCol get() = requiredDb.collection("adminRoles")
    private val adminSessionsCol get() = requiredDb.collection("adminSessions")
    private val adminDevicesCol get() = requiredDb.collection("adminDevices")
    private val adminNotifsCol get() = requiredDb.collection("adminNotifications")
    private val adminNotifPrefsCol get() = requiredDb.collection("adminNotificationPrefs")
    private val moderationLogsCol get() = requiredDb.collection("userModerationLogs")
    private val activityLogsCol get() = requiredDb.collection("userActivityLogs")
    private val backupsCol get() = requiredDb.collection("backupRecords")
    private val auditLogsCol get() = requiredDb.collection("adminAuditLogs")
    private val analyticsDailyCol get() = requiredDb.collection("analyticsDaily")

    @SuppressLint("HardwareIds")
    private fun deviceFingerprint(context: Context): String {
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val raw = "cc:$androidId:${Build.MANUFACTURER}:${Build.MODEL}:${Build.DEVICE}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    /**
     * Fail-closed server-verified Super Admin login.
     * NEVER bypasses server KeyAuth or adminRoles verification.
     */
    suspend fun loginSuperAdmin(
        context: Context,
        licenseKey: String
    ): Result<SuperAdminPersistedSession> {
        callerAuthProvider().getOrElse { return Result.failure(it) }
        val cleanKey = licenseKey.trim()
        if (cleanKey.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter your KeyAuth license key."))
        }
        val idToken = if (backendGateway is SparkDirectSuperAdminGateway) {
            ""
        } else {
            idTokenProvider().getOrElse { return Result.failure(it) }
        }
        val hwid = deviceFingerprint(context)

        val result = backendGateway.verifyKeyAuthAndIssueSession(
            idToken = idToken,
            licenseKey = cleanKey,
            hwid = hwid
        )
        result.onSuccess { session ->
            val fireDb = db
            if (fireDb != null) {
                auxiliaryScope.launch {
                    runCatching {
                        CoupleConnectFcmManager.registerSuperAdminDevice(
                            context = context.applicationContext,
                            db = fireDb,
                            adminUid = session.adminUid,
                            sessionId = session.sessionId
                        )
                    }
                }
            }
        }
        return result
    }

    suspend fun verifyActiveServerSession(
        context: Context,
        persisted: SuperAdminPersistedSession
    ): Result<SuperAdminPersistedSession> {
        val currentUid = callerAuthProvider().getOrNull()
        if (currentUid == null || currentUid != persisted.adminUid) {
            return Result.failure(IllegalStateException("Signed-in user does not match persisted Super Admin session."))
        }
        val idToken = if (backendGateway is SparkDirectSuperAdminGateway) {
            ""
        } else {
            idTokenProvider().getOrElse { return Result.failure(it) }
        }
        val hwid = deviceFingerprint(context)
        val result = backendGateway.verifyPersistedSession(
            idToken = idToken,
            session = persisted,
            hwid = hwid
        )
        result.onSuccess { verified ->
            val fireDb = db
            if (fireDb != null) {
                auxiliaryScope.launch {
                    runCatching {
                        CoupleConnectFcmManager.registerSuperAdminDevice(
                            context = context.applicationContext,
                            db = fireDb,
                            adminUid = verified.adminUid,
                            sessionId = verified.sessionId
                        )
                    }
                }
            }
        }
        return result
    }

    private val auxiliaryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun logoutSuperAdmin(
        context: Context,
        sessionId: String?,
        adminUid: String,
        adminUsername: String
    ): Result<Unit> = runCatching {
        val fireDb = db
        if (fireDb != null) {
            CoupleConnectFcmManager.deactivateSuperAdminDevice(context, fireDb)
        }
        val idToken = if (backendGateway is SparkDirectSuperAdminGateway) "" else idTokenProvider().getOrNull()
        if (!sessionId.isNullOrBlank() && (backendGateway is SparkDirectSuperAdminGateway || !idToken.isNullOrBlank())) {
            backendGateway.logoutOrRevokeSession(idToken ?: "", sessionId)
        } else if (fireDb != null && !sessionId.isNullOrBlank()) {
            adminSessionsCol.document(sessionId).set(
                mapOf("status" to "REVOKED", "updatedAt" to FieldValue.serverTimestamp()),
                SetOptions.merge()
            ).await()
        }
        if (fireDb != null) {
            writeAuditLog(
                adminUid = adminUid,
                adminUsername = adminUsername,
                action = "SUPER_ADMIN_LOGOUT",
                targetType = "adminSessions",
                targetId = sessionId ?: "none",
                summary = "Explicit Super Admin logout"
            )
        }
    }

    private suspend fun tryCallableWith404Fallback(
        functionName: String,
        payload: JSONObject,
        fallbackBlock: suspend () -> Result<JSONObject>
    ): Result<JSONObject> {
        if (backendGateway is SparkDirectSuperAdminGateway) {
            return fallbackBlock()
        }
        val token = idTokenProvider().getOrNull()
        if (!token.isNullOrBlank()) {
            val remote = backendGateway.callAdminFunction(functionName, token, payload)
            if (remote.isSuccess) return remote
            val err = remote.exceptionOrNull()
            // Only fallback on 404 (not deployed yet), never bypass 401/403 authorization errors
            if (err is BackendHttpException && err.statusCode != 404) {
                return remote
            }
        }
        return fallbackBlock()
    }

    // --- Real-Time Observers ---

    fun observeUsers(limitCount: Long = 250L): Flow<List<UserProfile>> =
        observeQuery(usersCol.limit(limitCount)) { it.toObject(UserProfile::class.java) }

    fun observeWallets(limitCount: Long = 300L): Flow<List<WalletState>> =
        observeQuery(walletsCol.limit(limitCount)) { it.toObject(WalletState::class.java) }

    fun observeWalletTransactions(limitCount: Long = 150L): Flow<List<WalletTransactionRecord>> =
        observeQuery(walletTxCol.orderBy("createdAt", Query.Direction.DESCENDING).limit(limitCount)) {
            it.toObject(WalletTransactionRecord::class.java)
        }

    fun observeUserSubscriptions(limitCount: Long = 150L): Flow<List<UserSubscriptionRecord>> =
        observeQuery(userSubsCol.orderBy("updatedAt", Query.Direction.DESCENDING).limit(limitCount)) {
            it.toObject(UserSubscriptionRecord::class.java)
        }

    fun observeConnections(limitCount: Long = 250L): Flow<List<PartnerConnection>> =
        observeQuery(connectionsCol.limit(limitCount)) { it.toObject(PartnerConnection::class.java) }

    fun observePaymentRequests(limitCount: Long = 200L): Flow<List<PaymentRequestRecord>> =
        observeQuery(paymentRequestsCol.orderBy("createdAt", Query.Direction.DESCENDING).limit(limitCount)) {
            it.toObject(PaymentRequestRecord::class.java)
        }

    fun observeDynamicRewards(): Flow<List<DynamicRewardRule>> =
        observeQuery(rewardsCol.limit(100)) { it.toObject(DynamicRewardRule::class.java) }

    fun observeRewardClaims(limitCount: Long = 120L): Flow<List<RewardClaimRecord>> =
        observeQuery(rewardClaimsCol.orderBy("createdAt", Query.Direction.DESCENDING).limit(limitCount)) {
            it.toObject(RewardClaimRecord::class.java)
        }

    fun observeDynamicPackages(): Flow<List<DynamicSubscriptionPackage>> =
        observeQuery(packagesCol.orderBy("sortOrder", Query.Direction.ASCENDING)) {
            it.toObject(DynamicSubscriptionPackage::class.java)
        }

    fun observeAppBanners(): Flow<List<AppBannerRecord>> =
        observeQuery(bannersCol.orderBy("priority", Query.Direction.ASCENDING)) {
            it.toObject(AppBannerRecord::class.java)
        }

    fun observeCampaigns(limitCount: Long = 60L): Flow<List<NotificationCampaign>> =
        observeQuery(campaignsCol.orderBy("createdAt", Query.Direction.DESCENDING).limit(limitCount)) {
            it.toObject(NotificationCampaign::class.java)
        }

    fun observeApplicationSettings(): Flow<ApplicationSettingsConfig> = callbackFlow {
        val reg = appSettingsDoc.addSnapshotListener { snap, _ ->
            val cfg = snap?.toObject(ApplicationSettingsConfig::class.java)?.copy(id = snap.id)
                ?: ApplicationSettingsConfig()
            trySend(cfg)
        }
        awaitClose { reg.remove() }
    }

    fun observeUpcomingFeatures(): Flow<List<UpcomingFeatureConfig>> =
        observeQuery(upcomingCol.limit(80)) { it.toObject(UpcomingFeatureConfig::class.java) }

    fun observeSupportTickets(limitCount: Long = 120L): Flow<List<SupportTicketRecord>> =
        observeQuery(supportCol.orderBy("createdAt", Query.Direction.DESCENDING).limit(limitCount)) {
            it.toObject(SupportTicketRecord::class.java)
        }

    fun observeTicketMessages(ticketId: String): Flow<List<SupportTicketMessageRecord>> =
        observeQuery(
            supportCol.document(ticketId).collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .limit(200)
        ) { it.toObject(SupportTicketMessageRecord::class.java) }

    fun observeBugReports(limitCount: Long = 150L): Flow<List<BugReportRecord>> =
        observeQuery(bugReportsCol.orderBy("createdAt", Query.Direction.DESCENDING).limit(limitCount)) {
            it.toObject(BugReportRecord::class.java)
        }

    fun observeAdminNotifications(limitCount: Long = 150L): Flow<List<AdminNotificationEvent>> =
        observeQuery(adminNotifsCol.orderBy("createdAtMillis", Query.Direction.DESCENDING).limit(limitCount)) {
            it.toObject(AdminNotificationEvent::class.java)
        }

    fun observeAdminNotificationPrefs(adminUid: String): Flow<AdminNotificationPrefs> = callbackFlow {
        val reg = adminNotifPrefsCol.document(adminUid).addSnapshotListener { snap, _ ->
            val prefs = snap?.toObject(AdminNotificationPrefs::class.java)?.copy(id = snap.id)
                ?: AdminNotificationPrefs(id = adminUid)
            trySend(prefs)
        }
        awaitClose { reg.remove() }
    }

    fun observeAdminRoles(): Flow<List<AdminRoleRecord>> =
        observeQuery(adminRolesCol.limit(100)) { it.toObject(AdminRoleRecord::class.java) }

    fun observeAdminDevices(limitCount: Long = 60L): Flow<List<AdminDeviceRecord>> =
        observeQuery(adminDevicesCol.orderBy("updatedAt", Query.Direction.DESCENDING).limit(limitCount)) {
            it.toObject(AdminDeviceRecord::class.java)
        }

    fun observeAdminSessions(limitCount: Long = 50L): Flow<List<AdminSessionRecord>> =
        observeQuery(adminSessionsCol.orderBy("createdAt", Query.Direction.DESCENDING).limit(limitCount)) {
            it.toObject(AdminSessionRecord::class.java)
        }

    fun observeModerationLogs(limitCount: Long = 100L): Flow<List<UserModerationLogRecord>> =
        observeQuery(moderationLogsCol.orderBy("createdAt", Query.Direction.DESCENDING).limit(limitCount)) {
            it.toObject(UserModerationLogRecord::class.java)
        }

    fun observeUserActivityLogs(limitCount: Long = 150L): Flow<List<UserActivityLogRecord>> =
        observeQuery(activityLogsCol.orderBy("createdAt", Query.Direction.DESCENDING).limit(limitCount)) {
            it.toObject(UserActivityLogRecord::class.java)
        }

    fun observeBackupRecords(limitCount: Long = 40L): Flow<List<BackupRecord>> =
        observeQuery(backupsCol.orderBy("createdAtMillis", Query.Direction.DESCENDING).limit(limitCount)) {
            it.toObject(BackupRecord::class.java)
        }

    fun observeErrorLogs(limitCount: Long = 100L): Flow<List<ErrorLogRecord>> =
        observeQuery(errorLogsCol.orderBy("createdAt", Query.Direction.DESCENDING).limit(limitCount)) {
            it.toObject(ErrorLogRecord::class.java)
        }

    fun observeAuditLogs(limitCount: Long = 150L): Flow<List<AdminAuditLogRecord>> =
        observeQuery(auditLogsCol.orderBy("createdAt", Query.Direction.DESCENDING).limit(limitCount)) {
            it.toObject(AdminAuditLogRecord::class.java)
        }

    fun observeDailyAnalytics(limitCount: Long = 90L): Flow<List<DailyAnalyticsRecord>> =
        observeQuery(analyticsDailyCol.orderBy("dayKey", Query.Direction.ASCENDING).limit(limitCount)) {
            it.toObject(DailyAnalyticsRecord::class.java)
        }

    private inline fun <T> observeQuery(
        query: Query,
        crossinline mapper: (DocumentSnapshot) -> T?
    ): Flow<List<T>> = callbackFlow {
        val reg = query.addSnapshotListener { snap, _ ->
            if (snap == null) return@addSnapshotListener
            trySend(snap.documents.mapNotNull(mapper))
        }
        awaitClose { reg.remove() }
    }

    // --- Operations ---

    suspend fun setUserModerationWithDuration(
        sessionId: String,
        targetUid: String,
        newStatus: String,
        durationHours: Double,
        reason: String,
        adminUid: String,
        adminUsername: String
    ): Result<Unit> {
        val payload = JSONObject().apply {
            put("sessionId", sessionId)
            put("targetUid", targetUid)
            put("status", newStatus)
            put("durationHours", durationHours)
            put("reason", reason)
        }
        return tryCallableWith404Fallback("adminSetUserModeration", payload) {
            runCatching {
                val nowMs = System.currentTimeMillis()
                val banExpiresAtMillis = if (newStatus == "SUSPENDED" && durationHours > 0) {
                    nowMs + (durationHours * 3_600_000.0).toLong()
                } else 0L
                val cleanReason = if (newStatus == "ACTIVE") "" else reason.trim()
                val batch = requiredDb.batch()
                batch.set(
                    usersCol.document(targetUid),
                    mapOf(
                        "accountStatus" to newStatus,
                        "banReason" to cleanReason,
                        "banExpiresAtMillis" to banExpiresAtMillis,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                )
                batch.set(
                    walletsCol.document(targetUid),
                    mapOf("accountStatus" to newStatus, "updatedAt" to FieldValue.serverTimestamp()),
                    SetOptions.merge()
                )
                batch.set(
                    moderationLogsCol.document(),
                    mapOf(
                        "userId" to targetUid,
                        "adminUid" to adminUid,
                        "action" to newStatus,
                        "reason" to cleanReason.ifBlank { newStatus },
                        "durationHours" to durationHours,
                        "banExpiresAtMillis" to banExpiresAtMillis,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                val notifTitle = if (newStatus == "ACTIVE") {
                    "Account Reactivated"
                } else {
                    "Account Status: $newStatus"
                }
                val notifBody = if (newStatus == "ACTIVE") {
                    "Your CoupleConnect account status has been restored to ACTIVE."
                } else {
                    val durText = if (newStatus == "SUSPENDED" && durationHours > 0) " (${durationHours}h)" else ""
                    "Account $newStatus$durText: ${cleanReason.ifBlank { "Updated by Super Admin" }}"
                }
                batch.set(
                    userNotifsCol.document(),
                    mapOf(
                        "userId" to targetUid,
                        "title" to notifTitle,
                        "body" to notifBody,
                        "type" to "ACCOUNT",
                        "read" to false,
                        "readAtMillis" to 0L,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.commit().await()
                writeAuditLog(adminUid, adminUsername, "USER_MODERATION_$newStatus", "USER", targetUid, "status=$newStatus hours=$durationHours")
                JSONObject().put("status", newStatus)
            }
        }.map { }
    }

    suspend fun separateWalletAction(
        sessionId: String,
        targetUid: String,
        actionType: String, // CREDIT, DEBIT, GIFT
        amount: Int,
        validityDays: Int,
        reason: String,
        adminUid: String,
        adminUsername: String
    ): Result<WalletState> {
        val cleanAmount = amount.coerceAtLeast(1)
        val delta = if (actionType == "DEBIT") -cleanAmount else cleanAmount
        val payload = JSONObject().apply {
            put("sessionId", sessionId)
            put("targetUid", targetUid)
            put("actionType", actionType)
            put("amount", cleanAmount)
            put("delta", delta)
            if (validityDays > 0) put("validityDays", validityDays)
            put("reason", reason)
        }
        return tryCallableWith404Fallback("adminAdjustWallet", payload) {
            adjustUserWalletDirect(targetUid, delta, validityDays, actionType, reason, adminUid, adminUsername)
                .map { w ->
                    JSONObject().apply {
                        put("balance", w.balance)
                        put("lovePointsExpiresAtMillis", w.lovePointsExpiresAtMillis)
                    }
                }
        }.mapCatching { obj ->
            WalletState(
                userId = targetUid,
                balance = obj.optInt("balance", 0),
                lovePointsExpiresAtMillis = obj.optLong("lovePointsExpiresAtMillis", 0L)
            )
        }
    }

    private suspend fun adjustUserWalletDirect(
        targetUid: String,
        coinDelta: Int,
        extraValidityDays: Int,
        actionType: String,
        reason: String,
        adminUid: String,
        adminUsername: String
    ): Result<WalletState> = runCatching {
        val now = System.currentTimeMillis()
        val updated = requiredDb.runTransaction { tx ->
            val wRef = walletsCol.document(targetUid)
            val snap = tx.get(wRef)
            val current = if (snap.exists()) {
                snap.toObject(WalletState::class.java)?.copy(id = snap.id) ?: WalletState(userId = targetUid)
            } else {
                WalletState(userId = targetUid)
            }
            val newBalance = (current.balance + coinDelta).coerceAtLeast(0)
            val actualDebit = (current.balance - newBalance).coerceAtLeast(0)
            val baseExp = if (current.lovePointsExpiresAtMillis > now) current.lovePointsExpiresAtMillis else now
            val newExp = when {
                coinDelta < 0 -> com.example.data.deductExpiryMillisForCoins(
                    currentExpiryMillis = current.lovePointsExpiresAtMillis,
                    coinsDeducted = actualDebit,
                    newBalance = newBalance,
                    nowMillis = now
                )
                extraValidityDays > 0 && coinDelta > 0 -> baseExp + extraValidityDays * 86_400_000L
                coinDelta > 0 -> baseExp + 7 * 86_400_000L
                else -> current.lovePointsExpiresAtMillis
            }
            tx.set(
                wRef,
                mapOf(
                    "userId" to targetUid,
                    "balance" to newBalance,
                    "lovePointsExpiresAtMillis" to newExp,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            )
            val appliedDelta = newBalance - current.balance
            val cleanReason = reason.ifBlank { "$actionType by $adminUsername" }
            tx.set(
                walletTxCol.document(),
                mapOf(
                    "userId" to targetUid,
                    "delta" to appliedDelta,
                    "balanceBefore" to current.balance,
                    "balanceAfter" to newBalance,
                    "source" to "SUPER_ADMIN_$actionType",
                    "reason" to cleanReason,
                    "idempotencyKey" to "admin_${targetUid}_${now}",
                    "adminId" to adminUid,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            val walletTitle = when (actionType.uppercase()) {
                "DEBIT" -> "Love Points Deducted (${appliedDelta} LP)"
                "GIFT" -> "Love Points Gift (+${appliedDelta} LP)"
                else -> "Love Points Credited (+${appliedDelta} LP)"
            }
            tx.set(
                userNotifsCol.document(),
                mapOf(
                    "userId" to targetUid,
                    "title" to walletTitle,
                    "body" to "$cleanReason • New balance: $newBalance LP",
                    "type" to "WALLET",
                    "read" to false,
                    "readAtMillis" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            current.copy(balance = newBalance, lovePointsExpiresAtMillis = newExp)
        }.await()
        writeAuditLog(adminUid, adminUsername, "WALLET_$actionType", "WALLET", targetUid, "delta=$coinDelta days=$extraValidityDays $reason")
        updated
    }

    suspend fun manageUserMembership(
        sessionId: String,
        targetUid: String,
        action: String, // GIFT, EXTEND, REVOKE, ACTIVATE
        packageId: String,
        tierName: String,
        durationDays: Int,
        bonusCoins: Int,
        subscriptionId: String = "",
        reason: String = ""
    ): Result<Unit> {
        val payload = JSONObject().apply {
            put("sessionId", sessionId)
            put("targetUid", targetUid)
            put("action", action)
            put("packageId", packageId)
            put("tierName", tierName)
            put("durationDays", durationDays)
            put("bonusCoins", bonusCoins)
            put("subscriptionId", subscriptionId)
            put("reason", reason)
        }
        return tryCallableWith404Fallback("adminManageMembership", payload) {
            runCatching {
                val now = System.currentTimeMillis()
                val adminUid = callerAuthProvider().getOrNull().orEmpty()
                if (action == "REVOKE") {
                    val activeSubs = userSubsCol.whereEqualTo("userId", targetUid).whereEqualTo("status", "ACTIVE").get().await()
                    val batch = requiredDb.batch()
                    activeSubs.documents.forEach { doc ->
                        batch.set(doc.reference, mapOf("status" to "REVOKED", "updatedAt" to FieldValue.serverTimestamp()), SetOptions.merge())
                    }
                    batch.set(walletsCol.document(targetUid), mapOf("lovePointsExpiresAtMillis" to 0L, "updatedAt" to FieldValue.serverTimestamp()), SetOptions.merge())
                    batch.set(
                        userNotifsCol.document(),
                        mapOf(
                            "userId" to targetUid,
                            "title" to "Membership Revoked",
                            "body" to reason.ifBlank { "Your active subscription membership was revoked by Super Admin." },
                            "type" to "SUBSCRIPTION",
                            "read" to false,
                            "readAtMillis" to 0L,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    batch.commit().await()
                } else {
                    requiredDb.runTransaction { tx ->
                        val wRef = walletsCol.document(targetUid)
                        val wSnap = tx.get(wRef)
                        val prevBal = (wSnap.getLong("balance") ?: 0L).toInt()
                        val prevExp = wSnap.getLong("lovePointsExpiresAtMillis") ?: 0L
                        val baseExp = if (action == "EXTEND" && prevExp > now) prevExp else now
                        val nextExp = baseExp + durationDays.coerceAtLeast(1) * 86_400_000L
                        val nextBal = prevBal + bonusCoins.coerceAtLeast(0)
                        tx.set(wRef, mapOf("userId" to targetUid, "balance" to nextBal, "lovePointsExpiresAtMillis" to nextExp, "updatedAt" to FieldValue.serverTimestamp()), SetOptions.merge())
                        val docRef = if (subscriptionId.isNotBlank()) userSubsCol.document(subscriptionId) else userSubsCol.document("${targetUid}_admin_$now")
                        tx.set(docRef, mapOf(
                            "userId" to targetUid,
                            "packageId" to packageId,
                            "tierName" to tierName,
                            "status" to "ACTIVE",
                            "grantedByAdmin" to adminUid,
                            "startsAtMillis" to now,
                            "expiresAtMillis" to nextExp,
                            "lovePointsGranted" to bonusCoins,
                            "updatedAt" to FieldValue.serverTimestamp()
                        ), SetOptions.merge())
                        tx.set(
                            userNotifsCol.document(),
                            mapOf(
                                "userId" to targetUid,
                                "title" to "Premium Active: $tierName",
                                "body" to "Membership $action (${durationDays.coerceAtLeast(1)}d, +${bonusCoins.coerceAtLeast(0)} LP) is now active on your profile!",
                                "type" to "SUBSCRIPTION",
                                "read" to false,
                                "readAtMillis" to 0L,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }.await()
                }
                writeAuditLog(adminUid, adminUid, "MEMBERSHIP_$action", "SUBSCRIPTION", targetUid, "$tierName (${durationDays}d)")
                JSONObject().put("status", action)
            }
        }.map { }
    }

    suspend fun approvePaymentRequest(
        req: PaymentRequestRecord,
        note: String,
        adminUid: String,
        adminUsername: String
    ): Result<Unit> = runCatching {
        val now = System.currentTimeMillis()
        requiredDb.runTransaction { tx ->
            val pRef = paymentRequestsCol.document(req.id)
            val pSnap = tx.get(pRef)
            val currentStatus = pSnap.getString("status") ?: "PENDING"
            if (currentStatus != "PENDING") {
                throw IllegalStateException("Payment request already processed ($currentStatus).")
            }
            val wRef = walletsCol.document(req.userId)
            val wSnap = tx.get(wRef)
            val prevBalance = (wSnap.getLong("balance") ?: 0L).toInt()
            val prevExp = wSnap.getLong("lovePointsExpiresAtMillis") ?: 0L
            val newBalance = prevBalance + req.lovePoints.coerceAtLeast(0)
            val baseExp = if (prevExp > now) prevExp else now
            val newExp = baseExp + req.durationDays.coerceAtLeast(1) * 86_400_000L

            tx.update(
                pRef,
                mapOf(
                    "status" to "APPROVED",
                    "reviewedBy" to adminUid,
                    "adminNote" to note.trim(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            tx.set(
                wRef,
                mapOf(
                    "userId" to req.userId,
                    "balance" to newBalance,
                    "lovePointsExpiresAtMillis" to newExp,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            )
            tx.set(
                userSubsCol.document("${req.userId}_${req.id}"),
                mapOf(
                    "userId" to req.userId,
                    "packageId" to req.packageId,
                    "tierName" to req.tierName,
                    "status" to "ACTIVE",
                    "paymentRequestId" to req.id,
                    "startsAtMillis" to now,
                    "expiresAtMillis" to newExp,
                    "lovePointsGranted" to req.lovePoints,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            tx.set(
                walletTxCol.document("pay_${req.id}"),
                mapOf(
                    "userId" to req.userId,
                    "delta" to req.lovePoints,
                    "balanceBefore" to prevBalance,
                    "balanceAfter" to newBalance,
                    "source" to "PAYMENT_APPROVED",
                    "reason" to "${req.tierName} approved (${req.paymentMethod} ${req.transactionRef})",
                    "idempotencyKey" to "pay_${req.id}",
                    "adminId" to adminUid,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            tx.set(
                userNotifsCol.document(),
                mapOf(
                    "userId" to req.userId,
                    "title" to "Payment Approved: ${req.tierName}",
                    "body" to "Your ${req.paymentMethod} payment (${req.transactionRef}) was approved! +${req.lovePoints} Love Points added.",
                    "type" to "PAYMENT",
                    "read" to false,
                    "readAtMillis" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }.await()

        writeAuditLog(adminUid, adminUsername, "PAYMENT_APPROVE", "PAYMENT", req.id, "Approved ${req.tierName} for ${req.userId}")
    }

    suspend fun rejectPaymentRequest(
        req: PaymentRequestRecord,
        note: String,
        adminUid: String,
        adminUsername: String
    ): Result<Unit> = runCatching {
        val reason = note.trim().ifBlank { "Transaction verification failed" }
        val batch = requiredDb.batch()
        batch.update(
            paymentRequestsCol.document(req.id),
            mapOf(
                "status" to "REJECTED",
                "reviewedBy" to adminUid,
                "adminNote" to reason,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        batch.set(
            userNotifsCol.document(),
            mapOf(
                "userId" to req.userId,
                "title" to "Payment Rejected: ${req.tierName}",
                "body" to "Your payment (${req.transactionRef}) was rejected: $reason",
                "type" to "PAYMENT",
                "read" to false,
                "readAtMillis" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        batch.commit().await()
        writeAuditLog(adminUid, adminUsername, "PAYMENT_REJECT", "PAYMENT", req.id, "Rejected ${req.id}: $reason")
    }

    suspend fun upsertRewardRule(
        rule: DynamicRewardRule,
        adminUid: String,
        adminUsername: String
    ): Result<Unit> = runCatching {
        val docId = rule.id.ifBlank { rule.rewardKey.ifBlank { UUID.randomUUID().toString() } }
        rewardsCol.document(docId).set(
            mapOf(
                "rewardKey" to rule.rewardKey.ifBlank { docId },
                "title" to rule.title.trim(),
                "description" to rule.description.trim(),
                "coins" to rule.coins.coerceIn(1, 5000),
                "expiryDays" to rule.expiryDays.coerceIn(1, 365),
                "active" to rule.active,
                "repeatableDaily" to rule.repeatableDaily,
                "targetRequirement" to rule.targetRequirement.coerceAtLeast(1),
                "updatedAt" to FieldValue.serverTimestamp()
            ),
            SetOptions.merge()
        ).await()
        writeAuditLog(adminUid, adminUsername, "REWARD_UPSERT", "REWARD", docId, "${rule.title} (+${rule.coins} LP)")
    }

    suspend fun deleteRewardRule(docId: String, adminUid: String, adminUsername: String): Result<Unit> = runCatching {
        rewardsCol.document(docId).delete().await()
        writeAuditLog(adminUid, adminUsername, "REWARD_DELETE", "REWARD", docId, "Deleted reward rule $docId")
    }

    suspend fun upsertSubscriptionPackage(
        pkg: DynamicSubscriptionPackage,
        adminUid: String,
        adminUsername: String
    ): Result<Unit> = runCatching {
        val docId = pkg.id.ifBlank { "${pkg.name.lowercase().replace(Regex("[^a-z0-9]+"), "_")}_${UUID.randomUUID().toString().take(6)}" }
        packagesCol.document(docId).set(
            mapOf(
                "name" to pkg.name.trim(),
                "durationLabel" to pkg.durationLabel.trim(),
                "durationDays" to pkg.durationDays.coerceAtLeast(1),
                "lovePoints" to pkg.lovePoints.coerceAtLeast(1),
                "priceBdt" to pkg.priceBdt,
                "priceText" to pkg.priceText.trim(),
                "fileManagerIncluded" to pkg.fileManagerIncluded,
                "adminLoginsLabel" to pkg.adminLoginsLabel.trim(),
                "goldAccent" to pkg.goldAccent,
                "active" to pkg.active,
                "sortOrder" to pkg.sortOrder,
                "updatedAt" to FieldValue.serverTimestamp()
            ),
            SetOptions.merge()
        ).await()
        writeAuditLog(adminUid, adminUsername, "PACKAGE_UPSERT", "PACKAGE", docId, "${pkg.name} ${pkg.priceText}")
    }

    suspend fun deleteSubscriptionPackage(docId: String, adminUid: String, adminUsername: String): Result<Unit> = runCatching {
        packagesCol.document(docId).delete().await()
        writeAuditLog(adminUid, adminUsername, "PACKAGE_DELETE", "PACKAGE", docId, "Deleted package $docId")
    }

    suspend fun upsertAppBanner(banner: AppBannerRecord, adminUid: String, adminUsername: String): Result<Unit> = runCatching {
        val docId = banner.id.ifBlank { "banner_${UUID.randomUUID().toString().replace("-", "").take(12)}" }
        bannersCol.document(docId).set(
            mapOf(
                "placement" to banner.placement,
                "title" to banner.title.trim(),
                "message" to banner.message.trim(),
                "badgeText" to banner.badgeText.trim(),
                "ctaText" to banner.ctaText.trim(),
                "ctaUrl" to banner.ctaUrl.trim(),
                "imageUrl" to banner.imageUrl.trim(),
                "priority" to banner.priority,
                "sortOrder" to banner.priority,
                "startsAtMillis" to banner.startsAtMillis,
                "expiresAtMillis" to banner.expiresAtMillis,
                "dismissible" to banner.dismissible,
                "active" to banner.active,
                "updatedAt" to FieldValue.serverTimestamp()
            ),
            SetOptions.merge()
        ).await()
        writeAuditLog(adminUid, adminUsername, "BANNER_UPSERT", "BANNER", docId, "[${banner.placement}] ${banner.title}")
    }

    suspend fun deleteAppBanner(docId: String, adminUid: String, adminUsername: String): Result<Unit> = runCatching {
        bannersCol.document(docId).delete().await()
        writeAuditLog(adminUid, adminUsername, "BANNER_DELETE", "BANNER", docId, "Deleted banner $docId")
    }

    suspend fun sendNotificationCampaign(
        title: String,
        body: String,
        targetMode: String,
        targetUid: String?,
        allUserIds: List<String>,
        adminUid: String,
        adminUsername: String
    ): Result<Unit> = runCatching {
        val campaignRef = campaignsCol.document()
        campaignRef.set(
            mapOf(
                "title" to title.trim(),
                "body" to body.trim(),
                "targetMode" to targetMode,
                "targetUid" to targetUid?.trim(),
                "type" to "BROADCAST",
                "createdBy" to adminUid,
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()

        val recipients = if (targetMode == "SINGLE_USER" && !targetUid.isNullOrBlank()) {
            listOf(targetUid.trim())
        } else {
            allUserIds.distinct()
        }

        recipients.chunked(400).forEach { chunk ->
            val batch = requiredDb.batch()
            chunk.forEach { recipientUid ->
                batch.set(
                    userNotifsCol.document(),
                    mapOf(
                        "userId" to recipientUid,
                        "campaignId" to campaignRef.id,
                        "title" to title.trim(),
                        "body" to body.trim(),
                        "type" to "ADMIN_CAMPAIGN",
                        "read" to false,
                        "readAtMillis" to 0L,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
        }

        writeAuditLog(adminUid, adminUsername, "NOTIFICATION_SEND", "CAMPAIGN", campaignRef.id, "mode=$targetMode count=${recipients.size}")
    }

    suspend fun adminForceDisconnect(conn: PartnerConnection, adminUid: String, adminUsername: String): Result<Unit> = runCatching {
        val batch = requiredDb.batch()
        batch.set(
            connectionsCol.document(conn.id),
            mapOf("status" to "DISCONNECTED", "adminOverride" to true, "updatedAt" to FieldValue.serverTimestamp()),
            SetOptions.merge()
        )
        if (conn.ownerCode.isNotBlank()) {
            batch.set(
                codesCol.document(conn.ownerCode),
                mapOf(
                    "activeOwnerCount" to 0,
                    "activeOwnerInitiatorUid" to null,
                    "activeConnectionId" to null,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            )
        }
        batch.commit().await()
        writeAuditLog(adminUid, adminUsername, "CONNECTION_FORCE_DISCONNECT", "CONNECTION", conn.id, "Disconnected ${conn.ownerCode}")
    }

    suspend fun adminResetCodeLock(rawCode: String, adminUid: String, adminUsername: String): Result<Unit> = runCatching {
        val trimmed = rawCode.trim()
        val cleanCode = if (trimmed.startsWith("cc-", ignoreCase = true)) {
            "CC-" + trimmed.substring(3)
        } else {
            trimmed
        }
        codesCol.document(cleanCode).set(
            mapOf(
                "activeOwnerCount" to 0,
                "activeOwnerInitiatorUid" to null,
                "activeConnectionId" to null,
                "updatedAt" to FieldValue.serverTimestamp()
            ),
            SetOptions.merge()
        ).await()
        writeAuditLog(adminUid, adminUsername, "CODE_LOCK_RESET", "CODE", cleanCode, "Cleared active lock on $cleanCode")
    }

    suspend fun saveApplicationSettings(
        settings: ApplicationSettingsConfig,
        adminUid: String,
        adminUsername: String
    ): Result<Unit> = runCatching {
        appSettingsDoc.set(
            mapOf(
                "maintenanceMode" to settings.maintenanceMode,
                "maintenanceMessage" to settings.maintenanceMessage.trim(),
                "maintenanceStartsAtMillis" to settings.maintenanceStartsAtMillis,
                "maintenanceEndsAtMillis" to settings.maintenanceEndsAtMillis,
                "maintenanceDurationText" to settings.maintenanceDurationText.trim(),
                "minSupportedVersion" to settings.minSupportedVersion.trim(),
                "recommendedVersion" to settings.recommendedVersion.trim(),
                "latestVersion" to settings.latestVersion.trim(),
                "latestApkUrl" to settings.latestApkUrl.trim(),
                "mandatoryUpdate" to settings.mandatoryUpdate,
                "githubVersionSyncEnabled" to settings.githubVersionSyncEnabled,
                "releaseNotes" to settings.releaseNotes.trim(),
                "announcementEnabled" to settings.announcementEnabled,
                "announcementTitle" to settings.announcementTitle.trim(),
                "announcementMessage" to settings.announcementMessage.trim(),
                "bugFinderRewardText" to settings.bugFinderRewardText.trim(),
                "bugFinderRewardCoins" to settings.bugFinderRewardCoins.coerceIn(0, 5000),
                "walletRewardsEnabled" to settings.walletRewardsEnabled,
                "fileTransferEnabled" to settings.fileTransferEnabled,
                "ringPartnerEnabled" to settings.ringPartnerEnabled,
                "bkashNumber" to settings.bkashNumber.trim(),
                "nagadNumber" to settings.nagadNumber.trim(),
                "paymentInstructions" to settings.paymentInstructions.trim(),
                "updatedBy" to adminUid,
                "updatedAt" to FieldValue.serverTimestamp()
            ),
            SetOptions.merge()
        ).await()
        writeAuditLog(adminUid, adminUsername, "APP_SETTINGS_UPDATE", "SETTINGS", "global", "maint=${settings.maintenanceMode} min=${settings.minSupportedVersion} latest=${settings.latestVersion}")
    }

    suspend fun upsertUpcomingFeature(feature: UpcomingFeatureConfig, adminUid: String, adminUsername: String): Result<Unit> = runCatching {
        val docId = feature.id.ifBlank { UUID.randomUUID().toString() }
        upcomingCol.document(docId).set(
            mapOf(
                "title" to feature.title.trim(),
                "description" to feature.description.trim(),
                "targetVersion" to feature.targetVersion.trim(),
                "visibility" to feature.visibility,
                "enabled" to feature.enabled,
                "updatedAt" to FieldValue.serverTimestamp()
            ),
            SetOptions.merge()
        ).await()
        writeAuditLog(adminUid, adminUsername, "UPCOMING_FEATURE_UPSERT", "FEATURE", docId, feature.title)
    }

    suspend fun deleteUpcomingFeature(docId: String, adminUid: String, adminUsername: String): Result<Unit> = runCatching {
        upcomingCol.document(docId).delete().await()
        writeAuditLog(adminUid, adminUsername, "UPCOMING_FEATURE_DELETE", "FEATURE", docId, "Deleted upcoming feature $docId")
    }

    suspend fun sendAdminTicketMessage(
        sessionId: String,
        ticket: SupportTicketRecord,
        newStatus: String,
        reply: String,
        adminUid: String,
        adminUsername: String
    ): Result<Unit> {
        val cleanReply = reply.trim()
        if (cleanReply.isEmpty()) return Result.failure(IllegalArgumentException("Reply text cannot be blank."))
        val payload = JSONObject().apply {
            put("sessionId", sessionId)
            put("ticketId", ticket.id)
            put("message", cleanReply)
            put("status", newStatus)
        }
        return tryCallableWith404Fallback("adminReplySupportTicket", payload) {
            runCatching {
                val nowMs = System.currentTimeMillis()
                val expiresAtMillis = if (newStatus == "RESOLVED" || newStatus == "CLOSED") nowMs + 86_400_000L else 0L
                val batch = requiredDb.batch()
                val tRef = supportCol.document(ticket.id)
                batch.set(
                    tRef.collection("messages").document(),
                    mapOf(
                        "senderUid" to adminUid,
                        "senderRole" to "SUPER_ADMIN",
                        "senderName" to "CoupleConnect Support",
                        "text" to cleanReply,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(
                    tRef,
                    mapOf(
                        "status" to newStatus,
                        "adminReply" to cleanReply,
                        "lastSenderRole" to "SUPER_ADMIN",
                        "expiresAtMillis" to expiresAtMillis,
                        "closedAtMillis" to if (newStatus == "CLOSED") nowMs else 0L,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                )
                batch.set(
                    userNotifsCol.document(),
                    mapOf(
                        "userId" to ticket.userId,
                        "title" to "Support Reply: ${ticket.subject}",
                        "body" to cleanReply.take(180),
                        "type" to "SUPPORT",
                        "read" to false,
                        "readAtMillis" to 0L,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.commit().await()
                writeAuditLog(adminUid, adminUsername, "SUPPORT_REPLY", "TICKET", ticket.id, "status=$newStatus")
                JSONObject().put("status", newStatus)
            }
        }.map { }
    }

    suspend fun updateTicketLifecycle(
        sessionId: String,
        ticketId: String,
        status: String,
        adminUid: String,
        adminUsername: String
    ): Result<Unit> {
        val payload = JSONObject().apply {
            put("sessionId", sessionId)
            put("ticketId", ticketId)
            put("status", status)
        }
        return tryCallableWith404Fallback("adminUpdateTicketLifecycle", payload) {
            runCatching {
                val nowMs = System.currentTimeMillis()
                val exp = if (status == "RESOLVED" || status == "CLOSED") nowMs + 86_400_000L else 0L
                supportCol.document(ticketId).set(
                    mapOf(
                        "status" to status,
                        "expiresAtMillis" to exp,
                        "closedAtMillis" to if (status == "CLOSED") nowMs else 0L,
                        "reopenedAtMillis" to if (status == "OPEN") nowMs else 0L,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                ).await()
                writeAuditLog(adminUid, adminUsername, "SUPPORT_LIFECYCLE_$status", "TICKET", ticketId, "Set $status")
                JSONObject().put("status", status)
            }
        }.map { }
    }

    suspend fun markAdminNotificationRead(eventId: String): Result<Unit> = runCatching {
        adminNotifsCol.document(eventId).set(mapOf("read" to true, "updatedAt" to FieldValue.serverTimestamp()), SetOptions.merge()).await()
    }

    suspend fun markAllAdminNotificationsRead(unreadIds: List<String>): Result<Unit> = runCatching {
        unreadIds.chunked(400).forEach { chunk ->
            val batch = requiredDb.batch()
            chunk.forEach { id ->
                batch.set(adminNotifsCol.document(id), mapOf("read" to true), SetOptions.merge())
            }
            batch.commit().await()
        }
    }

    suspend fun saveAdminNotificationPrefs(prefs: AdminNotificationPrefs, adminUid: String): Result<Unit> = runCatching {
        adminNotifPrefsCol.document(adminUid).set(
            mapOf(
                "lockScreenSafe" to prefs.lockScreenSafe,
                "payments" to prefs.payments,
                "wallet" to prefs.wallet,
                "subscriptions" to prefs.subscriptions,
                "support" to prefs.support,
                "users" to prefs.users,
                "system" to prefs.system,
                "updatedAt" to FieldValue.serverTimestamp()
            ),
            SetOptions.merge()
        ).await()
    }

    suspend fun sendTestAdminNotification(
        sessionId: String,
        adminUid: String = "",
        adminUsername: String = "SuperAdmin"
    ): Result<Unit> {
        if (backendGateway is SparkDirectSuperAdminGateway) {
            return runCatching {
                val uid = callerAuthProvider().getOrThrow()
                val notifId = "test_${UUID.randomUUID().toString().replace("-", "").take(12)}"
                adminNotifsCol.document(notifId).set(
                    mapOf(
                        "category" to "SYSTEM",
                        "title" to "Super Admin Alert Verified",
                        "body" to "Live free Spark alert pipeline & lock-screen notification channel verified.",
                        "adminSection" to "ADMIN_NOTIFICATIONS",
                        "targetId" to sessionId,
                        "priority" to "HIGH",
                        "read" to false,
                        "createdAtMillis" to System.currentTimeMillis(),
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                writeAuditLog(
                    adminUid = adminUid.ifBlank { uid },
                    adminUsername = adminUsername,
                    action = "ADMIN_TEST_NOTIFICATION",
                    targetType = "adminNotifications",
                    targetId = notifId,
                    summary = "Sent Spark-direct Super Admin test alert"
                )
            }
        }
        val token = idTokenProvider().getOrElse { return Result.failure(it) }
        val payload = JSONObject().apply {
            put("sessionId", sessionId)
            put("title", "Super Admin Alert Verified")
            put("body", "Real-time FCM notification channel check succeeded.")
        }
        return backendGateway.callAdminFunction("adminSendTestNotification", token, payload).map { }
    }

    suspend fun triggerBackupSnapshot(sessionId: String, notes: String, adminUid: String, adminUsername: String): Result<Unit> {
        val payload = JSONObject().apply {
            put("sessionId", sessionId)
            put("notes", notes)
        }
        return tryCallableWith404Fallback("adminTriggerBackup", payload) {
            runCatching {
                val uC = usersCol.get().await().size().toLong()
                val wC = walletsCol.get().await().size().toLong()
                val cC = connectionsCol.get().await().size().toLong()
                val pC = paymentRequestsCol.get().await().size().toLong()
                val docRef = backupsCol.document()
                docRef.set(
                    mapOf(
                        "triggeredBy" to adminUid,
                        "status" to "COMPLETED",
                        "notes" to notes.ifBlank { "Manual backup snapshot" },
                        "counts" to mapOf("users" to uC, "wallets" to wC, "connections" to cC, "paymentRequests" to pC),
                        "createdAtMillis" to System.currentTimeMillis(),
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                writeAuditLog(adminUid, adminUsername, "BACKUP_SNAPSHOT_CREATED", "BACKUP", docRef.id, "Snapshot $uC users")
                JSONObject().put("backupId", docRef.id)
            }
        }.map { }
    }

    suspend fun syncGithubVersionConfig(sessionId: String): Result<Pair<String, String>> {
        if (backendGateway is SparkDirectSuperAdminGateway) {
            return runCatching {
                val uid = callerAuthProvider().getOrThrow()
                val (_, remoteLabel) = AppUpdateManager.fetchRemoteVersionComparison().getOrThrow()
                val cleanVer = remoteLabel.trim().removePrefix("v").removePrefix("V")
                val pkgInfo = AppUpdateManager.fetchUpdatePackageInfo(remoteLabel).getOrNull()
                val currentUrl = runCatching {
                    appSettingsDoc.get().await().getString("latestApkUrl").orEmpty()
                }.getOrDefault("")
                val resolvedUrl = pkgInfo?.directDownloadUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
                    ?: pkgInfo?.sourcePageUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
                    ?: currentUrl

                val updates = hashMapOf<String, Any>(
                    "latestVersion" to cleanVer,
                    "recommendedVersion" to cleanVer,
                    "updatedBy" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (resolvedUrl.startsWith("http", ignoreCase = true)) {
                    updates["latestApkUrl"] = resolvedUrl
                }
                appSettingsDoc.set(updates, SetOptions.merge()).await()
                writeAuditLog(uid, uid, "GITHUB_VERSION_SYNC", "SETTINGS", "global", "Synced v$cleanVer from GitHub")
                cleanVer to resolvedUrl
            }
        }
        val token = idTokenProvider().getOrElse { return Result.failure(it) }
        val payload = JSONObject().put("sessionId", sessionId)
        return backendGateway.callAdminFunction("adminSyncGithubUpdateConfig", token, payload).mapCatching { obj ->
            val ver = obj.optString("latestVersion")
            val apk = obj.optString("latestApkUrl")
            ver to apk
        }
    }

    suspend fun revokeAdminSession(sessionIdToRevoke: String, adminUid: String, adminUsername: String): Result<Unit> = runCatching {
        adminSessionsCol.document(sessionIdToRevoke).set(
            mapOf("status" to "REVOKED", "updatedAt" to FieldValue.serverTimestamp()),
            SetOptions.merge()
        ).await()
        writeAuditLog(adminUid, adminUsername, "SESSION_REVOKE", "SESSION", sessionIdToRevoke, "Revoked session $sessionIdToRevoke")
    }

    suspend fun setAdminRole(targetUid: String, makeSuperAdmin: Boolean, adminUid: String, adminUsername: String): Result<Unit> = runCatching {
        if (targetUid.isBlank()) throw IllegalArgumentException("Target UID cannot be blank.")
        val ref = adminRolesCol.document(targetUid.trim())
        if (makeSuperAdmin) {
            ref.set(
                mapOf(
                    "role" to "SUPER_ADMIN",
                    "active" to true,
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "grantedBy" to adminUid
                ),
                SetOptions.merge()
            ).await()
        } else {
            ref.set(
                mapOf(
                    "active" to false,
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "revokedBy" to adminUid
                ),
                SetOptions.merge()
            ).await()
        }
        writeAuditLog(adminUid, adminUsername, if (makeSuperAdmin) "GRANT_SUPER_ADMIN" else "REVOKE_SUPER_ADMIN", "adminRoles", targetUid, "active=$makeSuperAdmin")
    }

    suspend fun sendUserUpdateNotification(
        targetUid: String,
        targetVersion: String,
        adminUid: String,
        adminUsername: String
    ): Result<Unit> = runCatching {
        val cleanVer = targetVersion.trim().ifBlank { "latest" }
        userNotifsCol.document().set(
            mapOf(
                "userId" to targetUid,
                "title" to "App Update Available ($cleanVer)",
                "body" to "Super Admin recommends updating CopuleConnect to $cleanVer. Tap here or the top-right update icon to update now.",
                "type" to "APP_UPDATE",
                "read" to false,
                "readAtMillis" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        writeAuditLog(adminUid, adminUsername, "USER_UPDATE_ALERT", "USER", targetUid, "Sent update notification ($cleanVer)")
    }

    suspend fun updateBugReportAndReward(
        bug: BugReportRecord,
        newStatus: String,
        adminNote: String,
        grantCoins: Int,
        adminUid: String,
        adminUsername: String
    ): Result<Unit> = runCatching {
        val now = System.currentTimeMillis()
        val cleanStatus = newStatus.trim().uppercase(Locale.US).ifBlank { "IN_REVIEW" }
        val cleanNote = adminNote.trim()
        val cleanGrant = grantCoins.coerceIn(0, 5000)
        requiredDb.runTransaction { tx ->
            val bRef = bugReportsCol.document(bug.id)
            val bSnap = tx.get(bRef)
            val prevGranted = (bSnap.getLong("rewardCoinsGranted") ?: bug.rewardCoinsGranted.toLong()).toInt()
            val wRef = walletsCol.document(bug.userId)
            val wSnap = tx.get(wRef)
            val prevBal = (wSnap.getLong("balance") ?: 0L).toInt()
            val prevExp = wSnap.getLong("lovePointsExpiresAtMillis") ?: 0L

            tx.set(
                bRef,
                mapOf(
                    "status" to cleanStatus,
                    "adminNote" to cleanNote,
                    "reviewedBy" to adminUid,
                    "rewardCoinsGranted" to (prevGranted + cleanGrant),
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            )

            if (cleanGrant > 0) {
                val baseExp = if (prevExp > now) prevExp else now
                val newExp = baseExp + 7 * 86_400_000L
                val nextBal = prevBal + cleanGrant
                tx.set(
                    wRef,
                    mapOf(
                        "userId" to bug.userId,
                        "balance" to nextBal,
                        "lovePointsExpiresAtMillis" to newExp,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                )
                tx.set(
                    walletTxCol.document(),
                    mapOf(
                        "userId" to bug.userId,
                        "delta" to cleanGrant,
                        "balanceBefore" to prevBal,
                        "balanceAfter" to nextBal,
                        "source" to "BUG_REWARD",
                        "reason" to "Bug Fixer reward: ${bug.title}",
                        "idempotencyKey" to "bug_${bug.id}_$now",
                        "adminId" to adminUid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            val notifBody = buildString {
                if (cleanGrant > 0) append("+$cleanGrant Love Points rewarded! ")
                append(cleanNote.ifBlank { "Status updated to $cleanStatus." })
            }
            tx.set(
                userNotifsCol.document(),
                mapOf(
                    "userId" to bug.userId,
                    "title" to "Bug Fixer ($cleanStatus): ${bug.title}",
                    "body" to notifBody,
                    "type" to "BUG_FIXER",
                    "read" to false,
                    "readAtMillis" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }.await()
        writeAuditLog(adminUid, adminUsername, "BUG_REPORT_REVIEW", "BUG_REPORT", bug.id, "status=$cleanStatus grant=$cleanGrant")
    }

    suspend fun computeAndSaveDailyAnalytics(
        users: List<UserProfile>,
        wallets: List<WalletState>,
        connections: List<PartnerConnection>,
        payments: List<PaymentRequestRecord>,
        adminUid: String,
        adminUsername: String
    ): Result<Unit> = runCatching {
        val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        analyticsDailyCol.document(dayKey).set(
            mapOf(
                "dayKey" to dayKey,
                "totalUsers" to users.size.toLong(),
                "activeConnections" to connections.count { it.isActive() }.toLong(),
                "totalCoinsInCirculation" to wallets.sumOf { it.balance.toLong() },
                "pendingPayments" to payments.count { it.status == "PENDING" }.toLong(),
                "approvedRevenueBdt" to payments.filter { it.status == "APPROVED" }.sumOf { it.amountBdt },
                "updatedAt" to FieldValue.serverTimestamp()
            ),
            SetOptions.merge()
        ).await()
        writeAuditLog(adminUid, adminUsername, "ANALYTICS_SNAPSHOT", "ANALYTICS", dayKey, "Refreshed analytics for $dayKey")
    }

    private suspend fun writeAuditLog(
        adminUid: String,
        adminUsername: String,
        action: String,
        targetType: String,
        targetId: String,
        summary: String
    ) {
        runCatching {
            auditLogsCol.document().set(
                mapOf(
                    "adminUid" to adminUid,
                    "adminUsername" to adminUsername,
                    "action" to action,
                    "targetType" to targetType,
                    "targetId" to targetId,
                    "summary" to summary.take(240),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }
}
