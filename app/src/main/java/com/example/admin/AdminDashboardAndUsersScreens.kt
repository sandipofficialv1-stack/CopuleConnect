package com.example.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.AdminManagedUserRow
import com.example.data.ApplicationSettingsConfig
import com.example.data.DailyAnalyticsRecord
import com.example.data.PartnerConnection
import com.example.data.PaymentRequestRecord
import com.example.data.SupportTicketRecord
import com.example.data.UserActivityLogRecord
import com.example.data.UserModerationLogRecord

// 1. OVERVIEW & KPI
@Composable
fun AdminOverviewScreen(
    managedUsers: List<AdminManagedUserRow>,
    connections: List<PartnerConnection>,
    paymentRequests: List<PaymentRequestRecord>,
    supportTickets: List<SupportTicketRecord>,
    appSettings: ApplicationSettingsConfig,
    analytics: List<DailyAnalyticsRecord>,
    analyticsRange: AnalyticsRangeFilter,
    onRangeChange: (AnalyticsRangeFilter) -> Unit,
    onQuickNavigate: (SuperAdminSection) -> Unit,
    onRefreshAnalytics: () -> Unit
) {
    var uidSearch by rememberSaveable { mutableStateOf("") }
    val totalUsers = managedUsers.size
    val verifiedNumeric = managedUsers.count { it.user.uidNumber != null }
    val activeUids = managedUsers.count { (it.wallet?.accountStatus ?: it.user.accountStatus) == "ACTIVE" }
    val flaggedUids = totalUsers - activeUids
    val latestUid = managedUsers.maxOfOrNull { it.user.uidNumber ?: 0L }?.takeIf { it > 0L }
    val activeConns = connections.count { it.isActive() }
    val pendingPay = paymentRequests.count { it.status == "PENDING" }
    val openTickets = supportTickets.count { it.status !in setOf("RESOLVED", "CLOSED") }
    val totalCoins = managedUsers.sumOf { it.wallet?.balance?.toLong() ?: it.user.lovePoints.toLong() }

    val matchingQuickUsers = remember(managedUsers, uidSearch) {
        val q = uidSearch.trim().lowercase()
        if (q.isEmpty()) emptyList()
        else managedUsers.filter { row ->
            row.user.uidNumber?.toString()?.contains(q) == true ||
                row.user.email.orEmpty().lowercase().contains(q) ||
                row.user.displayName.lowercase().contains(q) ||
                row.user.connectionCode.lowercase().contains(q)
        }.take(6)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RedGreenUidCenterCard(
            totalUsers = totalUsers,
            verifiedNumericCount = verifiedNumeric,
            activeUids = activeUids,
            flaggedUids = flaggedUids,
            latestUidNumber = latestUid,
            uidSearchQuery = uidSearch,
            onUidSearchChange = { uidSearch = it }
        )

        if (matchingQuickUsers.isNotEmpty()) {
            AdminCard(borderColor = AdminGreenNeon) {
                Text("Quick Lookup (${matchingQuickUsers.size})", style = MaterialTheme.typography.titleSmall, color = AdminGreenNeon)
                matchingQuickUsers.forEach { row ->
                    val status = row.wallet?.accountStatus ?: row.user.accountStatus
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = AdminSurfaceElevated,
                        border = BorderStroke(1.dp, if (status == "ACTIVE") AdminGreenNeon.copy(alpha = 0.5f) else AdminRedNeon.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onQuickNavigate(SuperAdminSection.USERS) }
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("#${row.user.uidNumber ?: "---"} • ${row.user.displayName}", style = MaterialTheme.typography.labelLarge, color = AdminTextPrimary)
                                Text("${row.user.email.orEmpty()} • ${row.wallet?.balance ?: row.user.lovePoints} LP", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
                            }
                            AdminStatusBadge(status, if (status == "ACTIVE") AdminGreenNeon else AdminRedNeon)
                        }
                    }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AdminKpiTile("Total Users", totalUsers.toString(), AdminGreenNeon, Modifier.weight(1f)) { onQuickNavigate(SuperAdminSection.USERS) }
            AdminKpiTile("Total Coins (LP)", totalCoins.toString(), AdminCyanNeon, Modifier.weight(1f)) { onQuickNavigate(SuperAdminSection.COIN_WALLET) }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AdminKpiTile("Active Links", activeConns.toString(), AdminGreenNeon, Modifier.weight(1f)) { onQuickNavigate(SuperAdminSection.CONNECTIONS) }
            AdminKpiTile("Pending Payments", pendingPay.toString(), if (pendingPay > 0) AdminRedNeon else AdminGreenNeon, Modifier.weight(1f)) { onQuickNavigate(SuperAdminSection.PAYMENTS) }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AdminKpiTile("Open Tickets", openTickets.toString(), if (openTickets > 0) AdminRedNeon else AdminGreenNeon, Modifier.weight(1f)) { onQuickNavigate(SuperAdminSection.SUPPORT_TICKETS) }
            AdminKpiTile("Gate Version", "v${appSettings.latestVersion}", AdminAmberNeon, Modifier.weight(1f)) { onQuickNavigate(SuperAdminSection.APP_VERSION) }
        }

        AdminCard {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("System Gate Status", style = MaterialTheme.typography.titleMedium, color = AdminTextPrimary)
                AdminStatusBadge(
                    text = if (appSettings.maintenanceMode) "MAINTENANCE" else "ONLINE",
                    color = if (appSettings.maintenanceMode) AdminRedNeon else AdminGreenNeon
                )
            }
            Text(
                text = "Min v${appSettings.minSupportedVersion} • Latest v${appSettings.latestVersion} • Mandatory=${appSettings.mandatoryUpdate}",
                style = MaterialTheme.typography.bodySmall,
                color = AdminTextMuted
            )
            AdminNeonButton("Refresh Daily Analytics Snapshot", onClick = onRefreshAnalytics, testTag = "admin_refresh_analytics_btn")
        }

        AnalyticsRangeBar(selected = analyticsRange, onSelect = onRangeChange)
        val sliced = analytics.takeLast(analyticsRange.days.coerceAtLeast(1))
        AdminLineChartCard(
            title = "User Growth (${analyticsRange.label})",
            values = sliced.map { it.totalUsers.toFloat() }.ifEmpty { listOf(totalUsers.toFloat()) },
            labels = sliced.map { it.dayKey }.ifEmpty { listOf("Today") },
            lineColor = AdminGreenNeon
        )
        val zeroCoinUsers = managedUsers.count { (it.wallet?.balance ?: it.user.lovePoints) <= 0 }
        AdminDonutChartCard("Account & Coin Health", activeUids, flaggedUids, zeroCoinUsers)
    }
}

