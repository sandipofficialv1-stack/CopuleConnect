package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.data.AppBannerRecord
import com.example.data.ApplicationSettingsConfig
import com.example.data.DynamicSubscriptionPackage
import com.example.data.PartnerConnection
import com.example.data.PartnerEvent
import com.example.data.PaymentRequestRecord
import com.example.data.PendingUsageBuffer
import com.example.data.PermissionKey
import com.example.data.SUBSCRIPTION_TIERS
import com.example.data.SubscriptionTier
import com.example.data.SupportTicketMessageRecord
import com.example.data.SupportTicketRecord
import com.example.data.UserNotificationRecord
import com.example.data.UserProfile
import com.example.data.UserSubscriptionRecord
import com.example.device.HeartbeatSnapshot
import com.example.ui.components.CopuleCard
import com.example.ui.components.CopuleFilterChip
import com.example.ui.components.CopuleTextField
import com.example.ui.components.GradientPinkButton
import com.example.ui.components.InfoKeyValueRow
import com.example.ui.components.OutlinedRoseButton
import com.example.ui.components.PillTone
import com.example.ui.components.PremiumAvatarCircle
import com.example.ui.components.PremiumHeroBannerCard
import com.example.ui.components.PremiumIconBadge
import com.example.ui.components.PremiumInfoTile
import com.example.ui.components.PremiumProgressBar
import com.example.ui.components.PremiumSectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberBg
import com.example.ui.theme.AmberBorder
import com.example.ui.theme.AmberGold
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
import com.example.ui.theme.PinkSecondary
import com.example.ui.theme.RedAlert
import com.example.ui.theme.RoseLabel
import com.example.ui.theme.RoseMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

fun Modifier.tripleFingerDoubleTapGesture(onTriggered: () -> Unit): Modifier = pointerInput(onTriggered) {
    var lastTripleTapUpMs = 0L
    awaitEachGesture {
        var maxConcurrent = 0
        while (true) {
            val event = awaitPointerEvent()
            val pressedCount = event.changes.count { it.pressed }
            if (pressedCount > maxConcurrent) {
                maxConcurrent = pressedCount
            }
            if (pressedCount == 0) break
        }
        val now = System.currentTimeMillis()
        if (maxConcurrent >= 3) {
            if (lastTripleTapUpMs > 0L && (now - lastTripleTapUpMs) <= 1_400L) {
                lastTripleTapUpMs = 0L
                onTriggered()
            } else {
                lastTripleTapUpMs = now
            }
        } else {
            lastTripleTapUpMs = 0L
        }
    }
}

