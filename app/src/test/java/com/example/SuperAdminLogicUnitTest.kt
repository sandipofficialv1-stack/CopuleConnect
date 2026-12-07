package com.example

import com.example.admin.SuperAdminSection
import com.example.data.AppBannerRecord
import com.example.data.ApplicationSettingsConfig
import com.example.data.SupportTicketRecord
import com.example.update.AppUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SuperAdminLogicUnitTest {

    @Test
    fun all24SuperAdminSections_areRegisteredAndUnique() {
        assertEquals(24, SuperAdminSection.entries.size)
        assertEquals(24, SuperAdminSection.entries.map { it.name }.toSet().size)
    }

    @Test
    fun versionComparisonAndOtaPolicy_workAcrossFirestoreAndGithubFallback() {
        assertEquals(0, AppUpdateManager.compareRemoteVersion(BuildConfig.VERSION_NAME).first)
        assertTrue(AppUpdateManager.compareRemoteVersion("1.0.0").first <= 0)
        assertTrue(AppUpdateManager.compareRemoteVersion("99.0.0").first > 0)

        val upToDate = ApplicationSettingsConfig(
            minSupportedVersion = "1.0.0",
            recommendedVersion = BuildConfig.VERSION_NAME,
            latestVersion = BuildConfig.VERSION_NAME,
            mandatoryUpdate = false
        )
        assertNull(AppUpdateManager.evaluateVersionPolicy(upToDate, null))

        val optional = ApplicationSettingsConfig(
            minSupportedVersion = "1.0.0",
            recommendedVersion = "99.1.0",
            latestVersion = "99.1.0",
            mandatoryUpdate = false,
            releaseNotes = "OTA polish"
        )
        val optionalRes = AppUpdateManager.evaluateVersionPolicy(optional, null)
        assertNotNull(optionalRes)
        assertFalse(optionalRes!!.second)
        assertTrue(optionalRes.third.contains("v99.1.0"))
        assertTrue(optionalRes.third.contains("OTA polish"))

        val mandatory = optional.copy(mandatoryUpdate = true)
        assertTrue(AppUpdateManager.evaluateVersionPolicy(mandatory, null)!!.second)

        val githubOnly = AppUpdateManager.evaluateVersionPolicy(null, "v99.4.0")
        assertNotNull(githubOnly)
        assertTrue(githubOnly!!.second)
        assertTrue(githubOnly.third.startsWith("v99.4.0|"))
    }

    @Test
    fun githubBlobUrls_convertToRawWithoutBreakingReleasesUrls() {
        assertEquals(
            "https://raw.githubusercontent.com/owner/repo/main/version.txt",
            AppUpdateManager.toRawGithubUrl("https://github.com/owner/repo/blob/main/version.txt")
        )
        val releaseUrl = "https://github.com/owner/repo/releases/download/v1.5.0/app.apk"
        assertEquals(releaseUrl, AppUpdateManager.toRawGithubUrl(releaseUrl))
    }

    @Test
    fun bannersAndSupportTickets_enforceScheduleAnd24hLifecycle() {
        val now = 1_750_000_000_000L
        val banner = AppBannerRecord(
            id = "b1",
            title = "Festive",
            active = true,
            startsAtMillis = now - 5_000L,
            expiresAtMillis = now + 5_000L
        )
        assertTrue(banner.isCurrentlyVisible(now))
        assertFalse(banner.copy(active = false).isCurrentlyVisible(now))
        assertFalse(banner.copy(startsAtMillis = now + 1_000L).isCurrentlyVisible(now))
        assertFalse(banner.copy(expiresAtMillis = now - 1_000L).isCurrentlyVisible(now))

        assertFalse(SupportTicketRecord(status = "OPEN").isExpiredClosed(now))
        assertTrue(SupportTicketRecord(status = "CLOSED").isExpiredClosed(now))
        assertFalse(SupportTicketRecord(status = "RESOLVED", expiresAtMillis = now + 10_000L).isExpiredClosed(now))
        assertTrue(SupportTicketRecord(status = "RESOLVED", expiresAtMillis = now - 1_000L).isExpiredClosed(now))
    }

    @Test
    fun sparkDirectGateway_keepsAuthoritativeMasterUidAnd12hTtl() {
        assertEquals(
            "QdWOPI7DOtR8ZHfv59Ws289MJFx1",
            com.example.admin.SparkDirectSuperAdminGateway.MASTER_SUPER_ADMIN_UID
        )
        assertEquals(
            12L * 60L * 60L * 1000L,
            com.example.admin.SparkDirectSuperAdminGateway.SESSION_TTL_MS
        )
    }
}
