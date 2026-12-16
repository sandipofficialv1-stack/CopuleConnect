package com.example.ui.screens

import android.content.Intent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Battery3Bar
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Payments
import com.example.R
import com.example.data.AppBannerRecord
import com.example.data.ApplicationSettingsConfig
import com.example.data.PartnerConnection
import com.example.data.PaymentRequestRecord
import com.example.data.PermissionKey
import com.example.data.UpcomingFeatureConfig
import com.example.data.UserProfile
import com.example.device.HeartbeatSnapshot
import com.example.device.PartnerNotificationHelper
import com.example.ui.components.CopuleCard
import com.example.ui.components.CopuleFilterChip
import com.example.ui.components.CopuleTextField
import com.example.ui.components.DualPhonesArtBanner
import com.example.ui.components.GlowingCopuleCard
import com.example.ui.components.GradientPinkButton
import com.example.ui.components.InfoKeyValueRow
import com.example.ui.components.OutlinedRoseButton
import com.example.ui.components.PillTone
import com.example.ui.components.PremiumAvatarCircle
import com.example.ui.components.PremiumHeroBannerCard
import com.example.ui.components.PremiumIconBadge
import com.example.ui.components.PremiumProgressBar
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberBg
import com.example.ui.theme.AmberBorder
import com.example.ui.theme.AmberGold
import com.example.ui.theme.BgInput
import com.example.ui.theme.BgSurface
import com.example.ui.theme.BgSurfaceElevated
import com.example.ui.theme.BorderBright
import com.example.ui.theme.BorderRose
import com.example.ui.theme.DividerWine
import com.example.ui.theme.GreenActive
import com.example.ui.theme.GreenPillBg
import com.example.ui.theme.GreenPillBorder
import com.example.ui.theme.MonoCodeFamily
import com.example.ui.theme.PinkMutedFill
import com.example.ui.theme.PinkPrimary
import com.example.ui.theme.RedAlert
import com.example.ui.theme.RoseLabel
import com.example.ui.theme.RoseMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class GuideStep(val title: String, val body: String, val useWaveArt: Boolean = false)

private val GUIDE_STEPS = listOf(
    GuideStep("Step 1 • Sign In Securely", "Open CopuleConnect on both phones and sign in with Google to generate each unique connection code."),
    GuideStep("Step 2 • Copy Connection Code", "On your partner's phone, copy their unique CC-... connection code from Home Dashboard."),
    GuideStep("Step 3 • Direct Connection", "Open Connect Partner, paste your partner's code and set a nickname. No approval queue is required."),
    GuideStep("Step 4 • Unlock Love Points", "Open Account & Free Rewards to claim your +60 Love Points starter bonus (2 Days Free) on both accounts."),
    GuideStep("Step 5 • Optional Permissions", "Use the Permissions Panel to grant Usage Access, Contacts, Files, Call List, or Notifications anytime."),
    GuideStep("Step 6 • Chat, Files & Controls", "Chat instantly from Home or open the top-right 3-line menu for Files, Contacts, Call List, Ring, Nudge, and Link Opener.", useWaveArt = true)
)

fun formatShortDateTime(millis: Long): String {
    if (millis <= 0L) return "No active validity"
    return SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(millis))
}

fun formatRelativeLastActive(millis: Long, nowMillis: Long = System.currentTimeMillis()): String {
    if (millis <= 0L) return "Recently"
    val rel = PartnerNotificationHelper.formatElapsedDuration(millis, nowMillis)
    return "$rel (${formatShortDateTime(millis)})"
}

