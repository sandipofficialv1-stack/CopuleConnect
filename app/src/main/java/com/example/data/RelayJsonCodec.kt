package com.example.data

import com.example.device.LivePresenceSnapshot
import com.google.firebase.Timestamp
import org.json.JSONArray
import org.json.JSONObject

object RelayJsonCodec {

    fun encodePresence(
        presence: LivePresenceSnapshot,
        deviceName: String,
        deviceModel: String,
        androidVersion: String,
        totalScreenTimeMinutes: Int,
        usedAppsCount: Int,
        permissionsMap: Map<String, Boolean>,
        rewards: LocalRewardsState,
        displayName: String = "",
        nowMs: Long = System.currentTimeMillis(),
        onlineStatus: String? = null,
        serviceHealthy: Boolean = true,
        heartbeatSeq: Long = 0L,
        sessionId: String = "",
        deviceId: String = "",
        lastServerSyncMs: Long = nowMs,
        networkReachability: String = "",
        lastForegroundAppSyncMillis: Long = nowMs,
        lastDeviceTelemetrySyncMillis: Long = 0L
    ): String {
        val netLabel = presence.networkStatus.ifBlank { "Connected" }.take(40)
        val hasNetwork = netLabel.equals("Connected", ignoreCase = true)
        val resolvedReachability = networkReachability.ifBlank {
            when {
                !hasNetwork -> "NO_NETWORK"
                !presence.hasValidatedInternet -> "SYNC_DEGRADED"
                else -> "BACKEND_CONNECTED"
            }
        }
        val resolvedOnlineStatus = onlineStatus?.takeIf { it.isNotBlank() } ?: when {
            !hasNetwork -> "OFFLINE"
            resolvedReachability == "BACKEND_UNREACHABLE" || resolvedReachability == "SYNC_DEGRADED" -> "DEGRADED"
            !presence.hasValidatedInternet -> "DEGRADED"
            else -> "ONLINE"
        }
        val obj = JSONObject()
        if (displayName.isNotBlank()) {
            obj.put("displayName", displayName.trim().take(80))
        }
        if (rewards.avatarBase64.isNotBlank()) {
            obj.put("avatarBase64", rewards.avatarBase64)
        }
        obj.put("deviceName", deviceName.take(100))
        obj.put("deviceModel", deviceModel.take(120))
        obj.put("androidVersion", androidVersion.take(60))
        obj.put("batteryPercent", presence.batteryPercent.coerceIn(0, 100))
        obj.put("batteryCharging", presence.batteryCharging)
        obj.put("screenOn", presence.screenOn)
        obj.put("lastScreenOnMillis", presence.lastScreenOnMillis.coerceAtLeast(0L))
        obj.put("networkStatus", netLabel)
        obj.put("onlineStatus", resolvedOnlineStatus)
        obj.put("hasNetwork", hasNetwork)
        obj.put("hasValidatedInternet", presence.hasValidatedInternet)
        obj.put("serviceHealthy", serviceHealthy)
        obj.put("usageAccessGranted", presence.usageAccessGranted)
        obj.put("networkReachability", resolvedReachability.take(32))
        if (heartbeatSeq > 0L) obj.put("heartbeatSeq", heartbeatSeq)
        if (sessionId.isNotBlank()) obj.put("sessionId", sessionId.take(48))
        if (deviceId.isNotBlank()) obj.put("deviceId", deviceId.take(48))
        if (lastServerSyncMs > 0L) obj.put("lastServerSyncMs", lastServerSyncMs)
        obj.put("foregroundAppName", presence.foregroundAppName.ifBlank { "CopuleConnect" }.take(100))
        obj.put("totalScreenTimeMinutes", totalScreenTimeMinutes.coerceAtLeast(0))
        obj.put("usedAppsCount", usedAppsCount.coerceAtLeast(0))
        obj.put("lovePoints", rewards.lovePoints.coerceIn(0, 100_000))
        obj.put("lovePointsExpiresAtMillis", rewards.lovePointsExpiresAtMillis.coerceAtLeast(0L))
        obj.put("lastActiveMillis", nowMs)
        obj.put("lastSyncMillis", nowMs)
        if (lastForegroundAppSyncMillis > 0L) obj.put("lastForegroundAppSyncMillis", lastForegroundAppSyncMillis)
        if (lastDeviceTelemetrySyncMillis > 0L) obj.put("lastDeviceTelemetrySyncMillis", lastDeviceTelemetrySyncMillis)

        val permObj = JSONObject()
        permissionsMap.forEach { (k, v) -> permObj.put(k, v) }
        obj.put("permissionsGrantedMap", permObj)
        return obj.toString()
    }

