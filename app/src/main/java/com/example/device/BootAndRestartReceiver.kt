package com.example.device

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.os.UserManagerCompat
import com.example.update.AppUpdateManager
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

class BootAndRestartReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_RESTART_SYNC_SERVICE = "com.sandip.copuleconnect.ACTION_RESTART_SYNC_SERVICE"
        const val ACTION_WAKE_PRESENCE_SYNC = "com.sandip.copuleconnect.ACTION_WAKE_PRESENCE_SYNC"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (!UserManagerCompat.isUserUnlocked(context)) {
            return
        }
        try {
            if (action == ACTION_WAKE_PRESENCE_SYNC) {
                val signedIn = try {
                    Firebase.auth.currentUser != null
                } catch (_: Throwable) {
                    false
                }
                if (signedIn && !PartnerSyncService.isExplicitlyStopped(context)) {
                    SyncWatchdogJobService.schedule(context)
                    SyncWatchdogJobService.scheduleNetworkRecovery(context)
                    PartnerSyncService.wakePresenceSync(context)
                }
                return
            }
            if (action == Intent.ACTION_BOOT_COMPLETED ||
                action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
                action == Intent.ACTION_USER_UNLOCKED ||
                action == Intent.ACTION_MY_PACKAGE_REPLACED ||
                action == "android.intent.action.QUICKBOOT_POWERON" ||
                action == "com.htc.intent.action.QUICKBOOT_POWERON" ||
                action == Intent.ACTION_REBOOT ||
                action == ACTION_RESTART_SYNC_SERVICE
            ) {
                val signedIn = try {
                    Firebase.auth.currentUser != null
                } catch (_: Throwable) {
                    false
                }
                if (signedIn && !PartnerSyncService.isExplicitlyStopped(context)) {
                    SyncWatchdogJobService.schedule(context)
                    SyncWatchdogJobService.scheduleNetworkRecovery(context)
                    PartnerSyncService.recoverOrStart(context, reason = action)
                }
            }

            if (action == Intent.ACTION_MY_PACKAGE_REPLACED && AppUpdateManager.consumePendingUpdateReopen(context)) {
                val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                }
                if (launchIntent != null) {
                    try {
                        context.startActivity(launchIntent)
                    } catch (_: Exception) {
                    }
                }
                try {
                    PartnerNotificationHelper(context).showNotification(
                        title = "CopuleConnect Updated",
                        body = "New version installed. Tap to open CopuleConnect."
                    )
                } catch (_: Exception) {
                }
            }
        } catch (_: Throwable) {
        }
    }
}
