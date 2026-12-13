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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.AdminNotificationEvent
import com.example.data.AdminNotificationPrefs
import com.example.data.AppBannerRecord
import com.example.data.ApplicationSettingsConfig
import com.example.data.BugReportRecord
import com.example.data.NotificationCampaign
import com.example.data.SupportTicketMessageRecord
import com.example.data.SupportTicketRecord

// 6. USER NOTIFICATIONS
@Composable
fun AdminUserNotificationsScreen(
    campaigns: List<NotificationCampaign>,
    onSendCampaign: (title: String, body: String, mode: String, targetUid: String?) -> Unit
) {
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var targetMode by rememberSaveable { mutableStateOf("ALL_USERS") }
    var targetUid by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard {
            Text("Send User Push & In-App Notification", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
            AdminFilterChipsRow(listOf("ALL_USERS", "SINGLE_USER"), targetMode, { targetMode = it })
            if (targetMode == "SINGLE_USER") {
                AdminField(targetUid, { targetUid = it }, "Target Firebase UID")
            }
            AdminField(title, { title = it }, "Notification Title", testTag = "admin_notif_title_input")
            AdminField(body, { body = it }, "Notification Message", singleLine = false, testTag = "admin_notif_body_input")
            AdminNeonButton(
                text = "Dispatch User Notification",
                enabled = title.isNotBlank() && body.isNotBlank() && (targetMode == "ALL_USERS" || targetUid.isNotBlank()),
                onClick = {
                    onSendCampaign(title, body, targetMode, targetUid.takeIf { targetMode == "SINGLE_USER" })
                    title = ""
                    body = ""
                },
                testTag = "admin_send_campaign_btn"
            )
        }

        AdminCard {
            Text("Dispatched Campaigns (${campaigns.size})", style = MaterialTheme.typography.titleMedium, color = AdminTextPrimary)
            campaigns.take(20).forEach { c ->
                HorizontalDivider(color = AdminDivider)
                Text(c.title, style = MaterialTheme.typography.titleSmall, color = AdminGreenNeon)
                Text(c.body, style = MaterialTheme.typography.bodySmall, color = AdminTextPrimary)
                Text("Mode: ${c.targetMode}${if (!c.targetUid.isNullOrBlank()) " -> ${c.targetUid}" else ""}", style = MaterialTheme.typography.labelSmall, color = AdminTextMuted)
            }
        }
    }
}