@Composable
fun HomeDashboardScreen(
    myProfile: UserProfile?,
    profileSyncError: String? = null,
    localHeartbeat: HeartbeatSnapshot,
    connections: List<PartnerConnection>,
    activeConnection: PartnerConnection?,
    partnerProfile: UserProfile?,
    currentUserId: String,
    isCodeSharerMode: Boolean = false,
    adminUnlocked: Boolean = false,
    adminKeyAuthUsername: String? = null,
    onLockAdmin: () -> Unit = {},
    onRetryProfile: () -> Unit = {},
    onSelectConnection: (String) -> Unit,
    onNavigateConnectPartner: () -> Unit,
    onNavigatePermissions: () -> Unit,
    onOpenChat: () -> Unit,
    onFeedback: (String) -> Unit,
    appSettings: ApplicationSettingsConfig = ApplicationSettingsConfig(),
    upcomingFeatures: List<UpcomingFeatureConfig> = emptyList(),
    appBanners: List<AppBannerRecord> = emptyList(),
    dismissedBannerIds: Set<String> = emptySet(),
    onDismissBanner: (String) -> Unit = {},
    onOpenUrl: (String) -> Unit = {},
    myPaymentRequests: List<PaymentRequestRecord> = emptyList(),
    serverClockOffsetMs: Long? = null,
    onRefreshPartner: () -> Unit = {}
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var revealCode by rememberSaveable { mutableStateOf(false) }
    var guideIndex by rememberSaveable { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(activeConnection?.id, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(2_000L)
                nowMs = System.currentTimeMillis()
            }
        }
    }

    val activeConns = connections.filter { it.isActive() }
    val homeBanners = remember(appBanners, dismissedBannerIds, nowMs) {
        appBanners.filter { banner ->
            banner.placement == "HOME_ANNOUNCEMENT" &&
                banner.id !in dismissedBannerIds &&
                banner.isCurrentlyVisible(nowMs)
        }.sortedBy { it.priority }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (homeBanners.isNotEmpty()) {
            homeBanners.forEach { banner ->
                GlowingCopuleCard(glowColor = PinkPrimary, secondaryGlowColor = AmberGold) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PremiumIconBadge(
                            icon = Icons.Rounded.Campaign,
                            size = 38.dp,
                            iconSize = 19.dp
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = banner.title.ifBlank { "Announcement" },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = PinkPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                if (banner.badgeText.isNotBlank()) {
                                    StatusPill(text = banner.badgeText, tone = PillTone.ROSE, showDot = false)
                                }
                            }
                            if (banner.message.isNotBlank()) {
                                Text(
                                    text = banner.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary
                                )
                            }
                            if (banner.ctaText.isNotBlank() && banner.ctaUrl.isNotBlank()) {
                                OutlinedRoseButton(
                                    text = banner.ctaText,
                                    onClick = { onOpenUrl(banner.ctaUrl) },
                                    modifier = Modifier.padding(top = 4.dp),
                                    testTag = "home_banner_cta_${banner.id}"
                                )
                            }
                        }
                        if (banner.dismissible) {
                            IconButton(
                                onClick = { onDismissBanner(banner.id) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("dismiss_home_banner_${banner.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Dismiss announcement",
                                    tint = RoseMuted
                                )
                            }
                        }
                    }
                }
            }
        } else if (appSettings.announcementEnabled && appSettings.announcementMessage.isNotBlank()) {
            GlowingCopuleCard(glowColor = PinkPrimary, secondaryGlowColor = AmberGold) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PremiumIconBadge(
                        icon = Icons.Rounded.Campaign,
                        size = 38.dp,
                        iconSize = 19.dp
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = appSettings.announcementTitle.ifBlank { "Announcement" },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = PinkPrimary
                        )
                        Text(
                            text = appSettings.announcementMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                    }
                }
            }
        }

        val pendingPayments = remember(myPaymentRequests) {
            myPaymentRequests.filter { it.status.equals("PENDING", ignoreCase = true) }
        }
        if (pendingPayments.isNotEmpty()) {
            pendingPayments.forEach { req ->
                GlowingCopuleCard(
                    glowColor = AmberGold,
                    secondaryGlowColor = PinkPrimary,
                    modifier = Modifier.testTag("dashboard_pending_payment_card_${req.id}")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            PremiumIconBadge(
                                icon = Icons.Rounded.Payments,
                                size = 40.dp,
                                iconSize = 20.dp,
                                tint = AmberGold,
                                containerColor = AmberBg,
                                borderColor = AmberBorder
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${req.tierName} • ${req.paymentMethod}",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                                Text(
                                    text = "৳${req.amountBdt.toInt()} • +${req.lovePoints} LP (${req.durationDays}d)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberGold
                                )
                            }
                        }
                        StatusPill(text = "Payment Pending", tone = PillTone.AMBER)
                    }
                    InfoKeyValueRow("Sender Number", req.senderPhone.ifBlank { "—" })
                    InfoKeyValueRow("Transaction ID", req.transactionRef.ifBlank { "—" }, valueColor = PinkPrimary)
                    Text(
                        text = "Super Admin is verifying your Send Money payment. Points & membership will activate automatically once approved.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        if (adminUnlocked) {
            CopuleCard(borderColor = GreenPillBorder) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PremiumIconBadge(
                            icon = Icons.Rounded.AdminPanelSettings,
                            size = 40.dp,
                            iconSize = 20.dp,
                            tint = GreenActive,
                            containerColor = GreenPillBg,
                            borderColor = GreenPillBorder
                        )
                        Text("Admin Mode Active", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    StatusPill(text = "Unlocked", tone = PillTone.GREEN)
                }
                InfoKeyValueRow("Admin User", adminKeyAuthUsername ?: "Admin")
                InfoKeyValueRow("Access", "All Panels & Unlimited Connections", valueColor = GreenActive)
                OutlinedRoseButton(
                    text = "Lock Admin Session",
                    icon = Icons.Rounded.Lock,
                    onClick = onLockAdmin,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "dashboard_lock_admin_btn"
                )
            }
        }

        if (activeConns.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                activeConns.forEach { conn ->
                    val selected = conn.id == activeConnection?.id
                    CopuleFilterChip(
                        selected = selected,
                        onClick = { onSelectConnection(conn.id) },
                        label = conn.partnerDisplayNameFor(currentUserId)
                    )
                }
            }
        }

        if (activeConnection == null) {
            val rawCode = myProfile?.connectionCode.orEmpty()
            val hasCode = rawCode.isNotBlank()
            val code = if (hasCode) rawCode else "Syncing connection code..."
            CopuleCard(borderColor = BorderBright.copy(alpha = 0.55f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PremiumIconBadge(icon = Icons.Rounded.QrCode2)
                        Column {
                            Text(
                                text = "Your Connection Code",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = "Share to link devices",
                                style = MaterialTheme.typography.bodySmall,
                                color = RoseMuted
                            )
                        }
                    }
                    StatusPill(
                        text = if (hasCode) "Active" else if (profileSyncError != null) "Sync Needed" else "Syncing",
                        tone = if (hasCode) PillTone.GREEN else if (profileSyncError != null) PillTone.RED else PillTone.AMBER
                    )
                }

                Text(
                    text = if (!profileSyncError.isNullOrBlank() && !hasCode) {
                        "Unable to sync your connection code ($profileSyncError). Tap Retry Sync below."
                    } else {
                        "Share this code with your partner to pair. Once connected, this panel moves to your Account tab."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (!profileSyncError.isNullOrBlank() && !hasCode) RedAlert else TextSecondary
                )

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = BgInput,
                    border = BorderStroke(1.dp, BorderRose),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { revealCode = !revealCode },
                            modifier = Modifier.testTag("toggle_code_visibility_btn")
                        ) {
                            Icon(
                                imageVector = if (revealCode) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (revealCode) "Hide connection code" else "Show connection code",
                                tint = PinkPrimary
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (!hasCode || revealCode) code else "***********************",
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoCodeFamily),
                            color = if (!hasCode || revealCode) PinkPrimary else RoseLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (!hasCode) {
                    OutlinedRoseButton(
                        text = "Retry Sync Connection Code",
                        icon = Icons.Rounded.Refresh,
                        borderColor = PinkPrimary,
                        contentColor = PinkPrimary,
                        onClick = onRetryProfile,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "retry_profile_sync_btn"
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedRoseButton(
                        text = "Copy Code",
                        icon = Icons.Rounded.ContentCopy,
                        enabled = hasCode,
                        borderColor = PinkPrimary,
                        contentColor = TextPrimary,
                        onClick = {
                            clipboard.setText(AnnotatedString(code))
                            onFeedback("Connection code copied to clipboard.")
                        },
                        modifier = Modifier.weight(1f),
                        testTag = "copy_code_btn"
                    )
                    OutlinedRoseButton(
                        text = "Share",
                        icon = Icons.Rounded.Share,
                        enabled = hasCode,
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "Connect with me on CopuleConnect using my code: $code")
                            }
                            try {
                                context.startActivity(Intent.createChooser(sendIntent, "Share Connection Code"))
                            } catch (_: Exception) {
                                clipboard.setText(AnnotatedString(code))
                                onFeedback("No share app found. Connection code copied to clipboard.")
                            }
                        },
                        modifier = Modifier.weight(1f),
                        testTag = "share_code_btn"
                    )
                }
            }

            // Quick Connection Guide Card (1 / 6 .. 6 / 6)
            val step = GUIDE_STEPS[guideIndex]
            CopuleCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Quick Connection Guide",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                    StatusPill(text = "${guideIndex + 1} / ${GUIDE_STEPS.size}", tone = PillTone.ROSE, showDot = false)
                }
                Text(
                    text = "Follow these steps to pair with your partner in seconds. This guide hides automatically once connected.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )

                Image(
                    painter = painterResource(
                        id = if (step.useWaveArt) R.drawable.img_guide_chat_wave else R.drawable.img_dual_phones_connect
                    ),
                    contentDescription = step.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(175.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, BorderRose, RoundedCornerShape(16.dp))
                        .clickable { guideIndex = (guideIndex + 1) % GUIDE_STEPS.size }
                )

                Text(
                    text = step.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = PinkPrimary
                )
                Text(
                    text = step.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GUIDE_STEPS.indices.forEach { idx ->
                        val active = idx == guideIndex
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .height(7.dp)
                                .width(if (active) 24.dp else 7.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (active) PinkPrimary else PinkMutedFill)
                                .clickable { guideIndex = idx }
                        )
                    }
                }

                GradientPinkButton(
                    text = "Connect Partner Now",
                    onClick = onNavigateConnectPartner,
                    testTag = "guide_connect_partner_btn"
                )
            }
        } else {
            // Connected Home Dashboard — Signature Wavy Aurora Hero Banner
            val partnerName = activeConnection.partnerDisplayNameFor(currentUserId)
            val isNetworkDisconnected = partnerProfile?.isNetworkDisconnected(nowMs, myProfile, serverClockOffsetMs) ?: false
            val isSyncDegraded = partnerProfile?.isSyncDegraded(nowMs, myProfile, serverClockOffsetMs) ?: false
            val isCharging = partnerProfile?.batteryCharging == true
            val isPartnerOnline = partnerProfile?.resolvePresenceState(nowMs, myProfile, serverClockOffsetMs) != com.example.device.PresenceState.OFFLINE
            val battery = partnerProfile?.batteryPercent
            val deviceName = partnerProfile?.deviceName?.ifBlank { "Android Device" } ?: "Syncing..."
            val fgApp = when {
                partnerProfile == null -> "Syncing..."
                !partnerProfile.usageAccessGranted -> "Usage Access Needed"
                partnerProfile.foregroundAppName.isNotBlank() -> partnerProfile.foregroundAppName
                else -> "CopuleConnect"
            }
            val lastActiveText = if (partnerProfile == null) {
                "Waiting for partner..."
            } else {
                formatRelativeLastActive(partnerProfile.lastActiveMillis, nowMs)
            }

            PremiumHeroBannerCard {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            PremiumAvatarCircle(
                                size = 60.dp,
                                avatarBase64 = partnerProfile?.avatarBase64.orEmpty(),
                                showOnlineDot = !isCodeSharerMode,
                                isOnline = isPartnerOnline,
                                contentDescription = partnerName
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = partnerName,
                                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Connected Partner",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (!isCodeSharerMode) {
                                IconButton(
                                    onClick = onRefreshPartner,
                                    modifier = Modifier.testTag("dashboard_refresh_partner_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Refresh partner sync",
                                        tint = PinkPrimary
                                    )
                                }
                            }
                            StatusPill(
                                text = when {
                                    isCodeSharerMode -> "Connected"
                                    partnerProfile == null -> "Syncing..."
                                    isNetworkDisconnected -> "Disconnected"
                                    isSyncDegraded -> "Sync Delayed"
                                    isPartnerOnline -> "Online"
                                    else -> "Recent"
                                },
                                tone = when {
                                    isCodeSharerMode -> PillTone.ROSE
                                    partnerProfile == null -> PillTone.AMBER
                                    isNetworkDisconnected -> PillTone.RED
                                    isSyncDegraded -> PillTone.AMBER
                                    isPartnerOnline -> PillTone.GREEN
                                    else -> PillTone.AMBER
                                }
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = BgSurface.copy(alpha = 0.78f),
                        border = BorderStroke(1.dp, BorderRose.copy(alpha = 0.9f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            if (isCodeSharerMode) {
                                InfoKeyValueRow("Mode", "Code Sharer Mode", valueColor = PinkPrimary)
                                InfoKeyValueRow("Live Telemetry", "Restricted in Code Sharer Mode")
                            } else {
                                val livePresenceText = when {
                                    partnerProfile == null -> "Syncing..."
                                    !partnerProfile.screenOn -> {
                                        val screenOffRef = if (partnerProfile.lastScreenOnMillis > 0L) {
                                            partnerProfile.lastScreenOnMillis
                                        } else {
                                            partnerProfile.lastActiveMillis
                                        }
                                        "Screen Off • ${PartnerNotificationHelper.formatElapsedNoAgo(screenOffRef, nowMs)}"
                                    }
                                    !partnerProfile.usageAccessGranted || fgApp == "Usage Access Needed" -> "Usage Access Needed"
                                    else -> "Using: $fgApp"
                                }
                                InfoKeyValueRow("Live Activity", livePresenceText)
                                InfoKeyValueRow("Device", deviceName)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Battery", style = MaterialTheme.typography.bodyMedium, color = RoseMuted)
                                    if (isCharging) {
                                        val chargingTransition = rememberInfiniteTransition(label = "dashboard_charging_anim")
                                        val pulseScale by chargingTransition.animateFloat(
                                            initialValue = 0.92f,
                                            targetValue = 1.18f,
                                            animationSpec = infiniteRepeatable(
                                                animation = tween(durationMillis = 700),
                                                repeatMode = RepeatMode.Reverse
                                            ),
                                            label = "charge_scale"
                                        )
                                        val pulseAlpha by chargingTransition.animateFloat(
                                            initialValue = 0.6f,
                                            targetValue = 1.0f,
                                            animationSpec = infiniteRepeatable(
                                                animation = tween(durationMillis = 700),
                                                repeatMode = RepeatMode.Reverse
                                            ),
                                            label = "charge_alpha"
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.testTag("dashboard_battery_charging_badge")
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = GreenPillBg,
                                                border = BorderStroke(1.dp, GreenPillBorder),
                                                modifier = Modifier.alpha(pulseAlpha)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.BatteryChargingFull,
                                                        contentDescription = "Charging",
                                                        tint = GreenActive,
                                                        modifier = Modifier
                                                            .size(15.dp)
                                                            .scale(pulseScale)
                                                    )
                                                    Text(
                                                        text = "Charging",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                        color = GreenActive
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "$battery%",
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = GreenActive
                                            )
                                        }
                                    } else if (battery == null) {
                                        Text(
                                            text = "Syncing...",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextSecondary
                                        )
                                    } else {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Battery3Bar,
                                                contentDescription = null,
                                                tint = if (battery <= 20) RedAlert else GreenActive,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = "$battery%",
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                color = if (battery <= 20) RedAlert else TextPrimary
                                            )
                                        }
                                    }
                                }
                                val networkLabel = when {
                                    partnerProfile == null -> "Syncing..."
                                    isNetworkDisconnected -> "Disconnected"
                                    isSyncDegraded -> "Connected (Delayed)"
                                    else -> "Connected"
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Network", style = MaterialTheme.typography.bodyMedium, color = RoseMuted)
                                    Text(
                                        text = networkLabel,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = when {
                                            partnerProfile == null -> AmberGold
                                            isNetworkDisconnected -> RedAlert
                                            isSyncDegraded -> AmberGold
                                            else -> GreenActive
                                        }
                                    )
                                }
                                InfoKeyValueRow("Last Active", lastActiveText)
                            }
                        }
                    }

                    GradientPinkButton(
                        text = "Chat with $partnerName",
                        icon = Icons.AutoMirrored.Rounded.Chat,
                        onClick = onOpenChat,
                        testTag = "home_chat_with_partner_btn"
                    )
                }
            }

            // Love Points & Validity Card
            val myCoins = myProfile?.lovePoints ?: 0
            val partnerCoins = partnerProfile?.lovePoints ?: 0
            val progress = (myCoins.toFloat() / 120f).coerceIn(0.05f, 1f)
            CopuleCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PremiumIconBadge(
                            icon = Icons.Rounded.Favorite,
                            size = 40.dp,
                            iconSize = 20.dp
                        )
                        Text("Love Points & Validity", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    StatusPill(text = "30 Coins = 1 Day", tone = PillTone.ROSE, showDot = false)
                }

                PremiumProgressBar(progress = progress, height = 8.dp)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Your Love Points", style = MaterialTheme.typography.bodySmall, color = RoseMuted)
                        Text(
                            text = "$myCoins Coins • ${myProfile?.remainingDaysAndHours() ?: "0 days"}",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary
                        )
                        Text(
                            text = "Exp: ${formatShortDateTime(myProfile?.lovePointsExpiresAtMillis ?: 0L)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = PinkPrimary
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("$partnerName's Points", style = MaterialTheme.typography.bodySmall, color = RoseMuted)
                        Text(
                            text = "$partnerCoins Coins • ${partnerProfile?.remainingDaysAndHours() ?: "0 days"}",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary
                        )
                        Text(
                            text = "Exp: ${formatShortDateTime(partnerProfile?.lovePointsExpiresAtMillis ?: 0L)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = PinkPrimary
                        )
                    }
                }
            }
        }

        // Permissions Panel Row Card
        val allPermissionsGranted = PermissionKey.entries.all {
            localHeartbeat.permissionsGrantedMap[it.key] == true
        }
        if (allPermissionsGranted) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = GreenPillBg,
                border = BorderStroke(1.dp, GreenPillBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_all_permissions_granted_card")
            ) {
                Row(
                    modifier = Modifier.padding(vertical = 15.dp, horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = GreenActive,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "All Permissions Granted",
                        style = MaterialTheme.typography.titleMedium,
                        color = GreenActive
                    )
                }
            }
        } else {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = BgSurface,
                border = BorderStroke(1.dp, BorderRose),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(onClick = onNavigatePermissions)
                    .testTag("home_permissions_panel_btn")
            ) {
                Row(
                    modifier = Modifier.padding(vertical = 14.dp, horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PremiumIconBadge(
                        icon = Icons.Rounded.Shield,
                        size = 40.dp,
                        iconSize = 20.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Permissions Panel", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Text("Tap to review device permissions", style = MaterialTheme.typography.bodySmall, color = RoseMuted)
                    }
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = RoseMuted)
                }
            }
        }

        val visibleFeatures = upcomingFeatures.filter { it.enabled && it.visibility == "VISIBLE" }
        if (visibleFeatures.isNotEmpty()) {
            GlowingCopuleCard(glowColor = AmberGold, secondaryGlowColor = PinkPrimary) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PremiumIconBadge(icon = Icons.Rounded.AutoAwesome, size = 36.dp, iconSize = 18.dp)
                        Text("Upcoming Features", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    StatusPill(text = "${visibleFeatures.size}", tone = PillTone.ROSE, showDot = false)
                }
                visibleFeatures.take(4).forEach { feat ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = BgSurfaceElevated,
                        border = BorderStroke(1.dp, BorderRose),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(feat.title, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                                StatusPill(text = "v${feat.targetVersion}", tone = PillTone.AMBER, showDot = false)
                            }
                            if (feat.description.isNotBlank()) {
                                Text(feat.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ConnectedPartnersScreen(
    connections: List<PartnerConnection>,
    partnerProfile: UserProfile?,
    partnerProfilesMap: Map<String, UserProfile> = emptyMap(),
    currentUserId: String,
    isCodeSharerMode: Boolean = false,
    adminUnlocked: Boolean = false,
    onNavigateConnectPartner: () -> Unit,
    onSelectAndOpenChat: (PartnerConnection) -> Unit,
    onSelectAndOpenDeviceInfo: (PartnerConnection) -> Unit,
    onDisconnect: (PartnerConnection) -> Unit,
    onReconnect: (PartnerConnection) -> Unit,
    onRequestDisconnect: (PartnerConnection) -> Unit,
    onRespondDisconnect: (PartnerConnection, Boolean) -> Unit,
    onUpdateNickname: (PartnerConnection, String) -> Unit
) {
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val activeList = connections.filter { it.isActive() }
    val historyList = connections.filter { !it.isActive() }
    val shown = if (tabIndex == 0) activeList else historyList
    val showDeviceInfo = !isCodeSharerMode || adminUnlocked

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        CopuleCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    PremiumIconBadge(icon = Icons.Rounded.Group)
                    Text("Connected Partners", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                }
                StatusPill(text = "${activeList.size} Connected", tone = if (activeList.isNotEmpty()) PillTone.GREEN else PillTone.ROSE)
            }
            Text(
                text = if (isCodeSharerMode && !adminUnlocked) {
                    "View your connected partner, set a private nickname visible only to you, or send a disconnect request."
                } else {
                    "Connect directly using any valid Connection Code—no Android permissions are required to link devices."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            if (!isCodeSharerMode || adminUnlocked) {
                GradientPinkButton(
                    text = "Connect New Partner",
                    onClick = onNavigateConnectPartner,
                    testTag = "connected_partners_new_btn"
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = BgSurface,
            border = BorderStroke(1.dp, BorderRose),
            modifier = Modifier.fillMaxWidth()
        ) {
            TabRow(
                selectedTabIndex = tabIndex,
                containerColor = Color.Transparent,
                contentColor = TextPrimary,
                divider = {},
                indicator = { positions ->
                    TabRowDefaults.SecondaryIndicator(
                        Modifier.tabIndicatorOffset(positions[tabIndex]),
                        color = PinkPrimary
                    )
                }
            ) {
                Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Active (${activeList.size})") })
                Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("History (${historyList.size})") })
            }
        }

        if (shown.isEmpty()) {
            CopuleCard {
                DualPhonesArtBanner()
                Text(
                    text = if (tabIndex == 0) "No Connected Partners Yet" else "No Disconnected History",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary
                )
                Text(
                    text = "Tap Connect New Partner and enter a partner's Connection Code + Nickname. Zero permissions needed to connect.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                if (tabIndex == 0 && (!isCodeSharerMode || adminUnlocked)) {
                    GradientPinkButton(text = "Add Connection", onClick = onNavigateConnectPartner)
                }
            }
        } else {
            shown.forEach { conn ->
                val pUid = conn.partnerUidFor(currentUserId)
                val matchedProfile = partnerProfilesMap[pUid]
                    ?: partnerProfile?.takeIf { it.userId == pUid }
                PartnerConnectionCard(
                    connection = conn,
                    currentUserId = currentUserId,
                    partnerAvatarBase64 = matchedProfile?.avatarBase64.orEmpty(),
                    deviceLabel = if (showDeviceInfo) {
                        matchedProfile?.deviceName ?: "Android Device"
                    } else "Connected Account",
                    appLabel = if (showDeviceInfo) {
                        matchedProfile?.foregroundAppName ?: "CopuleConnect"
                    } else "CopuleConnect",
                    showDeviceInfo = showDeviceInfo,
                    onChat = { onSelectAndOpenChat(conn) },
                    onDevice = { onSelectAndOpenDeviceInfo(conn) },
                    onToggleStatus = {
                        if (conn.isActive()) onDisconnect(conn) else onReconnect(conn)
                    },
                    onRequestDisconnect = { onRequestDisconnect(conn) },
                    onRespondDisconnect = { approve -> onRespondDisconnect(conn, approve) },
                    onUpdateNickname = { newNick -> onUpdateNickname(conn, newNick) }
                )
            }
        }
    }
}

@Composable
private fun PartnerConnectionCard(
    connection: PartnerConnection,
    currentUserId: String,
    partnerAvatarBase64: String = "",
    deviceLabel: String,
    appLabel: String,
    showDeviceInfo: Boolean = true,
    onChat: () -> Unit,
    onDevice: () -> Unit,
    onToggleStatus: () -> Unit,
    onRequestDisconnect: () -> Unit = {},
    onRespondDisconnect: (Boolean) -> Unit = {},
    onUpdateNickname: (String) -> Unit = {}
) {
    val isInitiator = connection.initiatorUid == currentUserId
    val partnerName = connection.partnerDisplayNameFor(currentUserId)
    val initialCustomNickname = if (isInitiator) {
        connection.partnerNickname
    } else {
        connection.ownerPartnerNickname
    }
    var showNicknameDialog by remember { mutableStateOf(false) }
    var draftNickname by remember(connection.id, initialCustomNickname) {
        mutableStateOf(initialCustomNickname)
    }

    if (showNicknameDialog) {
        AlertDialog(
            onDismissRequest = { showNicknameDialog = false },
            containerColor = BgSurfaceElevated,
            titleContentColor = TextPrimary,
            textContentColor = TextPrimary,
            shape = RoundedCornerShape(22.dp),
            title = { Text("Set Partner Nickname", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "This nickname is only visible to you across Dashboard, Chat, and Notifications.",
                        style = MaterialTheme.typography.bodySmall,
                        color = RoseMuted
                    )
                    CopuleTextField(
                        value = draftNickname,
                        onValueChange = { draftNickname = it },
                        label = "Partner Nickname",
                        placeholder = if (isInitiator) connection.ownerName.ifBlank { "Partner" } else connection.initiatorName.ifBlank { "Partner" },
                        testTag = "edit_nickname_input"
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showNicknameDialog = false
                        onUpdateNickname(draftNickname)
                    },
                    modifier = Modifier.testTag("save_nickname_btn")
                ) {
                    Text("Save", color = PinkPrimary, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNicknameDialog = false }) {
                    Text("Cancel", color = RoseMuted)
                }
            }
        )
    }

    CopuleCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                PremiumAvatarCircle(
                    size = 46.dp,
                    avatarBase64 = partnerAvatarBase64,
                    showOnlineDot = true,
                    isOnline = connection.isActive(),
                    contentDescription = partnerName
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = partnerName,
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        IconButton(
                            onClick = {
                                draftNickname = initialCustomNickname
                                showNicknameDialog = true
                            },
                            modifier = Modifier
                                .size(34.dp)
                                .testTag("edit_nickname_btn_${connection.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Edit partner nickname",
                                tint = PinkPrimary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                    Text(
                        text = "${connection.roleLabelFor(currentUserId)} • ${connection.ownerCode}",
                        style = MaterialTheme.typography.labelMedium,
                        color = RoseLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            StatusPill(
                text = if (connection.isActive()) "Online" else "History",
                tone = if (connection.isActive()) PillTone.GREEN else PillTone.AMBER
            )
        }

        HorizontalDivider(color = DividerWine)

        if (showDeviceInfo) {
            Text(
                text = "Device: $deviceLabel • App: $appLabel",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        } else {
            Text(
                text = "Messaging & Disconnect Request controls available",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }

        if (connection.isActive() && isInitiator && connection.disconnectRequestStatus == "PENDING") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = PinkMutedFill,
                border = BorderStroke(1.dp, PinkPrimary),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "$partnerName requested to disconnect",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = PinkPrimary
                    )
                    Text(
                        text = "Approve to disconnect this partner, or Reject to keep the connection active.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedRoseButton(
                            text = "Approve",
                            icon = Icons.Rounded.Check,
                            borderColor = GreenActive,
                            contentColor = GreenActive,
                            onClick = { onRespondDisconnect(true) },
                            modifier = Modifier.weight(1f),
                            testTag = "approve_disconnect_btn_${connection.id}"
                        )
                        OutlinedRoseButton(
                            text = "Reject",
                            icon = Icons.Rounded.Close,
                            borderColor = RedAlert,
                            contentColor = RedAlert,
                            onClick = { onRespondDisconnect(false) },
                            modifier = Modifier.weight(1f),
                            testTag = "reject_disconnect_btn_${connection.id}"
                        )
                    }
                }
            }
        } else if (connection.isActive() && !isInitiator && connection.disconnectRequestStatus == "PENDING") {
            StatusPill(text = "Disconnect Request Pending Approval", tone = PillTone.AMBER)
        } else if (connection.isActive() && !isInitiator && connection.disconnectRequestStatus == "REJECTED") {
            StatusPill(text = "Disconnect Request Rejected by Partner", tone = PillTone.RED)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isInitiator) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (connection.isActive()) GreenPillBg else PinkMutedFill,
                    border = BorderStroke(1.dp, if (connection.isActive()) GreenPillBorder else BorderRose),
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onToggleStatus)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = if (connection.isActive()) GreenActive else PinkPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (connection.isActive()) "Active" else "Reconnect",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (connection.isActive()) GreenActive else TextPrimary
                        )
                    }
                }
            } else {
                StatusPill(
                    text = if (connection.isActive()) "Connected (1/1 Slot)" else "Disconnected",
                    tone = if (connection.isActive()) PillTone.GREEN else PillTone.AMBER
                )
            }

            if (connection.isActive()) {
                OutlinedButton(
                    onClick = onChat,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, BorderRose),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Chat, contentDescription = "Open chat", tint = PinkPrimary)
                }
                if (showDeviceInfo) {
                    OutlinedButton(
                        onClick = onDevice,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BorderRose),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Rounded.Devices, contentDescription = "Device info", tint = PinkPrimary)
                    }
                }
            }

            if (isInitiator) {
                OutlinedButton(
                    onClick = onToggleStatus,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, PinkPrimary),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    Icon(Icons.Rounded.LinkOff, contentDescription = "Disconnect", tint = PinkPrimary)
                }
            } else if (connection.isActive()) {
                val pending = connection.disconnectRequestStatus == "PENDING"
                OutlinedRoseButton(
                    text = if (pending) "Pending" else "Request Disconnect",
                    enabled = !pending,
                    borderColor = if (pending) RoseMuted else RedAlert,
                    contentColor = if (pending) RoseMuted else RedAlert,
                    onClick = onRequestDisconnect,
                    modifier = Modifier.weight(1.4f),
                    testTag = "request_disconnect_btn_${connection.id}"
                )
            }
        }
    }
}

