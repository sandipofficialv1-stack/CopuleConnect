package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class LocalRewardsState(
    val lovePoints: Int = 0,
    val lovePointsExpiresAtMillis: Long = 0L,
    val starterClaimed: Boolean = false,
    val welcomeBonusClaimed: Boolean = false,
    val newConnectionMilestoneClaimed: Boolean = false,
    val connectPartnerMilestoneClaimed: Boolean = false,
    val dailyResetDay: String = "",
    val dailyFileManagerSeconds: Int = 0,
    val dailyFileManagerClaimed: Boolean = false,
    val dailyRingSessionsCount: Int = 0,
    val dailyRingSessionsClaimed: Boolean = false,
    val dailyAdminLoginsCount: Int = 0,
    val dailyAdminLoginsClaimed: Boolean = false,
    val dailyAppUseSeconds: Int = 0,
    val dailyAppUseClaimed: Boolean = false,
    val dailyMessageSeconds: Int = 0,
    val dailyMessageClaimed: Boolean = false,
    val avatarBase64: String = "",
    val avatarUpdatedAtMillis: Long = 0L
) {
    fun hasActiveLovePoints(nowMillis: Long = System.currentTimeMillis()): Boolean {
        return lovePoints > 0 && lovePointsExpiresAtMillis > nowMillis
    }
}