// 7. ADMIN ACTIVITY NOTIFICATIONS (Real-time + Lock-Screen Safe Prefs + Test Alert)
@Composable
fun AdminActivityNotificationsScreen(
    notifications: List<AdminNotificationEvent>,
    prefs: AdminNotificationPrefs,
    unreadCount: Int,
    onMarkRead: (String) -> Unit,
    onMarkAllRead: () -> Unit,
    onSavePrefs: (AdminNotificationPrefs) -> Unit,
    onSendTest: () -> Unit,
    onNavigateSection: (SuperAdminSection) -> Unit
) {
    var categoryFilter by rememberSaveable { mutableStateOf("ALL") }
    var editPrefs by remember(prefs) { mutableStateOf(prefs) }
    val filtered = remember(notifications, categoryFilter) {
        if (categoryFilter == "ALL") notifications else notifications.filter { it.category.equals(categoryFilter, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard(borderColor = if (unreadCount > 0) AdminRedNeon else AdminGreenNeon.copy(alpha = 0.6f)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Admin Alert Center", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
                AdminStatusBadge("$unreadCount Unread", if (unreadCount > 0) AdminRedNeon else AdminGreenNeon)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminOutlinedButton("Mark All Read", enabled = unreadCount > 0, onClick = onMarkAllRead, modifier = Modifier.weight(1f), accentColor = AdminGreenNeon, textColor = AdminGreenNeon)
                AdminNeonButton("Send Test Alert", onClick = onSendTest, modifier = Modifier.weight(1f), testTag = "admin_test_fcm_btn")
            }
            AdminFilterChipsRow(listOf("ALL", "PAYMENTS", "SUPPORT", "USERS", "WALLET", "SUBSCRIPTIONS", "SYSTEM"), categoryFilter, { categoryFilter = it })
        }

        AdminCard {
            Text("Lock-Screen & Category Preferences", style = MaterialTheme.typography.titleMedium, color = AdminGreenNeon)
            AdminToggleRow("Lock-Screen Safe Preview (Hide Private Details)", editPrefs.lockScreenSafe, { editPrefs = editPrefs.copy(lockScreenSafe = it) })
            AdminToggleRow("Payment Alerts", editPrefs.payments, { editPrefs = editPrefs.copy(payments = it) })
            AdminToggleRow("Support Ticket Alerts", editPrefs.support, { editPrefs = editPrefs.copy(support = it) })
            AdminToggleRow("New User & Account Alerts", editPrefs.users, { editPrefs = editPrefs.copy(users = it) })
            AdminToggleRow("Wallet & Coins Alerts", editPrefs.wallet, { editPrefs = editPrefs.copy(wallet = it) })
            AdminToggleRow("Subscription Alerts", editPrefs.subscriptions, { editPrefs = editPrefs.copy(subscriptions = it) })
            AdminToggleRow("System Health Alerts", editPrefs.system, { editPrefs = editPrefs.copy(system = it) })
            AdminNeonButton("Save Notification Preferences", onClick = { onSavePrefs(editPrefs) })
        }

        filtered.take(50).forEach { ev ->
            val color = when (ev.category.uppercase()) {
                "PAYMENTS", "SYSTEM" -> AdminRedNeon
                "SUPPORT" -> AdminAmberNeon
                else -> AdminGreenNeon
            }
            AdminCard(
                borderColor = if (!ev.read) color else AdminBorderNeon,
                modifier = Modifier.clickable {
                    if (!ev.read) onMarkRead(ev.id)
                    SuperAdminSection.entries.firstOrNull { it.name == ev.adminSection }?.let(onNavigateSection)
                }
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(ev.title, style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary, modifier = Modifier.weight(1f))
                    AdminStatusBadge(if (ev.read) ev.category else "${ev.category} • NEW", color)
                }
                Text(ev.body, style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
                Text("Received: ${formatAdminTimestamp(ev.createdAtMillis)}", style = MaterialTheme.typography.labelSmall, color = AdminCyanNeon)
            }
        }
    }
}

// 8. SUPPORT TICKETS (2-way Chat + 24h Lifecycle + Close/Reopen/Resolve)
@Composable
fun AdminSupportTicketsScreen(
    tickets: List<SupportTicketRecord>,
    selectedTicketId: String?,
    ticketMessages: List<SupportTicketMessageRecord>,
    onSelectTicket: (String?) -> Unit,
    onSendMessage: (SupportTicketRecord, String, String) -> Unit,
    onUpdateLifecycle: (String, String) -> Unit,
    onFeedback: (String) -> Unit
) {
    var statusFilter by rememberSaveable { mutableStateOf("ALL") }
    var replyDraft by rememberSaveable(selectedTicketId) { mutableStateOf("") }
    var targetReplyStatus by rememberSaveable { mutableStateOf("IN_PROGRESS") }

    val filtered = remember(tickets, statusFilter) {
        if (statusFilter == "ALL") tickets else tickets.filter { it.status.equals(statusFilter, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard {
            Text("Support Ticket Desk (${filtered.size})", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
            AdminFilterChipsRow(listOf("ALL", "OPEN", "IN_PROGRESS", "RESOLVED", "CLOSED"), statusFilter, { statusFilter = it })
        }

        if (filtered.isEmpty()) {
            AdminCard { Text("No support tickets matching filter.", style = MaterialTheme.typography.bodyMedium, color = AdminTextMuted) }
        } else {
            filtered.forEach { ticket ->
                val isExpanded = selectedTicketId == ticket.id
                val color = when (ticket.status.uppercase()) {
                    "RESOLVED" -> AdminGreenNeon
                    "IN_PROGRESS" -> AdminAmberNeon
                    else -> AdminRedNeon
                }
                AdminCard(
                    borderColor = if (isExpanded) AdminGreenNeon else color.copy(alpha = 0.6f),
                    modifier = Modifier.clickable { onSelectTicket(if (isExpanded) null else ticket.id) }
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(ticket.subject, style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary, modifier = Modifier.weight(1f))
                        AdminStatusBadge(ticket.status, color)
                    }
                    Text("${ticket.category} • UID #${ticket.uidNumber ?: "---"} • ${ticket.userEmail}", style = MaterialTheme.typography.labelSmall, color = AdminCyanNeon)
                    Text(ticket.message, style = MaterialTheme.typography.bodySmall, color = AdminTextPrimary)
                    if (ticket.expiresAtMillis > 0L) {
                        Text("24h Auto-Delete Schedule: ${formatAdminTimestamp(ticket.expiresAtMillis)}", style = MaterialTheme.typography.labelSmall, color = AdminAmberNeon)
                    }

                    if (isExpanded) {
                        HorizontalDivider(color = AdminDivider)
                        CopyableFieldRow("User Firebase UID", ticket.userId, onFeedback)
                        ticketMessages.forEach { m ->
                            val isAdmin = m.senderRole == "SUPER_ADMIN"
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isAdmin) AdminGreenNeon.copy(alpha = 0.14f) else AdminSurfaceElevated,
                                border = BorderStroke(1.dp, if (isAdmin) AdminGreenNeon.copy(alpha = 0.6f) else AdminBorderNeon),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Text(if (isAdmin) "Super Admin" else m.senderName.ifBlank { "User" }, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = if (isAdmin) AdminGreenNeon else AdminCyanNeon)
                                    Text(m.text, style = MaterialTheme.typography.bodySmall, color = AdminTextPrimary)
                                }
                            }
                        }
                        AdminFilterChipsRow(listOf("IN_PROGRESS", "RESOLVED"), targetReplyStatus, { targetReplyStatus = it })
                        AdminField(replyDraft, { replyDraft = it }, "Reply Message", singleLine = false, testTag = "admin_ticket_reply_input")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AdminNeonButton(
                                text = "Send Reply ($targetReplyStatus)",
                                enabled = replyDraft.isNotBlank(),
                                onClick = {
                                    onSendMessage(ticket, targetReplyStatus, replyDraft)
                                    replyDraft = ""
                                },
                                modifier = Modifier.weight(1f)
                            )
                            val isClosed = ticket.status.uppercase() in setOf("CLOSED", "RESOLVED")
                            AdminOutlinedButton(
                                text = if (isClosed) "Reopen" else "Close Ticket",
                                onClick = { onUpdateLifecycle(ticket.id, if (isClosed) "OPEN" else "CLOSED") },
                                accentColor = if (isClosed) AdminGreenNeon else AdminRedNeon,
                                textColor = if (isClosed) AdminGreenNeon else AdminRedNeon,
                                modifier = Modifier.weight(0.65f)
                            )
                        }
                    }
                }
            }
        }
    }
}