@Composable
fun PermissionsScreen(
    localHeartbeat: HeartbeatSnapshot,
    onRefreshPermissions: () -> Unit,
    onOpenFileManager: () -> Unit,
    onFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    val permMap = localHeartbeat.permissionsGrantedMap
    val readyCount = PermissionKey.entries.count { permMap[it.key] == true }
    val allReady = readyCount == PermissionKey.entries.size
    val nextNeeded = PermissionKey.entries.firstOrNull { permMap[it.key] != true }

    val contactsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        onFeedback(if (granted) "Contacts permission granted." else "Contacts permission denied.")
        onRefreshPermissions()
    }

    val callLogLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        onFeedback(if (granted) "Call List permission granted." else "Call List permission denied.")
        onRefreshPermissions()
    }

    val notificationsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        onFeedback(if (granted) "Notifications granted." else "Notifications permission denied.")
        onRefreshPermissions()
    }

    fun openAppDetailsSettings() {
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            )
            context.startActivity(intent)
        } catch (_: Exception) {
            onFeedback("Unable to open app settings on this device.")
        }
    }

    fun launchGrantFor(key: PermissionKey) {
        when (key) {
            PermissionKey.USAGE_ACCESS -> {
                try {
                    context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                } catch (_: Exception) {
                    openAppDetailsSettings()
                }
            }
            PermissionKey.OVERLAY_POPUPS -> {
                try {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                    )
                } catch (_: Exception) {
                    openAppDetailsSettings()
                }
            }
            PermissionKey.NOTIFICATIONS, PermissionKey.RING_ALERTS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && permMap[PermissionKey.NOTIFICATIONS.key] != true) {
                    try {
                        notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } catch (_: Exception) {
                        openAppDetailsSettings()
                    }
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    try {
                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        }
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        openAppDetailsSettings()
                    }
                } else {
                    openAppDetailsSettings()
                }
            }
            PermissionKey.CONTACTS -> {
                try {
                    contactsLauncher.launch(Manifest.permission.READ_CONTACTS)
                } catch (_: Exception) {
                    openAppDetailsSettings()
                }
            }
            PermissionKey.CALL_LOG -> {
                try {
                    callLogLauncher.launch(Manifest.permission.READ_CALL_LOG)
                } catch (_: Exception) {
                    openAppDetailsSettings()
                }
            }
            PermissionKey.FILES -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    try {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    } catch (_: Exception) {
                        try {
                            context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                        } catch (_: Exception) {
                            onOpenFileManager()
                        }
                    }
                } else {
                    onOpenFileManager()
                }
            }
            PermissionKey.BATTERY_OPTIMIZATION -> {
                try {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${context.packageName}")
                        )
                    )
                } catch (_: Exception) {
                    try {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    } catch (_: Exception) {
                        openAppDetailsSettings()
                    }
                }
            }
            PermissionKey.DND_ACCESS -> {
                try {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                } catch (_: Exception) {
                    openAppDetailsSettings()
                }
            }
            PermissionKey.FOREGROUND_SERVICES, PermissionKey.LINK_OPENER -> {
                onRefreshPermissions()
                onFeedback("${key.title} is ready and active.")
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        CopuleCard(borderColor = if (allReady) GreenPillBorder else BorderBright.copy(alpha = 0.65f)) {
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
                    PremiumIconBadge(
                        icon = Icons.Rounded.Shield,
                        tint = if (allReady) GreenActive else PinkPrimary,
                        containerColor = if (allReady) GreenPillBg else PinkMutedFill,
                        borderColor = if (allReady) GreenPillBorder else BorderBright.copy(alpha = 0.5f)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Permissions Panel", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        Text(
                            text = if (allReady) "All runtime capabilities active" else "Configure device permissions",
                            style = MaterialTheme.typography.bodySmall,
                            color = RoseMuted
                        )
                    }
                }
                StatusPill(
                    text = "$readyCount / ${PermissionKey.entries.size} Ready",
                    tone = if (allReady) PillTone.GREEN else PillTone.RED
                )
            }

            PremiumProgressBar(
                progress = readyCount.toFloat() / PermissionKey.entries.size.toFloat(),
                fillColors = if (allReady) listOf(GreenActive, GreenActive) else listOf(PinkPrimary, PinkSecondary)
            )

            Text(
                text = "Permissions are optional for connecting—you can connect anytime. Tapping Grant opens the exact Android prompt or CopuleConnect settings screen directly.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )

            if (nextNeeded != null) {
                GradientPinkButton(
                    text = "Grant Next: ${nextNeeded.title}",
                    onClick = { launchGrantFor(nextNeeded) },
                    testTag = "grant_next_permission_btn"
                )
            }
        }

        PremiumSectionHeader(
            title = "Permission Controls",
            trailingText = "${PermissionKey.entries.size} Total"
        )

        PermissionKey.entries.forEach { perm ->
            val granted = permMap[perm.key] == true
            CopuleCard(borderColor = if (granted) GreenPillBorder.copy(alpha = 0.7f) else BorderRose) {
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
                        PremiumIconBadge(
                            icon = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.Shield,
                            size = 40.dp,
                            iconSize = 19.dp,
                            tint = if (granted) GreenActive else PinkPrimary,
                            containerColor = if (granted) GreenPillBg else PinkMutedFill,
                            borderColor = if (granted) GreenPillBorder else BorderRose
                        )
                        Text(
                            text = perm.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    StatusPill(
                        text = if (granted) "Granted" else "Not Granted",
                        tone = if (granted) PillTone.GREEN else PillTone.RED
                    )
                }
                Text(perm.description, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                Text(perm.settingsLocation, style = MaterialTheme.typography.labelMedium, color = PinkPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedRoseButton(
                        text = if (granted) "Granted" else "Grant",
                        borderColor = if (granted) GreenPillBorder else PinkPrimary,
                        contentColor = if (granted) GreenActive else TextPrimary,
                        onClick = { launchGrantFor(perm) },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedRoseButton(
                        text = "Open Settings",
                        onClick = { openAppDetailsSettings() },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
fun DeveloperSupportScreen(
    onOpenUrl: (String) -> Unit,
    onFeedback: (String) -> Unit,
    mySupportTickets: List<SupportTicketRecord> = emptyList(),
    onSubmitSupportTicket: (String, String) -> Unit = { _, _ -> },
    onSubmitSupportTicketWithCategory: ((String, String, String) -> Unit)? = null,
    selectedTicketId: String? = null,
    activeTicketMessages: List<SupportTicketMessageRecord> = emptyList(),
    onSelectTicket: (String?) -> Unit = {},
    onSendTicketReply: (String, String) -> Unit = { _, _ -> },
    onToggleTicketClosed: (String, Boolean) -> Unit = { _, _ -> },
    onOpenSuperAdminLogin: () -> Unit = {}
) {
    var ticketSubject by rememberSaveable { mutableStateOf("") }
    var ticketMessage by rememberSaveable { mutableStateOf("") }
    var ticketCategory by rememberSaveable { mutableStateOf("GENERAL") }
    var replyDraft by rememberSaveable(selectedTicketId) { mutableStateOf("") }
    val context = LocalContext.current
    val whatsappDisplay = context.getString(R.string.developer_whatsapp)
    val whatsappUrl = context.getString(R.string.developer_whatsapp_url)
    val facebookUrl = context.getString(R.string.developer_facebook_url)
    val instagramUrl = context.getString(R.string.developer_instagram_url)
    val emailAddress = context.getString(R.string.developer_email)
    val phoneNumber = context.getString(R.string.developer_phone)

    fun openEmailClient() {
        try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$emailAddress")).apply {
                putExtra(Intent.EXTRA_SUBJECT, "CopuleConnect Support")
            }
            context.startActivity(Intent.createChooser(intent, "Send Email via Gmail"))
        } catch (_: Exception) {
            onFeedback("No email app found for $emailAddress.")
        }
    }

    fun openDialer() {
        try {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phoneNumber"))
            context.startActivity(intent)
        } catch (_: Exception) {
            onFeedback("Unable to open phone dialer for $phoneNumber.")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        PremiumHeroBannerCard {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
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
                            icon = Icons.Rounded.SupportAgent,
                            size = 46.dp,
                            iconSize = 24.dp,
                            tint = Color.White,
                            containerColor = PinkPrimary.copy(alpha = 0.28f),
                            borderColor = Color.White.copy(alpha = 0.28f)
                        )
                        Column {
                            Text("Developer Support", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                            Text("CopuleConnect • v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                    }
                    StatusPill(text = "Fast Reply", tone = PillTone.GREEN)
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = BgSurface.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, PinkPrimary.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PremiumIconBadge(
                            icon = Icons.Rounded.Bolt,
                            size = 40.dp,
                            iconSize = 20.dp,
                            tint = AmberGold,
                            containerColor = AmberBg,
                            borderColor = AmberBorder
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "For Fast Reply, Contact on WhatsApp",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = PinkPrimary
                            )
                            Text(
                                text = "Message us on WhatsApp ($whatsappDisplay) for the quickest support & Admin account assistance.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                        }
                    }
                }

                GradientPinkButton(
                    text = "Contact Developer on WhatsApp",
                    icon = Icons.AutoMirrored.Rounded.Chat,
                    onClick = { onOpenUrl(whatsappUrl) },
                    testTag = "contact_developer_whatsapp_btn"
                )
            }
        }

        PremiumSectionHeader(
            title = "Direct Contact Channels",
            trailingText = "Tap to open"
        )

        CopuleCard {
            Text(
                text = "Reach out directly using any verified support channel below.",
                style = MaterialTheme.typography.bodyMedium,
                color = RoseMuted
            )

            DeveloperContactRow(
                icon = Icons.AutoMirrored.Rounded.Chat,
                title = "WhatsApp (Fastest Reply)",
                value = whatsappDisplay,
                highlight = true,
                onClick = { onOpenUrl(whatsappUrl) },
                testTag = "dev_contact_whatsapp_row"
            )
            DeveloperContactRow(
                icon = Icons.Rounded.Public,
                title = "Facebook",
                value = "facebook.com/sandip.biswas.9991",
                onClick = { onOpenUrl(facebookUrl) },
                testTag = "dev_contact_facebook_row"
            )
            DeveloperContactRow(
                icon = Icons.Rounded.CameraAlt,
                title = "Instagram",
                value = "instagram.com/sandpbisws",
                onClick = { onOpenUrl(instagramUrl) },
                testTag = "dev_contact_instagram_row"
            )
            DeveloperContactRow(
                icon = Icons.Rounded.Email,
                title = "Gmail",
                value = emailAddress,
                onClick = ::openEmailClient,
                testTag = "dev_contact_gmail_row"
            )
            DeveloperContactRow(
                icon = Icons.Rounded.Call,
                title = "Call",
                value = phoneNumber,
                onClick = ::openDialer,
                testTag = "dev_contact_call_row"
            )
        }

        CopuleCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("In-App Support Ticket", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                StatusPill(text = "${mySupportTickets.size} Tickets", tone = PillTone.ROSE, showDot = false)
            }
            Text(
                text = "Submit a direct support ticket or bug report. Replies from Super Admin appear right below.",
                style = MaterialTheme.typography.bodySmall,
                color = RoseMuted
            )
            CopuleTextField(
                value = ticketSubject,
                onValueChange = { ticketSubject = it },
                label = "Subject",
                placeholder = "e.g., Payment approval or sync help",
                testTag = "support_ticket_subject_input"
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("GENERAL", "PAYMENT", "ACCOUNT", "BUG_REPORT").forEach { cat ->
                    CopuleFilterChip(
                        selected = ticketCategory == cat,
                        onClick = { ticketCategory = cat },
                        label = cat.replace('_', ' ')
                    )
                }
            }
            CopuleTextField(
                value = ticketMessage,
                onValueChange = { ticketMessage = it },
                label = "Message",
                singleLine = false,
                testTag = "support_ticket_message_input"
            )
            GradientPinkButton(
                text = "Submit Support Ticket",
                enabled = ticketSubject.isNotBlank() && ticketMessage.isNotBlank(),
                onClick = {
                    val catHandler = onSubmitSupportTicketWithCategory
                    if (catHandler != null) {
                        catHandler(ticketSubject, ticketMessage, ticketCategory)
                    } else {
                        onSubmitSupportTicket(ticketSubject, ticketMessage)
                    }
                    ticketSubject = ""
                    ticketMessage = ""
                },
                testTag = "submit_support_ticket_btn"
            )
            if (mySupportTickets.isNotEmpty()) {
                HorizontalDivider(color = DividerWine)
                mySupportTickets.take(15).forEach { ticket ->
                    val statusTone = when (ticket.status.uppercase()) {
                        "RESOLVED" -> PillTone.GREEN
                        "IN_PROGRESS" -> PillTone.AMBER
                        "CLOSED" -> PillTone.RED
                        else -> PillTone.ROSE
                    }
                    val isExpanded = selectedTicketId == ticket.id
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = BgSurfaceElevated,
                        border = BorderStroke(1.dp, if (isExpanded) PinkPrimary else BorderRose),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectTicket(if (isExpanded) null else ticket.id) }
                            .testTag("support_ticket_card_${ticket.id}")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(ticket.subject, style = MaterialTheme.typography.titleSmall, color = TextPrimary, modifier = Modifier.weight(1f))
                                StatusPill(text = ticket.status, tone = statusTone)
                            }
                            Text(
                                text = "${ticket.category} • Tap to ${if (isExpanded) "hide thread" else "open 2-way chat"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = RoseMuted
                            )
                            Text(ticket.message, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            if (ticket.expiresAtMillis > 0L) {
                                Text(
                                    text = "24h Retention Ends: ${formatShortDateTime(ticket.expiresAtMillis)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberGold
                                )
                            }
                            if (ticket.adminReply.isNotBlank() && !isExpanded) {
                                Text(
                                    text = "Admin Reply: ${ticket.adminReply}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = GreenActive
                                )
                            }

                            if (isExpanded) {
                                HorizontalDivider(color = DividerWine)
                                if (activeTicketMessages.isEmpty()) {
                                    Text(
                                        text = "Conversation active. Replies from Super Admin appear live here.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = RoseMuted
                                    )
                                } else {
                                    activeTicketMessages.forEach { msg ->
                                        val isAdmin = msg.senderRole == "SUPER_ADMIN"
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (isAdmin) GreenPillBg else PinkMutedFill,
                                            border = BorderStroke(1.dp, if (isAdmin) GreenPillBorder else BorderRose),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = if (isAdmin) "Super Admin Support" else msg.senderName.ifBlank { "You" },
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = if (isAdmin) GreenActive else PinkPrimary
                                                )
                                                Text(msg.text, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                                            }
                                        }
                                    }
                                }

                                CopuleTextField(
                                    value = replyDraft,
                                    onValueChange = { replyDraft = it },
                                    label = "Reply to Super Admin",
                                    placeholder = "Write follow-up message...",
                                    singleLine = false,
                                    testTag = "support_ticket_reply_input"
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    GradientPinkButton(
                                        text = "Send Reply",
                                        enabled = replyDraft.isNotBlank(),
                                        onClick = {
                                            onSendTicketReply(ticket.id, replyDraft)
                                            replyDraft = ""
                                        },
                                        modifier = Modifier.weight(1f),
                                        testTag = "support_ticket_send_reply_btn"
                                    )
                                    val isClosed = ticket.status.uppercase() in setOf("CLOSED", "RESOLVED")
                                    OutlinedRoseButton(
                                        text = if (isClosed) "Reopen" else "Close",
                                        onClick = { onToggleTicketClosed(ticket.id, isClosed) },
                                        modifier = Modifier.weight(0.75f),
                                        testTag = "support_ticket_toggle_close_btn"
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        CopuleCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("System Administration", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                StatusPill(text = "Key Login", tone = PillTone.ROSE, showDot = false)
            }
            Text(
                text = "Authorized Super Admin operators can unlock the administration suite using a verified KeyAuth License Key.",
                style = MaterialTheme.typography.bodySmall,
                color = RoseMuted
            )
            OutlinedRoseButton(
                text = "Super Admin Login",
                icon = Icons.Rounded.AdminPanelSettings,
                onClick = onOpenSuperAdminLogin,
                modifier = Modifier.fillMaxWidth(),
                testTag = "developer_super_admin_login_btn"
            )
        }
    }
}

@Composable
private fun DeveloperContactRow(
    icon: ImageVector,
    title: String,
    value: String,
    highlight: Boolean = false,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (highlight) PinkMutedFill.copy(alpha = 0.72f) else BgSurfaceElevated,
        border = BorderStroke(1.dp, if (highlight) PinkPrimary else BorderRose),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PremiumIconBadge(
                icon = icon,
                contentDescription = title,
                size = 40.dp,
                iconSize = 20.dp,
                tint = PinkPrimary,
                containerColor = if (highlight) PinkPrimary.copy(alpha = 0.22f) else PinkMutedFill
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = if (highlight) FontWeight.Bold else FontWeight.SemiBold
                    ),
                    color = if (highlight) PinkPrimary else TextPrimary
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (highlight) TextPrimary else TextSecondary
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = "Open $title",
                tint = if (highlight) PinkPrimary else RoseMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
fun AdminLoginScreen(
    myProfile: UserProfile?,
    adminUnlocked: Boolean,
    adminKeyAuthUsername: String? = null,
    isBusy: Boolean,
    onOpenDeveloperSupport: () -> Unit,
    onSetupOrLoginAdmin: (String, String) -> Unit,
    onLockAdmin: () -> Unit,
    onTripleFingerSuperAdmin: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        AdminLoginCard(
            myProfile = myProfile,
            adminUnlocked = adminUnlocked,
            adminKeyAuthUsername = adminKeyAuthUsername,
            isBusy = isBusy,
            secondaryButtonLabel = "Open Developer Panel",
            onSecondaryClick = onOpenDeveloperSupport,
            onSetupOrLoginAdmin = onSetupOrLoginAdmin,
            onLockAdmin = onLockAdmin,
            onTripleFingerSuperAdmin = onTripleFingerSuperAdmin
        )
    }
}

@Composable
private fun AdminLoginCard(
    myProfile: UserProfile?,
    adminUnlocked: Boolean,
    adminKeyAuthUsername: String?,
    isBusy: Boolean,
    secondaryButtonLabel: String,
    onSecondaryClick: () -> Unit,
    onSetupOrLoginAdmin: (String, String) -> Unit,
    onLockAdmin: () -> Unit,
    onTripleFingerSuperAdmin: () -> Unit = {}
) {
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(adminUnlocked) {
        if (adminUnlocked) {
            username = ""
            password = ""
        }
    }

    CopuleCard(
        borderColor = if (adminUnlocked) GreenPillBorder else BorderRose,
        modifier = Modifier
            .tripleFingerDoubleTapGesture(onTripleFingerSuperAdmin)
            .testTag("admin_login_card")
    ) {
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
                PremiumIconBadge(
                    icon = Icons.Rounded.AdminPanelSettings,
                    tint = if (adminUnlocked) GreenActive else PinkPrimary,
                    containerColor = if (adminUnlocked) GreenPillBg else PinkMutedFill,
                    borderColor = if (adminUnlocked) GreenPillBorder else BorderRose
                )
                Text("KeyAuth Admin Login", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            }
            StatusPill(
                text = if (adminUnlocked) "Unlocked" else "Locked",
                tone = if (adminUnlocked) PillTone.GREEN else PillTone.RED
            )
        }

        Text(
            text = "KeyAuth Admin unlocks all Code Sharer Mode panels and unlimited connections while CopuleConnect stays open. It automatically logs out when you leave the app.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )

        if (adminUnlocked) {
            InfoKeyValueRow("Admin User", adminKeyAuthUsername ?: "Admin")
            InfoKeyValueRow("Access Level", "KeyAuth Verified • Unlimited Connections", valueColor = GreenActive)
            InfoKeyValueRow("Daily Admin Logins", "${myProfile?.dailyAdminLoginsCount ?: 0} / 2")
            OutlinedRoseButton(
                text = "Lock Admin Session",
                icon = Icons.Rounded.Lock,
                onClick = onLockAdmin,
                modifier = Modifier.fillMaxWidth(),
                testTag = "admin_lock_now_btn"
            )
        } else {
            CopuleTextField(
                value = username,
                onValueChange = { username = it },
                label = "KeyAuth Username",
                testTag = "admin_username_input"
            )

            CopuleTextField(
                value = password,
                onValueChange = { password = it },
                label = "KeyAuth Password",
                visualTransformation = PasswordVisualTransformation(),
                testTag = "admin_password_input"
            )

            GradientPinkButton(
                text = if (isBusy) "Verifying KeyAuth..." else "Login Admin",
                enabled = !isBusy && username.isNotBlank() && password.isNotBlank(),
                onClick = { onSetupOrLoginAdmin(username, password) },
                testTag = "admin_login_submit_btn"
            )

            HorizontalDivider(color = DividerWine)

            Text("Don't have any account?", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Text(
                text = "Contact the developer from the Developer Panel to get your KeyAuth Admin username and password.",
                style = MaterialTheme.typography.bodyMedium,
                color = RoseMuted
            )

            OutlinedRoseButton(
                text = secondaryButtonLabel,
                icon = Icons.Rounded.Info,
                onClick = onSecondaryClick,
                modifier = Modifier.fillMaxWidth(),
                testTag = "admin_secondary_dev_btn"
            )
        }
    }
}

private fun formatSignInMethodLabel(raw: String?): String {
    val value = raw?.trim().orEmpty()
    return when {
        value.equals("google.com", ignoreCase = true) || value.contains("google", ignoreCase = true) -> "Google"
        value.equals("password", ignoreCase = true) || value.contains("email", ignoreCase = true) -> "Password"
        value.isBlank() -> "Synced"
        else -> value
    }
}

@Composable
fun AccountAndSettingsScreen(
    myProfile: UserProfile?,
    profileSyncError: String? = null,
    connections: List<PartnerConnection>,
    userEmail: String?,
    openRewardsByDefault: Boolean = false,
    claimingRewardKey: String? = null,
    pendingUsageBuffer: PendingUsageBuffer = PendingUsageBuffer(),
    onRetryProfile: () -> Unit = {},
    onClaimStarter: () -> Unit,
    onClaimWelcome: () -> Unit,
    onClaimNewConnection: () -> Unit,
    onClaimConnectPartner: () -> Unit,
    onClaimDailyFileManager: () -> Unit = {},
    onClaimDailyRingSessions: () -> Unit = {},
    onClaimDailyAdminLogins: () -> Unit = {},
    onClaimDailyAppUse: () -> Unit = {},
    onClaimDailyMessage: () -> Unit = {},
    onFeedback: (String) -> Unit,
    onSignOut: () -> Unit,
    dynamicPackages: List<DynamicSubscriptionPackage> = emptyList(),
    myPaymentRequests: List<PaymentRequestRecord> = emptyList(),
    onSubmitPaymentRequest: (SubscriptionTier, String, String, String) -> Unit = { _, _, _, _ -> },
    appSettings: ApplicationSettingsConfig = ApplicationSettingsConfig(),
    appBanners: List<AppBannerRecord> = emptyList(),
    mySubscriptions: List<UserSubscriptionRecord> = emptyList(),
    onOpenUrl: (String) -> Unit = {}
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var expandedSection by rememberSaveable(openRewardsByDefault) {
        mutableStateOf<Int?>(if (openRewardsByDefault) 1 else null)
    } // null = both collapsed, 0 = Subscription, 1 = Free Rewards
    var paymentTier by remember { mutableStateOf<SubscriptionTier?>(null) }
    var paymentMethod by rememberSaveable { mutableStateOf("bKash") }
    var paymentTrxRef by rememberSaveable { mutableStateOf("") }
    var paymentPhone by rememberSaveable { mutableStateOf("") }

    val activeLp = myProfile?.hasActiveLovePoints() == true
    val coins = myProfile?.lovePoints ?: 0
    val progress = (coins.toFloat() / 60f).coerceIn(0f, 1f)
    val starterClaimed = myProfile?.starterClaimed == true
    val todayDayKey = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) }
    val isSameDailyDay = myProfile == null || myProfile.dailyResetDay.isBlank() || myProfile.dailyResetDay == todayDayKey
    val bufferValid = pendingUsageBuffer.dayKey == todayDayKey
    val bufApp = if (bufferValid) pendingUsageBuffer.appDeltaSec else 0
    val bufFile = if (bufferValid) pendingUsageBuffer.fileDeltaSec else 0
    val bufMsg = if (bufferValid) pendingUsageBuffer.msgDeltaSec else 0
    val dailyFileSeconds = (if (isSameDailyDay) (myProfile?.dailyFileManagerSeconds ?: 0) else 0) + bufFile
    val dailyFileClaimed = isSameDailyDay && (myProfile?.dailyFileManagerClaimed == true)
    val dailyRingCount = if (isSameDailyDay) (myProfile?.dailyRingSessionsCount ?: 0) else 0
    val dailyRingClaimed = isSameDailyDay && (myProfile?.dailyRingSessionsClaimed == true)
    val dailyAdminCount = if (isSameDailyDay) (myProfile?.dailyAdminLoginsCount ?: 0) else 0
    val dailyAdminClaimed = isSameDailyDay && (myProfile?.dailyAdminLoginsClaimed == true)
    val dailyAppSeconds = (if (isSameDailyDay) (myProfile?.dailyAppUseSeconds ?: 0) else 0) + bufApp
    val dailyAppClaimed = isSameDailyDay && (myProfile?.dailyAppUseClaimed == true)
    val dailyMsgSeconds = (if (isSameDailyDay) (myProfile?.dailyMessageSeconds ?: 0) else 0) + bufMsg
    val dailyMsgClaimed = isSameDailyDay && (myProfile?.dailyMessageClaimed == true)

    val effectivePackages = remember(dynamicPackages) {
        if (dynamicPackages.isEmpty()) {
            SUBSCRIPTION_TIERS
        } else {
            dynamicPackages.filter { it.active }.map { pkg ->
                SubscriptionTier(
                    name = pkg.name,
                    durationLabel = pkg.durationLabel,
                    lovePoints = pkg.lovePoints,
                    priceText = pkg.priceText,
                    fileManagerIncluded = pkg.fileManagerIncluded,
                    adminLoginsLabel = pkg.adminLoginsLabel,
                    goldAccent = pkg.goldAccent
                )
            }.ifEmpty { SUBSCRIPTION_TIERS }
        }
    }

    val activePaymentTier = paymentTier
    if (activePaymentTier != null) {
        val receiverNumber = if (paymentMethod == "Nagad") {
            appSettings.nagadNumber.ifBlank { "01581832906" }
        } else {
            appSettings.bkashNumber.ifBlank { "01581832906" }
        }
        AlertDialog(
            onDismissRequest = { paymentTier = null },
            containerColor = BgSurfaceElevated,
            titleContentColor = TextPrimary,
            textContentColor = TextPrimary,
            shape = RoundedCornerShape(22.dp),
            title = {
                Text("Submit Payment • ${activePaymentTier.name}", style = MaterialTheme.typography.titleLarge)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${activePaymentTier.durationLabel} • ${activePaymentTier.lovePoints} Love Points • ${activePaymentTier.priceText}",
                        style = MaterialTheme.typography.bodySmall,
                        color = PinkPrimary
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("bKash", "Nagad").forEach { method ->
                            CopuleFilterChip(
                                selected = paymentMethod == method,
                                onClick = { paymentMethod = method },
                                label = method,
                                modifier = Modifier.testTag("payment_method_chip_${method.lowercase()}")
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = BgSurface,
                        border = BorderStroke(1.dp, BorderBright),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                clipboard.setText(AnnotatedString(receiverNumber))
                                onFeedback("$paymentMethod number $receiverNumber copied!")
                            }
                            .testTag("payment_receiver_copy_box")
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "$paymentMethod Send Money Number",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RoseMuted
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy Receiver Number",
                                    tint = PinkPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = receiverNumber,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = MonoCodeFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = GreenActive
                            )
                            Text(
                                text = "ONLY SEND MONEY ACCEPTED",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = RedAlert
                            )
                            if (appSettings.paymentInstructions.isNotBlank()) {
                                Text(
                                    text = appSettings.paymentInstructions,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                    CopuleTextField(
                        value = paymentTrxRef,
                        onValueChange = { paymentTrxRef = it },
                        label = "Transaction ID (TrxID)",
                        placeholder = "e.g., BKH82910XY",
                        testTag = "payment_trx_input"
                    )
                    CopuleTextField(
                        value = paymentPhone,
                        onValueChange = { paymentPhone = it },
                        label = "Sender $paymentMethod Number",
                        placeholder = "01XXXXXXXXX",
                        testTag = "payment_phone_input"
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSubmitPaymentRequest(activePaymentTier, paymentMethod, paymentTrxRef, paymentPhone)
                        paymentTier = null
                        paymentTrxRef = ""
                        paymentPhone = ""
                    },
                    enabled = paymentTrxRef.isNotBlank(),
                    modifier = Modifier.testTag("submit_payment_request_btn")
                ) {
                    Text("Submit", color = PinkPrimary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { paymentTier = null }) {
                    Text("Cancel", color = RoseMuted)
                }
            }
        )
    }

    val uidNumberText = myProfile?.uidNumber?.toString() ?: "Allocating..."
    val resolvedEmail = (userEmail ?: myProfile?.email.orEmpty()).ifBlank { "—" }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Signature Reference Design 1 Wavy Magenta Aurora Profile Card + Permanent Numeric UID
        PremiumHeroBannerCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    PremiumAvatarCircle(
                        size = 68.dp,
                        showOnlineDot = true,
                        isOnline = activeLp,
                        contentDescription = myProfile?.displayName ?: "Account Avatar"
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = myProfile?.displayName?.ifBlank { "CopuleConnect User" } ?: "Syncing...",
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 23.sp
                                ),
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            StatusPill(
                                text = if (activeLp) "Active" else "Locked",
                                tone = if (activeLp) PillTone.GREEN else PillTone.RED
                            )
                        }
                        Text(
                            text = "$coins Love Points",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                            color = TextPrimary.copy(alpha = 0.92f)
                        )
                        Text(
                            text = myProfile?.remainingDaysAndHours() ?: "Expired (0 days)",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary.copy(alpha = 0.9f)
                        )
                    }
                }

                // Permanent Numeric UID Copy Row
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = BgSurface.copy(alpha = 0.78f),
                    border = BorderStroke(1.dp, BorderRose),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = myProfile?.uidNumber != null) {
                            myProfile?.uidNumber?.toString()?.let { uidStr ->
                                clipboard.setText(AnnotatedString(uidStr))
                                onFeedback("Permanent UID #$uidStr copied to clipboard.")
                            }
                        }
                        .testTag("account_uid_copy_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Badge, contentDescription = null, tint = PinkPrimary, modifier = Modifier.size(18.dp))
                            Text("Account UID", style = MaterialTheme.typography.labelMedium, color = RoseMuted)
                            Text(
                                text = if (myProfile?.uidNumber != null) "#$uidNumberText" else uidNumberText,
                                style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoCodeFamily, fontWeight = FontWeight.Bold),
                                color = PinkPrimary,
                                modifier = Modifier.testTag("account_uid_value_text")
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy Numeric UID",
                            tint = PinkPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                if (myProfile == null) {
                    if (!profileSyncError.isNullOrBlank()) {
                        Text(
                            text = profileSyncError,
                            style = MaterialTheme.typography.bodySmall,
                            color = PinkPrimary
                        )
                    }
                    OutlinedRoseButton(
                        text = "Retry Loading Account Info",
                        icon = Icons.Rounded.Refresh,
                        borderColor = PinkPrimary,
                        contentColor = TextPrimary,
                        onClick = onRetryProfile,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "account_retry_sync_btn"
                    )
                }
            }
        }

        // 2. Separate Validity / Expires Progress Card (Reference Design 1)
        CopuleCard {
            Text(
                text = "Expires: ${formatShortDateTime(myProfile?.lovePointsExpiresAtMillis ?: 0L)} (30 Love Points = 1 Day)",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            PremiumProgressBar(
                progress = progress,
                height = 8.dp
            )
        }

        // 3. 3-Column Info Tiles (Copyable Email, Sign-In Method, Device Name)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PremiumInfoTile(
                icon = Icons.Rounded.Email,
                label = "Email (Tap Copy)",
                value = resolvedEmail,
                iconTint = PinkPrimary,
                iconBgColor = PinkMutedFill,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(enabled = resolvedEmail != "—") {
                        clipboard.setText(AnnotatedString(resolvedEmail))
                        onFeedback("Email copied to clipboard.")
                    }
                    .testTag("account_email_copy_tile")
            )
            PremiumInfoTile(
                icon = Icons.Rounded.Key,
                label = "Sign-In\nMethod",
                value = formatSignInMethodLabel(myProfile?.signInMethod),
                iconTint = PinkPrimary,
                iconBgColor = PinkMutedFill,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            PremiumInfoTile(
                icon = Icons.Rounded.Smartphone,
                label = "Device Name",
                value = myProfile?.deviceName?.ifBlank { Build.MODEL } ?: Build.MODEL,
                iconTint = TextPrimary,
                iconBgColor = BgSurfaceElevated,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }

        // 4. Permanent Account Session Security Shield Banner
        CopuleCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                PremiumIconBadge(
                    icon = Icons.Rounded.VerifiedUser,
                    contentDescription = "Permanent Session",
                    size = 42.dp,
                    iconSize = 21.dp,
                    tint = GreenActive,
                    containerColor = GreenPillBg,
                    borderColor = GreenPillBorder
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Permanent account session",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = TextPrimary
                    )
                    Text(
                        text = "active across restarts and updates.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        // 5. Full-Pill Glowing Pink Sign Out Button (Reference Design 1)
        GradientPinkButton(
            text = "Sign Out",
            icon = Icons.AutoMirrored.Rounded.Logout,
            onClick = onSignOut,
            testTag = "account_sign_out_btn"
        )

        // 6. 2-Column Feature Cards: Subscription & Free Rewards (Initially Collapsed, Toggle on Tap)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FeatureChoiceCard(
                icon = Icons.Rounded.WorkspacePremium,
                iconTint = AmberGold,
                iconBgColor = AmberBg,
                iconBorderColor = AmberBorder,
                title = "Subscription",
                subtitle = "Premium Plan",
                ctaText = if (expandedSection == 0) "Hide Details" else "View Details",
                selected = expandedSection == 0,
                onClick = { expandedSection = if (expandedSection == 0) null else 0 },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                testTag = "subscription_tab_btn"
            )
            FeatureChoiceCard(
                icon = Icons.Rounded.CardGiftcard,
                iconTint = PinkPrimary,
                iconBgColor = PinkMutedFill,
                iconBorderColor = BorderBright.copy(alpha = 0.6f),
                title = "Free Rewards",
                subtitle = if (starterClaimed) "Starter Claimed" else "+60 Love Points",
                ctaText = if (expandedSection == 1) "Hide Rewards" else if (starterClaimed) "Open Rewards" else "Claim Now",
                selected = expandedSection == 1,
                onClick = { expandedSection = if (expandedSection == 1) null else 1 },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                testTag = "free_rewards_tab_btn"
            )
        }

        // 7. Expanded Subscription Section (Hidden when collapsed)
        AnimatedVisibility(
            visible = expandedSection == 0,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            val subscriptionBanners = remember(appBanners) {
                val now = System.currentTimeMillis()
                appBanners.filter {
                    it.placement == "SUBSCRIPTION_BANNER" && it.isCurrentlyVisible(now)
                }.sortedBy { it.priority }
            }
            Column(
                modifier = Modifier.testTag("subscription_expanded_content"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                subscriptionBanners.forEach { banner ->
                    CopuleCard(borderColor = AmberBorder) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = banner.title.ifBlank { "Special Offer" },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = AmberGold,
                                modifier = Modifier.weight(1f)
                            )
                            if (banner.badgeText.isNotBlank()) {
                                StatusPill(text = banner.badgeText, tone = PillTone.AMBER, showDot = false)
                            }
                        }
                        if (banner.message.isNotBlank()) {
                            Text(banner.message, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                        }
                        if (banner.ctaText.isNotBlank() && banner.ctaUrl.isNotBlank()) {
                            OutlinedRoseButton(
                                text = banner.ctaText,
                                onClick = { onOpenUrl(banner.ctaUrl) },
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "subscription_banner_cta_${banner.id}"
                            )
                        }
                    }
                }

                val activeSub = mySubscriptions.firstOrNull { it.status == "ACTIVE" && it.expiresAtMillis > System.currentTimeMillis() }
                if (activeSub != null) {
                    CopuleCard(borderColor = GreenPillBorder) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Active Membership", style = MaterialTheme.typography.titleMedium, color = GreenActive)
                            StatusPill(text = activeSub.tierName, tone = PillTone.GREEN)
                        }
                        Text(
                            text = "Valid until ${formatShortDateTime(activeSub.expiresAtMillis)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }

                CopuleCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Love Points Memberships", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        StatusPill(text = "bKash / Nagad", tone = PillTone.AMBER)
                    }
                    Text(
                        text = "Select any membership package and complete Send Money via bKash or Nagad (${appSettings.paymentInstructions}).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }

                effectivePackages.forEach { tier ->
                    val accent = if (tier.goldAccent) AmberGold else PinkPrimary
                    CopuleCard(borderColor = if (tier.goldAccent) AmberBorder else BorderRose) {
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
                                PremiumIconBadge(
                                    icon = if (tier.goldAccent) Icons.Rounded.WorkspacePremium else Icons.Rounded.Star,
                                    size = 44.dp,
                                    iconSize = 22.dp,
                                    tint = accent,
                                    containerColor = if (tier.goldAccent) AmberBg else PinkMutedFill,
                                    borderColor = if (tier.goldAccent) AmberBorder else BorderRose
                                )
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(tier.name, style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                                        StatusPill(text = tier.durationLabel, tone = PillTone.ROSE, showDot = false)
                                    }
                                    Text(
                                        text = "${tier.lovePoints} Love Points",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = RoseMuted
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = BgSurfaceElevated,
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.7f))
                            ) {
                                Text(
                                    text = tier.priceText,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusPill(
                                text = if (tier.fileManagerIncluded) "File Manager: Included" else "No File Manager",
                                tone = if (tier.fileManagerIncluded) PillTone.GREEN else PillTone.ROSE
                            )
                            StatusPill(
                                text = tier.adminLoginsLabel,
                                tone = PillTone.ROSE
                            )
                        }

                        GradientPinkButton(
                            text = "Request ${tier.name} • ${tier.priceText}",
                            icon = Icons.Rounded.Payments,
                            onClick = { paymentTier = tier },
                            testTag = "request_tier_btn_${tier.name}"
                        )
                    }
                }

                if (myPaymentRequests.isNotEmpty()) {
                    CopuleCard {
                        Text("Your Payment Requests", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        myPaymentRequests.take(10).forEach { req ->
                            val tone = when (req.status.uppercase()) {
                                "APPROVED" -> PillTone.GREEN
                                "REJECTED" -> PillTone.RED
                                else -> PillTone.AMBER
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = BgSurfaceElevated,
                                border = BorderStroke(1.dp, BorderRose),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("${req.tierName} • ${req.paymentMethod}", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                                        StatusPill(text = req.status, tone = tone)
                                    }
                                    Text("TrxID: ${req.transactionRef} • +${req.lovePoints} LP", style = MaterialTheme.typography.bodySmall, color = RoseMuted)
                                    if (req.adminNote.isNotBlank()) {
                                        Text("Note: ${req.adminNote}", style = MaterialTheme.typography.labelSmall, color = PinkPrimary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 8. Expanded Free Rewards Section (Hidden when collapsed)
        AnimatedVisibility(
            visible = expandedSection == 1,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier.testTag("free_rewards_expanded_content"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CopuleCard(borderColor = if (starterClaimed) GreenPillBorder else PinkPrimary.copy(alpha = 0.75f)) {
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
                            PremiumIconBadge(
                                icon = Icons.Rounded.Favorite,
                                size = 44.dp,
                                iconSize = 21.dp,
                                tint = if (starterClaimed) GreenActive else PinkPrimary,
                                containerColor = if (starterClaimed) GreenPillBg else PinkMutedFill,
                                borderColor = if (starterClaimed) GreenPillBorder else BorderRose
                            )
                            Column {
                                Text("First Account Starter", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                Text("2 Days Free • +60 Love Points", style = MaterialTheme.typography.labelMedium, color = RoseMuted)
                            }
                        }
                        StatusPill(
                            text = if (starterClaimed) "Claimed" else "+60 Love Points",
                            tone = if (starterClaimed) PillTone.GREEN else PillTone.ROSE
                        )
                    }
                    if (starterClaimed) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = GreenActive, modifier = Modifier.size(18.dp))
                            Text("Starter 2-day bonus already added to your account.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                        }
                    } else {
                        val starterBusy = claimingRewardKey == "starterClaimed"
                        GradientPinkButton(
                            text = if (starterBusy) "Claiming..." else "Claim 2 Days Free (+60 Love Points)",
                            enabled = claimingRewardKey == null,
                            onClick = onClaimStarter,
                            testTag = "claim_starter_btn"
                        )
                    }
                }

                PremiumSectionHeader(
                    title = "Daily Tasks",
                    trailingText = "(Resets Every Day)"
                )
                DailyTaskCard(
                    icon = Icons.Rounded.FolderOpen,
                    title = "File Manager (5m)",
                    subtitle = "Keep File Manager open for 5 minutes today",
                    rewardBadge = "+5",
                    progressText = "${dailyFileSeconds / 60}m ${dailyFileSeconds % 60}s / 5m",
                    fraction = (dailyFileSeconds.toFloat() / 300f),
                    completed = dailyFileSeconds >= 300,
                    claimed = dailyFileClaimed,
                    isClaiming = claimingRewardKey == "dailyFileManagerClaimed",
                    anyClaimBusy = claimingRewardKey != null,
                    onClaim = onClaimDailyFileManager,
                    testTag = "claim_daily_file_manager_btn"
                )
                DailyTaskCard(
                    icon = Icons.Rounded.NotificationsActive,
                    title = "Ring Partner (10x >2m)",
                    subtitle = "Complete 10 Ring Partner sessions",
                    rewardBadge = "+10",
                    progressText = "$dailyRingCount / 10 rings",
                    fraction = (dailyRingCount.toFloat() / 10f),
                    completed = dailyRingCount >= 10,
                    claimed = dailyRingClaimed,
                    isClaiming = claimingRewardKey == "dailyRingSessionsClaimed",
                    anyClaimBusy = claimingRewardKey != null,
                    onClaim = onClaimDailyRingSessions,
                    testTag = "claim_daily_ring_btn"
                )
                DailyTaskCard(
                    icon = Icons.Rounded.AdminPanelSettings,
                    title = "Login Admin (2x)",
                    subtitle = "Verify Admin Login twice today",
                    rewardBadge = "+10",
                    progressText = "$dailyAdminCount / 2 logins",
                    fraction = (dailyAdminCount.toFloat() / 2f),
                    completed = dailyAdminCount >= 2,
                    claimed = dailyAdminClaimed,
                    isClaiming = claimingRewardKey == "dailyAdminLoginsClaimed",
                    anyClaimBusy = claimingRewardKey != null,
                    onClaim = onClaimDailyAdminLogins,
                    testTag = "claim_daily_admin_btn"
                )
                DailyTaskCard(
                    icon = Icons.Rounded.Schedule,
                    title = "Use App (>2h)",
                    subtitle = "Keep using CopuleConnect for 2+ hours today",
                    rewardBadge = "+20",
                    progressText = "${dailyAppSeconds / 60}m ${dailyAppSeconds % 60}s / 120m",
                    fraction = (dailyAppSeconds.toFloat() / 7200f),
                    completed = dailyAppSeconds >= 7200,
                    claimed = dailyAppClaimed,
                    isClaiming = claimingRewardKey == "dailyAppUseClaimed",
                    anyClaimBusy = claimingRewardKey != null,
                    onClaim = onClaimDailyAppUse,
                    testTag = "claim_daily_app_use_btn"
                )
                DailyTaskCard(
                    icon = Icons.AutoMirrored.Rounded.Chat,
                    title = "Use Message (>1h)",
                    subtitle = "Spend 1+ hour in Messages today",
                    rewardBadge = "+10",
                    progressText = "${dailyMsgSeconds / 60}m ${dailyMsgSeconds % 60}s / 60m",
                    fraction = (dailyMsgSeconds.toFloat() / 3600f),
                    completed = dailyMsgSeconds >= 3600,
                    claimed = dailyMsgClaimed,
                    isClaiming = claimingRewardKey == "dailyMessageClaimed",
                    anyClaimBusy = claimingRewardKey != null,
                    onClaim = onClaimDailyMessage,
                    testTag = "claim_daily_message_btn"
                )

                Spacer(Modifier.height(2.dp))
                PremiumSectionHeader(
                    title = "One-Time Milestones",
                    trailingText = "Unlock once"
                )

                val hasAnyConn = connections.isNotEmpty()
                val hasActiveConn = connections.any { it.isActive() }

                MilestoneCard(
                    title = "New Connection",
                    subtitle = "Connect with a partner using a connection code",
                    reward = "+30 Love Points",
                    unlocked = hasAnyConn,
                    claimed = myProfile?.newConnectionMilestoneClaimed == true,
                    isClaiming = claimingRewardKey == "newConnectionMilestoneClaimed",
                    anyClaimBusy = claimingRewardKey != null,
                    onClaim = onClaimNewConnection,
                    testTag = "claim_new_connection_btn"
                )
                MilestoneCard(
                    title = "Connect Partner",
                    subtitle = "Maintain an active paired partner link",
                    reward = "+10 Love Points",
                    unlocked = hasActiveConn,
                    claimed = myProfile?.connectPartnerMilestoneClaimed == true,
                    isClaiming = claimingRewardKey == "connectPartnerMilestoneClaimed",
                    anyClaimBusy = claimingRewardKey != null,
                    onClaim = onClaimConnectPartner,
                    testTag = "claim_connect_partner_btn"
                )
                MilestoneCard(
                    title = "Welcome Bonus",
                    subtitle = "One-time CopuleConnect welcome bonus",
                    reward = "+20 Love Points",
                    unlocked = true,
                    claimed = myProfile?.welcomeBonusClaimed == true,
                    isClaiming = claimingRewardKey == "welcomeBonusClaimed",
                    anyClaimBusy = claimingRewardKey != null,
                    onClaim = onClaimWelcome,
                    testTag = "claim_welcome_btn"
                )
            }
        }
    }
}

@Composable
private fun FeatureChoiceCard(
    icon: ImageVector,
    iconTint: Color,
    iconBgColor: Color,
    iconBorderColor: Color,
    title: String,
    subtitle: String,
    ctaText: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        shape = RoundedCornerShape(20.dp),
        color = if (selected) BgSurfaceElevated else BgSurface,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) PinkPrimary else BorderRose)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PremiumIconBadge(
                icon = icon,
                contentDescription = title,
                size = 48.dp,
                iconSize = 24.dp,
                tint = iconTint,
                containerColor = iconBgColor,
                borderColor = iconBorderColor
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = ctaText,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = PinkPrimary
                )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = PinkPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun DailyTaskCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    rewardBadge: String,
    progressText: String,
    fraction: Float,
    completed: Boolean,
    claimed: Boolean,
    isClaiming: Boolean,
    anyClaimBusy: Boolean,
    onClaim: () -> Unit,
    testTag: String? = null
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = BgSurface,
        border = BorderStroke(
            1.dp,
            when {
                claimed -> GreenPillBorder
                completed -> PinkPrimary.copy(alpha = 0.75f)
                else -> BorderRose
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PremiumIconBadge(
                    icon = icon,
                    contentDescription = title,
                    size = 44.dp,
                    iconSize = 21.dp,
                    tint = if (claimed) GreenActive else PinkPrimary,
                    containerColor = if (claimed) GreenPillBg else PinkMutedFill,
                    borderColor = if (claimed) GreenPillBorder else BorderRose
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = RoseMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (claimed) Brush.horizontalGradient(listOf(GreenPillBg, GreenPillBg))
                            else Brush.horizontalGradient(listOf(PinkPrimary, PinkSecondary))
                        )
                        .border(
                            width = 1.dp,
                            color = if (claimed) GreenPillBorder else Color.Transparent,
                            shape = RoundedCornerShape(50)
                        )
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (claimed) "Claimed" else rewardBadge,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (claimed) GreenActive else Color.White
                    )
                }
            }

            PremiumProgressBar(
                progress = fraction,
                height = 5.dp,
                fillColors = if (claimed || completed) listOf(GreenActive, GreenActive) else listOf(PinkPrimary, PinkSecondary)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = when {
                        claimed -> "Awarded today"
                        completed -> "Completed • Ready to claim"
                        else -> "In progress"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        claimed || completed -> GreenActive
                        else -> AmberGold
                    }
                )
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (claimed || completed) GreenActive else PinkPrimary
                )
            }

            when {
                claimed -> OutlinedRoseButton(
                    text = "Claimed Today",
                    icon = Icons.Rounded.CheckCircle,
                    enabled = false,
                    borderColor = GreenPillBorder,
                    contentColor = GreenActive,
                    onClick = {},
                    modifier = Modifier.fillMaxWidth(),
                    testTag = testTag
                )
                completed -> GradientPinkButton(
                    text = if (isClaiming) "Claiming..." else "Claim $rewardBadge Love Points",
                    enabled = !anyClaimBusy,
                    onClick = onClaim,
                    testTag = testTag
                )
                else -> OutlinedRoseButton(
                    text = "Complete Task to Claim",
                    icon = Icons.Rounded.Lock,
                    enabled = false,
                    onClick = {},
                    modifier = Modifier.fillMaxWidth(),
                    testTag = testTag
                )
            }
        }
    }
}

