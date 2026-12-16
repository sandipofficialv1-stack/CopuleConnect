package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.util.Base64
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Battery3Bar
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.PartnerConnection
import com.example.data.PermissionKey
import com.example.data.TelemetryBundle
import com.example.data.UserProfile
import com.example.ui.components.CopuleCard
import com.example.ui.components.CopuleFilterChip
import com.example.ui.components.CopuleTextField
import com.example.ui.components.InfoKeyValueRow
import com.example.ui.components.InsufficientLovePointsGate
import com.example.ui.components.NoPartnerConnectedCard
import com.example.ui.components.PillTone
import com.example.ui.components.PremiumAvatarCircle
import com.example.ui.components.PremiumHeroBannerCard
import com.example.ui.components.PremiumIconBadge
import com.example.ui.components.PremiumProgressBar
import com.example.ui.components.PremiumSectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberGold
import com.example.ui.theme.BgSurface
import com.example.ui.theme.BorderRose
import com.example.ui.theme.DividerWine
import com.example.ui.theme.GreenActive
import com.example.ui.theme.GreenPillBg
import com.example.ui.theme.GreenPillBorder
import com.example.ui.theme.PinkMutedFill
import com.example.ui.theme.PinkPrimary
import com.example.ui.theme.RedAlert
import com.example.ui.theme.RoseLabel
import com.example.ui.theme.RoseMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay

private fun formatMinutesDuration(totalMinutes: Int): String {
    val h = totalMinutes / 60
    val m = totalMinutes % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}

@Composable
private fun rememberAppIconBitmap(packageName: String, iconBase64: String): ImageBitmap? {
    val context = LocalContext.current
    return remember(packageName, iconBase64) {
        if (iconBase64.isNotBlank()) {
            try {
                val bytes = Base64.decode(iconBase64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            } catch (_: Throwable) {
                null
            }
        } else {
            try {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                val bmp = if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
                    drawable.bitmap
                } else {
                    val w = drawable.intrinsicWidth.coerceIn(48, 128)
                    val h = drawable.intrinsicHeight.coerceIn(48, 128)
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { canvasBmp ->
                        val c = Canvas(canvasBmp)
                        drawable.setBounds(0, 0, w, h)
                        drawable.draw(c)
                    }
                }
                bmp.asImageBitmap()
            } catch (_: Throwable) {
                null
            }
        }
    }
}

