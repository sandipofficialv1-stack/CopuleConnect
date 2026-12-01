package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.PartnerConnection
import com.example.data.PartnerEvent
import com.example.data.PermissionKey
import com.example.data.SUBSCRIPTION_TIERS
import com.example.data.UserProfile
import com.example.device.HeartbeatSnapshot
import com.example.ui.components.CopuleCard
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
import com.example.ui.theme.PinkMutedFill
import com.example.ui.theme.PinkPrimary
import com.example.ui.theme.PinkSecondary
import com.example.ui.theme.RedAlert
import com.example.ui.theme.RoseMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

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
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )
        context.startActivity(intent)
    }

    fun launchGrantFor(key: PermissionKey) {
        when (key) {
            PermissionKey.USAGE_ACCESS -> {
                context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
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
                    notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    }
                    context.startActivity(intent)
                }
            }
            PermissionKey.CONTACTS -> contactsLauncher.launch(Manifest.permission.READ_CONTACTS)
            PermissionKey.CALL_LOG -> callLogLauncher.launch(Manifest.permission.READ_CALL_LOG)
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
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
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
    onFeedback: (String) -> Unit
) {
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
                            Text("CopuleConnect • v1.2.0", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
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
    onLockAdmin: () -> Unit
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
            onLockAdmin = onLockAdmin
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
    onLockAdmin: () -> Unit
) {
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(adminUnlocked) {
        if (adminUnlocked) {
            username = ""
            password = ""
        }
    }

    CopuleCard(borderColor = if (adminUnlocked) GreenPillBorder else BorderRose) {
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
    onRetryProfile: () -> Unit = {},
    onClaimStarter: () -> Unit,
    onClaimWelcome: () -> Unit,
    onClaimNewConnection: () -> Unit,
    onClaimConnectPartner: () -> Unit,
    onFeedback: (String) -> Unit,
    onSignOut: () -> Unit
) {
    var selectedTab by rememberSaveable(openRewardsByDefault) {
        mutableIntStateOf(if (openRewardsByDefault) 1 else 0)
    } // 0 = Subscription, 1 = Free Rewards
    val activeLp = myProfile?.hasActiveLovePoints() == true
    val coins = myProfile?.lovePoints ?: 0
    val progress = (coins.toFloat() / 60f).coerceIn(0f, 1f)
    val starterClaimed = myProfile?.starterClaimed == true

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Signature Reference Design 1 Wavy Magenta Aurora Profile Card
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

        // 3. 3-Column Info Tiles (Email, Sign-In Method, Device Name)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PremiumInfoTile(
                icon = Icons.Rounded.Email,
                label = "Email",
                value = (userEmail ?: myProfile?.email.orEmpty()).ifBlank { "—" },
                iconTint = TextPrimary,
                iconBgColor = BgSurfaceElevated,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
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

        // 6. 2-Column Feature Cards: Subscription & Free Rewards (Reference Design 1)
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
                ctaText = "View Details",
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            FeatureChoiceCard(
                icon = Icons.Rounded.CardGiftcard,
                iconTint = PinkPrimary,
                iconBgColor = PinkMutedFill,
                iconBorderColor = BorderBright.copy(alpha = 0.6f),
                title = "Free Rewards",
                subtitle = if (starterClaimed) "Starter Claimed" else "+60 Love Points",
                ctaText = if (starterClaimed) "Open Rewards" else "Claim Now",
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                testTag = "free_rewards_tab_btn"
            )
        }

        // 7. Daily Tasks Section & Selected Tab Details
        @Composable
        fun renderDailyTasksBlock() {
            Spacer(Modifier.height(2.dp))
            PremiumSectionHeader(
                title = "Daily Tasks",
                trailingText = "(Resets Every Day)"
            )
            DailyTaskCard(
                icon = Icons.Rounded.FolderOpen,
                title = "File Manager (5m)",
                subtitle = "Keep File Manager open for 5 minutes today",
                rewardBadge = "+5",
                progressText = "${(myProfile?.dailyFileManagerSeconds ?: 0) / 60}m ${(myProfile?.dailyFileManagerSeconds ?: 0) % 60}s / 5m",
                fraction = ((myProfile?.dailyFileManagerSeconds ?: 0).toFloat() / 300f),
                claimed = myProfile?.dailyFileManagerClaimed == true
            )
            DailyTaskCard(
                icon = Icons.Rounded.NotificationsActive,
                title = "Ring Partner (10x >2m)",
                subtitle = "Complete 10 Ring Partner sessions",
                rewardBadge = "+10",
                progressText = "${myProfile?.dailyRingSessionsCount ?: 0} / 10 rings",
                fraction = ((myProfile?.dailyRingSessionsCount ?: 0).toFloat() / 10f),
                claimed = myProfile?.dailyRingSessionsClaimed == true
            )
            DailyTaskCard(
                icon = Icons.Rounded.AdminPanelSettings,
                title = "Login Admin (2x)",
                subtitle = "Verify Admin Login twice today",
                rewardBadge = "+10",
                progressText = "${myProfile?.dailyAdminLoginsCount ?: 0} / 2 logins",
                fraction = ((myProfile?.dailyAdminLoginsCount ?: 0).toFloat() / 2f),
                claimed = myProfile?.dailyAdminLoginsClaimed == true
            )
            DailyTaskCard(
                icon = Icons.Rounded.Schedule,
                title = "Use App (>2h)",
                subtitle = "Keep using CopuleConnect for 2+ hours today",
                rewardBadge = "+20",
                progressText = "${(myProfile?.dailyAppUseSeconds ?: 0) / 60}m ${(myProfile?.dailyAppUseSeconds ?: 0) % 60}s / 120m",
                fraction = ((myProfile?.dailyAppUseSeconds ?: 0).toFloat() / 7200f),
                claimed = myProfile?.dailyAppUseClaimed == true
            )
            DailyTaskCard(
                icon = Icons.AutoMirrored.Rounded.Chat,
                title = "Use Message (>1h)",
                subtitle = "Spend 1+ hour in Messages today",
                rewardBadge = "+10",
                progressText = "${(myProfile?.dailyMessageSeconds ?: 0) / 60}m ${(myProfile?.dailyMessageSeconds ?: 0) % 60}s / 60m",
                fraction = ((myProfile?.dailyMessageSeconds ?: 0).toFloat() / 3600f),
                claimed = myProfile?.dailyMessageClaimed == true
            )
        }

        if (selectedTab == 0) {
            // Show Daily Tasks directly below the 2 cards (matching Reference Design 1) followed by Membership Tiers
            renderDailyTasksBlock()

            Spacer(Modifier.height(4.dp))
            CopuleCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Love Points Memberships", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    StatusPill(text = "Coming Soon", tone = PillTone.AMBER)
                }
                Text(
                    text = "Subscription purchases are coming in a future update (1 Day = 30 Love Points). Earn free Love Points right now in Free Rewards!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }

            SUBSCRIPTION_TIERS.forEach { tier ->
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
                                    StatusPill(text = "SOON", tone = PillTone.ROSE, showDot = false)
                                }
                                Text(
                                    text = "${tier.durationLabel} • ${tier.lovePoints} Love Points",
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

                    OutlinedRoseButton(
                        text = "Coming Soon • ${tier.priceText}",
                        icon = Icons.Rounded.Schedule,
                        borderColor = if (tier.goldAccent) AmberBorder else BorderRose,
                        onClick = { onFeedback("${tier.name} plan is coming soon. Claim free Love Points in Free Rewards!") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        } else {
            // Free Rewards Tab: Starter Pack + Daily Tasks + One-Time Milestones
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
                    GradientPinkButton(
                        text = "Claim 2 Days Free (+60 Love Points)",
                        onClick = onClaimStarter,
                        testTag = "claim_starter_btn"
                    )
                }
            }

            renderDailyTasksBlock()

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
                onClaim = onClaimNewConnection
            )
            MilestoneCard(
                title = "Connect Partner",
                subtitle = "Maintain an active paired partner link",
                reward = "+10 Love Points",
                unlocked = hasActiveConn,
                claimed = myProfile?.connectPartnerMilestoneClaimed == true,
                onClaim = onClaimConnectPartner
            )
            MilestoneCard(
                title = "Welcome Bonus",
                subtitle = "One-time CopuleConnect welcome bonus",
                reward = "+20 Love Points",
                unlocked = true,
                claimed = myProfile?.welcomeBonusClaimed == true,
                onClaim = onClaimWelcome
            )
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
    claimed: Boolean
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = BgSurface,
        border = BorderStroke(1.dp, if (claimed) GreenPillBorder else BorderRose)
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
                        text = if (claimed) "Done" else rewardBadge,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (claimed) GreenActive else Color.White
                    )
                }

                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = RoseMuted,
                    modifier = Modifier.size(18.dp)
                )
            }

            PremiumProgressBar(
                progress = fraction,
                height = 5.dp,
                fillColors = if (claimed) listOf(GreenActive, GreenActive) else listOf(PinkPrimary, PinkSecondary)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (claimed) "Awarded today" else "In progress",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (claimed) GreenActive else AmberGold
                )
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (claimed) GreenActive else PinkPrimary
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
    onClaim: () -> Unit
) {
    CopuleCard(borderColor = if (claimed) GreenPillBorder else BorderRose) {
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
                enabled = false,
                onClick = {},
                modifier = Modifier.fillMaxWidth()
            )
            unlocked -> GradientPinkButton(
                text = "Claim $reward",
                onClick = onClaim
            )
            else -> OutlinedRoseButton(
                text = "Complete Milestone to Unlock",
                icon = Icons.Rounded.Lock,
                enabled = false,
                onClick = {},
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun NotificationsScreen(
    events: List<PartnerEvent>,
    connections: List<PartnerConnection>,
    currentUserId: String,
    onOpenUrl: (String) -> Unit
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
                text = "Incoming Ring Partner alerts, Nudges, and Authorized Link Opener events appear here in real time.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }

        if (events.isEmpty()) {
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
