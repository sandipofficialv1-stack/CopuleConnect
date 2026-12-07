package com.example.update

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.BuildConfig
import com.example.ui.auth.SplashSessionScreen
import com.example.ui.components.CopuleCard
import com.example.ui.components.GradientPinkButton
import com.example.ui.components.InfoKeyValueRow
import com.example.ui.components.OutlinedRoseButton
import com.example.ui.components.PillTone
import com.example.ui.components.PremiumHeroBannerCard
import com.example.ui.components.PremiumIconBadge
import com.example.ui.components.PremiumProgressBar
import com.example.ui.components.StatusPill
import com.example.ui.screens.tripleFingerDoubleTapGesture
import com.example.ui.theme.BgDeep
import com.example.ui.theme.BorderBright
import com.example.ui.theme.GreenActive
import com.example.ui.theme.PinkMutedFill
import com.example.ui.theme.PinkPrimary
import com.example.ui.theme.RedAlert
import com.example.ui.theme.RedPillBg
import com.example.ui.theme.RedPillBorder
import com.example.ui.theme.RoseMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import java.io.File

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun closeApplication(context: Context) {
    val act = context.findActivity()
    if (act != null) {
        act.finishAndRemoveTask()
        act.finishAffinity()
    }
}

private fun openWifiSettings(context: Context) {
    val intent = Intent(Settings.ACTION_WIFI_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private fun openMobileDataSettings(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
    } else {
        Intent(Settings.ACTION_WIRELESS_SETTINGS)
    }.apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val ok = runCatching { context.startActivity(intent) }.isSuccess
    if (!ok) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            )
        }
    }
}

private enum class UpdateGateStage {
    CHECKING_INITIAL,
    NO_NETWORK,
    OUT_OF_DATE,
    CHECKING_FOR_UPDATE,
    UPDATE_AVAILABLE,
    DOWNLOADING,
    NEEDS_INSTALL_PERMISSION,
    INSTALLING,
    ERROR
}