@Composable
fun DeviceInformationScreen(
    myProfile: UserProfile?,
    activeConnection: PartnerConnection?,
    partnerProfile: UserProfile?,
    currentUserId: String,
    onAddConnection: () -> Unit,
    onOpenRewards: () -> Unit,
    serverClockOffsetMs: Long? = null,
    onRefresh: () -> Unit = {}
) {
    val myPointsOk = myProfile?.hasActiveLovePoints() == true
    val partnerPointsOk = partnerProfile?.hasActiveLovePoints() == true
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!myPointsOk) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        } else if (activeConnection == null) {
            NoPartnerConnectedCard(
                title = "Select or Add a Connected Device",
                subtitle = "Enter a partner's connection code to view their live hardware, battery, app presence, and permissions.",
                onAddConnection = onAddConnection
            )
        } else if (!partnerPointsOk && partnerProfile != null) {
            InsufficientLovePointsGate(
                reasonDetail = "Both connected accounts need active Love Points (30 Love Points/day) to view live partner device telemetry.",
                onOpenRewards = onOpenRewards
            )
        } else {
            val partnerName = activeConnection.partnerDisplayNameFor(currentUserId)
            val isNetworkDisconnected = partnerProfile?.isNetworkDisconnected(nowMs, myProfile, serverClockOffsetMs) ?: false
            val isSyncDegraded = partnerProfile?.isSyncDegraded(nowMs, myProfile, serverClockOffsetMs) ?: false
            val isCharging = partnerProfile?.batteryCharging == true
            val isOnline = (partnerProfile?.onlineStatus == "ONLINE") && !isNetworkDisconnected
            val battery = partnerProfile?.batteryPercent

            PremiumHeroBannerCard {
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
                            size = 56.dp,
                            avatarBase64 = partnerProfile?.avatarBase64.orEmpty(),
                            showOnlineDot = true,
                            isOnline = isOnline,
                            contentDescription = partnerName
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(partnerName, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                            Text(
                                text = partnerProfile?.deviceName?.ifBlank { "Android Device" } ?: "Syncing...",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier.testTag("device_info_refresh_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh device info",
                                tint = PinkPrimary
                            )
                        }
                        StatusPill(
                            text = when {
                                partnerProfile == null -> "Syncing..."
                                isNetworkDisconnected -> "Disconnected"
                                isSyncDegraded -> "Sync Delayed"
                                isOnline -> "Online"
                                else -> "Recent"
                            },
                            tone = when {
                                partnerProfile == null -> PillTone.AMBER
                                isNetworkDisconnected -> PillTone.RED
                                isSyncDegraded -> PillTone.AMBER
                                isOnline -> PillTone.GREEN
                                else -> PillTone.AMBER
                            }
                        )
                    }
                }
            }

            CopuleCard {
                InfoKeyValueRow("Partner Nickname", partnerName)
                val livePresenceValue = when {
                    partnerProfile == null -> "Syncing..."
                    !partnerProfile.screenOn -> "Screen Off"
                    !partnerProfile.usageAccessGranted || partnerProfile.foregroundAppName == "Usage Access Needed" -> "Usage Access Needed"
                    else -> "Using: ${partnerProfile.foregroundAppName.ifBlank { "CopuleConnect" }}"
                }
                InfoKeyValueRow("Live Presence", livePresenceValue)
                InfoKeyValueRow("Device Name", partnerProfile?.deviceName?.ifBlank { "Android Device" } ?: "Syncing...")
                InfoKeyValueRow("Device Model", partnerProfile?.deviceModel?.ifBlank { "Syncing..." } ?: "Syncing...")
                InfoKeyValueRow("Android Version", partnerProfile?.androidVersion?.ifBlank { "Android" } ?: "Syncing...")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Battery", style = MaterialTheme.typography.bodyMedium, color = RoseMuted)
                    if (isCharging) {
                        val chargingTransition = rememberInfiniteTransition(label = "devinfo_charging_anim")
                        val pulseScale by chargingTransition.animateFloat(
                            initialValue = 0.92f,
                            targetValue = 1.16f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(durationMillis = 700),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "devinfo_charge_scale"
                        )
                        val pulseAlpha by chargingTransition.animateFloat(
                            initialValue = 0.6f,
                            targetValue = 1.0f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(durationMillis = 700),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "devinfo_charge_alpha"
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
                InfoKeyValueRow("Connection Status", activeConnection.status)
                InfoKeyValueRow(
                    "Screen State",
                    if (partnerProfile == null) "Syncing..." else if (partnerProfile.screenOn) "ON" else "OFF"
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Network Connectivity", style = MaterialTheme.typography.bodyMedium, color = RoseMuted)
                    Text(
                        text = when {
                            partnerProfile == null -> "Syncing..."
                            isNetworkDisconnected -> "Disconnected"
                            isSyncDegraded -> "Connected (Delayed)"
                            else -> "Connected"
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = when {
                            partnerProfile == null -> TextSecondary
                            isNetworkDisconnected -> RedAlert
                            isSyncDegraded -> AmberGold
                            else -> GreenActive
                        }
                    )
                }
                InfoKeyValueRow(
                    "Last Active Time",
                    if (partnerProfile == null) "Waiting for partner..." else formatRelativeLastActive(partnerProfile.lastActiveMillis, nowMs)
                )
                InfoKeyValueRow("Last Updated", formatShortDateTime(partnerProfile?.lastSyncMillis ?: 0L))
            }

            PremiumSectionHeader(
                title = "Partner Permissions",
                trailingText = "${PermissionKey.entries.size} Capabilities"
            )

            CopuleCard {
                val permMap = partnerProfile?.permissionsGrantedMap.orEmpty()
                val sortedPerms = PermissionKey.entries.sortedBy { it.title }
                sortedPerms.forEachIndexed { index, perm ->
                    val granted = permMap[perm.key] == true
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = perm.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        StatusPill(
                            text = if (granted) "Granted" else "Not Granted",
                            tone = if (granted) PillTone.GREEN else PillTone.RED
                        )
                    }
                    if (index < sortedPerms.lastIndex) {
                        HorizontalDivider(color = DividerWine)
                    }
                }
            }
        }
    }
}

