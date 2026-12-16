package com.example.data

import com.example.BuildConfig
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * Manages authoritative Firestore wallets, immutable wallet transactions,
 * idempotent reward claims, atomic permanent numeric UID allocation,
 * manual subscription payment requests, global app settings, user notifications,
 * and support tickets.
 */
class WalletAndRewardsRepository(
    private val db: FirebaseFirestore,
    private val authProvider: () -> String?
) {
    private val alertScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Atomically assigns an immutable sequential numeric UID (starting from 100001)
     * to `/users/{uid}.uidNumber` + `/userUidRegistry/{uidNumber}` if not yet allocated.
     */
    suspend fun ensureNumericUid(uid: String, email: String?): Result<Long> {
        return try {
            val currentAuthUid = authProvider() ?: return Result.failure(IllegalStateException("Not signed in."))
            if (currentAuthUid != uid) return Result.failure(IllegalStateException("UID mismatch."))

            val userRef = db.collection("users").document(uid)
            val preSnap = withTimeout(6_000L) { userRef.get().await() }
            val existingNum = (preSnap.get("uidNumber") as? Number)?.toLong()
            if (existingNum != null && existingNum >= 100_000L) {
                return Result.success(existingNum)
            }

            val counterRef = db.collection("uidCounters").document("users")
            val allocated = withTimeout(8_000L) {
                db.runTransaction { tx ->
                    val userSnap = tx.get(userRef)
                    val already = (userSnap.get("uidNumber") as? Number)?.toLong()
                    if (already != null && already >= 100_000L) {
                        return@runTransaction already
                    }
                    val counterSnap = tx.get(counterRef)
                    val nextNum = if (counterSnap.exists()) {
                        ((counterSnap.get("nextUid") as? Number)?.toLong() ?: 100_000L) + 1L
                    } else {
                        100_001L
                    }
                    val registryRef = db.collection("userUidRegistry").document(nextNum.toString())
                    val regSnap = tx.get(registryRef)
                    if (regSnap.exists() && regSnap.getString("uid") != uid) {
                        throw IllegalStateException("UID collision detected, retrying.")
                    }

                    val nowTs = FieldValue.serverTimestamp()
                    tx.set(
                        counterRef,
                        mapOf(
                            "nextUid" to nextNum,
                            "updatedAt" to nowTs
                        )
                    )
                    val regPayload = mutableMapOf<String, Any>(
                        "uid" to uid,
                        "uidNumber" to nextNum,
                        "createdAt" to nowTs
                    )
                    if (!email.isNullOrBlank()) {
                        regPayload["email"] = email.trim().take(140)
                    }
                    tx.set(registryRef, regPayload)

                    if (userSnap.exists()) {
                        val existingCreatedAt = userSnap.getTimestamp("createdAt") ?: nowTs
                        val displayName = (userSnap.getString("displayName") ?: "Partner").take(80)
                        val code = userSnap.getString("connectionCode") ?: ""
                        val emailVal = (userSnap.getString("email") ?: email ?: "").take(140)
                        if (code.startsWith("CC-")) {
                            tx.set(
                                userRef,
                                mapOf(
                                    "userId" to uid,
                                    "displayName" to displayName,
                                    "email" to emailVal,
                                    "connectionCode" to code,
                                    "uidNumber" to nextNum,
                                    "accountStatus" to (userSnap.getString("accountStatus") ?: "ACTIVE"),
                                    "createdAt" to existingCreatedAt,
                                    "updatedAt" to nowTs
                                )
                            )
                        }
                    }
                    nextNum
                }.await()
            }
            Result.success(allocated)
                .also {
                    emitAdminAlert(
                        category = "USERS",
                        title = "New User UID #$allocated",
                        body = "${email?.trim()?.take(80)?.ifBlank { uid } ?: uid} initialized their CoupleConnect UID.",
                        adminSection = "USERS",
                        targetId = uid
                    )
                }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * One-time idempotent migration from device-local SharedPreferences into authoritative `/wallets/{uid}`.
     * If a server wallet already exists with a different/higher balance, server remains the source of truth.
     */
    suspend fun syncAndMigrateWallet(uid: String, localStore: LocalRewardsStore): Result<WalletState> {
        return try {
            val currentAuthUid = authProvider() ?: return Result.failure(IllegalStateException("Not signed in."))
            if (currentAuthUid != uid) return Result.failure(IllegalStateException("UID mismatch."))

            val localState = localStore.state.value
            val walletRef = db.collection("wallets").document(uid)

            val wallet = withTimeout(8_000L) {
                db.runTransaction { tx ->
                    val snap = tx.get(walletRef)
                    val now = FieldValue.serverTimestamp()
                    if (!snap.exists()) {
                        val initialBal = localState.lovePoints.coerceIn(0, 50_000)
                        val payload = hashMapOf<String, Any?>(
                            "userId" to uid,
                            "balance" to initialBal,
                            "lovePointsExpiresAtMillis" to localState.lovePointsExpiresAtMillis,
                            "starterClaimed" to localState.starterClaimed,
                            "welcomeBonusClaimed" to localState.welcomeBonusClaimed,
                            "newConnectionMilestoneClaimed" to localState.newConnectionMilestoneClaimed,
                            "connectPartnerMilestoneClaimed" to localState.connectPartnerMilestoneClaimed,
                            "dailyResetDay" to localState.dailyResetDay,
                            "dailyFileManagerSeconds" to localState.dailyFileManagerSeconds,
                            "dailyFileManagerClaimed" to localState.dailyFileManagerClaimed,
                            "dailyRingSessionsCount" to localState.dailyRingSessionsCount,
                            "dailyRingSessionsClaimed" to localState.dailyRingSessionsClaimed,
                            "dailyAdminLoginsCount" to localState.dailyAdminLoginsCount,
                            "dailyAdminLoginsClaimed" to localState.dailyAdminLoginsClaimed,
                            "dailyAppUseSeconds" to localState.dailyAppUseSeconds,
                            "dailyAppUseClaimed" to localState.dailyAppUseClaimed,
                            "dailyMessageSeconds" to localState.dailyMessageSeconds,
                            "dailyMessageClaimed" to localState.dailyMessageClaimed,
                            "accountStatus" to "ACTIVE",
                            "migratedFromLocal" to true,
                            "appVersion" to BuildConfig.VERSION_NAME,
                            "versionCode" to BuildConfig.VERSION_CODE.toLong(),
                            "createdAt" to now,
                            "updatedAt" to now
                        )
                        tx.set(walletRef, payload)
                        if (initialBal > 0) {
                            val txRef = db.collection("walletTransactions").document("mig_${uid.take(24)}")
                            tx.set(
                                txRef,
                                mapOf(
                                    "userId" to uid,
                                    "delta" to initialBal,
                                    "balanceBefore" to 0,
                                    "balanceAfter" to initialBal,
                                    "source" to "LOCAL_MIGRATION",
                                    "reason" to "One-time migration from local rewards store",
                                    "idempotencyKey" to "local_mig_$uid",
                                    "createdAt" to now
                                )
                            )
                        }
                        WalletState(
                            id = uid,
                            userId = uid,
                            balance = initialBal,
                            lovePointsExpiresAtMillis = localState.lovePointsExpiresAtMillis,
                            starterClaimed = localState.starterClaimed,
                            welcomeBonusClaimed = localState.welcomeBonusClaimed,
                            newConnectionMilestoneClaimed = localState.newConnectionMilestoneClaimed,
                            connectPartnerMilestoneClaimed = localState.connectPartnerMilestoneClaimed,
                            dailyResetDay = localState.dailyResetDay,
                            dailyFileManagerSeconds = localState.dailyFileManagerSeconds,
                            dailyFileManagerClaimed = localState.dailyFileManagerClaimed,
                            dailyRingSessionsCount = localState.dailyRingSessionsCount,
                            dailyRingSessionsClaimed = localState.dailyRingSessionsClaimed,
                            dailyAdminLoginsCount = localState.dailyAdminLoginsCount,
                            dailyAdminLoginsClaimed = localState.dailyAdminLoginsClaimed,
                            dailyAppUseSeconds = localState.dailyAppUseSeconds,
                            dailyAppUseClaimed = localState.dailyAppUseClaimed,
                            dailyMessageSeconds = localState.dailyMessageSeconds,
                            dailyMessageClaimed = localState.dailyMessageClaimed,
                            accountStatus = "ACTIVE",
                            migratedFromLocal = true,
                            appVersion = BuildConfig.VERSION_NAME,
                            versionCode = BuildConfig.VERSION_CODE.toLong()
                        )
                    } else {
                        val existingWallet = snap.toObject(WalletState::class.java) ?: WalletState(id = uid, userId = uid)
                        if (!existingWallet.migratedFromLocal ||
                            existingWallet.appVersion != BuildConfig.VERSION_NAME ||
                            existingWallet.versionCode != BuildConfig.VERSION_CODE.toLong()
                        ) {
                            tx.set(
                                walletRef,
                                mapOf(
                                    "userId" to uid,
                                    "balance" to existingWallet.balance.coerceAtLeast(0),
                                    "migratedFromLocal" to true,
                                    "appVersion" to BuildConfig.VERSION_NAME,
                                    "versionCode" to BuildConfig.VERSION_CODE.toLong(),
                                    "updatedAt" to now
                                ),
                                SetOptions.merge()
                            )
                        }
                        existingWallet
                    }
                }.await()
            }
            localStore.syncFromRemoteWallet(wallet)
            Result.success(wallet)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Claims a reward/milestone/daily task transactionally with idempotency doc `/rewardClaims/{uid}_{rewardKey}_{dayKey}`
     * and writes an immutable entry to `/walletTransactions/{txId}`.
     */
    suspend fun claimRewardTransaction(
        uid: String,
        rewardKey: String,
        dayKey: String,
        coins: Int,
        expiryDays: Int,
        walletFlagField: String?
    ): Result<WalletState> {
        return try {
            val currentAuthUid = authProvider() ?: return Result.failure(IllegalStateException("Not signed in."))
            if (currentAuthUid != uid) return Result.failure(IllegalStateException("UID mismatch."))

            val claimId = "${uid}_${rewardKey}_${dayKey}".replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            val claimRef = db.collection("rewardClaims").document(claimId)
            val walletRef = db.collection("wallets").document(uid)
            val txRef = db.collection("walletTransactions").document("tx_${claimId.take(48)}_${UUID.randomUUID().toString().take(8)}")

            val updated = withTimeout(8_000L) {
                db.runTransaction { tx ->
                    val claimSnap = tx.get(claimRef)
                    if (claimSnap.exists()) {
                        throw IllegalStateException("Reward already claimed.")
                    }
                    val walletSnap = tx.get(walletRef)
                    val existing = if (walletSnap.exists()) {
                        walletSnap.toObject(WalletState::class.java) ?: WalletState(userId = uid)
                    } else {
                        WalletState(userId = uid)
                    }
                    if (existing.accountStatus == "BANNED" || existing.accountStatus == "SUSPENDED") {
                        throw IllegalStateException("Account is currently ${existing.accountStatus.lowercase()}.")
                    }
                    if (walletFlagField != null && walletSnap.exists() && walletSnap.getBoolean(walletFlagField) == true) {
                        throw IllegalStateException("Reward already claimed.")
                    }

                    val now = FieldValue.serverTimestamp()
                    val nowMs = System.currentTimeMillis()
                    val beforeBal = existing.balance.coerceAtLeast(0)
                    val afterBal = beforeBal + coins.coerceAtLeast(0)
                    val minExpiry = nowMs + expiryDays.coerceAtLeast(1) * 86_400_000L
                    val nextExpiry = maxOf(existing.lovePointsExpiresAtMillis, minExpiry)

                    val walletUpdates = hashMapOf<String, Any?>(
                        "userId" to uid,
                        "balance" to afterBal,
                        "lovePointsExpiresAtMillis" to nextExpiry,
                        "accountStatus" to existing.accountStatus.ifBlank { "ACTIVE" },
                        "migratedFromLocal" to true,
                        "updatedAt" to now
                    )
                    if (!walletSnap.exists()) {
                        walletUpdates["createdAt"] = now
                    }
                    if (dayKey != "once") {
                        walletUpdates["dailyResetDay"] = dayKey
                    }
                    if (walletFlagField != null) {
                        walletUpdates[walletFlagField] = true
                    }

                    tx.set(walletRef, walletUpdates, SetOptions.merge())
                    tx.set(
                        claimRef,
                        mapOf(
                            "userId" to uid,
                            "rewardKey" to rewardKey,
                            "dayKey" to dayKey,
                            "coinsGranted" to coins,
                            "createdAt" to now
                        )
                    )
                    tx.set(
                        txRef,
                        mapOf(
                            "userId" to uid,
                            "delta" to coins,
                            "balanceBefore" to beforeBal,
                            "balanceAfter" to afterBal,
                            "source" to "REWARD_CLAIM",
                            "reason" to "Claimed $rewardKey",
                            "idempotencyKey" to claimId,
                            "createdAt" to now
                        )
                    )
                    existing.copy(
                        balance = afterBal,
                        lovePointsExpiresAtMillis = nextExpiry
                    )
                }.await()
            }
            Result.success(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Bounded owner-authorized wallet debit for per-message billing (5 LP) and
     * hourly active partner usage billing (30 LP/day spread hourly).
     */
    suspend fun debitLovePoints(
        uid: String,
        amount: Int,
        source: String,
        reason: String,
        idempotencyKey: String
    ): Result<WalletState> {
        return try {
            val currentAuthUid = authProvider() ?: return Result.failure(IllegalStateException("Not signed in."))
            if (currentAuthUid != uid) return Result.failure(IllegalStateException("UID mismatch."))
            val boundedAmount = amount.coerceIn(1, 100)
            val walletRef = db.collection("wallets").document(uid)
            val txRef = db.collection("walletTransactions")
                .document("tx_deb_${UUID.randomUUID().toString().replace("-", "").take(16)}")

            val updated = withTimeout(8_000L) {
                db.runTransaction { tx ->
                    val walletSnap = tx.get(walletRef)
                    if (!walletSnap.exists()) {
                        throw IllegalStateException("Wallet not initialized.")
                    }
                    val existing = walletSnap.toObject(WalletState::class.java) ?: WalletState(userId = uid)
                    if (existing.accountStatus == "BANNED" || existing.accountStatus == "SUSPENDED") {
                        throw IllegalStateException("Account is currently ${existing.accountStatus.lowercase()}.")
                    }
                    val beforeBal = existing.balance.coerceAtLeast(0)
                    val actualDebit = minOf(boundedAmount, beforeBal)
                    if (actualDebit <= 0) {
                        return@runTransaction existing
                    }
                    val afterBal = (beforeBal - actualDebit).coerceAtLeast(0)
                    val nextExpiry = deductExpiryMillisForCoins(
                        currentExpiryMillis = existing.lovePointsExpiresAtMillis,
                        coinsDeducted = actualDebit,
                        newBalance = afterBal
                    )
                    val now = FieldValue.serverTimestamp()
                    tx.set(
                        walletRef,
                        mapOf(
                            "userId" to uid,
                            "balance" to afterBal,
                            "lovePointsExpiresAtMillis" to nextExpiry,
                            "updatedAt" to now
                        ),
                        SetOptions.merge()
                    )
                    tx.set(
                        txRef,
                        mapOf(
                            "userId" to uid,
                            "delta" to -actualDebit,
                            "balanceBefore" to beforeBal,
                            "balanceAfter" to afterBal,
                            "source" to source,
                            "reason" to reason.take(160),
                            "idempotencyKey" to idempotencyKey.take(100),
                            "createdAt" to now
                        )
                    )
                    existing.copy(balance = afterBal, lovePointsExpiresAtMillis = nextExpiry)
                }.await()
            }
            Result.success(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun observeMyRewardClaims(uid: String): Flow<List<RewardClaimRecord>> = flow {
        if (authProvider() != uid) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("rewardClaims")
                .whereEqualTo("userId", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(RewardClaimRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(emptyList())
                }
        )
    }

    fun observeWallet(uid: String): Flow<WalletState?> = flow {
        if (authProvider() != uid) {
            emit(null)
            return@flow
        }
        emitAll(
            db.collection("wallets").document(uid)
                .snapshots()
                .map { it.toObject(WalletState::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(null)
                }
        )
    }

    fun observeApplicationSettings(): Flow<ApplicationSettingsConfig> = flow {
        if (authProvider() == null) {
            emit(ApplicationSettingsConfig())
            return@flow
        }
        emitAll(
            db.collection("applicationSettings").document("global")
                .snapshots()
                .map { snap ->
                    snap.toObject(ApplicationSettingsConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        ?: ApplicationSettingsConfig()
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(ApplicationSettingsConfig())
                }
        )
    }

    fun observeUpcomingFeatures(): Flow<List<UpcomingFeatureConfig>> = flow {
        if (authProvider() == null) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("upcomingFeatures")
                .snapshots()
                .map { snap ->
                    snap.toObjects(UpcomingFeatureConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.enabled && it.visibility == "VISIBLE" }
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(emptyList())
                }
        )
    }

    fun observeDynamicPackages(): Flow<List<DynamicSubscriptionPackage>> = flow {
        if (authProvider() == null) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("subscriptionPackages")
                .snapshots()
                .map { snap ->
                    snap.toObjects(DynamicSubscriptionPackage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.active }
                        .sortedBy { it.sortOrder }
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(emptyList())
                }
        )
    }

    fun observeDynamicRewards(): Flow<List<DynamicRewardRule>> = flow {
        if (authProvider() == null) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("rewards")
                .snapshots()
                .map { snap ->
                    snap.toObjects(DynamicRewardRule::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.active }
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(emptyList())
                }
        )
    }

    fun observeUserNotifications(uid: String): Flow<List<UserNotificationRecord>> = flow {
        if (authProvider() != uid) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("userNotifications")
                .whereEqualTo("userId", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(UserNotificationRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(emptyList())
                }
        )
    }

    suspend fun markNotificationRead(notifId: String) {
        try {
            db.collection("userNotifications").document(notifId).update(
                mapOf(
                    "read" to true,
                    "readAtMillis" to System.currentTimeMillis(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (_: Exception) {
        }
    }

    fun observeMyPaymentRequests(uid: String): Flow<List<PaymentRequestRecord>> = flow {
        if (authProvider() != uid) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("paymentRequests")
                .whereEqualTo("userId", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(PaymentRequestRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(emptyList())
                }
        )
    }

    suspend fun submitPaymentRequest(
        uid: String,
        userEmail: String,
        uidNumber: Long?,
        tier: SubscriptionTier,
        paymentMethod: String,
        transactionRef: String,
        senderPhone: String
    ): Result<String> {
        return try {
            if (authProvider() != uid) return Result.failure(IllegalStateException("Not signed in."))
            val normalizedMethod = paymentMethod.trim()
            if (normalizedMethod != "bKash" && normalizedMethod != "Nagad") {
                return Result.failure(IllegalArgumentException("Only bKash or Nagad Send Money is accepted."))
            }
            val numericPrice = tier.priceText.replace(Regex("[^0-9.]"), "").toDoubleOrNull() ?: 49.0
            val durationDays = when {
                tier.durationLabel.contains("Year", ignoreCase = true) -> 365
                tier.durationLabel.contains("6 Month", ignoreCase = true) -> 180
                tier.durationLabel.contains("Month", ignoreCase = true) -> 30
                else -> tier.durationLabel.replace(Regex("[^0-9]"), "").toIntOrNull() ?: 7
            }
            val cleanPhone = senderPhone.trim()
            val cleanRef = transactionRef.trim()
            if (cleanPhone.isEmpty() || cleanRef.isEmpty()) {
                return Result.failure(IllegalArgumentException("Both sender number and Transaction ID are required."))
            }
            val ref = db.collection("paymentRequests").document("pay_${UUID.randomUUID().toString().replace("-", "").take(16)}")
            withTimeout(20_000L) {
                ref.set(
                    hashMapOf<String, Any?>(
                        "userId" to uid,
                        "userEmail" to userEmail.take(140),
                        "uidNumber" to uidNumber,
                        "packageId" to tier.name.lowercase().replace(" ", "_"),
                        "tierName" to tier.name,
                        "amountBdt" to numericPrice,
                        "lovePoints" to tier.lovePoints,
                        "durationDays" to durationDays,
                        "paymentMethod" to normalizedMethod,
                        "transactionRef" to cleanRef.take(80),
                        "senderPhone" to cleanPhone.take(30),
                        "status" to "PENDING",
                        "adminNote" to "",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            emitAdminAlert(
                category = "PAYMENTS",
                title = "New ${tier.name} Payment ($normalizedMethod)",
                body = "${userEmail.ifBlank { uid }.take(60)} sent ${tier.priceText} from ${cleanPhone.take(20)} • TrxID: ${cleanRef.take(36)}",
                adminSection = "PAYMENTS",
                targetId = ref.id
            )
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun observeAppBanners(): Flow<List<AppBannerRecord>> = flow {
        if (authProvider() == null) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("appBanners")
                .snapshots()
                .map { snap ->
                    val nowMs = System.currentTimeMillis()
                    snap.toObjects(AppBannerRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.isCurrentlyVisible(nowMs) }
                        .sortedBy { it.priority }
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(emptyList())
                }
        )
    }

    fun observeMySubscriptions(uid: String): Flow<List<UserSubscriptionRecord>> = flow {
        if (authProvider() != uid) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("userSubscriptions")
                .whereEqualTo("userId", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(UserSubscriptionRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.expiresAtMillis }
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(emptyList())
                }
        )
    }

    fun observeMySupportTickets(uid: String): Flow<List<SupportTicketRecord>> = flow {
        if (authProvider() != uid) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("supportTickets")
                .whereEqualTo("userId", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(SupportTicketRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(emptyList())
                }
        )
    }

    fun observeSupportTicketMessages(ticketId: String): Flow<List<SupportTicketMessageRecord>> = flow {
        if (authProvider() == null || ticketId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("supportTickets").document(ticketId).collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(SupportTicketMessageRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(emptyList())
                }
        )
    }

    suspend fun submitSupportTicket(
        uid: String,
        userEmail: String,
        uidNumber: Long?,
        subject: String,
        message: String,
        category: String = "GENERAL"
    ): Result<String> {
        return try {
            if (authProvider() != uid) return Result.failure(IllegalStateException("Not signed in."))
            val ref = db.collection("supportTickets").document("tkt_${UUID.randomUUID().toString().replace("-", "").take(16)}")
            val cleanMsg = message.trim().take(1500)
            val batch = db.batch()
            batch.set(
                ref,
                hashMapOf<String, Any?>(
                    "userId" to uid,
                    "userEmail" to userEmail.take(140),
                    "uidNumber" to uidNumber,
                    "category" to category,
                    "subject" to subject.trim().take(120),
                    "message" to cleanMsg,
                    "status" to "OPEN",
                    "adminReply" to "",
                    "lastSenderRole" to "USER",
                    "closedAtMillis" to 0L,
                    "expiresAtMillis" to 0L,
                    "reopenedAtMillis" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(
                ref.collection("messages").document(),
                hashMapOf<String, Any?>(
                    "senderUid" to uid,
                    "senderRole" to "USER",
                    "senderName" to userEmail.substringBefore("@").ifBlank { "User" },
                    "text" to cleanMsg,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            withTimeout(20_000L) {
                batch.commit().await()
            }
            emitAdminAlert(
                category = "SUPPORT",
                title = "New Support Ticket: ${subject.trim().take(60)}",
                body = "${userEmail.ifBlank { uid }.take(50)}: ${cleanMsg.take(150)}",
                adminSection = "SUPPORT_TICKETS",
                targetId = ref.id
            )
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun sendUserSupportReply(
        uid: String,
        senderName: String,
        ticketId: String,
        message: String
    ): Result<Unit> {
        return try {
            if (authProvider() != uid) return Result.failure(IllegalStateException("Not signed in."))
            val cleanMsg = message.trim().take(1000)
            if (cleanMsg.isEmpty()) return Result.failure(IllegalArgumentException("Message cannot be empty."))
            val ref = db.collection("supportTickets").document(ticketId)
            val batch = db.batch()
            batch.set(
                ref.collection("messages").document(),
                hashMapOf<String, Any?>(
                    "senderUid" to uid,
                    "senderRole" to "USER",
                    "senderName" to senderName.take(80),
                    "text" to cleanMsg,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(
                ref,
                mapOf(
                    "status" to "OPEN",
                    "lastSenderRole" to "USER",
                    "expiresAtMillis" to 0L,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            )
            withTimeout(20_000L) {
                batch.commit().await()
            }
            emitAdminAlert(
                category = "SUPPORT",
                title = "Support Reply from ${senderName.trim().ifBlank { "User" }.take(40)}",
                body = cleanMsg.take(180),
                adminSection = "SUPPORT_TICKETS",
                targetId = ticketId
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun closeOrReopenSupportTicket(
        uid: String,
        ticketId: String,
        reopen: Boolean
    ): Result<Unit> {
        return try {
            if (authProvider() != uid) return Result.failure(IllegalStateException("Not signed in."))
            val nowMs = System.currentTimeMillis()
            val payload = if (reopen) {
                mapOf(
                    "status" to "OPEN",
                    "reopenedAtMillis" to nowMs,
                    "expiresAtMillis" to 0L,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            } else {
                mapOf(
                    "status" to "CLOSED",
                    "closedAtMillis" to nowMs,
                    "expiresAtMillis" to nowMs + 86_400_000L,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            }
            withTimeout(20_000L) {
                db.collection("supportTickets").document(ticketId).set(payload, SetOptions.merge()).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun observeMyBugReports(uid: String): Flow<List<BugReportRecord>> = flow {
        if (authProvider() != uid) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("bugReports")
                .whereEqualTo("userId", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(BugReportRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(emptyList())
                }
        )
    }

    suspend fun submitBugReport(
        uid: String,
        userEmail: String,
        uidNumber: Long?,
        title: String,
        description: String
    ): Result<String> {
        return try {
            if (authProvider() != uid) return Result.failure(IllegalStateException("Not signed in."))
            val cleanTitle = title.trim().take(140)
            val cleanDesc = description.trim().take(2000)
            if (cleanTitle.isEmpty() || cleanDesc.isEmpty()) {
                return Result.failure(IllegalArgumentException("Please enter both bug title and description."))
            }
            val ref = db.collection("bugReports").document("bug_${UUID.randomUUID().toString().replace("-", "").take(16)}")
            withTimeout(20_000L) {
                ref.set(
                    hashMapOf<String, Any?>(
                        "userId" to uid,
                        "userEmail" to userEmail.take(140),
                        "uidNumber" to uidNumber,
                        "appVersion" to BuildConfig.VERSION_NAME,
                        "title" to cleanTitle,
                        "description" to cleanDesc,
                        "status" to "OPEN",
                        "adminNote" to "",
                        "rewardCoinsGranted" to 0,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            emitAdminAlert(
                category = "SYSTEM",
                title = "New Bug Report: ${cleanTitle.take(60)}",
                body = "${userEmail.ifBlank { uid }.take(40)} (v${BuildConfig.VERSION_NAME}): ${cleanDesc.take(140)}",
                adminSection = "BUG_FIXER",
                targetId = ref.id
            )
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateWalletAvatar(
        uid: String,
        avatarBase64: String,
        updatedAtMillis: Long = System.currentTimeMillis()
    ): Result<Unit> {
        return try {
            val currentAuthUid = authProvider() ?: return Result.failure(IllegalStateException("Not signed in."))
            if (currentAuthUid != uid) return Result.failure(IllegalStateException("UID mismatch."))
            val walletRef = db.collection("wallets").document(uid)
            withTimeout(8_000L) {
                db.runTransaction { tx ->
                    val snap = tx.get(walletRef)
                    val curBalance = if (snap.exists()) {
                        (snap.getLong("balance") ?: 0L).toInt().coerceAtLeast(0)
                    } else 0
                    val nowTs = FieldValue.serverTimestamp()
                    val payload = mutableMapOf<String, Any>(
                        "userId" to uid,
                        "balance" to curBalance,
                        "avatarBase64" to avatarBase64,
                        "avatarUpdatedAtMillis" to updatedAtMillis,
                        "updatedAt" to nowTs
                    )
                    if (!snap.exists()) {
                        payload["createdAt"] = nowTs
                    }
                    tx.set(walletRef, payload, SetOptions.merge())
                    Unit
                }.await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun emitAdminAlert(
        category: String,
        title: String,
        body: String,
        adminSection: String,
        targetId: String
    ) {
        alertScope.launch {
            try {
                val notifId = "an_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                withTimeoutOrNull(4_000L) {
                    db.collection("adminNotifications").document(notifId).set(
                        mapOf(
                            "category" to category,
                            "title" to title.trim().take(150).ifBlank { "System Activity" },
                            "body" to body.trim().take(550),
                            "adminSection" to adminSection,
                            "targetId" to targetId,
                            "priority" to "HIGH",
                            "read" to false,
                            "createdAtMillis" to System.currentTimeMillis(),
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Best-effort live admin notification; never interrupt primary user flow
            }
        }
    }
}
