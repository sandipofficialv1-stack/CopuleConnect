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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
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

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun generateConnectionCode(): String {
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        val random = SecureRandom()
        return buildString(31) {
            append("CC-")
            repeat(28) { append(chars[random.nextInt(chars.length)]) }
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun generateSalt(): String {
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val random = SecureRandom()
        return buildString(24) { repeat(24) { append(chars[random.nextInt(chars.length)]) } }
    }

    suspend fun ensureUserProfile(user: FirebaseUser, heartbeat: HeartbeatSnapshot): Result<UserProfile> {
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
            val safeDeviceName = heartbeat.deviceName.take(100)
            val safeDeviceModel = heartbeat.deviceModel.take(120)
            val safeAndroidVersion = heartbeat.androidVersion.take(60)
            val safeFgApp = heartbeat.foregroundAppName.ifBlank { "CopuleConnect" }.take(100)
            val safeNet = heartbeat.networkStatus.ifBlank { "Connected" }.take(40)
            val today = todayKey()
            val nowMs = System.currentTimeMillis()

            if (!snap.exists()) {
                val code = generateConnectionCode()
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "email" to safeEmail,
                    "signInMethod" to signInMethod,
                    "connectionCode" to code,
                    "lovePoints" to 0,
                    "lovePointsExpiresAtMillis" to 0L,
                    "starterClaimed" to false,
                    "welcomeBonusClaimed" to false,
                    "newConnectionMilestoneClaimed" to false,
                    "connectPartnerMilestoneClaimed" to false,
                    "dailyResetDay" to today,
                    "dailyFileManagerSeconds" to 0,
                    "dailyFileManagerClaimed" to false,
                    "dailyRingSessionsCount" to 0,
                    "dailyRingSessionsClaimed" to false,
                    "dailyAdminLoginsCount" to 0,
                    "dailyAdminLoginsClaimed" to false,
                    "dailyAppUseSeconds" to 0,
                    "dailyAppUseClaimed" to false,
                    "dailyMessageSeconds" to 0,
                    "dailyMessageClaimed" to false,
                    "deviceName" to safeDeviceName,
                    "deviceModel" to safeDeviceModel,
                    "androidVersion" to safeAndroidVersion,
                    "batteryPercent" to heartbeat.batteryPercent.coerceIn(0, 100),
                    "batteryCharging" to heartbeat.batteryCharging,
                    "screenOn" to heartbeat.screenOn,
                    "networkStatus" to safeNet,
                    "onlineStatus" to "ONLINE",
                    "foregroundAppName" to safeFgApp,
                    "totalScreenTimeMinutes" to heartbeat.totalScreenTimeMinutes.coerceAtLeast(0),
                    "usedAppsCount" to heartbeat.usedAppsCount.coerceAtLeast(0),
                    "permissionsGrantedMap" to heartbeat.permissionsGrantedMap,
                    "lastActiveMillis" to nowMs,
                    "lastSyncMillis" to nowMs,
                    "lastScreenOnMillis" to heartbeat.lastScreenOnMillis.coerceAtLeast(0L),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val codeRef = db.collection("connectionCodes").document(code)
                val codePayload = mapOf(
                    "code" to code,
                    "ownerUid" to uid,
                    "ownerName" to safeName,
                    "ownerDeviceName" to safeDeviceName,
                    "activeOwnerCount" to 0,
                    "activeOwnerInitiatorUid" to null,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val batch = db.batch()
                batch.set(userRef, payload)
                batch.set(codeRef, codePayload)
                batch.commit().await()

                val created = UserProfile(
                    id = uid,
                    userId = uid,
                    displayName = safeName,
                    email = safeEmail,
                    signInMethod = signInMethod,
                    connectionCode = code,
                    dailyResetDay = today,
                    deviceName = safeDeviceName,
                    deviceModel = safeDeviceModel,
                    androidVersion = safeAndroidVersion,
                    batteryPercent = heartbeat.batteryPercent.coerceIn(0, 100),
                    batteryCharging = heartbeat.batteryCharging,
                    screenOn = heartbeat.screenOn,
                    networkStatus = safeNet,
                    onlineStatus = "ONLINE",
                    foregroundAppName = safeFgApp,
                    totalScreenTimeMinutes = heartbeat.totalScreenTimeMinutes.coerceAtLeast(0),
                    usedAppsCount = heartbeat.usedAppsCount.coerceAtLeast(0),
                    permissionsGrantedMap = heartbeat.permissionsGrantedMap,
                    lastActiveMillis = nowMs,
                    lastSyncMillis = nowMs,
                    lastScreenOnMillis = heartbeat.lastScreenOnMillis.coerceAtLeast(0L)
                )
                Result.success(created)
            } else {
                val raw = snap.data.orEmpty()
                val existing = snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?: UserProfile(id = uid, userId = uid, displayName = safeName)
                val codeRegex = Regex("^CC-[a-z0-9]{16,40}$")
                val effectiveCode = existing.connectionCode.takeIf { codeRegex.matches(it) } ?: generateConnectionCode()
                val effectiveDisplayName = (pendingName ?: existing.displayName.ifBlank { safeName }).take(80)
                val effectiveEmail = (existing.email?.ifBlank { safeEmail } ?: safeEmail).take(140)

                val updates = mutableMapOf<String, Any>(
                    "displayName" to effectiveDisplayName,
                    "email" to effectiveEmail,
                    "signInMethod" to signInMethod,
                    "deviceName" to safeDeviceName,
                    "deviceModel" to safeDeviceModel,
                    "androidVersion" to safeAndroidVersion,
                    "batteryPercent" to heartbeat.batteryPercent.coerceIn(0, 100),
                    "batteryCharging" to heartbeat.batteryCharging,
                    "screenOn" to heartbeat.screenOn,
                    "networkStatus" to safeNet,
                    "onlineStatus" to "ONLINE",
                    "foregroundAppName" to safeFgApp,
                    "totalScreenTimeMinutes" to heartbeat.totalScreenTimeMinutes.coerceAtLeast(0),
                    "usedAppsCount" to heartbeat.usedAppsCount.coerceAtLeast(0),
                    "permissionsGrantedMap" to heartbeat.permissionsGrantedMap,
                    "lastActiveMillis" to nowMs,
                    "lastSyncMillis" to nowMs,
                    "lastScreenOnMillis" to if (heartbeat.screenOn) nowMs else maxOf(existing.lastScreenOnMillis, heartbeat.lastScreenOnMillis),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (raw["userId"] !is String || (raw["userId"] as? String).isNullOrBlank()) {
                    updates["userId"] = uid
                }
                if (existing.connectionCode != effectiveCode) {
                    updates["connectionCode"] = effectiveCode
                }
                if (raw["createdAt"] !is Timestamp) {
                    updates["createdAt"] = FieldValue.serverTimestamp()
                }
                if (raw["lovePoints"] !is Number) {
                    updates["lovePoints"] = existing.lovePoints
                }
                if (raw["lovePointsExpiresAtMillis"] !is Number) {
                    updates["lovePointsExpiresAtMillis"] = existing.lovePointsExpiresAtMillis
                }
                if (raw["starterClaimed"] !is Boolean) updates["starterClaimed"] = existing.starterClaimed
                if (raw["welcomeBonusClaimed"] !is Boolean) updates["welcomeBonusClaimed"] = existing.welcomeBonusClaimed
                if (raw["newConnectionMilestoneClaimed"] !is Boolean) updates["newConnectionMilestoneClaimed"] = existing.newConnectionMilestoneClaimed
                if (raw["connectPartnerMilestoneClaimed"] !is Boolean) updates["connectPartnerMilestoneClaimed"] = existing.connectPartnerMilestoneClaimed

                val resetNeeded = existing.dailyResetDay != today || existing.dailyResetDay.length != 10
                if (resetNeeded) {
                    updates["dailyResetDay"] = today
                    updates["dailyFileManagerSeconds"] = 0
                    updates["dailyFileManagerClaimed"] = false
                    updates["dailyRingSessionsCount"] = 0
                    updates["dailyRingSessionsClaimed"] = false
                    updates["dailyAdminLoginsCount"] = 0
                    updates["dailyAdminLoginsClaimed"] = false
                    updates["dailyAppUseSeconds"] = 0
                    updates["dailyAppUseClaimed"] = false
                    updates["dailyMessageSeconds"] = 0
                    updates["dailyMessageClaimed"] = false
                }

                val codeRef = db.collection("connectionCodes").document(effectiveCode)
                val codeSnap = codeRef.get().await()
                val batch = db.batch()
                batch.update(userRef, updates)
                if (!codeSnap.exists()) {
                    batch.set(
                        codeRef,
                        mapOf(
                            "code" to effectiveCode,
                            "ownerUid" to uid,
                            "ownerName" to effectiveDisplayName,
                            "ownerDeviceName" to safeDeviceName,
                            "activeOwnerCount" to 0,
                            "activeOwnerInitiatorUid" to null,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                batch.commit().await()
                Result.success(
                    existing.copy(
                        displayName = effectiveDisplayName,
                        email = effectiveEmail,
                        connectionCode = effectiveCode,
                        deviceName = safeDeviceName,
                        signInMethod = signInMethod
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

    fun observePartnerProfile(partnerUid: String): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        val path = "users/$partnerUid"
        emitAll(
            db.collection("users").document(partnerUid)
                .snapshots()
                .map { it.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fe ?: error, OperationType.GET, path)
                    }
                    emit(null)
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

    fun observePartnerTelemetry(partnerUid: String): Flow<TelemetryBundle> {
        val uid = requireUserId()
        val base = db.collection("users").document(partnerUid).collection("telemetry")
        val usageFlow = base.document("usage").snapshots().map<DocumentSnapshot, DocumentSnapshot?> { it }.catch { emit(null) }
        val appListFlow = base.document("appList").snapshots().map<DocumentSnapshot, DocumentSnapshot?> { it }.catch { emit(null) }
        val contactsFlow = base.document("contacts").snapshots().map<DocumentSnapshot, DocumentSnapshot?> { it }.catch { emit(null) }
        val callLogFlow = base.document("callLog").snapshots().map<DocumentSnapshot, DocumentSnapshot?> { it }.catch { emit(null) }
        val filesFlow = base.document("files").snapshots().map<DocumentSnapshot, DocumentSnapshot?> { it }.catch { emit(null) }

        return combine(usageFlow, appListFlow, contactsFlow, callLogFlow, filesFlow) { usage, appList, contacts, calls, files ->
            if (auth.currentUser?.uid != uid) return@combine TelemetryBundle()
            val usageItems = parseMapList(usage?.get("items")).map { m ->
                AppUsageEntry(
                    name = m["name"] as? String ?: "",
                    packageName = m["packageName"] as? String ?: "",
                    minutes = (m["minutes"] as? Number)?.toInt() ?: 0,
                    lastUsedMillis = (m["lastUsedMillis"] as? Number)?.toLong() ?: 0L,
                    iconBase64 = m["iconBase64"] as? String ?: ""
                )
            }
            val appItems = parseMapList(appList?.get("items")).map { m ->
                InstalledAppEntry(
                    name = m["name"] as? String ?: "",
                    packageName = m["packageName"] as? String ?: "",
                    versionName = m["versionName"] as? String ?: "1.0",
                    systemApp = m["systemApp"] as? Boolean ?: false
                )
            }
            val contactItems = parseMapList(contacts?.get("items")).map { m ->
                val src = m["source"] as? String ?: "Device"
                ContactEntry(
                    name = m["name"] as? String ?: "",
                    phone = m["phone"] as? String ?: "",
                    source = src,
                    savedIn = (m["savedIn"] as? String)?.ifBlank { null } ?: "Device / Phone",
                    accountCategory = (m["accountCategory"] as? String)?.ifBlank { null } ?: "Device"
                )
            }
            val callItems = parseMapList(calls?.get("items")).map { m ->
                val typeStr = m["type"] as? String ?: "Incoming"
                val blockedFlag = (m["isBlocked"] as? Boolean) ?: typeStr.equals("Blocked", ignoreCase = true)
                CallLogEntry(
                    name = m["name"] as? String ?: "",
                    number = m["number"] as? String ?: "",
                    type = typeStr,
                    timestampMillis = (m["timestampMillis"] as? Number)?.toLong() ?: 0L,
                    durationSeconds = (m["durationSeconds"] as? Number)?.toInt() ?: 0,
                    isBlocked = blockedFlag,
                    blockReason = m["blockReason"] as? String ?: ""
                )
            }
            val fileItems = parseMapList(files?.get("items")).map { m ->
                SharedFileEntry(
                    id = m["id"] as? String ?: "",
                    name = m["name"] as? String ?: "",
                    pathOrUri = m["pathOrUri"] as? String ?: "",
                    relativeFolder = m["relativeFolder"] as? String ?: "",
                    mimeType = m["mimeType"] as? String ?: "application/octet-stream",
                    sizeBytes = (m["sizeBytes"] as? Number)?.toLong() ?: 0L,
                    modifiedMillis = (m["modifiedMillis"] as? Number)?.toLong() ?: 0L
                )
            }
            TelemetryBundle(
                usageDateLabel = usage?.getString("dateLabel") ?: todayKey(),
                totalScreenTimeMinutes = (usage?.get("totalScreenTimeMinutes") as? Number)?.toInt() ?: 0,
                foregroundAppName = usage?.getString("foregroundAppName") ?: "CopuleConnect",
                usageApps = usageItems,
                installedApps = appItems,
                contacts = contactItems,
                callLog = callItems,
                files = fileItems
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseMapList(raw: Any?): List<Map<String, Any?>> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { it as? Map<String, Any?> }
    }

    suspend fun syncDeviceSnapshot(
        heartbeat: HeartbeatSnapshot,
        installedApps: List<InstalledAppEntry>? = null,
        contacts: List<ContactEntry>? = null,
        callLogs: List<CallLogEntry>? = null,
        sharedFiles: List<SharedFileEntry>? = null
    ): Result<Unit> {
        return try {
            val uid = requireUserId()
            val nowMs = System.currentTimeMillis()
            val userRef = db.collection("users").document(uid)
            userRef.update(
                mapOf(
                    "deviceName" to heartbeat.deviceName.take(100),
                    "deviceModel" to heartbeat.deviceModel.take(120),
                    "androidVersion" to heartbeat.androidVersion.take(60),
                    "batteryPercent" to heartbeat.batteryPercent.coerceIn(0, 100),
                    "batteryCharging" to heartbeat.batteryCharging,
                    "screenOn" to heartbeat.screenOn,
                    "networkStatus" to heartbeat.networkStatus.ifBlank { "Connected" }.take(40),
                    "onlineStatus" to "ONLINE",
                    "foregroundAppName" to heartbeat.foregroundAppName.ifBlank { "CopuleConnect" }.take(100),
                    "totalScreenTimeMinutes" to heartbeat.totalScreenTimeMinutes.coerceAtLeast(0),
                    "usedAppsCount" to heartbeat.usedAppsCount.coerceAtLeast(0),
                    "permissionsGrantedMap" to heartbeat.permissionsGrantedMap,
                    "lastActiveMillis" to nowMs,
                    "lastSyncMillis" to nowMs,
                    "lastScreenOnMillis" to heartbeat.lastScreenOnMillis.coerceAtLeast(0L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            val telemetryCol = userRef.collection("telemetry")
            telemetryCol.document("usage").set(
                mapOf(
                    "userId" to uid,
                    "category" to "usage",
                    "totalCount" to heartbeat.usageApps.size,
                    "totalScreenTimeMinutes" to heartbeat.totalScreenTimeMinutes,
                    "foregroundAppName" to heartbeat.foregroundAppName,
                    "dateLabel" to heartbeat.usageDateLabel,
                    "items" to heartbeat.usageApps.map {
                        mapOf(
                            "name" to it.name,
                            "packageName" to it.packageName,
                            "minutes" to it.minutes,
                            "lastUsedMillis" to it.lastUsedMillis,
                            "iconBase64" to it.iconBase64
                        )
                    },
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            if (installedApps != null) {
                telemetryCol.document("appList").set(
                    mapOf(
                        "userId" to uid,
                        "category" to "appList",
                        "totalCount" to installedApps.size,
                        "items" to installedApps.map {
                            mapOf(
                                "name" to it.name,
                                "packageName" to it.packageName,
                                "versionName" to it.versionName,
                                "systemApp" to it.systemApp
                            )
                        },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            if (contacts != null) {
                telemetryCol.document("contacts").set(
                    mapOf(
                        "userId" to uid,
                        "category" to "contacts",
                        "totalCount" to contacts.size,
                        "items" to contacts.map {
                            mapOf(
                                "name" to it.name,
                                "phone" to it.phone,
                                "source" to it.source,
                                "savedIn" to it.savedIn,
                                "accountCategory" to it.accountCategory
                            )
                        },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            if (callLogs != null) {
                telemetryCol.document("callLog").set(
                    mapOf(
                        "userId" to uid,
                        "category" to "callLog",
                        "totalCount" to callLogs.size,
                        "items" to callLogs.map {
                            mapOf(
                                "name" to it.name,
                                "number" to it.number,
                                "type" to it.type,
                                "timestampMillis" to it.timestampMillis,
                                "durationSeconds" to it.durationSeconds,
                                "isBlocked" to it.isBlocked,
                                "blockReason" to it.blockReason
                            )
                        },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            if (sharedFiles != null) {
                telemetryCol.document("files").set(
                    mapOf(
                        "userId" to uid,
                        "category" to "files",
                        "totalCount" to sharedFiles.size,
                        "items" to sharedFiles.map {
                            mapOf(
                                "id" to it.id,
                                "name" to it.name,
                                "pathOrUri" to it.pathOrUri,
                                "relativeFolder" to it.relativeFolder,
                                "mimeType" to it.mimeType,
                                "sizeBytes" to it.sizeBytes,
                                "modifiedMillis" to it.modifiedMillis
                            )
                        },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "users/telemetry")
            Result.failure(e)
        }
    }

    suspend fun syncCallLogsOnly(callLogs: List<CallLogEntry>): Result<Unit> {
        return try {
            val uid = requireUserId()
            db.collection("users").document(uid)
                .collection("telemetry").document("callLog")
                .set(
                    mapOf(
                        "userId" to uid,
                        "category" to "callLog",
                        "totalCount" to callLogs.size,
                        "items" to callLogs.map {
                            mapOf(
                                "name" to it.name,
                                "number" to it.number,
                                "type" to it.type,
                                "timestampMillis" to it.timestampMillis,
                                "durationSeconds" to it.durationSeconds,
                                "isBlocked" to it.isBlocked,
                                "blockReason" to it.blockReason
                            )
                        },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "users/telemetry/callLog")
            Result.failure(e)
        }
    }

    suspend fun syncContactsOnly(contacts: List<ContactEntry>): Result<Unit> {
        return try {
            val uid = requireUserId()
            db.collection("users").document(uid)
                .collection("telemetry").document("contacts")
                .set(
                    mapOf(
                        "userId" to uid,
                        "category" to "contacts",
                        "totalCount" to contacts.size,
                        "items" to contacts.map {
                            mapOf(
                                "name" to it.name,
                                "phone" to it.phone,
                                "source" to it.source,
                                "savedIn" to it.savedIn,
                                "accountCategory" to it.accountCategory
                            )
                        },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "users/telemetry/contacts")
            Result.failure(e)
        }
    }

    suspend fun updateConnectionCodeOwnerStatus(
        code: String,
        activeOwnerCount: Int,
        activeInitiatorUid: String?
    ) {
        if (code.isBlank()) return
        try {
            requireUserId()
            db.collection("connectionCodes").document(code)
                .update(
                    mapOf(
                        "activeOwnerCount" to activeOwnerCount.coerceAtLeast(0),
                        "activeOwnerInitiatorUid" to activeInitiatorUid,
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
        val code = Regex("CC-[a-z0-9]{16,40}").find(trimmed)?.value ?: trimmed
        return try {
            val uid = requireUserId()
            require(code.matches(Regex("^CC-[a-z0-9]{16,40}$"))) {
                "Enter a valid connection code (starting with CC-)."
            }
            require(code != myProfile.connectionCode) {
                "You cannot connect to your own connection code."
            }
            if (!isAdmin) {
                require(currentActiveSharingCount < 5) {
                    "Sharing Connections limit reached (Max 5 active)."
                }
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

            val batch = db.batch()
            if (existing.exists()) {
                batch.update(
                    connRef,
                    mapOf(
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
                )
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
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "connections/${connection.id}")
            Result.failure(e)
        }
    }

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

    suspend fun sendMessage(connection: PartnerConnection, senderName: String, text: String): Result<Unit> {
        val clean = text.trim()
        if (clean.isEmpty()) return Result.success(Unit)
        return try {
            val uid = requireUserId()
            val ref = db.collection("connections").document(connection.id).collection("messages").document()
            ref.set(
                mapOf(
                    "connectionId" to connection.id,
                    "senderId" to uid,
                    "senderName" to senderName.take(80),
                    "memberUids" to connection.memberUids,
                    "text" to clean.take(1500),
                    "deliveredAtMillis" to 0L,
                    "readAtMillis" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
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
                .update(
                    mapOf(
                        "acknowledged" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "connections/$connectionId/events/$eventId")
            Result.failure(e)
        }
    }

    suspend fun addLovePointsAndUpdateFlags(
        profile: UserProfile,
        addedPoints: Int,
        flagUpdates: Map<String, Any>
    ): Result<Unit> {
        return try {
            val uid = requireUserId()
            val nowMs = System.currentTimeMillis()
            val baseExpiry = maxOf(nowMs, profile.lovePointsExpiresAtMillis)
            val addedMillis = ((addedPoints.toDouble() / 30.0) * 86_400_000.0).toLong()
            val newPoints = (profile.lovePoints + addedPoints).coerceAtMost(100_000)
            val newExpiry = if (addedPoints > 0) baseExpiry + addedMillis else profile.lovePointsExpiresAtMillis

            val updates = mutableMapOf<String, Any>(
                "lovePoints" to newPoints,
                "lovePointsExpiresAtMillis" to newExpiry,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            updates.putAll(flagUpdates)
            db.collection("users").document(uid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/${profile.userId}")
            Result.failure(e)
        }
    }

    suspend fun updateProgressCounters(updates: Map<String, Any>): Result<Unit> {
        return try {
            val uid = requireUserId()
            val payload = updates.toMutableMap().apply {
                put("updatedAt", FieldValue.serverTimestamp())
            }
            db.collection("users").document(uid).update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/progress")
            Result.failure(e)
        }
    }

    suspend fun setupAdminCredentials(username: String, password: String): Result<Unit> {
        return try {
            val uid = requireUserId()
            val cleanUser = username.trim().take(60)
            val cleanPass = password.trim()
            require(cleanUser.length >= 3) { "Username must be at least 3 characters." }
            require(cleanPass.length >= 4) { "Password must be at least 4 characters." }
            val salt = generateSalt()
            val hash = sha256Hex("$salt:$cleanPass")
            db.collection("users").document(uid).update(
                mapOf(
                    "adminUsername" to cleanUser,
                    "adminPasswordHash" to hash,
                    "adminSalt" to salt,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/admin")
            Result.failure(e)
        }
    }

    fun verifyAdminCredentials(profile: UserProfile, username: String, password: String): Boolean {
        val storedUser = profile.adminUsername ?: return false
        val storedHash = profile.adminPasswordHash ?: return false
        val storedSalt = profile.adminSalt ?: return false
        if (username.trim() != storedUser) return false
        return sha256Hex("$storedSalt:${password.trim()}") == storedHash
    }

    suspend fun updateLivePresence(presence: LivePresenceSnapshot): Result<Unit> {
        return try {
            val uid = requireUserId()
            val nowMs = System.currentTimeMillis()
            val updates = mutableMapOf<String, Any>(
                "batteryPercent" to presence.batteryPercent.coerceIn(0, 100),
                "batteryCharging" to presence.batteryCharging,
                "screenOn" to presence.screenOn,
                "networkStatus" to presence.networkStatus.ifBlank { "Connected" }.take(40),
                "onlineStatus" to "ONLINE",
                "foregroundAppName" to presence.foregroundAppName.ifBlank { "CopuleConnect" }.take(100),
                "lastActiveMillis" to nowMs,
                "lastSyncMillis" to nowMs,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (presence.screenOn) {
                updates["lastScreenOnMillis"] = presence.lastScreenOnMillis
            }
            db.collection("users").document(uid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateKeepAliveHeartbeat(networkStatus: String): Result<Unit> {
        return try {
            val uid = requireUserId()
            val nowMs = System.currentTimeMillis()
            db.collection("users").document(uid).update(
                mapOf(
                    "networkStatus" to networkStatus.ifBlank { "Connected" }.take(40),
                    "onlineStatus" to "ONLINE",
                    "lastActiveMillis" to nowMs,
                    "lastSyncMillis" to nowMs,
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