@Composable
private fun MilestoneCard(
    title: String,
    subtitle: String,
    reward: String,
    unlocked: Boolean,
    claimed: Boolean,
    isClaiming: Boolean,
    anyClaimBusy: Boolean,
    onClaim: () -> Unit,
    testTag: String? = null
) {
    CopuleCard(borderColor = if (claimed) GreenPillBorder else if (unlocked) PinkPrimary.copy(alpha = 0.75f) else BorderRose) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = RoseMuted)
            }
            Spacer(Modifier.width(8.dp))
            StatusPill(
                text = if (claimed) "Claimed" else reward,
                tone = if (claimed) PillTone.GREEN else if (unlocked) PillTone.ROSE else PillTone.AMBER
            )
        }

        when {
            claimed -> OutlinedRoseButton(
                text = "Claimed",
                icon = Icons.Rounded.CheckCircle,
                enabled = false,
                borderColor = GreenPillBorder,
                contentColor = GreenActive,
                onClick = {},
                modifier = Modifier.fillMaxWidth(),
                testTag = testTag
            )
            unlocked -> GradientPinkButton(
                text = if (isClaiming) "Claiming..." else "Claim $reward",
                enabled = !anyClaimBusy,
                onClick = onClaim,
                testTag = testTag
            )
            else -> OutlinedRoseButton(
                text = "Complete Milestone to Unlock",
                icon = Icons.Rounded.Lock,
                enabled = false,
                onClick = {},
                modifier = Modifier.fillMaxWidth(),
                testTag = testTag
            )
        }
    }
}

