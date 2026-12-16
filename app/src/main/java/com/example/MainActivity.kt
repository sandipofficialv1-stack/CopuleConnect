package com.example

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.admin.SuperAdminAuthState
import com.example.admin.SuperAdminLoginDialog
import com.example.admin.SuperAdminRoot
import com.example.admin.SuperAdminViewModel
import com.example.data.CopuleConnectRepository
import com.example.data.LivePartnerStateHub
import com.example.data.UiState
import com.example.device.AppForegroundTracker
import com.example.device.CoupleConnectFcmManager
import com.example.device.DeviceTelemetryCollector
import com.example.device.PartnerSyncService
import com.example.ui.screens.formatShortDateTime
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.SplashSessionScreen
import com.example.ui.auth.onGoogleSignInClicked
import com.example.ui.auth.signOut
import com.example.ui.components.CopuleCard
import com.example.ui.components.GradientPinkButton
import com.example.ui.components.OutlinedRoseButton
import com.example.ui.components.ParticleAndTouchOverlay
import com.example.ui.components.PremiumIconBadge
import com.example.ui.screens.AccountAndSettingsScreen
import com.example.ui.screens.AdminLoginScreen
import com.example.ui.screens.AppListScreen
import com.example.ui.screens.AppUsageScreen
import com.example.ui.screens.BugFinderScreen
import com.example.ui.screens.CallDetectionScreen
import com.example.ui.screens.CallListScreen
import com.example.ui.screens.CodeSharerModeCard
import com.example.ui.screens.ConnectPartnerScreen
import com.example.ui.screens.ConnectedPartnersScreen
import com.example.ui.screens.ContactsScreen
import com.example.ui.screens.DeveloperSupportScreen
import com.example.ui.screens.DeviceInformationScreen
import com.example.ui.screens.FileManagerScreen
import com.example.ui.screens.HomeDashboardScreen
import com.example.ui.screens.LinkOpenerScreen
import com.example.ui.screens.MessagesScreen
import com.example.ui.screens.NotificationsScreen
import com.example.ui.screens.NudgeScreen
import com.example.ui.screens.OwnerConnectionScreen
import com.example.ui.screens.PermissionsScreen
import com.example.ui.screens.RingPartnerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SharingConnectionsScreen
import com.example.ui.screens.tripleFingerDoubleTapGesture
import com.example.ui.theme.AppAppearanceState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.material.icons.rounded.Favorite
import com.example.ui.theme.BgBottomBar
import com.example.ui.theme.BgDeep
import com.example.ui.theme.BgSurface
import com.example.ui.theme.BgSurfaceElevated
import com.example.ui.theme.BorderBright
import com.example.ui.theme.BorderRose
import com.example.ui.theme.CopuleConnectTheme
import com.example.ui.theme.DividerWine
import com.example.ui.theme.PinkMutedFill
import com.example.ui.theme.PinkPrimary
import com.example.ui.theme.PinkSecondary
import com.example.ui.theme.PinkSoft
import com.example.ui.theme.RedAlert
import com.example.ui.theme.RoseLabel
import com.example.ui.theme.RoseMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.CopuleConnectViewModel
import com.example.update.AppUpdateManager
import com.example.update.ManualUpdateDialog
import com.example.update.SplashUpdateGate
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch

private enum class DrawerCategory(val title: String) {
    CONNECTIONS("CONNECTIONS"),
    ACTIVITY_APPS("ACTIVITY & APPS"),
    PARTNER_CONTROLS("PARTNER CONTROLS & DATA"),
    ACCOUNT_SYSTEM("ACCOUNT & SYSTEM")
}

private enum class CopuleDestination(
    val title: String,
    val icon: ImageVector,
    val category: DrawerCategory?,
    val tag: String
) {
    HOME_DASHBOARD("Home Dashboard", Icons.Rounded.Home, DrawerCategory.CONNECTIONS, "nav_home_dashboard"),
    CONNECTED_PARTNERS("Connected Partners", Icons.Rounded.Group, DrawerCategory.CONNECTIONS, "nav_connected_partners"),
    OWNER_CONNECTION("Owner Connection", Icons.Rounded.Key, DrawerCategory.CONNECTIONS, "nav_owner_connection"),
    SHARING_CONNECTIONS("Sharing Connections", Icons.Rounded.Share, DrawerCategory.CONNECTIONS, "nav_sharing_connections"),
    CONNECT_PARTNER("Connect Partner", Icons.Rounded.AddLink, DrawerCategory.CONNECTIONS, "nav_connect_partner"),

    DEVICE_INFORMATION("Device Information", Icons.Rounded.Devices, DrawerCategory.ACTIVITY_APPS, "nav_device_information"),
    APP_USAGE("App Usage & Screen Time", Icons.Rounded.QueryStats, DrawerCategory.ACTIVITY_APPS, "nav_app_usage"),
    APP_LIST("App List", Icons.Rounded.Apps, DrawerCategory.ACTIVITY_APPS, "nav_app_list"),

    CONTACTS("Contacts", Icons.Rounded.Contacts, DrawerCategory.PARTNER_CONTROLS, "nav_contacts"),
    FILE_MANAGER("File Manager", Icons.Rounded.FolderOpen, DrawerCategory.PARTNER_CONTROLS, "nav_file_manager"),
    CALL_LIST("Call List", Icons.Rounded.Call, DrawerCategory.PARTNER_CONTROLS, "nav_call_list"),
    CALL_DETECTION("Call Detection", Icons.Rounded.PhoneInTalk, DrawerCategory.PARTNER_CONTROLS, "nav_call_detection"),
    RING_PARTNER("Ring Partner", Icons.Rounded.NotificationsActive, DrawerCategory.PARTNER_CONTROLS, "nav_ring_partner"),
    NUDGE("Nudge", Icons.Rounded.TouchApp, DrawerCategory.PARTNER_CONTROLS, "nav_nudge"),
    MESSAGES("Messages", Icons.AutoMirrored.Rounded.Chat, DrawerCategory.PARTNER_CONTROLS, "nav_messages"),
    LINK_OPENER("Link Opener", Icons.Rounded.Link, DrawerCategory.PARTNER_CONTROLS, "nav_link_opener"),

    PERMISSIONS("Permissions", Icons.Rounded.Shield, DrawerCategory.ACCOUNT_SYSTEM, "nav_permissions"),
    DEVELOPER_SUPPORT("Developer Support", Icons.Rounded.SupportAgent, DrawerCategory.ACCOUNT_SYSTEM, "nav_developer_support"),
    BUG_FINDER("Bug Finder", Icons.Rounded.BugReport, DrawerCategory.ACCOUNT_SYSTEM, "nav_bug_finder"),
    ADMIN_LOGIN("Admin Login", Icons.Rounded.AdminPanelSettings, DrawerCategory.ACCOUNT_SYSTEM, "nav_admin_login"),
    APP_SETTINGS("Settings", Icons.Rounded.Tune, DrawerCategory.ACCOUNT_SYSTEM, "nav_app_settings"),
    ACCOUNT_SETTINGS("Account & Settings", Icons.Rounded.Settings, DrawerCategory.ACCOUNT_SYSTEM, "nav_account_settings"),

    NOTIFICATIONS("Notifications", Icons.Rounded.Notifications, null, "nav_notifications")
}

private fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

class MainActivity : ComponentActivity() {
    private var openMessagesCounter by mutableStateOf(0)
    private var openConnectedPartnersCounter by mutableStateOf(0)
    private var openCallDetectionCounter by mutableStateOf(0)
    private var pendingAdminSection by mutableStateOf<String?>(null)
    private var pendingAdminTargetId by mutableStateOf<String?>(null)
    private var pendingUserDestination by mutableStateOf<String?>(null)
    private var deepLinkNonce by mutableStateOf(0)

