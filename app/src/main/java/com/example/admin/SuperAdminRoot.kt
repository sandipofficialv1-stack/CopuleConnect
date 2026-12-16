package com.example.admin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.CardMembership
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MonetizationOn
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

enum class SuperAdminSection(val title: String, val icon: ImageVector) {
    OVERVIEW("1. Overview & KPI", Icons.Rounded.Dashboard),
    USERS("2. User Management", Icons.Rounded.Group),
    UID_CENTER("3. UID Center & Lookup", Icons.Rounded.Badge),
    USER_ACTIVITY("4. User Activity", Icons.Rounded.Timeline),
    CONNECTIONS("5. Partner Connections", Icons.Rounded.Link),
    USER_NOTIFICATIONS("6. User Notifications", Icons.Rounded.Campaign),
    ADMIN_NOTIFICATIONS("7. Admin Alerts & FCM", Icons.Rounded.NotificationsActive),
    SUPPORT_TICKETS("8. Support Tickets", Icons.Rounded.SupportAgent),
    SUBSCRIPTIONS("9. Subscriptions", Icons.Rounded.CardMembership),
    FREE_REWARDS("10. Free Rewards", Icons.Rounded.CardGiftcard),
    PAYMENTS("11. Payments Queue", Icons.Rounded.Payments),
    COIN_WALLET("12. Coins Wallet Ledger", Icons.Rounded.MonetizationOn),
    MEMBERSHIPS("13. Memberships", Icons.Rounded.Badge),
    ANNOUNCEMENTS("14. Banners & Promos", Icons.Rounded.ViewCarousel),
    APP_VERSION("15. App Version & OTA", Icons.Rounded.SystemUpdate),
    MAINTENANCE("16. Maintenance Gate", Icons.Rounded.Build),
    BAN_SUSPENSION("17. Ban & Suspension", Icons.Rounded.Block),
    REMOTE_CONFIG("18. Remote Config", Icons.Rounded.Tune),
    SYSTEM_HEALTH("19. System Health", Icons.Rounded.HealthAndSafety),
    AUDIT_LOGS("20. Audit Logs", Icons.Rounded.History),
    BACKUP_RECOVERY("21. Backup & Recovery", Icons.Rounded.Backup),
    ADMIN_SECURITY("22. Security & Roles", Icons.Rounded.Security),
    SYSTEM_SETTINGS("23. System Settings", Icons.Rounded.Settings),
    ADMIN_PROFILE("24. Operator Profile", Icons.Rounded.AccountCircle),
    BUG_FIXER("25. Bug Fixer & Rewards", Icons.Rounded.BugReport)
}