@Composable
fun CodeSharerModeCard(
    onOpenAdminLogin: () -> Unit
) {
    CopuleCard(borderColor = BorderBright) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                PremiumIconBadge(icon = Icons.Rounded.Shield)
                Text("Code Sharer Mode", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            }
            StatusPill(text = "Restricted", tone = PillTone.RED)
        }
        Text(
            text = "This device is currently connected in Code Sharer Mode. Partner telemetry and remote controls are locked for code sharers.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
        GradientPinkButton(
            text = "Admin Login",
            onClick = onOpenAdminLogin,
            testTag = "code_sharer_admin_login_btn"
        )
    }
}

@Composable
fun OwnerConnectionScreen(
    myProfile: UserProfile?,
    connections: List<PartnerConnection>,
    partnerProfilesMap: Map<String, UserProfile> = emptyMap(),
    currentUserId: String,
    isAdminUnlocked: Boolean = false,
    onOpenChat: (PartnerConnection) -> Unit,
    onOpenDevice: (PartnerConnection) -> Unit,
    onRequestDisconnect: (PartnerConnection) -> Unit,
    onUpdateNickname: (PartnerConnection, String) -> Unit
) {
    val ownerActive = connections.filter { it.ownerUid == currentUserId && it.isActive() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        CopuleCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    PremiumIconBadge(icon = Icons.Rounded.Key)
                    Text("Owner Connection", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                }
                StatusPill(
                    text = "${ownerActive.size.coerceAtMost(1)} / 1 Slot",
                    tone = PillTone.GREEN
                )
            }
            Text(
                text = "Your unique connection code (${myProfile?.connectionCode.orEmpty()}) allows only 1 active partner connection until they disconnect or approve your disconnect request.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }

        if (ownerActive.isEmpty()) {
            CopuleCard {
                DualPhonesArtBanner()
                Text(
                    text = "No Owner Connection Yet",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
                Text(
                    text = "Share your unique connection code from the Home Dashboard. Once connected, the partner appears here immediately.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        } else {
            ownerActive.forEach { conn ->
                val pUid = conn.partnerUidFor(currentUserId)
                PartnerConnectionCard(
                    connection = conn,
                    currentUserId = currentUserId,
                    partnerAvatarBase64 = partnerProfilesMap[pUid]?.avatarBase64.orEmpty(),
                    deviceLabel = "Authorized Partner",
                    appLabel = "CopuleConnect",
                    showDeviceInfo = isAdminUnlocked || connections.any { it.initiatorUid == currentUserId && it.isActive() },
                    onChat = { onOpenChat(conn) },
                    onDevice = { onOpenDevice(conn) },
                    onToggleStatus = {},
                    onRequestDisconnect = { onRequestDisconnect(conn) },
                    onUpdateNickname = { newNick -> onUpdateNickname(conn, newNick) }
                )
            }
        }
    }
}

@Composable
fun SharingConnectionsScreen(
    connections: List<PartnerConnection>,
    partnerProfilesMap: Map<String, UserProfile> = emptyMap(),
    currentUserId: String,
    isAdminUnlocked: Boolean = false,
    onNavigateConnectPartner: () -> Unit,
    onOpenChat: (PartnerConnection) -> Unit,
    onOpenDevice: (PartnerConnection) -> Unit,
    onDisconnect: (PartnerConnection) -> Unit,
    onReconnect: (PartnerConnection) -> Unit,
    onRespondDisconnect: (PartnerConnection, Boolean) -> Unit,
    onUpdateNickname: (PartnerConnection, String) -> Unit
) {
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val sharingAll = connections.filter { it.initiatorUid == currentUserId }
    val active = sharingAll.filter { it.isActive() }
    val disconnected = sharingAll.filter { !it.isActive() }
    val shown = if (tabIndex == 0) active else disconnected

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        CopuleCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    PremiumIconBadge(icon = Icons.Rounded.Share)
                    Text(
                        text = if (isAdminUnlocked) "Sharing Connections" else "Sharing Connections",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                }
                StatusPill(
                    text = if (isAdminUnlocked) "${active.size} • Unlimited" else "${active.size} / 5",
                    tone = PillTone.GREEN
                )
            }
            Text(
                text = "Accounts you connected to by entering their unique connection code.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            GradientPinkButton(
                text = "Add Connection",
                onClick = onNavigateConnectPartner,
                testTag = "sharing_add_connection_btn"
            )
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = BgSurface,
            border = BorderStroke(1.dp, BorderRose),
            modifier = Modifier.fillMaxWidth()
        ) {
            TabRow(
                selectedTabIndex = tabIndex,
                containerColor = Color.Transparent,
                contentColor = TextPrimary,
                divider = {},
                indicator = { positions ->
                    TabRowDefaults.SecondaryIndicator(
                        Modifier.tabIndicatorOffset(positions[tabIndex]),
                        color = PinkPrimary
                    )
                }
            ) {
                Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Active (${active.size})") })
                Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Disconnected (${disconnected.size})") })
            }
        }

        if (shown.isEmpty()) {
            CopuleCard {
                DualPhonesArtBanner()
                Text(
                    text = if (tabIndex == 0) "No Active Sharing Connections" else "No Disconnected Connections",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
                Text(
                    text = "Connect directly using a partner's Connection Code and Partner Nickname.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        } else {
            shown.forEach { conn ->
                val pUid = conn.partnerUidFor(currentUserId)
                PartnerConnectionCard(
                    connection = conn,
                    currentUserId = currentUserId,
                    partnerAvatarBase64 = partnerProfilesMap[pUid]?.avatarBase64.orEmpty(),
                    deviceLabel = "Partner Device",
                    appLabel = "CopuleConnect",
                    showDeviceInfo = true,
                    onChat = { onOpenChat(conn) },
                    onDevice = { onOpenDevice(conn) },
                    onToggleStatus = {
                        if (conn.isActive()) onDisconnect(conn) else onReconnect(conn)
                    },
                    onRespondDisconnect = { approve -> onRespondDisconnect(conn, approve) },
                    onUpdateNickname = { newNick -> onUpdateNickname(conn, newNick) }
                )
            }
        }
    }
}

@Composable
fun ConnectPartnerScreen(
    activeSharingCount: Int,
    isAdminUnlocked: Boolean = false,
    isBusy: Boolean,
    onEstablishConnection: (String, String) -> Unit,
    onViewConnectedPartners: () -> Unit
) {
    var codeInput by rememberSaveable { mutableStateOf("") }
    var nicknameInput by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        PremiumHeroBannerCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PremiumIconBadge(
                        icon = Icons.Rounded.QrCode2,
                        size = 46.dp,
                        iconSize = 24.dp,
                        tint = Color.White,
                        containerColor = PinkPrimary.copy(alpha = 0.28f),
                        borderColor = Color.White.copy(alpha = 0.3f)
                    )
                    Column {
                        Text("Pair With Partner", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        Text(
                            text = if (isAdminUnlocked) "Admin Mode • Unlimited slots" else "Sharing slots used: $activeSharingCount / 5",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
                Text(
                    text = "Sharing a valid connection code grants immediate connection authorization—no Android permissions or approval prompts required.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary.copy(alpha = 0.9f)
                )
            }
        }

        CopuleCard {
            Text("Direct Connection Authorization", style = MaterialTheme.typography.titleMedium, color = TextPrimary)

            CopuleTextField(
                value = codeInput,
                onValueChange = { codeInput = it },
                label = "Connection Code",
                placeholder = "CC-...",
                testTag = "connect_code_input"
            )

            CopuleTextField(
                value = nicknameInput,
                onValueChange = { nicknameInput = it },
                label = "Partner Nickname",
                placeholder = "e.g., Snehuu",
                testTag = "connect_nickname_input"
            )

            GradientPinkButton(
                text = if (isBusy) "Connecting..." else "Establish Connection",
                enabled = !isBusy && codeInput.isNotBlank() && (isAdminUnlocked || activeSharingCount < 5),
                onClick = { onEstablishConnection(codeInput, nicknameInput) },
                testTag = "establish_connection_btn"
            )

            OutlinedRoseButton(
                text = "View Connected Partners",
                icon = Icons.Rounded.Group,
                onClick = onViewConnectedPartners,
                modifier = Modifier.fillMaxWidth(),
                testTag = "view_connected_partners_btn"
            )
        }
    }
}