@Composable
fun SplashUpdateGate(
    onOpenSuperAdminLogin: () -> Unit = {},
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var gateState by remember { mutableStateOf<UpdateGateState>(UpdateGateState.CheckingInitial) }
    var checkAttempt by remember { mutableIntStateOf(0) }
    var openedInstallSettingsOnce by remember { mutableStateOf(false) }

    fun triggerFullCheck() {
        gateState = UpdateGateState.CheckingInitial
        checkAttempt++
    }

    fun handleInstallApk(info: UpdatePackageInfo, apkFile: File) {
        if (!AppUpdateManager.canInstallUnknownApps(context)) {
            gateState = UpdateGateState.NeedsInstallPermission(info, apkFile)
            if (!openedInstallSettingsOnce) {
                openedInstallSettingsOnce = true
                AppUpdateManager.openUnknownAppSourcesSettings(context)
            }
        } else {
            val launched = AppUpdateManager.launchApkInstaller(context, apkFile)
            gateState = if (launched) {
                UpdateGateState.Installing(info, apkFile)
            } else {
                UpdateGateState.Error(
                    title = "Installer Unavailable",
                    message = "Could not open the Android package installer. Please enable Install Unknown Apps and retry.",
                    retryDownloadsStep = true
                )
            }
        }
    }

    fun startDownload(info: UpdatePackageInfo) {
        scope.launch {
            openedInstallSettingsOnce = false
            gateState = UpdateGateState.Downloading(
                info = info,
                progress = DownloadProgress(
                    downloadedBytes = 0L,
                    totalBytes = info.totalBytes,
                    progress = 0.02f,
                    percent = 0,
                    speedFormatted = "Starting...",
                    downloadedFormatted = "0 B",
                    totalFormatted = info.fileSizeFormatted
                )
            )
            val dlResult = AppUpdateManager.downloadApkWithProgress(context, info) { prog ->
                gateState = UpdateGateState.Downloading(info, prog)
            }
            dlResult.onSuccess { apkFile ->
                handleInstallApk(info, apkFile)
            }.onFailure { err ->
                gateState = UpdateGateState.Error(
                    title = "Download Failed",
                    message = err.localizedMessage ?: "Unable to download the update APK. Please check your connection and retry.",
                    retryDownloadsStep = true
                )
            }
        }
    }

    LaunchedEffect(checkAttempt) {
        if (!AppUpdateManager.isNetworkConnected(context)) {
            gateState = UpdateGateState.NoNetwork
            return@LaunchedEffect
        }
        val decisionRes = AppUpdateManager.fetchUpdateDecision(context) { targetLabel ->
            gateState = UpdateGateState.CheckingForUpdate(targetLabel)
        }
        decisionRes.onFailure { err ->
            if (!AppUpdateManager.isNetworkConnected(context)) {
                gateState = UpdateGateState.NoNetwork
            } else {
                gateState = UpdateGateState.Error(
                    title = "Version Check Failed",
                    message = err.localizedMessage ?: "Unable to verify app version right now."
                )
            }
        }.onSuccess { decision ->
            when (decision) {
                UpdateDecision.UpToDate -> {
                    gateState = UpdateGateState.Passed
                }
                is UpdateDecision.UpdateReady -> {
                    gateState = UpdateGateState.UpdateAvailable(
                        info = decision.info,
                        isMandatory = decision.isMandatory,
                        releaseNotes = decision.releaseNotes
                    )
                }
            }
        }
    }

    // Resume listener: automatically re-checks network or triggers APK install after granting permission
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                when (val current = gateState) {
                    is UpdateGateState.NoNetwork -> {
                        if (AppUpdateManager.isNetworkConnected(context)) {
                            triggerFullCheck()
                        }
                    }
                    is UpdateGateState.NeedsInstallPermission -> {
                        if (AppUpdateManager.canInstallUnknownApps(context)) {
                            val launched = AppUpdateManager.launchApkInstaller(context, current.apkFile)
                            gateState = if (launched) {
                                UpdateGateState.Installing(current.info, current.apkFile)
                            } else {
                                UpdateGateState.Error(
                                    title = "Installer Unavailable",
                                    message = "Could not open the Android package installer. Please retry.",
                                    retryDownloadsStep = true
                                )
                            }
                        }
                    }
                    else -> Unit
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (gateState is UpdateGateState.Passed) {
        content()
        return
    }

    BackHandler(enabled = true) {
        closeApplication(context)
    }

    var latestCheckingForUpdate by remember { mutableStateOf<UpdateGateState.CheckingForUpdate?>(null) }
    var latestOutOfDate by remember { mutableStateOf<UpdateGateState.OutOfDate?>(null) }
    var latestUpdateAvailable by remember { mutableStateOf<UpdateGateState.UpdateAvailable?>(null) }
    var latestDownloading by remember { mutableStateOf<UpdateGateState.Downloading?>(null) }
    var latestNeedsPermission by remember { mutableStateOf<UpdateGateState.NeedsInstallPermission?>(null) }
    var latestInstalling by remember { mutableStateOf<UpdateGateState.Installing?>(null) }
    var latestError by remember { mutableStateOf<UpdateGateState.Error?>(null) }

    when (val s = gateState) {
        is UpdateGateState.CheckingForUpdate -> latestCheckingForUpdate = s
        is UpdateGateState.OutOfDate -> latestOutOfDate = s
        is UpdateGateState.UpdateAvailable -> latestUpdateAvailable = s
        is UpdateGateState.Downloading -> latestDownloading = s
        is UpdateGateState.NeedsInstallPermission -> latestNeedsPermission = s
        is UpdateGateState.Installing -> latestInstalling = s
        is UpdateGateState.Error -> latestError = s
        else -> Unit
    }

    val stage = when (gateState) {
        is UpdateGateState.CheckingInitial -> UpdateGateStage.CHECKING_INITIAL
        is UpdateGateState.NoNetwork -> UpdateGateStage.NO_NETWORK
        is UpdateGateState.OutOfDate -> UpdateGateStage.OUT_OF_DATE
        is UpdateGateState.CheckingForUpdate -> UpdateGateStage.CHECKING_FOR_UPDATE
        is UpdateGateState.UpdateAvailable -> UpdateGateStage.UPDATE_AVAILABLE
        is UpdateGateState.Downloading -> UpdateGateStage.DOWNLOADING
        is UpdateGateState.NeedsInstallPermission -> UpdateGateStage.NEEDS_INSTALL_PERMISSION
        is UpdateGateState.Installing -> UpdateGateStage.INSTALLING
        is UpdateGateState.Error -> UpdateGateStage.ERROR
        is UpdateGateState.Passed -> UpdateGateStage.CHECKING_INITIAL
    }

    AnimatedContent(
        targetState = stage,
        transitionSpec = {
            (fadeIn(tween(240)) + scaleIn(initialScale = 0.96f, animationSpec = tween(240))) togetherWith
                (fadeOut(tween(180)) + scaleOut(targetScale = 0.96f, animationSpec = tween(180)))
        },
        label = "splash_update_gate_transition"
    ) { currentStage ->
    when (currentStage) {
        UpdateGateStage.CHECKING_INITIAL -> {
            SplashSessionScreen(statusText = "Checking network & app version...")
        }
        UpdateGateStage.CHECKING_FOR_UPDATE -> {
            val verLabel = latestCheckingForUpdate?.remoteVersion.orEmpty()
            SplashSessionScreen(
                statusText = if (verLabel.isNotBlank()) "Checking for update ($verLabel)..." else "Checking for update..."
            )
        }
        else -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(BgDeep)
                    .safeDrawingPadding()
                    .tripleFingerDoubleTapGesture(onOpenSuperAdminLogin)
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 520.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    when (currentStage) {
                        UpdateGateStage.NO_NETWORK -> {
                            PremiumHeroBannerCard(borderColor = RedPillBorder) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    PremiumIconBadge(
                                        icon = Icons.Rounded.WifiOff,
                                        contentDescription = "Network Unavailable",
                                        size = 48.dp,
                                        iconSize = 24.dp,
                                        tint = RedAlert,
                                        containerColor = RedPillBg,
                                        borderColor = RedPillBorder
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = "Network Unavailable",
                                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                            color = TextPrimary
                                        )
                                        Text(
                                            text = "Connect to Wi-Fi or Mobile Data to continue.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                    }
                                }
                            }

                            CopuleCard {
                                Text(
                                    text = "No active internet connection detected. Use one of the options below to connect and retry:",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                                OutlinedRoseButton(
                                    text = "Connect via Wi-Fi Settings",
                                    icon = Icons.Rounded.Wifi,
                                    onClick = { openWifiSettings(context) },
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "update_wifi_settings_btn"
                                )
                                OutlinedRoseButton(
                                    text = "Mobile Data & Internet Settings",
                                    icon = Icons.Rounded.SignalCellularAlt,
                                    onClick = { openMobileDataSettings(context) },
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "update_mobile_data_btn"
                                )
                                GradientPinkButton(
                                    text = "Retry Connection",
                                    icon = Icons.Rounded.Refresh,
                                    onClick = { triggerFullCheck() },
                                    testTag = "update_retry_network_btn"
                                )
                                OutlinedRoseButton(
                                    text = "Close App",
                                    icon = Icons.Rounded.Close,
                                    onClick = { closeApplication(context) },
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "update_no_network_close_btn"
                                )
                            }
                        }

                        UpdateGateStage.OUT_OF_DATE -> {
                            val outState = latestOutOfDate ?: return@Column
                            PremiumHeroBannerCard(borderColor = RedPillBorder) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    PremiumIconBadge(
                                        icon = Icons.Rounded.WarningAmber,
                                        contentDescription = "Out of date",
                                        size = 48.dp,
                                        iconSize = 24.dp,
                                        tint = RedAlert,
                                        containerColor = RedPillBg,
                                        borderColor = RedPillBorder
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = "Your application is out of date",
                                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                            color = TextPrimary
                                        )
                                        Text(
                                            text = "Installed: ${outState.installedVersion} • Server: ${outState.remoteVersion}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = RoseMuted
                                        )
                                    }
                                }
                            }

                            CopuleCard(borderColor = RedPillBorder) {
                                Text(
                                    text = "This application build is no longer valid for the active release channel. Please close the app.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                                GradientPinkButton(
                                    text = "Close",
                                    icon = Icons.Rounded.Close,
                                    onClick = { closeApplication(context) },
                                    testTag = "update_out_of_date_close_btn"
                                )
                            }
                        }

                        UpdateGateStage.UPDATE_AVAILABLE -> {
                            val availState = latestUpdateAvailable ?: return@Column
                            val info = availState.info
                            PremiumHeroBannerCard(borderColor = BorderBright.copy(alpha = 0.72f)) {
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
                                            icon = Icons.Rounded.SystemUpdate,
                                            contentDescription = "Update Available",
                                            size = 46.dp,
                                            iconSize = 22.dp,
                                            tint = Color.White,
                                            containerColor = PinkPrimary,
                                            borderColor = BorderBright
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = if (availState.isMandatory) "Required Update" else "Update Available",
                                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                                color = TextPrimary
                                            )
                                            Text(
                                                text = if (availState.isMandatory) {
                                                    "Mandatory CoupleConnect upgrade"
                                                } else {
                                                    "New recommended version ready"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TextSecondary
                                            )
                                        }
                                    }
                                    StatusPill(
                                        text = info.remoteVersion,
                                        tone = if (availState.isMandatory) PillTone.RED else PillTone.ROSE
                                    )
                                }
                            }

                            CopuleCard {
                                InfoKeyValueRow("File Name", info.fileName)
                                InfoKeyValueRow("File Size", info.fileSizeFormatted, valueColor = PinkPrimary)
                                InfoKeyValueRow("Current Version", "v${BuildConfig.VERSION_NAME}")
                                InfoKeyValueRow("New Version", info.remoteVersion, valueColor = GreenActive)
                                InfoKeyValueRow(
                                    "Update Mode",
                                    if (availState.isMandatory) "Mandatory" else "Optional",
                                    valueColor = if (availState.isMandatory) RedAlert else GreenActive
                                )
                                if (availState.releaseNotes.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "What's New:",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = PinkPrimary
                                    )
                                    Text(
                                        text = availState.releaseNotes,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }

                                Spacer(Modifier.height(4.dp))

                                GradientPinkButton(
                                    text = "Update Now",
                                    icon = Icons.Rounded.SystemUpdate,
                                    onClick = { startDownload(info) },
                                    testTag = "update_start_download_btn"
                                )
                                if (!availState.isMandatory) {
                                    OutlinedRoseButton(
                                        text = "Update Later",
                                        icon = Icons.Rounded.Refresh,
                                        onClick = { gateState = UpdateGateState.Passed },
                                        modifier = Modifier.fillMaxWidth(),
                                        testTag = "update_later_btn"
                                    )
                                } else {
                                    OutlinedRoseButton(
                                        text = "Close",
                                        icon = Icons.Rounded.Close,
                                        onClick = { closeApplication(context) },
                                        modifier = Modifier.fillMaxWidth(),
                                        testTag = "update_decline_close_btn"
                                    )
                                }
                            }
                        }

                        UpdateGateStage.DOWNLOADING -> {
                            val dlState = latestDownloading ?: return@Column
                            val info = dlState.info
                            val prog = dlState.progress
                            PremiumHeroBannerCard {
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
                                            icon = Icons.Rounded.Downloading,
                                            contentDescription = "Downloading Update",
                                            size = 46.dp,
                                            iconSize = 22.dp,
                                            tint = PinkPrimary,
                                            containerColor = PinkMutedFill
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = "Downloading Update...",
                                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                                color = TextPrimary
                                            )
                                            Text(
                                                text = info.fileName,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TextSecondary
                                            )
                                        }
                                    }
                                    StatusPill(text = "${prog.percent}%", tone = PillTone.ROSE, showDot = false)
                                }
                            }

                            CopuleCard {
                                PremiumProgressBar(
                                    progress = prog.progress.coerceAtLeast(0.02f),
                                    height = 10.dp
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${prog.downloadedFormatted} / ${prog.totalFormatted}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = prog.speedFormatted,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = GreenActive
                                    )
                                }
                                InfoKeyValueRow("Progress", "${prog.percent}%", valueColor = PinkPrimary)
                                InfoKeyValueRow("Download Speed", prog.speedFormatted, valueColor = GreenActive)
                            }
                        }

                        UpdateGateStage.NEEDS_INSTALL_PERMISSION -> {
                            val permState = latestNeedsPermission ?: return@Column
                            CopuleCard(borderColor = BorderBright) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    PremiumIconBadge(
                                        icon = Icons.Rounded.Security,
                                        contentDescription = "Install Permission Required",
                                        size = 44.dp,
                                        iconSize = 22.dp
                                    )
                                    Column {
                                        Text(
                                            text = "Allow Unknown Apps Install",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = TextPrimary
                                        )
                                        Text(
                                            text = "Required once to install ${permState.info.fileName}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = RoseMuted
                                        )
                                    }
                                }
                                Text(
                                    text = "Tap below to allow CopuleConnect to install app updates. Once enabled, installation will start automatically when you return.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                                GradientPinkButton(
                                    text = "Allow Install Permission",
                                    icon = Icons.Rounded.Security,
                                    onClick = { AppUpdateManager.openUnknownAppSourcesSettings(context) },
                                    testTag = "update_allow_unknown_apps_btn"
                                )
                                OutlinedRoseButton(
                                    text = "Close",
                                    icon = Icons.Rounded.Close,
                                    onClick = { closeApplication(context) },
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "update_perm_close_btn"
                                )
                            }
                        }

                        UpdateGateStage.INSTALLING -> {
                            val instState = latestInstalling ?: return@Column
                            CopuleCard {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    PremiumIconBadge(
                                        icon = Icons.Rounded.InstallMobile,
                                        contentDescription = "Installing Update",
                                        size = 44.dp,
                                        iconSize = 22.dp
                                    )
                                    Column {
                                        Text(
                                            text = "Ready to Install",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = TextPrimary
                                        )
                                        Text(
                                            text = instState.info.fileName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = PinkPrimary
                                        )
                                    }
                                }
                                Text(
                                    text = "Confirm the Android package installer prompt to update CopuleConnect. The app will reopen automatically after installation.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                                GradientPinkButton(
                                    text = "Install Update",
                                    icon = Icons.Rounded.InstallMobile,
                                    onClick = { handleInstallApk(instState.info, instState.apkFile) },
                                    testTag = "update_relaunch_install_btn"
                                )
                                OutlinedRoseButton(
                                    text = "Close",
                                    icon = Icons.Rounded.Close,
                                    onClick = { closeApplication(context) },
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "update_installing_close_btn"
                                )
                            }
                        }

                        UpdateGateStage.ERROR -> {
                            val errState = latestError ?: return@Column
                            CopuleCard(borderColor = RedPillBorder) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    PremiumIconBadge(
                                        icon = Icons.Rounded.WarningAmber,
                                        contentDescription = errState.title,
                                        tint = RedAlert,
                                        containerColor = RedPillBg,
                                        borderColor = RedPillBorder
                                    )
                                    Text(
                                        text = errState.title,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = TextPrimary
                                    )
                                }
                                Text(
                                    text = errState.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                                GradientPinkButton(
                                    text = "Retry",
                                    icon = Icons.Rounded.Refresh,
                                    onClick = { triggerFullCheck() },
                                    testTag = "update_error_retry_btn"
                                )
                                OutlinedRoseButton(
                                    text = "Close",
                                    icon = Icons.Rounded.Close,
                                    onClick = { closeApplication(context) },
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "update_error_close_btn"
                                )
                            }
                        }

                        UpdateGateStage.CHECKING_INITIAL,
                        UpdateGateStage.CHECKING_FOR_UPDATE -> Unit
                    }
                }
            }
        }
    }
    }
}