@Composable
fun SuperAdminLoginDialog(
    visible: Boolean,
    isBusy: Boolean,
    errorText: String?,
    onDismiss: () -> Unit,
    onSubmit: (licenseKey: String) -> Unit
) {
    if (!visible) return
    var licenseKey by rememberSaveable { mutableStateOf("") }
    var revealKey by rememberSaveable { mutableStateOf(false) }

    SuperAdminTheme {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = AdminSurfaceNavy,
            titleContentColor = AdminTextPrimary,
            textContentColor = AdminTextPrimary,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.testTag("super_admin_login_dialog"),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null, tint = AdminGreenNeon)
                    Text("Super Admin Key Login", style = MaterialTheme.typography.titleLarge)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter your KeyAuth License Key. Authorized SUPER_ADMIN Google accounts only.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AdminTextMuted
                    )
                    AdminField(
                        value = licenseKey,
                        onValueChange = { licenseKey = it },
                        label = "KeyAuth License Key",
                        visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                        testTag = "super_admin_license_key_input"
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { revealKey = !revealKey }) {
                            Text(if (revealKey) "Hide Key" else "Show Key", style = MaterialTheme.typography.labelSmall, color = AdminGreenNeon)
                        }
                    }
                    if (!errorText.isNullOrBlank()) {
                        Text(errorText, style = MaterialTheme.typography.bodySmall, color = AdminRedNeon)
                    }
                    if (isBusy) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = AdminGreenNeon,
                            trackColor = AdminBorderNeon
                        )
                    }
                    AdminNeonButton(
                        text = if (isBusy) "Verifying Key..." else "Unlock Super Admin",
                        enabled = !isBusy && licenseKey.isNotBlank(),
                        onClick = { onSubmit(licenseKey) },
                        testTag = "super_admin_login_submit_btn"
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text("Cancel", color = AdminRedNeon) }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuperAdminRoot(
    session: SuperAdminPersistedSession,
    adminViewModel: SuperAdminViewModel,
    initialSectionName: String? = null,
    initialTargetId: String? = null,
    onConsumeInitialNavigation: () -> Unit = {}
) {
    val managedUsers by adminViewModel.managedUsers.collectAsStateWithLifecycle()
    val connections by adminViewModel.connections.collectAsStateWithLifecycle()
    val paymentRequests by adminViewModel.paymentRequests.collectAsStateWithLifecycle()
    val rewards by adminViewModel.rewards.collectAsStateWithLifecycle()
    val rewardClaims by adminViewModel.rewardClaims.collectAsStateWithLifecycle()
    val packages by adminViewModel.packages.collectAsStateWithLifecycle()
    val appBanners by adminViewModel.appBanners.collectAsStateWithLifecycle()
    val campaigns by adminViewModel.campaigns.collectAsStateWithLifecycle()
    val appSettings by adminViewModel.appSettings.collectAsStateWithLifecycle()
    val upcomingFeatures by adminViewModel.upcomingFeatures.collectAsStateWithLifecycle()
    val supportTickets by adminViewModel.supportTickets.collectAsStateWithLifecycle()
    val selectedTicketId by adminViewModel.selectedTicketId.collectAsStateWithLifecycle()
    val selectedTicketMessages by adminViewModel.selectedTicketMessages.collectAsStateWithLifecycle()
    val adminNotifications by adminViewModel.adminNotifications.collectAsStateWithLifecycle()
    val unreadAdminCount by adminViewModel.unreadAdminNotificationCount.collectAsStateWithLifecycle()
    val adminNotifPrefs by adminViewModel.adminNotificationPrefs.collectAsStateWithLifecycle()
    val adminRoles by adminViewModel.adminRoles.collectAsStateWithLifecycle()
    val adminDevices by adminViewModel.adminDevices.collectAsStateWithLifecycle()
    val adminSessions by adminViewModel.adminSessions.collectAsStateWithLifecycle()
    val moderationLogs by adminViewModel.moderationLogs.collectAsStateWithLifecycle()
    val userActivityLogs by adminViewModel.userActivityLogs.collectAsStateWithLifecycle()
    val backupRecords by adminViewModel.backupRecords.collectAsStateWithLifecycle()
    val errorLogs by adminViewModel.errorLogs.collectAsStateWithLifecycle()
    val auditLogs by adminViewModel.auditLogs.collectAsStateWithLifecycle()
    val dailyAnalytics by adminViewModel.dailyAnalytics.collectAsStateWithLifecycle()
    val analyticsRange by adminViewModel.analyticsRange.collectAsStateWithLifecycle()
    val walletTransactions by adminViewModel.walletTransactions.collectAsStateWithLifecycle()
    val userSubscriptions by adminViewModel.userSubscriptions.collectAsStateWithLifecycle()
    val bugReports by adminViewModel.bugReports.collectAsStateWithLifecycle()
    val openBugCount = bugReports.count { it.status == "OPEN" }

    var currentSection by rememberSaveable { mutableStateOf(SuperAdminSection.OVERVIEW) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(initialSectionName, initialTargetId) {
        if (!initialSectionName.isNullOrBlank()) {
            val matched = SuperAdminSection.entries.firstOrNull { it.name == initialSectionName }
            if (matched != null) {
                currentSection = matched
                if (matched == SuperAdminSection.SUPPORT_TICKETS && !initialTargetId.isNullOrBlank()) {
                    adminViewModel.selectTicket(initialTargetId)
                }
                adminViewModel.setPendingTargetId(initialTargetId)
            }
            onConsumeInitialNavigation()
        }
    }

    LaunchedEffect(Unit) {
        adminViewModel.toastEvents.collect { msg ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    BackHandler(enabled = drawerState.isOpen || currentSection != SuperAdminSection.OVERVIEW) {
        if (drawerState.isOpen) {
            scope.launch { drawerState.close() }
        } else {
            currentSection = SuperAdminSection.OVERVIEW
        }
    }

    SuperAdminTheme {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet(
                    drawerContainerColor = AdminBgBlack,
                    drawerContentColor = AdminTextPrimary,
                    modifier = Modifier.width(300.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = AdminGreenNeon.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, AdminGreenNeon.copy(alpha = 0.6f)),
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.AdminPanelSettings,
                                        contentDescription = "Super Admin",
                                        tint = AdminGreenNeon,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                            Column {
                                Text("SUPER ADMIN", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = AdminGreenNeon)
                                Text("Operator: ${session.keyAuthUsername}", style = MaterialTheme.typography.labelSmall, color = AdminRedNeon)
                            }
                        }
                        HorizontalDivider(color = AdminDivider, modifier = Modifier.padding(vertical = 4.dp))

                        SuperAdminSection.entries.forEach { sec ->
                            val selected = currentSection == sec
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) AdminGreenNeon.copy(alpha = 0.16f) else AdminSurfaceNavy,
                                border = BorderStroke(1.dp, if (selected) AdminGreenNeon else AdminBorderNeon),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        currentSection = sec
                                        scope.launch { drawerState.close() }
                                    }
                                    .testTag("super_admin_nav_${sec.name}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(sec.icon, contentDescription = null, tint = if (selected) AdminGreenNeon else AdminTextMuted, modifier = Modifier.size(18.dp))
                                        Text(sec.title, style = MaterialTheme.typography.bodySmall, color = AdminTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (sec == SuperAdminSection.ADMIN_NOTIFICATIONS && unreadAdminCount > 0) {
                                        AdminStatusBadge(unreadAdminCount.toString(), AdminRedNeon)
                                    } else if (sec == SuperAdminSection.BUG_FIXER && openBugCount > 0) {
                                        AdminStatusBadge(openBugCount.toString(), AdminAmberNeon)
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        AdminNeonButton(
                            text = "Logout Super Admin",
                            isDanger = true,
                            onClick = {
                                scope.launch { drawerState.close() }
                                adminViewModel.logoutSuperAdmin()
                            },
                            testTag = "super_admin_drawer_logout_btn"
                        )
                    }
                }
            }
        ) {
            Scaffold(
                containerColor = AdminBgBlack,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = AdminSurfaceNavy, titleContentColor = AdminTextPrimary),
                        navigationIcon = {
                            IconButton(onClick = { scope.launch { drawerState.open() } }, modifier = Modifier.testTag("super_admin_menu_btn")) {
                                Icon(Icons.Rounded.Menu, contentDescription = "Admin Menu", tint = AdminGreenNeon)
                            }
                        },
                        title = {
                            Column {
                                Text(currentSection.title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Super Admin • ${session.keyAuthUsername}", style = MaterialTheme.typography.labelSmall, color = AdminGreenNeon)
                            }
                        },
                        actions = {
                            IconButton(
                                onClick = { currentSection = SuperAdminSection.ADMIN_NOTIFICATIONS },
                                modifier = Modifier.testTag("super_admin_alerts_bell_btn")
                            ) {
                                BadgedBox(
                                    badge = {
                                        if (unreadAdminCount > 0) {
                                            Badge(containerColor = AdminRedNeon) { Text(unreadAdminCount.toString(), color = Color.White) }
                                        }
                                    }
                                ) {
                                    Icon(Icons.Rounded.Notifications, contentDescription = "Admin Activity Alerts", tint = AdminTextPrimary)
                                }
                            }
                            IconButton(
                                onClick = { adminViewModel.logoutSuperAdmin() },
                                modifier = Modifier.testTag("super_admin_logout_btn")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "Logout Super Admin", tint = AdminRedNeon)
                            }
                        }
                    )
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(AdminBgBlack)
                        .padding(innerPadding)
                        .navigationBarsPadding()
                ) {
                    val feedback: (String) -> Unit = adminViewModel::emitFeedback
                    when (currentSection) {
                        SuperAdminSection.OVERVIEW -> AdminOverviewScreen(managedUsers, connections, paymentRequests, supportTickets, appSettings, dailyAnalytics, analyticsRange, adminViewModel::setAnalyticsRange, { currentSection = it }, adminViewModel::refreshDailyAnalytics)
                        SuperAdminSection.USERS -> AdminUsersManagementScreen(managedUsers, adminViewModel::setUserModeration, adminViewModel::separateWalletAction, adminViewModel::setAdminRole, feedback, adminViewModel::sendUserUpdateNotification)
                        SuperAdminSection.UID_CENTER -> AdminUidCenterScreen(managedUsers, feedback) { currentSection = SuperAdminSection.USERS }
                        SuperAdminSection.USER_ACTIVITY -> AdminUserActivityScreen(userActivityLogs, managedUsers, feedback)
                        SuperAdminSection.CONNECTIONS -> AdminConnectionsMonitorScreen(connections, adminViewModel::forceDisconnect, adminViewModel::resetCodeLock, feedback)
                        SuperAdminSection.USER_NOTIFICATIONS -> AdminUserNotificationsScreen(campaigns, adminViewModel::sendNotificationCampaign)
                        SuperAdminSection.ADMIN_NOTIFICATIONS -> AdminActivityNotificationsScreen(adminNotifications, adminNotifPrefs, unreadAdminCount, adminViewModel::markAdminNotificationRead, adminViewModel::markAllAdminNotificationsRead, adminViewModel::saveAdminNotificationPrefs, adminViewModel::sendTestAdminNotification) { currentSection = it }
                        SuperAdminSection.SUPPORT_TICKETS -> AdminSupportTicketsScreen(supportTickets, selectedTicketId, selectedTicketMessages, adminViewModel::selectTicket, adminViewModel::sendAdminTicketMessage, adminViewModel::updateTicketLifecycle, feedback)
                        SuperAdminSection.SUBSCRIPTIONS -> AdminSubscriptionsScreen(packages, adminViewModel::upsertPackage, adminViewModel::deletePackage) { currentSection = SuperAdminSection.ANNOUNCEMENTS }
                        SuperAdminSection.FREE_REWARDS -> AdminFreeRewardsScreen(rewards, rewardClaims, adminViewModel::upsertReward, adminViewModel::deleteReward)
                        SuperAdminSection.PAYMENTS -> AdminPaymentsScreen(paymentRequests, appSettings, adminViewModel::approvePayment, adminViewModel::rejectPayment, feedback, adminViewModel::saveAppSettings)
                        SuperAdminSection.COIN_WALLET -> AdminCoinWalletScreen(managedUsers, walletTransactions, adminViewModel::separateWalletAction, feedback)
                        SuperAdminSection.MEMBERSHIPS -> AdminMembershipsScreen(managedUsers, userSubscriptions, packages, adminViewModel::manageUserMembership, feedback)
                        SuperAdminSection.ANNOUNCEMENTS -> AdminBannersAnnouncementsScreen(appBanners, adminViewModel::upsertBanner, adminViewModel::deleteBanner)
                        SuperAdminSection.APP_VERSION -> AdminAppVersionScreen(appSettings, adminViewModel::saveAppSettings, adminViewModel::syncGithubVersionConfig)
                        SuperAdminSection.MAINTENANCE -> AdminMaintenanceScreen(appSettings, adminViewModel::saveAppSettings)
                        SuperAdminSection.BAN_SUSPENSION -> AdminBanSuspensionScreen(managedUsers, moderationLogs, adminViewModel::setUserModeration, feedback)
                        SuperAdminSection.REMOTE_CONFIG -> AdminRemoteConfigScreen(appSettings, upcomingFeatures, adminViewModel::saveAppSettings, adminViewModel::upsertUpcomingFeature, adminViewModel::deleteUpcomingFeature)
                        SuperAdminSection.SYSTEM_HEALTH -> AdminSystemHealthScreen(managedUsers, connections, paymentRequests, adminDevices, adminSessions, errorLogs, appSettings)
                        SuperAdminSection.AUDIT_LOGS -> AdminAuditLogsScreen(auditLogs, adminViewModel::buildSummaryJsonReport, feedback)
                        SuperAdminSection.BACKUP_RECOVERY -> AdminBackupRecoveryScreen(backupRecords, adminViewModel::triggerBackupSnapshot)
                        SuperAdminSection.ADMIN_SECURITY -> AdminSecurityRolesScreen(session.sessionId, adminRoles, adminSessions, adminDevices, adminViewModel::setAdminRole, adminViewModel::revokeAdminSession, feedback)
                        SuperAdminSection.SYSTEM_SETTINGS -> AdminSystemSettingsScreen(appSettings, adminViewModel::refreshDailyAnalytics, adminViewModel::syncGithubVersionConfig, adminViewModel::sendTestAdminNotification) { currentSection = it }
                        SuperAdminSection.ADMIN_PROFILE -> AdminProfileScreen(session, adminDevices, adminViewModel::logoutSuperAdmin, feedback)
                        SuperAdminSection.BUG_FIXER -> AdminBugFixerScreen(bugReports, appSettings, adminViewModel::updateBugReport, adminViewModel::saveAppSettings, feedback)
                    }
                }
            }
        }
    }
}
