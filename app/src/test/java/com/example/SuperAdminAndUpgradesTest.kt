package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.admin.SecureAdminSessionStore
import com.example.admin.SuperAdminAuthState
import com.example.admin.SuperAdminPersistedSession
import com.example.admin.SuperAdminViewModel
import com.example.data.AppBannerRecord
import com.example.data.ApplicationSettingsConfig
import com.example.data.DailyTaskReward
import com.example.data.LocalRewardsStore
import com.example.data.SupportTicketRecord
import com.example.data.WalletState
import com.example.update.AppUpdateManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.json.JSONObject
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
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SuperAdminAndUpgradesTest {

    @get:Rule
    val globalTimeout: Timeout = Timeout(45, TimeUnit.SECONDS)

    private lateinit var context: Context
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun secureAdminSessionStore_savesLoadsAndClearsCleanly() {
        val store = SecureAdminSessionStore(context)
        store.clearSession()
        assertNull(store.loadSession())

        val expected = SuperAdminPersistedSession(
            sessionId = "sa_test_session_1",
            sessionToken = "tok_secret_1234567890",
            adminUid = "firebase_admin_uid_1",
            keyAuthUsername = "sandip_super",
            expiresAtMillis = System.currentTimeMillis() + 3_600_000L
        )
        store.saveSession(expected)

        val restored = store.loadSession()
        assertNotNull(restored)
        assertEquals(expected.sessionId, restored?.sessionId)
        assertEquals(expected.sessionToken, restored?.sessionToken)
        assertEquals(expected.adminUid, restored?.adminUid)
        assertEquals(expected.keyAuthUsername, restored?.keyAuthUsername)
        assertEquals(expected.expiresAtMillis, restored?.expiresAtMillis)

        store.clearSession()
        assertNull(store.loadSession())
    }

    @Test
    fun superAdminViewModel_recoversToNormalModeWhenNoValidServerSessionAndLogsOutCleanly() = runTest {
        val store = SecureAdminSessionStore(context)
        store.clearSession()

        // Even with skipInitialServerVerification = false and null repo, verifyPersistedSessionOnLaunch clears invalid/missing state
        val vm = SuperAdminViewModel(
            appContext = context,
            repository = null,
            sessionStore = store,
            skipInitialServerVerification = false
        )
        advanceUntilIdle()
        assertEquals(SuperAdminAuthState.NormalMode, vm.authState.value)

        // Simulate verified Super Admin session active
        val activeSession = SuperAdminPersistedSession(
            sessionId = "sa_live_999",
            adminUid = "uid_admin_999",
            keyAuthUsername = "root_op",
            expiresAtMillis = System.currentTimeMillis() + 3_600_000L
        )
        store.saveSession(activeSession)
        vm.setTestSessionActive(activeSession)
        assertTrue(vm.authState.value is SuperAdminAuthState.SuperAdminActive)

        val reportJson = vm.buildSummaryJsonReport()
        val parsed = JSONObject(reportJson)
        assertTrue(parsed.has("totalUsers"))
        assertTrue(parsed.has("activeConnections"))
        assertTrue(parsed.has("recentAuditLogs"))

        // Explicit logout clears persisted session and returns cleanly to NormalMode
        vm.logoutSuperAdmin()
        advanceUntilIdle()
        assertEquals(SuperAdminAuthState.NormalMode, vm.authState.value)
        assertNull(store.loadSession())
    }

    @Test
    fun localRewardsStore_preventsDoubleClaimAndRespectsAuthoritativeServerWallet() = runTest {
        val store = LocalRewardsStore.get(context, "test_uid_wallet_${System.nanoTime()}")

        val firstStarter = store.claimMilestone("starterClaimed", 30, "Starter pack already claimed.")
        assertTrue(firstStarter.isSuccess)
        val duplicateStarter = store.claimMilestone("starterClaimed", 30, "Starter pack already claimed.")
        assertTrue(duplicateStarter.isFailure)

        // Daily File Manager task requires 300s before claiming
        val tooEarly = store.claimDailyTask(DailyTaskReward.FILE_MANAGER)
        assertTrue(tooEarly.isFailure)

        store.incrementCounters(fileDeltaSec = 305)
        val claimed = store.claimDailyTask(DailyTaskReward.FILE_MANAGER)
        assertTrue(claimed.isSuccess)
        val duplicateDaily = store.claimDailyTask(DailyTaskReward.FILE_MANAGER)
        assertTrue(duplicateDaily.isFailure)

        // Server wallet sync updates balance authoritatively
        val remoteWallet = WalletState(
            id = "test_uid",
            userId = "test_uid",
            balance = 450,
            lovePointsExpiresAtMillis = System.currentTimeMillis() + 86_400_000L,
            starterClaimed = true,
            welcomeBonusClaimed = true,
            dailyResetDay = LocalRewardsStore.todayKey(),
            dailyFileManagerSeconds = 305,
            dailyFileManagerClaimed = true
        )
        store.syncFromRemoteWallet(remoteWallet)
        assertEquals(450, store.state.value.lovePoints)
        assertTrue(store.state.value.welcomeBonusClaimed)
        assertTrue(store.isServerWalletMigrated())
    }

    @Test
    fun updateVersionComparator_allowsLocalVersionsNewerThanOrEqualToRemote() {
        val (cmpEqual, _) = AppUpdateManager.compareRemoteVersion(BuildConfig.VERSION_NAME)
        assertEquals(0, cmpEqual)

        val (cmpOlderRemote, _) = AppUpdateManager.compareRemoteVersion("1.0.0")
        assertTrue(cmpOlderRemote <= 0)

        val (cmpNewerRemote, _) = AppUpdateManager.compareRemoteVersion("99.0.0")
        assertTrue(cmpNewerRemote > 0)
        assertFalse(cmpOlderRemote > 0)
    }

    @Test
    fun updateVersionPolicy_respectsFirestoreMandatoryAndOptionalFlagsAndGithubFallback() {
        val upToDateSettings = ApplicationSettingsConfig(
            minSupportedVersion = "1.0.0",
            recommendedVersion = BuildConfig.VERSION_NAME,
            latestVersion = BuildConfig.VERSION_NAME,
            mandatoryUpdate = false
        )
        assertNull(AppUpdateManager.evaluateVersionPolicy(upToDateSettings, null))

        val optionalSettings = ApplicationSettingsConfig(
            minSupportedVersion = "1.0.0",
            recommendedVersion = "99.1.0",
            latestVersion = "99.1.0",
            mandatoryUpdate = false,
            releaseNotes = "Performance polish"
        )
        val optionalRes = AppUpdateManager.evaluateVersionPolicy(optionalSettings, null)
        assertNotNull(optionalRes)
        assertFalse(optionalRes!!.second)
        assertTrue(optionalRes.third.contains("v99.1.0"))
        assertTrue(optionalRes.third.contains("Performance polish"))

        val mandatorySettings = optionalSettings.copy(mandatoryUpdate = true)
        val mandatoryRes = AppUpdateManager.evaluateVersionPolicy(mandatorySettings, null)
        assertNotNull(mandatoryRes)
        assertTrue(mandatoryRes!!.second)

        val githubFallback = AppUpdateManager.evaluateVersionPolicy(null, "v99.2.0")
        assertNotNull(githubFallback)
        assertTrue(githubFallback!!.second)
        assertTrue(githubFallback.third.startsWith("v99.2.0|"))
    }

    @Test
    fun bannerAndSupportTicketHelpers_enforceScheduleAnd24hExpiry() {
        val now = 1_750_000_000_000L
        val activeBanner = AppBannerRecord(id = "b1", title = "Promo", active = true, startsAtMillis = now - 10_000L, expiresAtMillis = now + 60_000L)
        assertTrue(activeBanner.isCurrentlyVisible(now))
        assertFalse(activeBanner.copy(active = false).isCurrentlyVisible(now))
        assertFalse(activeBanner.copy(startsAtMillis = now + 5_000L).isCurrentlyVisible(now))
        assertFalse(activeBanner.copy(expiresAtMillis = now - 5_000L).isCurrentlyVisible(now))

        val openTicket = SupportTicketRecord(id = "t1", status = "OPEN", expiresAtMillis = 0L)
        assertFalse(openTicket.isExpiredClosed(now))
        val closedTicket = SupportTicketRecord(id = "t2", status = "CLOSED", expiresAtMillis = 0L)
        assertTrue(closedTicket.isExpiredClosed(now))
        val resolvedNotExpired = SupportTicketRecord(id = "t3", status = "RESOLVED", expiresAtMillis = now + 10_000L)
        assertFalse(resolvedNotExpired.isExpiredClosed(now))
        val resolvedExpired = SupportTicketRecord(id = "t4", status = "RESOLVED", expiresAtMillis = now - 1_000L)
        assertTrue(resolvedExpired.isExpiredClosed(now))
    }
}
