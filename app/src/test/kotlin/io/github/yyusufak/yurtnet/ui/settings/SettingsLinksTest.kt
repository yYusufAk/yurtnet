package io.github.yyusufak.yurtnet.ui.settings

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLinksTest {
    @Test fun portalShortcutsAreHttpsOnTheGsbPortal() {
        for (url in listOf(SettingsLinks.FORGOT_PASSWORD, SettingsLinks.CHANGE_PASSWORD)) {
            val parsed = url.toHttpUrl()
            assertTrue(parsed.isHttps)
            assertEquals("wifi.gsb.gov.tr", parsed.host)
        }
        assertEquals("/forgetPasswordEdevlet.html", SettingsLinks.FORGOT_PASSWORD.toHttpUrl().encodedPath)
        assertEquals("/", SettingsLinks.CHANGE_PASSWORD.toHttpUrl().encodedPath)
    }

    @Test fun githubLinkPointsAtTheProjectRepo() {
        assertEquals("https://github.com/yYusufAk/yurtnet", SettingsLinks.GITHUB)
    }

    @Test fun dnsHostIsAdGuard() {
        assertEquals("dns.adguard-dns.com", SettingsLinks.ADGUARD_DNS_HOST)
    }

    @Test fun languageTagsMapAndUnknownMeansSystem() {
        assertEquals(AppLanguage.TURKISH, AppLanguage.fromTag("tr"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("en"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag("de"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(""))
    }
}
