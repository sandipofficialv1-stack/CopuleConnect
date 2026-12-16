package com.example.device

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R
import com.example.admin.SecureAdminSessionStore
import com.example.data.UserNotificationRecord
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest

object CoupleConnectFcmManager {
    const val CHANNEL_ADMIN_ALERTS = "coupleconnect_admin_alerts"
    const val CHANNEL_USER_UPDATES = "coupleconnect_user_updates"
    const val EXTRA_ADMIN_SECTION = "admin_section"
    const val EXTRA_ADMIN_TARGET_ID = "admin_target_id"
    const val EXTRA_USER_DESTINATION = "user_destination"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val adminChannel = NotificationChannel(
                CHANNEL_ADMIN_ALERTS,
                "Super Admin Activity Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Real-time notifications for payments, coins, support tickets, users, and system health"
                enableVibration(true)
                enableLights(true)
            }
            val userChannel = NotificationChannel(
                CHANNEL_USER_UPDATES,
                "CoupleConnect Account & Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Account updates, payment confirmations, announcements, and support ticket replies"
                enableVibration(true)
                enableLights(true)
            }
            nm.createNotificationChannel(adminChannel)
            nm.createNotificationChannel(userChannel)
        }
    }

    @SuppressLint("HardwareIds")
    fun stableDeviceId(context: Context): String {
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val raw = "cc_dev_${androidId}_${Build.MANUFACTURER}_${Build.MODEL}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return "dev_" + digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    suspend fun syncCurrentTokenForUserAndAdmin(context: Context) {
        val appCtx = context.applicationContext
        val token = runCatching { FirebaseMessaging.getInstance().token.await() }.getOrNull()
        if (token.isNullOrBlank()) return
        persistToken(appCtx, token)
    }

    suspend fun persistToken(context: Context, token: String) {
        val appCtx = context.applicationContext
        val uid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull() ?: return
        val dbId = runCatching { appCtx.getString(R.string.firestore_database_id) }.getOrNull().orEmpty()
        if (dbId.isBlank()) return
        val db = FirebaseFirestore.getInstance(dbId)

        // Persist on user wallet for user-targeted FCM notifications
        runCatching {
            db.collection("wallets").document(uid).set(
                mapOf(
                    "userId" to uid,
                    "fcmToken" to token,
                    "fcmUpdatedAtMillis" to System.currentTimeMillis(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
        }

        // Persist on adminDevices ONLY if active Super Admin session belongs to current uid
        val session = runCatching { SecureAdminSessionStore(appCtx).loadSession() }.getOrNull()
        if (session != null &&
            session.adminUid == uid &&
            session.expiresAtMillis > System.currentTimeMillis()
        ) {
            registerSuperAdminDevice(appCtx, db, uid, session.sessionId, token)
        }
    }

    suspend fun registerSuperAdminDevice(
        context: Context,
        db: FirebaseFirestore,
        adminUid: String,
        sessionId: String,
        explicitToken: String? = null
    ) {
        val token = explicitToken
            ?: withTimeoutOrNull(4_000L) {
                runCatching { FirebaseMessaging.getInstance().token.await() }.getOrNull()
            }
            ?: return
        val devId = stableDeviceId(context)
        withTimeoutOrNull(4_000L) {
            runCatching {
                db.collection("adminDevices").document(devId).set(
                    mapOf(
                        "deviceId" to devId,
                        "adminUid" to adminUid,
                        "sessionId" to sessionId,
                        "fcmToken" to token,
                        "active" to true,
                        "deviceModel" to "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                        "appVersion" to BuildConfig.VERSION_NAME,
                        "platform" to "android",
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                ).await()
            }
        }
    }

    suspend fun deactivateSuperAdminDevice(
        context: Context,
        db: FirebaseFirestore
    ) {
        val devId = stableDeviceId(context)
        withTimeoutOrNull(3_000L) {
            runCatching {
                db.collection("adminDevices").document(devId).set(
                    mapOf(
                        "active" to false,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                ).await()
            }
        }
    }

    fun showSystemNotification(
        context: Context,
        notificationId: Int,
        channelId: String,
        title: String,
        body: String,
        publicTitle: String,
        publicBody: String,
        lockScreenSafe: Boolean,
        adminSection: String? = null,
        adminTargetId: String? = null,
        userDestination: String? = null,
        highPriority: Boolean = true
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureChannels(context)

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!adminSection.isNullOrBlank()) {
                putExtra(EXTRA_ADMIN_SECTION, adminSection)
            }
            if (!adminTargetId.isNullOrBlank()) {
                putExtra(EXTRA_ADMIN_TARGET_ID, adminTargetId)
            }
            if (!userDestination.isNullOrBlank()) {
                putExtra(EXTRA_USER_DESTINATION, userDestination)
            }
        }
        val pi = PendingIntent.getActivity(
            context,
            notificationId,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val publicVersion = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_copule)
            .setContentTitle(publicTitle)
            .setContentText(publicBody)
            .setAutoCancel(true)
            .build()

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_copule)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setPriority(if (highPriority) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(
                if (lockScreenSafe) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC
            )
            .setPublicVersion(publicVersion)

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        }
    }

    private fun destinationForNotificationType(type: String): String {
        return when (type.uppercase()) {
            "PAYMENT", "WALLET", "SUBSCRIPTION", "ACCOUNT" -> "ACCOUNT_SETTINGS"
            "SUPPORT" -> "DEVELOPER_SUPPORT"
            "BUG_FIXER", "BUG_FINDER" -> "BUG_FINDER"
            "APP_UPDATE" -> "APP_UPDATE"
            else -> "NOTIFICATIONS"
        }
    }

    @Synchronized
    fun maybeShowUserAlertNotifications(
        context: Context,
        uid: String,
        notifications: List<UserNotificationRecord>
    ) {
        if (uid.isBlank() || notifications.isEmpty()) return
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences("copule_user_alert_seen_$uid", Context.MODE_PRIVATE)
        val seeded = prefs.getBoolean("seeded", false)
        val seen = prefs.getStringSet("seen_ids", emptySet()).orEmpty().toMutableSet()
        val nowMs = System.currentTimeMillis()
        val recentCutoffMs = nowMs - 15 * 60_000L

        var changed = false
        notifications.sortedBy { it.createdAt?.toDate()?.time ?: nowMs }.forEach { notif ->
            if (notif.id.isBlank()) return@forEach
            if (notif.id in seen) return@forEach
            val createdMs = notif.createdAt?.toDate()?.time ?: nowMs
            seen.add(notif.id)
            changed = true
            val shouldNotify = if (!seeded) {
                !notif.read && createdMs >= recentCutoffMs
            } else {
                !notif.read
            }
            if (shouldNotify) {
                showSystemNotification(
                    context = appCtx,
                    notificationId = ("user_${notif.id}").hashCode(),
                    channelId = CHANNEL_USER_UPDATES,
                    title = notif.title.ifBlank { "CopuleConnect Alert" },
                    body = notif.body.ifBlank { "Tap to view your latest CopuleConnect update." },
                    publicTitle = notif.title.ifBlank { "CopuleConnect Update" },
                    publicBody = notif.body.ifBlank { "Open CopuleConnect to view your latest update." },
                    lockScreenSafe = false,
                    userDestination = destinationForNotificationType(notif.type),
                    highPriority = true
                )
            }
        }
        if (!seeded || changed) {
            val trimmedSeen = if (seen.size > 400) seen.toList().takeLast(250).toSet() else seen
            prefs.edit()
                .putBoolean("seeded", true)
                .putStringSet("seen_ids", trimmedSeen)
                .apply()
        }
    }
}

class CoupleConnectMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val appCtx = applicationContext
        // Best-effort non-blocking token sync using Play Tasks directly without blocking Binder thread
        val uid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull() ?: return
        val dbId = runCatching { appCtx.getString(R.string.firestore_database_id) }.getOrNull().orEmpty()
        if (dbId.isBlank()) return
        val db = FirebaseFirestore.getInstance(dbId)

        db.collection("wallets").document(uid).set(
            mapOf(
                "userId" to uid,
                "fcmToken" to token,
                "fcmUpdatedAtMillis" to System.currentTimeMillis(),
                "updatedAt" to FieldValue.serverTimestamp()
            ),
            SetOptions.merge()
        )

        val session = runCatching { SecureAdminSessionStore(appCtx).loadSession() }.getOrNull()
        if (session != null &&
            session.adminUid == uid &&
            session.expiresAtMillis > System.currentTimeMillis()
        ) {
            val devId = CoupleConnectFcmManager.stableDeviceId(appCtx)
            db.collection("adminDevices").document(devId).set(
                mapOf(
                    "deviceId" to devId,
                    "adminUid" to uid,
                    "sessionId" to session.sessionId,
                    "fcmToken" to token,
                    "active" to true,
                    "deviceModel" to "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                    "appVersion" to BuildConfig.VERSION_NAME,
                    "platform" to "android",
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            )
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val channelType = data["channel"] ?: ""
        val targetType = data["targetType"] ?: ""

        if (channelType == "SUPER_ADMIN" || targetType == "SUPER_ADMIN") {
            val targetAdminUid = data["adminUid"].orEmpty()
            val session = runCatching { SecureAdminSessionStore(applicationContext).loadSession() }.getOrNull()
            val currentUid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
            if (session == null ||
                session.expiresAtMillis <= System.currentTimeMillis() ||
                (currentUid != null && currentUid != session.adminUid) ||
                (targetAdminUid.isNotBlank() && targetAdminUid != session.adminUid)
            ) {
                // Fail-closed: never surface Super Admin notifications unless verified Super Admin session matches device
                return
            }

            val title = data["title"] ?: message.notification?.title ?: "Super Admin Alert"
            val body = data["body"] ?: message.notification?.body ?: "New Super Admin activity recorded."
            val lockSafe = data["lockScreenSafe"] != "false"
            val adminSection = data["adminSection"]
            val adminTargetId = data["targetId"]
            val notifId = (data["eventId"] ?: "${System.currentTimeMillis()}").hashCode()

            CoupleConnectFcmManager.showSystemNotification(
                context = applicationContext,
                notificationId = notifId,
                channelId = CoupleConnectFcmManager.CHANNEL_ADMIN_ALERTS,
                title = title,
                body = body,
                publicTitle = "CoupleConnect Admin Notice",
                publicBody = "New administrative activity requires your review.",
                lockScreenSafe = lockSafe,
                adminSection = adminSection,
                adminTargetId = adminTargetId,
                highPriority = data["priority"] != "NORMAL"
            )
            return
        }

        val title = data["title"] ?: message.notification?.title ?: "CopuleConnect"
        val body = data["body"] ?: message.notification?.body ?: return
        val dest = data["userDestination"] ?: data["destination"] ?: "NOTIFICATIONS"
        val notifId = (data["eventId"] ?: "${System.currentTimeMillis()}").hashCode()

        CoupleConnectFcmManager.showSystemNotification(
            context = applicationContext,
            notificationId = notifId,
            channelId = CoupleConnectFcmManager.CHANNEL_USER_UPDATES,
            title = title,
            body = body,
            publicTitle = "CopuleConnect Update",
            publicBody = "Open CopuleConnect to view your latest update.",
            lockScreenSafe = true,
            userDestination = dest,
            highPriority = true
        )
    }
}
