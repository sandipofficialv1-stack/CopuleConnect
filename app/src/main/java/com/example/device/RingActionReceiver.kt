package com.example.device

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.example.R
import com.example.data.CopuleConnectRepository
import com.example.data.PartnerConnection
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class RingActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_STOP_RING = "com.sandip.copuleconnect.ACTION_STOP_RING_FROM_NOTIF"
        const val EXTRA_CONNECTION_ID = "extra_connection_id"
        const val EXTRA_EVENT_ID = "extra_event_id"
        const val EXTRA_SENDER_UID = "extra_sender_uid"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == PartnerNotificationHelper.ACTION_RESTORE_LIVE_NOTIFICATION) {
            try {
                PartnerSyncService.restoreLiveNotification(context.applicationContext)
            } catch (_: Throwable) {
            }
            return
        }
        if (intent.action != ACTION_STOP_RING) return
        val appCtx = context.applicationContext
        ActiveAudioController.stopRingtoneAndVibrate(appCtx)
        PartnerOverlayManager.dismissRingOverlay(appCtx)

        val notifId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, PartnerNotificationHelper.RING_NOTIFICATION_ID)
        try {
            NotificationManagerCompat.from(appCtx).cancel(notifId)
        } catch (_: Exception) {
        }

        val connectionId = intent.getStringExtra(EXTRA_CONNECTION_ID)?.takeIf { it.isNotBlank() } ?: return
        val eventId = intent.getStringExtra(EXTRA_EVENT_ID)?.takeIf { it.isNotBlank() } ?: return
        LiveRingStateHub.clearIncomingRing(eventId)
        val senderUid = intent.getStringExtra(EXTRA_SENDER_UID)?.takeIf { it.isNotBlank() } ?: return
        HandledEventsTracker.markHandled(appCtx, eventId)
        val currentUser = try {
            Firebase.auth.currentUser
        } catch (_: Throwable) {
            null
        } ?: return
        try {
            com.example.data.LocalChatStore.get(appCtx, currentUser.uid).markAllPendingRingsAcknowledged(connectionId)
        } catch (_: Throwable) {
        }
        val pendingResult = goAsync()
        val handler = CoroutineExceptionHandler { _, t ->
            if (t !is CancellationException) {
                try { pendingResult.finish() } catch (_: Exception) {}
            }
        }

        CoroutineScope(Dispatchers.IO + handler).launch {
            try {
                val dbId = appCtx.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(dbId)
                val repo = CopuleConnectRepository(db)
                repo.acknowledgeEvent(connectionId, eventId)

                val myName = try {
                    db.collection("users").document(currentUser.uid).get().await()
                        .getString("displayName")
                        ?.takeIf { it.isNotBlank() }
                } catch (_: Exception) {
                    null
                } ?: (currentUser.displayName?.takeIf { it.isNotBlank() } ?: "Partner")

                val connSnap = db.collection("connections").document(connectionId).get().await()
                val conn = connSnap.toObject(PartnerConnection::class.java)
                val activeConn = conn ?: PartnerConnection(
                    id = connectionId,
                    memberUids = listOf(currentUser.uid, senderUid)
                )
                repo.sendEvent(
                    connection = activeConn,
                    senderName = myName,
                    targetUid = senderUid,
                    eventType = "RING_STOP",
                    payloadText = "Stopped by partner ($myName)"
                )
            } catch (_: Exception) {
            } finally {
                pendingResult.finish()
            }
        }
    }
}
