package com.example.update

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Base64
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.R
import com.example.data.ApplicationSettingsConfig
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.isActive

data class UpdatePackageInfo(
    val remoteVersion: String,
    val sourcePageUrl: String,
    val directDownloadUrl: String,
    val fileName: String,
    val totalBytes: Long,
    val fileSizeFormatted: String,
    val releaseNotes: String = "",
    val isMandatory: Boolean = true
)

sealed interface UpdateDecision {
    data object UpToDate : UpdateDecision
    data class UpdateReady(
        val info: UpdatePackageInfo,
        val isMandatory: Boolean,
        val releaseNotes: String
    ) : UpdateDecision
}

data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val progress: Float,
    val percent: Int,
    val speedFormatted: String,
    val downloadedFormatted: String,
    val totalFormatted: String
)

sealed interface UpdateGateState {
    data object CheckingInitial : UpdateGateState
    data object NoNetwork : UpdateGateState
    data class OutOfDate(val remoteVersion: String, val installedVersion: String) : UpdateGateState
    data class CheckingForUpdate(val remoteVersion: String) : UpdateGateState
    data class UpdateAvailable(
        val info: UpdatePackageInfo,
        val isMandatory: Boolean = info.isMandatory,
        val releaseNotes: String = info.releaseNotes
    ) : UpdateGateState
    data class Downloading(val info: UpdatePackageInfo, val progress: DownloadProgress) : UpdateGateState
    data class NeedsInstallPermission(val info: UpdatePackageInfo, val apkFile: File) : UpdateGateState
    data class Installing(val info: UpdatePackageInfo, val apkFile: File) : UpdateGateState
    data class Error(val title: String, val message: String, val retryDownloadsStep: Boolean = false) : UpdateGateState
    data object Passed : UpdateGateState
}

object AppUpdateManager {

    const val VERSION_CHECK_BLOB_URL =
        "https://github.com/sandipofficialv1-stack/Copule-Connect-version-Chake---/blob/main/version.txt"
    const val DOWNLOAD_LINK_BLOB_URL =
        "https://github.com/sandipofficialv1-stack/Copule-Connect-version-Chake---/blob/main/download.txt"