    private fun extractNotificationIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra("open_messages", false)) {
            openMessagesCounter++
        }
        if (intent.getBooleanExtra("open_connected_partners", false)) {
            openConnectedPartnersCounter++
        }
        if (intent.getBooleanExtra("open_call_detection", false)) {
            openCallDetectionCounter++
        }
        val adminSection = intent.getStringExtra(CoupleConnectFcmManager.EXTRA_ADMIN_SECTION)
        val adminTargetId = intent.getStringExtra(CoupleConnectFcmManager.EXTRA_ADMIN_TARGET_ID)
        val userDest = intent.getStringExtra(CoupleConnectFcmManager.EXTRA_USER_DESTINATION)
        if (!adminSection.isNullOrBlank()) {
            pendingAdminSection = adminSection
            pendingAdminTargetId = adminTargetId
            deepLinkNonce++
        }
        if (!userDest.isNullOrBlank()) {
            pendingUserDestination = userDest
            deepLinkNonce++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        extractNotificationIntent(intent)
        enableEdgeToEdge()
        setContent {
            CopuleConnectTheme {
                ParticleAndTouchOverlay(
                    enabled = AppAppearanceState.particleAnimationEnabled,
                    accentColor = PinkPrimary
                ) {
                    AppNavigation(
                        openMessagesTrigger = openMessagesCounter,
                        openConnectedPartnersTrigger = openConnectedPartnersCounter,
                        openCallDetectionTrigger = openCallDetectionCounter,
                        pendingAdminSection = pendingAdminSection,
                        pendingAdminTargetId = pendingAdminTargetId,
                        pendingUserDestination = pendingUserDestination,
                        deepLinkNonce = deepLinkNonce,
                        onConsumeAdminDeepLink = {
                            pendingAdminSection = null
                            pendingAdminTargetId = null
                        },
                        onConsumeUserDeepLink = {
                            pendingUserDestination = null
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractNotificationIntent(intent)
    }
}

@Composable
fun AppNavigation(
    auth: FirebaseAuth = Firebase.auth,
    openMessagesTrigger: Int = 0,
    openConnectedPartnersTrigger: Int = 0,
    openCallDetectionTrigger: Int = 0,
    pendingAdminSection: String? = null,
    pendingAdminTargetId: String? = null,
    pendingUserDestination: String? = null,
    deepLinkNonce: Int = 0,
    onConsumeAdminDeepLink: () -> Unit = {},
    onConsumeUserDeepLink: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val superAdminViewModel: SuperAdminViewModel = viewModel(
        key = "super_admin_global",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                SuperAdminViewModel(db = db, appContext = app)
            }
        }
    )

    val superAdminAuthState by superAdminViewModel.authState.collectAsStateWithLifecycle()
    val superAdminBusy by superAdminViewModel.isBusy.collectAsStateWithLifecycle()
    val superAdminLoginError by superAdminViewModel.loginError.collectAsStateWithLifecycle()
    var showSuperAdminLoginDialog by rememberSaveable { mutableStateOf(false) }
    var showGoogleSignInForAdmin by rememberSaveable { mutableStateOf(false) }
    var adminGoogleSignInError by remember { mutableStateOf<String?>(null) }

    val openSuperAdminTrigger: () -> Unit = {
        if (auth.currentUser == null) {
            adminGoogleSignInError = null
            showGoogleSignInForAdmin = true
        } else {
            superAdminViewModel.clearLoginError()
            showSuperAdminLoginDialog = true
        }
    }

    if (showGoogleSignInForAdmin) {
        AlertDialog(
            onDismissRequest = { showGoogleSignInForAdmin = false },
            containerColor = BgSurfaceElevated,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Super Admin Google Sign-In") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Sign in with your authorized Super Admin Google account first to verify your KeyAuth license key.")
                    adminGoogleSignInError?.let { err ->
                        Text(err, color = RedAlert, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onGoogleSignInClicked(
                            context = context,
                            credentialManager = credentialManager,
                            onAuthSuccess = {
                                showGoogleSignInForAdmin = false
                                superAdminViewModel.clearLoginError()
                                showSuperAdminLoginDialog = true
                            },
                            onAuthError = { err -> adminGoogleSignInError = err },
                            scope = scope
                        )
                    }
                ) {
                    Text("Continue with Google", color = PinkPrimary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showGoogleSignInForAdmin = false }) {
                    Text("Cancel", color = RoseMuted)
                }
            }
        )
    }

    SuperAdminLoginDialog(
        visible = showSuperAdminLoginDialog,
        isBusy = superAdminBusy,
        errorText = superAdminLoginError,
        onDismiss = {
            superAdminViewModel.cancelLoginAttempt()
            superAdminViewModel.clearLoginError()
            showSuperAdminLoginDialog = false
        },
        onSubmit = { licenseKey ->
            superAdminViewModel.loginSuperAdmin(licenseKey) {
                showSuperAdminLoginDialog = false
            }
        }
    )

    when (val adminState = superAdminAuthState) {
        SuperAdminAuthState.CheckingSession -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .tripleFingerDoubleTapGesture(openSuperAdminTrigger)
            ) {
                SplashSessionScreen(statusText = "Verifying session...")
            }
            return
        }
        is SuperAdminAuthState.SuperAdminActive -> {
            SuperAdminRoot(
                session = adminState.session,
                adminViewModel = superAdminViewModel,
                initialSectionName = pendingAdminSection,
                initialTargetId = pendingAdminTargetId,
                onConsumeInitialNavigation = onConsumeAdminDeepLink
            )
            return
        }
        SuperAdminAuthState.NormalMode -> Unit
    }

    var bypassEmailVerifyUid by rememberSaveable { mutableStateOf<String?>(null) }
    var emailVerifyRefreshNonce by rememberSaveable { mutableStateOf(0) }

    SplashUpdateGate(onOpenSuperAdminLogin = openSuperAdminTrigger) {
        val user = currentUser
        LaunchedEffect(user?.uid) {
            if (user == null) {
                bypassEmailVerifyUid = null
            }
        }
        val isUnverifiedPasswordUser = remember(user, emailVerifyRefreshNonce) {
            user != null &&
                !user.isEmailVerified &&
                user.providerData.any { it.providerId == "password" }
        }
        val showAuthOrVerify = (user == null) || (isUnverifiedPasswordUser && bypassEmailVerifyUid != user?.uid)
        if (showAuthOrVerify) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .tripleFingerDoubleTapGesture(openSuperAdminTrigger)
            ) {
                AuthScreen(
                    forceVerifyCurrentUser = (user != null && isUnverifiedPasswordUser),
                    onAuthSuccess = {
                        emailVerifyRefreshNonce++
                        val signedInUser = Firebase.auth.currentUser
                        if (signedInUser != null) {
                            bypassEmailVerifyUid = signedInUser.uid
                        }
                    }
                )
            }
        } else {
            val activeUser = checkNotNull(user)
            key(activeUser.uid) {
                CopuleConnectRoot(
                    currentUser = activeUser,
                    openMessagesTrigger = openMessagesTrigger,
                    openConnectedPartnersTrigger = openConnectedPartnersTrigger,
                    openCallDetectionTrigger = openCallDetectionTrigger,
                    pendingAdminSection = pendingAdminSection,
                    pendingAdminTargetId = pendingAdminTargetId,
                    pendingUserDestination = pendingUserDestination,
                    deepLinkNonce = deepLinkNonce,
                    onConsumeAdminDeepLink = onConsumeAdminDeepLink,
                    onConsumeUserDeepLink = onConsumeUserDeepLink,
                    onOpenSuperAdminLogin = openSuperAdminTrigger
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CopuleConnectRoot(
    currentUser: FirebaseUser,
    openMessagesTrigger: Int = 0,
    openConnectedPartnersTrigger: Int = 0,
    openCallDetectionTrigger: Int = 0,
    pendingAdminSection: String? = null,
    pendingAdminTargetId: String? = null,
    pendingUserDestination: String? = null,
    deepLinkNonce: Int = 0,
    onConsumeAdminDeepLink: () -> Unit = {},
    onConsumeUserDeepLink: () -> Unit = {},
    onOpenSuperAdminLogin: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val lifecycleOwner = LocalLifecycleOwner.current

    val viewModel: CopuleConnectViewModel = viewModel(
        key = currentUser.uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                CopuleConnectViewModel(
                    repository = CopuleConnectRepository(db),
                    currentUser = currentUser,
                    appContext = app
                )
            }
        }
    )

    val userProfileState by viewModel.userProfileState.collectAsStateWithLifecycle()
    val connectionsState by viewModel.connectionsState.collectAsStateWithLifecycle()
    val isCodeSharerMode by viewModel.isCodeSharerMode.collectAsStateWithLifecycle()
    val activeConnection by viewModel.activeConnection.collectAsStateWithLifecycle()
    val partnerProfile by viewModel.partnerProfile.collectAsStateWithLifecycle()
    val partnerTelemetry by viewModel.partnerTelemetry.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val partnerEvents by viewModel.partnerEvents.collectAsStateWithLifecycle()
    val localHeartbeat by viewModel.localHeartbeat.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val adminUnlocked by viewModel.adminUnlocked.collectAsStateWithLifecycle()
    val adminKeyAuthUsername by viewModel.adminKeyAuthUsername.collectAsStateWithLifecycle()
    val ringCooldownSeconds by viewModel.ringCooldownSeconds.collectAsStateWithLifecycle()
    val isOutgoingRinging by viewModel.isOutgoingRinging.collectAsStateWithLifecycle()
    val ringStatusMessage by viewModel.ringStatusMessage.collectAsStateWithLifecycle()
    val incomingRingEvent by viewModel.incomingRingEvent.collectAsStateWithLifecycle()
    val activeNudgePopup by viewModel.activeNudgePopup.collectAsStateWithLifecycle()
    val fileViewerState by viewModel.fileViewerState.collectAsStateWithLifecycle()
    val profileSyncError by viewModel.profileSyncError.collectAsStateWithLifecycle()
    val claimingRewardKey by viewModel.claimingRewardKey.collectAsStateWithLifecycle()
    val pendingUsageBuffer by viewModel.pendingUsageBuffer.collectAsStateWithLifecycle()
    val appSettings by viewModel.appSettings.collectAsStateWithLifecycle()
    val upcomingFeatures by viewModel.upcomingFeatures.collectAsStateWithLifecycle()
    val dynamicPackages by viewModel.dynamicPackages.collectAsStateWithLifecycle()
    val dynamicRewards by viewModel.dynamicRewards.collectAsStateWithLifecycle()
    val userNotifications by viewModel.userNotifications.collectAsStateWithLifecycle()
    val myPaymentRequests by viewModel.myPaymentRequests.collectAsStateWithLifecycle()
    val appBanners by viewModel.appBanners.collectAsStateWithLifecycle()
    val mySubscriptions by viewModel.mySubscriptions.collectAsStateWithLifecycle()
    val mySupportTickets by viewModel.mySupportTickets.collectAsStateWithLifecycle()
    val selectedSupportTicketId by viewModel.selectedSupportTicketId.collectAsStateWithLifecycle()
    val activeTicketMessages by viewModel.activeTicketMessages.collectAsStateWithLifecycle()
    val dismissedBannerIds by viewModel.dismissedBannerIds.collectAsStateWithLifecycle()
    val myRewardClaims by viewModel.myRewardClaims.collectAsStateWithLifecycle()
    val myBugReports by viewModel.myBugReports.collectAsStateWithLifecycle()
    val partnerProfilesMap by viewModel.partnerProfilesMap.collectAsStateWithLifecycle()
    val serverClockOffsetMs by viewModel.serverClockOffsetMs.collectAsStateWithLifecycle()
    val syncDiagnostics by viewModel.syncDiagnostics.collectAsStateWithLifecycle()
    val localReachabilityState by viewModel.localReachabilityState.collectAsStateWithLifecycle()
    val callDetectionEnabled by viewModel.callDetectionEnabled.collectAsStateWithLifecycle()
    val isCallVibrationActive by viewModel.isCallVibrationActive.collectAsStateWithLifecycle()
    val activeDetectedCall by viewModel.activeDetectedCall.collectAsStateWithLifecycle()
    val detectedCallsHistory by viewModel.detectedCallsHistory.collectAsStateWithLifecycle()
    val isEmailVerified by viewModel.isEmailVerified.collectAsStateWithLifecycle()
    var showManualUpdateDialog by rememberSaveable { mutableStateOf(false) }
    var latestGithubVersionLabel by remember { mutableStateOf<String?>(null) }
    var manualUpdateReportedAvailable by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(
        appSettings.latestVersion,
        appSettings.recommendedVersion,
        appSettings.minSupportedVersion,
        appSettings.githubVersionSyncEnabled
    ) {
        manualUpdateReportedAvailable = null
        latestGithubVersionLabel = if (appSettings.githubVersionSyncEnabled) {
            AppUpdateManager.fetchRemoteVersionComparison().getOrNull()?.second
        } else {
            null
        }
    }
    val policyUpdateAvailable = remember(appSettings, latestGithubVersionLabel) {
        AppUpdateManager.evaluateVersionPolicy(appSettings, latestGithubVersionLabel) != null
    }
    val isAppUpdateAvailable = manualUpdateReportedAvailable ?: policyUpdateAvailable
    var isBatteryUnrestricted by remember {
        mutableStateOf(DeviceTelemetryCollector.isIgnoringBatteryOptimizations(context))
    }
    var startupBatteryPromptDismissed by rememberSaveable { mutableStateOf(false) }

    var currentDestination by rememberSaveable { mutableStateOf(CopuleDestination.HOME_DASHBOARD) }
    val navHistory = remember { mutableStateListOf<CopuleDestination>() }
    var openRewardsByDefault by rememberSaveable { mutableStateOf(false) }
    var isNavigatingBack by rememberSaveable { mutableStateOf(false) }

    fun navigateTo(
        dest: CopuleDestination,
        openRewardsTab: Boolean = false
    ) {
        if (dest == CopuleDestination.ACCOUNT_SETTINGS) {
            openRewardsByDefault = openRewardsTab
        }
        if (dest != currentDestination) {
            isNavigatingBack = false
            navHistory.add(currentDestination)
            currentDestination = dest
        }
    }

    fun navigateBack() {
        if (navHistory.isNotEmpty()) {
            isNavigatingBack = true
            currentDestination = navHistory.removeAt(navHistory.lastIndex)
        } else if (currentDestination != CopuleDestination.HOME_DASHBOARD) {
            isNavigatingBack = true
            currentDestination = CopuleDestination.HOME_DASHBOARD
        }
    }

    LaunchedEffect(openMessagesTrigger) {
        if (openMessagesTrigger > 0) {
            navigateTo(CopuleDestination.MESSAGES)
        }
    }

    LaunchedEffect(openConnectedPartnersTrigger) {
        if (openConnectedPartnersTrigger > 0) {
            navigateTo(CopuleDestination.CONNECTED_PARTNERS)
        }
    }

    LaunchedEffect(openCallDetectionTrigger) {
        if (openCallDetectionTrigger > 0) {
            navigateTo(CopuleDestination.CALL_DETECTION)
        }
    }

    LaunchedEffect(deepLinkNonce, pendingUserDestination) {
        val dest = pendingUserDestination ?: return@LaunchedEffect
        when (dest.uppercase()) {
            "MESSAGES" -> navigateTo(CopuleDestination.MESSAGES)
            "CALL_DETECTION" -> navigateTo(CopuleDestination.CALL_DETECTION)
            "NOTIFICATIONS" -> navigateTo(CopuleDestination.NOTIFICATIONS)
            "DEVELOPER_SUPPORT", "SUPPORT" -> navigateTo(CopuleDestination.DEVELOPER_SUPPORT)
            "BUG_FINDER", "BUG_FIXER" -> navigateTo(CopuleDestination.BUG_FINDER)
            "APP_UPDATE" -> showManualUpdateDialog = true
            "ACCOUNT_SETTINGS", "SUBSCRIPTIONS", "PAYMENTS" -> navigateTo(CopuleDestination.ACCOUNT_SETTINGS)
            else -> navigateTo(CopuleDestination.HOME_DASHBOARD)
        }
        onConsumeUserDeepLink()
    }

    LaunchedEffect(currentDestination) {
        AppForegroundTracker.isMessagesOpen = AppForegroundTracker.isForeground &&
            (currentDestination == CopuleDestination.MESSAGES)
    }

    LaunchedEffect(currentDestination, activeConnection?.id) {
        val conn = activeConnection ?: return@LaunchedEffect
        if (!conn.isActive()) return@LaunchedEffect
        val category = when (currentDestination) {
            CopuleDestination.HOME_DASHBOARD,
            CopuleDestination.DEVICE_INFORMATION -> "presence"
            CopuleDestination.APP_USAGE -> "usage"
            CopuleDestination.APP_LIST -> "appList"
            CopuleDestination.CONTACTS -> "contacts"
            CopuleDestination.CALL_LIST -> "callLog"
            CopuleDestination.FILE_MANAGER -> "files"
            else -> null
        }
        if (category != null) {
            val isEmptyCategory = when (category) {
                "presence" -> partnerProfile == null
                "usage" -> partnerTelemetry.usageApps.isEmpty()
                "appList" -> partnerTelemetry.installedApps.isEmpty()
                "contacts" -> partnerTelemetry.contacts.isEmpty()
                "callLog" -> partnerTelemetry.callLog.isEmpty()
                "files" -> partnerTelemetry.files.isEmpty()
                else -> false
            }
            viewModel.requestPartnerTelemetry(category, force = isEmptyCategory)
            if (category == "presence" && partnerTelemetry.usageApps.isEmpty()) {
                viewModel.requestPartnerTelemetry("usage", force = false)
            }
            if (isEmptyCategory && category != "presence") {
                delay(2_500L)
                val stillEmpty = when (category) {
                    "usage" -> partnerTelemetry.usageApps.isEmpty()
                    "appList" -> partnerTelemetry.installedApps.isEmpty()
                    "contacts" -> partnerTelemetry.contacts.isEmpty()
                    "callLog" -> partnerTelemetry.callLog.isEmpty()
                    "files" -> partnerTelemetry.files.isEmpty()
                    else -> false
                }
                if (stillEmpty) {
                    viewModel.requestPartnerTelemetry(category, force = true)
                }
            }
        }
    }

    BackHandler(enabled = drawerState.isOpen || currentDestination != CopuleDestination.HOME_DASHBOARD) {
        if (drawerState.isOpen) {
            scope.launch { drawerState.close() }
        } else {
            navigateBack()
        }
    }

    // Lifecycle sync: keep background service active, refresh permissions/heartbeat on resume, auto-lock Admin on stop
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    AppForegroundTracker.isForeground = true
                    AppForegroundTracker.isMessagesOpen = (currentDestination == CopuleDestination.MESSAGES)
                    val unrestrictedNow = DeviceTelemetryCollector.isIgnoringBatteryOptimizations(context)
                    val batteryStateChanged = unrestrictedNow != isBatteryUnrestricted
                    isBatteryUnrestricted = unrestrictedNow
                    PartnerSyncService.start(context)
                    PartnerSyncService.restoreLiveNotification(context)
                    PartnerSyncService.wakePresenceSync(context)
                    viewModel.refreshPermissionsAndHeartbeat(syncToCloud = batteryStateChanged)
                }
                Lifecycle.Event.ON_PAUSE -> {
                    AppForegroundTracker.isForeground = false
                    AppForegroundTracker.isMessagesOpen = false
                }
                Lifecycle.Event.ON_STOP -> {
                    AppForegroundTracker.isForeground = false
                    AppForegroundTracker.isMessagesOpen = false
                    viewModel.lockAdmin()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Lifecycle-aware usage tracker for Daily Tasks (runs ONLY while visible in foreground for zero background battery drain)
    val latestDestination by rememberUpdatedState(currentDestination)
    LaunchedEffect(lifecycleOwner, viewModel) {
        var pendingAppSec = 0
        var pendingFileSec = 0
        var pendingMsgSec = 0
        var wasInFileManager = false
        var wasInMessages = false
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                while (true) {
                    delay(1_000L)
                    val dest = latestDestination
                    val inFileManager = dest == CopuleDestination.FILE_MANAGER
                    val inMessages = dest == CopuleDestination.MESSAGES

                    pendingAppSec += 1
                    if (inFileManager) pendingFileSec += 1
                    if (inMessages) pendingMsgSec += 1

                    val leftTrackedScreen = (wasInFileManager && !inFileManager) || (wasInMessages && !inMessages)
                    if (pendingAppSec >= 5 || (leftTrackedScreen && pendingAppSec > 0)) {
                        viewModel.recordUsageDelta(
                            appDeltaSec = pendingAppSec,
                            fileDeltaSec = pendingFileSec,
                            msgDeltaSec = pendingMsgSec,
                            forceSync = leftTrackedScreen
                        )
                        pendingAppSec = 0
                        pendingFileSec = 0
                        pendingMsgSec = 0
                    }
                    wasInFileManager = inFileManager
                    wasInMessages = inMessages
                }
            } finally {
                if (pendingAppSec > 0) {
                    viewModel.recordUsageDelta(
                        appDeltaSec = pendingAppSec,
                        fileDeltaSec = pendingFileSec,
                        msgDeltaSec = pendingMsgSec,
                        forceSync = true
                    )
                    pendingAppSec = 0
                    pendingFileSec = 0
                    pendingMsgSec = 0
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { msg ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    val handleSignOut: () -> Unit = {
        viewModel.signOutCleanly {
            PartnerSyncService.stop(context)
            LivePartnerStateHub.clearAll(context)
            signOut(credentialManager = credentialManager, scope = scope)
        }
    }

    ManualUpdateDialog(
        visible = showManualUpdateDialog,
        onDismiss = { showManualUpdateDialog = false },
        onOpenSuperAdminLogin = onOpenSuperAdminLogin,
        onUpdateAvailabilityResolved = { available ->
            manualUpdateReportedAvailable = available
        }
    )

    val profileState = userProfileState
    if (profileState is UiState.Loading) {
        SplashSessionScreen(statusText = "Loading CopuleConnect...")
        return
    }
    if (profileState is UiState.Error) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BgDeep)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = profileState.message,
                    color = RedAlert,
                    textAlign = TextAlign.Center
                )
                Button(onClick = handleSignOut) {
                    Text("Sign Out")
                }
            }
        }
        return
    }

    val myProfile = (profileState as? UiState.Success)?.data
    if (appSettings.maintenanceMode) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BgDeep)
                .tripleFingerDoubleTapGesture(onOpenSuperAdminLogin)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(24.dp)
                .testTag("maintenance_mode_gate"),
            contentAlignment = Alignment.Center
        ) {
            CopuleCard {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    PremiumIconBadge(
                        icon = Icons.Rounded.Build,
                        contentDescription = "Maintenance Mode",
                        size = 54.dp,
                        iconSize = 26.dp,
                        tint = PinkPrimary
                    )
                    Text(
                        text = "Scheduled Maintenance",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = appSettings.maintenanceMessage.ifBlank {
                            "CoupleConnect is currently undergoing maintenance. Please check back shortly."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    if (appSettings.maintenanceDurationText.isNotBlank() || appSettings.maintenanceEndsAtMillis > 0L) {
                        val windowLabel = buildString {
                            if (appSettings.maintenanceDurationText.isNotBlank()) {
                                append("Estimated Window: ${appSettings.maintenanceDurationText}")
                            }
                            if (appSettings.maintenanceEndsAtMillis > 0L) {
                                if (isNotEmpty()) append(" • ")
                                append("Ends: ${formatShortDateTime(appSettings.maintenanceEndsAtMillis)}")
                            }
                        }
                        Text(
                            text = windowLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = PinkPrimary,
                            textAlign = TextAlign.Center
                        )
                    }
                    OutlinedRoseButton(
                        text = "Sign Out",
                        onClick = handleSignOut
                    )
                }
            }
        }
        return
    }

    if (myProfile?.accountStatus == "SUSPENDED" || myProfile?.accountStatus == "BANNED") {
        val nowMs = System.currentTimeMillis()
        val remainingMs = (myProfile.banExpiresAtMillis - nowMs).coerceAtLeast(0L)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BgDeep)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(24.dp)
                .testTag("account_status_gate"),
            contentAlignment = Alignment.Center
        ) {
            CopuleCard(borderColor = RedAlert) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    PremiumIconBadge(
                        icon = Icons.Rounded.Block,
                        contentDescription = "Account Restricted",
                        size = 54.dp,
                        iconSize = 26.dp,
                        tint = RedAlert
                    )
                    Text(
                        text = if (myProfile.accountStatus == "BANNED") "Account Banned" else "Account Suspended",
                        style = MaterialTheme.typography.headlineSmall,
                        color = RedAlert,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = if (myProfile.accountStatus == "BANNED") {
                            "Your account has been permanently banned by administration."
                        } else {
                            "Access to this account has been suspended by administration."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    if (myProfile.banReason.isNotBlank()) {
                        Text(
                            text = "Reason: ${myProfile.banReason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = PinkPrimary,
                            textAlign = TextAlign.Center
                        )
                    }
                    if (myProfile.accountStatus == "SUSPENDED" && myProfile.banExpiresAtMillis > 0L) {
                        val remHours = (remainingMs / 3_600_000L)
                        val days = remHours / 24L
                        val hours = remHours % 24L
                        Text(
                            text = if (remainingMs > 0L) {
                                "Time Remaining: ${days}d ${hours}h • Ends: ${formatShortDateTime(myProfile.banExpiresAtMillis)}"
                            } else {
                                "Suspension window expired. Sign out and back in to refresh."
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = RoseLabel,
                            textAlign = TextAlign.Center
                        )
                    }
                    OutlinedRoseButton(
                        text = "Sign Out",
                        onClick = handleSignOut
                    )
                }
            }
        }
        return
    }

    val needsMandatoryUpdate = appSettings.mandatoryUpdate &&
        appSettings.minSupportedVersion.isNotBlank() &&
        AppUpdateManager.compareRemoteVersion(appSettings.minSupportedVersion).first > 0
    if (needsMandatoryUpdate) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BgDeep)
                .tripleFingerDoubleTapGesture(onOpenSuperAdminLogin)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(24.dp)
                .testTag("mandatory_update_gate"),
            contentAlignment = Alignment.Center
        ) {
            CopuleCard {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    PremiumIconBadge(
                        icon = Icons.Rounded.SystemUpdate,
                        contentDescription = "Update Required",
                        size = 54.dp,
                        iconSize = 26.dp,
                        tint = PinkPrimary
                    )
                    Text(
                        text = "Update Required (${appSettings.minSupportedVersion})",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Please update CoupleConnect to version ${appSettings.minSupportedVersion} or newer to continue.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    GradientPinkButton(
                        text = "Update Now",
                        icon = Icons.Rounded.SystemUpdate,
                        onClick = {
                            if (appSettings.latestApkUrl.isNotBlank()) {
                                viewModel.openSafeUrl(appSettings.latestApkUrl)
                            } else {
                                showManualUpdateDialog = true
                            }
                        }
                    )
                    OutlinedRoseButton(
                        text = "Sign Out",
                        onClick = handleSignOut
                    )
                }
            }
        }
        return
    }

    val connections = (connectionsState as? UiState.Success)?.data.orEmpty()
    val activeSharingCount = connections.count { it.initiatorUid == currentUser.uid && it.isActive() }
    val partnerHeaderName = activeConnection?.partnerDisplayNameFor(currentUser.uid)
    val unreadNotificationsCount = partnerEvents.count {
        it.targetUid == currentUser.uid &&
            !it.acknowledged &&
            it.eventType !in setOf("RING_START", "RING_STOP", "NUDGE", "OPEN_LINK", "CALL_DETECTED", "CALL_ENDED")
    } + userNotifications.count { !it.read }

    var expandedCategory by rememberSaveable { mutableStateOf<DrawerCategory?>(DrawerCategory.CONNECTIONS) }

    if (!isBatteryUnrestricted && !startupBatteryPromptDismissed && !showManualUpdateDialog) {
        AlertDialog(
            onDismissRequest = { startupBatteryPromptDismissed = true },
            containerColor = BgSurfaceElevated,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            modifier = Modifier.testTag("startup_battery_opt_dialog"),
            icon = {
                PremiumIconBadge(
                    icon = Icons.Rounded.Shield,
                    contentDescription = "Battery Optimization",
                    size = 44.dp,
                    iconSize = 22.dp,
                    tint = PinkPrimary
                )
            },
            title = {
                Text(
                    text = "Allow Unrestricted Battery",
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Text(
                    text = "To keep background sync, live foreground app updates, and alerts working reliably—and resume instantly when your screen turns on after Doze mode—allow Unrestricted battery usage for CopuleConnect.\n\nIf you skip now, you can grant it anytime from Permissions.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        startupBatteryPromptDismissed = true
                        DeviceTelemetryCollector.openBatteryOptimizationSettings(context)
                    },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PinkPrimary,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.testTag("startup_battery_allow_btn")
                ) {
                    Text("Allow Unrestricted", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { startupBatteryPromptDismissed = true },
                    modifier = Modifier.testTag("startup_battery_later_btn")
                ) {
                    Text("Not Now", color = RoseMuted)
                }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = BgDeep,
                drawerContentColor = TextPrimary,
                modifier = Modifier.width(300.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = BgSurface,
                        border = BorderStroke(1.dp, BorderRose),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            PremiumIconBadge(
                                icon = Icons.Rounded.Favorite,
                                contentDescription = "CopuleConnect",
                                size = 44.dp,
                                iconSize = 22.dp,
                                tint = Color.White,
                                containerColor = PinkPrimary,
                                borderColor = PinkSoft.copy(alpha = 0.6f)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "CopuleConnect",
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                                Text(
                                    text = "Connect • Trust • Care",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PinkPrimary
                                )
                            }
                        }
                    }

                    Text(
                        text = "Tap a category to open panels",
                        style = MaterialTheme.typography.labelSmall,
                        color = RoseMuted,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )

                    HorizontalDivider(color = DividerWine)

                    DrawerCategory.entries.forEach { cat ->
                        val isExpanded = expandedCategory == cat
                        val itemsInCategory = CopuleDestination.entries.filter { it.category == cat }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    expandedCategory = if (isExpanded) null else cat
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = cat.title,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    letterSpacing = 1.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = if (isExpanded) PinkPrimary else RoseLabel
                            )
                            Icon(
                                imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = if (isExpanded) PinkPrimary else RoseMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        AnimatedVisibility(
                            visible = isExpanded,
                            enter = expandVertically(tween(220, easing = FastOutSlowInEasing)) + fadeIn(tween(200)),
                            exit = shrinkVertically(tween(180, easing = FastOutSlowInEasing)) + fadeOut(tween(150))
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                itemsInCategory.forEach { dest ->
                                    val selected = currentDestination == dest
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (selected) PinkMutedFill else Color.Transparent,
                                        border = if (selected) BorderStroke(1.dp, BorderRose) else null,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable {
                                                navigateTo(dest)
                                                scope.launch { drawerState.close() }
                                            }
                                            .testTag("drawer_${dest.tag}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Icon(
                                                imageVector = dest.icon,
                                                contentDescription = null,
                                                tint = if (selected) PinkPrimary else RoseMuted,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Text(
                                                text = dest.title,
                                                style = MaterialTheme.typography.bodyLarge.copy(
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                                ),
                                                color = if (selected) PinkPrimary else TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(BgDeep)
        ) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = BgDeep,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    Column(modifier = Modifier.background(BgDeep)) {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = BgDeep,
                                titleContentColor = TextPrimary,
                                navigationIconContentColor = TextPrimary,
                                actionIconContentColor = TextPrimary
                            ),
                            navigationIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (currentDestination != CopuleDestination.HOME_DASHBOARD) {
                                        IconButton(
                                            onClick = { navigateBack() },
                                            modifier = Modifier.testTag("topbar_back_btn")
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                                contentDescription = "Back"
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            if (currentDestination != CopuleDestination.APP_SETTINGS) {
                                                navigateTo(CopuleDestination.APP_SETTINGS)
                                            }
                                        },
                                        modifier = Modifier.testTag("topbar_settings_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Settings,
                                            contentDescription = "Settings",
                                            tint = if (currentDestination == CopuleDestination.APP_SETTINGS) {
                                                PinkPrimary
                                            } else {
                                                TextPrimary
                                            }
                                        )
                                    }
                                }
                            },
                            title = {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = currentDestination.title,
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 18.sp
                                        ),
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (!partnerHeaderName.isNullOrBlank()) {
                                        Text(
                                            text = "Partner: $partnerHeaderName",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = PinkPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            },
                            actions = {
                                if (isAppUpdateAvailable) {
                                    IconButton(
                                        onClick = { showManualUpdateDialog = true },
                                        modifier = Modifier.testTag("topbar_update_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SystemUpdate,
                                            contentDescription = "Check App Update",
                                            tint = PinkPrimary
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { navigateTo(CopuleDestination.NOTIFICATIONS) },
                                    modifier = Modifier.testTag("topbar_notifications_btn")
                                ) {
                                    BadgedBox(
                                        badge = {
                                            if (unreadNotificationsCount > 0) {
                                                Badge(containerColor = PinkPrimary) {
                                                    Text(
                                                        unreadNotificationsCount.toString(),
                                                        color = Color.White
                                                    )
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Notifications,
                                            contentDescription = "Notifications"
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        currentDestination.category?.let { expandedCategory = it }
                                        scope.launch { drawerState.open() }
                                    },
                                    modifier = Modifier.testTag("topbar_menu_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Menu,
                                        contentDescription = "Open Menu"
                                    )
                                }
                            }
                        )
                        HorizontalDivider(color = DividerWine, thickness = 1.dp)
                    }
                },
                bottomBar = {
                    val hideBottomBar = useRail ||
                        currentDestination == CopuleDestination.MESSAGES ||
                        WindowInsets.isImeVisible
                    if (!hideBottomBar) {
                        Column(modifier = Modifier.background(BgBottomBar)) {
                            HorizontalDivider(color = DividerWine, thickness = 1.dp)
                            NavigationBar(
                                containerColor = BgBottomBar,
                                tonalElevation = 0.dp
                            ) {
                                val homeSelected = currentDestination == CopuleDestination.HOME_DASHBOARD
                                val connectSelected = currentDestination == CopuleDestination.CONNECT_PARTNER
                                val accountSelected = currentDestination == CopuleDestination.ACCOUNT_SETTINGS

                                NavigationBarItem(
                                    selected = homeSelected,
                                    onClick = { navigateTo(CopuleDestination.HOME_DASHBOARD) },
                                    icon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Home,
                                            contentDescription = "Home",
                                            modifier = Modifier.size(24.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = "Home",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = if (homeSelected) FontWeight.SemiBold else FontWeight.Medium
                                            )
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = PinkPrimary,
                                        selectedTextColor = PinkPrimary,
                                        unselectedIconColor = RoseMuted,
                                        unselectedTextColor = RoseMuted,
                                        indicatorColor = Color.Transparent
                                    ),
                                    modifier = Modifier.testTag("bottom_nav_home")
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(64.dp)
                                        .clickable(
                                            role = Role.Tab,
                                            onClick = { navigateTo(CopuleDestination.CONNECT_PARTNER) }
                                        )
                                        .semantics { contentDescription = "Connect Partner" }
                                        .testTag("bottom_nav_connect"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    IntertwinedHeartsIcon(
                                        selected = connectSelected,
                                        modifier = Modifier.size(50.dp)
                                    )
                                }
                                NavigationBarItem(
                                    selected = accountSelected,
                                    onClick = { navigateTo(CopuleDestination.ACCOUNT_SETTINGS, openRewardsTab = false) },
                                    icon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Person,
                                            contentDescription = "Account",
                                            modifier = Modifier.size(24.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = "Account",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = if (accountSelected) FontWeight.SemiBold else FontWeight.Medium
                                            )
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = PinkPrimary,
                                        selectedTextColor = PinkPrimary,
                                        unselectedIconColor = RoseMuted,
                                        unselectedTextColor = RoseMuted,
                                        indicatorColor = Color.Transparent
                                    ),
                                    modifier = Modifier.testTag("bottom_nav_account")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        if (useRail) {
                            NavigationRail(
                                containerColor = BgBottomBar,
                                contentColor = TextPrimary
                            ) {
                                NavigationRailItem(
                                    selected = currentDestination == CopuleDestination.HOME_DASHBOARD,
                                    onClick = { navigateTo(CopuleDestination.HOME_DASHBOARD) },
                                    icon = { Icon(Icons.Rounded.Home, contentDescription = "Home") },
                                    label = { Text("Home") },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = PinkPrimary,
                                        selectedTextColor = PinkPrimary,
                                        unselectedIconColor = RoseMuted,
                                        unselectedTextColor = RoseMuted,
                                        indicatorColor = PinkMutedFill
                                    )
                                )
                                NavigationRailItem(
                                    selected = currentDestination == CopuleDestination.CONNECT_PARTNER,
                                    onClick = { navigateTo(CopuleDestination.CONNECT_PARTNER) },
                                    icon = {
                                        IntertwinedHeartsIcon(
                                            selected = currentDestination == CopuleDestination.CONNECT_PARTNER,
                                            modifier = Modifier.size(40.dp)
                                        )
                                    },
                                    label = { Text("Connect") },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = PinkPrimary,
                                        selectedTextColor = PinkPrimary,
                                        unselectedIconColor = PinkPrimary,
                                        unselectedTextColor = PinkPrimary,
                                        indicatorColor = PinkMutedFill
                                    )
                                )
                                NavigationRailItem(
                                    selected = currentDestination == CopuleDestination.ACCOUNT_SETTINGS,
                                    onClick = { navigateTo(CopuleDestination.ACCOUNT_SETTINGS, openRewardsTab = false) },
                                    icon = { Icon(Icons.Rounded.Person, contentDescription = "Account") },
                                    label = { Text("Account") },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = PinkPrimary,
                                        selectedTextColor = PinkPrimary,
                                        unselectedIconColor = RoseMuted,
                                        unselectedTextColor = RoseMuted,
                                        indicatorColor = PinkMutedFill
                                    )
                                )
                            }
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            val openRewards: () -> Unit = {
                                navigateTo(CopuleDestination.ACCOUNT_SETTINGS, openRewardsTab = true)
                            }
                            val openConnectPartner: () -> Unit = {
                                navigateTo(CopuleDestination.CONNECT_PARTNER)
                            }
                            val allowedInSharerMode = currentDestination in setOf(
                                CopuleDestination.HOME_DASHBOARD,
                                CopuleDestination.CONNECTED_PARTNERS,
                                CopuleDestination.MESSAGES,
                                CopuleDestination.PERMISSIONS,
                                CopuleDestination.ADMIN_LOGIN,
                                CopuleDestination.DEVELOPER_SUPPORT,
                                CopuleDestination.BUG_FINDER,
                                CopuleDestination.APP_SETTINGS,
                                CopuleDestination.ACCOUNT_SETTINGS,
                                CopuleDestination.NOTIFICATIONS
                            )

                            val isBlockedInSharer = isCodeSharerMode && !allowedInSharerMode
                            AnimatedContent(
                                targetState = Pair(currentDestination, isBlockedInSharer),
                                transitionSpec = {
                                    if (!isNavigatingBack) {
                                        (slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 6 } +
                                            fadeIn(tween(240)) +
                                            scaleIn(initialScale = 0.97f, animationSpec = tween(260))) togetherWith
                                            (slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { -it / 8 } +
                                                fadeOut(tween(180)))
                                    } else {
                                        (slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { -it / 6 } +
                                            fadeIn(tween(240))) togetherWith
                                            (slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 5 } +
                                                fadeOut(tween(200)) +
                                                scaleOut(targetScale = 0.96f, animationSpec = tween(240)))
                                    }
                                },
                                label = "panel_screen_transition"
                            ) { (dest, sharerBlocked) ->
                            if (sharerBlocked) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    CodeSharerModeCard(
                                        onOpenAdminLogin = { navigateTo(CopuleDestination.ADMIN_LOGIN) }
                                    )
                                }
                            } else when (dest) {
                                CopuleDestination.HOME_DASHBOARD -> HomeDashboardScreen(
                                    myProfile = myProfile,
                                    profileSyncError = profileSyncError,
                                    localHeartbeat = localHeartbeat,
                                    connections = connections,
                                    activeConnection = activeConnection,
                                    partnerProfile = partnerProfile,
                                    currentUserId = currentUser.uid,
                                    isCodeSharerMode = isCodeSharerMode,
                                    adminUnlocked = adminUnlocked,
                                    adminKeyAuthUsername = adminKeyAuthUsername,
                                    onLockAdmin = viewModel::lockAdmin,
                                    onRetryProfile = viewModel::retryProfileSetup,
                                    onSelectConnection = viewModel::selectConnection,
                                    onNavigateConnectPartner = openConnectPartner,
                                    onNavigatePermissions = { navigateTo(CopuleDestination.PERMISSIONS) },
                                    onOpenChat = { navigateTo(CopuleDestination.MESSAGES) },
                                    onFeedback = viewModel::notifyMessage,
                                    appSettings = appSettings,
                                    upcomingFeatures = upcomingFeatures,
                                    appBanners = appBanners,
                                    dismissedBannerIds = dismissedBannerIds,
                                    onDismissBanner = viewModel::dismissBanner,
                                    onOpenUrl = { url -> viewModel.openSafeUrl(url) },
                                    myPaymentRequests = myPaymentRequests,
                                    serverClockOffsetMs = serverClockOffsetMs,
                                    onRefreshPartner = {
                                        PartnerSyncService.wakePresenceSync(context)
                                        viewModel.refreshCategoryTelemetry("presence")
                                        viewModel.requestPartnerTelemetry("usage", force = false)
                                    }
                                )

                                CopuleDestination.CONNECTED_PARTNERS -> ConnectedPartnersScreen(
                                    connections = connections,
                                    partnerProfile = partnerProfile,
                                    partnerProfilesMap = partnerProfilesMap,
                                    currentUserId = currentUser.uid,
                                    isCodeSharerMode = isCodeSharerMode,
                                    adminUnlocked = adminUnlocked,
                                    onNavigateConnectPartner = openConnectPartner,
                                    onSelectAndOpenChat = { conn ->
                                        viewModel.selectConnection(conn.id)
                                        navigateTo(CopuleDestination.MESSAGES)
                                    },
                                    onSelectAndOpenDeviceInfo = { conn ->
                                        viewModel.selectConnection(conn.id)
                                        navigateTo(CopuleDestination.DEVICE_INFORMATION)
                                    },
                                    onDisconnect = viewModel::disconnectPartner,
                                    onReconnect = viewModel::reconnectPartner,
                                    onRequestDisconnect = viewModel::requestDisconnect,
                                    onRespondDisconnect = viewModel::respondDisconnectRequest,
                                    onUpdateNickname = viewModel::updatePartnerNickname
                                )

                                CopuleDestination.OWNER_CONNECTION -> OwnerConnectionScreen(
                                    myProfile = myProfile,
                                    connections = connections,
                                    partnerProfilesMap = partnerProfilesMap,
                                    currentUserId = currentUser.uid,
                                    isAdminUnlocked = adminUnlocked,
                                    onOpenChat = { conn ->
                                        viewModel.selectConnection(conn.id)
                                        navigateTo(CopuleDestination.MESSAGES)
                                    },
                                    onOpenDevice = { conn ->
                                        viewModel.selectConnection(conn.id)
                                        navigateTo(CopuleDestination.DEVICE_INFORMATION)
                                    },
                                    onRequestDisconnect = viewModel::requestDisconnect,
                                    onUpdateNickname = viewModel::updatePartnerNickname
                                )

                                CopuleDestination.SHARING_CONNECTIONS -> SharingConnectionsScreen(
                                    connections = connections,
                                    partnerProfilesMap = partnerProfilesMap,
                                    currentUserId = currentUser.uid,
                                    isAdminUnlocked = adminUnlocked,
                                    onNavigateConnectPartner = openConnectPartner,
                                    onOpenChat = { conn ->
                                        viewModel.selectConnection(conn.id)
                                        navigateTo(CopuleDestination.MESSAGES)
                                    },
                                    onOpenDevice = { conn ->
                                        viewModel.selectConnection(conn.id)
                                        navigateTo(CopuleDestination.DEVICE_INFORMATION)
                                    },
                                    onDisconnect = viewModel::disconnectPartner,
                                    onReconnect = viewModel::reconnectPartner,
                                    onRespondDisconnect = viewModel::respondDisconnectRequest,
                                    onUpdateNickname = viewModel::updatePartnerNickname
                                )

                                CopuleDestination.CONNECT_PARTNER -> ConnectPartnerScreen(
                                    activeSharingCount = activeSharingCount,
                                    isAdminUnlocked = adminUnlocked,
                                    isBusy = isBusy,
                                    onEstablishConnection = { code, nickname ->
                                        viewModel.connectByCode(code, nickname) {
                                            navigateTo(CopuleDestination.CONNECTED_PARTNERS)
                                        }
                                    },
                                    onViewConnectedPartners = { navigateTo(CopuleDestination.CONNECTED_PARTNERS) }
                                )

                                CopuleDestination.DEVICE_INFORMATION -> DeviceInformationScreen(
                                    myProfile = myProfile,
                                    activeConnection = activeConnection,
                                    partnerProfile = partnerProfile,
                                    currentUserId = currentUser.uid,
                                    onAddConnection = openConnectPartner,
                                    onOpenRewards = openRewards,
                                    serverClockOffsetMs = serverClockOffsetMs,
                                    onRefresh = {
                                        PartnerSyncService.wakePresenceSync(context)
                                        viewModel.refreshCategoryTelemetry("presence")
                                    }
                                )

                                CopuleDestination.APP_USAGE -> AppUsageScreen(
                                    myProfile = myProfile,
                                    activeConnection = activeConnection,
                                    partnerProfile = partnerProfile,
                                    partnerTelemetry = partnerTelemetry,
                                    currentUserId = currentUser.uid,
                                    onAddConnection = openConnectPartner,
                                    onOpenRewards = openRewards
                                )

                                CopuleDestination.APP_LIST -> AppListScreen(
                                    myProfile = myProfile,
                                    activeConnection = activeConnection,
                                    partnerProfile = partnerProfile,
                                    partnerTelemetry = partnerTelemetry,
                                    currentUserId = currentUser.uid,
                                    onAddConnection = openConnectPartner,
                                    onOpenRewards = openRewards
                                )

                                CopuleDestination.CONTACTS -> ContactsScreen(
                                    myProfile = myProfile,
                                    activeConnection = activeConnection,
                                    partnerProfile = partnerProfile,
                                    partnerTelemetry = partnerTelemetry,
                                    currentUserId = currentUser.uid,
                                    onAddConnection = openConnectPartner,
                                    onOpenRewards = openRewards,
                                    onRefresh = { viewModel.refreshCategoryTelemetry("contacts") }
                                )

                                CopuleDestination.FILE_MANAGER -> FileManagerScreen(
                                    myProfile = myProfile,
                                    activeConnection = activeConnection,
                                    partnerProfile = partnerProfile,
                                    partnerTelemetry = partnerTelemetry,
                                    fileViewerState = fileViewerState,
                                    currentUserId = currentUser.uid,
                                    onOpenPartnerFile = viewModel::openPartnerFile,
                                    onDismissFileViewer = viewModel::dismissFileViewer,
                                    onOpenFileExternally = viewModel::openFileWithSystem,
                                    onAddConnection = openConnectPartner,
                                    onOpenRewards = openRewards,
                                    onRefresh = { viewModel.refreshCategoryTelemetry("files") }
                                )

                                CopuleDestination.CALL_LIST -> CallListScreen(
                                    myProfile = myProfile,
                                    activeConnection = activeConnection,
                                    partnerProfile = partnerProfile,
                                    partnerTelemetry = partnerTelemetry,
                                    currentUserId = currentUser.uid,
                                    onAddConnection = openConnectPartner,
                                    onOpenRewards = openRewards,
                                    onRefresh = { viewModel.refreshCategoryTelemetry("callLog") }
                                )

                                CopuleDestination.CALL_DETECTION -> CallDetectionScreen(
                                    myProfile = myProfile,
                                    activeConnection = activeConnection,
                                    partnerProfile = partnerProfile,
                                    currentUserId = currentUser.uid,
                                    callDetectionEnabled = callDetectionEnabled,
                                    isVibrationActive = isCallVibrationActive,
                                    activeCall = activeDetectedCall,
                                    detectedCallsHistory = detectedCallsHistory,
                                    onToggleCallDetection = viewModel::toggleCallDetection,
                                    onStopVibration = viewModel::stopCallDetectionVibration,
                                    onClearHistory = viewModel::clearDetectedCallsHistory,
                                    onAddConnection = openConnectPartner,
                                    onOpenRewards = openRewards
                                )

                                CopuleDestination.RING_PARTNER -> RingPartnerScreen(
                                    myProfile = myProfile,
                                    activeConnection = activeConnection,
                                    partnerProfile = partnerProfile,
                                    currentUserId = currentUser.uid,
                                    isRinging = isOutgoingRinging,
                                    cooldownSeconds = ringCooldownSeconds,
                                    ringStatusMessage = ringStatusMessage,
                                    onTriggerRing = viewModel::triggerRingPartner,
                                    onStopRing = viewModel::stopOutgoingRing,
                                    onOpenRewards = openRewards,
                                    eventHistory = partnerEvents,
                                    serverClockOffsetMs = serverClockOffsetMs
                                )

                                CopuleDestination.NUDGE -> NudgeScreen(
                                    myProfile = myProfile,
                                    activeConnection = activeConnection,
                                    partnerProfile = partnerProfile,
                                    currentUserId = currentUser.uid,
                                    isBusy = isBusy,
                                    onSendNudge = viewModel::sendNudge,
                                    onOpenRewards = openRewards,
                                    eventHistory = partnerEvents
                                )

                                CopuleDestination.MESSAGES -> MessagesScreen(
                                    myProfile = myProfile,
                                    activeConnection = activeConnection,
                                    partnerProfile = partnerProfile,
                                    messagesState = messagesState,
                                    currentUserId = currentUser.uid,
                                    onSendMessage = viewModel::sendMessage,
                                    onMarkMessagesRead = viewModel::markVisibleMessagesRead,
                                    onAddConnection = openConnectPartner,
                                    onOpenRewards = openRewards
                                )

                                CopuleDestination.LINK_OPENER -> LinkOpenerScreen(
                                    myProfile = myProfile,
                                    activeConnection = activeConnection,
                                    partnerProfile = partnerProfile,
                                    currentUserId = currentUser.uid,
                                    isBusy = isBusy,
                                    onSendLink = viewModel::sendLinkOpener,
                                    onOpenRewards = openRewards,
                                    eventHistory = partnerEvents
                                )

                                CopuleDestination.APP_SETTINGS -> SettingsScreen(
                                    onFeedback = viewModel::notifyMessage,
                                    isUpdateAvailable = isAppUpdateAvailable,
                                    onCheckForUpdates = { showManualUpdateDialog = true }
                                )

                                CopuleDestination.PERMISSIONS -> PermissionsScreen(
                                    localHeartbeat = localHeartbeat,
                                    onRefreshPermissions = { viewModel.refreshPermissionsAndHeartbeat(syncToCloud = false) },
                                    onOpenFileManager = { navigateTo(CopuleDestination.FILE_MANAGER) },
                                    onFeedback = viewModel::notifyMessage
                                )

                                CopuleDestination.DEVELOPER_SUPPORT -> DeveloperSupportScreen(
                                    onOpenUrl = { url -> viewModel.openSafeUrl(url) },
                                    onFeedback = viewModel::notifyMessage,
                                    mySupportTickets = mySupportTickets,
                                    onSubmitSupportTicket = { sub, msg -> viewModel.submitSupportTicket(sub, msg) },
                                    onSubmitSupportTicketWithCategory = viewModel::submitSupportTicket,
                                    selectedTicketId = selectedSupportTicketId,
                                    activeTicketMessages = activeTicketMessages,
                                    onSelectTicket = viewModel::selectSupportTicket,
                                    onSendTicketReply = viewModel::sendSupportTicketMessage,
                                    onToggleTicketClosed = viewModel::toggleSupportTicketClosed,
                                    onOpenSuperAdminLogin = onOpenSuperAdminLogin
                                )

                                CopuleDestination.BUG_FINDER -> BugFinderScreen(
                                    appSettings = appSettings,
                                    myBugReports = myBugReports,
                                    isBusy = isBusy,
                                    onSubmitBugReport = viewModel::submitBugReport
                                )

                                CopuleDestination.ADMIN_LOGIN -> AdminLoginScreen(
                                    myProfile = myProfile,
                                    adminUnlocked = adminUnlocked,
                                    adminKeyAuthUsername = adminKeyAuthUsername,
                                    isBusy = isBusy,
                                    onOpenDeveloperSupport = { navigateTo(CopuleDestination.DEVELOPER_SUPPORT) },
                                    onSetupOrLoginAdmin = { user, pass ->
                                        viewModel.setupOrLoginAdmin(user, pass) {
                                            navHistory.clear()
                                            currentDestination = CopuleDestination.HOME_DASHBOARD
                                        }
                                    },
                                    onLockAdmin = viewModel::lockAdmin,
                                    onTripleFingerSuperAdmin = onOpenSuperAdminLogin,
                                    syncDiagnostics = syncDiagnostics,
                                    localReachabilityState = localReachabilityState,
                                    onExportDiagnosticsSummary = viewModel::exportSyncDiagnosticsSummary,
                                    onClearDiagnostics = viewModel::clearSyncDiagnostics,
                                    onFeedback = viewModel::notifyMessage
                                )

                                CopuleDestination.ACCOUNT_SETTINGS -> AccountAndSettingsScreen(
                                    myProfile = myProfile,
                                    profileSyncError = profileSyncError,
                                    connections = connections,
                                    userEmail = currentUser.email,
                                    openRewardsByDefault = openRewardsByDefault,
                                    claimingRewardKey = claimingRewardKey,
                                    pendingUsageBuffer = pendingUsageBuffer,
                                    onRetryProfile = viewModel::retryProfileSetup,
                                    onClaimStarter = viewModel::claimStarterPack,
                                    onClaimWelcome = viewModel::claimWelcomeBonus,
                                    onClaimNewConnection = viewModel::claimNewConnectionMilestone,
                                    onClaimConnectPartner = viewModel::claimConnectPartnerMilestone,
                                    onClaimDailyFileManager = viewModel::claimDailyFileManagerTask,
                                    onClaimDailyRingSessions = viewModel::claimDailyRingSessionsTask,
                                    onClaimDailyAdminLogins = viewModel::claimDailyAdminLoginsTask,
                                    onClaimDailyAppUse = viewModel::claimDailyAppUseTask,
                                    onClaimDailyMessage = viewModel::claimDailyMessageTask,
                                    onFeedback = viewModel::notifyMessage,
                                    onSignOut = handleSignOut,
                                    dynamicPackages = dynamicPackages,
                                    myPaymentRequests = myPaymentRequests,
                                    onSubmitPaymentRequest = viewModel::submitPaymentRequest,
                                    appSettings = appSettings,
                                    appBanners = appBanners,
                                    mySubscriptions = mySubscriptions,
                                    onOpenUrl = { url -> viewModel.openSafeUrl(url) },
                                    dynamicRewards = dynamicRewards,
                                    myRewardClaims = myRewardClaims,
                                    onClaimDynamicReward = viewModel::claimDynamicReward,
                                    onPaymentSubmitted = {
                                        navHistory.clear()
                                        currentDestination = CopuleDestination.HOME_DASHBOARD
                                    },
                                    isPasswordAccount = viewModel.isPasswordAccount,
                                    isEmailVerified = isEmailVerified,
                                    onSendEmailVerification = viewModel::sendEmailVerification,
                                    onVerifyEmailCodeOrLink = viewModel::verifyEmailWithCodeOrLink,
                                    onRefreshEmailVerification = viewModel::refreshEmailVerificationStatus,
                                    onUpdateProfileIdentity = viewModel::updateMyProfileIdentity
                                )

                                CopuleDestination.NOTIFICATIONS -> NotificationsScreen(
                                    events = partnerEvents,
                                    connections = connections,
                                    currentUserId = currentUser.uid,
                                    onOpenUrl = { url -> viewModel.openSafeUrl(url) },
                                    userNotifications = userNotifications,
                                    onMarkNotificationRead = viewModel::markNotificationRead
                                )
                            }
                            }
                        }
                    }

                    // Bottom Auto-Dismiss Nudge Toast Overlay (centered horizontally, never sends notification)
                    AnimatedVisibility(
                        visible = activeNudgePopup != null,
                        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 20.dp)
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            activeNudgePopup?.let { nudge ->
                                key(nudge.id) {
                                    Surface(
                                        shape = RoundedCornerShape(28.dp),
                                        color = BgSurfaceElevated,
                                        border = BorderStroke(1.5.dp, PinkPrimary),
                                        shadowElevation = 10.dp,
                                        modifier = Modifier
                                            .clickable { viewModel.dismissNudgePopup() }
                                            .testTag("nudge_popup_overlay")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(PinkMutedFill),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.TouchApp,
                                                    contentDescription = null,
                                                    tint = PinkPrimary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            Column(
                                                modifier = Modifier.weight(1f, fill = false),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                val nudgeSenderName = connections
                                                    .firstOrNull { it.id == nudge.connectionId }
                                                    ?.partnerDisplayNameFor(currentUser.uid)
                                                    ?: nudge.senderName
                                                Text(
                                                    text = "Nudge from $nudgeSenderName",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = PinkPrimary,
                                                    textAlign = TextAlign.Center
                                                )
                                                Text(
                                                    text = nudge.payloadText,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = TextPrimary,
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(
                                                onClick = { viewModel.dismissNudgePopup() },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Close,
                                                    contentDescription = "Dismiss nudge",
                                                    tint = RoseMuted,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Incoming Ring Partner Alert Banner
                    AnimatedVisibility(
                        visible = incomingRingEvent != null,
                        enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
                        exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        incomingRingEvent?.let { ring ->
                            val ringSenderName = connections
                                .firstOrNull { it.id == ring.connectionId }
                                ?.partnerDisplayNameFor(currentUser.uid)
                                ?: ring.senderName
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = BgSurfaceElevated,
                                        border = BorderStroke(1.5.dp, RedAlert),
                                        shadowElevation = 14.dp,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("incoming_ring_banner")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(16.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            PremiumIconBadge(
                                                icon = Icons.Rounded.NotificationsActive,
                                                size = 42.dp,
                                                iconSize = 22.dp,
                                                tint = PinkPrimary
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Incoming Partner Ring",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = TextPrimary
                                                )
                                                Text(
                                                    text = "$ringSenderName is ringing your device",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = TextSecondary
                                                )
                                            }
                                            Button(
                                                onClick = { viewModel.stopIncomingRing() },
                                                shape = RoundedCornerShape(50),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = PinkPrimary,
                                                    contentColor = Color.White
                                                ),
                                                modifier = Modifier.testTag("stop_incoming_ring_btn")
                                            ) {
                                                Text("Stop", fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                        }
                    }

                    // Incoming Partner Call Detection Banner (Vibration-only)
                    AnimatedVisibility(
                        visible = incomingRingEvent == null &&
                            isCallVibrationActive &&
                            activeDetectedCall != null &&
                            (!isCodeSharerMode || adminUnlocked),
                        enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
                        exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        activeDetectedCall?.let { call ->
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = BgSurfaceElevated,
                                border = BorderStroke(1.5.dp, PinkPrimary),
                                shadowElevation = 14.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { navigateTo(CopuleDestination.CALL_DETECTION) }
                                    .testTag("incoming_call_detection_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    PremiumIconBadge(
                                        icon = Icons.Rounded.Vibration,
                                        size = 42.dp,
                                        iconSize = 22.dp,
                                        tint = PinkPrimary
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        val dirLabel = if (call.direction.equals("OUTGOING", ignoreCase = true)) "Outgoing" else "Incoming"
                                        Text(
                                            text = "$dirLabel • ${call.platform} • ${call.callerName}",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Number: ${call.phoneNumber}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Button(
                                        onClick = { viewModel.stopCallDetectionVibration() },
                                        shape = RoundedCornerShape(50),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = PinkPrimary,
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier.testTag("stop_call_detection_banner_btn")
                                    ) {
                                        Text("Stop", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun IntertwinedHeartsIcon(
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "connect_footer_hearts")
    val pulseScale by transition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 950, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "heart_pulse_scale"
    )
    val glowAlpha by transition.animateFloat(
        initialValue = if (selected) 0.34f else 0.20f,
        targetValue = if (selected) 0.68f else 0.48f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 950, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "heart_glow_alpha"
    )
    val floatY by transition.animateFloat(
        initialValue = 1.5f,
        targetValue = -1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "heart_float_y"
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = pulseScale
                scaleY = pulseScale
                translationY = floatY
            }
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        PinkPrimary.copy(alpha = if (selected) 0.28f else 0.16f),
                        Color.Transparent
                    )
                )
            )
            .border(
                width = if (selected) 1.6.dp else 1.dp,
                color = if (selected) PinkPrimary.copy(alpha = 0.78f) else BorderRose.copy(alpha = 0.7f),
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas
            val cx = w / 2f
            val cy = h / 2f

            // Animated radial aura glow behind the enlarged intertwined hearts
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        PinkPrimary.copy(alpha = glowAlpha),
                        PinkSecondary.copy(alpha = glowAlpha * 0.35f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = w * 0.62f
                ),
                center = Offset(cx, cy),
                radius = w * 0.62f
            )

            fun drawOutlineHeart(offsetX: Float, offsetY: Float, s: Float, color: Color) {
                val p = Path().apply {
                    moveTo(cx + offsetX, cy + offsetY + s * 0.62f)
                    cubicTo(
                        cx + offsetX - s * 1.15f, cy + offsetY - s * 0.05f,
                        cx + offsetX - s * 0.72f, cy + offsetY - s * 0.92f,
                        cx + offsetX, cy + offsetY - s * 0.26f
                    )
                    cubicTo(
                        cx + offsetX + s * 0.72f, cy + offsetY - s * 0.92f,
                        cx + offsetX + s * 1.15f, cy + offsetY - s * 0.05f,
                        cx + offsetX, cy + offsetY + s * 0.62f
                    )
                    close()
                }
                drawPath(
                    path = p,
                    color = color,
                    style = Stroke(
                        width = 2.4.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }

            val heartScale = minOf(w, h) * 0.27f
            drawOutlineHeart(offsetX = -w * 0.10f, offsetY = 0f, s = heartScale, color = PinkSoft)
            drawOutlineHeart(offsetX = w * 0.10f, offsetY = 0f, s = heartScale, color = PinkPrimary)
        }
    }
}