// 14. BANNERS & ANNOUNCEMENTS (Unlimited Add / Edit / Delete + Placement + Schedule)
@Composable
fun AdminBannersAnnouncementsScreen(
    banners: List<AppBannerRecord>,
    onUpsertBanner: (AppBannerRecord) -> Unit,
    onDeleteBanner: (String) -> Unit
) {
    var editingId by rememberSaveable { mutableStateOf("") }
    var placement by rememberSaveable { mutableStateOf("HOME_ANNOUNCEMENT") }
    var title by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    var badgeText by rememberSaveable { mutableStateOf("NEW") }
    var ctaText by rememberSaveable { mutableStateOf("") }
    var ctaUrl by rememberSaveable { mutableStateOf("") }
    var priority by rememberSaveable { mutableStateOf("1") }
    var durationHours by rememberSaveable { mutableStateOf("0") }
    var dismissible by rememberSaveable { mutableStateOf(true) }
    var active by rememberSaveable { mutableStateOf(true) }

    fun resetForm() {
        editingId = ""
        title = ""
        message = ""
        badgeText = "NEW"
        ctaText = ""
        ctaUrl = ""
        priority = (banners.size + 1).toString()
        durationHours = "0"
        dismissible = true
        active = true
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard(borderColor = AdminGreenNeon.copy(alpha = 0.6f)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (editingId.isBlank()) "Create Announcement / Promo Banner" else "Edit Banner", style = MaterialTheme.typography.titleMedium, color = AdminGreenNeon)
                if (editingId.isNotBlank()) AdminOutlinedButton("New", onClick = ::resetForm)
            }
            AdminFilterChipsRow(listOf("HOME_ANNOUNCEMENT", "SUBSCRIPTION_BANNER"), placement, { placement = it })
            AdminField(title, { title = it }, "Banner Title", testTag = "admin_banner_title_input")
            AdminField(message, { message = it }, "Banner Message", singleLine = false)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminField(badgeText, { badgeText = it }, "Badge Text", modifier = Modifier.weight(1f))
                AdminField(priority, { priority = it }, "Priority", modifier = Modifier.weight(0.6f))
                AdminField(durationHours, { durationHours = it }, "Hours (0=∞)", modifier = Modifier.weight(0.8f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminField(ctaText, { ctaText = it }, "CTA Button Label", modifier = Modifier.weight(1f))
                AdminField(ctaUrl, { ctaUrl = it }, "CTA HTTPS URL", modifier = Modifier.weight(1f))
            }
            AdminToggleRow("Dismissible by User", dismissible, { dismissible = it })
            AdminToggleRow("Banner Active", active, { active = it })
            AdminNeonButton(
                text = if (editingId.isBlank()) "Publish Banner" else "Save Banner Changes",
                enabled = title.isNotBlank(),
                onClick = {
                    val now = System.currentTimeMillis()
                    val hrs = durationHours.toLongOrNull() ?: 0L
                    onUpsertBanner(
                        AppBannerRecord(
                            id = editingId,
                            placement = placement,
                            title = title.trim(),
                            message = message.trim(),
                            badgeText = badgeText.trim(),
                            ctaText = ctaText.trim(),
                            ctaUrl = ctaUrl.trim(),
                            priority = priority.toIntOrNull() ?: 1,
                            startsAtMillis = if (hrs > 0L) now else 0L,
                            expiresAtMillis = if (hrs > 0L) now + hrs * 3_600_000L else 0L,
                            dismissible = dismissible,
                            active = active
                        )
                    )
                    resetForm()
                },
                testTag = "admin_save_banner_btn"
            )
        }

        banners.forEach { b ->
            AdminCard(borderColor = if (b.active) AdminGreenNeon.copy(alpha = 0.55f) else AdminRedNeon.copy(alpha = 0.55f)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(b.title, style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary)
                        Text("${b.placement} • Priority #${b.priority}", style = MaterialTheme.typography.labelSmall, color = AdminCyanNeon)
                    }
                    AdminStatusBadge(if (b.active) "ACTIVE" else "OFF", if (b.active) AdminGreenNeon else AdminRedNeon)
                }
                if (b.message.isNotBlank()) Text(b.message, style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AdminOutlinedButton(
                        text = "Edit",
                        onClick = {
                            editingId = b.id
                            placement = b.placement
                            title = b.title
                            message = b.message
                            badgeText = b.badgeText
                            ctaText = b.ctaText
                            ctaUrl = b.ctaUrl
                            priority = b.priority.toString()
                            dismissible = b.dismissible
                            active = b.active
                        },
                        accentColor = AdminGreenNeon,
                        textColor = AdminGreenNeon,
                        modifier = Modifier.weight(1f)
                    )
                    AdminNeonButton("Delete", isDanger = true, onClick = { onDeleteBanner(b.id) }, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

// 25. BUG FIXER & REWARDS
@Composable
fun AdminBugFixerScreen(
    bugReports: List<BugReportRecord>,
    appSettings: ApplicationSettingsConfig,
    onUpdateBugReport: (BugReportRecord, String, String, Int) -> Unit,
    onSaveSettings: (ApplicationSettingsConfig) -> Unit,
    onFeedback: (String) -> Unit
) {
    var statusFilter by rememberSaveable { mutableStateOf("ALL") }
    var selectedBugId by rememberSaveable { mutableStateOf<String?>(null) }
    var rewardBannerText by remember(appSettings.bugFinderRewardText) { mutableStateOf(appSettings.bugFinderRewardText) }
    var rewardBannerCoins by remember(appSettings.bugFinderRewardCoins) { mutableStateOf(appSettings.bugFinderRewardCoins.toString()) }
    var adminNote by rememberSaveable(selectedBugId) { mutableStateOf("") }
    var targetStatus by rememberSaveable(selectedBugId) { mutableStateOf("FIXED") }
    var grantCoinsText by remember(selectedBugId, appSettings.bugFinderRewardCoins) {
        mutableStateOf(appSettings.bugFinderRewardCoins.toString())
    }

    val filtered = remember(bugReports, statusFilter) {
        if (statusFilter == "ALL") bugReports else bugReports.filter { it.status.equals(statusFilter, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard(borderColor = AdminGreenNeon.copy(alpha = 0.65f)) {
            Text("Bug Finder Reward Configuration", style = MaterialTheme.typography.titleMedium, color = AdminGreenNeon)
            AdminField(
                value = rewardBannerText,
                onValueChange = { rewardBannerText = it },
                label = "Reward Banner Text (Shown in Main App)",
                singleLine = false,
                testTag = "admin_bug_reward_text_input"
            )
            AdminField(
                value = rewardBannerCoins,
                onValueChange = { rewardBannerCoins = it.filter(Char::isDigit) },
                label = "Default Reward Love Points",
                testTag = "admin_bug_reward_coins_input"
            )
            AdminNeonButton(
                text = "Save Bug Finder Reward Text",
                onClick = {
                    onSaveSettings(
                        appSettings.copy(
                            bugFinderRewardText = rewardBannerText.trim(),
                            bugFinderRewardCoins = rewardBannerCoins.toIntOrNull() ?: appSettings.bugFinderRewardCoins
                        )
                    )
                },
                testTag = "admin_save_bug_reward_btn"
            )
        }

        AdminCard {
            Text("Reported Bugs Queue (${filtered.size}/${bugReports.size})", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
            AdminFilterChipsRow(listOf("ALL", "OPEN", "IN_REVIEW", "FIXED", "REJECTED"), statusFilter, { statusFilter = it })
        }

        if (filtered.isEmpty()) {
            AdminCard { Text("No bug reports matching filter.", style = MaterialTheme.typography.bodyMedium, color = AdminTextMuted) }
        } else {
            filtered.forEach { bug ->
                val expanded = selectedBugId == bug.id
                val color = when (bug.status.uppercase()) {
                    "FIXED" -> AdminGreenNeon
                    "IN_REVIEW" -> AdminAmberNeon
                    else -> AdminRedNeon
                }
                AdminCard(
                    borderColor = if (expanded) AdminGreenNeon else color.copy(alpha = 0.6f),
                    modifier = Modifier.clickable { selectedBugId = if (expanded) null else bug.id }
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(bug.title, style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary, modifier = Modifier.weight(1f))
                        AdminStatusBadge(bug.status, color)
                    }
                    Text("UID #${bug.uidNumber ?: "---"} • ${bug.userEmail} • v${bug.appVersion.ifBlank { "?" }}", style = MaterialTheme.typography.labelSmall, color = AdminCyanNeon)
                    Text(bug.description, style = MaterialTheme.typography.bodySmall, color = AdminTextPrimary)
                    if (bug.rewardCoinsGranted > 0) {
                        Text("Rewarded: +${bug.rewardCoinsGranted} LP", style = MaterialTheme.typography.labelSmall, color = AdminGreenNeon)
                    }
                    if (bug.adminNote.isNotBlank()) {
                        Text("Admin Note: ${bug.adminNote}", style = MaterialTheme.typography.labelSmall, color = AdminAmberNeon)
                    }

                    if (expanded) {
                        HorizontalDivider(color = AdminDivider)
                        CopyableFieldRow("Reporter Firebase UID", bug.userId, onFeedback)
                        AdminFilterChipsRow(listOf("IN_REVIEW", "FIXED", "REJECTED"), targetStatus, { targetStatus = it })
                        AdminField(adminNote, { adminNote = it }, "Developer / Admin Response", singleLine = false, testTag = "admin_bug_note_input")
                        AdminField(grantCoinsText, { grantCoinsText = it.filter(Char::isDigit) }, "Grant Love Points (0 = status only)", testTag = "admin_bug_grant_coins_input")
                        AdminNeonButton(
                            text = "Update Bug ($targetStatus) & Notify User",
                            onClick = {
                                val coins = grantCoinsText.toIntOrNull() ?: 0
                                onUpdateBugReport(bug, targetStatus, adminNote, coins)
                                selectedBugId = null
                            },
                            testTag = "admin_bug_update_btn"
                        )
                    }
                }
            }
        }
    }
}

