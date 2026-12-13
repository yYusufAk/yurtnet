package io.github.yyusufak.yurtnet.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HomePageParserTest {
    private fun fixture(name: String): String {
        val stream = checkNotNull(javaClass.getResourceAsStream("/fixtures/$name")) { "missing fixture $name" }
        return stream.use { String(it.readBytes(), Charsets.UTF_8) }
    }

    private fun loggedIn(name: String): PortalState.LoggedIn {
        val state = HomePageParser.parse(fixture(name))
        assertTrue("expected LoggedIn but was $state", state is PortalState.LoggedIn)
        return state as PortalState.LoggedIn
    }

    private fun List<QuotaPackage>.of(type: PackageType) = single { it.type == type }

    @Test
    fun parsesTurkishQuota() {
        val state = loggedIn("home_tr.html")
        assertEquals("AD SOYAD", state.fullName)
        assertEquals(2, state.quotas.size)

        val social = state.quotas.of(PackageType.SOCIAL_MEDIA)
        assertEquals(5120.0, social.totalMb, 0.0)
        assertEquals(5120.0, social.remainingMb, 0.0)
        assertEquals(LocalDate.of(2026, 12, 1), social.start)
        assertEquals(LocalDate.of(2026, 12, 31), social.end)
        assertEquals(1640725L, social.remainingTimeSec)

        val total = state.quotas.of(PackageType.TOTAL)
        assertEquals(32768.0, total.totalMb, 0.0)
        assertEquals(32333.23, total.remainingMb, 0.0)
        assertEquals(LocalDate.of(2026, 12, 1), total.start)
        assertEquals(LocalDate.of(2026, 12, 31), total.end)
        assertEquals(1640725L, total.remainingTimeSec)
    }

    @Test
    fun parsesEnglishQuota() {
        val state = loggedIn("home_en.html")
        assertEquals(2, state.quotas.size)

        val social = state.quotas.of(PackageType.SOCIAL_MEDIA)
        assertEquals(5120.0, social.totalMb, 0.0)
        assertEquals(5119.63, social.remainingMb, 0.0)
        assertEquals(LocalDate.of(2026, 12, 31), social.end)
        assertEquals(1866858L, social.remainingTimeSec)

        val total = state.quotas.of(PackageType.TOTAL)
        assertEquals(32768.0, total.totalMb, 0.0)
        assertEquals(24280.82, total.remainingMb, 0.0)
        assertEquals(LocalDate.of(2026, 12, 31), total.end)
        assertEquals(1866858L, total.remainingTimeSec)
    }

    @Test
    fun loginPageIsLoginRequired() {
        assertEquals(PortalState.LoginRequired, HomePageParser.parse(fixture("login_page.html")))
    }

    @Test
    fun garbageIsUnknown() {
        val state = HomePageParser.parse("<html><body>bakım</body></html>")
        assertTrue("expected Unknown but was $state", state is PortalState.Unknown)
    }

    @Test
    fun emptyInputIsUnknown() {
        assertTrue(HomePageParser.parse("") is PortalState.Unknown)
    }

    @Test
    fun quotaHeaderWithoutNumbersIsUnknown() {
        val html = """
            <html><body><span class="myinfo">AD SOYAD</span>
            <div id="mainPanel:kotaDisplay"><table>
              <tr><td><label>Paket Tipi:</label></td><td><span>Toplam</span></td></tr>
              <tr><td><label>Toplam Kota (MB):</label></td><td><label></label></td></tr>
            </table></div></body></html>
        """.trimIndent()
        val state = HomePageParser.parse(html)
        assertTrue("expected Unknown but was $state", state is PortalState.Unknown)
    }

    @Test
    fun quotaBlockWithoutPackagesIsUnknown() {
        val html = """<html><body><span class="myinfo">AD SOYAD</span><div id="mainPanel:kotaDisplay"></div></body></html>"""
        assertTrue(HomePageParser.parse(html) is PortalState.Unknown)
    }

    @Test
    fun changedFieldValueIsUnknown() {
        val broken = fixture("home_tr.html").replace("31.12.2026", "yarın")
        assertTrue(HomePageParser.parse(broken) is PortalState.Unknown)
    }

    @Test
    fun unknownPackageTypeIsKeptAsOtherAndTheKnownOnesStay() {
        val state = loggedIn("home_tr_unknown_package.html")
        assertEquals(3, state.quotas.size)
        assertEquals(32768.0, state.quotas.of(PackageType.TOTAL).totalMb, 0.0)
        assertEquals(5120.0, state.quotas.of(PackageType.SOCIAL_MEDIA).totalMb, 0.0)
        val other = state.quotas.of(PackageType.OTHER)
        assertEquals(2048.0, other.totalMb, 0.0)
        assertEquals(1500.5, other.remainingMb, 0.0)
    }

    @Test
    fun missingNameDoesNotBlankTheState() {
        val state = loggedIn("home_tr_no_name.html")
        assertEquals("", state.fullName)
        assertEquals(2, state.quotas.size)
    }

    @Test
    fun anUnreadablePackageIsSkippedWhileAnotherCanBeRead() {
        // Only the social package loses its end date: the total one is still shown.
        val html = fixture("home_tr.html").replaceFirst("31.12.2026", "yarın")
        val state = HomePageParser.parse(html) as PortalState.LoggedIn
        assertEquals(listOf(PackageType.TOTAL), state.quotas.map { it.type })
    }

    @Test
    fun homePageIsRecognisedEvenWhenItsQuotaIsNot() {
        assertTrue(HomePageParser.isHomePage(fixture("home_tr.html")))
        val broken = fixture("home_tr.html").replace("31.12.2026", "yarın")
        assertTrue(HomePageParser.parse(broken) is PortalState.Unknown)
        assertTrue(HomePageParser.isHomePage(broken))
        assertFalse(HomePageParser.isHomePage(fixture("login_page.html")))
        assertFalse(HomePageParser.isHomePage(""))
    }
}
