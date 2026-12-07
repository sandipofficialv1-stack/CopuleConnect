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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.AdminAuditLogRecord
import com.example.data.AdminDeviceRecord
import com.example.data.AdminManagedUserRow
import com.example.data.AdminRoleRecord
import com.example.data.AdminSessionRecord
import com.example.data.ApplicationSettingsConfig
import com.example.data.BackupRecord
import com.example.data.ErrorLogRecord
import com.example.data.PartnerConnection
import com.example.data.PaymentRequestRecord

// 19. SYSTEM HEALTH
@Composable
fun AdminSystemHealthScreen(
    managedUsers: List<AdminManagedUserRow>,
    connections: List<PartnerConnection>,
    paymentRequests: List<PaymentRequestRecord>,
    adminDevices: List<AdminDeviceRecord>,
    adminSessions: List<AdminSessionRecord>,
    errorLogs: List<ErrorLogRecord>,
    appSettings: ApplicationSettingsConfig
) {
    val activeDevices = adminDevices.count { it.active }
    val activeSessions = adminSessions.count { it.status == "ACTIVE" }
    val activeConns = connections.count { it.isActive() }
    val pendingPay = paymentRequests.count { it.status == "PENDING" }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard(borderColor = AdminGreenNeon.copy(alpha = 0.6f)) {
            Text("Live System Health & Metrics", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminKpiTile("FCM Admin Devices", "$activeDevices/${adminDevices.size}", if (activeDevices > 0) AdminGreenNeon else AdminAmberNeon, Modifier.weight(1f))
                AdminKpiTile("Active Sessions", activeSessions.toString(), AdminGreenNeon, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminKpiTile("Error Events", errorLogs.size.toString(), if (errorLogs.isEmpty()) AdminGreenNeon else AdminRedNeon, Modifier.weight(1f))
                AdminKpiTile("Pending Pays", pendingPay.toString(), AdminAmberNeon, Modifier.weight(1f))
            }
            Text("Users: ${managedUsers.size} • Live Connections: $activeConns", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
            Text("Min Ver: ${appSettings.minSupportedVersion} • Latest: ${appSettings.latestVersion} • Build: v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelSmall, color = AdminCyanNeon)
        }

        AdminCard {
            Text("Remote Error & Telemetry Logs (${errorLogs.size})", style = MaterialTheme.typography.titleMedium, color = AdminRedNeon)
            if (errorLogs.isEmpty()) {
                Text("No remote error logs captured.", style = MaterialTheme.typography.bodySmall, color = AdminGreenNeon)
            } else {
                errorLogs.take(30).forEach { err ->
                    HorizontalDivider(color = AdminDivider)
                    Text("[${err.appVersion}] ${err.tag}: ${err.message}", style = MaterialTheme.typography.labelSmall, color = AdminRedNeon)
                }
            }
        }
    }
}

// 20. AUDIT LOGS & EXPORT
@Composable
fun AdminAuditLogsScreen(
    auditLogs: List<AdminAuditLogRecord>,
    onBuildJsonSummary: () -> String,
    onFeedback: (String) -> Unit
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var filterQuery by rememberSaveable { mutableStateOf("") }
    val filtered = remember(auditLogs, filterQuery) {
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty()) auditLogs else auditLogs.filter {
            it.action.lowercase().contains(q) || it.adminUsername.lowercase().contains(q) ||
                it.targetId.lowercase().contains(q) || it.summary.lowercase().contains(q)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard {
            Text("Immutable Audit Logs (${filtered.size})", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
            AdminField(filterQuery, { filterQuery = it }, "Filter by Action, Operator, or Target")
            AdminNeonButton(
                text = "Copy JSON Overview & Audit Report",
                onClick = {
                    clipboard.setText(AnnotatedString(onBuildJsonSummary()))
                    onFeedback("Copied JSON admin summary report to clipboard.")
                },
                testTag = "admin_export_json_btn"
            )
        }

        AdminCard {
            if (filtered.isEmpty()) {
                Text("No audit actions recorded matching filter.", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
            } else {
                filtered.take(50).forEach { log ->
                    HorizontalDivider(color = AdminDivider)
                    Text("${log.action} • ${log.adminUsername}", style = MaterialTheme.typography.labelLarge, color = AdminGreenNeon)
                    Text("${log.targetType}:${log.targetId} — ${log.summary}", style = MaterialTheme.typography.bodySmall, color = AdminTextPrimary)
                }
            }
        }
    }
}

// 21. BACKUP & SNAPSHOTS
@Composable
fun AdminBackupRecoveryScreen(
    backupRecords: List<BackupRecord>,
    onTriggerBackup: (String) -> Unit
) {
    var notes by rememberSaveable { mutableStateOf("Routine production snapshot") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard(borderColor = AdminGreenNeon.copy(alpha = 0.6f)) {
            Text("Backup & Recovery Snapshots", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
            AdminField(notes, { notes = it }, "Snapshot Note")
            AdminNeonButton(
                text = "Create Manual Backup Snapshot Now",
                onClick = { onTriggerBackup(notes) },
                testTag = "admin_trigger_backup_btn"
            )
        }

        AdminCard {
            Text("Snapshot History (${backupRecords.size})", style = MaterialTheme.typography.titleMedium, color = AdminCyanNeon)
            if (backupRecords.isEmpty()) {
                Text("No backup snapshots recorded yet.", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
            } else {
                backupRecords.take(25).forEach { b ->
                    AdminCard(borderColor = AdminGreenNeon.copy(alpha = 0.45f)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(b.notes.ifBlank { "Snapshot" }, style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary, modifier = Modifier.weight(1f))
                            AdminStatusBadge(b.status, AdminGreenNeon)
                        }
                        Text("Time: ${formatAdminTimestamp(b.createdAtMillis)}", style = MaterialTheme.typography.labelSmall, color = AdminTextMuted)
                        Text(
                            text = b.counts.entries.joinToString(" • ") { "${it.key}: ${it.value}" }.ifBlank { "No counts recorded" },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = AdminCyanNeon
                        )
                    }
                }
            }
        }
    }
}

// 22. MULTI-UID ADMIN ROLES, SESSIONS & FCM DEVICES SECURITY
@Composable
fun AdminSecurityRolesScreen(
    currentSessionId: String,
    adminRoles: List<AdminRoleRecord>,
    adminSessions: List<AdminSessionRecord>,
    adminDevices: List<AdminDeviceRecord>,
    onSetAdminRole: (targetUid: String, makeSuperAdmin: Boolean) -> Unit,
    onRevokeSession: (String) -> Unit,
    onFeedback: (String) -> Unit
) {
    var uidInput by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard(borderColor = AdminGreenNeon.copy(alpha = 0.6f)) {
            Text("Multi-UID Super Admin Role Manager", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
            Text("Grant or revoke SUPER_ADMIN role for multiple authorized Firebase UIDs.", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
            AdminField(uidInput, { uidInput = it }, "Target Firebase UID", testTag = "admin_role_uid_input")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminNeonButton("Grant SUPER_ADMIN", enabled = uidInput.isNotBlank(), onClick = { onSetAdminRole(uidInput.trim(), true); uidInput = "" }, modifier = Modifier.weight(1f))
                AdminNeonButton("Revoke Role", isDanger = true, enabled = uidInput.isNotBlank(), onClick = { onSetAdminRole(uidInput.trim(), false); uidInput = "" }, modifier = Modifier.weight(1f))
            }
            adminRoles.forEach { role ->
                val color = if (role.active) AdminGreenNeon else AdminRedNeon
                AdminCard(borderColor = color.copy(alpha = 0.55f)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(role.role, style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary)
                        AdminStatusBadge(if (role.active) "ACTIVE" else "REVOKED", color)
                    }
                    CopyableFieldRow("Authorized UID", role.id, onFeedback)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AdminOutlinedButton(
                            text = if (role.active) "Revoke" else "Reactivate",
                            onClick = { onSetAdminRole(role.id, !role.active) },
                            accentColor = if (role.active) AdminRedNeon else AdminGreenNeon,
                            textColor = if (role.active) AdminRedNeon else AdminGreenNeon,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        AdminCard {
            Text("Server Admin Sessions (${adminSessions.size})", style = MaterialTheme.typography.titleMedium, color = AdminTextPrimary)
            adminSessions.forEach { sess ->
                val active = sess.status == "ACTIVE"
                AdminCard(borderColor = if (active) AdminGreenNeon.copy(alpha = 0.55f) else AdminRedNeon.copy(alpha = 0.55f)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(sess.keyAuthUsername + if (sess.id == currentSessionId) " (This Device)" else "", style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary)
                        AdminStatusBadge(sess.status, if (active) AdminGreenNeon else AdminRedNeon)
                    }
                    CopyableFieldRow("Session ID", sess.id, onFeedback)
                    if (active) {
                        AdminNeonButton("Revoke Session", isDanger = true, onClick = { onRevokeSession(sess.id) }, testTag = "admin_revoke_session_${sess.id}")
                    }
                }
            }
        }

        AdminCard {
            Text("Registered Admin FCM Devices (${adminDevices.size})", style = MaterialTheme.typography.titleMedium, color = AdminCyanNeon)
            adminDevices.forEach { dev ->
                val color = if (dev.active) AdminGreenNeon else AdminRedNeon
                AdminCard(borderColor = color.copy(alpha = 0.5f)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(dev.deviceModel.ifBlank { dev.deviceId }, style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary)
                        AdminStatusBadge(if (dev.active) "PUSH ACTIVE" else "INACTIVE", color)
                    }
                    Text("UID: ${dev.adminUid} • v${dev.appVersion}", style = MaterialTheme.typography.labelSmall, color = AdminTextMuted)
                }
            }
        }
    }
}

// 23. SYSTEM SETTINGS
@Composable
fun AdminSystemSettingsScreen(
    appSettings: ApplicationSettingsConfig,
    onRefreshAnalytics: () -> Unit,
    onSyncGithub: () -> Unit,
    onSendTestAlert: () -> Unit,
    onQuickNavigate: (SuperAdminSection) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard {
            Text("System Operations & Quick Controls", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
            Text("Gate Status: ${if (appSettings.maintenanceMode) "MAINTENANCE" else "LIVE"}", style = MaterialTheme.typography.bodySmall, color = if (appSettings.maintenanceMode) AdminRedNeon else AdminGreenNeon)
            Text("Min Ver: v${appSettings.minSupportedVersion} • Latest: v${appSettings.latestVersion}", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
            AdminNeonButton("Sync GitHub Release Config", onClick = onSyncGithub)
            AdminNeonButton("Refresh Daily Analytics Snapshot", onClick = onRefreshAnalytics)
            AdminOutlinedButton("Send Test Super Admin Push Alert", onClick = onSendTestAlert, accentColor = AdminCyanNeon, textColor = AdminCyanNeon, modifier = Modifier.fillMaxWidth())
        }
        AdminCard {
            Text("Jump To Core Modules", style = MaterialTheme.typography.titleMedium, color = AdminGreenNeon)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminOutlinedButton("App Version", onClick = { onQuickNavigate(SuperAdminSection.APP_VERSION) }, modifier = Modifier.weight(1f))
                AdminOutlinedButton("Maintenance", onClick = { onQuickNavigate(SuperAdminSection.MAINTENANCE) }, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminOutlinedButton("Payment Config", onClick = { onQuickNavigate(SuperAdminSection.REMOTE_CONFIG) }, modifier = Modifier.weight(1f))
                AdminOutlinedButton("Roles & Push", onClick = { onQuickNavigate(SuperAdminSection.ADMIN_SECURITY) }, modifier = Modifier.weight(1f))
            }
        }
    }
}

// 24. SUPER ADMIN PROFILE
@Composable
fun AdminProfileScreen(
    session: SuperAdminPersistedSession,
    adminDevices: List<AdminDeviceRecord>,
    onLogout: () -> Unit,
    onFeedback: (String) -> Unit
) {
    val thisDev = adminDevices.firstOrNull { it.adminUid == session.adminUid && it.active }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard(borderColor = AdminGreenNeon.copy(alpha = 0.65f)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Operator Profile", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
                AdminStatusBadge("SUPER_ADMIN", AdminGreenNeon)
            }
            Text("Operator: ${session.keyAuthUsername}", style = MaterialTheme.typography.titleMedium, color = AdminGreenNeon)
            Text("App Version: v${BuildConfig.VERSION_NAME} (Code ${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
            Text("Session Expires: ${formatAdminTimestamp(session.expiresAtMillis)}", style = MaterialTheme.typography.bodySmall, color = AdminCyanNeon)
            CopyableFieldRow("Firebase Admin UID", session.adminUid, onFeedback)
            CopyableFieldRow("Session ID", session.sessionId, onFeedback)
            CopyableFieldRow(
                label = "Active FCM Push Device",
                value = thisDev?.deviceModel ?: "Synced on login",
                onCopied = onFeedback,
                valueColor = if (thisDev != null) AdminGreenNeon else AdminAmberNeon
            )
            AdminNeonButton(
                text = "Logout Super Admin Session",
                isDanger = true,
                onClick = onLogout,
                testTag = "admin_profile_logout_btn"
            )
        }
    }
}
