package com.example.admin

import android.content.Context
import android.os.Build
import com.example.device.KeyAuthClient
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Date
import java.util.UUID

interface SuperAdminBackendGateway {
    suspend fun verifyKeyAuthAndIssueSession(
        idToken: String,
        licenseKey: String,
        hwid: String
    ): Result<SuperAdminPersistedSession>

    suspend fun verifyPersistedSession(
        idToken: String,
        session: SuperAdminPersistedSession,
        hwid: String
    ): Result<SuperAdminPersistedSession>

    suspend fun logoutOrRevokeSession(
        idToken: String,
        sessionId: String
    ): Result<Unit>

    suspend fun callAdminFunction(
        functionName: String,
        idToken: String,
        data: JSONObject
    ): Result<JSONObject> {
        return Result.failure(UnsupportedOperationException("Generic admin callable '$functionName' not implemented in gateway."))
    }
}

/**
 * 100% Free Firebase Spark-Plan Gateway:
 * - Zero Cloud Functions or Blaze plan required.
 * - Verifies Google / Firebase Auth UID against Firestore `adminRoles/{uid}` + Master UID.
 * - Verifies KeyAuth License Key directly against `https://keyauth.win/api/1.2/` (same as Admin login).
 * - Creates & validates revocable Super Admin sessions in Firestore `adminSessions/{sessionId}`
 *   protected by Zero-Trust `firestore.rules`.
 */