@Composable
fun NotificationsScreen(
    events: List<PartnerEvent>,
    connections: List<PartnerConnection>,
    currentUserId: String,
    onOpenUrl: (String) -> Unit,
    userNotifications: List<UserNotificationRecord> = emptyList(),
    onMarkNotificationRead: (String) -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        CopuleCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PremiumIconBadge(icon = Icons.Rounded.Notifications)
                Column {
                    Text("Partner Alerts & Activity", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    Text("Real-time event feed", style = MaterialTheme.typography.bodySmall, color = RoseMuted)
                }
            }
            Text(
                text = "System announcements, payment updates, Ring alerts, Nudges, and Link events appear here in real time.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }

        if (userNotifications.isNotEmpty()) {
            PremiumSectionHeader(
                title = "System & Account Alerts",
                trailingText = "${userNotifications.count { !it.read }} unread"
            )
            userNotifications.forEach { notif ->
                CopuleCard(borderColor = if (!notif.read) PinkPrimary else BorderRose) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(notif.title, style = MaterialTheme.typography.titleMedium, color = TextPrimary, modifier = Modifier.weight(1f))
                        StatusPill(
                            text = if (notif.read) "Read" else "New",
                            tone = if (notif.read) PillTone.GREEN else PillTone.ROSE
                        )
                    }
                    Text(notif.body, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    if (!notif.read) {
                        OutlinedRoseButton(
                            text = "Mark Read",
                            onClick = { onMarkNotificationRead(notif.id) },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "mark_notif_read_${notif.id}"
                        )
                    }
                }
            }
        }

        if (events.isEmpty() && userNotifications.isEmpty()) {
            CopuleCard {
                Text("No Recent Notifications", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text("When your partner sends a Nudge, Ring, or Link, it shows up here.", style = MaterialTheme.typography.bodyMedium, color = RoseMuted)
            }
        } else {
            events.forEach { evt ->
                val senderLabel = if (evt.senderId == currentUserId) {
                    "You"
                } else {
                    connections.firstOrNull { it.id == evt.connectionId }
                        ?.partnerDisplayNameFor(currentUserId)
                        ?: evt.senderName
                }
                CopuleCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${evt.eventType} • $senderLabel",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        StatusPill(
                            text = evt.createdAt?.toDate()?.time?.let(::formatShortDateTime) ?: "Now",
                            tone = PillTone.ROSE,
                            showDot = false
                        )
                    }
                    Text(evt.payloadText, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    evt.url?.takeIf { it.isNotBlank() }?.let { url ->
                        OutlinedRoseButton(
                            text = "Open $url",
                            onClick = { onOpenUrl(url) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}