class LocalRewardsStore private constructor(
    context: Context,
    private val uid: String
) {
    companion object {
        private val instances = ConcurrentHashMap<String, LocalRewardsStore>()

        fun get(context: Context, uid: String): LocalRewardsStore {
            return instances.getOrPut(uid) {
                LocalRewardsStore(context.applicationContext, uid)
            }
        }

        fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    private val prefs: SharedPreferences = context.getSharedPreferences(
        "copule_rewards_$uid",
        Context.MODE_PRIVATE
    )
    private val mutex = Mutex()
    private val _state = MutableStateFlow(LocalRewardsState())
    val state: StateFlow<LocalRewardsState> = _state.asStateFlow()

    init {
        _state.value = readStateLocked()
    }

    private fun readStateLocked(): LocalRewardsState {
        val today = todayKey()
        val storedDay = prefs.getString("dailyResetDay", "") ?: ""
        val sameDay = storedDay == today
        val raw = LocalRewardsState(
            lovePoints = prefs.getInt("lovePoints", 0).coerceIn(0, 100_000),
            lovePointsExpiresAtMillis = prefs.getLong("lovePointsExpiresAtMillis", 0L).coerceAtLeast(0L),
            starterClaimed = prefs.getBoolean("starterClaimed", false),
            welcomeBonusClaimed = prefs.getBoolean("welcomeBonusClaimed", false),
            newConnectionMilestoneClaimed = prefs.getBoolean("newConnectionMilestoneClaimed", false),
            connectPartnerMilestoneClaimed = prefs.getBoolean("connectPartnerMilestoneClaimed", false),
            dailyResetDay = today,
            dailyFileManagerSeconds = if (sameDay) prefs.getInt("dailyFileManagerSeconds", 0).coerceAtLeast(0) else 0,
            dailyFileManagerClaimed = sameDay && prefs.getBoolean("dailyFileManagerClaimed", false),
            dailyRingSessionsCount = if (sameDay) prefs.getInt("dailyRingSessionsCount", 0).coerceAtLeast(0) else 0,
            dailyRingSessionsClaimed = sameDay && prefs.getBoolean("dailyRingSessionsClaimed", false),
            dailyAdminLoginsCount = if (sameDay) prefs.getInt("dailyAdminLoginsCount", 0).coerceAtLeast(0) else 0,
            dailyAdminLoginsClaimed = sameDay && prefs.getBoolean("dailyAdminLoginsClaimed", false),
            dailyAppUseSeconds = if (sameDay) prefs.getInt("dailyAppUseSeconds", 0).coerceAtLeast(0) else 0,
            dailyAppUseClaimed = sameDay && prefs.getBoolean("dailyAppUseClaimed", false),
            dailyMessageSeconds = if (sameDay) prefs.getInt("dailyMessageSeconds", 0).coerceAtLeast(0) else 0,
            dailyMessageClaimed = sameDay && prefs.getBoolean("dailyMessageClaimed", false),
            avatarBase64 = prefs.getString("avatarBase64", "") ?: "",
            avatarUpdatedAtMillis = prefs.getLong("avatarUpdatedAtMillis", 0L).coerceAtLeast(0L)
        )
        if (!sameDay) {
            writeStateLocked(raw)
        }
        return raw
    }

    private fun writeStateLocked(next: LocalRewardsState) {
        prefs.edit()
            .putInt("lovePoints", next.lovePoints.coerceIn(0, 100_000))
            .putLong("lovePointsExpiresAtMillis", next.lovePointsExpiresAtMillis.coerceAtLeast(0L))
            .putBoolean("starterClaimed", next.starterClaimed)
            .putBoolean("welcomeBonusClaimed", next.welcomeBonusClaimed)
            .putBoolean("newConnectionMilestoneClaimed", next.newConnectionMilestoneClaimed)
            .putBoolean("connectPartnerMilestoneClaimed", next.connectPartnerMilestoneClaimed)
            .putString("dailyResetDay", next.dailyResetDay)
            .putInt("dailyFileManagerSeconds", next.dailyFileManagerSeconds.coerceAtLeast(0))
            .putBoolean("dailyFileManagerClaimed", next.dailyFileManagerClaimed)
            .putInt("dailyRingSessionsCount", next.dailyRingSessionsCount.coerceAtLeast(0))
            .putBoolean("dailyRingSessionsClaimed", next.dailyRingSessionsClaimed)
            .putInt("dailyAdminLoginsCount", next.dailyAdminLoginsCount.coerceAtLeast(0))
            .putBoolean("dailyAdminLoginsClaimed", next.dailyAdminLoginsClaimed)
            .putInt("dailyAppUseSeconds", next.dailyAppUseSeconds.coerceAtLeast(0))
            .putBoolean("dailyAppUseClaimed", next.dailyAppUseClaimed)
            .putInt("dailyMessageSeconds", next.dailyMessageSeconds.coerceAtLeast(0))
            .putBoolean("dailyMessageClaimed", next.dailyMessageClaimed)
            .putString("avatarBase64", next.avatarBase64)
            .putLong("avatarUpdatedAtMillis", next.avatarUpdatedAtMillis.coerceAtLeast(0L))
            .apply()
        _state.value = next
    }

    suspend fun migrateFromLegacyFirestoreMap(raw: Map<String, Any?>) {
        if (prefs.getBoolean("legacy_migrated", false)) return
        mutex.withLock {
            if (prefs.getBoolean("legacy_migrated", false)) return
            val cur = readStateLocked()
            val today = cur.dailyResetDay
            val rawDay = raw["dailyResetDay"] as? String
            val sameDay = rawDay == today
            val fsPoints = (raw["lovePoints"] as? Number)?.toInt()?.coerceIn(0, 100_000) ?: 0
            val fsExpiry = (raw["lovePointsExpiresAtMillis"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
            val next = cur.copy(
                lovePoints = maxOf(cur.lovePoints, fsPoints),
                lovePointsExpiresAtMillis = maxOf(cur.lovePointsExpiresAtMillis, fsExpiry),
                starterClaimed = cur.starterClaimed || (raw["starterClaimed"] as? Boolean == true),
                welcomeBonusClaimed = cur.welcomeBonusClaimed || (raw["welcomeBonusClaimed"] as? Boolean == true),
                newConnectionMilestoneClaimed = cur.newConnectionMilestoneClaimed || (raw["newConnectionMilestoneClaimed"] as? Boolean == true),
                connectPartnerMilestoneClaimed = cur.connectPartnerMilestoneClaimed || (raw["connectPartnerMilestoneClaimed"] as? Boolean == true),
                dailyFileManagerSeconds = maxOf(cur.dailyFileManagerSeconds, if (sameDay) (raw["dailyFileManagerSeconds"] as? Number)?.toInt() ?: 0 else 0),
                dailyFileManagerClaimed = cur.dailyFileManagerClaimed || (sameDay && raw["dailyFileManagerClaimed"] as? Boolean == true),
                dailyRingSessionsCount = maxOf(cur.dailyRingSessionsCount, if (sameDay) (raw["dailyRingSessionsCount"] as? Number)?.toInt() ?: 0 else 0),
                dailyRingSessionsClaimed = cur.dailyRingSessionsClaimed || (sameDay && raw["dailyRingSessionsClaimed"] as? Boolean == true),
                dailyAdminLoginsCount = maxOf(cur.dailyAdminLoginsCount, if (sameDay) (raw["dailyAdminLoginsCount"] as? Number)?.toInt() ?: 0 else 0),
                dailyAdminLoginsClaimed = cur.dailyAdminLoginsClaimed || (sameDay && raw["dailyAdminLoginsClaimed"] as? Boolean == true),
                dailyAppUseSeconds = maxOf(cur.dailyAppUseSeconds, if (sameDay) (raw["dailyAppUseSeconds"] as? Number)?.toInt() ?: 0 else 0),
                dailyAppUseClaimed = cur.dailyAppUseClaimed || (sameDay && raw["dailyAppUseClaimed"] as? Boolean == true),
                dailyMessageSeconds = maxOf(cur.dailyMessageSeconds, if (sameDay) (raw["dailyMessageSeconds"] as? Number)?.toInt() ?: 0 else 0),
                dailyMessageClaimed = cur.dailyMessageClaimed || (sameDay && raw["dailyMessageClaimed"] as? Boolean == true)
            )
            writeStateLocked(next)
            prefs.edit().putBoolean("legacy_migrated", true).apply()
        }
    }

    suspend fun claimMilestone(
        claimField: String,
        addedPoints: Int,
        alreadyClaimedMessage: String
    ): Result<Unit> = mutex.withLock {
        val cur = readStateLocked()
        val alreadyClaimed = when (claimField) {
            "starterClaimed" -> cur.starterClaimed
            "welcomeBonusClaimed" -> cur.welcomeBonusClaimed
            "newConnectionMilestoneClaimed" -> cur.newConnectionMilestoneClaimed
            "connectPartnerMilestoneClaimed" -> cur.connectPartnerMilestoneClaimed
            else -> false
        }
        if (alreadyClaimed) {
            return Result.failure(IllegalStateException(alreadyClaimedMessage))
        }
        val nowMs = System.currentTimeMillis()
        val baseExpiry = maxOf(nowMs, cur.lovePointsExpiresAtMillis)
        val addedMillis = ((addedPoints.toDouble() / 30.0) * 86_400_000.0).toLong()
        val newPoints = (cur.lovePoints + addedPoints).coerceIn(0, 100_000)
        val newExpiry = if (addedPoints > 0) baseExpiry + addedMillis else cur.lovePointsExpiresAtMillis

        val next = when (claimField) {
            "starterClaimed" -> cur.copy(
                lovePoints = newPoints,
                lovePointsExpiresAtMillis = newExpiry,
                starterClaimed = true
            )
            "welcomeBonusClaimed" -> cur.copy(
                lovePoints = newPoints,
                lovePointsExpiresAtMillis = newExpiry,
                welcomeBonusClaimed = true
            )
            "newConnectionMilestoneClaimed" -> cur.copy(
                lovePoints = newPoints,
                lovePointsExpiresAtMillis = newExpiry,
                newConnectionMilestoneClaimed = true
            )
            "connectPartnerMilestoneClaimed" -> cur.copy(
                lovePoints = newPoints,
                lovePointsExpiresAtMillis = newExpiry,
                connectPartnerMilestoneClaimed = true
            )
            else -> return Result.failure(IllegalArgumentException("Unknown reward key: $claimField"))
        }
        writeStateLocked(next)
        Result.success(Unit)
    }

    suspend fun claimDailyTask(task: DailyTaskReward): Result<Unit> = mutex.withLock {
        val cur = readStateLocked()
        val (progress, claimed) = when (task) {
            DailyTaskReward.FILE_MANAGER -> cur.dailyFileManagerSeconds to cur.dailyFileManagerClaimed
            DailyTaskReward.RING_PARTNER -> cur.dailyRingSessionsCount to cur.dailyRingSessionsClaimed
            DailyTaskReward.ADMIN_LOGIN -> cur.dailyAdminLoginsCount to cur.dailyAdminLoginsClaimed
            DailyTaskReward.APP_USE -> cur.dailyAppUseSeconds to cur.dailyAppUseClaimed
            DailyTaskReward.MESSAGE_USE -> cur.dailyMessageSeconds to cur.dailyMessageClaimed
        }
        if (claimed) {
            return Result.failure(IllegalStateException("${task.title} already claimed today."))
        }
        if (progress < task.targetValue) {
            return Result.failure(IllegalStateException("Complete ${task.title} before claiming."))
        }
        val nowMs = System.currentTimeMillis()
        val baseExpiry = maxOf(nowMs, cur.lovePointsExpiresAtMillis)
        val addedMillis = ((task.rewardPoints.toDouble() / 30.0) * 86_400_000.0).toLong()
        val newPoints = (cur.lovePoints + task.rewardPoints).coerceIn(0, 100_000)
        val newExpiry = baseExpiry + addedMillis

        val next = when (task) {
            DailyTaskReward.FILE_MANAGER -> cur.copy(
                lovePoints = newPoints,
                lovePointsExpiresAtMillis = newExpiry,
                dailyFileManagerClaimed = true
            )
            DailyTaskReward.RING_PARTNER -> cur.copy(
                lovePoints = newPoints,
                lovePointsExpiresAtMillis = newExpiry,
                dailyRingSessionsClaimed = true
            )
            DailyTaskReward.ADMIN_LOGIN -> cur.copy(
                lovePoints = newPoints,
                lovePointsExpiresAtMillis = newExpiry,
                dailyAdminLoginsClaimed = true
            )
            DailyTaskReward.APP_USE -> cur.copy(
                lovePoints = newPoints,
                lovePointsExpiresAtMillis = newExpiry,
                dailyAppUseClaimed = true
            )
            DailyTaskReward.MESSAGE_USE -> cur.copy(
                lovePoints = newPoints,
                lovePointsExpiresAtMillis = newExpiry,
                dailyMessageClaimed = true
            )
        }
        writeStateLocked(next)
        Result.success(Unit)
    }

    suspend fun incrementCounters(
        appDeltaSec: Int = 0,
        fileDeltaSec: Int = 0,
        msgDeltaSec: Int = 0,
        ringDelta: Int = 0,
        adminDelta: Int = 0
    ): Unit = mutex.withLock {
        val cur = readStateLocked()
        val nextApp = (cur.dailyAppUseSeconds + appDeltaSec.coerceAtLeast(0)).coerceAtMost(86_400)
        val nextFile = (cur.dailyFileManagerSeconds + fileDeltaSec.coerceAtLeast(0)).coerceAtMost(86_400)
        val nextMsg = (cur.dailyMessageSeconds + msgDeltaSec.coerceAtLeast(0)).coerceAtMost(86_400)
        val nextRing = (cur.dailyRingSessionsCount + ringDelta.coerceAtLeast(0)).coerceAtMost(500)
        val nextAdmin = (cur.dailyAdminLoginsCount + adminDelta.coerceAtLeast(0)).coerceAtMost(100)
        if (nextApp == cur.dailyAppUseSeconds &&
            nextFile == cur.dailyFileManagerSeconds &&
            nextMsg == cur.dailyMessageSeconds &&
            nextRing == cur.dailyRingSessionsCount &&
            nextAdmin == cur.dailyAdminLoginsCount
        ) {
            return@withLock
        }
        writeStateLocked(
            cur.copy(
                dailyAppUseSeconds = nextApp,
                dailyFileManagerSeconds = nextFile,
                dailyMessageSeconds = nextMsg,
                dailyRingSessionsCount = nextRing,
                dailyAdminLoginsCount = nextAdmin
            )
        )
    }

    suspend fun ensureDailyFresh() = mutex.withLock {
        val cur = readStateLocked()
        if (_state.value != cur) {
            _state.value = cur
        }
    }

    suspend fun syncFromRemoteWallet(wallet: WalletState) = mutex.withLock {
        val cur = readStateLocked()
        val today = cur.dailyResetDay
        val sameDay = wallet.dailyResetDay == today
        val resolvedAvatar: String
        val resolvedAvatarAt: Long
        if (wallet.avatarUpdatedAtMillis > cur.avatarUpdatedAtMillis) {
            resolvedAvatar = wallet.avatarBase64
            resolvedAvatarAt = wallet.avatarUpdatedAtMillis
        } else if (cur.avatarBase64.isNotBlank() || cur.avatarUpdatedAtMillis > 0L) {
            resolvedAvatar = cur.avatarBase64
            resolvedAvatarAt = cur.avatarUpdatedAtMillis
        } else {
            resolvedAvatar = wallet.avatarBase64
            resolvedAvatarAt = wallet.avatarUpdatedAtMillis
        }
        val next = cur.copy(
            lovePoints = wallet.balance.coerceIn(0, 1_000_000),
            lovePointsExpiresAtMillis = wallet.lovePointsExpiresAtMillis.coerceAtLeast(0L),
            starterClaimed = cur.starterClaimed || wallet.starterClaimed,
            welcomeBonusClaimed = cur.welcomeBonusClaimed || wallet.welcomeBonusClaimed,
            newConnectionMilestoneClaimed = cur.newConnectionMilestoneClaimed || wallet.newConnectionMilestoneClaimed,
            connectPartnerMilestoneClaimed = cur.connectPartnerMilestoneClaimed || wallet.connectPartnerMilestoneClaimed,
            dailyFileManagerSeconds = maxOf(cur.dailyFileManagerSeconds, if (sameDay) wallet.dailyFileManagerSeconds else 0),
            dailyFileManagerClaimed = cur.dailyFileManagerClaimed || (sameDay && wallet.dailyFileManagerClaimed),
            dailyRingSessionsCount = maxOf(cur.dailyRingSessionsCount, if (sameDay) wallet.dailyRingSessionsCount else 0),
            dailyRingSessionsClaimed = cur.dailyRingSessionsClaimed || (sameDay && wallet.dailyRingSessionsClaimed),
            dailyAdminLoginsCount = maxOf(cur.dailyAdminLoginsCount, if (sameDay) wallet.dailyAdminLoginsCount else 0),
            dailyAdminLoginsClaimed = cur.dailyAdminLoginsClaimed || (sameDay && wallet.dailyAdminLoginsClaimed),
            dailyAppUseSeconds = maxOf(cur.dailyAppUseSeconds, if (sameDay) wallet.dailyAppUseSeconds else 0),
            dailyAppUseClaimed = cur.dailyAppUseClaimed || (sameDay && wallet.dailyAppUseClaimed),
            dailyMessageSeconds = maxOf(cur.dailyMessageSeconds, if (sameDay) wallet.dailyMessageSeconds else 0),
            dailyMessageClaimed = cur.dailyMessageClaimed || (sameDay && wallet.dailyMessageClaimed),
            avatarBase64 = resolvedAvatar,
            avatarUpdatedAtMillis = resolvedAvatarAt
        )
        writeStateLocked(next)
        prefs.edit().putBoolean("server_wallet_migrated", true).apply()
    }

    suspend fun updateAvatar(base64: String, updatedAtMillis: Long = System.currentTimeMillis()) = mutex.withLock {
        val cur = readStateLocked()
        writeStateLocked(
            cur.copy(
                avatarBase64 = base64,
                avatarUpdatedAtMillis = updatedAtMillis.coerceAtLeast(0L)
            )
        )
    }

    suspend fun debitPoints(points: Int): Result<Unit> = mutex.withLock {
        if (points <= 0) return@withLock Result.success(Unit)
        val cur = readStateLocked()
        if (cur.lovePoints < points) {
            return@withLock Result.failure(IllegalStateException("Insufficient Love Points ($points required)."))
        }
        val nextPoints = (cur.lovePoints - points).coerceAtLeast(0)
        val nextExpiry = deductExpiryMillisForCoins(
            currentExpiryMillis = cur.lovePointsExpiresAtMillis,
            coinsDeducted = points,
            newBalance = nextPoints
        )
        writeStateLocked(
            cur.copy(
                lovePoints = nextPoints,
                lovePointsExpiresAtMillis = nextExpiry
            )
        )
        Result.success(Unit)
    }

    suspend fun refundPointsLocally(points: Int) = mutex.withLock {
        if (points <= 0) return@withLock
        val cur = readStateLocked()
        val nextPoints = (cur.lovePoints + points).coerceIn(0, 100_000)
        val nextExpiry = creditExpiryMillisForCoins(
            currentExpiryMillis = cur.lovePointsExpiresAtMillis,
            coinsAdded = points
        )
        writeStateLocked(
            cur.copy(
                lovePoints = nextPoints,
                lovePointsExpiresAtMillis = nextExpiry
            )
        )
    }

    /**
     * Spreads 30 Love Points / 24 hours across hourly ticks (1, 1, 1, 2 = 5 LP per 4h = 30 LP/24h)
     * whenever the user has at least 1 active partner connection. Resets cleanly when disconnected.
     */
    suspend fun settleHourlyPartnerBilling(
        hasActivePartner: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): Int = mutex.withLock {
        if (!hasActivePartner) {
            if (prefs.getLong("hourlyBillingLastAtMillis", 0L) != 0L) {
                prefs.edit().putLong("hourlyBillingLastAtMillis", 0L).apply()
            }
            return@withLock 0
        }
        val lastAt = prefs.getLong("hourlyBillingLastAtMillis", 0L)
        if (lastAt <= 0L) {
            prefs.edit().putLong("hourlyBillingLastAtMillis", nowMillis).apply()
            return@withLock 0
        }
        val elapsedHours = ((nowMillis - lastAt) / 3_600_000L).toInt()
        if (elapsedHours <= 0) {
            return@withLock 0
        }
        val hoursToBill = elapsedHours.coerceAtMost(48)
        var stepIdx = prefs.getInt("hourlyBillingStepIndex", 0).coerceIn(0, 23)
        var totalCost = 0
        repeat(hoursToBill) {
            totalCost += if (stepIdx % 4 == 3) 2 else 1
            stepIdx = (stepIdx + 1) % 24
        }
        val advancedLastAt = lastAt + elapsedHours * 3_600_000L
        prefs.edit()
            .putLong("hourlyBillingLastAtMillis", advancedLastAt)
            .putInt("hourlyBillingStepIndex", stepIdx)
            .apply()

        val cur = readStateLocked()
        val actualDebit = minOf(totalCost, cur.lovePoints).coerceAtLeast(0)
        if (actualDebit > 0) {
            val nextPoints = (cur.lovePoints - actualDebit).coerceAtLeast(0)
            val nextExpiry = deductExpiryMillisForCoins(
                currentExpiryMillis = cur.lovePointsExpiresAtMillis,
                coinsDeducted = actualDebit,
                newBalance = nextPoints,
                nowMillis = nowMillis
            )
            writeStateLocked(
                cur.copy(
                    lovePoints = nextPoints,
                    lovePointsExpiresAtMillis = nextExpiry
                )
            )
        }
        actualDebit
    }

    fun isServerWalletMigrated(): Boolean = prefs.getBoolean("server_wallet_migrated", false)

    fun markServerWalletMigrated() {
        prefs.edit().putBoolean("server_wallet_migrated", true).apply()
    }
}

class LocalChatStore private constructor(
    context: Context,
    private val uid: String
) {
    companion object {
        const val MESSAGE_TTL_MS: Long = 86_400_000L // 24 hours fixed disappearing chat window
        private val instances = ConcurrentHashMap<String, LocalChatStore>()

        fun isMessageExpired(msg: PartnerMessage, nowMs: Long = System.currentTimeMillis()): Boolean {
            val createdMs = (msg.createdAt ?: msg.updatedAt)?.toDate()?.time ?: return false
            return createdMs > 0L && (nowMs - createdMs) >= MESSAGE_TTL_MS
        }

        fun get(context: Context, uid: String): LocalChatStore {
            return instances.getOrPut(uid) {
                LocalChatStore(context.applicationContext, uid)
            }
        }
    }

    private val prefs: SharedPreferences = context.getSharedPreferences(
        "copule_chat_$uid",
        Context.MODE_PRIVATE
    )
    private val lock = Any()
    private val _messagesByConn = MutableStateFlow<Map<String, List<PartnerMessage>>>(emptyMap())
    val messagesByConn: StateFlow<Map<String, List<PartnerMessage>>> = _messagesByConn.asStateFlow()

    private val _eventsByConn = MutableStateFlow<Map<String, List<PartnerEvent>>>(emptyMap())
    val eventsByConn: StateFlow<Map<String, List<PartnerEvent>>> = _eventsByConn.asStateFlow()

    fun loadMessages(connectionId: String): List<PartnerMessage> {
        synchronized(lock) {
            val nowMs = System.currentTimeMillis()
            val existing = _messagesByConn.value[connectionId]
            if (existing != null) {
                val fresh = existing.filterNot { isMessageExpired(it, nowMs) }
                if (fresh.size != existing.size) {
                    saveMessagesLocked(connectionId, fresh)
                }
                return fresh
            }
            val raw = prefs.getString("msgs_$connectionId", null) ?: return emptyList()
            val parsed = parseMessages(raw)
            val fresh = parsed.filterNot { isMessageExpired(it, nowMs) }
            if (fresh.size != parsed.size) {
                saveMessagesLocked(connectionId, fresh)
            } else {
                _messagesByConn.update { it + (connectionId to fresh) }
            }
            return fresh
        }
    }

    fun upsertMessages(connectionId: String, incoming: List<PartnerMessage>) {
        if (incoming.isEmpty()) return
        synchronized(lock) {
            val nowMs = System.currentTimeMillis()
            val current = loadMessages(connectionId)
            val byId = LinkedHashMap<String, PartnerMessage>()
            current.forEach { if (it.id.isNotBlank() && !isMessageExpired(it, nowMs)) byId[it.id] = it }
            incoming.forEach { msg ->
                if (msg.id.isBlank() || isMessageExpired(msg, nowMs)) return@forEach
                val prev = byId[msg.id]
                val merged = if (prev != null) {
                    msg.copy(
                        deliveredAtMillis = maxOf(prev.deliveredAtMillis, msg.deliveredAtMillis),
                        readAtMillis = maxOf(prev.readAtMillis, msg.readAtMillis),
                        createdAt = msg.createdAt ?: prev.createdAt,
                        updatedAt = msg.updatedAt ?: prev.updatedAt
                    )
                } else {
                    msg
                }
                byId[msg.id] = merged
            }
            val sorted = byId.values
                .filterNot { isMessageExpired(it, nowMs) }
                .sortedBy { it.createdAt?.toDate()?.time ?: nowMs }
                .takeLast(250)
            saveMessagesLocked(connectionId, sorted)
        }
    }

    fun pruneExpiredMessages(
        connectionId: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        synchronized(lock) {
            val targetIds = if (!connectionId.isNullOrBlank()) {
                listOf(connectionId)
            } else {
                val fromPrefs = prefs.all.keys
                    .filter { it.startsWith("msgs_") }
                    .map { it.removePrefix("msgs_") }
                (_messagesByConn.value.keys + fromPrefs).distinct()
            }
            var totalRemoved = 0
            for (cid in targetIds) {
                val raw = prefs.getString("msgs_$cid", null)
                val baseList = _messagesByConn.value[cid] ?: if (raw != null) parseMessages(raw) else emptyList()
                if (baseList.isEmpty()) continue
                val fresh = baseList.filterNot { isMessageExpired(it, nowMs) }
                val removed = baseList.size - fresh.size
                if (removed > 0) {
                    totalRemoved += removed
                    saveMessagesLocked(cid, fresh)
                }
            }
            return totalRemoved
        }
    }

    fun markMessageReadLocally(connectionId: String, msgId: String, timestampMs: Long) {
        synchronized(lock) {
            val current = loadMessages(connectionId)
            var changed = false
            val updated = current.map { msg ->
                if (msg.id == msgId) {
                    changed = true
                    msg.copy(
                        deliveredAtMillis = maxOf(msg.deliveredAtMillis, timestampMs),
                        readAtMillis = maxOf(msg.readAtMillis, timestampMs)
                    )
                } else msg
            }
            if (changed) saveMessagesLocked(connectionId, updated)
        }
    }

    private fun saveMessagesLocked(connectionId: String, list: List<PartnerMessage>) {
        val arr = JSONArray()
        list.forEach { m ->
            val obj = JSONObject()
            obj.put("id", m.id)
            obj.put("connectionId", m.connectionId)
            obj.put("senderId", m.senderId)
            obj.put("senderName", m.senderName)
            obj.put("memberUids", JSONArray(m.memberUids))
            obj.put("text", m.text)
            obj.put("deliveredAtMillis", m.deliveredAtMillis)
            obj.put("readAtMillis", m.readAtMillis)
            obj.put("createdMs", (m.createdAt ?: m.updatedAt)?.toDate()?.time ?: System.currentTimeMillis())
            arr.put(obj)
        }
        prefs.edit().putString("msgs_$connectionId", arr.toString()).apply()
        _messagesByConn.update { it + (connectionId to list) }
    }

    private fun parseMessages(raw: String): List<PartnerMessage> {
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<PartnerMessage>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val membersArr = obj.optJSONArray("memberUids")
                val members = if (membersArr != null) {
                    (0 until membersArr.length()).mapNotNull { membersArr.optString(it).takeIf { s -> s.isNotBlank() } }
                } else emptyList()
                val createdMs = obj.optLong("createdMs", 0L)
                val ts = if (createdMs > 0L) Timestamp(Date(createdMs)) else null
                list.add(
                    PartnerMessage(
                        id = obj.optString("id"),
                        connectionId = obj.optString("connectionId"),
                        senderId = obj.optString("senderId"),
                        senderName = obj.optString("senderName"),
                        memberUids = members,
                        text = obj.optString("text"),
                        deliveredAtMillis = obj.optLong("deliveredAtMillis", 0L),
                        readAtMillis = obj.optLong("readAtMillis", 0L),
                        createdAt = ts,
                        updatedAt = ts
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun loadEvents(connectionId: String): List<PartnerEvent> {
        synchronized(lock) {
            val existing = _eventsByConn.value[connectionId]
            if (existing != null) return existing
            val raw = prefs.getString("evts_$connectionId", null) ?: return emptyList()
            val list = parseEvents(raw)
            _eventsByConn.update { it + (connectionId to list) }
            return list
        }
    }

    fun upsertEvents(connectionId: String, incoming: List<PartnerEvent>) {
        if (incoming.isEmpty()) return
        synchronized(lock) {
            val current = loadEvents(connectionId)
            val byId = LinkedHashMap<String, PartnerEvent>()
            current.forEach { if (it.id.isNotBlank()) byId[it.id] = it }
            incoming.forEach { evt ->
                if (evt.id.isNotBlank()) {
                    val prev = byId[evt.id]
                    val merged = if (prev != null && prev.acknowledged && !evt.acknowledged) {
                        evt.copy(acknowledged = true)
                    } else {
                        evt
                    }
                    byId[evt.id] = merged
                }
            }
            val sorted = byId.values
                .sortedByDescending { it.createdAt?.toDate()?.time ?: System.currentTimeMillis() }
                .take(80)
            saveEventsLocked(connectionId, sorted)
        }
    }

    fun markEventAcknowledged(connectionId: String, eventId: String) {
        synchronized(lock) {
            val current = loadEvents(connectionId)
            var changed = false
            val updated = current.map { evt ->
                if (evt.id == eventId && !evt.acknowledged) {
                    changed = true
                    evt.copy(acknowledged = true)
                } else evt
            }
            if (changed) saveEventsLocked(connectionId, updated)
        }
    }

    fun markAllPendingRingsAcknowledged(connectionId: String) {
        synchronized(lock) {
            val current = loadEvents(connectionId)
            var changed = false
            val updated = current.map { evt ->
                if ((evt.eventType == "RING_START" || evt.eventType == "RING_STOP") && !evt.acknowledged) {
                    changed = true
                    evt.copy(acknowledged = true)
                } else evt
            }
            if (changed) saveEventsLocked(connectionId, updated)
        }
    }

    private fun saveEventsLocked(connectionId: String, list: List<PartnerEvent>) {
        val arr = JSONArray()
        list.forEach { e ->
            val obj = JSONObject()
            obj.put("id", e.id)
            obj.put("connectionId", e.connectionId)
            obj.put("senderId", e.senderId)
            obj.put("senderName", e.senderName)
            obj.put("targetUid", e.targetUid)
            obj.put("memberUids", JSONArray(e.memberUids))
            obj.put("eventType", e.eventType)
            obj.put("payloadText", e.payloadText)
            if (!e.url.isNullOrBlank()) obj.put("url", e.url)
            obj.put("respectDeviceMode", e.respectDeviceMode)
            obj.put("acknowledged", e.acknowledged)
            obj.put("createdMs", e.createdAt?.toDate()?.time ?: System.currentTimeMillis())
            arr.put(obj)
        }
        prefs.edit().putString("evts_$connectionId", arr.toString()).apply()
        _eventsByConn.update { it + (connectionId to list) }
    }

    private fun parseEvents(raw: String): List<PartnerEvent> {
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<PartnerEvent>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val membersArr = obj.optJSONArray("memberUids")
                val members = if (membersArr != null) {
                    (0 until membersArr.length()).mapNotNull { membersArr.optString(it).takeIf { s -> s.isNotBlank() } }
                } else emptyList()
                val createdMs = obj.optLong("createdMs", 0L)
                val ts = if (createdMs > 0L) Timestamp(Date(createdMs)) else null
                list.add(
                    PartnerEvent(
                        id = obj.optString("id"),
                        connectionId = obj.optString("connectionId"),
                        senderId = obj.optString("senderId"),
                        senderName = obj.optString("senderName"),
                        targetUid = obj.optString("targetUid"),
                        memberUids = members,
                        eventType = obj.optString("eventType"),
                        payloadText = obj.optString("payloadText"),
                        url = obj.optString("url").takeIf { it.isNotBlank() },
                        respectDeviceMode = obj.optBoolean("respectDeviceMode", true),
                        acknowledged = obj.optBoolean("acknowledged", true),
                        createdAt = ts,
                        updatedAt = ts
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }
}

object LivePartnerStateHub {
    private const val PREFS_NAME = "copule_live_partner_cache"
    private const val KEY_PROFILES_MAP = "profiles_json_map"

    private val _partnerProfiles = MutableStateFlow<Map<String, UserProfile>>(emptyMap())
    val partnerProfiles: StateFlow<Map<String, UserProfile>> = _partnerProfiles.asStateFlow()

    private val _partnerTelemetries = MutableStateFlow<Map<String, TelemetryBundle>>(emptyMap())
    val partnerTelemetries: StateFlow<Map<String, TelemetryBundle>> = _partnerTelemetries.asStateFlow()

    private val _serverClockOffsetMs = MutableStateFlow<Long?>(null)
    val serverClockOffsetMs: StateFlow<Long?> = _serverClockOffsetMs.asStateFlow()

    @Volatile
    private var loadedForUid: String? = null

    fun ensureLoaded(context: Context, uid: String) {
        if (uid.isBlank() || loadedForUid == uid) return
        loadedForUid = uid
        try {
            val prefs = context.applicationContext.getSharedPreferences("${PREFS_NAME}_$uid", Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_PROFILES_MAP, null) ?: return
            val root = JSONObject(raw)
            val restored = HashMap<String, UserProfile>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val partnerUid = keys.next()
                val item = root.optJSONObject(partnerUid) ?: continue
                val serverMs = item.optLong("serverMs", 0L)
                val displayName = item.optString("name", "Partner")
                val payload = item.optString("json", "")
                if (payload.isNotBlank()) {
                    val ts = if (serverMs > 0L) Timestamp(Date(serverMs)) else null
                    val decoded = RelayJsonCodec.decodePresence(
                        partnerUid = partnerUid,
                        displayName = displayName,
                        json = payload,
                        serverUpdatedAt = ts,
                        hasCustomNickname = true
                    )
                    if (decoded != null) {
                        restored[partnerUid] = decoded
                    }
                }
            }
            if (restored.isNotEmpty()) {
                _partnerProfiles.update { existing -> restored + existing }
            }
        } catch (_: Exception) {
        }
    }

    fun updateServerClockOffset(serverTimeMs: Long, localNowMs: Long = System.currentTimeMillis()) {
        if (serverTimeMs <= 0L) return
        val offset = localNowMs - serverTimeMs
        if (kotlin.math.abs(offset) <= 86_400_000L * 30L) {
            _serverClockOffsetMs.value = offset
        }
    }

    fun updatePresence(
        partnerUid: String,
        profile: UserProfile,
        context: Context? = null,
        ownerUid: String? = null,
        rawJson: String? = null,
        fromCache: Boolean = false
    ) {
        if (partnerUid.isBlank()) return
        var accepted = false
        _partnerProfiles.update { current ->
            val prev = current[partnerUid]
            if (prev != null) {
                val existingTs = maxOf(prev.updatedAt?.toDate()?.time ?: 0L, prev.lastActiveMillis)
                val incomingTs = maxOf(profile.updatedAt?.toDate()?.time ?: 0L, profile.lastActiveMillis)
                val shouldAccept = com.example.device.SessionOrderingPolicy.shouldAcceptIncomingPresence(
                    existingSessionId = prev.sessionId,
                    existingHeartbeatSeq = prev.heartbeatSeq,
                    existingTimestampMs = existingTs,
                    incomingSessionId = profile.sessionId,
                    incomingHeartbeatSeq = profile.heartbeatSeq,
                    incomingTimestampMs = incomingTs,
                    fromCache = fromCache
                )
                if (!shouldAccept) {
                    return@update current
                }
            }
            accepted = true
            val merged = profile.copy(
                avatarBase64 = if (profile.avatarBase64.isBlank() && !prev?.avatarBase64.isNullOrBlank()) {
                    prev!!.avatarBase64
                } else {
                    profile.avatarBase64
                },
                permissionsGrantedMap = if (profile.permissionsGrantedMap.isEmpty() && !prev?.permissionsGrantedMap.isNullOrEmpty()) {
                    prev!!.permissionsGrantedMap
                } else {
                    profile.permissionsGrantedMap
                },
                lastDeviceTelemetrySyncMillis = maxOf(
                    profile.lastDeviceTelemetrySyncMillis,
                    prev?.lastDeviceTelemetrySyncMillis ?: 0L
                ),
                lastRelaySyncMillis = maxOf(profile.lastRelaySyncMillis, System.currentTimeMillis())
            )
            current + (partnerUid to merged)
        }
        if (accepted && context != null && !ownerUid.isNullOrBlank() && !rawJson.isNullOrBlank()) {
            try {
                val prefs = context.applicationContext.getSharedPreferences("${PREFS_NAME}_$ownerUid", Context.MODE_PRIVATE)
                val existingRaw = prefs.getString(KEY_PROFILES_MAP, null)
                val root = if (!existingRaw.isNullOrBlank()) JSONObject(existingRaw) else JSONObject()
                root.put(
                    partnerUid,
                    JSONObject().apply {
                        put("name", profile.displayName)
                        put("serverMs", profile.updatedAt?.toDate()?.time ?: 0L)
                        put("json", rawJson)
                    }
                )
                prefs.edit().putString(KEY_PROFILES_MAP, root.toString()).apply()
            } catch (_: Exception) {
            }
        }
    }

    fun updateTelemetryCategory(partnerUid: String, category: String, incoming: TelemetryBundle) {
        if (partnerUid.isBlank()) return
        val nowMs = System.currentTimeMillis()
        _partnerTelemetries.update { map ->
            val current = map[partnerUid] ?: TelemetryBundle()
            val merged = when (category) {
                "usage" -> current.copy(
                    usageDateLabel = incoming.usageDateLabel.ifBlank { current.usageDateLabel },
                    totalScreenTimeMinutes = incoming.totalScreenTimeMinutes,
                    foregroundAppName = incoming.foregroundAppName.ifBlank { current.foregroundAppName },
                    usageApps = incoming.usageApps
                )
                "appList" -> current.copy(installedApps = incoming.installedApps)
                "contacts" -> current.copy(contacts = incoming.contacts)
                "callLog" -> current.copy(callLog = incoming.callLog)
                "files" -> current.copy(files = incoming.files)
                "all" -> TelemetryBundle(
                    usageDateLabel = incoming.usageDateLabel.ifBlank { current.usageDateLabel },
                    totalScreenTimeMinutes = if (incoming.usageApps.isNotEmpty() || incoming.totalScreenTimeMinutes > 0) incoming.totalScreenTimeMinutes else current.totalScreenTimeMinutes,
                    foregroundAppName = incoming.foregroundAppName.ifBlank { current.foregroundAppName },
                    usageApps = if (incoming.usageApps.isNotEmpty()) incoming.usageApps else current.usageApps,
                    installedApps = if (incoming.installedApps.isNotEmpty()) incoming.installedApps else current.installedApps,
                    contacts = if (incoming.contacts.isNotEmpty()) incoming.contacts else current.contacts,
                    callLog = if (incoming.callLog.isNotEmpty()) incoming.callLog else current.callLog,
                    files = if (incoming.files.isNotEmpty()) incoming.files else current.files
                )
                else -> current
            }
            map + (partnerUid to merged)
        }
        _partnerProfiles.update { profiles ->
            val existing = profiles[partnerUid] ?: return@update profiles
            val refreshedFg = if ((category == "usage" || category == "all") &&
                incoming.foregroundAppName.isNotBlank() &&
                incoming.foregroundAppName != "CopuleConnect"
            ) {
                incoming.foregroundAppName
            } else {
                existing.foregroundAppName
            }
            profiles + (
                partnerUid to existing.copy(
                    foregroundAppName = refreshedFg,
                    lastForegroundAppSyncMillis = if (category == "usage" || category == "all") nowMs else existing.lastForegroundAppSyncMillis,
                    lastDeviceTelemetrySyncMillis = nowMs,
                    lastRelaySyncMillis = nowMs
                )
            )
        }
    }

    fun clearPartner(partnerUid: String, context: Context? = null, ownerUid: String? = null) {
        if (partnerUid.isBlank()) return
        _partnerProfiles.update { it - partnerUid }
        _partnerTelemetries.update { it - partnerUid }
        if (context != null && !ownerUid.isNullOrBlank()) {
            try {
                val prefs = context.applicationContext.getSharedPreferences("${PREFS_NAME}_$ownerUid", Context.MODE_PRIVATE)
                val existingRaw = prefs.getString(KEY_PROFILES_MAP, null) ?: return
                val root = JSONObject(existingRaw)
                root.remove(partnerUid)
                prefs.edit().putString(KEY_PROFILES_MAP, root.toString()).apply()
            } catch (_: Exception) {
            }
        }
    }

    fun clearAll(context: Context? = null) {
        val uid = loadedForUid
        loadedForUid = null
        _partnerProfiles.value = emptyMap()
        _partnerTelemetries.value = emptyMap()
        _serverClockOffsetMs.value = null
        if (context != null && !uid.isNullOrBlank()) {
            try {
                context.applicationContext.getSharedPreferences("${PREFS_NAME}_$uid", Context.MODE_PRIVATE)
                    .edit().clear().apply()
            } catch (_: Exception) {
            }
        }
    }
}