@Composable
fun AppUsageScreen(
    myProfile: UserProfile?,
    activeConnection: PartnerConnection?,
    partnerProfile: UserProfile?,
    partnerTelemetry: TelemetryBundle,
    currentUserId: String,
    onAddConnection: () -> Unit,
    onOpenRewards: () -> Unit
) {
    val myPointsOk = myProfile?.hasActiveLovePoints() == true
    val partnerPointsOk = partnerProfile?.hasActiveLovePoints() == true

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!myPointsOk) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        } else if (activeConnection == null) {
            NoPartnerConnectedCard(
                title = "No Partner Selected",
                subtitle = "Enter a partner's connection code to inspect their synced app usage and screen time.",
                onAddConnection = onAddConnection
            )
        } else if (!partnerPointsOk && partnerProfile != null) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        } else {
            val pName = activeConnection.partnerDisplayNameFor(currentUserId)
            CopuleCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PremiumIconBadge(icon = Icons.Rounded.QueryStats)
                    Column {
                        Text(
                            text = "$pName's Screen Time",
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary
                        )
                        Text(
                            text = partnerTelemetry.usageDateLabel.ifBlank { "Today" },
                            style = MaterialTheme.typography.bodySmall,
                            color = PinkPrimary
                        )
                    }
                }
                val liveForegroundLabel = when {
                    partnerProfile == null -> partnerTelemetry.foregroundAppName.ifBlank { "Syncing..." }
                    !partnerProfile.screenOn -> "Screen Off"
                    !partnerProfile.usageAccessGranted || partnerProfile.foregroundAppName == "Usage Access Needed" -> "Usage Access Needed"
                    partnerProfile.foregroundAppName.isNotBlank() -> partnerProfile.foregroundAppName
                    else -> partnerTelemetry.foregroundAppName.ifBlank { "Syncing..." }
                }
                InfoKeyValueRow("Total Screen Time", formatMinutesDuration(partnerTelemetry.totalScreenTimeMinutes))
                InfoKeyValueRow("Current Foreground App", liveForegroundLabel)
                InfoKeyValueRow("Used Apps Today", "${partnerTelemetry.usageApps.size}")
            }

            if (partnerTelemetry.usageApps.isEmpty()) {
                val usageGranted = partnerProfile?.usageAccessGranted ?: true
                CopuleCard {
                    Text(
                        text = if (usageGranted) "Syncing App Usage..." else "Waiting for Usage Access",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = if (usageGranted) {
                            "$pName has Usage Access enabled. Usage history will appear once today's summary finishes syncing."
                        } else {
                            "Have $pName grant Usage Access in CopuleConnect Permissions to view app activity."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            } else {
                val maxMin = partnerTelemetry.usageApps.maxOfOrNull { it.minutes }?.coerceAtLeast(1) ?: 1
                val sortedApps = partnerTelemetry.usageApps.sortedByDescending { it.lastUsedMillis }
                sortedApps.forEach { app ->
                    val appIconBitmap = rememberAppIconBitmap(app.packageName, app.iconBase64)
                    CopuleCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(PinkMutedFill),
                                contentAlignment = Alignment.Center
                            ) {
                                if (appIconBitmap != null) {
                                    Image(
                                        bitmap = appIconBitmap,
                                        contentDescription = app.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.GridView,
                                        contentDescription = app.name,
                                        tint = PinkPrimary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Last used: ${formatRelativeLastActive(app.lastUsedMillis)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RoseMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = formatMinutesDuration(app.minutes),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = PinkPrimary
                            )
                        }
                        PremiumProgressBar(
                            progress = app.minutes.toFloat() / maxMin,
                            height = 6.dp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AppListScreen(
    myProfile: UserProfile?,
    activeConnection: PartnerConnection?,
    partnerProfile: UserProfile?,
    partnerTelemetry: TelemetryBundle,
    currentUserId: String,
    onAddConnection: () -> Unit,
    onOpenRewards: () -> Unit
) {
    val myPointsOk = myProfile?.hasActiveLovePoints() == true
    val partnerPointsOk = partnerProfile?.hasActiveLovePoints() == true
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var filterTab by rememberSaveable { mutableStateOf("All") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!myPointsOk) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        } else if (activeConnection == null) {
            NoPartnerConnectedCard(
                subtitle = "Connect with a partner to view their synced installed applications list.",
                onAddConnection = onAddConnection
            )
        } else if (!partnerPointsOk && partnerProfile != null) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        } else {
            val partnerName = activeConnection.partnerDisplayNameFor(currentUserId)
            val apps = partnerTelemetry.installedApps.filter { app ->
                val matchesFilter = when (filterTab) {
                    "User" -> !app.systemApp
                    "System" -> app.systemApp
                    else -> true
                }
                val q = searchQuery.trim().lowercase()
                matchesFilter && (q.isEmpty() || app.name.lowercase().contains(q) || app.packageName.lowercase().contains(q))
            }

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
                        PremiumIconBadge(icon = Icons.Rounded.Apps)
                        Text("$partnerName's Apps", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    }
                    StatusPill(text = "${partnerTelemetry.installedApps.size} Apps", tone = PillTone.GREEN)
                }

                CopuleTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = "Search app name or package",
                    testTag = "app_list_search_input"
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("All", "User", "System").forEach { tab ->
                        CopuleFilterChip(
                            selected = filterTab == tab,
                            onClick = { filterTab = tab },
                            label = tab
                        )
                    }
                }
            }

            if (apps.isEmpty()) {
                CopuleCard {
                    Text("No Partner Apps Found", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        text = "Waiting for $partnerName's device to appear.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            } else {
                apps.forEach { app ->
                    val appIconBitmap = rememberAppIconBitmap(app.packageName, app.iconBase64)
                    CopuleCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(PinkMutedFill),
                                contentAlignment = Alignment.Center
                            ) {
                                if (appIconBitmap != null) {
                                    Image(
                                        bitmap = appIconBitmap,
                                        contentDescription = app.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Apps,
                                        contentDescription = app.name,
                                        tint = PinkPrimary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = app.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = app.packageName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RoseLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Version ${app.versionName.ifBlank { "1.0" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = RoseMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            StatusPill(
                                text = if (app.systemApp) "System" else "User",
                                tone = if (app.systemApp) PillTone.AMBER else PillTone.GREEN,
                                showDot = false
                            )
                        }
                    }
                }
            }
        }
    }
}
