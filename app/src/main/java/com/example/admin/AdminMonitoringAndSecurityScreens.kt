package com.example.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.ApplicationSettingsConfig
import com.example.data.PartnerConnection
import com.example.data.UpcomingFeatureConfig

// 5. PARTNER CONNECTIONS MONITOR
@Composable
fun AdminConnectionsMonitorScreen(
    connections: List<PartnerConnection>,
    onForceDisconnect: (PartnerConnection) -> Unit,
    onResetCodeLock: (String) -> Unit,
    onFeedback: (String) -> Unit
) {
    var codeInput by rememberSaveable { mutableStateOf("") }
    val active = connections.filter { it.isActive() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard {
            Text("Reset Active Code Lock", style = MaterialTheme.typography.titleMedium, color = AdminGreenNeon)
            AdminField(codeInput, { codeInput = it }, "Connection Code (CC-...)")
            AdminNeonButton(
                text = "Clear Code Lock",
                enabled = codeInput.isNotBlank(),
                onClick = {
                    onResetCodeLock(codeInput)
                    codeInput = ""
                }
            )
        }

        AdminCard {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Partner Connections (${connections.size})", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
                AdminStatusBadge("${active.size} Active", AdminGreenNeon)
            }
        }

        connections.forEach { conn ->
            AdminCard(borderColor = if (conn.isActive()) AdminGreenNeon.copy(alpha = 0.55f) else AdminBorderNeon) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${conn.ownerName} ↔ ${conn.initiatorName}", style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary)
                    AdminStatusBadge(conn.status, if (conn.isActive()) AdminGreenNeon else AdminRedNeon)
                }
                CopyableFieldRow("Owner Code", conn.ownerCode, onFeedback, valueColor = AdminCyanNeon)
                CopyableFieldRow("Connection ID", conn.id, onFeedback)
                if (conn.isActive()) {
                    AdminNeonButton(
                        text = "Force Disconnect (Admin Override)",
                        isDanger = true,
                        onClick = { onForceDisconnect(conn) },
                        testTag = "admin_force_disconnect_${conn.id}"
                    )
                }
            }
        }
    }
}

