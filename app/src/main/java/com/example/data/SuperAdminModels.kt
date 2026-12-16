package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

@Keep
@IgnoreExtraProperties
data class WalletState(
    @DocumentId val id: String = "",
    val userId: String = "",
    val balance: Int = 0,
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
    val accountStatus: String = "ACTIVE",
    val migratedFromLocal: Boolean = false,
    val appVersion: String = "",
    val versionCode: Long = 0L,
    val fcmToken: String? = null,
    val avatarBase64: String = "",
    val avatarUpdatedAtMillis: Long = 0L,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WalletTransactionRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val delta: Int = 0,
    val balanceBefore: Int = 0,
    val balanceAfter: Int = 0,
    val source: String = "",
    val reason: String = "",
    val idempotencyKey: String = "",
    val adminId: String? = null,
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DynamicRewardRule(
    @DocumentId val id: String = "",
    val rewardKey: String = "",
    val title: String = "",
    val description: String = "",
    val coins: Int = 10,
    val expiryDays: Int = 2,
    val active: Boolean = true,
    val repeatableDaily: Boolean = true,
    val targetRequirement: Int = 1,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RewardClaimRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val rewardKey: String = "",
    val dayKey: String = "",
    val coinsGranted: Int = 0,
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DynamicSubscriptionPackage(
    @DocumentId val id: String = "",
    val name: String = "",
    val durationLabel: String = "",
    val durationDays: Int = 2,
    val lovePoints: Int = 60,
    val priceBdt: Double = 49.0,
    val priceText: String = "৳49",
    val fileManagerIncluded: Boolean = false,
    val adminLoginsLabel: String = "No Admin Login",
    val goldAccent: Boolean = false,
    val active: Boolean = true,
    val sortOrder: Int = 0,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PaymentRequestRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val userEmail: String = "",
    val uidNumber: Long? = null,
    val packageId: String = "",
    val tierName: String = "",
    val amountBdt: Double = 0.0,
    val lovePoints: Int = 0,
    val durationDays: Int = 7,
    val paymentMethod: String = "bKash", // Only bKash or Nagad accepted
    val transactionRef: String = "",
    val senderPhone: String = "",
    val status: String = "PENDING", // PENDING, APPROVED, REJECTED
    val reviewedBy: String? = null,
    val adminNote: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserSubscriptionRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val packageId: String = "",
    val tierName: String = "",
    val status: String = "ACTIVE", // ACTIVE, EXPIRED, CANCELLED, REVOKED
    val paymentRequestId: String? = null,
    val grantedByAdmin: String? = null,
    val startsAtMillis: Long = 0L,
    val expiresAtMillis: Long = 0L,
    val lovePointsGranted: Int = 0,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class NotificationCampaign(
    @DocumentId val id: String = "",
    val title: String = "",
    val body: String = "",
    val targetMode: String = "ALL_USERS", // ALL_USERS, SINGLE_USER
    val targetUid: String? = null,
    val type: String = "BROADCAST",
    val createdBy: String = "",
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserNotificationRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val campaignId: String? = null,
    val title: String = "",
    val body: String = "",
    val type: String = "BROADCAST",
    val read: Boolean = false,
    val readAtMillis: Long = 0L,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AppBannerRecord(
    @DocumentId val id: String = "",
    val placement: String = "HOME_ANNOUNCEMENT", // HOME_ANNOUNCEMENT, SUBSCRIPTION_BANNER
    val title: String = "",
    val message: String = "",
    val badgeText: String = "",
    val ctaText: String = "",
    val ctaUrl: String = "",
    val imageUrl: String = "",
    val priority: Int = 1,
    val startsAtMillis: Long = 0L,
    val expiresAtMillis: Long = 0L,
    val dismissible: Boolean = true,
    val active: Boolean = true,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun isCurrentlyVisible(nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (!active) return false
        if (startsAtMillis > 0L && nowMillis < startsAtMillis) return false
        if (expiresAtMillis > 0L && nowMillis > expiresAtMillis) return false
        return true
    }
}

@Keep
@IgnoreExtraProperties
data class ApplicationSettingsConfig(
    @DocumentId val id: String = "global",
    val maintenanceMode: Boolean = false,
    val maintenanceMessage: String = "CoupleConnect is currently undergoing scheduled maintenance. Please check back shortly.",
    val maintenanceStartsAtMillis: Long = 0L,
    val maintenanceEndsAtMillis: Long = 0L,
    val maintenanceDurationText: String = "",
    val minSupportedVersion: String = "1.0.0",
    val recommendedVersion: String = "3.5.3",
    val latestVersion: String = "3.5.3",
    val latestApkUrl: String = "",
    val mandatoryUpdate: Boolean = false,
    val githubVersionSyncEnabled: Boolean = true,
    val releaseNotes: String = "",
    val announcementEnabled: Boolean = false,
    val announcementTitle: String = "",
    val announcementMessage: String = "",
    val bugFinderRewardText: String = "Find & report valid app bugs to earn bonus Love Points directly from Super Admin!",
    val bugFinderRewardCoins: Int = 25,
    val walletRewardsEnabled: Boolean = true,
    val fileTransferEnabled: Boolean = true,
    val ringPartnerEnabled: Boolean = true,
    val bkashNumber: String = "01581832906",
    val nagadNumber: String = "01581832906",
    val paymentInstructions: String = "ONLY SEND MONEY ACCEPTED. Do not cash-in or recharge.",
    val updatedBy: String = "",
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UpcomingFeatureConfig(
    @DocumentId val id: String = "",
    val title: String = "",
    val description: String = "",
    val targetVersion: String = "1.6.0",
    val visibility: String = "VISIBLE", // VISIBLE, BETA_ONLY, HIDDEN
    val enabled: Boolean = true,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SupportTicketRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val userEmail: String = "",
    val uidNumber: Long? = null,
    val category: String = "GENERAL",
    val subject: String = "",
    val message: String = "",
    val status: String = "OPEN", // OPEN, IN_PROGRESS, RESOLVED, CLOSED
    val adminReply: String = "",
    val lastSenderRole: String = "USER",
    val closedAtMillis: Long = 0L,
    val expiresAtMillis: Long = 0L,
    val reopenedAtMillis: Long = 0L,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun isExpiredClosed(nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (status == "CLOSED") return true
        return status == "RESOLVED" && expiresAtMillis > 0L && nowMillis >= expiresAtMillis
    }
}

@Keep
@IgnoreExtraProperties
data class SupportTicketMessageRecord(
    @DocumentId val id: String = "",
    val senderUid: String = "",
    val senderRole: String = "USER", // USER, SUPER_ADMIN
    val senderName: String = "",
    val text: String = "",
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BugReportRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val userEmail: String = "",
    val uidNumber: Long? = null,
    val appVersion: String = "",
    val title: String = "",
    val description: String = "",
    val status: String = "OPEN", // OPEN, IN_REVIEW, FIXED, REJECTED
    val adminNote: String = "",
    val rewardCoinsGranted: Int = 0,
    val reviewedBy: String? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AdminNotificationEvent(
    @DocumentId val id: String = "",
    val category: String = "SYSTEM", // PAYMENTS, WALLET, SUBSCRIPTIONS, SUPPORT, USERS, SYSTEM
    val title: String = "",
    val body: String = "",
    val adminSection: String = "ADMIN_NOTIFICATIONS",
    val targetId: String = "",
    val priority: String = "HIGH",
    val read: Boolean = false,
    val createdAtMillis: Long = 0L,
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AdminNotificationPrefs(
    @DocumentId val id: String = "",
    val lockScreenSafe: Boolean = true,
    val payments: Boolean = true,
    val wallet: Boolean = true,
    val subscriptions: Boolean = true,
    val support: Boolean = true,
    val users: Boolean = true,
    val system: Boolean = true
)

@Keep
@IgnoreExtraProperties
data class AdminDeviceRecord(
    @DocumentId val id: String = "",
    val deviceId: String = "",
    val adminUid: String = "",
    val sessionId: String = "",
    val fcmToken: String = "",
    val active: Boolean = true,
    val deviceModel: String = "",
    val deviceLabel: String = "",
    val appVersion: String = "",
    val platform: String = "android",
    val deactivatedReason: String = "",
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AdminRoleRecord(
    @DocumentId val id: String = "",
    val role: String = "SUPER_ADMIN",
    val active: Boolean = true,
    val grantedBy: String? = null,
    val revokedBy: String? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BackupRecord(
    @DocumentId val id: String = "",
    val triggeredBy: String = "",
    val status: String = "COMPLETED",
    val notes: String = "",
    val counts: Map<String, Long> = emptyMap(),
    val createdAtMillis: Long = 0L,
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserModerationLogRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val adminUid: String = "",
    val action: String = "", // SUSPENDED, BANNED, ACTIVE, AUTO_REACTIVATED
    val reason: String = "",
    val durationHours: Double = 0.0,
    val banExpiresAtMillis: Long = 0L,
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserActivityLogRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = "",
    val action: String = "",
    val details: String = "",
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AdminAuditLogRecord(
    @DocumentId val id: String = "",
    val adminUid: String = "",
    val adminUsername: String = "",
    val action: String = "",
    val targetType: String = "",
    val targetId: String = "",
    val summary: String = "",
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AdminSessionRecord(
    @DocumentId val id: String = "",
    val adminUid: String = "",
    val keyAuthUsername: String = "",
    val status: String = "ACTIVE", // ACTIVE, REVOKED, EXPIRED
    val deviceHash: String = "",
    val expiresAt: Timestamp? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ErrorLogRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val tag: String = "",
    val message: String = "",
    val appVersion: String = "",
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DailyAnalyticsRecord(
    @DocumentId val id: String = "",
    val dayKey: String = "",
    val totalUsers: Long = 0L,
    val activeConnections: Long = 0L,
    val totalCoinsInCirculation: Long = 0L,
    val pendingPayments: Long = 0L,
    val approvedRevenueBdt: Double = 0.0,
    val updatedAt: Timestamp? = null
)

@Keep
data class AdminManagedUserRow(
    val user: UserProfile,
    val wallet: WalletState?,
    val activeSubscription: UserSubscriptionRecord? = null,
    val activeConnectionCount: Int = 0
)
