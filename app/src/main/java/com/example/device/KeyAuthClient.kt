package com.example.device

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

data class KeyAuthLoginResult(
    val username: String,
    val message: String
)

object KeyAuthClient {
    private const val API_URL = "https://keyauth.win/api/1.2/"
    private const val APP_NAME = "Sandipofficialv1's Application"
    private const val OWNER_ID = "B5EWmnGeUY"
    private const val APP_VERSION = "1.0"

    @SuppressLint("HardwareIds")
    private fun deviceHwid(context: Context): String {
        val androidId = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: ""
        } catch (_: Exception) {
            ""
        }
        val raw = "cc:$androidId:${Build.MANUFACTURER}:${Build.MODEL}:${Build.DEVICE}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun postForm(params: Map<String, String>): JSONObject {
        val body = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val conn = (URL(API_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 15_000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body)
                writer.flush()
            }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            if (text.isBlank()) {
                JSONObject().put("success", false).put("message", "Empty server response.")
            } else {
                JSONObject(text)
            }
        } finally {
            conn.disconnect()
        }
    }

    fun login(context: Context, usernameInput: String, passwordInput: String): Result<KeyAuthLoginResult> {
        val username = usernameInput.trim()
        val password = passwordInput.trim()
        if (username.isEmpty() || password.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter both username and password."))
        }
        return try {
            val initResp = postForm(
                mapOf(
                    "type" to "init",
                    "ver" to APP_VERSION,
                    "name" to APP_NAME,
                    "ownerid" to OWNER_ID
                )
            )
            if (!initResp.optBoolean("success", false)) {
                val msg = initResp.optString("message").ifBlank { "KeyAuth initialization failed." }
                return Result.failure(IllegalStateException(msg))
            }
            val sessionId = initResp.optString("sessionid")
            if (sessionId.isBlank()) {
                return Result.failure(IllegalStateException("Missing KeyAuth session."))
            }

            val loginResp = postForm(
                mapOf(
                    "type" to "login",
                    "username" to username,
                    "pass" to password,
                    "hwid" to deviceHwid(context),
                    "sessionid" to sessionId,
                    "name" to APP_NAME,
                    "ownerid" to OWNER_ID
                )
            )
            if (!loginResp.optBoolean("success", false)) {
                val msg = loginResp.optString("message").ifBlank { "Invalid Admin username or password." }
                return Result.failure(IllegalArgumentException(msg))
            }
            val infoUser = loginResp.optJSONObject("info")?.optString("username")?.takeIf { it.isNotBlank() }
                ?: username
            val message = loginResp.optString("message").ifBlank { "Admin login verified." }
            Result.success(KeyAuthLoginResult(username = infoUser, message = message))
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.localizedMessage ?: "Network error contacting KeyAuth."))
        }
    }

    fun loginWithLicenseKey(context: Context, licenseKeyInput: String): Result<KeyAuthLoginResult> {
        val licenseKey = licenseKeyInput.trim()
        if (licenseKey.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter your KeyAuth license key."))
        }
        return try {
            val initResp = postForm(
                mapOf(
                    "type" to "init",
                    "ver" to APP_VERSION,
                    "name" to APP_NAME,
                    "ownerid" to OWNER_ID
                )
            )
            if (!initResp.optBoolean("success", false)) {
                val msg = initResp.optString("message").ifBlank { "KeyAuth initialization failed." }
                return Result.failure(IllegalStateException(msg))
            }
            val sessionId = initResp.optString("sessionid")
            if (sessionId.isBlank()) {
                return Result.failure(IllegalStateException("Missing KeyAuth session."))
            }

            val licenseResp = postForm(
                mapOf(
                    "type" to "license",
                    "key" to licenseKey,
                    "hwid" to deviceHwid(context),
                    "sessionid" to sessionId,
                    "name" to APP_NAME,
                    "ownerid" to OWNER_ID
                )
            )
            if (!licenseResp.optBoolean("success", false)) {
                val msg = licenseResp.optString("message").ifBlank { "Invalid or expired KeyAuth license key." }
                return Result.failure(IllegalArgumentException(msg))
            }
            val masked = if (licenseKey.length > 6) "Key-${licenseKey.take(6)}***" else "SuperAdminKey"
            val infoUser = licenseResp.optJSONObject("info")?.optString("username")?.takeIf { it.isNotBlank() }
                ?: masked
            val message = licenseResp.optString("message").ifBlank { "Super Admin license key verified." }
            Result.success(KeyAuthLoginResult(username = infoUser, message = message))
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.localizedMessage ?: "Network error contacting KeyAuth."))
        }
    }
}