// 15. APP VERSION & OTA MANAGER
@Composable
fun AdminAppVersionScreen(
    settings: ApplicationSettingsConfig,
    onSaveSettings: (ApplicationSettingsConfig) -> Unit,
    onSyncGithub: () -> Unit
) {
    var minVer by rememberSaveable { mutableStateOf(settings.minSupportedVersion) }
    var recVer by rememberSaveable { mutableStateOf(settings.recommendedVersion) }
    var latestVer by rememberSaveable { mutableStateOf(settings.latestVersion) }
    var apkUrl by rememberSaveable { mutableStateOf(settings.latestApkUrl) }
    var releaseNotes by rememberSaveable { mutableStateOf(settings.releaseNotes) }
    var mandatory by rememberSaveable { mutableStateOf(settings.mandatoryUpdate) }
    var githubSync by rememberSaveable { mutableStateOf(settings.githubVersionSyncEnabled) }

    LaunchedEffect(settings) {
        minVer = settings.minSupportedVersion
        recVer = settings.recommendedVersion
        latestVer = settings.latestVersion
        apkUrl = settings.latestApkUrl
        releaseNotes = settings.releaseNotes
        mandatory = settings.mandatoryUpdate
        githubSync = settings.githubVersionSyncEnabled
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard(borderColor = AdminGreenNeon.copy(alpha = 0.6f)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("App Version & Auto-Update Control", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
                AdminStatusBadge("App v${BuildConfig.VERSION_NAME}", AdminGreenNeon)
            }
            Text("Controls SplashUpdateGate & Mandatory Gate for v${BuildConfig.VERSION_NAME} and all newer releases.", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminField(minVer, { minVer = it }, "Min Supported", modifier = Modifier.weight(1f), testTag = "admin_min_version_input")
                AdminField(recVer, { recVer = it }, "Recommended", modifier = Modifier.weight(1f))
                AdminField(latestVer, { latestVer = it }, "Latest Ver", modifier = Modifier.weight(1f), testTag = "admin_latest_version_input")
            }
            AdminField(apkUrl, { apkUrl = it }, "Direct APK Download URL (GitHub Release / Direct HTTPS)", testTag = "admin_apk_url_input")
            AdminField(releaseNotes, { releaseNotes = it }, "Release Notes (Shown on Update Gate)", singleLine = false)
            AdminToggleRow("Mandatory Update (Block older builds)", mandatory, { mandatory = it })
            AdminToggleRow("Sync GitHub version.txt / download.txt", githubSync, { githubSync = it })

            AdminNeonButton(
                text = "Save Version & OTA Policy",
                onClick = {
                    onSaveSettings(
                        settings.copy(
                            minSupportedVersion = minVer.trim(),
                            recommendedVersion = recVer.trim(),
                            latestVersion = latestVer.trim(),
                            latestApkUrl = apkUrl.trim(),
                            releaseNotes = releaseNotes.trim(),
                            mandatoryUpdate = mandatory,
                            githubVersionSyncEnabled = githubSync
                        )
                    )
                },
                testTag = "admin_save_version_btn"
            )
            AdminOutlinedButton(
                text = "Sync Version Config from GitHub Now",
                onClick = onSyncGithub,
                accentColor = AdminCyanNeon,
                textColor = AdminCyanNeon,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

// 16. MAINTENANCE GATE & WINDOW
@Composable
fun AdminMaintenanceScreen(
    settings: ApplicationSettingsConfig,
    onSaveSettings: (ApplicationSettingsConfig) -> Unit
) {
    var enabled by rememberSaveable { mutableStateOf(settings.maintenanceMode) }
    var message by rememberSaveable { mutableStateOf(settings.maintenanceMessage) }
    var durationText by rememberSaveable { mutableStateOf(settings.maintenanceDurationText) }
    var endsAtMillis by rememberSaveable { mutableLongStateOf(settings.maintenanceEndsAtMillis) }

    LaunchedEffect(settings) {
        enabled = settings.maintenanceMode
        message = settings.maintenanceMessage
        durationText = settings.maintenanceDurationText
        endsAtMillis = settings.maintenanceEndsAtMillis
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard(borderColor = if (enabled) AdminRedNeon else AdminGreenNeon.copy(alpha = 0.6f)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Maintenance Gate", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
                AdminStatusBadge(if (enabled) "LOCKED FOR USERS" else "APP LIVE", if (enabled) AdminRedNeon else AdminGreenNeon)
            }
            AdminToggleRow("Enable Maintenance Mode", enabled, { enabled = it }, testTag = "admin_maintenance_switch")
            AdminField(message, { message = it }, "Maintenance Notice for Users", singleLine = false)
            AdminField(durationText, { durationText = it }, "Estimated Duration Text (e.g., 2 Hours)")

            Text("Set Maintenance End Window", style = MaterialTheme.typography.labelMedium, color = AdminCyanNeon)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1 to "1h", 2 to "2h", 6 to "6h", 0 to "Clear").forEach { (h, lbl) ->
                    AdminOutlinedButton(
                        text = lbl,
                        onClick = {
                            if (h == 0) {
                                endsAtMillis = 0L
                                durationText = ""
                            } else {
                                endsAtMillis = System.currentTimeMillis() + h * 3_600_000L
                                durationText = "$h Hours"
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Text("Scheduled End: ${formatAdminTimestamp(endsAtMillis)}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = AdminTextMuted)

            AdminNeonButton(
                text = if (enabled) "Activate Maintenance Gate" else "Save Live Gate State",
                isDanger = enabled,
                onClick = {
                    val now = System.currentTimeMillis()
                    onSaveSettings(
                        settings.copy(
                            maintenanceMode = enabled,
                            maintenanceMessage = message.trim(),
                            maintenanceDurationText = durationText.trim(),
                            maintenanceStartsAtMillis = if (enabled) now else 0L,
                            maintenanceEndsAtMillis = if (enabled) endsAtMillis else 0L
                        )
                    )
                },
                testTag = "admin_save_maintenance_btn"
            )
        }
    }
}

// 18. REMOTE CONFIG, PAYMENT NUMBERS & UPCOMING FEATURES CRUD
@Composable
fun AdminRemoteConfigScreen(
    settings: ApplicationSettingsConfig,
    upcomingFeatures: List<UpcomingFeatureConfig>,
    onSaveSettings: (ApplicationSettingsConfig) -> Unit,
    onUpsertFeature: (UpcomingFeatureConfig) -> Unit,
    onDeleteFeature: (String) -> Unit
) {
    var walletRewards by rememberSaveable { mutableStateOf(settings.walletRewardsEnabled) }
    var fileTransfer by rememberSaveable { mutableStateOf(settings.fileTransferEnabled) }
    var ringPartner by rememberSaveable { mutableStateOf(settings.ringPartnerEnabled) }
    var bkash by rememberSaveable { mutableStateOf(settings.bkashNumber) }
    var nagad by rememberSaveable { mutableStateOf(settings.nagadNumber) }
    var payInstr by rememberSaveable { mutableStateOf(settings.paymentInstructions) }
    var legacyAnnEnabled by rememberSaveable { mutableStateOf(settings.announcementEnabled) }
    var legacyAnnTitle by rememberSaveable { mutableStateOf(settings.announcementTitle) }
    var legacyAnnMsg by rememberSaveable { mutableStateOf(settings.announcementMessage) }

    LaunchedEffect(settings) {
        walletRewards = settings.walletRewardsEnabled
        fileTransfer = settings.fileTransferEnabled
        ringPartner = settings.ringPartnerEnabled
        bkash = settings.bkashNumber
        nagad = settings.nagadNumber
        payInstr = settings.paymentInstructions
        legacyAnnEnabled = settings.announcementEnabled
        legacyAnnTitle = settings.announcementTitle
        legacyAnnMsg = settings.announcementMessage
    }

    var featId by rememberSaveable { mutableStateOf("") }
    var featTitle by rememberSaveable { mutableStateOf("") }
    var featDesc by rememberSaveable { mutableStateOf("") }
    var featVer by rememberSaveable { mutableStateOf("1.6.0") }
    var featVis by rememberSaveable { mutableStateOf("VISIBLE") }
    var featEnabled by rememberSaveable { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard {
            Text("Payment Numbers & Feature Flags", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
            AdminField(bkash, { bkash = it }, "bKash Personal Number (Send Money Only)")
            AdminField(nagad, { nagad = it }, "Nagad Personal Number (Send Money Only)")
            AdminField(payInstr, { payInstr = it }, "Payment Instructions", singleLine = false)
            HorizontalDivider(color = AdminDivider)
            AdminToggleRow("Wallet & Rewards Enabled", walletRewards, { walletRewards = it })
            AdminToggleRow("File Transfer Enabled", fileTransfer, { fileTransfer = it })
            AdminToggleRow("Ring Partner Enabled", ringPartner, { ringPartner = it })
            HorizontalDivider(color = AdminDivider)
            AdminToggleRow("Fallback Home Notice Enabled", legacyAnnEnabled, { legacyAnnEnabled = it })
            AdminField(legacyAnnTitle, { legacyAnnTitle = it }, "Fallback Notice Title")
            AdminField(legacyAnnMsg, { legacyAnnMsg = it }, "Fallback Notice Message", singleLine = false)
            AdminNeonButton(
                text = "Save Remote Config",
                onClick = {
                    onSaveSettings(
                        settings.copy(
                            bkashNumber = bkash.trim(),
                            nagadNumber = nagad.trim(),
                            paymentInstructions = payInstr.trim(),
                            walletRewardsEnabled = walletRewards,
                            fileTransferEnabled = fileTransfer,
                            ringPartnerEnabled = ringPartner,
                            announcementEnabled = legacyAnnEnabled,
                            announcementTitle = legacyAnnTitle.trim(),
                            announcementMessage = legacyAnnMsg.trim()
                        )
                    )
                },
                testTag = "admin_save_app_settings_btn"
            )
        }

        AdminCard(borderColor = AdminCyanNeon.copy(alpha = 0.6f)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (featId.isBlank()) "Add Upcoming Feature" else "Edit Upcoming Feature", style = MaterialTheme.typography.titleMedium, color = AdminCyanNeon)
                if (featId.isNotBlank()) AdminOutlinedButton("New", onClick = { featId = ""; featTitle = ""; featDesc = "" })
            }
            AdminField(featTitle, { featTitle = it }, "Feature Title")
            AdminField(featDesc, { featDesc = it }, "Description", singleLine = false)
            AdminField(featVer, { featVer = it }, "Target Version")
            AdminFilterChipsRow(listOf("VISIBLE", "BETA_ONLY", "HIDDEN"), featVis, { featVis = it })
            AdminToggleRow("Feature Enabled", featEnabled, { featEnabled = it })
            AdminNeonButton(
                text = if (featId.isBlank()) "Add Upcoming Feature" else "Save Feature Changes",
                enabled = featTitle.isNotBlank(),
                onClick = {
                    onUpsertFeature(
                        UpcomingFeatureConfig(
                            id = featId,
                            title = featTitle.trim(),
                            description = featDesc.trim(),
                            targetVersion = featVer.trim(),
                            visibility = featVis,
                            enabled = featEnabled
                        )
                    )
                    featId = ""
                    featTitle = ""
                    featDesc = ""
                }
            )
            upcomingFeatures.forEach { f ->
                AdminCard(borderColor = if (f.enabled) AdminGreenNeon.copy(alpha = 0.5f) else AdminBorderNeon) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${f.title} (v${f.targetVersion})", style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary, modifier = Modifier.weight(1f))
                        AdminStatusBadge(f.visibility, if (f.enabled) AdminGreenNeon else AdminTextMuted)
                    }
                    if (f.description.isNotBlank()) Text(f.description, style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AdminOutlinedButton("Edit", onClick = {
                            featId = f.id; featTitle = f.title; featDesc = f.description
                            featVer = f.targetVersion; featVis = f.visibility; featEnabled = f.enabled
                        }, accentColor = AdminGreenNeon, textColor = AdminGreenNeon, modifier = Modifier.weight(1f))
                        AdminNeonButton("Delete", isDanger = true, onClick = { onDeleteFeature(f.id) }, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
