package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.admin.SecureAdminSessionStore
import com.example.admin.SuperAdminAuthState
import com.example.admin.SuperAdminLoginDialog
import com.example.admin.SuperAdminPersistedSession
import com.example.admin.SuperAdminRoot
import com.example.admin.SuperAdminSection
import com.example.admin.SuperAdminViewModel
import com.example.data.PartnerConnection
import com.example.data.PartnerEvent
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.ui.screens.AccountAndSettingsScreen
import com.example.ui.screens.DeveloperSupportScreen
import com.example.ui.screens.MessagesScreen
import com.example.ui.screens.NudgeScreen
import com.example.ui.screens.RingPartnerScreen
import com.example.ui.theme.CopuleConnectTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SuperAdminUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleProfile(uid: String = "uid_a", uidNumber: Long = 100042L): UserProfile =
        UserProfile(
            id = uid,
            userId = uid,
            displayName = "Sandip",
            email = "sandip@example.com",
            connectionCode = "CC-123456",
            uidNumber = uidNumber,
            lovePoints = 120,
            lovePointsExpiresAtMillis = System.currentTimeMillis() + 86_400_000L
        )

    private fun sampleConnection(): PartnerConnection =
        PartnerConnection(
            id = "conn_1",
            ownerUid = "uid_a",
            ownerName = "Sandip",
            ownerCode = "CC-123456",
            initiatorUid = "uid_b",
            initiatorName = "Partner B",
            memberUids = listOf("uid_a", "uid_b"),
            status = "ACTIVE"
        )

    @Test
    fun accountScreen_startsWithCollapsedSections_showsNumericUidAndPaymentModal() {
        var clickedPayment = false
        composeRule.setContent {
            CopuleConnectTheme {
                AccountAndSettingsScreen(
                    myProfile = sampleProfile(),
                    connections = listOf(sampleConnection()),
                    userEmail = "sandip@example.com",
                    openRewardsByDefault = false,
                    onClaimStarter = {},
                    onClaimWelcome = {},
                    onClaimNewConnection = {},
                    onClaimConnectPartner = {},
                    onFeedback = {},
                    onSignOut = {},
                    onSubmitPaymentRequest = { _, _, _, _ -> clickedPayment = true }
                )
            }
        }

        // UID #100042 + Copy buttons visible (unmerged tree because parent surface is clickable)
        composeRule.onNodeWithTag("account_uid_value_text", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("account_uid_copy_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("account_email_copy_tile").performScrollTo().assertIsDisplayed()

        // Both Subscription and Free Rewards cards start collapsed
        assertEquals(0, composeRule.onAllNodesWithTag("request_tier_btn_Besic").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("claim_starter_btn").fetchSemanticsNodes().size)

        // Expand Subscription & open manual payment modal
        composeRule.onNodeWithTag("subscription_tab_btn").performScrollTo().performClick()
        composeRule.onNodeWithTag("request_tier_btn_Besic").performScrollTo().performClick()
        composeRule.onNodeWithTag("submit_payment_request_btn").assertIsDisplayed()
        composeRule.onNodeWithText("bKash").assertIsDisplayed()
        assertEquals(false, clickedPayment)
    }

    @Test
    fun ringPartnerScreen_rendersPersistentActionHistoryCard() {
        val profile = sampleProfile()
        val conn = sampleConnection()
        val partner = sampleProfile(uid = "uid_b", uidNumber = 100043L)
        val events = listOf(
            PartnerEvent(
                id = "ev_ring_1",
                connectionId = conn.id,
                senderId = profile.userId,
                senderName = "Sandip",
                targetUid = partner.userId,
                eventType = "RING_START",
                payloadText = "Audible + Vibrate Ring"
            )
        )

        composeRule.setContent {
            CopuleConnectTheme {
                RingPartnerScreen(
                    myProfile = profile,
                    activeConnection = conn,
                    partnerProfile = partner,
                    currentUserId = profile.userId,
                    isRinging = false,
                    cooldownSeconds = 0,
                    ringStatusMessage = null,
                    onTriggerRing = {},
                    onStopRing = {},
                    onOpenRewards = {},
                    eventHistory = events
                )
            }
        }
        composeRule.onNodeWithTag("ring_history_card").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun nudgeScreen_rendersPersistentActionHistoryCard() {
        val profile = sampleProfile()
        val conn = sampleConnection()
        val partner = sampleProfile(uid = "uid_b", uidNumber = 100043L)
        val events = listOf(
            PartnerEvent(
                id = "ev_nudge_1",
                connectionId = conn.id,
                senderId = profile.userId,
                senderName = "Sandip",
                targetUid = partner.userId,
                eventType = "NUDGE",
                payloadText = "Thinking of you"
            )
        )

        composeRule.setContent {
            CopuleConnectTheme {
                NudgeScreen(
                    myProfile = profile,
                    activeConnection = conn,
                    partnerProfile = partner,
                    currentUserId = profile.userId,
                    isBusy = false,
                    onSendNudge = {},
                    onOpenRewards = {},
                    eventHistory = events
                )
            }
        }
        composeRule.onNodeWithTag("nudge_history_card").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun messagesScreen_rendersWithImeSafeLayout() {
        val profile = sampleProfile()
        val conn = sampleConnection()
        val partner = sampleProfile(uid = "uid_b", uidNumber = 100043L)

        composeRule.setContent {
            CopuleConnectTheme {
                MessagesScreen(
                    myProfile = profile,
                    activeConnection = conn,
                    partnerProfile = partner,
                    messagesState = UiState.Success(emptyList()),
                    currentUserId = profile.userId,
                    onSendMessage = {},
                    onMarkMessagesRead = {},
                    onAddConnection = {},
                    onOpenRewards = {}
                )
            }
        }

        composeRule.onNodeWithTag("message_input").assertIsDisplayed()
        composeRule.onNodeWithTag("send_message_btn").assertIsDisplayed()
    }

    @Test
    fun superAdminLoginDialog_displaysLicenseKeyInputAndSubmitButton() {
        var submittedKey = ""
        composeRule.setContent {
            SuperAdminLoginDialog(
                visible = true,
                isBusy = false,
                errorText = null,
                onDismiss = {},
                onSubmit = { key -> submittedKey = key }
            )
        }
        composeRule.onNodeWithTag("super_admin_login_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("super_admin_license_key_input").assertIsDisplayed()
        composeRule.onNodeWithTag("super_admin_login_submit_btn").assertIsDisplayed()
        assertEquals("", submittedKey)
    }

    @Test
    fun developerSupportScreen_rendersVisibleSuperAdminLoginButtonAtBottom() {
        var clicked = false
        composeRule.setContent {
            CopuleConnectTheme {
                DeveloperSupportScreen(
                    onOpenUrl = {},
                    onFeedback = {},
                    onOpenSuperAdminLogin = { clicked = true }
                )
            }
        }
        composeRule.onNodeWithTag("developer_super_admin_login_btn")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertTrue(clicked)
    }

    @Test
    fun superAdminRoot_displaysRedGreenUidCenter_andLogoutReturnsToNormalMode() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = SecureAdminSessionStore(context)
        val vm = SuperAdminViewModel(
            appContext = context,
            repository = null,
            sessionStore = store,
            skipInitialServerVerification = true
        )
        val session = SuperAdminPersistedSession(
            sessionId = "sa_ui_1",
            adminUid = "uid_admin",
            keyAuthUsername = "root_admin",
            expiresAtMillis = System.currentTimeMillis() + 3_600_000L
        )
        vm.setTestSessionActive(session)

        composeRule.setContent {
            SuperAdminRoot(session = session, adminViewModel = vm)
        }
        composeRule.onNodeWithTag("red_green_uid_center_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("super_admin_logout_btn").performClick()

        assertTrue(vm.authState.value == SuperAdminAuthState.NormalMode)
    }

    @Test
    fun superAdminRoot_exposesAll24Sections_separateCoinButtons_andAlertCenter() {
        assertEquals(24, SuperAdminSection.entries.size)

        val context: Context = ApplicationProvider.getApplicationContext()
        val store = SecureAdminSessionStore(context)
        val vm = SuperAdminViewModel(
            appContext = context,
            repository = null,
            sessionStore = store,
            skipInitialServerVerification = true
        )
        val session = SuperAdminPersistedSession(
            sessionId = "sa_ui_24",
            adminUid = "uid_admin",
            keyAuthUsername = "root_admin",
            expiresAtMillis = System.currentTimeMillis() + 3_600_000L
        )
        vm.setTestSessionActive(session)

        composeRule.setContent {
            SuperAdminRoot(session = session, adminViewModel = vm)
        }
        composeRule.waitForIdle()

        // Navigate via top app bar Bell button to Admin Alerts Center (Section 7)
        composeRule.onNodeWithTag("super_admin_alerts_bell_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_test_fcm_btn").assertIsDisplayed()

        // Open drawer, scroll to and open Section 12 Coin Wallet Ledger -> verify separate Credit/Debit buttons
        composeRule.onNodeWithTag("super_admin_menu_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("super_admin_nav_${SuperAdminSection.COIN_WALLET.name}")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_credit_coins_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("admin_debit_coins_btn").assertIsDisplayed()
    }
}
