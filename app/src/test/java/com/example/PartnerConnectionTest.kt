package com.example

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.ConnectionFirestoreGateway
import com.example.data.CopuleConnectRepository
import com.example.data.FirestoreTimeouts
import com.example.data.PartnerConnection
import com.example.data.RemoteSnapshotData
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.ui.viewmodel.AuthUserSession
import com.example.ui.viewmodel.CopuleConnectViewModel
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private class FakeServerState {
    val users = LinkedHashMap<String, Map<String, Any?>>()
    val codes = LinkedHashMap<String, Map<String, Any?>>()
    val connections = LinkedHashMap<String, Map<String, Any?>>()

    val usersFlow = MutableStateFlow<Map<String, UserProfile>>(emptyMap())
    val connectionsFlow = MutableStateFlow<List<PartnerConnection>>(emptyList())

    var failNextCodeLookupWith: Throwable? = null
    var failNextBatchWith: Throwable? = null
    var codeLookupDelayMs: Long = 0L
    var batchDelayMs: Long = 0L
    var userDocReadDelayMs: Long = 0L
    val batchCommitCount = AtomicInteger(0)

    fun seedUser(uid: String, displayName: String, email: String, code: String) {
        val ts = Timestamp(Date(System.currentTimeMillis() - 10_000L))
        users[uid] = mapOf(
            "userId" to uid,
            "displayName" to displayName,
            "email" to email,
            "connectionCode" to code,
            "createdAt" to ts,
            "updatedAt" to ts
        )
        codes[code] = mapOf(
            "code" to code,
            "ownerUid" to uid,
            "ownerName" to displayName,
            "activeOwnerCount" to 0L,
            "activeOwnerInitiatorUid" to null,
            "createdAt" to ts,
            "updatedAt" to ts
        )
        publishSnapshots()
    }

    fun seedCodeDoc(code: String, doc: Map<String, Any?>) {
        codes[code] = doc
    }

    fun seedConnectionDoc(connId: String, doc: Map<String, Any?>) {
        connections[connId] = doc
        publishSnapshots()
    }

    fun isSlotFreeOrStale(codeData: Map<String, Any?>, candidateUid: String): Boolean {
        val activeInitiator = codeData["activeOwnerInitiatorUid"] as? String
        if (activeInitiator.isNullOrBlank()) return true
        if (activeInitiator == candidateUid) return true
        val count = (codeData["activeOwnerCount"] as? Number)?.toLong() ?: 0L
        if (count == 0L) return true
        val ownerUid = codeData["ownerUid"] as? String ?: return true
        val existingConn = connections["${activeInitiator}_${ownerUid}"] ?: return true
        return existingConn["status"] != "ACTIVE"
    }

    fun publishSnapshots() {
        usersFlow.value = users.mapValues { (uid, map) ->
            UserProfile(
                id = uid,
                userId = uid,
                displayName = map["displayName"] as? String ?: "Partner",
                email = map["email"] as? String,
                connectionCode = map["connectionCode"] as? String ?: ""
            )
        }
        connectionsFlow.value = connections.mapNotNull { (connId, map) ->
            @Suppress("UNCHECKED_CAST")
            val members = (map["memberUids"] as? List<String>).orEmpty()
            PartnerConnection(
                id = connId,
                initiatorUid = map["initiatorUid"] as? String ?: "",
                initiatorName = map["initiatorName"] as? String ?: "",
                ownerUid = map["ownerUid"] as? String ?: "",
                ownerName = map["ownerName"] as? String ?: "",
                partnerNickname = map["partnerNickname"] as? String ?: "",
                ownerPartnerNickname = map["ownerPartnerNickname"] as? String ?: "",
                ownerCode = map["ownerCode"] as? String ?: "",
                memberUids = members,
                status = map["status"] as? String ?: "ACTIVE",
                disconnectRequestStatus = map["disconnectRequestStatus"] as? String ?: "NONE",
                createdAt = map["createdAt"] as? Timestamp,
                updatedAt = map["updatedAt"] as? Timestamp
            )
        }
    }
}

