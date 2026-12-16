package com.example.device

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import androidx.core.os.UserManagerCompat
import com.example.data.CallDetectionCodec
import com.example.data.ConnectionLog
import com.example.data.CopuleConnectRepository
import com.example.data.LivePartnerStateHub
import com.example.data.LocalChatStore
import com.example.data.LocalRewardsStore
import com.example.data.PartnerConnection
import com.example.data.RelayJsonCodec
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class SyncWatchdogJobService : JobService() {
    companion object {
        private const val JOB_ID = 4299
        private const val JOB_ID_RECOVERY = 4300
        private const val JOB_ID_NETWORK_RECOVERY = 4301

        fun schedule(context: Context) {
            try {
                if (!UserManagerCompat.isUserUnlocked(context)) return
                val appCtx = context.applicationContext
                val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                val existing = scheduler.getPendingJob(JOB_ID)
                if (existing != null) return
                val component = ComponentName(appCtx, SyncWatchdogJobService::class.java)
                val info = JobInfo.Builder(JOB_ID, component)
                    .setPersisted(true)
                    .setPeriodic(15 * 60 * 1000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
                    .build()
                scheduler.schedule(info)
            } catch (_: Exception) {
            }
        }

        fun scheduleImmediateRecovery(context: Context) {
            try {
                if (!UserManagerCompat.isUserUnlocked(context)) return
                val appCtx = context.applicationContext
                val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                val component = ComponentName(appCtx, SyncWatchdogJobService::class.java)
                val info = JobInfo.Builder(JOB_ID_RECOVERY, component)
                    .setMinimumLatency(2_500L)
                    .setOverrideDeadline(8_000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
                    .build()
                scheduler.schedule(info)
            } catch (_: Exception) {
            }
        }

        fun scheduleBackoffRecovery(context: Context, reason: String) {
            try {
                if (!UserManagerCompat.isUserUnlocked(context)) return
                val appCtx = context.applicationContext
                val delayMs = SyncHealthTracker.recordRecoveryFailure(appCtx, reason)
                val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                val component = ComponentName(appCtx, SyncWatchdogJobService::class.java)
                val info = JobInfo.Builder(JOB_ID_RECOVERY, component)
                    .setMinimumLatency(delayMs)
                    .setOverrideDeadline(delayMs + 30_000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
                    .build()
                scheduler.schedule(info)
                ConnectionLog.w("WATCHDOG_BACKOFF_SCHEDULED reason=$reason delayMs=$delayMs")
            } catch (_: Exception) {
            }
        }

        fun scheduleNetworkRecovery(context: Context) {
            try {
                if (!UserManagerCompat.isUserUnlocked(context)) return
                val appCtx = context.applicationContext
                val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                val existing = scheduler.getPendingJob(JOB_ID_NETWORK_RECOVERY)
                if (existing != null) return
                val component = ComponentName(appCtx, SyncWatchdogJobService::class.java)
                val info = JobInfo.Builder(JOB_ID_NETWORK_RECOVERY, component)
                    .setPersisted(true)
                    .setMinimumLatency(2_000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build()
                scheduler.schedule(info)
            } catch (_: Exception) {
            }
        }

        fun cancel(context: Context) {
            try {
                val scheduler = context.applicationContext
                    .getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                scheduler?.cancel(JOB_ID)
                scheduler?.cancel(JOB_ID_RECOVERY)
                scheduler?.cancel(JOB_ID_NETWORK_RECOVERY)
            } catch (_: Exception) {
            }
        }

        /**
         * Executes direct bounded background synchronization inside JobScheduler's OS-granted wakelock + network
         * window whenever Android 12–16 blocks starting a background ForegroundService (or post-6h DATA_SYNC timeout).
         */
        suspend fun performDirectFallbackSync(
            context: Context,
            uid: String,
            netAssessment: NetworkAssessment,
            reason: String
        ): Boolean {
            if (!netAssessment.canAttemptBackendSync) return false
            val appCtx = context.applicationContext
            val repository = CopuleConnectRepository(appCtx)
            val collector = DeviceTelemetryCollector(appCtx)
            val rewards = LocalRewardsStore.get(appCtx, uid).state.value
            val chatStore = LocalChatStore.get(appCtx, uid)
            val notificationHelper = PartnerNotificationHelper(appCtx)
            LivePartnerStateHub.ensureLoaded(appCtx, uid)

            val connections = repository.fetchConnectionsOnce(uid).filter { it.isActive() }
            if (connections.isEmpty()) return true

            val myDisplayName = Firebase.auth.currentUser?.displayName?.takeIf { it.isNotBlank() } ?: "Partner"
            val sharingConns = connections.filter { it.ownerUid == uid && it.initiatorUid != uid }
            val anyPushSuccess = if (sharingConns.isNotEmpty()) {
                val presence = collector.collectLivePresence()
                val permsMap = collector.collectPermissionsMap()
                val deviceName = collector.collectDeviceName()
                val deviceModel = collector.collectDeviceModel()
                val androidVersion = collector.collectAndroidVersion()
                val deviceId = SyncHealthTracker.getOrCreateDeviceId(appCtx)
                val reachability = netAssessment.resolveReachabilityState()
                val wireStatus = NetworkTransitionEvaluator.resolveLocalPresenceState(
                    assessment = netAssessment,
                    consecutiveSyncFailures = SyncHealthTracker.getConsecutiveFailures(),
                    isServiceRunning = PartnerSyncService.isRunning()
                ).toWireOnlineStatus()
                val fgSyncTs = SyncHealthTracker.getLastForegroundAppCollectedMs().takeIf { it > 0L }
                    ?: System.currentTimeMillis()
                var pushed = false
                for (conn in sharingConns) {
                    val res = repository.sendPresenceRelay(
                        connection = conn,
                        presence = presence,
                        deviceName = deviceName,
                        deviceModel = deviceModel,
                        androidVersion = androidVersion,
                        totalScreenTimeMinutes = 0,
                        usedAppsCount = 0,
                        permissionsMap = permsMap,
                        rewards = rewards,
                        displayName = myDisplayName,
                        onlineStatus = wireStatus,
                        serviceHealthy = PartnerSyncService.isRunning(),
                        deviceId = deviceId,
                        networkReachability = reachability.name,
                        lastForegroundAppSyncMillis = fgSyncTs,
                        lastDeviceTelemetrySyncMillis = SyncHealthTracker.getLastTelemetrySyncedMs()
                    )
                    if (res.isSuccess) pushed = true
                }
                if (pushed) {
                    SyncHealthTracker.markHeartbeatSent(appCtx)
                }
                pushed
            } else {
                true
            }

            var handledPackets = 0
            for (conn in connections) {
                if (conn.initiatorUid == uid || AppForegroundTracker.isAdminUnlocked) {
                    repository.sendTelemetryRequestRelay(conn, "presence")
                }
                val packets = repository.fetchRelayPacketsOnce(conn.id, uid)
                for (pkt in packets) {
                    if (pkt.targetUid != uid) continue
                    when (pkt.packetType) {
                        "PRESENCE" -> {
                            val displayName = conn.partnerDisplayNameFor(uid).ifBlank { "Partner" }
                            val hasCustomNick = (conn.initiatorUid == uid && conn.partnerNickname.isNotBlank() && conn.partnerNickname != conn.ownerName) ||
                                (conn.ownerUid == uid && conn.ownerPartnerNickname.isNotBlank())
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
                                    context = appCtx,
                                    ownerUid = uid,
                                    rawJson = pkt.payloadJson,
                                    fromCache = pkt.fromCache
                                )
                                handledPackets++
                            }
                        }
                        "RESP_TELEMETRY" -> {
                            if (pkt.totalChunks <= 1) {
                                val bundle = RelayJsonCodec.decodeTelemetry(pkt.category, pkt.payloadJson)
                                LivePartnerStateHub.updateTelemetryCategory(pkt.senderId, pkt.category, bundle)
                                repository.deleteRelayPacket(pkt.connectionId, pkt.id)
                                handledPackets++
                            }
                        }
                    }
                }

                val events = repository.fetchEventsOnce(conn.id, uid)
                if (events.isNotEmpty()) {
                    chatStore.upsertEvents(conn.id, events)
                    for (evt in events) {
                        if (evt.targetUid != uid || evt.acknowledged) continue
                        if (evt.eventType == "RING_START") {
                            if (LiveRingStateHub.tryClaimRingStart(appCtx, evt)) {
                                val senderName = conn.partnerDisplayNameFor(uid).ifBlank { evt.senderName }
                                notificationHelper.startRingtoneAndVibrate(respectDeviceMode = evt.respectDeviceMode)
                                notificationHelper.showRingNotification(
                                    connectionId = evt.connectionId,
                                    eventId = evt.id,
                                    senderUid = evt.senderId,
                                    senderName = senderName,
                                    respectDeviceMode = evt.respectDeviceMode
                                )
                                if (!AppForegroundTracker.isForeground && Settings.canDrawOverlays(appCtx)) {
                                    PartnerOverlayManager.showRingOverlay(
                                        context = appCtx,
                                        senderName = senderName,
                                        onStopClicked = {
                                            notificationHelper.stopRingtoneAndVibrate()
                                            notificationHelper.cancelRingNotification()
                                            PartnerOverlayManager.dismissRingOverlay(appCtx)
                                        }
                                    )
                                }
                            }
                        } else if (evt.eventType == "CALL_DETECTED" && HandledEventsTracker.markIfNew(appCtx, evt.id)) {
                            val evtMs = evt.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                            val entry = CallDetectionCodec.decode(evt.payloadText, evtMs)
                            val canReceive = (conn.initiatorUid == uid) || AppForegroundTracker.isAdminUnlocked
                            if (entry != null && canReceive) {
                                val enabled = CallDetectionSyncHub.isEnabled(appCtx, uid)
                                val isFresh = (System.currentTimeMillis() - evtMs) <= 60_000L
                                val shouldVibrate = enabled && isFresh
                                CallDetectionSyncHub.recordDetectedCall(
                                    context = appCtx,
                                    uid = uid,
                                    entry = entry,
                                    activateVibration = shouldVibrate
                                )
                                if (shouldVibrate) {
                                    val senderName = conn.partnerDisplayNameFor(uid).ifBlank { evt.senderName }
                                    notificationHelper.startCallDetectionVibration()
                                    notificationHelper.showIncomingCallDetectionNotification(
                                        partnerName = senderName,
                                        callerName = entry.callerName,
                                        phoneNumber = entry.phoneNumber,
                                        platform = entry.platform,
                                        direction = entry.direction
                                    )
                                }
                            }
                            repository.acknowledgeEvent(evt.connectionId, evt.id)
                        } else if (evt.eventType == "NUDGE" && HandledEventsTracker.markIfNew(appCtx, evt.id)) {
                            val senderName = conn.partnerDisplayNameFor(uid).ifBlank { evt.senderName }
                            notificationHelper.pulseNudgeVibration()
                            notificationHelper.showNudgeNotificationFallback(evt.id, senderName, evt.payloadText)
                            repository.acknowledgeEvent(evt.connectionId, evt.id)
                        }
                    }
                }
                chatStore.pruneExpiredMessages(connectionId = conn.id)
                repository.cleanupExpiredMessages(conn.id)
            }

            SyncDiagnosticLog.record(
                component = SyncComponent.SERVICE,
                eventType = SyncEventType.SERVICE_FALLBACK_SYNC,
                success = anyPushSuccess,
                stage = reason,
                detail = "conns=${connections.size} pkts=$handledPackets",
                context = appCtx
            )
            return anyPushSuccess
        }
    }

    private val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    override fun onStartJob(params: JobParameters?): Boolean {
        val jobId = params?.jobId ?: 0
        activeJob?.cancel()
        activeJob = jobScope.launch {
            try {
                val appCtx = applicationContext
                val currentUser = try {
                    Firebase.auth.currentUser
                } catch (_: Throwable) {
                    null
                }
                val uid = currentUser?.uid
                if (UserManagerCompat.isUserUnlocked(appCtx) &&
                    !uid.isNullOrBlank() &&
                    !PartnerSyncService.isExplicitlyStopped(appCtx)
                ) {
                    schedule(appCtx)
                    scheduleNetworkRecovery(appCtx)
                    val netAssessment = DeviceTelemetryCollector(appCtx).assessNetwork()
                    SyncDiagnosticLog.record(
                        component = SyncComponent.SERVICE,
                        eventType = SyncEventType.SYNC_WATCHDOG_TRIGGERED,
                        success = true,
                        stage = "job_$jobId",
                        detail = "fgsRunning=${PartnerSyncService.isRunning()} reach=${netAssessment.resolveReachabilityState()}",
                        context = appCtx
                    )
                    if (jobId == JOB_ID_NETWORK_RECOVERY && netAssessment.canAttemptBackendSync) {
                        SyncReconnectBus.triggerReconnect("watchdog_network_job")
                    }
                    PartnerSyncService.performSelfHealingCheck(appCtx, reason = "watchdog_job_$jobId")
                    delay(450L)
                    if (!PartnerSyncService.isRunning() && netAssessment.canAttemptBackendSync) {
                        val fallbackOk = withTimeoutOrNull(25_000L) {
                            performDirectFallbackSync(
                                context = appCtx,
                                uid = uid,
                                netAssessment = netAssessment,
                                reason = "watchdog_direct_fallback_$jobId"
                            )
                        } ?: false
                        if (!fallbackOk) {
                            scheduleBackoffRecovery(appCtx, "watchdog_fallback_failed_$jobId")
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                ConnectionLog.w("WATCHDOG_JOB_FAILED jobId=$jobId", t)
            } finally {
                try {
                    jobFinished(params, false)
                } catch (_: Exception) {
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        activeJob?.cancel()
        return false
    }

    override fun onDestroy() {
        jobScope.cancel()
        super.onDestroy()
    }
}
