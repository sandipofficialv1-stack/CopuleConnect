package com.example.device

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.Process
import android.provider.BlockedNumberContract
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.data.AppUsageEntry
import com.example.data.CallLogEntry
import com.example.data.ContactEntry
import com.example.data.InstalledAppEntry
import com.example.data.PermissionKey
import com.example.data.SharedFileEntry
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class HeartbeatSnapshot(
    val deviceName: String,
    val deviceModel: String,
    val androidVersion: String,
    val batteryPercent: Int,
    val batteryCharging: Boolean = false,
    val screenOn: Boolean,
    val networkStatus: String,
    val hasValidatedInternet: Boolean = networkStatus.equals("Connected", ignoreCase = true),
    val foregroundAppName: String,
    val totalScreenTimeMinutes: Int,
    val usedAppsCount: Int,
    val permissionsGrantedMap: Map<String, Boolean>,
    val usageDateLabel: String,
    val usageApps: List<AppUsageEntry>,
    val lastScreenOnMillis: Long = System.currentTimeMillis()
)

data class LivePresenceSnapshot(
    val screenOn: Boolean,
    val foregroundAppName: String,
    val batteryPercent: Int,
    val batteryCharging: Boolean = false,
    val networkStatus: String,
    val lastScreenOnMillis: Long,
    val hasValidatedInternet: Boolean = networkStatus.equals("Connected", ignoreCase = true),
    val usageAccessGranted: Boolean = true
)

class DeviceTelemetryCollector(private val context: Context) {

    @Volatile
    private var cachedLastScreenOnMillis: Long = 0L

    @Volatile
    private var cachedHomePackages: Set<String>? = null

    @Volatile
    private var cachedHomePackagesUpdatedMs: Long = 0L

    @Volatile
    private var lastEventScanTimeMs: Long = 0L

    @Volatile
    private var cachedForegroundPkg: String? = null

    private val appLabelCache = ConcurrentHashMap<String, String>()
    private val appIconCache = ConcurrentHashMap<String, String>()

    private val powerManager by lazy { context.getSystemService(Context.POWER_SERVICE) as? PowerManager }
    private val connectivityManager by lazy { context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager }
    private val usageStatsManager by lazy { context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager }
    private val batteryManager by lazy { context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager }
    private val appOpsManager by lazy { context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager }

    @Volatile
    private var cachedUsageAccessGranted: Boolean? = null

    @Volatile
    private var cachedUsageAccessCheckedAtMs: Long = 0L

    fun resetPresenceCursor() {
        lastEventScanTimeMs = 0L
        cachedForegroundPkg = null
        cachedUsageAccessGranted = null
        cachedUsageAccessCheckedAtMs = 0L
    }

    fun collectDeviceName(): String {
        val manu = Build.MANUFACTURER.trim()
        val model = Build.MODEL.trim()
        return if (model.lowercase(Locale.US).startsWith(manu.lowercase(Locale.US))) {
            model.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
        } else {
            val niceManu = manu.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
            "$niceManu $model".trim()
        }.ifBlank { "Android Device" }.take(90)
    }

    fun collectDeviceModel(): String {
        val hardware = Build.HARDWARE.trim()
        return if (hardware.isNotBlank()) "${Build.MODEL} ($hardware)" else Build.MODEL
    }

    fun collectAndroidVersion(): String = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

