package com.example.device

import android.app.Notification
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.os.UserManagerCompat
import com.example.data.CallDetectionEntry
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class CallDetectionNotificationListenerService : NotificationListenerService() {

    private val activeNotifCalls = ConcurrentHashMap<String, CallDetectionEntry>()
    private val answeredIncomingKeys = ConcurrentHashMap.newKeySet<String>()
    private val lastRecoveryCheckMs = AtomicLong(0L)
    private lateinit var collector: DeviceTelemetryCollector

    companion object {
        private val KNOWN_CALL_PACKAGES = mapOf(
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WhatsApp Business",
            "com.facebook.orca" to "Messenger",
            "com.facebook.mlite" to "Messenger Lite",
            "org.telegram.messenger" to "Telegram",
            "org.telegram.plus" to "Telegram Plus",
            "org.thunderdog.challegram" to "Telegram X",
            "com.instagram.android" to "Instagram",
            "com.viber.voip" to "Viber",
            "com.imo.android.imoim" to "IMO",
            "com.discord" to "Discord",
            "com.google.android.apps.tachyon" to "Google Meet",
            "com.google.android.apps.meetings" to "Google Meet",
            "com.skype.raider" to "Skype",
            "com.snapchat.android" to "Snapchat",
            "us.zoom.videomeetings" to "Zoom",
            "com.microsoft.teams" to "Microsoft Teams",
            "jp.naver.line.android" to "LINE",
            "com.tencent.mm" to "WeChat",
            "com.kakao.talk" to "KakaoTalk",
            "com.google.android.dialer" to "Phone Call",
            "com.android.dialer" to "Phone Call",
            "com.samsung.android.dialer" to "Phone Call",
            "com.android.incallui" to "Phone Call",
            "com.samsung.android.incallui" to "Phone Call",
            "com.android.server.telecom" to "Phone Call"
        )

        private val PHONE_REGEX = Regex("""(\+?[0-9][0-9\-\s\(\)]{5,18}[0-9])""")
    }

    override fun onCreate() {
        super.onCreate()
        collector = DeviceTelemetryCollector(applicationContext)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        ensureSyncServiceRecovered("nls_connected", forceCheck = true)
    }

    private fun ensureSyncServiceRecovered(reason: String, forceCheck: Boolean = false) {
        val now = System.currentTimeMillis()
        val prev = lastRecoveryCheckMs.get()
        if (!forceCheck && (now - prev) < 60_000L) return
        if (!lastRecoveryCheckMs.compareAndSet(prev, now)) return
        try {
            if (!UserManagerCompat.isUserUnlocked(applicationContext)) return
            val signedIn = try {
                Firebase.auth.currentUser != null
            } catch (_: Throwable) {
                false
            }
            if (!signedIn || PartnerSyncService.isExplicitlyStopped(applicationContext)) return
            if (!PartnerSyncService.isRunning() || !SyncHealthTracker.isListenersHealthy()) {
                SyncWatchdogJobService.schedule(applicationContext)
                SyncWatchdogJobService.scheduleNetworkRecovery(applicationContext)
                SyncWatchdogJobService.scheduleImmediateRecovery(applicationContext)
                PartnerSyncService.recoverOrStart(applicationContext, reason)
            }
        } catch (_: Throwable) {
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        ensureSyncServiceRecovered("nls_notification_wakeup")
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return

        val notif = sbn.notification ?: return
        val extras = notif.extras ?: Bundle.EMPTY

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigTitle = extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val convTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()

        val combinedText = listOf(title, bigTitle, text, bigText, subText, convTitle)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val lower = combinedText.lowercase(Locale.US)

        val actionTitles = notif.actions?.mapNotNull { it.title?.toString()?.lowercase(Locale.US)?.trim() }.orEmpty()
        val hasAnswerAction = actionTitles.any {
            it.contains("answer") || it.contains("accept") || it.contains("pick up") || it.contains("join")
        }
        val hasDeclineAction = actionTitles.any {
            it.contains("decline") || it.contains("reject") || it.contains("dismiss") || it.contains("ignore")
        }
        val isCategoryCall = notif.category == Notification.CATEGORY_CALL
        val hasHangupAction = actionTitles.any {
            it.contains("hang up") ||
                it.contains("hangup") ||
                it.contains("end call") ||
                it == "end" ||
                it.contains("cancel call") ||
                it.contains("disconnect") ||
                (isCategoryCall && it.contains("cancel"))
        }
        val hasIncomingActions = hasAnswerAction || (hasAnswerAction && hasDeclineAction)

        val isMissedOrEnded = lower.contains("missed") ||
            lower.contains("call ended") ||
            lower.contains("declined") ||
            lower.contains("cancelled") ||
            lower.contains("canceled") ||
            lower.contains("voicemail") ||
            lower.contains("no answer") ||
            lower.contains("did not answer") ||
            lower.contains("didn't answer") ||
            lower.contains("busy")

        val isOngoingCall = lower.contains("ongoing call") ||
            lower.contains("in call") ||
            lower.contains("call in progress") ||
            lower.contains("tap to return") ||
            lower.contains("return to call") ||
            lower.contains("ongoing voice call") ||
            lower.contains("ongoing video call")

        if (isMissedOrEnded && !hasAnswerAction) {
            answeredIncomingKeys.remove(sbn.key)
            val prev = activeNotifCalls.remove(sbn.key)
            if (prev != null) {
                CallDetectionEventBus.emit(
                    prev.copy(status = "ENDED", timestampMillis = System.currentTimeMillis())
                )
            }
            return
        }

        // If an active INCOMING call notification drops its Answer action (user answered it), end ringing vibration without triggering Outgoing
        val existingForKey = activeNotifCalls[sbn.key]
        if (existingForKey != null && existingForKey.direction == "INCOMING" && !hasAnswerAction && (hasHangupAction || isOngoingCall)) {
            answeredIncomingKeys.add(sbn.key)
            activeNotifCalls.remove(sbn.key)
            CallDetectionEventBus.emit(
                existingForKey.copy(status = "ENDED", timestampMillis = System.currentTimeMillis())
            )
            return
        }

        if (answeredIncomingKeys.contains(sbn.key)) {
            return
        }

        if (isOngoingCall && !hasAnswerAction) {
            // Keep existing active outgoing call alive until call ends; ignore 1-second timer updates
            return
        }

        val isKnownPkg = KNOWN_CALL_PACKAGES.containsKey(pkg) ||
            pkg.contains("dialer", ignoreCase = true) ||
            pkg.contains("incallui", ignoreCase = true) ||
            pkg.contains("telecom", ignoreCase = true) ||
            pkg.contains("whatsapp", ignoreCase = true) ||
            pkg.contains("telegram", ignoreCase = true) ||
            pkg.contains("messenger", ignoreCase = true)

        val isCallStyleIncoming = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            extras.getInt("android.callType", 0) == Notification.CallStyle.CALL_TYPE_INCOMING
        } else {
            false
        }
        val isCallStyleOngoing = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            extras.getInt("android.callType", 0) == Notification.CallStyle.CALL_TYPE_ONGOING
        } else {
            false
        }

        val hasIncomingKeywords = lower.contains("incoming") ||
            lower.contains("is calling")

        val hasGenericCallKeywords = lower.contains("calling...") ||
            lower.contains("ringing") ||
            lower.contains("voice call") ||
            lower.contains("video call") ||
            lower.contains("audio call")

        val hasOutgoingKeywords = lower.contains("outgoing") ||
            lower.contains("dialing") ||
            lower.contains("dialling") ||
            lower.contains("calling...") ||
            lower.contains("calling ") ||
            lower.startsWith("calling") ||
            lower.contains("ringing") ||
            lower.contains("waiting for")

        val isOngoingFlag = (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0

        val isIncomingCall = when {
            isCallStyleIncoming -> true
            isCategoryCall && (hasIncomingActions || (!hasHangupAction && notif.fullScreenIntent != null) || hasIncomingKeywords) -> true
            isKnownPkg && (hasIncomingActions || (!hasHangupAction && (hasIncomingKeywords || (hasGenericCallKeywords && notif.fullScreenIntent != null)))) -> true
            isKnownPkg && (lower.contains("incoming call") ||
                lower.contains("incoming voice") ||
                lower.contains("incoming video") ||
                lower.contains("is calling")) -> true
            hasAnswerAction && hasDeclineAction -> true
            else -> false
        }

        val isOutgoingCall = !isIncomingCall &&
            !hasAnswerAction &&
            !isOngoingCall &&
            (isCategoryCall || isCallStyleOngoing || (isKnownPkg && (isOngoingFlag || hasHangupAction))) &&
            (hasHangupAction || hasOutgoingKeywords || isCallStyleOngoing)

        if (!isIncomingCall && !isOutgoingCall) return

        val direction = if (isOutgoingCall) "OUTGOING" else "INCOMING"
        val platform = resolvePlatformName(pkg)
        val rawCandidate = extractCallerName(
            title = title.ifBlank { bigTitle },
            convTitle = convTitle,
            text = text.ifBlank { bigText },
            extras = extras,
            platform = platform
        )

        val extractedNumber = PHONE_REGEX.find(combinedText)?.value?.trim().orEmpty()
        val resolvedNameFromContacts = if (extractedNumber.isNotBlank()) {
            collector.resolveContactNameForNumber(extractedNumber)
        } else ""

        val defaultCallerLabel = if (direction == "OUTGOING") "Outgoing Call" else "Unknown Caller"
        val finalCallerName = when {
            resolvedNameFromContacts.isNotBlank() -> resolvedNameFromContacts
            rawCandidate.isNotBlank() -> rawCandidate
            extractedNumber.isNotBlank() -> extractedNumber
            else -> defaultCallerLabel
        }

        val finalNumber = when {
            extractedNumber.isNotBlank() -> extractedNumber
            finalCallerName != defaultCallerLabel -> {
                collector.resolvePhoneNumberForContactName(finalCallerName).ifBlank { "App Call ($platform)" }
            }
            else -> "App Call ($platform)"
        }

        // Ignore duration timer updates on an already-tracked call unless name/number meaningfully improved
        if (existingForKey != null &&
            existingForKey.direction == direction &&
            existingForKey.callerName == finalCallerName.take(80) &&
            existingForKey.phoneNumber == finalNumber.take(40)
        ) {
            return
        }

        val callId = existingForKey?.callId
            ?: "notif_${pkg.hashCode().toUInt().toString(16)}_${System.currentTimeMillis()}"

        val entry = CallDetectionEntry(
            callId = callId,
            callerName = finalCallerName.take(80),
            phoneNumber = finalNumber.take(40),
            platform = platform.take(40),
            status = "RINGING",
            timestampMillis = System.currentTimeMillis(),
            direction = direction
        )
        activeNotifCalls[sbn.key] = entry
        CallDetectionEventBus.emit(entry)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        answeredIncomingKeys.remove(sbn.key)
        val prev = activeNotifCalls.remove(sbn.key) ?: return
        CallDetectionEventBus.emit(
            prev.copy(status = "ENDED", timestampMillis = System.currentTimeMillis())
        )
    }

    private fun resolvePlatformName(pkg: String): String {
        KNOWN_CALL_PACKAGES[pkg]?.let { return it }
        if (pkg.contains("dialer", ignoreCase = true) ||
            pkg.contains("incallui", ignoreCase = true) ||
            pkg.contains("telecom", ignoreCase = true)
        ) {
            return "Phone Call"
        }
        return try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString().ifBlank { pkg.substringAfterLast('.') }
        } catch (_: Exception) {
            pkg.substringAfterLast('.')
        }.take(40)
    }

    private fun extractCallerName(
        title: String,
        convTitle: String,
        text: String,
        extras: Bundle,
        platform: String
    ): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                @Suppress("DEPRECATION")
                val person = extras.getParcelable<android.app.Person>("android.callPerson")
                val personName = person?.name?.toString()?.trim().orEmpty()
                if (personName.isNotBlank() && !personName.equals(platform, ignoreCase = true)) {
                    return cleanCallerString(personName, platform)
                }
            } catch (_: Throwable) {
            }
        }
        val candidates = listOf(convTitle, title, text)
        for (raw in candidates) {
            if (raw.isBlank()) continue
            val cleaned = cleanCallerString(raw, platform)
            if (cleaned.isNotBlank() &&
                !cleaned.equals(platform, ignoreCase = true) &&
                !cleaned.equals("incoming call", ignoreCase = true) &&
                !cleaned.equals("outgoing call", ignoreCase = true) &&
                !cleaned.equals("incoming voice call", ignoreCase = true) &&
                !cleaned.equals("outgoing voice call", ignoreCase = true) &&
                !cleaned.equals("incoming video call", ignoreCase = true) &&
                !cleaned.equals("outgoing video call", ignoreCase = true) &&
                !cleaned.equals("voice call", ignoreCase = true) &&
                !cleaned.equals("video call", ignoreCase = true) &&
                !cleaned.equals("calling", ignoreCase = true) &&
                !cleaned.equals("dialing", ignoreCase = true) &&
                !cleaned.equals("dialling", ignoreCase = true) &&
                !cleaned.equals("ringing", ignoreCase = true)
            ) {
                return cleaned
            }
        }
        return ""
    }

    private fun cleanCallerString(raw: String, platform: String): String {
        return raw
            .replace(Regex("""(?i)\s+is\s+(calling|video calling|voice calling).*"""), "")
            .replace(Regex("""(?i)^((incoming|outgoing)\s+(voice|video|audio)?\s*call\s*(from|to|:|-)?\s*)"""), "")
            .replace(Regex("""(?i)^(calling|dialing|dialling)\s+(to\s+)?"""), "")
            .replace(Regex("""(?i)\s*((incoming|outgoing)\s+)?(voice|video|audio)\s+call$"""), "")
            .replace(platform, "", ignoreCase = true)
            .trim(' ', '-', ':', '•', '|', '.')
    }
}