private class FakeConnectionGateway(
    private val state: FakeServerState,
    private val currentUidProvider: () -> String?
) : ConnectionFirestoreGateway {

    override suspend fun getUserDoc(uid: String): RemoteSnapshotData {
        if (state.userDocReadDelayMs > 0L) delay(state.userDocReadDelayMs)
        val doc = state.users[uid]
        return if (doc == null) RemoteSnapshotData(uid, false) else RemoteSnapshotData(uid, true, doc)
    }

    override suspend fun commitEnsureProfileBatch(
        uid: String,
        userPayload: Map<String, Any?>?,
        code: String,
        codePayload: Map<String, Any?>?
    ) {
        val now = Timestamp.now()
        if (userPayload != null) {
            val resolved = userPayload.mapValues { (k, v) ->
                if (k == "createdAt" || k == "updatedAt") (v as? Timestamp ?: now) else v
            }
            state.users[uid] = resolved
        }
        if (codePayload != null) {
            val resolved = codePayload.mapValues { (k, v) ->
                if (k == "createdAt" || k == "updatedAt") (v as? Timestamp ?: now) else v
            }
            state.codes[code] = resolved
        }
        state.publishSnapshots()
    }

    override suspend fun queryOwnedActiveConnections(uid: String): List<RemoteSnapshotData> {
        return state.connections.entries
            .filter { (_, v) -> v["ownerUid"] == uid && v["status"] == "ACTIVE" }
            .map { (id, v) -> RemoteSnapshotData(id, true, v) }
    }

    override suspend fun deleteLegacyTelemetryDoc(uid: String, category: String) = Unit

    override suspend fun getConnectionCodeDoc(code: String, fromServer: Boolean): RemoteSnapshotData {
        if (state.codeLookupDelayMs > 0L) delay(state.codeLookupDelayMs)
        state.failNextCodeLookupWith?.let { err ->
            state.failNextCodeLookupWith = null
            throw err
        }
        val doc = state.codes[code]
        return if (doc == null) RemoteSnapshotData(code, false) else RemoteSnapshotData(code, true, doc)
    }

    override suspend fun getConnectionDoc(connId: String, fromServer: Boolean): RemoteSnapshotData {
        val doc = state.connections[connId]
        return if (doc == null) RemoteSnapshotData(connId, false) else RemoteSnapshotData(connId, true, doc)
    }

    override suspend fun commitConnectBatch(
        connId: String,
        connPayload: Map<String, Any?>,
        code: String,
        codeUpdates: Map<String, Any?>
    ) {
        if (state.batchDelayMs > 0L) delay(state.batchDelayMs)
        state.failNextBatchWith?.let { err ->
            state.failNextBatchWith = null
            throw err
        }
        state.batchCommitCount.incrementAndGet()

        val uid = currentUidProvider()
            ?: throw FirebaseFirestoreException("Unauthenticated", FirebaseFirestoreException.Code.PERMISSION_DENIED)
        val existingCode = state.codes[code]
            ?: throw FirebaseFirestoreException("Missing code", FirebaseFirestoreException.Code.PERMISSION_DENIED)
        val initiatorUid = connPayload["initiatorUid"] as? String
        if (initiatorUid != uid || existingCode["ownerUid"] == uid) {
            throw FirebaseFirestoreException("Ownership violation", FirebaseFirestoreException.Code.PERMISSION_DENIED)
        }
        if (!state.isSlotFreeOrStale(existingCode, uid)) {
            throw FirebaseFirestoreException(
                "Code slot locked by another active connection",
                FirebaseFirestoreException.Code.PERMISSION_DENIED
            )
        }

        val now = Timestamp.now()
        val materializedConn = connPayload.mapValues { (k, v) ->
            when (k) {
                "createdAt" -> (v as? Timestamp) ?: now
                "updatedAt" -> now
                else -> v
            }
        }
        state.connections[connId] = materializedConn

        val mergedCode = existingCode.toMutableMap()
        codeUpdates.forEach { (k, v) ->
            mergedCode[k] = when (k) {
                "createdAt", "updatedAt" -> (v as? Timestamp) ?: now
                else -> v
            }
        }
        state.codes[code] = mergedCode
        state.publishSnapshots()
    }

    override suspend fun commitSetConnectionStatusBatch(
        connId: String,
        connUpdates: Map<String, Any?>,
        code: String?,
        codeUpdates: Map<String, Any?>?
    ) {
        if (state.batchDelayMs > 0L) delay(state.batchDelayMs)
        val existingConn = state.connections[connId]
            ?: throw FirebaseFirestoreException("Missing connection", FirebaseFirestoreException.Code.NOT_FOUND)
        val uid = currentUidProvider()
            ?: throw FirebaseFirestoreException("Unauthenticated", FirebaseFirestoreException.Code.PERMISSION_DENIED)
        if (existingConn["initiatorUid"] != uid) {
            throw FirebaseFirestoreException("Forbidden", FirebaseFirestoreException.Code.PERMISSION_DENIED)
        }

        val newStatus = connUpdates["status"] as? String ?: existingConn["status"] as? String
        if (!code.isNullOrBlank() && codeUpdates != null) {
            val codeDoc = state.codes[code]
                ?: throw FirebaseFirestoreException("Missing code", FirebaseFirestoreException.Code.NOT_FOUND)
            if (newStatus == "ACTIVE" && existingConn["status"] != "ACTIVE" &&
                !state.isSlotFreeOrStale(codeDoc, uid)
            ) {
                throw FirebaseFirestoreException(
                    "Code locked by another active connection",
                    FirebaseFirestoreException.Code.PERMISSION_DENIED
                )
            }
            val now = Timestamp.now()
            val mergedCode = codeDoc.toMutableMap()
            codeUpdates.forEach { (k, v) ->
                mergedCode[k] = if (k == "createdAt" || k == "updatedAt") ((v as? Timestamp) ?: now) else v
            }
            state.codes[code] = mergedCode
        }

        val now = Timestamp.now()
        val mergedConn = existingConn.toMutableMap()
        connUpdates.forEach { (k, v) ->
            mergedConn[k] = if (k == "updatedAt") now else v
        }
        state.connections[connId] = mergedConn
        state.publishSnapshots()
    }

    override suspend fun updateConnectionCodeOwnerStatus(
        code: String,
        uid: String,
        activeOwnerCount: Int,
        activeInitiatorUid: String?
    ): Boolean {
        val doc = state.codes[code]?.toMutableMap() ?: return false
        if (doc["ownerUid"] != uid) return false
        doc["activeOwnerCount"] = activeOwnerCount
        doc["activeOwnerInitiatorUid"] = activeInitiatorUid
        state.codes[code] = doc
        return true
    }

    override suspend fun hasConnectionOnServer(uid: String, requireActive: Boolean): Boolean {
        val mine = state.connections.values.filter {
            @Suppress("UNCHECKED_CAST")
            val members = it["memberUids"] as? List<String> ?: emptyList()
            uid in members
        }
        return if (requireActive) mine.any { it["status"] == "ACTIVE" } else mine.isNotEmpty()
    }

    override fun observeUserProfile(uid: String): Flow<UserProfile?> =
        state.usersFlow.map { it[uid] }

    override fun observeConnections(uid: String): Flow<List<PartnerConnection>> =
        state.connectionsFlow.map { list ->
            list.filter { uid in it.memberUids }
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PartnerConnectionTest {

    @get:Rule
    val timeoutRule = Timeout(30, TimeUnit.SECONDS)

    private val mainDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var server: FakeServerState
    private lateinit var vmStore: ViewModelStore
    private val vmKeyCounter = AtomicInteger(0)

    private val aliceUid = "alice_uid_101"
    private val bobUid = "bob_uid_202"
    private val eveUid = "eve_uid_303"
    private val aliceCode = "CC-4iv19xcd9v2g0hs1rrk1bwljnv534lu4"
    private val bobCode = "CC-bl2xovg805mrfvyrdzizrmwa5a5hs1zx"
    private val eveCode = "CC-ev9xovg805mrfvyrdzizrmwa5a5hs999"

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        context = ApplicationProvider.getApplicationContext()
        vmStore = ViewModelStore()
        server = FakeServerState().apply {
            seedUser(aliceUid, "Alice", "alice@example.com", aliceCode)
            seedUser(bobUid, "Snehuu", "bob@example.com", bobCode)
            seedUser(eveUid, "Eve", "eve@example.com", eveCode)
        }
    }

    @After
    fun tearDown() {
        vmStore.clear()
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        uid: String,
        name: String,
        email: String,
        timeouts: FirestoreTimeouts = FirestoreTimeouts(readTimeoutMs = 400L, writeTimeoutMs = 500L, profileSyncTimeoutMs = 300L),
        injectedProfileJob: Job? = null
    ): Pair<CopuleConnectRepository, CopuleConnectViewModel> {
        val repo = CopuleConnectRepository(
            authProvider = { uid },
            gateway = FakeConnectionGateway(server) { uid },
            timeouts = timeouts
        )
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return CopuleConnectViewModel(
                    repository = repo,
                    authSession = AuthUserSession(uid = uid, displayName = name, email = email),
                    appContext = context,
                    startBackgroundService = false,
                    profileEnsureJoinTimeoutMs = 150L,
                    profileEnsureRetryTimeoutMs = 200L,
                    injectedProfileEnsureJob = injectedProfileJob,
                    ioDispatcher = mainDispatcher
                ) as T
            }
        }
        val vm = ViewModelProvider(vmStore, factory)["vm_${vmKeyCounter.incrementAndGet()}", CopuleConnectViewModel::class.java]
        return repo to vm
    }

    @Test
    fun `1 and 2 - User A connects to User B and User B sees User A as connected`() = runTest(mainDispatcher) {
        val (_, aliceVm) = createViewModel(aliceUid, "Alice", "alice@example.com")
        val (_, bobVm) = createViewModel(bobUid, "Snehuu", "bob@example.com")

        val aliceEvents = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { aliceVm.events.collect { aliceEvents.add(it) } }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { aliceVm.connectionsState.collect {} }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { bobVm.connectionsState.collect {} }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { aliceVm.userProfileState.collect {} }
        advanceUntilIdle()

        var navigated = false
        aliceVm.connectByCode(bobCode, "My Partner") { navigated = true }
        advanceUntilIdle()

        assertTrue("Expected navigation callback to fire on success", navigated)
        assertFalse("isBusy must reset to false", aliceVm.isBusy.value)
        assertTrue(aliceEvents.contains("Connected with partner successfully!"))

        val aliceConns = (aliceVm.connectionsState.value as UiState.Success).data
        assertEquals(1, aliceConns.size)
        assertEquals("${aliceUid}_${bobUid}", aliceConns[0].id)
        assertEquals("ACTIVE", aliceConns[0].status)
        assertEquals("My Partner", aliceConns[0].partnerNickname)

        val bobConns = (bobVm.connectionsState.value as UiState.Success).data
        assertEquals(1, bobConns.size)
        assertEquals(aliceUid, bobConns[0].initiatorUid)
        assertEquals("ACTIVE", bobConns[0].status)

        val updatedCode = server.codes[bobCode]!!
        assertEquals(1, (updatedCode["activeOwnerCount"] as Number).toInt())
        assertEquals(aliceUid, updatedCode["activeOwnerInitiatorUid"])
    }

    @Test
    fun `3 - Invalid connection code returns proper error and resets isBusy`() = runTest(mainDispatcher) {
        val (_, aliceVm) = createViewModel(aliceUid, "Alice", "alice@example.com")
        val events = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { aliceVm.events.collect { events.add(it) } }
        advanceUntilIdle()

        var navigated = false
        aliceVm.connectByCode("BAD-CODE", "") { navigated = true }
        advanceUntilIdle()

        assertFalse(navigated)
        assertFalse(aliceVm.isBusy.value)
        assertTrue("Expected Invalid Connection Code error, events=$events", events.lastOrNull()?.contains("Invalid Connection Code") == true)

        // Valid format but nonexistent account
        aliceVm.connectByCode("CC-nonexistentaccount9999", "") { navigated = true }
        advanceUntilIdle()

        assertFalse(navigated)
        assertFalse(aliceVm.isBusy.value)
        assertTrue("Expected Account not found error, events=$events", events.lastOrNull()?.contains("Account not found") == true)
    }

    @Test
    fun `4 - Connecting to one's own code is rejected and resets isBusy`() = runTest(mainDispatcher) {
        val (_, aliceVm) = createViewModel(aliceUid, "Alice", "alice@example.com")
        val events = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { aliceVm.events.collect { events.add(it) } }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { aliceVm.userProfileState.collect {} }
        advanceUntilIdle()

        var navigated = false
        aliceVm.connectByCode(aliceCode, "Self") { navigated = true }
        advanceUntilIdle()

        assertFalse(navigated)
        assertFalse(aliceVm.isBusy.value)
        assertTrue("Expected own connection code error, events=$events", events.lastOrNull()?.contains("own connection code") == true)
        assertEquals(0, server.batchCommitCount.get())
    }

    @Test
    fun `5 - Duplicate connection requests are handled safely without duplicate batch commits`() = runTest(mainDispatcher) {
        server.codeLookupDelayMs = 80L
        val (_, aliceVm) = createViewModel(aliceUid, "Alice", "alice@example.com")
        val events = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { aliceVm.events.collect { events.add(it) } }
        advanceUntilIdle()

        var navCount = 0
        aliceVm.connectByCode(bobCode, "Partner1") { navCount++ }
        // Immediate duplicate tap before first finishes
        aliceVm.connectByCode(bobCode, "Partner2") { navCount++ }
        advanceTimeBy(500L)
        advanceUntilIdle()

        assertEquals(1, navCount)
        assertEquals(1, server.batchCommitCount.get())
        assertFalse(aliceVm.isBusy.value)
        assertEquals(1, events.count { it == "Connected with partner successfully!" })
    }

    @Test
    fun `6 - Reconnection after disconnect works cleanly`() = runTest(mainDispatcher) {
        val (_, aliceVm) = createViewModel(aliceUid, "Alice", "alice@example.com")
        val events = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { aliceVm.events.collect { events.add(it) } }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { aliceVm.connectionsState.collect {} }
        advanceUntilIdle()

        aliceVm.connectByCode(bobCode, "Snehuu") {}
        advanceUntilIdle()

        val activeConn = (aliceVm.connectionsState.value as UiState.Success).data.single()
        assertEquals("ACTIVE", activeConn.status)

        aliceVm.disconnectPartner(activeConn)
        advanceUntilIdle()
        assertFalse(aliceVm.isBusy.value)

        val discConn = (aliceVm.connectionsState.value as UiState.Success).data.single()
        assertEquals("DISCONNECTED", discConn.status)
        assertEquals(0, (server.codes[bobCode]!!["activeOwnerCount"] as Number).toInt())
        assertNull(server.codes[bobCode]!!["activeOwnerInitiatorUid"])

        aliceVm.reconnectPartner(discConn)
        advanceUntilIdle()
        assertFalse(aliceVm.isBusy.value)

        val reconn = (aliceVm.connectionsState.value as UiState.Success).data.single()
        assertEquals("ACTIVE", reconn.status)
        assertEquals(aliceUid, server.codes[bobCode]!!["activeOwnerInitiatorUid"])
    }

    @Test
    fun `7 - Stale connection lock does not block legitimate connection`() = runTest(mainDispatcher) {
        // Bob's code holds a stale 1-slot lock for Eve whose connection is DISCONNECTED
        val ts = Timestamp(Date(System.currentTimeMillis() - 60_000L))
        server.seedConnectionDoc(
            "${eveUid}_${bobUid}",
            mapOf(
                "initiatorUid" to eveUid,
                "initiatorName" to "Eve",
                "ownerUid" to bobUid,
                "ownerName" to "Snehuu",
                "partnerNickname" to "Snehuu",
                "ownerCode" to bobCode,
                "memberUids" to listOf(eveUid, bobUid),
                "status" to "DISCONNECTED",
                "createdAt" to ts,
                "updatedAt" to ts
            )
        )
        server.seedCodeDoc(
            bobCode,
            mapOf(
                "code" to bobCode,
                "ownerUid" to bobUid,
                "ownerName" to "Snehuu",
                "activeOwnerCount" to 1L,
                "activeOwnerInitiatorUid" to eveUid,
                "createdAt" to ts,
                "updatedAt" to ts
            )
        )

        val (_, aliceVm) = createViewModel(aliceUid, "Alice", "alice@example.com")
        val events = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { aliceVm.events.collect { events.add(it) } }
        advanceUntilIdle()

        var navigated = false
        aliceVm.connectByCode(bobCode, "Snehuu") { navigated = true }
        advanceUntilIdle()

        assertTrue(navigated)
        assertFalse(aliceVm.isBusy.value)
        assertEquals(aliceUid, server.codes[bobCode]!!["activeOwnerInitiatorUid"])
        assertEquals("ACTIVE", server.connections["${aliceUid}_${bobUid}"]!!["status"])
    }

    @Test
    fun `8 - Hung profile sync does not block connect and network failure or timeout resets isBusy`() = runTest(mainDispatcher) {
        // Hung profile sync job (never completes) + stalled user doc read
        val stalledProfileJob = CompletableDeferred<Unit>()
        server.userDocReadDelayMs = 2_000L
        val (_, aliceVm) = createViewModel(
            uid = aliceUid,
            name = "Alice",
            email = "alice@example.com",
            timeouts = FirestoreTimeouts(readTimeoutMs = 150L, writeTimeoutMs = 150L, profileSyncTimeoutMs = 100L),
            injectedProfileJob = stalledProfileJob
        )
        val events = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { aliceVm.events.collect { events.add(it) } }

        // First: simulate network unavailable during lookup
        server.failNextCodeLookupWith = FirebaseFirestoreException(
            "Unavailable",
            FirebaseFirestoreException.Code.UNAVAILABLE
        )
        aliceVm.connectByCode(bobCode, "Snehuu") {}
        advanceTimeBy(500L)
        advanceUntilIdle()

        assertFalse("isBusy must reset on network failure even if profileEnsureJob never finishes", aliceVm.isBusy.value)
        assertTrue(events.lastOrNull()?.contains("Network unavailable") == true)

        // Second: simulate Firestore write timeout during batch commit
        server.batchDelayMs = 1_000L
        aliceVm.connectByCode(bobCode, "Snehuu") {}
        advanceTimeBy(1_000L)
        advanceUntilIdle()

        assertFalse("isBusy must reset on connection timeout", aliceVm.isBusy.value)
        assertTrue(events.lastOrNull()?.contains("Connection timeout") == true)

        // Third: network recovers -> connection succeeds despite stalled initial profile job!
        server.batchDelayMs = 0L
        var navigated = false
        aliceVm.connectByCode(bobCode, "Snehuu") { navigated = true }
        advanceTimeBy(500L)
        advanceUntilIdle()

        assertTrue(navigated)
        assertFalse(aliceVm.isBusy.value)
        assertNotNull(server.connections["${aliceUid}_${bobUid}"])

        stalledProfileJob.complete(Unit)
    }

    @Test
    fun `9 - Permission denied, already connected lock, and quota exceeded errors display clearly and reset isBusy`() = runTest(mainDispatcher) {
        // Bob is already ACTIVELY connected to Eve -> Alice gets ALREADY_CONNECTED_TO_ANOTHER_USER
        val ts = Timestamp(Date(System.currentTimeMillis() - 10_000L))
        server.seedConnectionDoc(
            "${eveUid}_${bobUid}",
            mapOf(
                "initiatorUid" to eveUid,
                "initiatorName" to "Eve",
                "ownerUid" to bobUid,
                "ownerName" to "Snehuu",
                "partnerNickname" to "Snehuu",
                "ownerCode" to bobCode,
                "memberUids" to listOf(eveUid, bobUid),
                "status" to "ACTIVE",
                "createdAt" to ts,
                "updatedAt" to ts
            )
        )
        server.seedCodeDoc(
            bobCode,
            mapOf(
                "code" to bobCode,
                "ownerUid" to bobUid,
                "ownerName" to "Snehuu",
                "activeOwnerCount" to 1L,
                "activeOwnerInitiatorUid" to eveUid,
                "createdAt" to ts,
                "updatedAt" to ts
            )
        )

        val (_, aliceVm) = createViewModel(aliceUid, "Alice", "alice@example.com")
        val events = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { aliceVm.events.collect { events.add(it) } }
        advanceUntilIdle()

        var navigated = false
        aliceVm.connectByCode(bobCode, "Snehuu") { navigated = true }
        advanceUntilIdle()

        assertFalse(navigated)
        assertFalse(aliceVm.isBusy.value)
        assertTrue("Expected Already connected to another user, events=$events", events.lastOrNull()?.contains("Already connected to another user") == true)

        // Generic permission denied (slot not locked by another active user)
        server.failNextBatchWith = FirebaseFirestoreException(
            "Denied",
            FirebaseFirestoreException.Code.PERMISSION_DENIED
        )
        server.seedCodeDoc(
            bobCode,
            mapOf(
                "code" to bobCode,
                "ownerUid" to bobUid,
                "ownerName" to "Snehuu",
                "activeOwnerCount" to 0L,
                "activeOwnerInitiatorUid" to null,
                "createdAt" to ts,
                "updatedAt" to ts
            )
        )
        aliceVm.connectByCode(bobCode, "Snehuu") { navigated = true }
        advanceUntilIdle()

        assertFalse(aliceVm.isBusy.value)
        assertTrue("Expected Firestore permission denied, events=$events", events.lastOrNull()?.contains("Firestore permission denied") == true)

        // Quota exceeded
        server.failNextBatchWith = FirebaseFirestoreException(
            "Quota exceeded",
            FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED
        )
        aliceVm.connectByCode(bobCode, "Snehuu") { navigated = true }
        advanceUntilIdle()

        assertFalse(aliceVm.isBusy.value)
        assertTrue("Expected Database quota exceeded, events=$events", events.lastOrNull()?.contains("Database quota exceeded") == true)
    }

    @Test
    fun `10 - Server-confirmed connect succeeds when batch commit times out client-side after landing`() = runTest(mainDispatcher) {
        val ts = Timestamp(Date(System.currentTimeMillis() - 10_000L))
        // Simulate: batch wrote to server right as client timeout fires (before delay finishes)
        val recoveryGateway = object : ConnectionFirestoreGateway by FakeConnectionGateway(server, { aliceUid }) {
            override suspend fun commitConnectBatch(
                connId: String,
                connPayload: Map<String, Any?>,
                code: String,
                codeUpdates: Map<String, Any?>
            ) {
                server.connections[connId] = mapOf(
                    "initiatorUid" to aliceUid,
                    "ownerUid" to bobUid,
                    "status" to "ACTIVE",
                    "memberUids" to listOf(aliceUid, bobUid),
                    "createdAt" to ts,
                    "updatedAt" to ts
                )
                server.codes[code] = server.codes[code]!!.toMutableMap().apply {
                    put("activeOwnerCount", 1L)
                    put("activeOwnerInitiatorUid", aliceUid)
                }
                delay(1_000L)
            }
        }
        val repo = CopuleConnectRepository(
            authProvider = { aliceUid },
            gateway = recoveryGateway,
            timeouts = FirestoreTimeouts(readTimeoutMs = 400L, writeTimeoutMs = 150L, profileSyncTimeoutMs = 300L)
        )
        val res = repo.connectByCode(
            rawCode = bobCode,
            nicknameInput = "Maaaa",
            myProfile = UserProfile(userId = aliceUid, displayName = "Alice", connectionCode = aliceCode),
            currentActiveSharingCount = 0
        )
        assertTrue("Expected server-confirmed success after client write timeout", res.isSuccess)
        assertEquals("${aliceUid}_${bobUid}", res.getOrNull())
    }
}