    private const val PREFS_UPDATE = "copule_auto_update_prefs"
    private const val KEY_PENDING_REOPEN = "pending_update_reopen"
    private const val KEY_PENDING_REOPEN_TS = "pending_update_reopen_ts"

    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    @Suppress("DEPRECATION")
    fun isNetworkConnected(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        fun hasWorkingTransport(caps: NetworkCapabilities?): Boolean {
            if (caps == null) return false
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 &&
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_LOWPAN))
        }
        val activeConnected = try {
            val activeCaps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            hasWorkingTransport(activeCaps)
        } catch (_: Throwable) {
            false
        }
        if (activeConnected) return true
        return try {
            cm.allNetworks.any { net -> hasWorkingTransport(cm.getNetworkCapabilities(net)) }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Converts GitHub blob/raw web URLs into raw.githubusercontent.com direct URLs.
     * Leaves GitHub Releases download URLs (`.../releases/download/...`) untouched.
     */
    fun toRawGithubUrl(url: String): String {
        val trimmed = url.trim().removePrefix("\uFEFF")
        val blobMatch = Regex("^https?://github\\.com/([^/]+)/([^/]+)/blob/([^/]+)/(.+)$").find(trimmed)
        if (blobMatch != null) {
            val (owner, repo, branch, path) = blobMatch.destructured
            return "https://raw.githubusercontent.com/$owner/$repo/$branch/$path"
        }
        val rawPathMatch = Regex("^https?://github\\.com/([^/]+)/([^/]+)/raw/(?:refs/heads/)?([^/]+)/(.+)$").find(trimmed)
        if (rawPathMatch != null) {
            val (owner, repo, branch, path) = rawPathMatch.destructured
            return "https://raw.githubusercontent.com/$owner/$repo/$branch/$path"
        }
        return trimmed
    }

    fun markPendingReopenOnPackageReplaced(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_UPDATE, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PENDING_REOPEN, true)
            .putLong(KEY_PENDING_REOPEN_TS, System.currentTimeMillis())
            .apply()
    }

    fun consumePendingUpdateReopen(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_UPDATE, Context.MODE_PRIVATE)
        val pending = prefs.getBoolean(KEY_PENDING_REOPEN, false)
        val ts = prefs.getLong(KEY_PENDING_REOPEN_TS, 0L)
        if (pending) {
            prefs.edit()
                .remove(KEY_PENDING_REOPEN)
                .remove(KEY_PENDING_REOPEN_TS)
                .apply()
        }
        val ageOk = ts > 0L && (System.currentTimeMillis() - ts) <= 20 * 60_000L
        return pending && ageOk
    }

    fun canInstallUnknownApps(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                context.packageManager.canRequestPackageInstalls()
            } catch (_: Throwable) {
                false
            }
        } else {
            true
        }
    }

    fun openUnknownAppSourcesSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
                try {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                            .apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                    )
                } catch (_: Exception) {
                }
            }
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        return try {
            markPendingReopenOnPackageReplaced(context)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Always compares remote version text against BuildConfig.VERSION_NAME (e.g. "1.2.0").
     * Examples: "1.2.0" == "1.2.0" -> 0; "1.1.0" < "1.2.0" -> <0; "1.3.0" > "1.2.0" -> >0.
     */
    fun compareRemoteVersion(rawRemoteText: String): Pair<Int, String> {
        val cleaned = rawRemoteText.removePrefix("\uFEFF").trim()
        val tokenMatch = Regex("v?(\\d+(?:\\.\\d+)*)", RegexOption.IGNORE_CASE).find(cleaned)
        val token = tokenMatch?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() } ?: cleaned
        val remoteParts = token.split('.').map { it.toIntOrNull() ?: 0 }
        val localParts = BuildConfig.VERSION_NAME.trim()
            .removePrefix("v")
            .removePrefix("V")
            .trimStart('.')
            .split('.')
            .map { it.toIntOrNull() ?: 0 }

        val maxLen = maxOf(remoteParts.size, localParts.size)
        var cmp = 0
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r != l) {
                cmp = r.compareTo(l)
                break
            }
        }
        return cmp to "v$token"
    }

    suspend fun fetchFirestoreUpdateConfig(context: Context): ApplicationSettingsConfig? =
        withContext(Dispatchers.IO) {
            runCatching {
                withTimeoutOrNull(4_500L) {
                    val dbId = context.applicationContext.getString(R.string.firestore_database_id)
                    if (dbId.isBlank()) return@withTimeoutOrNull null
                    val snap = FirebaseFirestore.getInstance(dbId)
                        .collection("applicationSettings")
                        .document("global")
                        .get()
                        .await()
                    if (!snap.exists()) null else snap.toObject(ApplicationSettingsConfig::class.java)
                }
            }.getOrNull()
        }

    fun evaluateVersionPolicy(
        settings: ApplicationSettingsConfig?,
        githubVersionLabel: String? = null
    ): Triple<Boolean, Boolean, String>? {
        val minVer = settings?.minSupportedVersion?.trim().orEmpty()
        val latestVer = settings?.latestVersion?.trim().orEmpty()
        val recVer = settings?.recommendedVersion?.trim().orEmpty()

        val belowMin = minVer.isNotBlank() && compareRemoteVersion(minVer).first > 0
        val belowLatest = latestVer.isNotBlank() && compareRemoteVersion(latestVer).first > 0
        val belowRec = recVer.isNotBlank() && compareRemoteVersion(recVer).first > 0
        val belowGithub = !githubVersionLabel.isNullOrBlank() && compareRemoteVersion(githubVersionLabel).first > 0

        if (!belowMin && !belowLatest && !belowRec && !belowGithub) {
            return null // Up-to-date
        }

        val targetVersionLabel = when {
            belowLatest -> compareRemoteVersion(latestVer).second
            belowRec -> compareRemoteVersion(recVer).second
            belowGithub -> compareRemoteVersion(githubVersionLabel.orEmpty()).second
            else -> compareRemoteVersion(minVer).second
        }
        val isMandatory = (settings?.mandatoryUpdate == true && (belowMin || belowLatest)) ||
            (settings == null && belowGithub)
        val notes = settings?.releaseNotes?.trim().orEmpty()
        return Triple(true, isMandatory, "$targetVersionLabel|$notes")
    }

    suspend fun fetchUpdateDecision(
        context: Context,
        onCheckingPackage: (String) -> Unit = {}
    ): Result<UpdateDecision> = withContext(Dispatchers.IO) {
        try {
            val remoteSettings = fetchFirestoreUpdateConfig(context)
            val githubCheckEnabled = remoteSettings?.githubVersionSyncEnabled ?: true
            val githubRes = if (githubCheckEnabled) fetchRemoteVersionComparison() else Result.failure(IllegalStateException("GitHub sync disabled"))
            val githubLabel = githubRes.getOrNull()?.second

            if (remoteSettings == null && githubRes.isFailure) {
                return@withContext Result.failure(
                    githubRes.exceptionOrNull() ?: IllegalStateException("Unable to verify app version right now.")
                )
            }

            val policy = evaluateVersionPolicy(remoteSettings, githubLabel)
                ?: return@withContext Result.success(UpdateDecision.UpToDate)

            val (_, isMandatory, payload) = policy
            val splitIdx = payload.indexOf('|')
            val targetLabel = if (splitIdx >= 0) payload.substring(0, splitIdx) else payload
            val notes = if (splitIdx >= 0) payload.substring(splitIdx + 1) else ""

            withContext(Dispatchers.Main.immediate) {
                onCheckingPackage(targetLabel)
            }

            val directSettingsUrl = remoteSettings?.latestApkUrl?.trim().orEmpty()
            val pkgInfo = if (directSettingsUrl.startsWith("http", ignoreCase = true)) {
                resolveDownloadUrl(directSettingsUrl, targetLabel).copy(
                    releaseNotes = notes,
                    isMandatory = isMandatory
                )
            } else {
                fetchUpdatePackageInfo(targetLabel).getOrThrow().copy(
                    releaseNotes = notes,
                    isMandatory = isMandatory
                )
            }

            Result.success(
                UpdateDecision.UpdateReady(
                    info = pkgInfo,
                    isMandatory = isMandatory,
                    releaseNotes = notes
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchRemoteVersionComparison(): Result<Pair<Int, String>> = withContext(Dispatchers.IO) {
        try {
            val rawUrl = toRawGithubUrl(VERSION_CHECK_BLOB_URL)
            val text = fetchPlainTextWithBranchFallback(rawUrl)
            if (text.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Version file returned empty content."))
            }
            Result.success(compareRemoteVersion(text))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchUpdatePackageInfo(remoteVersionLabel: String): Result<UpdatePackageInfo> =
        withContext(Dispatchers.IO) {
            try {
                val rawDownloadTxtUrl = toRawGithubUrl(DOWNLOAD_LINK_BLOB_URL)
                val downloadTxt = fetchPlainTextWithBranchFallback(rawDownloadTxtUrl)
                val linkMatch = Regex("https?://[^\\s\"'<>]+").find(downloadTxt)
                    ?: return@withContext Result.failure(
                        IllegalStateException("No download URL found inside download.txt.")
                    )
                val sourceUrl = linkMatch.value.trim()
                val resolved = resolveDownloadUrl(sourceUrl, remoteVersionLabel)
                Result.success(resolved)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun downloadApkWithProgress(
        context: Context,
        info: UpdatePackageInfo,
        onProgress: (DownloadProgress) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { old ->
                if (old.isFile) runCatching { old.delete() }
            }
            val safeName = info.fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
                .ifBlank { "CopuleConnect-update.apk" }
            val targetFile = File(updatesDir, safeName)

            val finalConn = openDownloadStreamConnection(info.directDownloadUrl)
            try {
                val responseCode = finalConn.responseCode
                if (responseCode !in 200..299) {
                    throw IllegalStateException("Server returned HTTP $responseCode while downloading update.")
                }
                val headerTotal = finalConn.getHeaderFieldLong("Content-Length", -1L)
                val totalBytes = if (headerTotal > 0L) headerTotal else info.totalBytes.coerceAtLeast(0L)
                val totalStr = if (totalBytes > 0L) formatBytes(totalBytes) else info.fileSizeFormatted

                val buffer = ByteArray(16 * 1024)
                var downloaded = 0L
                var lastSampleTime = System.currentTimeMillis()
                var lastSampleBytes = 0L
                var lastSpeedText = "0 KB/s"

                finalConn.inputStream.use { input ->
                    FileOutputStream(targetFile).use { output ->
                        while (coroutineContext.isActive) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            val elapsedMs = now - lastSampleTime
                            if (elapsedMs >= 200L) {
                                val deltaBytes = downloaded - lastSampleBytes
                                val bytesPerSec = ((deltaBytes * 1000.0) / elapsedMs).toLong().coerceAtLeast(0L)
                                lastSpeedText = formatSpeed(bytesPerSec)
                                lastSampleTime = now
                                lastSampleBytes = downloaded

                                val frac = if (totalBytes > 0L) {
                                    (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    0.5f
                                }
                                val pct = if (totalBytes > 0L) {
                                    ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                } else {
                                    0
                                }
                                val prog = DownloadProgress(
                                    downloadedBytes = downloaded,
                                    totalBytes = totalBytes,
                                    progress = frac,
                                    percent = pct,
                                    speedFormatted = lastSpeedText,
                                    downloadedFormatted = formatBytes(downloaded),
                                    totalFormatted = totalStr
                                )
                                withContext(Dispatchers.Main.immediate) {
                                    onProgress(prog)
                                }
                            }
                        }
                        output.flush()
                    }
                }

                val finalProg = DownloadProgress(
                    downloadedBytes = downloaded,
                    totalBytes = if (totalBytes > 0L) totalBytes else downloaded,
                    progress = 1f,
                    percent = 100,
                    speedFormatted = lastSpeedText,
                    downloadedFormatted = formatBytes(downloaded),
                    totalFormatted = if (totalBytes > 0L) totalStr else formatBytes(downloaded)
                )
                withContext(Dispatchers.Main.immediate) {
                    onProgress(finalProg)
                }

                if (!targetFile.exists() || targetFile.length() < 50_000L || !isValidApkZipHeader(targetFile)) {
                    throw IllegalStateException("Downloaded file is not a valid Android APK package.")
                }
                Result.success(targetFile)
            } finally {
                finalConn.disconnect()
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun isValidApkZipHeader(file: File): Boolean {
        return try {
            val magic = ByteArray(2)
            FileInputStream(file).use { fis ->
                if (fis.read(magic) < 2) return false
            }
            magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte()
        } catch (_: Exception) {
            false
        }
    }

    private fun openDownloadStreamConnection(initialUrl: String): HttpURLConnection {
        var currentUrl = toRawGithubUrl(initialUrl)
        repeat(8) {
            val conn = openHttpConnection(currentUrl, method = "GET", acceptHtml = false)
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) {
                    throw IllegalStateException("Redirect location missing while downloading update.")
                }
                currentUrl = URL(URL(currentUrl), loc).toString()
            } else {
                val contentType = conn.contentType?.lowercase(Locale.US).orEmpty()
                if (contentType.contains("text/html") && currentUrl.contains("mediafire", ignoreCase = true)) {
                    val html = conn.inputStream.bufferedReader().use { it.readText() }
                    conn.disconnect()
                    val extracted = extractMediaFireDirectUrl(html)
                        ?: throw IllegalStateException("Could not resolve direct APK link from MediaFire.")
                    currentUrl = extracted
                } else {
                    return conn
                }
            }
        }
        throw IllegalStateException("Too many redirects while downloading APK.")
    }

    private fun fetchPlainTextWithBranchFallback(rawUrl: String): String {
        return try {
            fetchPlainText(rawUrl)
        } catch (primaryErr: Exception) {
            if (rawUrl.contains("raw.githubusercontent.com") && rawUrl.contains("/main/")) {
                val masterUrl = rawUrl.replaceFirst("/main/", "/master/")
                fetchPlainText(masterUrl)
            } else {
                throw primaryErr
            }
        }
    }

    private fun fetchPlainText(rawUrl: String): String {
        val separator = if (rawUrl.contains('?')) '&' else '?'
        val bustUrl = "$rawUrl${separator}t=${System.currentTimeMillis()}"
        val conn = openHttpConnection(bustUrl, method = "GET", acceptHtml = false)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Failed to fetch $rawUrl (HTTP $code)")
            }
            return conn.inputStream.bufferedReader().use { it.readText() }.removePrefix("\uFEFF")
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Resolves any GitHub URL written in download.txt:
     * - github.com/owner/repo/releases/tag/<tag> or /releases/latest -> queries GitHub Releases API for .apk asset
     * - github.com/owner/repo/releases/download/<tag>/file.apk -> direct release download URL
     * - github.com/owner/repo/blob/<branch>/path/file.apk -> converts to raw.githubusercontent.com
     * - github.com/owner/repo/raw/<branch>/path/file.apk -> converts to raw.githubusercontent.com
     * - raw.githubusercontent.com/... or MediaFire or other direct HTTPS APK links
     */
    private fun resolveDownloadUrl(sourceUrl: String, remoteVersionLabel: String): UpdatePackageInfo {
        val releasePageResolved = tryResolveGithubReleasePage(sourceUrl)
        if (releasePageResolved != null) {
            return releasePageResolved.copy(remoteVersion = remoteVersionLabel)
        }

        val normalizedUrl = toRawGithubUrl(sourceUrl)
        val isMediaFirePage = normalizedUrl.contains("mediafire.com", ignoreCase = true) &&
            !Regex("^https?://download[0-9]*\\.mediafire\\.com/", RegexOption.IGNORE_CASE).containsMatchIn(normalizedUrl)

        var directUrl = normalizedUrl
        var htmlName: String? = null
        var htmlSizeText: String? = null

        if (isMediaFirePage) {
            val html = fetchHtmlFollowingRedirects(normalizedUrl)
            directUrl = extractMediaFireDirectUrl(html)
                ?: throw IllegalStateException("Unable to extract direct APK download link from MediaFire page.")
            htmlName = extractMediaFireFileName(html)
            htmlSizeText = extractMediaFireFileSize(html)
        }

        val (headerName, headerSizeBytes) = probeDownloadMetadata(directUrl)
        val rawName = headerName
            ?: htmlName
            ?: Uri.parse(directUrl).lastPathSegment?.takeIf { it.isNotBlank() }
            ?: "CopuleConnect-$remoteVersionLabel.apk"
        val cleanName = runCatching { URLDecoder.decode(rawName, "UTF-8") }
            .getOrElse { rawName }
            .trim()
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
        val sizeText = when {
            headerSizeBytes > 0L -> formatBytes(headerSizeBytes)
            !htmlSizeText.isNullOrBlank() -> htmlSizeText
            else -> "Ready to download"
        }

        return UpdatePackageInfo(
            remoteVersion = remoteVersionLabel,
            sourcePageUrl = sourceUrl,
            directDownloadUrl = directUrl,
            fileName = cleanName,
            totalBytes = headerSizeBytes.coerceAtLeast(0L),
            fileSizeFormatted = sizeText
        )
    }

    private fun tryResolveGithubReleasePage(url: String): UpdatePackageInfo? {
        val tagMatch = Regex(
            "^https?://github\\.com/([^/]+)/([^/]+)/releases/(?:tag/([^/?#]+)|latest)(?:[/?#].*)?$",
            RegexOption.IGNORE_CASE
        ).find(url.trim()) ?: return null

        val owner = tagMatch.groupValues[1]
        val repo = tagMatch.groupValues[2]
        val tag = tagMatch.groupValues[3]
        val apiUrl = if (tag.isNotBlank()) {
            "https://api.github.com/repos/$owner/$repo/releases/tags/$tag"
        } else {
            "https://api.github.com/repos/$owner/$repo/releases/latest"
        }

        val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "CopuleConnect-Updater")
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            val jsonText = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(jsonText)
            val assets = json.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                val dlUrl = asset.optString("browser_download_url")
                val size = asset.optLong("size", 0L)
                if (name.endsWith(".apk", ignoreCase = true) && dlUrl.startsWith("http")) {
                    return UpdatePackageInfo(
                        remoteVersion = "",
                        sourcePageUrl = url,
                        directDownloadUrl = dlUrl,
                        fileName = name,
                        totalBytes = size,
                        fileSizeFormatted = if (size > 0L) formatBytes(size) else "Ready to download"
                    )
                }
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchHtmlFollowingRedirects(initialUrl: String): String {
        var current = initialUrl
        repeat(6) {
            val conn = openHttpConnection(current, method = "GET", acceptHtml = true)
            val code = conn.responseCode
            if (code in 300..399) {
                val next = conn.getHeaderField("Location")
                conn.disconnect()
                if (next.isNullOrBlank()) throw IllegalStateException("Broken redirect on page link.")
                current = URL(URL(current), next).toString()
            } else {
                try {
                    if (code !in 200..299) {
                        throw IllegalStateException("Server returned HTTP $code")
                    }
                    return conn.inputStream.bufferedReader().use { it.readText() }
                } finally {
                    conn.disconnect()
                }
            }
        }
        throw IllegalStateException("Too many redirects while loading download page.")
    }

    private fun extractMediaFireDirectUrl(html: String): String? {
        val scrambledMatch = Regex("""data-scrambled-url=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(html)
        if (scrambledMatch != null) {
            val encoded = scrambledMatch.groupValues[1].trim()
            val decoded = runCatching {
                String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8).trim()
            }.getOrNull()
            if (!decoded.isNullOrBlank() && decoded.startsWith("http")) {
                return decoded
            }
        }
        val btnHref1 = Regex(
            """<a[^>]*id=["']downloadButton["'][^>]*href=["'](https?://[^"']+)["']""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        ).find(html)?.groupValues?.getOrNull(1)
        if (!btnHref1.isNullOrBlank()) return btnHref1

        val btnHref2 = Regex(
            """<a[^>]*href=["'](https?://[^"']+)["'][^>]*id=["']downloadButton["']""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        ).find(html)?.groupValues?.getOrNull(1)
        if (!btnHref2.isNullOrBlank()) return btnHref2

        return Regex("""https?://download[0-9]*\.mediafire\.com/[^"'\s<>]+""", RegexOption.IGNORE_CASE)
            .find(html)?.value
    }

    private fun extractMediaFireFileName(html: String): String? {
        val patterns = listOf(
            Regex("""class=["'][^"']*dl-btn-label[^"']*["'][^>]*title=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""class=["'][^"']*filename[^"']*["'][^>]*>\s*([^<]+?)\s*<""", RegexOption.IGNORE_CASE),
            Regex("""<meta\s+property=["']og:title["']\s+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            val hit = p.find(html)?.groupValues?.getOrNull(1)?.trim()
            if (!hit.isNullOrBlank() && !hit.equals("MediaFire", ignoreCase = true)) {
                return hit
            }
        }
        return null
    }

    private fun extractMediaFireFileSize(html: String): String? {
        val m = Regex("""Download\s*\(\s*([0-9.,]+\s*[KMGT]?B)\s*\)""", RegexOption.IGNORE_CASE).find(html)
        return m?.groupValues?.getOrNull(1)?.trim()
    }

    private fun probeDownloadMetadata(directUrl: String): Pair<String?, Long> {
        // 1) Try GET Range: bytes=0-0 following all redirects (works even on GitHub/S3 pre-signed GET URLs)
        openFollowingRedirects(directUrl, method = "GET", rangeHeader = "bytes=0-0")?.let { conn ->
            try {
                val code = conn.responseCode
                if (code in 200..299) {
                    val name = parseFilenameFromDisposition(conn.getHeaderField("Content-Disposition"))
                    val contentRange = conn.getHeaderField("Content-Range")
                    val rangeTotal = contentRange?.substringAfterLast('/')?.trim()?.toLongOrNull() ?: -1L
                    val len = if (rangeTotal > 0L) rangeTotal else conn.getHeaderFieldLong("Content-Length", -1L)
                    if (len > 0L || name != null) {
                        return name to len
                    }
                }
            } catch (_: Exception) {
            } finally {
                conn.disconnect()
            }
        }

        // 2) Fallback HEAD request following all redirects
        openFollowingRedirects(directUrl, method = "HEAD", rangeHeader = null)?.let { conn ->
            try {
                val code = conn.responseCode
                if (code in 200..299) {
                    val name = parseFilenameFromDisposition(conn.getHeaderField("Content-Disposition"))
                    val len = conn.getHeaderFieldLong("Content-Length", -1L)
                    if (len > 0L || name != null) {
                        return name to len
                    }
                }
            } catch (_: Exception) {
            } finally {
                conn.disconnect()
            }
        }

        return null to -1L
    }

    private fun openFollowingRedirects(
        initialUrl: String,
        method: String,
        rangeHeader: String?
    ): HttpURLConnection? {
        var current = initialUrl
        repeat(8) {
            val conn = openHttpConnection(current, method = method, acceptHtml = false).apply {
                if (rangeHeader != null) {
                    setRequestProperty("Range", rangeHeader)
                }
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) return null
                current = URL(URL(current), loc).toString()
            } else {
                return conn
            }
        }
        return null
    }

    private fun parseFilenameFromDisposition(disposition: String?): String? {
        if (disposition.isNullOrBlank()) return null
        val utf8Match = Regex("""filename\*\s*=\s*(?:UTF-8''|utf-8'')([^;\r\n]+)""").find(disposition)
        if (utf8Match != null) {
            return runCatching { URLDecoder.decode(utf8Match.groupValues[1].trim('"', ' '), "UTF-8") }.getOrNull()
        }
        val plainMatch = Regex("""filename\s*=\s*"?([^";\r\n]+)"?""", RegexOption.IGNORE_CASE).find(disposition)
        return plainMatch?.groupValues?.getOrNull(1)?.trim()
    }

    private fun openHttpConnection(url: String, method: String, acceptHtml: Boolean): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 25_000
            useCaches = false
            setRequestProperty("User-Agent", BROWSER_USER_AGENT)
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Pragma", "no-cache")
            if (acceptHtml) {
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            }
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.2f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.1f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 KB/s"
        val kb = 1024.0
        val mb = kb * 1024.0
        return when {
            bytesPerSec >= mb -> String.format(Locale.US, "%.2f MB/s", bytesPerSec / mb)
            else -> String.format(Locale.US, "%.0f KB/s", (bytesPerSec / kb).coerceAtLeast(1.0))
        }
    }
}
