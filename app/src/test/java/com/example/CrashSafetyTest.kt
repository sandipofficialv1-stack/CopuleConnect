package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.UserManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.ConnectionFirestoreGateway
import com.example.data.CopuleConnectRepository
import com.example.data.PartnerConnection
import com.example.data.RemoteSnapshotData
import com.example.data.SharedFileEntry
import com.example.data.UserProfile
import com.example.device.BootAndRestartReceiver
import com.example.device.DeviceTelemetryCollector
import com.example.ui.components.PremiumHeroBannerCard
import com.example.ui.theme.CopuleConnectTheme
import com.example.ui.viewmodel.AuthUserSession
import com.example.ui.viewmodel.CopuleConnectViewModel
import com.example.ui.viewmodel.FileViewerState
import com.example.update.AppUpdateManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

private class StubGateway : ConnectionFirestoreGateway {
    override suspend fun getUserDoc(uid: String) = RemoteSnapshotData(uid, false)
    override suspend fun commitEnsureProfileBatch(
        uid: String,
        userPayload: Map<String, Any?>?,
        code: String,
        codePayload: Map<String, Any?>?
    ) = Unit
    override suspend fun queryOwnedActiveConnections(uid: String): List<RemoteSnapshotData> = emptyList()
    override suspend fun deleteLegacyTelemetryDoc(uid: String, category: String) = Unit
    override suspend fun getConnectionCodeDoc(code: String, fromServer: Boolean) = RemoteSnapshotData(code, false)
    override suspend fun getConnectionDoc(connId: String, fromServer: Boolean) = RemoteSnapshotData(connId, false)
    override suspend fun commitConnectBatch(
        connId: String,
        connPayload: Map<String, Any?>,
        code: String,
        codeUpdates: Map<String, Any?>
    ) = Unit
    override suspend fun commitSetConnectionStatusBatch(
        connId: String,
        connUpdates: Map<String, Any?>,
        code: String?,
        codeUpdates: Map<String, Any?>?
    ) = Unit
    override suspend fun updateConnectionCodeOwnerStatus(
        code: String,
        uid: String,
        activeOwnerCount: Int,
        activeInitiatorUid: String?
    ): Boolean = false
    override suspend fun hasConnectionOnServer(uid: String, requireActive: Boolean): Boolean = false
    override fun observeUserProfile(uid: String): Flow<UserProfile?> = flowOf(null)
    override fun observeConnections(uid: String): Flow<List<PartnerConnection>> = flowOf(emptyList())
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CrashSafetyTest {

    @get:Rule
    val globalTimeout: Timeout = Timeout(25, TimeUnit.SECONDS)

    private lateinit var context: Context
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `boot receiver handles locked user and standard broadcasts without crashing`() {
        val receiver = BootAndRestartReceiver()
        val um = context.getSystemService(Context.USER_SERVICE) as UserManager
        Shadows.shadowOf(um).setUserUnlocked(false)

        receiver.onReceive(context, Intent(Intent.ACTION_LOCKED_BOOT_COMPLETED))
        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        receiver.onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        receiver.onReceive(context, Intent())
    }

    @Test
    fun `repository observation flows emit safe fallbacks when unauthenticated or uid mismatches`() = runTest(testDispatcher) {
        val repo = CopuleConnectRepository(
            authProvider = { null },
            gateway = StubGateway()
        )

        assertNull(repo.observeUserProfile("u1").first())
        assertTrue(repo.observeConnections("u1").first().isEmpty())
        assertTrue(repo.observeRelayPackets("c1", "u1").first().isEmpty())
        assertTrue(repo.observeMessages("c1", "u1").first().isEmpty())
        assertTrue(repo.observeEvents("c1", "u1").first().isEmpty())
        assertNull(repo.observeFileTransfer("c1", "t1").first())
        assertTrue(repo.observePendingIncomingFileTransfers("c1", "u1").first().isEmpty())

        val mismatchRepo = CopuleConnectRepository(
            authProvider = { "u_other" },
            gateway = StubGateway()
        )
        assertNull(mismatchRepo.observeUserProfile("u1").first())
        assertTrue(mismatchRepo.observeConnections("u1").first().isEmpty())
        assertTrue(mismatchRepo.observeRelayPackets("c1", "u1").first().isEmpty())
        assertTrue(mismatchRepo.observeMessages("c1", "u1").first().isEmpty())
        assertTrue(mismatchRepo.observeEvents("c1", "u1").first().isEmpty())
    }

    @Test
    fun `telemetry collector file bounds, cache sanitization, and system queries never throw`() {
        val collector = DeviceTelemetryCollector(context)

        val oversisedFile = File(context.cacheDir, "too_big.bin").apply {
            writeBytes(ByteArray(2048))
        }
        val rejectResult = collector.readFileChunksBase64(oversisedFile.absolutePath, maxBytes = 1024L)
        assertTrue(rejectResult.isFailure)
        oversisedFile.delete()

        val missingResult = collector.readFileChunksBase64("/nonexistent/path/missing.bin")
        assertTrue(missingResult.isFailure)

        val cached = collector.writePartnerCacheFile(
            fileId = "../../escape/attempt",
            fileName = "../bad:name?.pdf",
            chunksBase64 = listOf("SGVsbG8=")
        )
        assertTrue(cached.canonicalPath.startsWith(File(context.cacheDir, "partner_files").canonicalPath))
        assertEquals("Hello", cached.readText())
        assertNotNull(collector.findCachedPartnerFile("../../escape/attempt", "../bad:name?.pdf"))

        assertTrue(collector.collectBatteryPercent() in 0..100)
        assertNotNull(collector.collectNetworkStatus())
        assertNotNull(collector.collectPermissionsMap())
        assertNotNull(collector.collectInstalledApps())
        assertNotNull(collector.inspectPickedUri(Uri.parse("content://example.provider/doc.pdf")))
    }

    @Test
    fun `update version parser handles BOM and connectivity check never throws`() {
        val same = AppUpdateManager.compareRemoteVersion("\uFEFF v${BuildConfig.VERSION_NAME} ")
        assertEquals(0, same.first)

        val newer = AppUpdateManager.compareRemoteVersion("99.0.0")
        assertTrue(newer.first > 0)

        AppUpdateManager.isNetworkConnected(context)
        AppUpdateManager.canInstallUnknownApps(context)
    }

    @Test
    fun `viewModel openPartnerFile sets error state gracefully without crashing`() = runTest(testDispatcher) {
        val noConnRepo = CopuleConnectRepository(
            authProvider = { "uid_a" },
            gateway = StubGateway()
        )
        val idleVm = CopuleConnectViewModel(
            repository = noConnRepo,
            authSession = AuthUserSession(uid = "uid_a", displayName = "Alice", email = "a@example.com"),
            appContext = context,
            startBackgroundService = false,
            ioDispatcher = testDispatcher
        )
        idleVm.openPartnerFile(
            SharedFileEntry(
                id = "f1",
                name = "missing.pdf",
                pathOrUri = "",
                mimeType = "application/pdf"
            )
        )
        advanceUntilIdle()
        assertTrue(idleVm.fileViewerState.value is FileViewerState.Idle)

        val activeGateway = object : ConnectionFirestoreGateway by StubGateway() {
            override fun observeConnections(uid: String): Flow<List<PartnerConnection>> = flowOf(
                listOf(
                    PartnerConnection(
                        id = "uid_a_uid_b",
                        initiatorUid = "uid_a",
                        ownerUid = "uid_b",
                        memberUids = listOf("uid_a", "uid_b"),
                        status = "ACTIVE"
                    )
                )
            )
        }
        val repoWithConn = CopuleConnectRepository(
            authProvider = { "uid_a" },
            gateway = activeGateway
        )
        val vm = CopuleConnectViewModel(
            repository = repoWithConn,
            authSession = AuthUserSession(uid = "uid_a", displayName = "Alice", email = "a@example.com"),
            appContext = context,
            startBackgroundService = false,
            ioDispatcher = testDispatcher
        )
        advanceUntilIdle()

        vm.openPartnerFile(
            SharedFileEntry(
                id = "f2",
                name = "huge.pdf",
                pathOrUri = "",
                mimeType = "application/pdf",
                sizeBytes = 6_000_000L
            )
        )
        advanceUntilIdle()

        val state = vm.fileViewerState.value
        assertTrue(state is FileViewerState.Error)
        assertFalse(vm.isBusy.value)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ComposeCrashSafetyTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `premium hero banner card handles zero-size layout without radialGradient crash`() {
        composeRule.setContent {
            CopuleConnectTheme {
                Box(modifier = Modifier.size(0.dp)) {
                    PremiumHeroBannerCard {
                        Text("Zero box")
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }
}
