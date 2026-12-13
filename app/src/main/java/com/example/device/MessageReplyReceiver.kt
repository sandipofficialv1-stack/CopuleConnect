package com.example.device

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.example.R
import com.example.data.CopuleConnectRepository
import com.example.data.LocalChatStore
import com.example.data.LocalRewardsStore
import com.example.data.PartnerConnection
import com.example.data.PartnerMessage
import com.example.data.WalletAndRewardsRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class MessageReplyReceiver : BroadcastReceiver() {
    companion object {
        private const val QUICK_REPLY_COST_LP = 7
        const val ACTION_DIRECT_REPLY = "com.sandip.copuleconnect.ACTION_DIRECT_REPLY_MESSAGE"
        const val KEY_TEXT_REPLY = "key_copule_message_reply"
        const val EXTRA_CONNECTION_ID = "extra_connection_id"
        const val EXTRA_PARTNER_UID = "extra_partner_uid"
        const val EXTRA_PARTNER_NAME = "extra_partner_name"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_DIRECT_REPLY) return
        val replyText = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(KEY_TEXT_REPLY)
            ?.toString()
            ?.trim()
            .orEmpty()
        if (replyText.isBlank()) return

        val connectionId = intent.getStringExtra(EXTRA_CONNECTION_ID)?.takeIf { it.isNotBlank() } ?: return
        val partnerUid = intent.getStringExtra(EXTRA_PARTNER_UID)?.takeIf { it.isNotBlank() } ?: return
        val partnerName = intent.getStringExtra(EXTRA_PARTNER_NAME)?.ifBlank { "Partner" } ?: "Partner"
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, PartnerNotificationHelper.MESSAGE_NOTIFICATION_ID)

        val currentUser = try {
            Firebase.auth.currentUser
        } catch (_: Throwable) {
            null
        } ?: return
        val pendingResult = goAsync()
        val appCtx = context.applicationContext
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
                val walletRepo = WalletAndRewardsRepository(db) { currentUser.uid }
                val rewardsStore = LocalRewardsStore.get(appCtx, currentUser.uid)
                val chatStore = LocalChatStore.get(appCtx, currentUser.uid)
                chatStore.pruneExpiredMessages(connectionId)

                val rewards = rewardsStore.state.value
                if (!rewards.hasActiveLovePoints() || rewards.lovePoints < QUICK_REPLY_COST_LP) {
                    PartnerNotificationHelper(appCtx).showNotification(
                        title = "Message Not Sent ($partnerName)",
                        body = "Need $QUICK_REPLY_COST_LP Love Points to send messages (Balance: ${rewards.lovePoints} LP).",
                        channelId = PartnerNotificationHelper.CHANNEL_MESSAGES,
                        id = notificationId
                    )
                    return@launch
                }

                val myName = try {
                    db.collection("users").document(currentUser.uid).get().await()
                        .getString("displayName")
                        ?.takeIf { it.isNotBlank() }
                } catch (_: Exception) {
                    null
                } ?: (currentUser.displayName?.takeIf { it.isNotBlank() } ?: "Partner")

                val connSnap = db.collection("connections").document(connectionId).get().await()
                val conn = connSnap.toObject(PartnerConnection::class.java)
                val memberUids = conn?.memberUids?.takeIf { it.size == 2 }
                    ?: listOf(currentUser.uid, partnerUid)
                val activeConn = conn ?: PartnerConnection(
                    id = connectionId,
                    memberUids = memberUids
                )

                val unreadSnap = db.collection("connections").document(connectionId)
                    .collection("messages")
                    .whereArrayContains("memberUids", currentUser.uid)
                    .get()
                    .await()
                val fetchedMsgs = unreadSnap.toObjects(
                    PartnerMessage::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                if (fetchedMsgs.isNotEmpty()) {
                    chatStore.upsertMessages(connectionId, fetchedMsgs)
                }
                val now = System.currentTimeMillis()
                fetchedMsgs.forEach { msg ->
                    if (msg.senderId != currentUser.uid && msg.readAtMillis == 0L) {
                        chatStore.markMessageReadLocally(connectionId, msg.id, now)
                        repo.markMessagesRead(connectionId, listOf(msg.id), now)
                    }
                }

                val localDebit = rewardsStore.debitPoints(QUICK_REPLY_COST_LP)
                if (localDebit.isFailure) {
                    PartnerNotificationHelper(appCtx).showNotification(
                        title = "Message Not Sent ($partnerName)",
                        body = "Insufficient Love Points ($QUICK_REPLY_COST_LP LP required per message).",
                        channelId = PartnerNotificationHelper.CHANNEL_MESSAGES,
                        id = notificationId
                    )
                    return@launch
                }

                repo.sendMessage(activeConn, myName, replyText)
                    .onSuccess { sent ->
                        chatStore.upsertMessages(connectionId, listOf(sent))
                        walletRepo.debitLovePoints(
                            uid = currentUser.uid,
                            amount = QUICK_REPLY_COST_LP,
                            source = "MESSAGE_COST",
                            reason = "Quick reply to $partnerName",
                            idempotencyKey = "msg_${sent.id}"
                        ).onSuccess { updated ->
                            rewardsStore.syncFromRemoteWallet(updated)
                        }
                    }
                    .onFailure {
                        rewardsStore.refundPointsLocally(QUICK_REPLY_COST_LP)
                    }

                repo.cleanupExpiredMessages(connectionId)

                try {
                    NotificationManagerCompat.from(appCtx).cancel(notificationId)
                } catch (_: Exception) {
                }
            } catch (_: Exception) {
                try {
                    PartnerNotificationHelper(appCtx).showNotification(
                        title = "Message to $partnerName",
                        body = "Could not send quick reply. Open CopuleConnect to retry.",
                        channelId = PartnerNotificationHelper.CHANNEL_MESSAGES,
                        id = notificationId
                    )
                } catch (_: Exception) {
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