    fun decodePresence(
        partnerUid: String,
        displayName: String,
        json: String,
        serverUpdatedAt: Timestamp?,
        hasCustomNickname: Boolean = false
    ): UserProfile? {
        return try {
            val obj = JSONObject(json)
            val permsMap = HashMap<String, Boolean>()
            val permObj = obj.optJSONObject("permissionsGrantedMap")
            if (permObj != null) {
                val keys = permObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    permsMap[key] = permObj.optBoolean(key, false)
                }
            }
            val jsonDisplayName = obj.optString("displayName", "").trim()
            val resolvedName = if (hasCustomNickname) {
                displayName
            } else {
                jsonDisplayName.ifBlank { displayName }
            }
            val nowMs = System.currentTimeMillis()
            val rawNetwork = obj.optString("networkStatus", "Connected")
            val hasNetwork = obj.optBoolean("hasNetwork", rawNetwork.equals("Connected", ignoreCase = true))
            val hasValidated = obj.optBoolean("hasValidatedInternet", hasNetwork)
            val reachability = obj.optString(
                "networkReachability",
                if (hasNetwork) "INTERNET_VALIDATED" else "NO_NETWORK"
            ).ifBlank { if (hasNetwork) "INTERNET_VALIDATED" else "NO_NETWORK" }
            val effectiveNetwork = if (hasNetwork && rawNetwork.equals("Connected", ignoreCase = true)) {
                "Connected"
            } else {
                "Disconnected"
            }
            val rawOnline = obj.optString("onlineStatus", if (hasNetwork) "ONLINE" else "OFFLINE")
            val effectiveOnline = when {
                !hasNetwork || !effectiveNetwork.equals("Connected", ignoreCase = true) -> "OFFLINE"
                rawOnline.equals("ONLINE", ignoreCase = true) && !hasValidated -> "DEGRADED"
                else -> rawOnline
            }
            val usageGranted = obj.optBoolean(
                "usageAccessGranted",
                permsMap["usage_access"] ?: true
            )
            val serverMs = serverUpdatedAt?.toDate()?.time ?: nowMs
            val lastActive = obj.optLong("lastActiveMillis", serverMs).coerceAtLeast(0L)
            UserProfile(
                id = partnerUid,
                userId = partnerUid,
                displayName = resolvedName,
                avatarBase64 = obj.optString("avatarBase64", ""),
                deviceName = obj.optString("deviceName", ""),
                deviceModel = obj.optString("deviceModel", ""),
                androidVersion = obj.optString("androidVersion", ""),
                batteryPercent = obj.optInt("batteryPercent", 100).coerceIn(0, 100),
                batteryCharging = obj.optBoolean("batteryCharging", false),
                screenOn = obj.optBoolean("screenOn", true),
                lastScreenOnMillis = obj.optLong("lastScreenOnMillis", 0L).coerceAtLeast(0L),
                networkStatus = effectiveNetwork,
                onlineStatus = effectiveOnline,
                hasValidatedInternet = hasValidated,
                serviceHealthy = obj.optBoolean("serviceHealthy", true),
                heartbeatSeq = obj.optLong("heartbeatSeq", 0L).coerceAtLeast(0L),
                sessionId = obj.optString("sessionId", ""),
                lastServerSyncMs = obj.optLong("lastServerSyncMs", 0L).coerceAtLeast(0L),
                deviceId = obj.optString("deviceId", ""),
                usageAccessGranted = usageGranted,
                networkReachability = reachability,
                foregroundAppName = obj.optString("foregroundAppName", "CopuleConnect"),
                totalScreenTimeMinutes = obj.optInt("totalScreenTimeMinutes", 0).coerceAtLeast(0),
                usedAppsCount = obj.optInt("usedAppsCount", 0).coerceAtLeast(0),
                permissionsGrantedMap = permsMap,
                lovePoints = obj.optInt("lovePoints", 0).coerceIn(0, 100_000),
                lovePointsExpiresAtMillis = obj.optLong("lovePointsExpiresAtMillis", 0L).coerceAtLeast(0L),
                lastActiveMillis = lastActive,
                lastSyncMillis = obj.optLong("lastSyncMillis", serverMs).coerceAtLeast(0L),
                lastForegroundAppSyncMillis = obj.optLong("lastForegroundAppSyncMillis", lastActive).coerceAtLeast(0L),
                lastDeviceTelemetrySyncMillis = obj.optLong("lastDeviceTelemetrySyncMillis", 0L).coerceAtLeast(0L),
                lastRelaySyncMillis = nowMs,
                updatedAt = serverUpdatedAt
            )
        } catch (_: Exception) {
            null
        }
    }

    fun encodeTelemetry(category: String, bundle: TelemetryBundle): String {
        val obj = JSONObject()
        if (category == "usage" || category == "all") {
            obj.put("usageDateLabel", bundle.usageDateLabel)
            obj.put("totalScreenTimeMinutes", bundle.totalScreenTimeMinutes)
            obj.put("foregroundAppName", bundle.foregroundAppName)
            val arr = JSONArray()
            bundle.usageApps.forEach { app ->
                arr.put(
                    JSONObject().apply {
                        put("name", app.name)
                        put("packageName", app.packageName)
                        put("minutes", app.minutes)
                        put("lastUsedMillis", app.lastUsedMillis)
                        if (app.iconBase64.isNotBlank()) put("iconBase64", app.iconBase64)
                    }
                )
            }
            obj.put("usageApps", arr)
        }
        if (category == "appList" || category == "all") {
            val arr = JSONArray()
            bundle.installedApps.forEach { app ->
                arr.put(
                    JSONObject().apply {
                        put("name", app.name)
                        put("packageName", app.packageName)
                        put("versionName", app.versionName)
                        put("systemApp", app.systemApp)
                        if (app.iconBase64.isNotBlank()) put("iconBase64", app.iconBase64)
                    }
                )
            }
            obj.put("installedApps", arr)
        }
        if (category == "contacts" || category == "all") {
            val arr = JSONArray()
            bundle.contacts.forEach { c ->
                arr.put(
                    JSONObject().apply {
                        put("name", c.name)
                        put("phone", c.phone)
                        put("source", c.source)
                        put("savedIn", c.savedIn)
                        put("accountCategory", c.accountCategory)
                    }
                )
            }
            obj.put("contacts", arr)
        }
        if (category == "callLog" || category == "all") {
            val arr = JSONArray()
            bundle.callLog.forEach { c ->
                arr.put(
                    JSONObject().apply {
                        put("name", c.name)
                        put("number", c.number)
                        put("type", c.type)
                        put("timestampMillis", c.timestampMillis)
                        put("durationSeconds", c.durationSeconds)
                        put("isBlocked", c.isBlocked)
                        if (c.blockReason.isNotBlank()) put("blockReason", c.blockReason)
                    }
                )
            }
            obj.put("callLog", arr)
        }
        if (category == "files" || category == "all") {
            val arr = JSONArray()
            bundle.files.forEach { f ->
                arr.put(
                    JSONObject().apply {
                        put("id", f.id)
                        put("name", f.name)
                        put("pathOrUri", f.pathOrUri)
                        put("relativeFolder", f.relativeFolder)
                        put("mimeType", f.mimeType)
                        put("sizeBytes", f.sizeBytes)
                        put("modifiedMillis", f.modifiedMillis)
                    }
                )
            }
            obj.put("files", arr)
        }
        return obj.toString()
    }

    fun decodeTelemetry(category: String, json: String): TelemetryBundle {
        return try {
            val obj = JSONObject(json)
            val usageList = ArrayList<AppUsageEntry>()
            val usageArr = obj.optJSONArray("usageApps")
            if (usageArr != null) {
                for (i in 0 until usageArr.length()) {
                    val item = usageArr.optJSONObject(i) ?: continue
                    usageList.add(
                        AppUsageEntry(
                            name = item.optString("name"),
                            packageName = item.optString("packageName"),
                            minutes = item.optInt("minutes", 0),
                            lastUsedMillis = item.optLong("lastUsedMillis", 0L),
                            iconBase64 = item.optString("iconBase64", "")
                        )
                    )
                }
            }

            val appList = ArrayList<InstalledAppEntry>()
            val appArr = obj.optJSONArray("installedApps")
            if (appArr != null) {
                for (i in 0 until appArr.length()) {
                    val item = appArr.optJSONObject(i) ?: continue
                    appList.add(
                        InstalledAppEntry(
                            name = item.optString("name"),
                            packageName = item.optString("packageName"),
                            versionName = item.optString("versionName", "1.0").ifBlank { "1.0" },
                            systemApp = item.optBoolean("systemApp", false),
                            iconBase64 = item.optString("iconBase64", "")
                        )
                    )
                }
            }

            val contacts = ArrayList<ContactEntry>()
            val contactsArr = obj.optJSONArray("contacts")
            if (contactsArr != null) {
                for (i in 0 until contactsArr.length()) {
                    val item = contactsArr.optJSONObject(i) ?: continue
                    contacts.add(
                        ContactEntry(
                            name = item.optString("name"),
                            phone = item.optString("phone"),
                            source = item.optString("source", "Device"),
                            savedIn = item.optString("savedIn", "Device / Phone").ifBlank { "Device / Phone" },
                            accountCategory = item.optString("accountCategory", "Device").ifBlank { "Device" }
                        )
                    )
                }
            }

            val callLogs = ArrayList<CallLogEntry>()
            val callsArr = obj.optJSONArray("callLog")
            if (callsArr != null) {
                for (i in 0 until callsArr.length()) {
                    val item = callsArr.optJSONObject(i) ?: continue
                    val typeStr = item.optString("type", "Incoming")
                    callLogs.add(
                        CallLogEntry(
                            name = item.optString("name"),
                            number = item.optString("number"),
                            type = typeStr,
                            timestampMillis = item.optLong("timestampMillis", 0L),
                            durationSeconds = item.optInt("durationSeconds", 0),
                            isBlocked = item.optBoolean("isBlocked", typeStr.equals("Blocked", ignoreCase = true)),
                            blockReason = item.optString("blockReason", "")
                        )
                    )
                }
            }

            val files = ArrayList<SharedFileEntry>()
            val filesArr = obj.optJSONArray("files")
            if (filesArr != null) {
                for (i in 0 until filesArr.length()) {
                    val item = filesArr.optJSONObject(i) ?: continue
                    files.add(
                        SharedFileEntry(
                            id = item.optString("id"),
                            name = item.optString("name"),
                            pathOrUri = item.optString("pathOrUri"),
                            relativeFolder = item.optString("relativeFolder"),
                            mimeType = item.optString("mimeType", "application/octet-stream"),
                            sizeBytes = item.optLong("sizeBytes", 0L),
                            modifiedMillis = item.optLong("modifiedMillis", 0L)
                        )
                    )
                }
            }

            TelemetryBundle(
                usageDateLabel = obj.optString("usageDateLabel", ""),
                totalScreenTimeMinutes = obj.optInt("totalScreenTimeMinutes", 0),
                foregroundAppName = obj.optString("foregroundAppName", "CopuleConnect"),
                usageApps = usageList,
                installedApps = appList,
                contacts = contacts,
                callLog = callLogs,
                files = files
            )
        } catch (_: Exception) {
            TelemetryBundle()
        }
    }

    fun chunkPayload(payload: String, maxChunkChars: Int = 220_000): List<String> {
        if (payload.isEmpty()) return listOf("")
        if (payload.length <= maxChunkChars) return listOf(payload)
        val result = ArrayList<String>((payload.length / maxChunkChars) + 1)
        var offset = 0
        while (offset < payload.length && result.size < 30) {
            val end = minOf(offset + maxChunkChars, payload.length)
            result.add(payload.substring(offset, end))
            offset = end
        }
        return result
    }
}
