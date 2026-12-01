package com.example.device

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.update.AppUpdateManager
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

class BootAndRestartReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_RESTART_SYNC_SERVICE = "com.sandip.copuleconnect.ACTION_RESTART_SYNC_SERVICE"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_USER_UNLOCKED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == ACTION_RESTART_SYNC_SERVICE
        ) {
            if (Firebase.auth.currentUser != null && !PartnerSyncService.isExplicitlyStopped()) {
                SyncWatchdogJobService.schedule(context)
                PartnerSyncService.start(context)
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
            PartnerNotificationHelper(context).showNotification(
                title = "CopuleConnect Updated",
                body = "New version installed. Tap to open CopuleConnect."
            )
        }
    }
}