    fun collectBatteryPercent(): Int {
        return try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) {
                ((level * 100f) / scale).toInt().coerceIn(0, 100)
            } else {
                val cap = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 100
                cap.coerceIn(0, 100)
            }
        } catch (_: Throwable) {
            100
        }
    }

    fun collectBatteryCharging(): Boolean {
        return try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            if (plugged > 0 ||
                status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            ) {
                true
            } else {
                batteryManager?.isCharging == true
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun isScreenInteractive(): Boolean {
        val on = try {
            powerManager?.isInteractive ?: true
        } catch (_: Throwable) {
            true
        }
        if (on) {
            cachedLastScreenOnMillis = System.currentTimeMillis()
        }
        return on
    }

    @Suppress("DEPRECATION")
    fun assessNetwork(): NetworkAssessment {
        val cm = connectivityManager ?: return NetworkAssessment(
            hasAnyTransport = false,
            hasValidatedInternet = false,
            isCaptiveOrSuspended = false,
            transportType = "NONE"
        )
        fun hasTransport(caps: NetworkCapabilities?): Boolean {
            if (caps == null) return false
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 &&
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_LOWPAN))
        }
        fun transportLabel(caps: NetworkCapabilities?): String = when {
            caps == null -> "NONE"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "OTHER"
        }
        fun isBlockedOrCaptive(caps: NetworkCapabilities?): Boolean {
            if (caps == null) return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)
            ) {
                return true
            }
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)) {
                return true
            }
            return false
        }

        val candidateCaps = ArrayList<NetworkCapabilities>(4)
        try {
            cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }?.let { candidateCaps.add(it) }
        } catch (_: Throwable) {
        }
        try {
            cm.allNetworks.forEach { net ->
                cm.getNetworkCapabilities(net)?.let { candidateCaps.add(it) }
            }
        } catch (_: Throwable) {
        }

        val workingCaps = candidateCaps.filter { hasTransport(it) && !isBlockedOrCaptive(it) }
        val validated = workingCaps.firstOrNull { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
        val anyWorking = validated ?: workingCaps.firstOrNull()
        val anyCaptiveOrSuspended = workingCaps.isEmpty() && candidateCaps.any { hasTransport(it) && isBlockedOrCaptive(it) }
        val hasTransportNow = anyWorking != null
        val hasValidatedNow = validated != null
        val nowMs = System.currentTimeMillis()
        val effective = NetworkTransitionEvaluator.shouldTreatAsConnected(
            hasAnyTransport = hasTransportNow,
            hasValidatedInternet = hasValidatedNow,
            isCaptiveOrSuspended = anyCaptiveOrSuspended,
            lastTransportChangeMs = SyncHealthTracker.lastTransportChangeMs(),
            lastServerAckMs = SyncHealthTracker.getLastServerAckMs(),
            nowMs = nowMs
        )
        val failures = SyncHealthTracker.getConsecutiveFailures()
        val assessment = NetworkAssessment(
            hasAnyTransport = hasTransportNow,
            hasValidatedInternet = hasValidatedNow,
            isCaptiveOrSuspended = anyCaptiveOrSuspended,
            transportType = transportLabel(anyWorking),
            withinTransitionGrace = hasTransportNow && !hasValidatedNow && effective,
            backendReachable = failures < 3,
            backendFailureCount = failures
        )
        SyncHealthTracker.setReachabilityState(assessment.resolveReachabilityState())
        return assessment
    }

    fun collectNetworkStatus(): String = assessNetwork().toNetworkStatusLabel()

    fun hasUsageAccess(): Boolean {
        return try {
            val appOps = appOpsManager ?: return false
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            }
            val granted = mode == AppOpsManager.MODE_ALLOWED
            cachedUsageAccessGranted = granted
            cachedUsageAccessCheckedAtMs = System.currentTimeMillis()
            granted
        } catch (_: Throwable) {
            false
        }
    }

    private fun hasUsageAccessFast(now: Long): Boolean {
        val cached = cachedUsageAccessGranted
        if (cached != null && (now - cachedUsageAccessCheckedAtMs) < 10_000L) {
            return cached
        }
        return hasUsageAccess()
    }

    fun hasNotificationsPermission(): Boolean {
        return try {
            val enabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                enabled && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else {
                enabled
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun hasContactsPermission(): Boolean = try {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun hasCallLogPermission(): Boolean = try {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun hasPhoneStatePermission(): Boolean = try {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun hasCallDetectionAccess(): Boolean = try {
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        flat.split(':').any { entry ->
            val comp = android.content.ComponentName.unflattenFromString(entry)
            comp?.packageName == context.packageName || entry.contains(context.packageName)
        }
    } catch (_: Throwable) {
        false
    }

    fun resolveContactNameForNumber(number: String): String {
        val clean = number.trim()
        if (clean.isBlank() || !hasContactsPermission()) return ""
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(clean)
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.trim().orEmpty().take(60)
                } else ""
            }.orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    fun resolvePhoneNumberForContactName(contactName: String): String {
        val clean = contactName.trim()
        if (clean.isBlank() || !hasContactsPermission()) return ""
        return try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} = ?",
                arrayOf(clean),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.trim().orEmpty().take(32)
                } else ""
            }.orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    @SuppressLint("MissingPermission")
    fun findRecentOutgoingPhoneCall(sinceMs: Long): Pair<String, String>? {
        if (!hasCallLogPermission()) return null
        return try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(
                    CallLog.Calls.NUMBER,
                    CallLog.Calls.CACHED_NAME,
                    CallLog.Calls.DATE
                ),
                "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.DATE} >= ?",
                arrayOf(CallLog.Calls.OUTGOING_TYPE.toString(), sinceMs.toString()),
                "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                var bestDate = -1L
                var bestNumber = ""
                var bestName = ""
                var rowsChecked = 0
                while (cursor.moveToNext() && rowsChecked < 10) {
                    rowsChecked++
                    val number = cursor.getString(0)?.trim().orEmpty()
                    val cachedName = cursor.getString(1)?.trim().orEmpty()
                    val dateMs = cursor.getLong(2)
                    if ((number.isNotBlank() || cachedName.isNotBlank()) && dateMs >= bestDate) {
                        bestDate = dateMs
                        bestNumber = number
                        bestName = cachedName
                    }
                }
                if (bestDate < 0L) return@use null
                val resolved = bestName.ifBlank {
                    if (bestNumber.isNotBlank()) resolveContactNameForNumber(bestNumber) else ""
                }
                bestNumber to resolved
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Environment.isExternalStorageManager()
            } catch (_: Throwable) {
                false
            }
        } else {
            try {
                context.contentResolver.persistedUriPermissions.isNotEmpty()
            } catch (_: Throwable) {
                false
            }
        }
    }

    fun hasFilesAuthorization(additionalPickedCount: Int = 0): Boolean = try {
        hasAllFilesAccess() ||
            context.contentResolver.persistedUriPermissions.isNotEmpty() ||
            additionalPickedCount > 0
    } catch (_: Throwable) {
        additionalPickedCount > 0
    }

    fun isIgnoringBatteryOptimizations(): Boolean = try {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    } catch (_: Throwable) {
        false
    }

    fun hasDndAccess(): Boolean = try {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.isNotificationPolicyAccessGranted == true
    } catch (_: Throwable) {
        false
    }

    fun hasOverlayPermission(): Boolean = try {
        Settings.canDrawOverlays(context)
    } catch (_: Throwable) {
        false
    }

    fun canOpenExternalLinks(): Boolean = try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
        intent.resolveActivity(context.packageManager) != null
    } catch (_: Throwable) {
        false
    }

    fun collectPermissionsMap(additionalPickedFiles: Int = 0): Map<String, Boolean> {
        val notif = hasNotificationsPermission()
        return mapOf(
            PermissionKey.USAGE_ACCESS.key to hasUsageAccess(),
            PermissionKey.NOTIFICATIONS.key to notif,
            PermissionKey.CONTACTS.key to hasContactsPermission(),
            PermissionKey.FILES.key to hasFilesAuthorization(additionalPickedFiles),
            PermissionKey.OVERLAY_POPUPS.key to hasOverlayPermission(),
            PermissionKey.FOREGROUND_SERVICES.key to true,
            PermissionKey.BATTERY_OPTIMIZATION.key to isIgnoringBatteryOptimizations(),
            PermissionKey.DND_ACCESS.key to hasDndAccess(),
            PermissionKey.RING_ALERTS.key to notif,
            PermissionKey.LINK_OPENER.key to canOpenExternalLinks(),
            PermissionKey.CALL_LOG.key to hasCallLogPermission(),
            PermissionKey.PHONE_STATE.key to hasPhoneStatePermission(),
            PermissionKey.CALL_DETECTION.key to hasCallDetectionAccess()
        )
    }

    private fun getHomeLauncherPackagesCached(now: Long): Set<String> {
        val existing = cachedHomePackages
        if (existing != null && (now - cachedHomePackagesUpdatedMs) < 300_000L) {
            return existing
        }
        val pkgs = mutableSetOf<String>()
        try {
            val pm = context.packageManager
            val homeIntent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME) }
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(homeIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(homeIntent, 0)
            }
            resolved.mapNotNullTo(pkgs) { it.activityInfo?.packageName }
            val def = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(homeIntent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            def?.activityInfo?.packageName?.let { pkgs.add(it) }
        } catch (_: Throwable) {
        }
        pkgs.add("com.android.launcher")
        pkgs.add("com.android.launcher3")
        pkgs.add("com.google.android.apps.nexuslauncher")
        pkgs.add("com.sec.android.app.launcher")
        pkgs.add("com.miui.home")
        pkgs.add("com.oppo.launcher")
        pkgs.add("com.coloros.launcher")
        pkgs.add("com.bbk.launcher2")
        pkgs.add("com.vivo.launcher")
        pkgs.add("com.oneplus.launcher")
        pkgs.add("net.oneplus.launcher")
        pkgs.add("com.realme.launcher")
        val immutable = pkgs.toSet()
        cachedHomePackages = immutable
        cachedHomePackagesUpdatedMs = now
        return immutable
    }

    private fun resolveAppDisplayLabelCached(packageName: String, homePackages: Set<String>): String {
        if (packageName in homePackages) return "Home Screen"
        appLabelCache[packageName]?.let { return it }
        val pm = context.packageManager
        val resolved = try {
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString().ifBlank { packageName.substringAfterLast('.') }
        } catch (_: Exception) {
            packageName.substringAfterLast('.')
        }.take(60)
        if (appLabelCache.size < 400) {
            appLabelCache[packageName] = resolved
        }
        return resolved
    }

    /**
     * Ultra-lightweight incremental UsageEvents scanner:
     * Only reads the tiny delta since the previous tick (~1.5s-3s), using cached launcher
     * packages and cached app labels so partner devices stay completely lag-free while
     * reporting app switches and Home Screen in real time (< 1s).
     */
    fun collectLivePresence(
        previousLastScreenOnMillis: Long = cachedLastScreenOnMillis,
        cachedBatteryPercent: Int? = null,
        cachedBatteryCharging: Boolean? = null
    ): LivePresenceSnapshot {
        val screenOn = isScreenInteractive()
        val now = System.currentTimeMillis()
        if (screenOn) {
            cachedLastScreenOnMillis = now
        } else if (cachedLastScreenOnMillis == 0L) {
            cachedLastScreenOnMillis = if (previousLastScreenOnMillis > 0L) previousLastScreenOnMillis else now
        }

        val battery = cachedBatteryPercent?.coerceIn(0, 100) ?: collectBatteryPercent()
        val charging = cachedBatteryCharging ?: collectBatteryCharging()
        val netAssessment = assessNetwork()
        val network = netAssessment.toNetworkStatusLabel()

        val usageGranted = hasUsageAccessFast(now)

        if (!screenOn) {
            SyncHealthTracker.markForegroundAppCollected("Screen Off", now)
            return LivePresenceSnapshot(
                screenOn = false,
                foregroundAppName = "Screen Off",
                batteryPercent = battery,
                batteryCharging = charging,
                networkStatus = network,
                lastScreenOnMillis = cachedLastScreenOnMillis,
                hasValidatedInternet = netAssessment.hasValidatedInternet,
                usageAccessGranted = usageGranted
            )
        }

        if (AppForegroundTracker.isForeground) {
            cachedForegroundPkg = context.packageName
            lastEventScanTimeMs = now
            SyncHealthTracker.markForegroundAppCollected("CopuleConnect", now)
            return LivePresenceSnapshot(
                screenOn = true,
                foregroundAppName = "CopuleConnect",
                batteryPercent = battery,
                batteryCharging = charging,
                networkStatus = network,
                lastScreenOnMillis = cachedLastScreenOnMillis,
                hasValidatedInternet = netAssessment.hasValidatedInternet,
                usageAccessGranted = usageGranted
            )
        }

        if (!usageGranted) {
            SyncHealthTracker.markForegroundAppCollected("Usage Access Needed", now)
            return LivePresenceSnapshot(
                screenOn = true,
                foregroundAppName = "Usage Access Needed",
                batteryPercent = battery,
                batteryCharging = charging,
                networkStatus = network,
                lastScreenOnMillis = cachedLastScreenOnMillis,
                hasValidatedInternet = netAssessment.hasValidatedInternet,
                usageAccessGranted = false
            )
        }

        val usm = usageStatsManager
        if (usm == null) {
            return LivePresenceSnapshot(
                screenOn = true,
                foregroundAppName = "CopuleConnect",
                batteryPercent = battery,
                batteryCharging = charging,
                networkStatus = network,
                lastScreenOnMillis = cachedLastScreenOnMillis,
                hasValidatedInternet = netAssessment.hasValidatedInternet,
                usageAccessGranted = true
            )
        }

        val homePackages = getHomeLauncherPackagesCached(now)
        val prevScan = lastEventScanTimeMs
        val isInitialOrStale = prevScan == 0L || (now - prevScan) > 120_000L || cachedForegroundPkg == null

        val queryStart = if (isInitialOrStale) {
            now - 3 * 3600_000L
        } else {
            (prevScan - 6_000L).coerceAtLeast(now - 3 * 3600_000L)
        }

        val event = UsageEvents.Event()
        val events = try {
            usm.queryEvents(queryStart, now)
        } catch (_: Exception) {
            null
        }

        var latestPkgInWindow: String? = null
        var latestEventTime = 0L

        if (events != null) {
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val type = event.eventType
                @Suppress("DEPRECATION")
                val isResumed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    type == UsageEvents.Event.ACTIVITY_RESUMED ||
                        type == UsageEvents.Event.MOVE_TO_FOREGROUND
                } else {
                    type == UsageEvents.Event.MOVE_TO_FOREGROUND
                }
                if (isResumed && !event.packageName.isNullOrBlank()) {
                    val pkg = event.packageName
                    if (pkg != "com.android.systemui" && pkg != "android" && event.timeStamp >= latestEventTime) {
                        latestPkgInWindow = pkg
                        latestEventTime = event.timeStamp
                    }
                }
            }
        }

        if (latestPkgInWindow != null) {
            cachedForegroundPkg = latestPkgInWindow
        } else if (isInitialOrStale || cachedForegroundPkg == null) {
            val recentStats = try {
                usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - 6 * 3600_000L, now).orEmpty()
            } catch (_: Exception) {
                emptyList()
            }
            val topRecent = recentStats
                .filter { it.packageName != "com.android.systemui" && it.packageName != "android" }
                .maxByOrNull { it.lastTimeUsed }
                ?.packageName
            if (!topRecent.isNullOrBlank()) {
                cachedForegroundPkg = topRecent
            }
        }

        lastEventScanTimeMs = now

        val activePkg = cachedForegroundPkg
        val fgLabel = if (activePkg != null) {
            resolveAppDisplayLabelCached(activePkg, homePackages)
        } else {
            "CopuleConnect"
        }
        val prevCollected = SyncHealthTracker.getLastForegroundAppLabel()
        SyncHealthTracker.markForegroundAppCollected(fgLabel, now)
        if (fgLabel != prevCollected && prevCollected.isNotBlank()) {
            SyncDiagnosticLog.record(
                component = SyncComponent.FOREGROUND_APP,
                eventType = SyncEventType.FOREGROUND_APP_COLLECTED,
                success = true,
                stage = fgLabel
            )
        }

        return LivePresenceSnapshot(
            screenOn = true,
            foregroundAppName = fgLabel,
            batteryPercent = battery,
            batteryCharging = charging,
            networkStatus = network,
            lastScreenOnMillis = cachedLastScreenOnMillis,
            hasValidatedInternet = netAssessment.hasValidatedInternet,
            usageAccessGranted = true
        )
    }

    private fun encodeAppIconBase64(
        packageName: String,
        size: Int = 36,
        quality: Int = 62,
        maxChars: Int = 3200
    ): String {
        val cacheKey = "${packageName}_$size"
        appIconCache[cacheKey]?.let { return it }
        val encoded = try {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val bitmap = if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
                Bitmap.createScaledBitmap(drawable.bitmap, size, size, true)
            } else {
                Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bmp ->
                    val canvas = Canvas(bmp)
                    drawable.setBounds(0, 0, canvas.width, canvas.height)
                    drawable.draw(canvas)
                }
            }
            val baos = ByteArrayOutputStream()
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            bitmap.compress(format, quality, baos)
            val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            if (b64.length <= maxChars) b64 else ""
        } catch (_: Throwable) {
            ""
        }
        if (appIconCache.size < 400) {
            appIconCache[cacheKey] = encoded
        }
        return encoded
    }

    fun collectAppUsageToday(): Triple<String, List<AppUsageEntry>, String> {
        val dateLabel = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val presence = collectLivePresence()
        if (!hasUsageAccess()) {
            return Triple(dateLabel, emptyList(), presence.foregroundAppName)
        }
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return Triple(dateLabel, emptyList(), presence.foregroundAppName)

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        val end = System.currentTimeMillis()
        val stats = try {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end).orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }
        val pm = context.packageManager

        val eventLastUsed = mutableMapOf<String, Long>()
        try {
            val events = usm.queryEvents(start, end)
            val evt = UsageEvents.Event()
            while (events != null && events.hasNextEvent()) {
                events.getNextEvent(evt)
                @Suppress("DEPRECATION")
                val relevant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    evt.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                        evt.eventType == UsageEvents.Event.ACTIVITY_PAUSED ||
                        evt.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                } else {
                    evt.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                        evt.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND
                }
                val pkg = evt.packageName
                if (relevant && !pkg.isNullOrBlank()) {
                    val prev = eventLastUsed[pkg] ?: 0L
                    if (evt.timeStamp > prev) {
                        eventLastUsed[pkg] = evt.timeStamp
                    }
                }
            }
        } catch (_: Exception) {
        }

        val aggregated = mutableMapOf<String, Pair<Long, Long>>()
        for (stat in stats) {
            val fg = stat.totalTimeInForeground
            val evtTs = eventLastUsed[stat.packageName] ?: 0L
            val lastTs = maxOf(stat.lastTimeUsed, evtTs)
            if (fg <= 0L && evtTs < start) continue
            val prev = aggregated[stat.packageName]
            val totalMs = (prev?.first ?: 0L) + fg
            val lastUsed = maxOf(prev?.second ?: 0L, lastTs)
            aggregated[stat.packageName] = totalMs to lastUsed
        }

        val entries = aggregated.entries.mapNotNull { (pkg, pair) ->
            if (pair.second < start) return@mapNotNull null
            val minutes = (pair.first / 60_000L).toInt()
            if (minutes <= 0 && pkg != context.packageName && (eventLastUsed[pkg] ?: 0L) < start) return@mapNotNull null
            val appName = try {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(appInfo).toString()
            } catch (_: Exception) {
                pkg.substringAfterLast('.')
            }
            AppUsageEntry(
                name = appName.take(60),
                packageName = pkg,
                minutes = minutes.coerceAtLeast(1),
                lastUsedMillis = pair.second,
                iconBase64 = encodeAppIconBase64(pkg)
            )
        }.sortedByDescending { it.lastUsedMillis }.take(35)

        return Triple(dateLabel, entries, presence.foregroundAppName)
    }

    fun collectFastPermissionsHeartbeat(additionalPickedFiles: Int = 0): HeartbeatSnapshot {
        val screenOn = isScreenInteractive()
        val netAssessment = assessNetwork()
        return HeartbeatSnapshot(
            deviceName = collectDeviceName(),
            deviceModel = collectDeviceModel(),
            androidVersion = collectAndroidVersion(),
            batteryPercent = collectBatteryPercent(),
            batteryCharging = collectBatteryCharging(),
            screenOn = screenOn,
            networkStatus = netAssessment.toNetworkStatusLabel(),
            hasValidatedInternet = netAssessment.hasValidatedInternet,
            foregroundAppName = if (screenOn) "CopuleConnect" else "Screen Off",
            totalScreenTimeMinutes = 0,
            usedAppsCount = 0,
            permissionsGrantedMap = collectPermissionsMap(additionalPickedFiles),
            usageDateLabel = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
            usageApps = emptyList(),
            lastScreenOnMillis = cachedLastScreenOnMillis
        )
    }

    fun collectHeartbeat(additionalPickedFiles: Int = 0): HeartbeatSnapshot {
        val presence = collectLivePresence()
        val (dateLabel, usageEntries, _) = collectAppUsageToday()
        val totalMinutes = usageEntries.sumOf { it.minutes }
        return HeartbeatSnapshot(
            deviceName = collectDeviceName(),
            deviceModel = collectDeviceModel(),
            androidVersion = collectAndroidVersion(),
            batteryPercent = presence.batteryPercent,
            batteryCharging = presence.batteryCharging,
            screenOn = presence.screenOn,
            networkStatus = presence.networkStatus,
            hasValidatedInternet = presence.hasValidatedInternet,
            foregroundAppName = presence.foregroundAppName,
            totalScreenTimeMinutes = totalMinutes,
            usedAppsCount = usageEntries.size,
            permissionsGrantedMap = collectPermissionsMap(additionalPickedFiles),
            usageDateLabel = dateLabel,
            usageApps = usageEntries,
            lastScreenOnMillis = presence.lastScreenOnMillis
        )
    }

    fun collectInstalledApps(): List<InstalledAppEntry> {
        return try {
            val pm = context.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(mainIntent, 0)
            }
            resolveInfos
                .mapNotNull { info ->
                    val activityInfo = info.activityInfo ?: return@mapNotNull null
                    val pkg = activityInfo.packageName?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    pkg to Pair(info, activityInfo)
                }
                .distinctBy { it.first }
                .map { (pkg, pair) ->
                    val (info, activityInfo) = pair
                    val appName = try {
                        info.loadLabel(pm).toString().ifBlank { pkg }
                    } catch (_: Throwable) {
                        pkg
                    }
                    val pkgInfo = try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
                        } else {
                            @Suppress("DEPRECATION")
                            pm.getPackageInfo(pkg, 0)
                        }
                    } catch (_: Throwable) {
                        null
                    }
                    val flags = activityInfo.applicationInfo?.flags ?: 0
                    val isSys = (flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    val verName = pkgInfo?.versionName?.trim()?.takeIf { it.isNotBlank() } ?: "1.0"
                    InstalledAppEntry(
                        name = appName.take(60),
                        packageName = pkg,
                        versionName = verName,
                        systemApp = isSys,
                        iconBase64 = encodeAppIconBase64(pkg, size = 32, quality = 58, maxChars = 2400)
                    )
                }
                .sortedBy { it.name.lowercase(Locale.US) }
                .take(150)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * When All Files Access is granted, traverses user internal storage (/storage/emulated/0)
     * skipping Android/data, Android/obb, and hidden dot-directories, collecting up to 850 user files with folders.
     */
    fun collectInternalStorageFiles(maxFiles: Int = 850): List<SharedFileEntry> {
        if (!hasAllFilesAccess()) return emptyList()
        val root = try {
            @Suppress("DEPRECATION")
            Environment.getExternalStorageDirectory()
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        if (!root.exists() || !root.canRead()) return emptyList()

        val rootPath = root.absolutePath.trimEnd('/')
        val collected = ArrayList<File>(1000)
        val queue = ArrayDeque<Pair<File, Int>>()
        queue.add(root to 0)

        while (queue.isNotEmpty() && collected.size < 4500) {
            val (dir, depth) = queue.removeFirst()
            if (depth > 7) continue
            val children = dir.listFiles() ?: continue
            for (child in children) {
                val name = child.name
                if (name.startsWith(".")) continue
                if (child.isDirectory) {
                    val lower = name.lowercase(Locale.US)
                    if (depth == 0 && lower == "android") continue
                    if (lower == "thumbnails" || lower == ".thumbnails" || lower == "cache") continue
                    queue.add(child to (depth + 1))
                } else if (child.isFile && child.length() > 0L) {
                    collected.add(child)
                }
            }
        }

        val mimeMap = MimeTypeMap.getSingleton()
        return collected
            .sortedByDescending { it.lastModified() }
            .take(maxFiles)
            .map { file ->
                val abs = file.absolutePath
                val relParent = file.parentFile?.absolutePath
                    ?.removePrefix(rootPath)
                    ?.trimStart('/')
                    .orEmpty()
                    .ifBlank { "Internal Storage" }
                val ext = file.extension.lowercase(Locale.US)
                val mime = mimeMap.getMimeTypeFromExtension(ext) ?: "application/octet-stream"
                SharedFileEntry(
                    id = abs.hashCode().toUInt().toString(16),
                    name = file.name.take(120),
                    pathOrUri = abs.take(780),
                    relativeFolder = relParent.take(120),
                    mimeType = mime.take(110),
                    sizeBytes = file.length(),
                    modifiedMillis = file.lastModified()
                )
            }
    }

    /**
     * Reads a file (by absolute path via All Files Access OR by content:// URI via SAF)
     * and encodes it into Firestore-safe Base64 chunks (max ~5.2 MB total).
     */
    fun readFileChunksBase64(pathOrUri: String, maxBytes: Long = 5_200_000L): Result<List<String>> {
        return try {
            val bytes: ByteArray = if (pathOrUri.startsWith("content://")) {
                val uri = Uri.parse(pathOrUri)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val baos = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > maxBytes) {
                            return Result.failure(IllegalArgumentException("File exceeds 5.2 MB remote preview limit."))
                        }
                        baos.write(buffer, 0, read)
                    }
                    baos.toByteArray()
                } ?: return Result.failure(IllegalStateException("Unable to open shared content URI."))
            } else {
                val file = File(pathOrUri)
                if (!file.exists() || !file.canRead()) {
                    return Result.failure(IllegalStateException("File is missing or storage permission revoked on partner device."))
                }
                if (file.length() > maxBytes) {
                    return Result.failure(IllegalArgumentException("File size (${file.length() / (1024 * 1024)} MB) exceeds 5.2 MB remote viewer limit."))
                }
                file.readBytes()
            }

            if (bytes.isEmpty()) {
                return Result.failure(IllegalStateException("Selected file is empty."))
            }

            // Raw chunk of 550 KB -> ~733 KB Base64 (< 900 KB Firestore field rule & 1 MiB doc cap)
            val rawChunkSize = 550_000
            val chunks = ArrayList<String>()
            var offset = 0
            while (offset < bytes.size) {
                val end = minOf(offset + rawChunkSize, bytes.size)
                val slice = bytes.copyOfRange(offset, end)
                chunks.add(Base64.encodeToString(slice, Base64.NO_WRAP))
                offset = end
            }
            Result.success(chunks)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    fun writePartnerCacheFile(fileId: String, fileName: String, chunksBase64: List<String>): File {
        val dir = File(context.cacheDir, "partner_files").apply { mkdirs() }
        val safeId = fileId.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "id" }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "file" }
        val target = File(dir, "${safeId}_$safeName")
        target.outputStream().use { out ->
            for (b64 in chunksBase64) {
                val decoded = Base64.decode(b64, Base64.DEFAULT)
                out.write(decoded)
            }
        }
        return target
    }

    fun findCachedPartnerFile(fileId: String, fileName: String): File? {
        val dir = File(context.cacheDir, "partner_files")
        if (!dir.exists()) return null
        val safeId = fileId.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "id" }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "file" }
        val f = File(dir, "${safeId}_$safeName")
        return f.takeIf { it.exists() && it.length() > 0L }
    }

    private fun resolveContactStorage(accountType: String?, accountName: String?): Pair<String, String> {
        val rawType = accountType?.trim().orEmpty()
        val rawName = accountName?.trim().orEmpty()
        val tl = rawType.lowercase(Locale.US)
        val nl = rawName.lowercase(Locale.US)

        return when {
            tl.contains("sim") || tl.contains("usim") || tl.contains("icc") ||
                nl == "sim" || nl.startsWith("sim ") || nl.startsWith("sim1") || nl.startsWith("sim2") || nl.startsWith("usim") -> {
                val simLabel = when {
                    rawName.isNotBlank() && (nl.contains("sim") || nl.contains("icc")) -> rawName
                    tl.contains("sim2") || nl.contains("2") -> "SIM 2"
                    tl.contains("sim1") || nl.contains("1") -> "SIM 1"
                    else -> "SIM Card"
                }
                simLabel.take(48) to "SIM"
            }
            tl == "com.google" -> {
                val gLabel = if (rawName.isNotBlank()) "Google ($rawName)" else "Google Account"
                gLabel.take(56) to "Google"
            }
            tl.startsWith("com.whatsapp") -> {
                val waLabel = if (tl == "com.whatsapp.w4b") "WhatsApp Business" else "WhatsApp"
                waLabel to "WhatsApp"
            }
            tl.contains("telegram") -> "Telegram" to "Other"
            tl.contains("viber") -> "Viber" to "Other"
            tl.contains("messenger") || tl.contains("facebook") -> "Messenger" to "Other"
            (tl.contains("samsung") || tl.contains("osp.app.signin")) && !tl.contains("phone") -> {
                val sLabel = if (rawName.isNotBlank()) "Samsung ($rawName)" else "Samsung Account"
                sLabel.take(56) to "Other"
            }
            tl.contains("xiaomi") || tl.contains("miui") -> {
                val xLabel = if (rawName.isNotBlank()) "Xiaomi ($rawName)" else "Xiaomi / Mi Cloud"
                xLabel.take(56) to "Other"
            }
            tl.contains("exchange") || tl.contains("microsoft") || tl.contains("office") -> {
                val mLabel = if (rawName.isNotBlank()) "Microsoft ($rawName)" else "Exchange / Outlook"
                mLabel.take(56) to "Other"
            }
            rawType.isBlank() || tl.contains("phone") || tl.contains("local") || tl.contains("device") ||
                tl == "com.google.android.contacts" || nl == "phone" || nl == "device" || nl == "local" -> {
                "Device / Phone" to "Device"
            }
            else -> {
                val fallback = rawName.ifBlank { rawType }.ifBlank { "Device / Phone" }
                fallback.take(56) to "Other"
            }
        }
    }

    private fun buildRawContactAccountMap(): Map<Long, Pair<String, String>> {
        val map = HashMap<Long, Pair<String, String>>()
        val cursor = try {
            context.contentResolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.RawContacts.CONTACT_ID,
                    ContactsContract.RawContacts.ACCOUNT_TYPE,
                    ContactsContract.RawContacts.ACCOUNT_NAME,
                    ContactsContract.RawContacts.DELETED
                ),
                null,
                null,
                null
            )
        } catch (_: Exception) {
            null
        }
        cursor?.use { c ->
            val idIdx = c.getColumnIndex(ContactsContract.RawContacts.CONTACT_ID)
            val typeIdx = c.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_TYPE)
            val nameIdx = c.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_NAME)
            val delIdx = c.getColumnIndex(ContactsContract.RawContacts.DELETED)
            while (c.moveToNext()) {
                val deleted = if (delIdx >= 0 && !c.isNull(delIdx)) c.getInt(delIdx) == 1 else false
                if (deleted || idIdx < 0 || c.isNull(idIdx)) continue
                val contactId = c.getLong(idIdx)
                val accType = if (typeIdx >= 0 && !c.isNull(typeIdx)) c.getString(typeIdx) else null
                val accName = if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else null
                val resolved = resolveContactStorage(accType, accName)
                val existing = map[contactId]
                if (existing == null || categoryPriority(resolved.second) < categoryPriority(existing.second)) {
                    map[contactId] = resolved
                }
            }
        }
        return map
    }

    private fun categoryPriority(category: String): Int = when (category) {
        "SIM" -> 0
        "Google" -> 1
        "Device" -> 2
        "Other" -> 3
        "WhatsApp" -> 4
        else -> 5
    }

    private data class MutableContactAccumulator(
        val name: String,
        val phone: String,
        val source: String,
        val locations: LinkedHashSet<String>,
        var primaryCategory: String
    )

    @SuppressLint("Range")
    fun collectContacts(): List<ContactEntry> {
        if (!hasContactsPermission()) return emptyList()
        val accMap = LinkedHashMap<String, MutableContactAccumulator>()
        val seenContactIds = HashSet<Long>()
        var rawAccountLookup: Map<Long, Pair<String, String>>? = null

        val withAccountProjection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL,
            ContactsContract.RawContacts.ACCOUNT_TYPE,
            ContactsContract.RawContacts.ACCOUNT_NAME
        )

        val cursor = try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                withAccountProjection,
                null,
                null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
            )
        } catch (_: Exception) {
            rawAccountLookup = buildRawContactAccountMap()
            try {
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.TYPE,
                        ContactsContract.CommonDataKinds.Phone.LABEL
                    ),
                    null,
                    null,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
                )
            } catch (_: Exception) {
                null
            }
        }

        cursor?.use { c ->
            val contactIdIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
            val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val typeIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
            val labelIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL)
            val accTypeIdx = c.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_TYPE)
            val accNameIdx = c.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_NAME)

            while (c.moveToNext()) {
                val contactId = if (contactIdIdx >= 0 && !c.isNull(contactIdIdx)) c.getLong(contactIdIdx) else -1L
                if (contactId >= 0L) seenContactIds.add(contactId)

                val name = (if (nameIdx >= 0) c.getString(nameIdx) else null)?.trim().orEmpty()
                val phone = (if (numIdx >= 0) c.getString(numIdx) else null)?.trim().orEmpty()
                if (phone.isBlank()) continue

                val typeCode = if (typeIdx >= 0 && !c.isNull(typeIdx)) {
                    c.getInt(typeIdx)
                } else {
                    ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                }
                val customLabel = if (labelIdx >= 0 && !c.isNull(labelIdx)) c.getString(labelIdx)?.trim().orEmpty() else ""
                val sourceLabel = when (typeCode) {
                    ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE -> "Mobile"
                    ContactsContract.CommonDataKinds.Phone.TYPE_HOME -> "Home"
                    ContactsContract.CommonDataKinds.Phone.TYPE_WORK -> "Work"
                    ContactsContract.CommonDataKinds.Phone.TYPE_MAIN -> "Main"
                    ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM -> customLabel.ifBlank { "Custom" }.take(20)
                    else -> "Other"
                }

                val (savedInLabel, category) = if (accTypeIdx >= 0 || accNameIdx >= 0) {
                    val accType = if (accTypeIdx >= 0 && !c.isNull(accTypeIdx)) c.getString(accTypeIdx) else null
                    val accName = if (accNameIdx >= 0 && !c.isNull(accNameIdx)) c.getString(accNameIdx) else null
                    resolveContactStorage(accType, accName)
                } else {
                    rawAccountLookup?.get(contactId) ?: ("Device / Phone" to "Device")
                }

                val cleanName = name.ifBlank { "Unnamed Contact" }.take(60)
                val normalizedNum = phone.filter { it.isDigit() || it == '+' }.ifBlank { phone }
                val dedupKey = "${cleanName.lowercase(Locale.US)}|$normalizedNum"

                val existing = accMap[dedupKey]
                if (existing == null) {
                    accMap[dedupKey] = MutableContactAccumulator(
                        name = cleanName,
                        phone = phone.take(32),
                        source = sourceLabel,
                        locations = linkedSetOf(savedInLabel),
                        primaryCategory = category
                    )
                } else {
                    existing.locations.add(savedInLabel)
                    if (categoryPriority(category) < categoryPriority(existing.primaryCategory)) {
                        existing.primaryCategory = category
                    }
                }
            }
        }

        // Also include contacts saved on the phone that do NOT have a phone number (email-only / name-only)
        val extraCursor = try {
            context.contentResolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.RawContacts.CONTACT_ID,
                    ContactsContract.RawContacts.DISPLAY_NAME_PRIMARY,
                    ContactsContract.RawContacts.ACCOUNT_TYPE,
                    ContactsContract.RawContacts.ACCOUNT_NAME,
                    ContactsContract.RawContacts.DELETED
                ),
                null,
                null,
                null
            )
        } catch (_: Exception) {
            null
        }
        extraCursor?.use { c ->
            val idIdx = c.getColumnIndex(ContactsContract.RawContacts.CONTACT_ID)
            val nameIdx = c.getColumnIndex(ContactsContract.RawContacts.DISPLAY_NAME_PRIMARY)
            val accTypeIdx = c.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_TYPE)
            val accNameIdx = c.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_NAME)
            val delIdx = c.getColumnIndex(ContactsContract.RawContacts.DELETED)
            while (c.moveToNext()) {
                val deleted = if (delIdx >= 0 && !c.isNull(delIdx)) c.getInt(delIdx) == 1 else false
                if (deleted || idIdx < 0 || c.isNull(idIdx)) continue
                val contactId = c.getLong(idIdx)
                if (seenContactIds.contains(contactId)) continue

                val rawDisp = (if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else null)?.trim().orEmpty()
                if (rawDisp.isBlank()) continue
                val accType = if (accTypeIdx >= 0 && !c.isNull(accTypeIdx)) c.getString(accTypeIdx) else null
                val accName = if (accNameIdx >= 0 && !c.isNull(accNameIdx)) c.getString(accNameIdx) else null
                val (savedInLabel, category) = resolveContactStorage(accType, accName)
                val cleanName = rawDisp.take(60)
                val dedupKey = "${cleanName.lowercase(Locale.US)}|no_phone_$contactId"
                val existing = accMap[dedupKey]
                if (existing == null) {
                    accMap[dedupKey] = MutableContactAccumulator(
                        name = cleanName,
                        phone = "No Phone Number",
                        source = "Contact",
                        locations = linkedSetOf(savedInLabel),
                        primaryCategory = category
                    )
                } else {
                    existing.locations.add(savedInLabel)
                    if (categoryPriority(category) < categoryPriority(existing.primaryCategory)) {
                        existing.primaryCategory = category
                    }
                }
            }
        }

        val sortedEntries = accMap.values
            .sortedBy { it.name.lowercase(Locale.US) }
            .map { item ->
                val sortedLocs = item.locations.sortedBy { loc ->
                    val cat = when {
                        loc.contains("SIM", ignoreCase = true) -> "SIM"
                        loc.startsWith("Google", ignoreCase = true) -> "Google"
                        loc.startsWith("Device", ignoreCase = true) -> "Device"
                        loc.contains("WhatsApp", ignoreCase = true) -> "WhatsApp"
                        else -> "Other"
                    }
                    categoryPriority(cat)
                }
                ContactEntry(
                    name = item.name,
                    phone = item.phone,
                    source = item.source,
                    savedIn = sortedLocs.joinToString(" • ").take(90),
                    accountCategory = item.primaryCategory
                )
            }

        // Enforce safe Firestore 1 MiB document size budget (~800 KB payload max) and <= 4500 rule limit
        val finalResults = ArrayList<ContactEntry>(minOf(sortedEntries.size, 4500))
        var approxBytes = 256
        for (entry in sortedEntries) {
            if (finalResults.size >= 4500) break
            val itemBytes = 72 + entry.name.length + entry.phone.length + entry.source.length + entry.savedIn.length + entry.accountCategory.length
            if (approxBytes + itemBytes > 800_000) break
            approxBytes += itemBytes
            finalResults.add(entry)
        }
        return finalResults
    }

    private fun buildNumberToNameLookup(): Map<String, String> {
        if (!hasContactsPermission()) return emptyMap()
        val map = HashMap<String, String>()
        val cursor = try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                null
            )
        } catch (_: Exception) {
            null
        }
        cursor?.use { c ->
            while (c.moveToNext() && map.size < 5000) {
                val name = c.getString(0)?.trim().orEmpty()
                val phone = c.getString(1)?.trim().orEmpty()
                if (name.isNotBlank() && phone.isNotBlank()) {
                    val digits = phone.filter { it.isDigit() }
                    if (digits.length >= 7) {
                        map[digits.takeLast(10)] = name.take(60)
                        map[digits.takeLast(7)] = name.take(60)
                    }
                    map[phone] = name.take(60)
                }
            }
        }
        return map
    }

    private data class RawCallRow(
        val cachedName: String,
        val number: String,
        val typeCode: Int,
        val dateMs: Long,
        val durationSec: Int,
        val blockReasonCode: Int
    )

    private fun resolveBlockReasonLabel(blockReasonCode: Int): String = when (blockReasonCode) {
        1 -> "Call Screening"
        2 -> "Sent to Voicemail"
        3 -> "Blocked Number"
        4 -> "Unknown Caller Blocked"
        5 -> "Restricted Number Blocked"
        6 -> "Pay Phone Blocked"
        7 -> "Not in Contacts Blocked"
        else -> ""
    }

    private fun normalizePhoneMatchKey(number: String): String {
        val digits = number.filter { it.isDigit() }
        return if (digits.length >= 7) digits.takeLast(10) else number.trim()
    }

    @SuppressLint("MissingPermission")
    fun collectCallLogs(): List<CallLogEntry> {
        if (!hasCallLogPermission()) return emptyList()
        val rawRows = ArrayList<RawCallRow>(256)
        val historicalBlockedKeys = HashSet<String>()

        val baseProjection = mutableListOf(
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            baseProjection.add(CallLog.Calls.BLOCK_REASON)
        }

        val cursor = try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                baseProjection.toTypedArray(),
                null,
                null,
                "${CallLog.Calls.DATE} DESC, ${CallLog.Calls._ID} DESC"
            )
        } catch (_: Exception) {
            try {
                context.contentResolver.query(
                    CallLog.Calls.CONTENT_URI,
                    arrayOf(
                        CallLog.Calls.CACHED_NAME,
                        CallLog.Calls.NUMBER,
                        CallLog.Calls.TYPE,
                        CallLog.Calls.DATE,
                        CallLog.Calls.DURATION
                    ),
                    null,
                    null,
                    "${CallLog.Calls.DATE} DESC"
                )
            } catch (_: Exception) {
                null
            }
        }

        cursor?.use { c ->
            val nameIdx = c.getColumnIndex(CallLog.Calls.CACHED_NAME)
            val numIdx = c.getColumnIndex(CallLog.Calls.NUMBER)
            val typeIdx = c.getColumnIndex(CallLog.Calls.TYPE)
            val dateIdx = c.getColumnIndex(CallLog.Calls.DATE)
            val durIdx = c.getColumnIndex(CallLog.Calls.DURATION)
            val blockReasonIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                c.getColumnIndex(CallLog.Calls.BLOCK_REASON)
            } else {
                -1
            }

            // Scan all rows up to 10,000 so sorting by timestampMillis DESC strictly yields
            // the true newest 200 calls even on OEM dialers that ignore SQL sortOrder,
            // while also indexing any number previously logged as blocked.
            while (c.moveToNext() && rawRows.size < 10_000) {
                val cachedName = (if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else null)?.trim().orEmpty()
                val number = (if (numIdx >= 0 && !c.isNull(numIdx)) c.getString(numIdx) else null)?.trim().orEmpty()
                val typeCode = if (typeIdx >= 0 && !c.isNull(typeIdx)) c.getInt(typeIdx) else CallLog.Calls.INCOMING_TYPE
                val dateMs = if (dateIdx >= 0 && !c.isNull(dateIdx)) c.getLong(dateIdx) else 0L
                val durationSec = if (durIdx >= 0 && !c.isNull(durIdx)) c.getInt(durIdx) else 0
                val blockReasonCode = if (blockReasonIdx >= 0 && !c.isNull(blockReasonIdx)) c.getInt(blockReasonIdx) else 0

                if (typeCode == 6 || blockReasonCode > 0) {
                    val key = normalizePhoneMatchKey(number)
                    if (key.isNotBlank()) historicalBlockedKeys.add(key)
                }

                rawRows.add(
                    RawCallRow(
                        cachedName = cachedName,
                        number = number,
                        typeCode = typeCode,
                        dateMs = dateMs,
                        durationSec = durationSec,
                        blockReasonCode = blockReasonCode
                    )
                )
            }
        }

        if (rawRows.isEmpty()) return emptyList()

        val latest200 = rawRows
            .sortedByDescending { it.dateMs }
            .take(200)

        val contactLookup = buildNumberToNameLookup()
        val contractBlockedCache = HashMap<String, Boolean>()

        return latest200.map { row ->
            val number = row.number
            val matchKey = normalizePhoneMatchKey(number)

            val contractBlocked = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && number.isNotBlank()) {
                contractBlockedCache.getOrPut(matchKey.ifBlank { number }) {
                    try {
                        BlockedNumberContract.isBlocked(context, number)
                    } catch (_: SecurityException) {
                        false
                    } catch (_: Exception) {
                        false
                    }
                }
            } else {
                false
            }

            val blockedByLogType = row.typeCode == 6 || row.blockReasonCode > 0
            val blockedByHistory = matchKey.isNotBlank() && historicalBlockedKeys.contains(matchKey)
            val isBlocked = blockedByLogType || contractBlocked || blockedByHistory

            val typeLabel = when (row.typeCode) {
                CallLog.Calls.INCOMING_TYPE -> "Incoming"
                CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
                CallLog.Calls.MISSED_TYPE -> "Missed"
                CallLog.Calls.VOICEMAIL_TYPE -> "Voicemail"
                CallLog.Calls.REJECTED_TYPE -> "Rejected"
                6 -> "Blocked" // CallLog.Calls.BLOCKED_TYPE (API 24+)
                7 -> "Incoming" // CallLog.Calls.ANSWERED_EXTERNALLY_TYPE
                else -> if (isBlocked) "Blocked" else "Other"
            }

            val resolvedName = if (row.cachedName.isNotBlank()) {
                row.cachedName
            } else {
                val digits = number.filter { it.isDigit() }
                contactLookup[number]
                    ?: contactLookup[digits.takeLast(10)]
                    ?: contactLookup[digits.takeLast(7)]
                    ?: ""
            }

            val reasonLabel = resolveBlockReasonLabel(row.blockReasonCode).ifBlank {
                if (isBlocked) "Blocked on Device" else ""
            }

            CallLogEntry(
                name = resolvedName.ifBlank { "Unsaved Number" }.take(60),
                number = number.ifBlank { "Private Number" }.take(32),
                type = typeLabel,
                timestampMillis = row.dateMs,
                durationSeconds = row.durationSec.coerceAtLeast(0),
                isBlocked = isBlocked,
                blockReason = reasonLabel
            )
        }
    }

    fun inspectPickedUri(uri: Uri): SharedFileEntry? {
        return try {
            var name = uri.lastPathSegment?.substringAfterLast('/') ?: "Shared File"
            var size = 0L
            val mime = try {
                context.contentResolver.getType(uri)
            } catch (_: Throwable) {
                null
            } ?: "application/octet-stream"
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { c ->
                    if (c.moveToFirst()) {
                        val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) name = c.getString(nameIdx) ?: name
                        if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
                    }
                }
            } catch (_: Throwable) {
            }
            SharedFileEntry(
                id = uri.toString().hashCode().toUInt().toString(16),
                name = name.take(100),
                pathOrUri = uri.toString(),
                relativeFolder = "Shared Media",
                mimeType = mime,
                sizeBytes = size,
                modifiedMillis = System.currentTimeMillis()
            )
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        fun isIgnoringBatteryOptimizations(context: Context): Boolean = try {
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        } catch (_: Throwable) {
            false
        }

        fun openBatteryOptimizationSettings(context: Context): Boolean {
            val needsNewTask = context !is android.app.Activity
            fun prepare(intent: Intent): Intent = intent.apply {
                if (needsNewTask) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return try {
                context.startActivity(
                    prepare(
                        Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${context.packageName}")
                        )
                    )
                )
                true
            } catch (_: Exception) {
                try {
                    context.startActivity(prepare(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)))
                    true
                } catch (_: Exception) {
                    try {
                        context.startActivity(
                            prepare(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null)
                                )
                            )
                        )
                        true
                    } catch (_: Exception) {
                        false
                    }
                }
            }
        }
    }
}