class SparkDirectSuperAdminGateway(
    private val appContext: Context,
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
) : SuperAdminBackendGateway {

    override suspend fun verifyKeyAuthAndIssueSession(
        idToken: String,
        licenseKey: String,
        hwid: String
    ): Result<SuperAdminPersistedSession> {
        val currentUser = auth.currentUser
        val uid = currentUser?.uid?.trim().orEmpty()
        if (uid.isBlank()) {
            return Result.failure(SecurityException("Google Sign-In required before unlocking Super Admin."))
        }

        val roleCheck = verifyActiveSuperAdminRole(uid, seedMasterIfMissing = true)
        if (roleCheck.isFailure) {
            return Result.failure(roleCheck.exceptionOrNull() ?: SecurityException("Unauthorized Super Admin account."))
        }

        val cleanKey = licenseKey.trim()
        val keyAuthResult = withTimeoutOrNull(18_000L) {
            withContext(Dispatchers.IO) {
                KeyAuthClient.loginWithLicenseKey(appContext, cleanKey)
            }
        }?.getOrElse { err ->
            return Result.failure(
                SecurityException(err.localizedMessage ?: "Invalid or expired KeyAuth license key.")
            )
        } ?: return Result.failure(
            IllegalStateException("KeyAuth verification timed out. Please check your internet connection and retry.")
        )

        return try {
            val nowMs = System.currentTimeMillis()
            val expiresAtMillis = nowMs + SESSION_TTL_MS
            val sessionId = "sa_${uid.take(8)}_${UUID.randomUUID().toString().replace("-", "").take(14)}"
            val sessionToken = "tok_${UUID.randomUUID().toString().replace("-", "")}"
            val model = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

            // Wait up to 5.5s for server confirmation; fail closed immediately on PERMISSION_DENIED.
            // If Firestore's write stream is temporarily slow after KeyAuth succeeds, the SDK has already
            // queued the session write locally and will sync automatically without freezing the UI.
            try {
                withTimeout(5_500L) {
                    db.collection("adminSessions").document(sessionId).set(
                        mapOf(
                            "adminUid" to uid,
                            "keyAuthUsername" to keyAuthResult.username,
                            "status" to "ACTIVE",
                            "deviceHash" to hwid,
                            "deviceModel" to model,
                            "expiresAt" to Timestamp(Date(expiresAtMillis)),
                            "expiresAtMillis" to expiresAtMillis,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            } catch (_: TimeoutCancellationException) {
                // Local queued write will flush to Firestore once the write stream catches up.
            }

            // Fire-and-forget audit log so it never delays entering Super Admin Panel.
            db.collection("adminAuditLogs").document().set(
                mapOf(
                    "adminUid" to uid,
                    "adminUsername" to keyAuthResult.username,
                    "action" to "SUPER_ADMIN_LOGIN",
                    "targetType" to "adminSessions",
                    "targetId" to sessionId,
                    "summary" to "Spark-direct KeyAuth unlock on $model",
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )

            Result.success(
                SuperAdminPersistedSession(
                    sessionId = sessionId,
                    sessionToken = sessionToken,
                    adminUid = uid,
                    keyAuthUsername = keyAuthResult.username,
                    expiresAtMillis = expiresAtMillis
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (fe: FirebaseFirestoreException) {
            val msg = if (fe.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                "Access denied by Firestore security rules for account ($uid)."
            } else {
                fe.localizedMessage ?: "Failed to create Super Admin session in Firestore."
            }
            Result.failure(SecurityException(msg))
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    e.localizedMessage ?: "Failed to create Super Admin session in Firestore."
                )
            )
        }
    }

    override suspend fun verifyPersistedSession(
        idToken: String,
        session: SuperAdminPersistedSession,
        hwid: String
    ): Result<SuperAdminPersistedSession> {
        val currentUid = auth.currentUser?.uid?.trim().orEmpty()
        if (currentUid.isBlank() || currentUid != session.adminUid) {
            return Result.failure(SecurityException("Signed-in Google account does not match Super Admin session."))
        }
        val nowMs = System.currentTimeMillis()
        if (session.expiresAtMillis <= nowMs) {
            return Result.failure(SecurityException("Super Admin session expired."))
        }

        val roleCheck = verifyActiveSuperAdminRole(currentUid, seedMasterIfMissing = false)
        if (roleCheck.isFailure) {
            return Result.failure(roleCheck.exceptionOrNull() ?: SecurityException("Super Admin role revoked."))
        }

        return try {
            val docRef = db.collection("adminSessions").document(session.sessionId)
            val snap = withTimeoutOrNull(4_500L) {
                docRef.get().await()
            } ?: withTimeoutOrNull(2_000L) {
                runCatching { docRef.get(Source.CACHE).await() }.getOrNull()
            }
            if (snap == null) {
                return if (currentUid == MASTER_SUPER_ADMIN_UID) {
                    Result.success(session)
                } else {
                    Result.failure(IllegalStateException("Unable to reach Firestore to verify Super Admin session."))
                }
            }
            if (!snap.exists()) {
                return Result.failure(SecurityException("Super Admin session no longer exists on server."))
            }
            val status = snap.getString("status") ?: "REVOKED"
            val docUid = snap.getString("adminUid") ?: ""
            val docHwid = snap.getString("deviceHash") ?: ""
            val docExpiresMs = snap.getLong("expiresAtMillis")
                ?: snap.getTimestamp("expiresAt")?.toDate()?.time
                ?: session.expiresAtMillis

            if (status != "ACTIVE" || docUid != currentUid || docExpiresMs <= nowMs) {
                return Result.failure(SecurityException("Super Admin session revoked or expired."))
            }
            if (docHwid.isNotBlank() && docHwid != hwid) {
                return Result.failure(SecurityException("Device hardware fingerprint mismatch."))
            }

            snap.reference.set(
                mapOf("updatedAt" to FieldValue.serverTimestamp()),
                SetOptions.merge()
            )

            Result.success(
                session.copy(
                    keyAuthUsername = snap.getString("keyAuthUsername")?.takeIf { it.isNotBlank() }
                        ?: session.keyAuthUsername,
                    expiresAtMillis = minOf(session.expiresAtMillis, docExpiresMs)
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    e.localizedMessage ?: "Unable to verify Super Admin session."
                )
            )
        }
    }

    override suspend fun logoutOrRevokeSession(
        idToken: String,
        sessionId: String
    ): Result<Unit> = runCatching {
        if (sessionId.isNotBlank()) {
            withTimeoutOrNull(3_000L) {
                db.collection("adminSessions").document(sessionId).set(
                    mapOf(
                        "status" to "REVOKED",
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                ).await()
            }
        }
    }

    private suspend fun verifyActiveSuperAdminRole(
        uid: String,
        seedMasterIfMissing: Boolean
    ): Result<Unit> {
        return try {
            val roleRef = db.collection("adminRoles").document(uid)
            val snap = withTimeoutOrNull(4_500L) {
                roleRef.get().await()
            } ?: withTimeoutOrNull(2_000L) {
                runCatching { roleRef.get(Source.CACHE).await() }.getOrNull()
            }

            if (snap != null && snap.exists()) {
                val active = snap.getBoolean("active") == true
                val role = snap.getString("role") ?: ""
                if (active && role == "SUPER_ADMIN") {
                    Result.success(Unit)
                } else if (uid == MASTER_SUPER_ADMIN_UID) {
                    Result.success(Unit)
                } else {
                    Result.failure(SecurityException("Access denied: SUPER_ADMIN role is inactive or revoked."))
                }
            } else if (uid == MASTER_SUPER_ADMIN_UID) {
                if (seedMasterIfMissing) {
                    // Queue master role creation asynchronously; rules already allow MASTER_SUPER_ADMIN_UID directly.
                    roleRef.set(
                        mapOf(
                            "role" to "SUPER_ADMIN",
                            "active" to true,
                            "grantedBy" to uid,
                            "updatedAt" to FieldValue.serverTimestamp()
                        ),
                        SetOptions.merge()
                    )
                }
                Result.success(Unit)
            } else if (snap == null) {
                Result.failure(
                    IllegalStateException("Network slow or unavailable while checking Super Admin permissions.")
                )
            } else {
                Result.failure(
                    SecurityException(
                        "Access denied: Account ($uid) is not authorized in adminRoles."
                    )
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (uid == MASTER_SUPER_ADMIN_UID) {
                Result.success(Unit)
            } else {
                Result.failure(
                    SecurityException(e.localizedMessage ?: "Failed to verify SUPER_ADMIN authorization.")
                )
            }
        }
    }

    companion object {
        const val MASTER_SUPER_ADMIN_UID = "QdWOPI7DOtR8ZHfv59Ws289MJFx1"
        const val SESSION_TTL_MS = 12L * 60L * 60L * 1000L
    }
}

class FirebaseFunctionsSuperAdminGateway(
    private val projectId: String = DEFAULT_PROJECT_ID,
    private val region: String = DEFAULT_REGION
) : SuperAdminBackendGateway {

    override suspend fun verifyKeyAuthAndIssueSession(
        idToken: String,
        licenseKey: String,
        hwid: String
    ): Result<SuperAdminPersistedSession> {
        val data = JSONObject().apply {
            put("licenseKey", licenseKey.trim())
            put("hwid", hwid)
        }
        return callAdminFunction("verifySuperAdminKeyAuth", idToken, data).mapCatching { result ->
            val sessionId = result.optString("sessionId").trim()
            val sessionToken = result.optString("sessionToken").trim()
            val adminUid = result.optString("adminUid").trim()
            val username = result.optString("username").ifBlank { "SuperAdmin" }
            val expiresAtMillis = result.optLong("expiresAtMillis", 0L)
            if (sessionId.isEmpty() || sessionToken.isEmpty() || adminUid.isEmpty() || expiresAtMillis <= 0L) {
                throw IllegalStateException("Malformed Super Admin session payload returned by backend.")
            }
            SuperAdminPersistedSession(
                sessionId = sessionId,
                sessionToken = sessionToken,
                adminUid = adminUid,
                keyAuthUsername = username,
                expiresAtMillis = expiresAtMillis
            )
        }
    }

    override suspend fun verifyPersistedSession(
        idToken: String,
        session: SuperAdminPersistedSession,
        hwid: String
    ): Result<SuperAdminPersistedSession> {
        val data = JSONObject().apply {
            put("sessionId", session.sessionId)
            put("sessionToken", session.sessionToken)
            put("hwid", hwid)
        }
        return callAdminFunction("verifySuperAdminSession", idToken, data).mapCatching { result ->
            val valid = result.optBoolean("valid", false)
            val adminUid = result.optString("adminUid").trim()
            val username = result.optString("username").ifBlank { session.keyAuthUsername }
            val expiresAtMillis = result.optLong("expiresAtMillis", session.expiresAtMillis)
            if (!valid || adminUid != session.adminUid || expiresAtMillis <= System.currentTimeMillis()) {
                throw IllegalStateException("Super Admin backend session rejected or expired.")
            }
            session.copy(
                keyAuthUsername = username,
                expiresAtMillis = expiresAtMillis
            )
        }
    }

    override suspend fun logoutOrRevokeSession(
        idToken: String,
        sessionId: String
    ): Result<Unit> {
        val data = JSONObject().apply {
            put("sessionId", sessionId)
        }
        return callAdminFunction("logoutSuperAdminSession", idToken, data).map { }
    }

    override suspend fun callAdminFunction(
        functionName: String,
        idToken: String,
        data: JSONObject
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        val effectiveProjectId = projectId.ifBlank { DEFAULT_PROJECT_ID }
        if (idToken.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Missing Firebase ID token.")
            )
        }
        val endpoint = "https://$region-$effectiveProjectId.cloudfunctions.net/$functionName"
        var conn: HttpURLConnection? = null
        try {
            val payload = JSONObject().put("data", data).toString()
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12_000
                readTimeout = 18_000
                doOutput = true
                setRequestProperty("Authorization", "Bearer $idToken")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload)
                writer.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val bodyText = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader -> reader.readText() }
            }.orEmpty()

            if (code in 200..299) {
                val root = JSONObject(bodyText)
                val resultObj = root.optJSONObject("result") ?: root.optJSONObject("data")
                    ?: return@withContext Result.failure(
                        IllegalStateException("Backend response missing callable result object.")
                    )
                Result.success(resultObj)
            } else {
                val parsedError = runCatching {
                    JSONObject(bodyText).optJSONObject("error")
                }.getOrNull()
                val errMsg = parsedError?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: when (code) {
                        404 -> "Backend callable '$functionName' is not deployed (HTTP 404). Deploy Firebase Cloud Functions first."
                        401 -> "Firebase authentication expired or unauthorized (HTTP 401)."
                        403 -> "Access denied: Super Admin role or KeyAuth verification rejected (HTTP 403)."
                        else -> "Backend call '$functionName' failed (HTTP $code)."
                    }
                Result.failure(BackendHttpException(code, errMsg))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    e.localizedMessage ?: "Network error contacting Super Admin backend."
                )
            )
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        const val DEFAULT_REGION = "us-central1"
        const val DEFAULT_PROJECT_ID = "gen-lang-client-0689956100"
    }
}

class BackendHttpException(val statusCode: Int, message: String) : SecurityException(message)
