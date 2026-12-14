package io.github.yyusufak.yurtnet.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceLimitParserTest {
    private fun fixture(name: String): String {
        val stream = checkNotNull(javaClass.getResourceAsStream("/fixtures/$name")) { "missing fixture $name" }
        return stream.use { String(it.readBytes(), Charsets.UTF_8) }
    }

    @Test
    fun parsesSessionsAndMessage() {
        val page = DeviceLimitParser.parse(fixture("device_limit.html"))

        assertNotNull(page)
        assertEquals(listOf(ActiveSession("13-12-2026 01:06:24", "02-00-00-00-00-01")), page!!.sessions)
        assertTrue(page.message, page.message.startsWith("Giriş Başarısız: Maksimum giriş sayısına ulaştınız."))
        assertTrue(page.message, page.message.contains("Bir önceki oturumunuzu kapatmanız gerekmektedir."))
    }

    @Test
    fun otherPagesAreNotDeviceLimit() {
        assertNull(DeviceLimitParser.parse(fixture("home_tr.html")))
        assertNull(DeviceLimitParser.parse(fixture("login_page.html")))
        assertNull(DeviceLimitParser.parse("<html><body>başka bir site</body></html>"))
    }

    @Test
    fun severalRowsAreAllListed() {
        val html = fixture("device_limit.html")
        val row = Regex("<tr data-ri=\"0\".*?</tr>", RegexOption.DOT_MATCHES_ALL).find(html)!!.value
        val second = row.replace("data-ri=\"0\"", "data-ri=\"1\"").replace("02-00-00-00-00-01", "02-00-00-00-00-02")
            .replace("j_idt20:0:", "j_idt20:1:")
        val page = DeviceLimitParser.parse(html.replace(row, row + second))

        assertEquals(listOf("02-00-00-00-00-01", "02-00-00-00-00-02"), page!!.sessions.map { it.mac })
    }

    @Test
    fun aLoggedOutWebSessionSeeingTheLimitPageIsJustNotLoggedIn() {
        // The limit is learned from a login answer; a plain state read of that page means "not logged in".
        assertEquals(PortalState.LoginRequired, HomePageParser.parse(fixture("device_limit.html")))
        assertEquals(PortalState.LoginRequired, HomePageParser.parse("<html><body>yeni</body></html>", "/maksimumCihazHakkiDolu.html"))
    }

    @Test
    fun detectWorksByStructureAndByUrlAlone() {
        assertEquals(oneSession, DeviceLimitParser.detect(fixture("device_limit.html"), "/")!!.sessions)
        assertEquals(
            DeviceLimitPage("", emptyList()),
            DeviceLimitParser.detect("<html><body>yeni tasarım</body></html>", "/maksimumCihazHakkiDolu.html"),
        )
        assertNull(DeviceLimitParser.detect(fixture("home_tr.html"), "/"))
        assertNull(DeviceLimitParser.detect("<html><body>x</body></html>", null))
    }

    @Test
    fun macsAreComparedWithoutSeparatorsOrCase() {
        assertTrue(DeviceLimitParser.sameMac("02-00-00-00-00-01", "02:00:00:00:00:01"))
        assertTrue(DeviceLimitParser.sameMac("AA-BB-CC-DD-EE-FF", "aa-bb-cc-dd-ee-ff"))
        assertTrue(!DeviceLimitParser.sameMac("02-00-00-00-00-01", "02-00-00-00-00-02"))
        assertTrue(!DeviceLimitParser.sameMac("", ""))
    }

    @Test
    fun macLessRowsMatchByStartTimeDespiteNbspAndSpaces() {
        val listedRaw = ActiveSession("13-12-2026  01:06:24 ", "")
        val confirmedClean = ActiveSession("13-12-2026 01:06:24", "")
        assertTrue(DeviceLimitParser.sameSession(listedRaw, confirmedClean))
        assertTrue(!DeviceLimitParser.sameSession(listedRaw, ActiveSession("13-12-2026 01:06:25", "")))
        assertTrue(!DeviceLimitParser.sameSession(ActiveSession(" ", ""), ActiveSession(" ", "")))
    }

    private val oneSession = listOf(ActiveSession("13-12-2026 01:06:24", "02-00-00-00-00-01"))

    @Test
    fun urlOfAnotherPageDoesNotMatter() {
        assertTrue(HomePageParser.parse(fixture("home_tr.html"), "/") is PortalState.LoggedIn)
        assertEquals(PortalState.LoginRequired, HomePageParser.parse(fixture("login_page.html"), "/login.html"))
    }
}
