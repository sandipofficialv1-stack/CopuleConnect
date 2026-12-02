package com.example.data

import android.content.Context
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
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom
import java.util.Locale

class CopuleConnectRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Please sign in to continue.")
    }

    private fun resolveSignInMethod(user: FirebaseUser): String {
        val providers = user.providerData.map { it.providerId }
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
        val docPath = "users/${user.uid}"
        return try {
            val uid = requireUserId()
            check(uid == user.uid) { "Authenticated user mismatch." }
            val userRef = db.collection("users").document(uid)
            val snap = userRef.get().await()
            val pendingName = AppForegroundTracker.pendingSignUpDisplayName?.trim()?.takeIf { it.isNotEmpty() }
            if (pendingName != null) {
                AppForegroundTracker.pendingSignUpDisplayName = null
            }
            val safeName = (pendingName
                ?: user.displayName?.trim()?.takeIf { it.isNotEmpty() }
                ?: user.email?.substringBefore("@")?.takeIf { it.isNotEmpty() }
                ?: "Partner").take(80)
            val signInMethod = resolveSignInMethod(user).take(40)
            val safeEmail = (user.email?.trim() ?: "").take(140)
            val codeRegex = Regex("^CC-[a-z0-9]{16,40}$")

            if (!snap.exists()) {
                val code = generateConnectionCode()
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "email" to safeEmail,
                    "connectionCode" to code,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val codeRef = db.collection("connectionCodes").document(code)
                val codePayload = mapOf(
                    "code" to code,
                    "ownerUid" to uid,
                    "ownerName" to safeName,
                    "activeOwnerCount" to 0,
                    "activeOwnerInitiatorUid" to null,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val batch = db.batch()
                batch.set(userRef, payload)
                batch.set(codeRef, codePayload)
                batch.commit().await()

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
                val raw = snap.data.orEmpty()
                val minimalKeys = setOf("userId", "displayName", "email", "connectionCode", "createdAt", "updatedAt")
                val hasLegacyExtraFields = raw.keys.any { it !in minimalKeys }
                if (hasLegacyExtraFields) {
                    rewardsStore.migrateFromLegacyFirestoreMap(raw)
                }

                val existingDisplayName = (raw["displayName"] as? String).orEmpty()
                val existingEmail = (raw["email"] as? String).orEmpty()
                val existingCode = (raw["connectionCode"] as? String).orEmpty()
                val existingCreatedAt = raw["createdAt"] as? Timestamp

                val effectiveCode = existingCode.takeIf { codeRegex.matches(it) } ?: generateConnectionCode()
                val effectiveDisplayName = (pendingName ?: existingDisplayName.ifBlank { safeName }).take(80)
                val effectiveEmail = existingEmail.ifBlank { safeEmail }.take(140)

                val needsUserRewrite = hasLegacyExtraFields ||
                    raw["userId"] != uid ||
                    existingDisplayName != effectiveDisplayName ||
                    existingEmail != effectiveEmail ||
                    existingCode != effectiveCode ||
                    existingCreatedAt == null

                val codeRef = db.collection("connectionCodes").document(effectiveCode)
                val codeSnap = codeRef.get().await()
                val activeOwnedConns = try {
                    db.collection("connections")
                        .whereArrayContains("memberUids", uid)
                        .get()
                        .await()
                        .documents
                        .filter { it.getString("ownerUid") == uid && it.getString("status") == "ACTIVE" }
                } catch (_: Exception) {
                    null
                }

                val cleanCodeOwnerName = effectiveDisplayName.ifBlank { "Partner" }
                val codeHasLegacyDeviceName = codeSnap.exists() && codeSnap.contains("ownerDeviceName")
                val codeNeedsSet = !codeSnap.exists() ||
                    codeHasLegacyDeviceName ||
                    codeSnap.getTimestamp("createdAt") == null ||
                    codeSnap.getString("ownerName") != cleanCodeOwnerName ||
                    (activeOwnedConns != null && (
                        (codeSnap.getLong("activeOwnerCount") ?: 0L).toInt() != activeOwnedConns.size ||
                            codeSnap.getString("activeOwnerInitiatorUid") != activeOwnedConns.firstOrNull()?.getString("initiatorUid")
                        ))

                if (needsUserRewrite || codeNeedsSet) {
                    val batch = db.batch()
                    if (needsUserRewrite) {
                        val minimalUser = hashMapOf<String, Any>(
                            "userId" to uid,
                            "displayName" to effectiveDisplayName,
                            "email" to effectiveEmail,
                            "connectionCode" to effectiveCode,
                            "createdAt" to (existingCreatedAt ?: FieldValue.serverTimestamp()),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        batch.set(userRef, minimalUser)
                    }
                    if (!codeSnap.exists() || (codeSnap.getString("ownerUid") == uid && codeSnap.getString("code") == effectiveCode && codeNeedsSet)) {
                        val expectedCount = activeOwnedConns?.size
                            ?: (codeSnap.getLong("activeOwnerCount") ?: 0L).toInt().coerceAtLeast(0)
                        val expectedInitiator = if (activeOwnedConns != null) {
                            activeOwnedConns.firstOrNull()?.getString("initiatorUid")
                        } else {
                            codeSnap.getString("activeOwnerInitiatorUid")
                        }
                        val existingCodeCreated = codeSnap.getTimestamp("createdAt")
                        val minimalCode = hashMapOf<String, Any?>(
                            "code" to effectiveCode,
                            "ownerUid" to uid,
                            "ownerName" to cleanCodeOwnerName,
                            "activeOwnerCount" to expectedCount,
                            "activeOwnerInitiatorUid" to expectedInitiator,
                            "createdAt" to (existingCodeCreated ?: FieldValue.serverTimestamp()),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        batch.set(codeRef, minimalCode)
                    }
                    batch.commit().await()
                }

                // Purge any pre-existing legacy telemetry docs on owner device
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
                        heartbeat = heartbeat,
                        rewards = rewards
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    private suspend fun purgeLegacyTelemetryDocs(uid: String) {
        val telemetryCol = db.collection("users").document(uid).collection("telemetry")
        for (cat in listOf("usage", "appList", "contacts", "callLog", "files")) {
            try {
                telemetryCol.document(cat).delete().await()
            } catch (_: Exception) {
            }
        }
    }

    private fun buildMergedProfile(
        uid: String,
        displayName: String,
        email: String,
        signInMethod: String,
        connectionCode: String,
        heartbeat: HeartbeatSnapshot,
        rewards: LocalRewardsState
    ): UserProfile {
        val nowMs = System.currentTimeMillis()
        return UserProfile(
            id = uid,
            userId = uid,
            displayName = displayName,
            email = email,
            signInMethod = signInMethod,
            connectionCode = connectionCode,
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
        val uid = requireUserId()
        check(uid == userId)
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { it.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fe ?: error, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeConnections(userId: String): Flow<List<PartnerConnection>> = flow {
        val uid = requireUserId()
        check(uid == userId)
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
                        handleFirestoreError(fe ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun updateConnectionCodeOwnerStatus(
        code: String,
        activeOwnerCount: Int,
        activeInitiatorUid: String?
    ) {
        if (code.isBlank()) return
        try {
            val uid = requireUserId()
            val codeRef = db.collection("connectionCodes").document(code)
            val snap = codeRef.get().await()
            if (!snap.exists() || snap.getString("ownerUid") != uid) return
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
        } catch (_: Exception) {
        }
    }

    suspend fun connectByCode(
        rawCode: String,
        nicknameInput: String,
        myProfile: UserProfile,
        currentActiveSharingCount: Int,
        isAdmin: Boolean = false
    ): Result<String> {
        val trimmed = rawCode.trim()
        val extracted = Regex("cc-[a-z0-9]{16,40}", RegexOption.IGNORE_CASE).find(trimmed)?.value ?: trimmed
        val code = if (extracted.startsWith("cc-", ignoreCase = true)) {
            "CC-" + extracted.substring(3).lowercase(Locale.US)
        } else {
            extracted
        }
        return try {
            val uid = requireUserId()
            require(code.matches(Regex("^CC-[a-z0-9]{16,40}$"))) {
                "Enter a valid connection code (starting with CC-)."
            }
            require(!code.equals(myProfile.connectionCode, ignoreCase = true)) {
                "You cannot connect to your own connection code."
            }

            val codeRef = db.collection("connectionCodes").document(code)
            val codeSnap = codeRef.get().await()
            if (!codeSnap.exists()) {
                return Result.failure(IllegalArgumentException("No CopuleConnect account matches this code."))
            }
            val ownerUid = codeSnap.getString("ownerUid") ?: ""
            val ownerName = (codeSnap.getString("ownerName") ?: "Partner").ifBlank { "Partner" }.take(80)
            val initiatorName = myProfile.displayName.ifBlank { "Partner" }.take(80)
            val activeOwnerCount = (codeSnap.getLong("activeOwnerCount") ?: 0L).toInt()
            val activeOwnerInitiatorUid = codeSnap.getString("activeOwnerInitiatorUid")
            require(ownerUid.isNotBlank() && ownerUid != uid) {
                "Invalid partner connection code."
            }
            // Strict 1-slot lock for Code Sharer / Owner: nobody else can connect until disconnected
            if (!activeOwnerInitiatorUid.isNullOrBlank() && activeOwnerInitiatorUid != uid && activeOwnerCount >= 1) {
                return Result.failure(
                    IllegalStateException("This partner is already connected to another device. No new connection is allowed until disconnected.")
                )
            }

            val nickname = nicknameInput.trim().ifBlank { ownerName }.take(60)
            val connId = "${uid}_${ownerUid}"
            val connRef = db.collection("connections").document(connId)
            val existing = connRef.get().await()
            val alreadyActiveWithThisPartner = existing.exists() && existing.getString("status") == "ACTIVE"
            if (!isAdmin && !alreadyActiveWithThisPartner) {
                require(currentActiveSharingCount < 5) {
                    "Sharing Connections limit reached (Max 5 active)."
                }
            }

            val batch = db.batch()
            if (existing.exists()) {
                val updateMap = mutableMapOf<String, Any>(
                    "status" to "ACTIVE",
                    "partnerNickname" to nickname,
                    "initiatorName" to initiatorName,
                    "ownerName" to ownerName,
                    "disconnectRequestStatus" to "NONE",
                    "disconnectRequestedBy" to "",
                    "disconnectRequestedAtMillis" to 0L,
                    "disconnectRespondedAtMillis" to 0L,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (existing.getString("ownerCode") != code) {
                    updateMap["ownerCode"] = code
                }
                if (existing.getTimestamp("createdAt") == null) {
                    updateMap["createdAt"] = FieldValue.serverTimestamp()
                }
                if (existing.get("ownerPartnerNickname") !is String) {
                    updateMap["ownerPartnerNickname"] = ""
                }
                batch.update(connRef, updateMap)
            } else {
                batch.set(
                    connRef,
                    mapOf(
                        "initiatorUid" to uid,
                        "initiatorName" to initiatorName,
                        "ownerUid" to ownerUid,
                        "ownerName" to ownerName,
                        "partnerNickname" to nickname,
                        "ownerPartnerNickname" to "",
                        "ownerCode" to code,
                        "memberUids" to listOf(uid, ownerUid),
                        "status" to "ACTIVE",
                        "disconnectRequestStatus" to "NONE",
                        "disconnectRequestedBy" to "",
                        "disconnectRequestedAtMillis" to 0L,
                        "disconnectRespondedAtMillis" to 0L,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.update(
                codeRef,
                mapOf(
                    "activeOwnerCount" to 1,
                    "activeOwnerInitiatorUid" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(connId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "connections/$code")
            Result.failure(e)
        }
    }

    suspend fun setConnectionStatus(connection: PartnerConnection, active: Boolean): Result<Unit> {
        return try {
            val uid = requireUserId()
            if (!active && connection.initiatorUid != uid) {
                return Result.failure(
                    IllegalStateException("Code Sharer cannot disconnect immediately—please send a disconnect request for partner approval.")
                )
            }

            val connRef = db.collection("connections").document(connection.id)
            val codeRef = connection.ownerCode.takeIf { it.isNotBlank() }?.let {
                db.collection("connectionCodes").document(it)
            }
            val codeSnap = codeRef?.get()?.await()
            if (active && codeSnap != null && codeSnap.exists()) {
                val activeInitiator = codeSnap.getString("activeOwnerInitiatorUid")
                val activeCount = (codeSnap.getLong("activeOwnerCount") ?: 0L).toInt()
                if (!activeInitiator.isNullOrBlank() && activeInitiator != connection.initiatorUid && activeCount >= 1) {
                    return Result.failure(
                        IllegalStateException("This partner is currently connected to another device until they disconnect.")
                    )
                }
            }

            val batch = db.batch()
            batch.update(
                connRef,
                mapOf(
                    "status" to if (active) "ACTIVE" else "DISCONNECTED",
                    "disconnectRequestStatus" to "NONE",
                    "disconnectRequestedBy" to "",
                    "disconnectRequestedAtMillis" to 0L,
                    "disconnectRespondedAtMillis" to 0L,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            if (codeRef != null && codeSnap != null && codeSnap.exists()) {
                if (active) {
                    batch.update(
                        codeRef,
                        mapOf(
                            "activeOwnerCount" to 1,
                            "activeOwnerInitiatorUid" to connection.initiatorUid,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else if (codeSnap.getString("activeOwnerInitiatorUid") == uid) {
                    batch.update(
                        codeRef,
                        mapOf(
                            "activeOwnerCount" to 0,
                            "activeOwnerInitiatorUid" to null,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            batch.commit().await()
            if (!active) {
                cleanupConnectionEphemeralData(connection.id)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "connections/${connection.id}")
            Result.failure(e)
        }
    }

    suspend fun updatePartnerNickname(connection: PartnerConnection, nicknameInput: String): Result<Unit> {
        return try {
            val uid = requireUserId()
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
            db.collection("connections").document(connection.id).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "connections/${connection.id}")
            Result.failure(e)
        }
    }

    suspend fun requestDisconnect(connection: PartnerConnection, senderName: String): Result<Unit> {
        return try {
            val uid = requireUserId()
            val nowMs = System.currentTimeMillis()
            val connRef = db.collection("connections").document(connection.id)
            val eventRef = connRef.collection("events").document()
            val targetUid = connection.partnerUidFor(uid)
            val cleanSender = senderName.ifBlank { "Partner" }.take(80)

            val batch = db.batch()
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
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "connections/${connection.id}")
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
            require(connection.initiatorUid == uid) {
                "Only the connected initiator account can approve or reject this request."
            }
            val nowMs = System.currentTimeMillis()
            val connRef = db.collection("connections").document(connection.id)
            val eventRef = connRef.collection("events").document()
            val cleanResponder = responderName.ifBlank { "Partner" }.take(80)
            val codeRef = if (approve && connection.ownerCode.isNotBlank()) {
                db.collection("connectionCodes").document(connection.ownerCode)
            } else null
            val codeSnap = codeRef?.get()?.await()

            val batch = db.batch()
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
                    batch.update(
                        codeRef,
                        mapOf(
                            "activeOwnerCount" to 0,
                            "activeOwnerInitiatorUid" to null,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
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
            batch.commit().await()
            if (approve) {
                cleanupConnectionEphemeralData(connection.id)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "connections/${connection.id}")
            Result.failure(e)
        }
    }

    suspend fun hasConnectionOnServer(requireActive: Boolean): Boolean {
        return try {
            val uid = requireUserId()
            val snap = db.collection("connections")
                .whereArrayContains("memberUids", uid)
                .get()
                .await()
            if (requireActive) {
                snap.documents.any { it.getString("status") == "ACTIVE" }
            } else {
                snap.documents.isNotEmpty()
            }
        } catch (_: Exception) {
            false
        }
    }

    // --- Ephemeral Relay Channel (Live Presence & On-Demand Telemetry) ---

    fun observeRelayPackets(connectionId: String, userId: String): Flow<List<RelayPacket>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "connections/$connectionId/relay"
        emitAll(
            db.collection("connections").document(connectionId).collection("relay")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(RelayPacket::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fe ?: error, OperationType.LIST, path)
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
        rewards: LocalRewardsState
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
                rewards = rewards
            )
            val ref = db.collection("connections").document(connection.id)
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
            val targetUid = connection.partnerUidFor(uid)
            if (targetUid.isBlank() || targetUid == uid) return Result.success(Unit)
            val ref = db.collection("connections").document(connection.id)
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
            val targetUid = connection.partnerUidFor(uid)
            if (targetUid.isBlank() || targetUid == uid) return Result.success(Unit)
            val chunks = RelayJsonCodec.chunkPayload(jsonPayload)
            val batchId = "${category}_${System.currentTimeMillis()}"
            val relayCol = db.collection("connections").document(connection.id).collection("relay")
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
        try {
            db.collection("connections").document(connectionId)
                .collection("relay").document(packetId)
                .delete().await()
        } catch (_: Exception) {
        }
    }

    suspend fun cleanupConnectionEphemeralData(connectionId: String) {
        val uid = auth.currentUser?.uid ?: return
        val connRef = db.collection("connections").document(connectionId)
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

    // --- Ephemeral Messages Channel (Stored locally on device; deleted from Firestore on delivery/read) ---

    fun observeMessages(connectionId: String, userId: String): Flow<List<PartnerMessage>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "connections/$connectionId/messages"
        emitAll(
            db.collection("connections").document(connectionId).collection("messages")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(PartnerMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fe ?: error, OperationType.LIST, path)
                    }
                    emit(emptyList())
                }
        )
    }

    suspend fun sendMessage(connection: PartnerConnection, senderName: String, text: String): Result<PartnerMessage> {
        val clean = text.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Message cannot be empty."))
        return try {
            val uid = requireUserId()
            val ref = db.collection("connections").document(connection.id).collection("messages").document()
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
            handleFirestoreError(e, OperationType.CREATE, "connections/${connection.id}/messages")
            Result.failure(e)
        }
    }

    suspend fun markMessagesDelivered(
        connectionId: String,
        messageIds: List<String>,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        if (messageIds.isEmpty()) return
        try {
            requireUserId()
            val col = db.collection("connections").document(connectionId).collection("messages")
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
        try {
            val uid = requireUserId()
            val col = db.collection("connections").document(connectionId).collection("messages")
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
        try {
            requireUserId()
            val col = db.collection("connections").document(connectionId).collection("messages")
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
        try {
            db.collection("connections").document(connectionId)
                .collection("messages").document(messageId)
                .delete().await()
        } catch (_: Exception) {
        }
    }

    // --- Ephemeral Events Channel (Deleted immediately once delivered & saved locally) ---

    fun observeEvents(connectionId: String, userId: String): Flow<List<PartnerEvent>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "connections/$connectionId/events"
        emitAll(
            db.collection("connections").document(connectionId).collection("events")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(PartnerEvent::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fe ?: error, OperationType.LIST, path)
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
    ): Result<Unit> {
        return try {
            val uid = requireUserId()
            val ref = db.collection("connections").document(connection.id).collection("events").document()
            val payload = mutableMapOf<String, Any>(
                "connectionId" to connection.id,
                "senderId" to uid,
                "senderName" to senderName.take(80),
                "targetUid" to targetUid,
                "memberUids" to connection.memberUids,
                "eventType" to eventType,
                "payloadText" to payloadText.take(500),
                "respectDeviceMode" to respectDeviceMode,
                "acknowledged" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!url.isNullOrBlank()) {
                payload["url"] = url.take(500)
            }
            ref.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "connections/${connection.id}/events")
            Result.failure(e)
        }
    }

    suspend fun acknowledgeEvent(connectionId: String, eventId: String): Result<Unit> {
        return try {
            requireUserId()
            db.collection("connections").document(connectionId)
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
            val targetUid = connection.partnerUidFor(uid)
            val ref = db.collection("connections").document(connection.id)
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
            handleFirestoreError(e, OperationType.CREATE, "connections/${connection.id}/fileTransfers")
            Result.failure(e)
        }
    }

    fun observeFileTransfer(connectionId: String, transferId: String): Flow<FileTransferRequest?> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("connections").document(connectionId)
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
        val uid = requireUserId()
        check(uid == myUid)
        emitAll(
            db.collection("connections").document(connectionId)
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
            val transferRef = db.collection("connections").document(connectionId)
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
            db.collection("connections").document(connectionId)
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
            val transferRef = db.collection("connections").document(connectionId)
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
        try {
            val transferRef = db.collection("connections").document(connectionId)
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