// 2. USER MANAGEMENT
@Composable
fun AdminUsersManagementScreen(
    managedUsers: List<AdminManagedUserRow>,
    onSetModeration: (targetUid: String, newStatus: String, durationHours: Double, reason: String) -> Unit,
    onSeparateWalletAction: (targetUid: String, actionType: String, amount: Int, days: Int, reason: String) -> Unit,
    onSetAdminRole: (targetUid: String, makeSuperAdmin: Boolean) -> Unit,
    onFeedback: (String) -> Unit,
    onSendUpdateAlert: (targetUid: String) -> Unit = {}
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var statusFilter by rememberSaveable { mutableStateOf("ALL") }
    var pageLimit by rememberSaveable { mutableIntStateOf(20) }
    var selectedUser by remember { mutableStateOf<AdminManagedUserRow?>(null) }

    var walletAmount by rememberSaveable { mutableStateOf("30") }
    var walletDays by rememberSaveable { mutableStateOf("2") }
    var walletReason by rememberSaveable { mutableStateOf("Super Admin adjustment") }

    val filtered = remember(managedUsers, searchQuery, statusFilter) {
        val q = searchQuery.trim().lowercase()
        managedUsers.filter { row ->
            val st = row.wallet?.accountStatus ?: row.user.accountStatus
            val matchesStatus = statusFilter == "ALL" || st.equals(statusFilter, ignoreCase = true)
            val matchesSearch = q.isEmpty() ||
                row.user.uidNumber?.toString()?.contains(q) == true ||
                row.user.email.orEmpty().lowercase().contains(q) ||
                row.user.displayName.lowercase().contains(q) ||
                row.user.connectionCode.lowercase().contains(q) ||
                row.user.userId.lowercase().contains(q)
            matchesStatus && matchesSearch
        }
    }

    selectedUser?.let { row ->
        val uid = row.user.userId.ifBlank { row.user.id }
        val status = row.wallet?.accountStatus ?: row.user.accountStatus
        val balance = row.wallet?.balance ?: row.user.lovePoints
        val installedVersion = row.user.appVersion.ifBlank { row.wallet?.appVersion.orEmpty().ifBlank { "unknown" } }
        AlertDialog(
            onDismissRequest = { selectedUser = null },
            containerColor = AdminSurfaceNavy,
            titleContentColor = AdminTextPrimary,
            textContentColor = AdminTextPrimary,
            title = { Text("#${row.user.uidNumber ?: "---"} • ${row.user.displayName}") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CopyableFieldRow("Firebase UID", uid, onFeedback)
                    CopyableFieldRow("Email", row.user.email.orEmpty(), onFeedback)
                    CopyableFieldRow("Connection Code", row.user.connectionCode, onFeedback)
                    Text("App Version: v$installedVersion • Code ${row.user.versionCode}", style = MaterialTheme.typography.labelMedium, color = AdminCyanNeon)
                    Text("Current Balance: $balance LP • Status: $status • Active Links: ${row.activeConnectionCount}", style = MaterialTheme.typography.labelLarge, color = AdminGreenNeon)
                    row.activeSubscription?.let { sub ->
                        Text("Active Plan: ${sub.tierName} (Ends ${formatAdminTimestamp(sub.expiresAtMillis)})", style = MaterialTheme.typography.bodySmall, color = AdminCyanNeon)
                    }

                    AdminNeonButton(
                        text = "Send Update Alert to Device",
                        onClick = {
                            onSendUpdateAlert(uid)
                            selectedUser = null
                        },
                        testTag = "admin_send_user_update_alert_btn"
                    )

                    HorizontalDivider(color = AdminDivider)
                    AdminField(walletAmount, { walletAmount = it }, "Coin Amount", testTag = "admin_wallet_delta_input")
                    AdminField(walletDays, { walletDays = it }, "Extra Days (Credit/Gift)", testTag = "admin_wallet_days_input")
                    AdminField(walletReason, { walletReason = it }, "Reason", testTag = "admin_wallet_reason_input")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AdminNeonButton(
                            text = "Credit +",
                            onClick = {
                                onSeparateWalletAction(uid, "CREDIT", walletAmount.toIntOrNull() ?: 10, walletDays.toIntOrNull() ?: 0, walletReason)
                                selectedUser = null
                            },
                            modifier = Modifier.weight(1f),
                            testTag = "admin_apply_wallet_btn"
                        )
                        AdminNeonButton(
                            text = "Debit -",
                            isDanger = true,
                            onClick = {
                                onSeparateWalletAction(uid, "DEBIT", walletAmount.toIntOrNull() ?: 10, 0, walletReason)
                                selectedUser = null
                            },
                            modifier = Modifier.weight(1f),
                            testTag = "admin_debit_wallet_btn"
                        )
                    }

                    HorizontalDivider(color = AdminDivider)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AdminNeonButton("Activate", onClick = { onSetModeration(uid, "ACTIVE", 0.0, "Reactivated"); selectedUser = null }, modifier = Modifier.weight(1f))
                        AdminNeonButton("Suspend 24h", isDanger = true, onClick = { onSetModeration(uid, "SUSPENDED", 24.0, "Suspended by Super Admin"); selectedUser = null }, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AdminOutlinedButton("Ban User", onClick = { onSetModeration(uid, "BANNED", 0.0, "Permanent ban"); selectedUser = null }, accentColor = AdminRedNeon, textColor = AdminRedNeon, modifier = Modifier.weight(1f))
                        AdminOutlinedButton("Grant Admin", onClick = { onSetAdminRole(uid, true); selectedUser = null }, accentColor = AdminGreenNeon, textColor = AdminGreenNeon, modifier = Modifier.weight(1f))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedUser = null }) { Text("Close", color = AdminTextMuted) }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard {
            Text("Users Directory (${filtered.size}/${managedUsers.size})", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
            AdminField(searchQuery, { searchQuery = it }, "Search UID #, Email, Name, or Code", testTag = "admin_users_search_input")
            AdminFilterChipsRow(listOf("ALL", "ACTIVE", "SUSPENDED", "BANNED"), statusFilter, { statusFilter = it })
        }

        filtered.take(pageLimit).forEach { row ->
            val st = row.wallet?.accountStatus ?: row.user.accountStatus
            val uid = row.user.userId.ifBlank { row.user.id }
            val bal = row.wallet?.balance ?: row.user.lovePoints
            val installedVer = row.user.appVersion.ifBlank { row.wallet?.appVersion.orEmpty().ifBlank { "unknown" } }
            val color = when (st) {
                "ACTIVE" -> AdminGreenNeon
                "SUSPENDED" -> AdminAmberNeon
                else -> AdminRedNeon
            }
            AdminCard(borderColor = color.copy(alpha = 0.6f), modifier = Modifier.clickable { selectedUser = row }) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("#${row.user.uidNumber ?: "---"} • ${row.user.displayName}", style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary)
                        Text("${row.user.email.orEmpty()} • $uid", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = AdminTextMuted)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        AdminStatusBadge("v$installedVer", AdminCyanNeon)
                        AdminStatusBadge(st, color)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("$bal LP • Links: ${row.activeConnectionCount}", style = MaterialTheme.typography.labelMedium, color = AdminGreenNeon)
                    Text("Code: ${row.user.connectionCode}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = AdminCyanNeon)
                }
                AdminOutlinedButton(
                    text = "Send Update Notification (v$installedVer)",
                    onClick = { onSendUpdateAlert(uid) },
                    accentColor = AdminCyanNeon,
                    textColor = AdminCyanNeon,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "admin_user_update_btn_$uid"
                )
            }
        }

        if (filtered.size > pageLimit) {
            AdminNeonButton("Load More (${filtered.size - pageLimit} left)", onClick = { pageLimit += 20 })
        }
    }
}

