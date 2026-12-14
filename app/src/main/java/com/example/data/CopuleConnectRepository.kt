package com.example.data

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.R
import com.example.device.AppForegroundTracker
import com.example.device.HeartbeatSnapshot
import com.example.device.LivePresenceSnapshot
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.security.SecureRandom
import java.util.Date
import java.util.Locale
import java.util.UUID

object ConnectionLog {
    const val TAG = "CoupleConnectConnection"

    fun d(message: String) {
        try {
            Log.d(TAG, message)
        } catch (_: Throwable) {
        }
    }

    fun w(message: String, error: Throwable? = null) {
        try {
            if (error != null) Log.w(TAG, message, error) else Log.w(TAG, message)
        } catch (_: Throwable) {
        }
    }

    fun e(message: String, error: Throwable? = null) {
        try {
            if (error != null) Log.e(TAG, message, error) else Log.e(TAG, message)
        } catch (_: Throwable) {
        }
    }
}

data class FirestoreTimeouts(
    val readTimeoutMs: Long = 10_000L,
    val writeTimeoutMs: Long = 12_000L,
    val profileSyncTimeoutMs: Long = 10_000L
)

internal class ConnectionOperationTimeoutException(
    val stage: String,
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

internal data class RemoteSnapshotData(
    val id: String,
    val exists: Boolean,
    val data: Map<String, Any?> = emptyMap()
) {
    fun getString(key: String): String? = data[key] as? String
    fun getLong(key: String): Long? = (data[key] as? Number)?.toLong()
    fun getTimestamp(key: String): Timestamp? = data[key] as? Timestamp
    fun contains(key: String): Boolean = data.containsKey(key)
}

internal interface ConnectionFirestoreGateway {
    suspend fun getUserDoc(uid: String): RemoteSnapshotData
    suspend fun commitEnsureProfileBatch(
        uid: String,
        userPayload: Map<String, Any?>?,
        code: String,
        codePayload: Map<String, Any?>?
    )
    suspend fun queryOwnedActiveConnections(uid: String): List<RemoteSnapshotData>
    suspend fun deleteLegacyTelemetryDoc(uid: String, category: String)
    suspend fun getConnectionCodeDoc(code: String, fromServer: Boolean): RemoteSnapshotData
    suspend fun getConnectionDoc(connId: String, fromServer: Boolean): RemoteSnapshotData
    suspend fun commitConnectBatch(
        connId: String,
        connPayload: Map<String, Any?>,
        code: String,
        codeUpdates: Map<String, Any?>
    )
    suspend fun commitSetConnectionStatusBatch(
        connId: String,
        connUpdates: Map<String, Any?>,
        code: String?,
        codeUpdates: Map<String, Any?>?
    )
    suspend fun updateConnectionCodeOwnerStatus(
        code: String,
        uid: String,
        activeOwnerCount: Int,
        activeInitiatorUid: String?
    ): Boolean
    suspend fun hasConnectionOnServer(uid: String, requireActive: Boolean): Boolean
    fun observeUserProfile(uid: String): Flow<UserProfile?>
    fun observeConnections(uid: String): Flow<List<PartnerConnection>>
}

private fun DocumentSnapshot.toRemoteSnapshotData(): RemoteSnapshotData = RemoteSnapshotData(
    id = id,
    exists = exists(),
    data = data.orEmpty()
)

private class FirebaseConnectionFirestoreGateway(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val errorHandler: (Throwable, OperationType, String) -> Unit
) : ConnectionFirestoreGateway {

    override suspend fun getUserDoc(uid: String): RemoteSnapshotData {
        return db.collection("users").document(uid).get().await().toRemoteSnapshotData()
    }

    override suspend fun commitEnsureProfileBatch(
        uid: String,
        userPayload: Map<String, Any?>?,
        code: String,
        codePayload: Map<String, Any?>?
    ) {
        if (userPayload == null && codePayload == null) return
        val batch = db.batch()
        if (userPayload != null) {
            batch.set(db.collection("users").document(uid), userPayload)
        }
        if (codePayload != null) {
            batch.set(db.collection("connectionCodes").document(code), codePayload)
        }
        batch.commit().await()
    }

    override suspend fun queryOwnedActiveConnections(uid: String): List<RemoteSnapshotData> {
        return db.collection("connections")
            .whereArrayContains("memberUids", uid)
            .get()
            .await()
            .documents
            .filter { it.getString("ownerUid") == uid && it.getString("status") == "ACTIVE" }
            .map { it.toRemoteSnapshotData() }
    }

    override suspend fun deleteLegacyTelemetryDoc(uid: String, category: String) {
        db.collection("users").document(uid)
            .collection("telemetry").document(category)
            .delete().await()
    }

    override suspend fun getConnectionCodeDoc(code: String, fromServer: Boolean): RemoteSnapshotData {
        val ref = db.collection("connectionCodes").document(code)
        val snap = if (fromServer) {
            try {
                ref.get(Source.SERVER).await()
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE ||
                    e.code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED
                ) {
                    throw e
                }
                ref.get().await()
            }
        } else {
            ref.get().await()
        }
        return snap.toRemoteSnapshotData()
    }

    override suspend fun getConnectionDoc(connId: String, fromServer: Boolean): RemoteSnapshotData {
        val ref = db.collection("connections").document(connId)
        val snap = if (fromServer) {
            try {
                ref.get(Source.SERVER).await()
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE ||
                    e.code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED
                ) {
                    throw e
                }
                ref.get().await()
            }
        } else {
            ref.get().await()
        }
        return snap.toRemoteSnapshotData()
    }

    override suspend fun commitConnectBatch(
        connId: String,
        connPayload: Map<String, Any?>,
        code: String,
        codeUpdates: Map<String, Any?>
    ) {
        val batch = db.batch()
        batch.set(db.collection("connections").document(connId), connPayload)
        batch.update(db.collection("connectionCodes").document(code), codeUpdates)
        batch.commit().await()
    }

    override suspend fun commitSetConnectionStatusBatch(
        connId: String,
        connUpdates: Map<String, Any?>,
        code: String?,
        codeUpdates: Map<String, Any?>?
    ) {
        val batch = db.batch()
        batch.update(db.collection("connections").document(connId), connUpdates)
        if (!code.isNullOrBlank() && codeUpdates != null) {
            batch.update(db.collection("connectionCodes").document(code), codeUpdates)
        }
        batch.commit().await()
    }

    override suspend fun updateConnectionCodeOwnerStatus(
        code: String,
        uid: String,
        activeOwnerCount: Int,
        activeInitiatorUid: String?
    ): Boolean {
        val codeRef = db.collection("connectionCodes").document(code)
        val snap = codeRef.get().await()
        if (!snap.exists() || snap.getString("ownerUid") != uid) return false
        val cleanName = snap.getString("ownerName")?.takeIf { it.isNotBlank() } ?: "Partner"
        val existingCreated = snap.getTimestamp("createdAt")
        codeRef.set(
            hashMapOf<String, Any?>(
                "code" to code,
                "ownerUid" to uid,
                "ownerName" to cleanName,
                "activeOwnerCount" to activeOwnerCount.coerceAtLeast(0),
                "activeOwnerInitiatorUid" to activeInitiatorUid,
                "createdAt" to (existingCreated ?: FieldValue.serverTimestamp()),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        return true
    }

    override suspend fun hasConnectionOnServer(uid: String, requireActive: Boolean): Boolean {
        val snap = db.collection("connections")
            .whereArrayContains("memberUids", uid)
            .get(Source.SERVER)
            .await()
        return if (requireActive) {
            snap.documents.any { it.getString("status") == "ACTIVE" }
        } else {
            snap.documents.isNotEmpty()
        }
    }

    override fun observeUserProfile(uid: String): Flow<UserProfile?> = flow {
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { it.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        errorHandler(fe ?: error, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    override fun observeConnections(uid: String): Flow<List<PartnerConnection>> = flow {
        val path = "connections"
        emitAll(
            db.collection(path)
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(PartnerConnection::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        errorHandler(fe ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }
}

class CopuleConnectRepository private constructor(
    private val db: FirebaseFirestore?,
    private val authProvider: () -> String?,
    private val gateway: ConnectionFirestoreGateway,
    private val timeouts: FirestoreTimeouts,
    private val errorReporter: (Throwable, OperationType, String?) -> Unit
) {
    constructor(
        db: FirebaseFirestore,
        auth: FirebaseAuth = Firebase.auth
    ) : this(
        db = db,
        authProvider = { auth.currentUser?.uid },
        gateway = FirebaseConnectionFirestoreGateway(db, auth) { e, op, path ->
            handleFirestoreError(e, op, path)
        },
        timeouts = FirestoreTimeouts(),
        errorReporter = { e, op, path -> handleFirestoreError(e, op, path) }
    )

    internal constructor(
        authProvider: () -> String?,
        gateway: ConnectionFirestoreGateway,
        timeouts: FirestoreTimeouts = FirestoreTimeouts()
    ) : this(
        db = null,
        authProvider = authProvider,
        gateway = gateway,
        timeouts = timeouts,
        errorReporter = { _, _, _ -> }
    )

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    fun createWalletRepositoryIfAvailable(): WalletAndRewardsRepository? =
        db?.let { WalletAndRewardsRepository(it, authProvider) }

    internal fun firestoreOrNull(): FirebaseFirestore? = db

    private fun requireUserId(): String {
        return authProvider()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Please sign in to continue.")
    }

    private fun requireFirestore(): FirebaseFirestore {
        return db ?: throw IllegalStateException("Database connection is unavailable.")
    }

    private fun resolveSignInMethod(user: FirebaseUser): String =
        resolveSignInMethodFromProviders(user.providerData.map { it.providerId })

    private fun resolveSignInMethodFromProviders(providers: List<String>): String {
        return when {
            "password" in providers -> "password"
            "google.com" in providers -> "google.com"
            else -> providers.firstOrNull { it != "firebase" } ?: "google.com"
        }
    }

    private fun generateConnectionCode(): String {
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        val random = SecureRandom()
        return buildString(31) {
            append("CC-")
            repeat(28) { append(chars[random.nextInt(chars.length)]) }
        }
    }

    private suspend fun <T> withBoundedTimeout(
        timeoutMs: Long,
        stage: String,
        timeoutMessage: String,
        block: suspend () -> T
    ): T {
        return try {
            withTimeout(timeoutMs) {
                block()
            }
        } catch (e: TimeoutCancellationException) {
            throw ConnectionOperationTimeoutException(stage, timeoutMessage, e)
        }
    }

    /**
     * Initializes or repairs `/users/{uid}` and `/connectionCodes/{code}` storing ONLY:
     * userId, displayName, email, connectionCode, createdAt, updatedAt.
     * Any legacy user-document rewards/daily-progress fields are migrated once to `rewardsStore`
     * before scrubbing the Firestore document down to those minimal identity fields.
     */
    suspend fun ensureUserProfile(
        user: FirebaseUser,
        heartbeat: HeartbeatSnapshot,
        rewardsStore: LocalRewardsStore
    ): Result<UserProfile> {
        return ensureUserProfile(
            targetUid = user.uid,
            rawDisplayName = user.displayName,
            rawEmail = user.email,
            signInMethodRaw = resolveSignInMethod(user),
            heartbeat = heartbeat,
            rewardsStore = rewardsStore
        )
    }

    suspend fun ensureUserProfile(
        targetUid: String,
        rawDisplayName: String?,
        rawEmail: String?,
        signInMethodRaw: String,
        heartbeat: HeartbeatSnapshot,
        rewardsStore: LocalRewardsStore
    ): Result<UserProfile> {
        val docPath = "users/$targetUid"
        return try {
            val uid = requireUserId()
            check(uid == targetUid) { "Authenticated user mismatch." }
            val snap = withBoundedTimeout(
                timeoutMs = timeouts.profileSyncTimeoutMs,
                stage = "PROFILE_SYNC_READ_USER",
                timeoutMessage = "Profile sync timed out while loading your account."
            ) {
                gateway.getUserDoc(uid)
            }
            val pendingName = AppForegroundTracker.pendingSignUpDisplayName?.trim()?.takeIf { it.isNotEmpty() }
            if (pendingName != null) {
                AppForegroundTracker.pendingSignUpDisplayName = null
            }
            val safeName = (pendingName
                ?: rawDisplayName?.trim()?.takeIf { it.isNotEmpty() }
                ?: rawEmail?.substringBefore("@")?.takeIf { it.isNotEmpty() }
                ?: "Partner").take(80)
            val signInMethod = signInMethodRaw.ifBlank { "google.com" }.take(40)
            val safeEmail = (rawEmail?.trim() ?: "").take(140)
            val codeRegex = Regex("^CC-[a-z0-9]{16,40}$")

            if (!snap.exists) {
                val code = generateConnectionCode()
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "email" to safeEmail,
                    "connectionCode" to code,
                    "appVersion" to BuildConfig.VERSION_NAME,
                    "versionCode" to BuildConfig.VERSION_CODE.toLong(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val codePayload = mapOf(
                    "code" to code,
                    "ownerUid" to uid,
                    "ownerName" to safeName,
                    "activeOwnerCount" to 0,
                    "activeOwnerInitiatorUid" to null,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                withBoundedTimeout(
                    timeoutMs = timeouts.writeTimeoutMs,
                    stage = "PROFILE_SYNC_CREATE_BATCH",
                    timeoutMessage = "Profile initialization timed out. Please check your internet connection."
                ) {
                    gateway.commitEnsureProfileBatch(
                        uid = uid,
                        userPayload = payload,
                        code = code,
                        codePayload = codePayload
                    )
                }

                val rewards = rewardsStore.state.value
                Result.success(
                    buildMergedProfile(
                        uid = uid,
                        displayName = safeName,
                        email = safeEmail,
                        signInMethod = signInMethod,
                        connectionCode = code,
                        heartbeat = heartbeat,
                        rewards = rewards
                    )
                )
            } else {
                val raw = snap.data
                val minimalKeys = setOf(
                    "userId", "displayName", "email", "connectionCode",
                    "uidNumber", "accountStatus", "appVersion", "versionCode",
                    "banReason", "banExpiresAtMillis", "createdAt", "updatedAt"
                )
                val hasLegacyExtraFields = raw.keys.any { it !in minimalKeys }
                if (hasLegacyExtraFields) {
                    rewardsStore.migrateFromLegacyFirestoreMap(raw)
                }

                val existingDisplayName = (raw["displayName"] as? String).orEmpty()
                val existingEmail = (raw["email"] as? String).orEmpty()
                val existingCode = (raw["connectionCode"] as? String).orEmpty()
                val existingUidNumber = (raw["uidNumber"] as? Number)?.toLong()?.takeIf { it >= 100_000L }
                val existingAccountStatus = (raw["accountStatus"] as? String)?.takeIf { it.isNotBlank() } ?: "ACTIVE"
                val existingAppVersion = (raw["appVersion"] as? String).orEmpty()
                val existingVersionCode = (raw["versionCode"] as? Number)?.toLong() ?: 0L
                val existingBanReason = raw["banReason"] as? String
                val existingBanExpires = (raw["banExpiresAtMillis"] as? Number)?.toLong()
                val existingCreatedAt = raw["createdAt"] as? Timestamp

                val effectiveCode = existingCode.takeIf { codeRegex.matches(it) } ?: generateConnectionCode()
                val effectiveDisplayName = (pendingName ?: existingDisplayName.ifBlank { safeName }).take(80)
                val effectiveEmail = existingEmail.ifBlank { safeEmail }.take(140)

                val needsUserRewrite = hasLegacyExtraFields ||
                    raw["userId"] != uid ||
                    existingDisplayName != effectiveDisplayName ||
                    existingEmail != effectiveEmail ||
                    existingCode != effectiveCode ||
                    existingAppVersion != BuildConfig.VERSION_NAME ||
                    existingVersionCode != BuildConfig.VERSION_CODE.toLong() ||
                    existingCreatedAt == null

                val codeSnap = withBoundedTimeout(
                    timeoutMs = timeouts.profileSyncTimeoutMs,
                    stage = "PROFILE_SYNC_READ_CODE",
                    timeoutMessage = "Profile sync timed out while checking your connection code."
                ) {
                    gateway.getConnectionCodeDoc(effectiveCode, fromServer = false)
                }
                val activeOwnedConns = withTimeoutOrNull(timeouts.readTimeoutMs) {
                    try {
                        gateway.queryOwnedActiveConnections(uid)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }

                val cleanCodeOwnerName = effectiveDisplayName.ifBlank { "Partner" }
                val codeHasLegacyDeviceName = codeSnap.exists && codeSnap.contains("ownerDeviceName")
                val codeNeedsSet = !codeSnap.exists ||
                    codeHasLegacyDeviceName ||
                    codeSnap.getTimestamp("createdAt") == null ||
                    codeSnap.getString("ownerName") != cleanCodeOwnerName ||
                    (activeOwnedConns != null && (
                        (codeSnap.getLong("activeOwnerCount") ?: 0L).toInt() != activeOwnedConns.size ||
                            codeSnap.getString("activeOwnerInitiatorUid") != activeOwnedConns.firstOrNull()?.getString("initiatorUid")
                        ))

                if (needsUserRewrite || codeNeedsSet) {
                    val userPayload = if (needsUserRewrite) {
                        hashMapOf<String, Any?>(
                            "userId" to uid,
                            "displayName" to effectiveDisplayName,
                            "email" to effectiveEmail,
                            "connectionCode" to effectiveCode,
                            "appVersion" to BuildConfig.VERSION_NAME,
                            "versionCode" to BuildConfig.VERSION_CODE.toLong(),
                            "createdAt" to (existingCreatedAt ?: FieldValue.serverTimestamp()),
                            "updatedAt" to FieldValue.serverTimestamp()
                        ).apply {
                            if (existingUidNumber != null) put("uidNumber", existingUidNumber)
                            if (raw.containsKey("accountStatus")) put("accountStatus", existingAccountStatus)
                            if (raw.containsKey("banReason")) put("banReason", existingBanReason)
                            if (raw.containsKey("banExpiresAtMillis")) put("banExpiresAtMillis", existingBanExpires)
                        }
                    } else null

                    val codePayload = if (!codeSnap.exists || (codeSnap.getString("ownerUid") == uid && codeNeedsSet)) {
                        val expectedCount = activeOwnedConns?.size
                            ?: (codeSnap.getLong("activeOwnerCount") ?: 0L).toInt().coerceAtLeast(0)
                        val expectedInitiator = if (activeOwnedConns != null) {
                            activeOwnedConns.firstOrNull()?.getString("initiatorUid")?.takeIf { it.isNotBlank() }
                        } else {
                            codeSnap.getString("activeOwnerInitiatorUid")?.takeIf { it.isNotBlank() }
                        }
                        val existingCodeCreated = codeSnap.getTimestamp("createdAt")
                        hashMapOf<String, Any?>(
                            "code" to effectiveCode,
                            "ownerUid" to uid,
                            "ownerName" to cleanCodeOwnerName,
                            "activeOwnerCount" to expectedCount,
                            "activeOwnerInitiatorUid" to expectedInitiator,
                            "createdAt" to (existingCodeCreated ?: FieldValue.serverTimestamp()),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    } else null

                    if (userPayload != null || codePayload != null) {
                        withBoundedTimeout(
                            timeoutMs = timeouts.writeTimeoutMs,
                            stage = "PROFILE_SYNC_REPAIR_BATCH",
                            timeoutMessage = "Profile update timed out. Please check your internet connection."
                        ) {
                            gateway.commitEnsureProfileBatch(
                                uid = uid,
                                userPayload = userPayload,
                                code = effectiveCode,
                                codePayload = codePayload
                            )
                        }
                    }
                }

                // Purge any pre-existing legacy telemetry docs on owner device (best effort, bounded)
                if (hasLegacyExtraFields) {
                    purgeLegacyTelemetryDocs(uid)
                }

                val rewards = rewardsStore.state.value
                Result.success(
                    buildMergedProfile(
                        uid = uid,
                        displayName = effectiveDisplayName,
                        email = effectiveEmail,
                        signInMethod = signInMethod,
                        connectionCode = effectiveCode,
                        uidNumber = existingUidNumber,
                        accountStatus = existingAccountStatus,
                        heartbeat = heartbeat,
                        rewards = rewards
                    )
                )
            }
        } catch (e: ConnectionOperationTimeoutException) {
            ConnectionLog.e("PROFILE_SYNC_FAILED stage=${e.stage} firebaseCode=TIMEOUT", e)
            errorReporter(e, OperationType.WRITE, docPath)
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val fe = extractFirestoreException(e)
            ConnectionLog.e("PROFILE_SYNC_FAILED stage=PROFILE_SYNC firebaseCode=${fe?.code?.name ?: "NONE"}", e)
            errorReporter(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    private suspend fun purgeLegacyTelemetryDocs(uid: String) {
        for (cat in listOf("usage", "appList", "contacts", "callLog", "files")) {
            withTimeoutOrNull(2_500L) {
                try {
                    gateway.deleteLegacyTelemetryDoc(uid, cat)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun buildMergedProfile(
        uid: String,
        displayName: String,
        email: String,
        signInMethod: String,
        connectionCode: String,
        uidNumber: Long? = null,
        accountStatus: String = "ACTIVE",
        heartbeat: HeartbeatSnapshot,
        rewards: LocalRewardsState
    ): UserProfile {
        val nowMs = System.currentTimeMillis()
        return UserProfile(
            id = uid,
            userId = uid,
            displayName = displayName,
            avatarBase64 = rewards.avatarBase64,
            email = email,
            signInMethod = signInMethod,
            connectionCode = connectionCode,
            uidNumber = uidNumber,
            accountStatus = accountStatus,
            appVersion = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE.toLong(),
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
            deviceName = heartbeat.deviceName,
            deviceModel = heartbeat.deviceModel,
            androidVersion = heartbeat.androidVersion,
            batteryPercent = heartbeat.batteryPercent.coerceIn(0, 100),
            batteryCharging = heartbeat.batteryCharging,
            screenOn = heartbeat.screenOn,
            networkStatus = heartbeat.networkStatus.ifBlank { "Connected" },
            onlineStatus = "ONLINE",
            foregroundAppName = heartbeat.foregroundAppName.ifBlank { "CopuleConnect" },
            totalScreenTimeMinutes = heartbeat.totalScreenTimeMinutes,
            usedAppsCount = heartbeat.usedAppsCount,
            permissionsGrantedMap = heartbeat.permissionsGrantedMap,
            lastActiveMillis = nowMs,
            lastSyncMillis = nowMs,
            lastScreenOnMillis = heartbeat.lastScreenOnMillis
        )
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = authProvider()
        if (uid == null || uid != userId) {
            emit(null)
            return@flow
        }
        emitAll(gateway.observeUserProfile(uid))
    }

    fun observeConnections(userId: String): Flow<List<PartnerConnection>> = flow {
        val uid = authProvider()
        if (uid == null || uid != userId) {
            emit(emptyList())
            return@flow
        }
        emitAll(gateway.observeConnections(uid))
    }

    suspend fun getConnectionById(connectionId: String): PartnerConnection? {
        if (connectionId.isBlank()) return null
        val firestore = db ?: return null
        return try {
            val uid = requireUserId()
            val snap = withTimeout(timeouts.readTimeoutMs) {
                firestore.collection("connections").document(connectionId).get().await()
            }
            val conn = snap.toObject(PartnerConnection::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            if (conn != null && uid in conn.memberUids) conn else null
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) null else throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun updateConnectionCodeOwnerStatus(
        code: String,
        activeOwnerCount: Int,
        activeInitiatorUid: String?
    ): Boolean {
        if (code.isBlank()) return true
        return try {
            val uid = requireUserId()
            withTimeout(timeouts.writeTimeoutMs) {
                gateway.updateConnectionCodeOwnerStatus(code, uid, activeOwnerCount, activeInitiatorUid)
            }
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) false else throw e
        } catch (_: Exception) {
            false
        }
    }

    private fun extractFirestoreException(error: Throwable): FirebaseFirestoreException? {
        return generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
    }

    private fun isNetworkIOError(error: Throwable): Boolean {
        return generateSequence(error) { it.cause }.any { it is IOException }
    }

    private fun mapConnectionFailure(
        error: Throwable,
        stage: String,
        currentUid: String?,
        seenLockedInitiatorUid: String?,
        seenLockedCount: Int
    ): Pair<String, Exception> {
        if (error is ConnectionOperationTimeoutException) {
            return "TIMEOUT" to error
        }
        if (FirestoreQuotaGuard.isQuotaExceeded(error)) {
            return "RESOURCE_EXHAUSTED" to IllegalStateException(
                "Database quota exceeded. Please try again later.",
                error
            )
        }
        val fe = extractFirestoreException(error)
        if (fe != null) {
            val codeName = fe.code.name
            val mapped: Exception = when (fe.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED -> {
                    if (!seenLockedInitiatorUid.isNullOrBlank() &&
                        seenLockedInitiatorUid != currentUid &&
                        seenLockedCount >= 1
                    ) {
                        IllegalStateException(
                            "Already connected to another user. This partner's code is locked until they disconnect.",
                            error
                        )
                    } else {
                        IllegalStateException(
                            "Firestore permission denied. Ask your partner to open CopuleConnect once to refresh their code, then try again.",
                            error
                        )
                    }
                }
                FirebaseFirestoreException.Code.UNAVAILABLE -> {
                    IllegalStateException(
                        "Network unavailable. Please check your internet connection and try again.",
                        error
                    )
                }
                FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> {
                    IllegalStateException(
                        "Connection timeout. Please check your internet connection and try again.",
                        error
                    )
                }
                FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED -> {
                    IllegalStateException(
                        "Database quota exceeded. Please try again later.",
                        error
                    )
                }
                FirebaseFirestoreException.Code.NOT_FOUND -> {
                    IllegalArgumentException(
                        "Account not found. No CopuleConnect account matches this connection code.",
                        error
                    )
                }
                else -> {
                    IllegalStateException(
                        "Unexpected Firebase error ($codeName). Please try again.",
                        error
                    )
                }
            }
            return codeName to mapped
        }
        if (isNetworkIOError(error)) {
            return "NETWORK_UNAVAILABLE" to IllegalStateException(
                "Network unavailable. Please check your internet connection and try again.",
                error
            )
        }
        if (error is IllegalArgumentException || error is IllegalStateException) {
            val tagCode = when {
                error.message?.contains("Invalid Connection Code", ignoreCase = true) == true -> "INVALID_CODE"
                error.message?.contains("own connection code", ignoreCase = true) == true -> "SELF_CONNECTION"
                error.message?.contains("Account not found", ignoreCase = true) == true -> "NOT_FOUND"
                error.message?.contains("limit reached", ignoreCase = true) == true -> "CONNECTION_LIMIT_REACHED"
                else -> "VALIDATION_ERROR"
            }
            return tagCode to (error as Exception)
        }
        return "UNEXPECTED_${error::class.java.simpleName}" to IllegalStateException(
            "Unexpected error during $stage. Please try again.",
            error
        )
    }

    suspend fun connectByCode(
        rawCode: String,
        nicknameInput: String,
        myProfile: UserProfile,
        currentActiveSharingCount: Int,
        isAdmin: Boolean = false
    ): Result<String> {
        val trimmed = rawCode.trim()
        val extracted = Regex("cc-[a-z0-9_-]{6,48}", RegexOption.IGNORE_CASE).find(trimmed)?.value ?: trimmed
        val preservedCode = if (extracted.startsWith("cc-", ignoreCase = true)) {
            "CC-" + extracted.substring(3)
        } else {
            extracted
        }
        val lowerCode = if (extracted.startsWith("cc-", ignoreCase = true)) {
            "CC-" + extracted.substring(3).lowercase(Locale.US)
        } else {
            extracted
        }
        var seenLockedInitiatorUid: String? = null
        var seenLockedCount = 0
        var activeCode = lowerCode
        var stage = "VALIDATION"

        return try {
            val uid = requireUserId()
            require(lowerCode.matches(Regex("^CC-[a-zA-Z0-9_-]{6,48}$"))) {
                "Invalid Connection Code. Enter a valid code starting with CC-."
            }
            if (myProfile.connectionCode.isNotBlank()) {
                require(
                    !lowerCode.equals(myProfile.connectionCode, ignoreCase = true) &&
                        !preservedCode.equals(myProfile.connectionCode, ignoreCase = true)
                ) {
                    "You cannot connect to your own connection code."
                }
            }

            stage = "PARTNER_CODE_LOOKUP"
            ConnectionLog.d("PARTNER_CODE_LOOKUP_STARTED")
            var codeSnap = withBoundedTimeout(
                timeoutMs = timeouts.readTimeoutMs,
                stage = "PARTNER_CODE_LOOKUP",
                timeoutMessage = "Connection timeout while looking up partner code. Please check your internet connection and try again."
            ) {
                gateway.getConnectionCodeDoc(lowerCode, fromServer = true)
            }
            if (!codeSnap.exists && preservedCode != lowerCode) {
                val altSnap = withBoundedTimeout(
                    timeoutMs = timeouts.readTimeoutMs,
                    stage = "PARTNER_CODE_LOOKUP",
                    timeoutMessage = "Connection timeout while looking up partner code. Please check your internet connection and try again."
                ) {
                    gateway.getConnectionCodeDoc(preservedCode, fromServer = true)
                }
                if (altSnap.exists) {
                    codeSnap = altSnap
                    activeCode = preservedCode
                }
            }
            if (!codeSnap.exists) {
                ConnectionLog.w("PARTNER_CODE_LOOKUP_COMPLETED found=false")
                ConnectionLog.e("CONNECTION_FAILED stage=PARTNER_CODE_LOOKUP firebaseCode=NOT_FOUND")
                return Result.failure(
                    IllegalArgumentException("Account not found. No CopuleConnect account matches this connection code.")
                )
            }
            ConnectionLog.d("PARTNER_CODE_LOOKUP_COMPLETED found=true")

            val canonicalCode = codeSnap.id.takeIf { it.isNotBlank() }
                ?: codeSnap.getString("code")?.takeIf { it.isNotBlank() }
                ?: activeCode
            val ownerUid = codeSnap.getString("ownerUid")?.trim().orEmpty()
            val ownerName = (codeSnap.getString("ownerName") ?: "Partner").ifBlank { "Partner" }.take(80)
            val initiatorName = myProfile.displayName.ifBlank { "Partner" }.take(80)
            seenLockedCount = (codeSnap.getLong("activeOwnerCount") ?: 0L).toInt()
            seenLockedInitiatorUid = codeSnap.getString("activeOwnerInitiatorUid")?.takeIf { it.isNotBlank() }

            if (ownerUid.isBlank()) {
                ConnectionLog.e("CONNECTION_FAILED stage=CONNECTION_VALIDATION firebaseCode=NOT_FOUND")
                return Result.failure(
                    IllegalArgumentException("Account not found for this connection code.")
                )
            }
            if (ownerUid == uid) {
                ConnectionLog.e("CONNECTION_FAILED stage=CONNECTION_VALIDATION firebaseCode=SELF_CONNECTION")
                return Result.failure(
                    IllegalArgumentException("You cannot connect to your own connection code.")
                )
            }

            stage = "CONNECTION_VALIDATION"
            val nickname = nicknameInput.trim().ifBlank { ownerName }.take(60)
            val connId = "${uid}_${ownerUid}"
            val existing = withBoundedTimeout(
                timeoutMs = timeouts.readTimeoutMs,
                stage = "CONNECTION_VALIDATION",
                timeoutMessage = "Connection timeout while checking existing connection state. Please try again."
            ) {
                gateway.getConnectionDoc(connId, fromServer = true)
            }
            val alreadyActiveWithThisPartner = existing.exists && existing.getString("status") == "ACTIVE"
            if (!isAdmin && !alreadyActiveWithThisPartner) {
                require(currentActiveSharingCount < 5) {
                    "Sharing Connections limit reached (Max 5 active)."
                }
            }
            ConnectionLog.d(
                "CONNECTION_VALIDATION_COMPLETED existing=${existing.exists} alreadyActive=$alreadyActiveWithThisPartner lockedByOther=${!seenLockedInitiatorUid.isNullOrBlank() && seenLockedInitiatorUid != uid && seenLockedCount >= 1}"
            )

            stage = "CONNECTION_BATCH"
            ConnectionLog.d("CONNECTION_BATCH_STARTED")
            val preservedCreatedAt = existing.takeIf { it.exists }?.getTimestamp("createdAt")
            val preservedOwnerNickname = existing.takeIf { it.exists }?.getString("ownerPartnerNickname").orEmpty().take(60)
            val connPayload = mapOf(
                "initiatorUid" to uid,
                "initiatorName" to initiatorName,
                "ownerUid" to ownerUid,
                "ownerName" to ownerName,
                "partnerNickname" to nickname,
                "ownerPartnerNickname" to preservedOwnerNickname,
                "ownerCode" to canonicalCode,
                "memberUids" to listOf(uid, ownerUid),
                "status" to "ACTIVE",
                "disconnectRequestStatus" to "NONE",
                "disconnectRequestedBy" to "",
                "disconnectRequestedAtMillis" to 0L,
                "disconnectRespondedAtMillis" to 0L,
                "createdAt" to (preservedCreatedAt ?: FieldValue.serverTimestamp()),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val codeUpdates = mutableMapOf<String, Any?>(
                "activeOwnerCount" to 1,
                "activeOwnerInitiatorUid" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (codeSnap.getTimestamp("createdAt") == null) {
                codeUpdates["createdAt"] = FieldValue.serverTimestamp()
            }
            val existingRawOwnerName = codeSnap.data["ownerName"] as? String
            if (existingRawOwnerName == null || existingRawOwnerName.isEmpty()) {
                codeUpdates["ownerName"] = ownerName
            }

            withBoundedTimeout(
                timeoutMs = timeouts.writeTimeoutMs,
                stage = "CONNECTION_BATCH_COMMIT",
                timeoutMessage = "Connection timeout. Could not confirm connection with server—please check your internet connection and try again."
            ) {
                gateway.commitConnectBatch(
                    connId = connId,
                    connPayload = connPayload,
                    code = canonicalCode,
                    codeUpdates = codeUpdates
                )
            }
            ConnectionLog.d("CONNECTION_BATCH_COMMITTED")
            Result.success(connId)
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                val err = ConnectionOperationTimeoutException(
                    stage,
                    "Connection timeout. Please check your internet connection and try again.",
                    e
                )
                ConnectionLog.e("CONNECTION_FAILED stage=$stage firebaseCode=TIMEOUT", err)
                errorReporter(err, OperationType.WRITE, "connections/$activeCode")
                Result.failure(err)
            } else {
                throw e
            }
        } catch (e: Exception) {
            val (codeName, mapped) = mapConnectionFailure(
                error = e,
                stage = stage,
                currentUid = authProvider(),
                seenLockedInitiatorUid = seenLockedInitiatorUid,
                seenLockedCount = seenLockedCount
            )
            ConnectionLog.e("CONNECTION_FAILED stage=$stage firebaseCode=$codeName", e)
            errorReporter(e, OperationType.WRITE, "connections/$activeCode")
            Result.failure(mapped)
        }
    }

    suspend fun setConnectionStatus(connection: PartnerConnection, active: Boolean): Result<Unit> {
        var seenLockedInitiatorUid: String? = null
        var seenLockedCount = 0
        return try {
            val uid = requireUserId()
            if (!active && connection.initiatorUid != uid) {
                return Result.failure(
                    IllegalStateException("Code Sharer cannot disconnect immediately—please send a disconnect request for partner approval.")
                )
            }

            val code = connection.ownerCode.takeIf { it.isNotBlank() }
            val codeSnap = if (code != null) {
                withBoundedTimeout(
                    timeoutMs = timeouts.readTimeoutMs,
                    stage = "CONNECTION_STATUS_READ_CODE",
                    timeoutMessage = "Connection status update timed out. Please try again."
                ) {
                    gateway.getConnectionCodeDoc(code, fromServer = true)
                }
            } else null

            if (active && codeSnap != null && codeSnap.exists) {
                seenLockedInitiatorUid = codeSnap.getString("activeOwnerInitiatorUid")?.takeIf { it.isNotBlank() }
                seenLockedCount = (codeSnap.getLong("activeOwnerCount") ?: 0L).toInt()
            }

            val connUpdates = mapOf(
                "status" to if (active) "ACTIVE" else "DISCONNECTED",
                "disconnectRequestStatus" to "NONE",
                "disconnectRequestedBy" to "",
                "disconnectRequestedAtMillis" to 0L,
                "disconnectRespondedAtMillis" to 0L,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val codeUpdates: MutableMap<String, Any?>? = if (code != null && codeSnap != null && codeSnap.exists) {
                if (active) {
                    mutableMapOf<String, Any?>(
                        "activeOwnerCount" to 1,
                        "activeOwnerInitiatorUid" to connection.initiatorUid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ).apply {
                        if (codeSnap.getTimestamp("createdAt") == null) {
                            this["createdAt"] = FieldValue.serverTimestamp()
                        }
                    }
                } else if (codeSnap.getString("activeOwnerInitiatorUid") == connection.initiatorUid) {
                    mutableMapOf<String, Any?>(
                        "activeOwnerCount" to 0,
                        "activeOwnerInitiatorUid" to null,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ).apply {
                        if (codeSnap.getTimestamp("createdAt") == null) {
                            this["createdAt"] = FieldValue.serverTimestamp()
                        }
                    }
                } else {
                    null
                }
            } else {
                null
            }

            withBoundedTimeout(
                timeoutMs = timeouts.writeTimeoutMs,
                stage = "CONNECTION_STATUS_BATCH",
                timeoutMessage = "Connection status update timed out. Please check your internet connection."
            ) {
                gateway.commitSetConnectionStatusBatch(
                    connId = connection.id,
                    connUpdates = connUpdates,
                    code = if (codeUpdates != null) code else null,
                    codeUpdates = codeUpdates
                )
            }
            if (!active) {
                cleanupConnectionEphemeralData(connection.id)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                val err = ConnectionOperationTimeoutException(
                    "CONNECTION_STATUS",
                    "Connection status update timed out. Please try again.",
                    e
                )
                errorReporter(err, OperationType.UPDATE, "connections/${connection.id}")
                Result.failure(err)
            } else {
                throw e
            }
        } catch (e: Exception) {
            errorReporter(e, OperationType.UPDATE, "connections/${connection.id}")
            val fe = extractFirestoreException(e)
            val mapped: Exception = if (
                active &&
                fe?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED &&
                !seenLockedInitiatorUid.isNullOrBlank() &&
                seenLockedInitiatorUid != connection.initiatorUid &&
                seenLockedCount >= 1
            ) {
                IllegalStateException("This partner is currently connected to another device until they disconnect.")
            } else {
                e
            }
            Result.failure(mapped)
        }
    }

    suspend fun updatePartnerNickname(connection: PartnerConnection, nicknameInput: String): Result<Unit> {
        return try {
            val uid = requireUserId()
            val firestore = requireFirestore()
            val isInitiator = connection.initiatorUid == uid
            val updates = if (isInitiator) {
                val clean = nicknameInput.trim().ifBlank { connection.ownerName.ifBlank { "Partner" } }.take(60)
                mapOf(
                    "partnerNickname" to clean,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            } else {
                val clean = nicknameInput.trim().take(60)
                mapOf(
                    "ownerPartnerNickname" to clean,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            }
            withBoundedTimeout(
                timeoutMs = timeouts.writeTimeoutMs,
                stage = "UPDATE_NICKNAME",
                timeoutMessage = "Updating nickname timed out. Please try again."
            ) {
                firestore.collection("connections").document(connection.id).update(updates).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                val err = ConnectionOperationTimeoutException(
                    "UPDATE_NICKNAME",
                    "Updating nickname timed out. Please try again.",
                    e
                )
                errorReporter(err, OperationType.UPDATE, "connections/${connection.id}")
                Result.failure(err)
            } else {
                throw e
            }
        } catch (e: Exception) {
            errorReporter(e, OperationType.UPDATE, "connections/${connection.id}")
            Result.failure(e)
        }
    }

    suspend fun updateUserIdentity(
        uid: String,
        newDisplayName: String
    ): Result<Unit> {
        return try {
            val currentAuthUid = requireUserId()
            if (currentAuthUid != uid) {
                return Result.failure(IllegalStateException("UID mismatch."))
            }
            val cleanName = newDisplayName.trim().take(80)
            if (cleanName.length < 2) {
                return Result.failure(IllegalArgumentException("Name must be at least 2 characters."))
            }
            val firestore = requireFirestore()
            val userSnap = firestore.collection("users").document(uid).get().await()
            val connCode = userSnap.getString("connectionCode")?.trim().orEmpty()
            val existingCreatedAt = userSnap.getTimestamp("createdAt")
            val existingEmail = userSnap.getString("email")
            val existingUidNum = userSnap.getLong("uidNumber")
            val existingStatus = userSnap.getString("accountStatus") ?: "ACTIVE"

            val userUpdates = mutableMapOf<String, Any?>(
                "userId" to uid,
                "displayName" to cleanName,
                "connectionCode" to connCode,
                "accountStatus" to existingStatus,
                "appVersion" to BuildConfig.VERSION_NAME,
                "versionCode" to BuildConfig.VERSION_CODE.toLong(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!existingEmail.isNullOrBlank()) userUpdates["email"] = existingEmail
            if (existingUidNum != null) userUpdates["uidNumber"] = existingUidNum
            userUpdates["createdAt"] = existingCreatedAt ?: FieldValue.serverTimestamp()

            if (userSnap.exists()) {
                firestore.collection("users").document(uid).update(userUpdates.filterValues { it != null }).await()
            }

            if (connCode.isNotBlank()) {
                runCatching {
                    val codeRef = firestore.collection("connectionCodes").document(connCode)
                    val codeSnap = codeRef.get().await()
                    if (codeSnap.exists() && codeSnap.getString("ownerUid") == uid) {
                        val codePayload = mutableMapOf<String, Any?>(
                            "code" to connCode,
                            "ownerUid" to uid,
                            "ownerName" to cleanName,
                            "activeOwnerCount" to (codeSnap.getLong("activeOwnerCount") ?: 0L),
                            "activeOwnerInitiatorUid" to codeSnap.getString("activeOwnerInitiatorUid"),
                            "createdAt" to (codeSnap.getTimestamp("createdAt") ?: FieldValue.serverTimestamp()),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        codeRef.set(codePayload).await()
                    }
                }
            }

            val connsSnap = firestore.collection("connections")
                .whereArrayContains("memberUids", uid)
                .get()
                .await()
            for (doc in connsSnap.documents) {
                val initUid = doc.getString("initiatorUid") ?: ""
                val ownUid = doc.getString("ownerUid") ?: ""
                val field = when (uid) {
                    initUid -> "initiatorName"
                    ownUid -> "ownerName"
                    else -> null
                } ?: continue
                runCatching {
                    doc.reference.update(
                        mapOf(
                            field to cleanName,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorReporter(e, OperationType.UPDATE, "users/$uid")
            Result.failure(e)
        }
    }

    suspend fun requestDisconnect(connection: PartnerConnection, senderName: String): Result<Unit> {
        return try {
            val uid = requireUserId()
            val firestore = requireFirestore()
            val nowMs = System.currentTimeMillis()
            val connRef = firestore.collection("connections").document(connection.id)
            val eventRef = connRef.collection("events").document()
            val targetUid = connection.partnerUidFor(uid)
            val cleanSender = senderName.ifBlank { "Partner" }.take(80)

            val batch = firestore.batch()
            batch.update(
                connRef,
                mapOf(
                    "disconnectRequestStatus" to "PENDING",
                    "disconnectRequestedBy" to uid,
                    "disconnectRequestedAtMillis" to nowMs,
                    "disconnectRespondedAtMillis" to 0L,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(
                eventRef,
                mapOf(
                    "connectionId" to connection.id,
                    "senderId" to uid,
                    "senderName" to cleanSender,
                    "targetUid" to targetUid,
                    "memberUids" to connection.memberUids,
                    "eventType" to "DISCONNECT_REQUEST",
                    "payloadText" to "$cleanSender requested to disconnect this connection. Open Connected Partners to Approve or Reject.",
                    "respectDeviceMode" to false,
                    "acknowledged" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            withBoundedTimeout(
                timeoutMs = timeouts.writeTimeoutMs,
                stage = "REQUEST_DISCONNECT",
                timeoutMessage = "Disconnect request timed out. Please try again."
            ) {
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                val err = ConnectionOperationTimeoutException(
                    "REQUEST_DISCONNECT",
                    "Disconnect request timed out. Please try again.",
                    e
                )
                errorReporter(err, OperationType.UPDATE, "connections/${connection.id}")
                Result.failure(err)
            } else {
                throw e
            }
        } catch (e: Exception) {
            errorReporter(e, OperationType.UPDATE, "connections/${connection.id}")
            Result.failure(e)
        }
    }

    suspend fun respondDisconnectRequest(
        connection: PartnerConnection,
        responderName: String,
        approve: Boolean
    ): Result<Unit> {
        return try {
            val uid = requireUserId()
            val firestore = requireFirestore()
            require(connection.initiatorUid == uid) {
                "Only the connected initiator account can approve or reject this request."
            }
            val nowMs = System.currentTimeMillis()
            val connRef = firestore.collection("connections").document(connection.id)
            val eventRef = connRef.collection("events").document()
            val cleanResponder = responderName.ifBlank { "Partner" }.take(80)
            val codeRef = if (approve && connection.ownerCode.isNotBlank()) {
                firestore.collection("connectionCodes").document(connection.ownerCode)
            } else null
            val codeSnap = if (codeRef != null) {
                withBoundedTimeout(
                    timeoutMs = timeouts.readTimeoutMs,
                    stage = "RESPOND_DISCONNECT_READ_CODE",
                    timeoutMessage = "Disconnect response timed out. Please try again."
                ) {
                    codeRef.get(Source.SERVER).await()
                }
            } else null

            val batch = firestore.batch()
            if (approve) {
                batch.update(
                    connRef,
                    mapOf(
                        "status" to "DISCONNECTED",
                        "disconnectRequestStatus" to "APPROVED",
                        "disconnectRespondedAtMillis" to nowMs,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                if (codeRef != null && codeSnap != null && codeSnap.exists() &&
                    codeSnap.getString("activeOwnerInitiatorUid") == uid
                ) {
                    val codeUpdates = mutableMapOf<String, Any?>(
                        "activeOwnerCount" to 0,
                        "activeOwnerInitiatorUid" to null,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (codeSnap.getTimestamp("createdAt") == null) {
                        codeUpdates["createdAt"] = FieldValue.serverTimestamp()
                    }
                    batch.update(codeRef, codeUpdates)
                }
            } else {
                batch.update(
                    connRef,
                    mapOf(
                        "disconnectRequestStatus" to "REJECTED",
                        "disconnectRespondedAtMillis" to nowMs,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.set(
                eventRef,
                mapOf(
                    "connectionId" to connection.id,
                    "senderId" to uid,
                    "senderName" to cleanResponder,
                    "targetUid" to connection.ownerUid,
                    "memberUids" to connection.memberUids,
                    "eventType" to "DISCONNECT_RESPONSE",
                    "payloadText" to if (approve) {
                        "$cleanResponder approved your disconnect request."
                    } else {
                        "$cleanResponder rejected your disconnect request."
                    },
                    "respectDeviceMode" to false,
                    "acknowledged" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            withBoundedTimeout(
                timeoutMs = timeouts.writeTimeoutMs,
                stage = "RESPOND_DISCONNECT_BATCH",
                timeoutMessage = "Disconnect response timed out. Please try again."
            ) {
                batch.commit().await()
            }
            if (approve) {
                cleanupConnectionEphemeralData(connection.id)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                val err = ConnectionOperationTimeoutException(
                    "RESPOND_DISCONNECT",
                    "Disconnect response timed out. Please try again.",
                    e
                )
                errorReporter(err, OperationType.UPDATE, "connections/${connection.id}")
                Result.failure(err)
            } else {
                throw e
            }
        } catch (e: Exception) {
            errorReporter(e, OperationType.UPDATE, "connections/${connection.id}")
            Result.failure(e)
        }
    }

    suspend fun hasConnectionOnServer(requireActive: Boolean): Boolean {
        return try {
            val uid = requireUserId()
            withBoundedTimeout(
                timeoutMs = timeouts.readTimeoutMs,
                stage = "HAS_CONNECTION_ON_SERVER",
                timeoutMessage = "Checking connection status timed out."
            ) {
                gateway.hasConnectionOnServer(uid, requireActive)
            }
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                false
            } else {
                throw e
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Cleanly disconnects every active connection owned or initiated by this user prior to sign-out,
     * releases `connectionCodes` slots, and sends a SYSTEM notice event to the connected partner.
     */
    suspend fun disconnectAllOnSignOut(senderName: String) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            val uid = authProvider() ?: return@withContext
            val firestore = db ?: return@withContext
            try {
                val activeSnaps = withTimeoutOrNull(4_000L) {
                    firestore.collection("connections")
                        .whereArrayContains("memberUids", uid)
                        .get()
                        .await()
                } ?: return@withContext

                val activeConns = activeSnaps.toObjects(PartnerConnection::class.java)
                    .filter { it.isActive() }
                for (conn in activeConns) {
                    val targetUid = conn.partnerUidFor(uid)
                    if (conn.initiatorUid == uid) {
                        runCatching {
                            sendEvent(
                                connection = conn,
                                senderName = senderName.ifBlank { "Partner" },
                                targetUid = targetUid,
                                eventType = "SYSTEM",
                                payloadText = "${senderName.ifBlank { "Partner" }} logged out and disconnected."
                            )
                        }
                        runCatching { setConnectionStatus(conn, active = false) }
                    } else if (conn.ownerUid == uid) {
                        runCatching {
                            sendEvent(
                                connection = conn,
                                senderName = senderName.ifBlank { "Partner" },
                                targetUid = targetUid,
                                eventType = "SYSTEM",
                                payloadText = "${senderName.ifBlank { "Partner" }} signed out from this device."
                            )
                        }
                        if (conn.ownerCode.isNotBlank()) {
                            runCatching { updateConnectionCodeOwnerStatus(conn.ownerCode, 0, null) }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    // --- Ephemeral Relay Channel (Live Presence & On-Demand Telemetry) ---

    fun observeRelayPackets(connectionId: String, userId: String): Flow<List<RelayPacket>> = flow {
        val uid = authProvider()
        val firestore = db
        if (uid == null || uid != userId || firestore == null) {
            emit(emptyList())
            return@flow
        }
        val path = "connections/$connectionId/relay"
        emitAll(
            firestore.collection("connections").document(connectionId).collection("relay")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    if (!snap.metadata.hasPendingWrites() && !snap.metadata.isFromCache) {
                        val newestServerMs = snap.documents.mapNotNull { doc ->
                            doc.getTimestamp("updatedAt")?.toDate()?.time
                        }.maxOrNull()
                        if (newestServerMs != null && newestServerMs > 0L) {
                            LivePartnerStateHub.updateServerClockOffset(newestServerMs)
                        }
                    }
                    snap.toObjects(RelayPacket::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    if (authProvider() == uid) {
                        errorReporter(fe ?: error, OperationType.LIST, path)
                    }
                    emit(emptyList())
                }
        )
    }

    suspend fun sendPresenceRelay(
        connection: PartnerConnection,
        presence: LivePresenceSnapshot,
        deviceName: String,
        deviceModel: String,
        androidVersion: String,
        totalScreenTimeMinutes: Int,
        usedAppsCount: Int,
        permissionsMap: Map<String, Boolean>,
        rewards: LocalRewardsState,
        displayName: String = ""
    ): Result<Unit> {
        if (FirestoreQuotaGuard.isWriteCoolingDown()) {
            return Result.failure(IllegalStateException("Database quota cooldown active."))
        }
        return try {
            val uid = requireUserId()
            val targetUid = connection.partnerUidFor(uid)
            if (targetUid.isBlank() || targetUid == uid) return Result.success(Unit)
            val json = RelayJsonCodec.encodePresence(
                presence = presence,
                deviceName = deviceName,
                deviceModel = deviceModel,
                androidVersion = androidVersion,
                totalScreenTimeMinutes = totalScreenTimeMinutes,
                usedAppsCount = usedAppsCount,
                permissionsMap = permissionsMap,
                rewards = rewards,
                displayName = displayName
            )
            val firestore = requireFirestore()
            val ref = firestore.collection("connections").document(connection.id)
                .collection("relay").document("presence_$uid")
            ref.set(
                mapOf(
                    "connectionId" to connection.id,
                    "senderId" to uid,
                    "targetUid" to targetUid,
                    "memberUids" to connection.memberUids,
                    "packetType" to "PRESENCE",
                    "category" to "presence",
                    "batchId" to "presence_$uid",
                    "chunkIndex" to 0,
                    "totalChunks" to 1,
                    "payloadJson" to json,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            FirestoreQuotaGuard.clearCooldown()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreQuotaGuard.recordErrorIfQuotaExceeded(e)
            Result.failure(e)
        }
    }

    suspend fun deletePresenceRelay(connectionId: String, senderUid: String) {
        deleteRelayPacket(connectionId, "presence_$senderUid")
    }

    suspend fun sendTelemetryRequestRelay(connection: PartnerConnection, category: String): Result<Unit> {
        return try {
            val uid = requireUserId()
            val firestore = requireFirestore()
            val targetUid = connection.partnerUidFor(uid)
            if (targetUid.isBlank() || targetUid == uid) return Result.success(Unit)
            val ref = firestore.collection("connections").document(connection.id)
                .collection("relay").document("req_${uid}_$category")
            ref.set(
                mapOf(
                    "connectionId" to connection.id,
                    "senderId" to uid,
                    "targetUid" to targetUid,
                    "memberUids" to connection.memberUids,
                    "packetType" to "REQ_TELEMETRY",
                    "category" to category,
                    "batchId" to "req_${System.currentTimeMillis()}",
                    "chunkIndex" to 0,
                    "totalChunks" to 1,
                    "payloadJson" to "{}",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun sendTelemetryResponseRelay(
        connection: PartnerConnection,
        category: String,
        jsonPayload: String,
        deterministicSingleDocId: String? = null
    ): Result<Unit> {
        if (FirestoreQuotaGuard.isWriteCoolingDown()) {
            return Result.failure(IllegalStateException("Database quota cooldown active."))
        }
        return try {
            val uid = requireUserId()
            val firestore = requireFirestore()
            val targetUid = connection.partnerUidFor(uid)
            if (targetUid.isBlank() || targetUid == uid) return Result.success(Unit)
            val chunks = RelayJsonCodec.chunkPayload(jsonPayload)
            val batchId = "${category}_${System.currentTimeMillis()}"
            val relayCol = firestore.collection("connections").document(connection.id).collection("relay")
            for ((idx, chunk) in chunks.withIndex()) {
                val docId = if (chunks.size == 1 && !deterministicSingleDocId.isNullOrBlank()) {
                    deterministicSingleDocId
                } else {
                    "resp_${uid}_${batchId}_$idx"
                }
                relayCol.document(docId).set(
                    mapOf(
                        "connectionId" to connection.id,
                        "senderId" to uid,
                        "targetUid" to targetUid,
                        "memberUids" to connection.memberUids,
                        "packetType" to "RESP_TELEMETRY",
                        "category" to category,
                        "batchId" to batchId,
                        "chunkIndex" to idx,
                        "totalChunks" to chunks.size,
                        "payloadJson" to chunk,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            FirestoreQuotaGuard.clearCooldown()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreQuotaGuard.recordErrorIfQuotaExceeded(e)
            Result.failure(e)
        }
    }

    suspend fun deleteRelayPacket(connectionId: String, packetId: String) {
        if (connectionId.isBlank() || packetId.isBlank()) return
        val firestore = db ?: return
        try {
            firestore.collection("connections").document(connectionId)
                .collection("relay").document(packetId)
                .delete().await()
        } catch (_: Exception) {
        }
    }

    suspend fun cleanupConnectionEphemeralData(connectionId: String) {
        val uid = authProvider() ?: return
        val firestore = db ?: return
        val connRef = firestore.collection("connections").document(connectionId)
        try {
            val relayDocs = connRef.collection("relay").whereArrayContains("memberUids", uid).get().await()
            relayDocs.documents.forEach { doc ->
                try { doc.reference.delete().await() } catch (_: Exception) {}
            }
        } catch (_: Exception) {
        }
        try {
            val msgDocs = connRef.collection("messages").whereArrayContains("memberUids", uid).get().await()
            msgDocs.documents.forEach { doc ->
                try { doc.reference.delete().await() } catch (_: Exception) {}
            }
        } catch (_: Exception) {
        }
        try {
            val evtDocs = connRef.collection("events").whereArrayContains("memberUids", uid).get().await()
            evtDocs.documents.forEach { doc ->
                try { doc.reference.delete().await() } catch (_: Exception) {}
            }
        } catch (_: Exception) {
        }
    }

    // --- Ephemeral 24-Hour Disappearing Messages Channel (Auto-purged from device & Firestore after 24h) ---

    fun observeMessages(connectionId: String, userId: String): Flow<List<PartnerMessage>> = flow {
        val uid = authProvider()
        val firestore = db
        if (uid == null || uid != userId || firestore == null) {
            emit(emptyList())
            return@flow
        }
        val path = "connections/$connectionId/messages"
        emitAll(
            firestore.collection("connections").document(connectionId).collection("messages")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    val nowMs = System.currentTimeMillis()
                    snap.toObjects(PartnerMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filterNot { LocalChatStore.isMessageExpired(it, nowMs) }
                        .sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    if (authProvider() == uid) {
                        errorReporter(fe ?: error, OperationType.LIST, path)
                    }
                    emit(emptyList())
                }
        )
    }

    /**
     * Deletes all partner chat messages older than 24 hours (86,400,000 ms) from Firestore
     * so private couple chat history disappears automatically and database space never fills up.
     */
    suspend fun cleanupExpiredMessages(
        connectionId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (connectionId.isBlank()) return 0
        val uid = authProvider() ?: return 0
        val firestore = db ?: return 0
        return try {
            val col = firestore.collection("connections").document(connectionId).collection("messages")
            val snap = col.whereArrayContains("memberUids", uid).get().await()
            val expiredRefs = snap.documents.mapNotNull { doc ->
                val createdMs = (doc.getTimestamp("createdAt") ?: doc.getTimestamp("updatedAt"))
                    ?.toDate()?.time ?: return@mapNotNull null
                if (createdMs > 0L && (nowMs - createdMs) >= LocalChatStore.MESSAGE_TTL_MS) {
                    doc.reference
                } else {
                    null
                }
            }
            if (expiredRefs.isEmpty()) return 0
            expiredRefs.chunked(400).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { ref -> batch.delete(ref) }
                batch.commit().await()
            }
            expiredRefs.size
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            0
        }
    }

    suspend fun sendMessage(connection: PartnerConnection, senderName: String, text: String): Result<PartnerMessage> {
        val clean = text.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Message cannot be empty."))
        return try {
            val uid = requireUserId()
            val firestore = requireFirestore()
            val ref = firestore.collection("connections").document(connection.id).collection("messages").document()
            val safeName = senderName.take(80)
            val safeText = clean.take(1500)
            ref.set(
                mapOf(
                    "connectionId" to connection.id,
                    "senderId" to uid,
                    "senderName" to safeName,
                    "memberUids" to connection.memberUids,
                    "text" to safeText,
                    "deliveredAtMillis" to 0L,
                    "readAtMillis" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            val nowTs = Timestamp.now()
            Result.success(
                PartnerMessage(
                    id = ref.id,
                    connectionId = connection.id,
                    senderId = uid,
                    senderName = safeName,
                    memberUids = connection.memberUids,
                    text = safeText,
                    deliveredAtMillis = 0L,
                    readAtMillis = 0L,
                    createdAt = nowTs,
                    updatedAt = nowTs
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorReporter(e, OperationType.CREATE, "connections/${connection.id}/messages")
            Result.failure(e)
        }
    }

    suspend fun markMessagesDelivered(
        connectionId: String,
        messageIds: List<String>,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        if (messageIds.isEmpty()) return
        val firestore = db ?: return
        try {
            requireUserId()
            val col = firestore.collection("connections").document(connectionId).collection("messages")
            for (msgId in messageIds) {
                try {
                    col.document(msgId).update(
                        mapOf(
                            "deliveredAtMillis" to timestampMs,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
    }

    suspend fun markMessagesRead(
        connectionId: String,
        messages: List<PartnerMessage>,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        if (messages.isEmpty()) return
        val firestore = db ?: return
        try {
            val uid = requireUserId()
            val col = firestore.collection("connections").document(connectionId).collection("messages")
            for (msg in messages) {
                if (msg.senderId == uid) continue
                val updates = mutableMapOf<String, Any>(
                    "readAtMillis" to timestampMs,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (msg.deliveredAtMillis == 0L) {
                    updates["deliveredAtMillis"] = timestampMs
                }
                try {
                    col.document(msg.id).update(updates).await()
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
    }

    @JvmName("markMessagesReadByIds")
    suspend fun markMessagesRead(
        connectionId: String,
        messageIds: List<String>,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        if (messageIds.isEmpty()) return
        val firestore = db ?: return
        try {
            requireUserId()
            val col = firestore.collection("connections").document(connectionId).collection("messages")
            for (msgId in messageIds) {
                try {
                    col.document(msgId).update(
                        mapOf(
                            "deliveredAtMillis" to timestampMs,
                            "readAtMillis" to timestampMs,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
    }

    suspend fun deleteMessage(connectionId: String, messageId: String) {
        if (connectionId.isBlank() || messageId.isBlank()) return
        val firestore = db ?: return
        try {
            firestore.collection("connections").document(connectionId)
                .collection("messages").document(messageId)
                .delete().await()
        } catch (_: Exception) {
        }
    }

    // --- Ephemeral Events Channel (Deleted immediately once delivered & saved locally) ---

    fun observeEvents(connectionId: String, userId: String): Flow<List<PartnerEvent>> = flow {
        val uid = authProvider()
        val firestore = db
        if (uid == null || uid != userId || firestore == null) {
            emit(emptyList())
            return@flow
        }
        val path = "connections/$connectionId/events"
        emitAll(
            firestore.collection("connections").document(connectionId).collection("events")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(PartnerEvent::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    if (authProvider() == uid) {
                        errorReporter(fe ?: error, OperationType.LIST, path)
                    }
                    emit(emptyList())
                }
        )
    }

    suspend fun sendEvent(
        connection: PartnerConnection,
        senderName: String,
        targetUid: String,
        eventType: String,
        payloadText: String,
        url: String? = null,
        respectDeviceMode: Boolean = false
    ): Result<PartnerEvent> {
        return try {
            val uid = requireUserId()
            val firestore = requireFirestore()
            val ref = firestore.collection("connections").document(connection.id).collection("events").document()
            val safeName = senderName.take(80)
            val safePayload = payloadText.take(500)
            val safeUrl = url?.takeIf { it.isNotBlank() }?.take(500)
            val payload = mutableMapOf<String, Any>(
                "connectionId" to connection.id,
                "senderId" to uid,
                "senderName" to safeName,
                "targetUid" to targetUid,
                "memberUids" to connection.memberUids,
                "eventType" to eventType,
                "payloadText" to safePayload,
                "respectDeviceMode" to respectDeviceMode,
                "acknowledged" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (safeUrl != null) {
                payload["url"] = safeUrl
            }
            ref.set(payload).await()
            val nowTs = Timestamp.now()
            Result.success(
                PartnerEvent(
                    id = ref.id,
                    connectionId = connection.id,
                    senderId = uid,
                    senderName = safeName,
                    targetUid = targetUid,
                    memberUids = connection.memberUids,
                    eventType = eventType,
                    payloadText = safePayload,
                    url = safeUrl,
                    respectDeviceMode = respectDeviceMode,
                    acknowledged = false,
                    createdAt = nowTs,
                    updatedAt = nowTs
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorReporter(e, OperationType.CREATE, "connections/${connection.id}/events")
            Result.failure(e)
        }
    }

    suspend fun acknowledgeEvent(connectionId: String, eventId: String): Result<Unit> {
        return try {
            requireUserId()
            val firestore = db ?: return Result.success(Unit)
            firestore.collection("connections").document(connectionId)
                .collection("events").document(eventId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best-effort cleanup if delete raced or offline
            Result.success(Unit)
        }
    }

    // --- Ephemeral On-Demand File Transfer Channel ---

    suspend fun requestPartnerFileTransfer(
        connection: PartnerConnection,
        file: SharedFileEntry
    ): Result<String> {
        return try {
            val uid = requireUserId()
            val firestore = requireFirestore()
            val targetUid = connection.partnerUidFor(uid)
            val ref = firestore.collection("connections").document(connection.id)
                .collection("fileTransfers").document()
            ref.set(
                mapOf(
                    "connectionId" to connection.id,
                    "requesterUid" to uid,
                    "targetUid" to targetUid,
                    "memberUids" to connection.memberUids,
                    "fileId" to file.id.ifBlank { "file_${System.currentTimeMillis()}" }.take(128),
                    "fileName" to file.name.ifBlank { "file" }.take(200),
                    "pathOrUri" to file.pathOrUri.take(800),
                    "mimeType" to file.mimeType.ifBlank { "application/octet-stream" }.take(120),
                    "sizeBytes" to file.sizeBytes.coerceAtLeast(0L),
                    "status" to "REQUESTED",
                    "chunkCount" to 0,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorReporter(e, OperationType.CREATE, "connections/${connection.id}/fileTransfers")
            Result.failure(e)
        }
    }

    fun observeFileTransfer(connectionId: String, transferId: String): Flow<FileTransferRequest?> = flow {
        val uid = authProvider()
        val firestore = db
        if (uid == null || firestore == null) {
            emit(null)
            return@flow
        }
        emitAll(
            firestore.collection("connections").document(connectionId)
                .collection("fileTransfers").document(transferId)
                .snapshots()
                .map { snap ->
                    val req = snap.toObject(FileTransferRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    if (req != null && uid in req.memberUids) req else null
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(null)
                }
        )
    }

    fun observePendingIncomingFileTransfers(connectionId: String, myUid: String): Flow<List<FileTransferRequest>> = flow {
        val uid = authProvider()
        val firestore = db
        if (uid == null || uid != myUid || firestore == null) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            firestore.collection("connections").document(connectionId)
                .collection("fileTransfers")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(FileTransferRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.targetUid == uid && it.status == "REQUESTED" }
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(emptyList())
                }
        )
    }

    suspend fun fulfillFileTransfer(
        connectionId: String,
        transferId: String,
        memberUids: List<String>,
        chunks: List<String>,
        mimeType: String,
        sizeBytes: Long
    ): Result<Unit> {
        return try {
            requireUserId()
            val firestore = requireFirestore()
            val transferRef = firestore.collection("connections").document(connectionId)
                .collection("fileTransfers").document(transferId)
            transferRef.update(
                mapOf(
                    "status" to "UPLOADING",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            val chunksCol = transferRef.collection("chunks")
            for ((index, data) in chunks.withIndex()) {
                chunksCol.document(index.toString()).set(
                    mapOf(
                        "index" to index,
                        "memberUids" to memberUids,
                        "data" to data,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            transferRef.update(
                mapOf(
                    "status" to "READY",
                    "chunkCount" to chunks.size,
                    "mimeType" to mimeType.ifBlank { "application/octet-stream" }.take(120),
                    "sizeBytes" to sizeBytes.coerceAtLeast(0L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun failFileTransfer(connectionId: String, transferId: String, errorMsg: String): Result<Unit> {
        return try {
            requireUserId()
            val firestore = requireFirestore()
            firestore.collection("connections").document(connectionId)
                .collection("fileTransfers").document(transferId)
                .update(
                    mapOf(
                        "status" to "ERROR",
                        "errorMessage" to errorMsg.take(300),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadFileTransferChunks(
        connectionId: String,
        transferId: String,
        chunkCount: Int
    ): Result<List<String>> {
        return try {
            requireUserId()
            val firestore = requireFirestore()
            val transferRef = firestore.collection("connections").document(connectionId)
                .collection("fileTransfers").document(transferId)
            val result = ArrayList<String>(chunkCount)
            for (i in 0 until chunkCount) {
                val snap = transferRef.collection("chunks").document(i.toString()).get().await()
                val data = snap.getString("data")
                    ?: return Result.failure(IllegalStateException("Missing chunk $i during download."))
                result.add(data)
            }
            Result.success(result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun cleanupFileTransfer(connectionId: String, transferId: String, chunkCount: Int) {
        val firestore = db ?: return
        try {
            val transferRef = firestore.collection("connections").document(connectionId)
                .collection("fileTransfers").document(transferId)
            for (i in 0 until chunkCount) {
                try {
                    transferRef.collection("chunks").document(i.toString()).delete().await()
                } catch (_: Exception) {
                }
            }
            transferRef.delete().await()
        } catch (_: Exception) {
        }
    }
}
