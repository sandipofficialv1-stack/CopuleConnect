package com.example.data

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val auth = FirebaseAuth.getInstance()
    val currentUser = auth.currentUser

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

object FirestoreQuotaGuard {
    @Volatile
    private var cooldownUntilMs: Long = 0L

    @Volatile
    private var consecutiveHits: Int = 0

    fun isQuotaExceeded(error: Throwable): Boolean {
        val causes = generateSequence(error) { it.cause }
        if (causes.filterIsInstance<FirebaseFirestoreException>()
                .any { it.code == FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED }
        ) {
            return true
        }
        val msg = causes.mapNotNull { it.message }.joinToString(" ")
        return msg.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ||
            msg.contains("Quota limit exceeded", ignoreCase = true)
    }

    fun isWriteCoolingDown(nowMs: Long = System.currentTimeMillis()): Boolean {
        return nowMs < cooldownUntilMs
    }

    fun recordErrorIfQuotaExceeded(error: Throwable): Boolean {
        if (!isQuotaExceeded(error)) return false
        val now = System.currentTimeMillis()
        val hits = (consecutiveHits + 1).coerceAtMost(4)
        consecutiveHits = hits
        val backoffMinutes = when (hits) {
            1 -> 5L
            2 -> 10L
            else -> 15L
        }
        val wasCooling = now < cooldownUntilMs
        cooldownUntilMs = now + backoffMinutes * 60_000L
        if (!wasCooling) {
            Log.w("FirestoreQuota", "Firestore write quota exhausted; pausing background writes for ${backoffMinutes}m.")
        }
        return true
    }

    fun clearCooldown() {
        consecutiveHits = 0
        cooldownUntilMs = 0L
    }

    fun friendlyMessage(error: Throwable, fallback: String): String {
        return if (isQuotaExceeded(error)) {
            "Daily database quota limit reached. Local progress is saved and will sync automatically after quota resets."
        } else {
            error.localizedMessage ?: fallback
        }
    }
}