// 3. UID CENTER & LOOKUP
@Composable
fun AdminUidCenterScreen(
    managedUsers: List<AdminManagedUserRow>,
    onFeedback: (String) -> Unit,
    onOpenUsers: () -> Unit
) {
    var uidQuery by rememberSaveable { mutableStateOf("") }
    val total = managedUsers.size
    val numericCount = managedUsers.count { it.user.uidNumber != null }
    val active = managedUsers.count { (it.wallet?.accountStatus ?: it.user.accountStatus) == "ACTIVE" }
    val flagged = total - active
    val latestUid = managedUsers.maxOfOrNull { it.user.uidNumber ?: 0L }?.takeIf { it > 0L }

    val matches = remember(managedUsers, uidQuery) {
        val q = uidQuery.trim().lowercase()
        if (q.isBlank()) managedUsers.take(15)
        else managedUsers.filter { row ->
            row.user.uidNumber?.toString()?.contains(q) == true ||
                row.user.userId.lowercase().contains(q) ||
                row.user.connectionCode.lowercase().contains(q) ||
                row.user.email.orEmpty().lowercase().contains(q)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RedGreenUidCenterCard(total, numericCount, active, flagged, latestUid, uidQuery, { uidQuery = it })

        matches.take(25).forEach { row ->
            val uid = row.user.userId.ifBlank { row.user.id }
            val status = row.wallet?.accountStatus ?: row.user.accountStatus
            AdminCard(borderColor = if (status == "ACTIVE") AdminGreenNeon.copy(alpha = 0.55f) else AdminRedNeon.copy(alpha = 0.7f)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("UID #${row.user.uidNumber ?: "Pending"} • ${row.user.displayName}", style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary)
                    AdminStatusBadge(status, if (status == "ACTIVE") AdminGreenNeon else AdminRedNeon)
                }
                CopyableFieldRow("Numeric UID", row.user.uidNumber?.toString() ?: "Not Assigned", onFeedback)
                CopyableFieldRow("Firebase UID", uid, onFeedback)
                CopyableFieldRow("Connection Code", row.user.connectionCode, onFeedback)
                AdminOutlinedButton("Manage in Users Directory", onClick = onOpenUsers, accentColor = AdminGreenNeon, textColor = AdminGreenNeon, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

// 4. USER ACTIVITY
@Composable
fun AdminUserActivityScreen(
    activityLogs: List<UserActivityLogRecord>,
    managedUsers: List<AdminManagedUserRow>,
    onFeedback: (String) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(activityLogs, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) activityLogs else activityLogs.filter {
            it.userId.lowercase().contains(q) || it.category.lowercase().contains(q) ||
                it.action.lowercase().contains(q) || it.details.lowercase().contains(q)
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
            Text("User Activity & Telemetry Feed (${filtered.size})", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
            Text("Online users: ${managedUsers.count { it.user.onlineStatus == "ONLINE" }} / ${managedUsers.size}", style = MaterialTheme.typography.bodySmall, color = AdminGreenNeon)
            AdminField(query, { query = it }, "Filter by UID, Category, or Action", testTag = "admin_activity_search_input")
        }
        if (filtered.isEmpty()) {
            AdminCard {
                Text("No recorded activity logs matching filter.", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
            }
        } else {
            filtered.take(50).forEach { item ->
                AdminCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(item.action.ifBlank { "EVENT" }, style = MaterialTheme.typography.titleSmall, color = AdminGreenNeon)
                        AdminStatusBadge(item.category.ifBlank { "GENERAL" }, AdminCyanNeon)
                    }
                    Text(item.details, style = MaterialTheme.typography.bodySmall, color = AdminTextPrimary)
                    CopyableFieldRow("User ID", item.userId, onFeedback)
                }
            }
        }
    }
}

// 17. BAN & SUSPENSION
@Composable
fun AdminBanSuspensionScreen(
    managedUsers: List<AdminManagedUserRow>,
    moderationLogs: List<UserModerationLogRecord>,
    onSetModeration: (targetUid: String, newStatus: String, durationHours: Double, reason: String) -> Unit,
    onFeedback: (String) -> Unit
) {
    var targetUidInput by rememberSaveable { mutableStateOf("") }
    var targetStatus by rememberSaveable { mutableStateOf("SUSPENDED") }
    var hoursInput by rememberSaveable { mutableStateOf("24") }
    var reasonInput by rememberSaveable { mutableStateOf("Policy violation review") }

    val restrictedUsers = remember(managedUsers) {
        managedUsers.filter { (it.wallet?.accountStatus ?: it.user.accountStatus) != "ACTIVE" }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard(borderColor = AdminRedNeon.copy(alpha = 0.7f)) {
            Text("Ban & Suspension Controls", style = MaterialTheme.typography.titleLarge, color = AdminRedNeon)
            AdminField(targetUidInput, { targetUidInput = it }, "Target Firebase UID or Select Below", testTag = "admin_ban_uid_input")
            AdminFilterChipsRow(listOf("SUSPENDED", "BANNED", "ACTIVE"), targetStatus, { targetStatus = it }, selectedColor = if (targetStatus == "ACTIVE") AdminGreenNeon else AdminRedNeon)
            if (targetStatus == "SUSPENDED") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("12" to "12h", "24" to "24h", "72" to "3d", "168" to "7d").forEach { (h, lbl) ->
                        AdminOutlinedButton(lbl, onClick = { hoursInput = h }, accentColor = AdminAmberNeon, textColor = AdminAmberNeon, modifier = Modifier.weight(1f))
                    }
                }
                AdminField(hoursInput, { hoursInput = it }, "Suspension Duration (Hours)", testTag = "admin_ban_hours_input")
            }
            AdminField(reasonInput, { reasonInput = it }, "Moderation Reason", singleLine = false, testTag = "admin_ban_reason_input")
            AdminNeonButton(
                text = if (targetStatus == "ACTIVE") "Reactivate User" else "Apply $targetStatus",
                isDanger = targetStatus != "ACTIVE",
                enabled = targetUidInput.isNotBlank(),
                onClick = {
                    val hrs = if (targetStatus == "SUSPENDED") (hoursInput.toDoubleOrNull() ?: 24.0) else 0.0
                    onSetModeration(targetUidInput.trim(), targetStatus, hrs, reasonInput)
                },
                testTag = "admin_apply_moderation_btn"
            )
        }

        AdminCard {
            Text("Currently Restricted Accounts (${restrictedUsers.size})", style = MaterialTheme.typography.titleMedium, color = AdminRedNeon)
            if (restrictedUsers.isEmpty()) {
                Text("No suspended or banned users right now.", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
            } else {
                restrictedUsers.forEach { row ->
                    val uid = row.user.userId.ifBlank { row.user.id }
                    val st = row.wallet?.accountStatus ?: row.user.accountStatus
                    AdminCard(borderColor = AdminRedNeon.copy(alpha = 0.6f)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("#${row.user.uidNumber ?: "---"} • ${row.user.displayName}", style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary)
                            AdminStatusBadge(st, AdminRedNeon)
                        }
                        if (row.user.banReason.isNotBlank()) {
                            Text("Reason: ${row.user.banReason}", style = MaterialTheme.typography.bodySmall, color = AdminAmberNeon)
                        }
                        if (row.user.banExpiresAtMillis > 0L) {
                            Text("Expires: ${formatAdminTimestamp(row.user.banExpiresAtMillis)}", style = MaterialTheme.typography.labelSmall, color = AdminTextMuted)
                        }
                        CopyableFieldRow("Firebase UID", uid, onFeedback)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AdminOutlinedButton("Select UID", onClick = { targetUidInput = uid }, modifier = Modifier.weight(1f))
                            AdminNeonButton("Reactivate", onClick = { onSetModeration(uid, "ACTIVE", 0.0, "Reactivated by Super Admin") }, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        AdminCard {
            Text("Moderation History (${moderationLogs.size})", style = MaterialTheme.typography.titleMedium, color = AdminTextPrimary)
            moderationLogs.take(20).forEach { log ->
                Text("• [${log.action}] ${log.userId} (${log.durationHours}h) — ${log.reason}", style = MaterialTheme.typography.labelSmall, color = AdminTextMuted)
            }
        }
    }
}
