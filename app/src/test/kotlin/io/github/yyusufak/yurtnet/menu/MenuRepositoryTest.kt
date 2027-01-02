package io.github.yyusufak.yurtnet.menu

import io.github.yyusufak.yurtnet.data.MemoryDataStore
import io.github.yyusufak.yurtnet.data.MenuSettings
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MenuRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private val dec = YearMonth.of(2026, 12)
    private var day = LocalDate.of(2026, 12, 13)
    private var hour = 10
    private val bundledFiles = HashMap<String, String>()
    private lateinit var cacheDir: File
    private lateinit var settings: MenuSettings

    @Before fun start() {
        server.start()
        cacheDir = File(tmp.root, "menus")
        settings = MenuSettings(MemoryDataStore())
    }

    @After fun stop() = server.shutdown()

    private fun repo(httpsOnly: Boolean = false, host: String = server.hostName) = MenuRepository(
        dir = cacheDir,
        bundled = { bundledFiles[it] },
        http = OkHttpClient(),
        memory = settings,
        now = { day.atTime(hour, 0) },
        baseUrl = server.url("/menus/"),
        allowedHost = host,
        httpsOnly = httpsOnly,
    )

    private fun menuJson(city: String = "ankara", month: String = "2026-12", updated: String = "2026-12-11", dinner: String = "Mercimek Çorbası") =
        """{"city":"$city","month":"$month","updated":"$updated","days":{"${month}-13":{"dinner":["$dinner"]}}}"""

    private fun index(vararg entries: String) = """{"cities":{${entries.joinToString(",")}}}"""

    private val indexAnkaraDec = index(""""ankara":["2026-12"]""")

    private fun enqueueFull(body: String = menuJson(), etag: String? = "\"v1\"") {
        server.enqueue(MockResponse().setBody(indexAnkaraDec))
        server.enqueue(MockResponse().setBody(body).apply { if (etag != null) setHeader("ETag", etag) })
    }

    @Test fun nothingOnThePhoneGivesNull() = runTest {
        assertNull(repo().local("ankara", dec))
        assertEquals(0, server.requestCount)
    }

    @Test fun downloadIsCachedAndServedWithoutNetwork() = runTest {
        enqueueFull()
        val r = repo()
        assertTrue(r.refresh("ankara", dec))
        val menu = r.local("ankara", dec)!!
        assertEquals("Mercimek Çorbası", menu.days.getValue(LocalDate.of(2026, 12, 13)).dinner!!.items[0][0])
        assertTrue(File(cacheDir, "2026-12/ankara.json").isFile)
        assertEquals(listOf("ankara.json"), File(cacheDir, "2026-12").list()!!.toList()) // no temp file left
        // A new instance (a restart) reads the same file.
        assertNotNull(repo().local("ankara", dec))
        // Requests: public GitHub paths, fixed User-Agent, nothing else.
        val first = server.takeRequest()
        assertEquals("/menus/index.json", first.path)
        assertEquals("YurtNet", first.getHeader("User-Agent"))
        assertNull(first.getHeader("Cookie"))
        assertNull(first.getHeader("Authorization"))
        assertEquals("/menus/2026-12/ankara.json", server.takeRequest().path)
    }

    @Test fun atMostOneDownloadPerDayAndConditionalNextDay() = runTest {
        enqueueFull()
        val r = repo()
        assertTrue(r.refresh("ankara", dec))
        assertEquals(2, server.requestCount)
        assertFalse(r.refresh("ankara", dec)) // same day: no request at all
        assertEquals(2, server.requestCount)

        day = day.plusDays(1)
        server.enqueue(MockResponse().setBody(indexAnkaraDec))
        server.enqueue(MockResponse().setResponseCode(304))
        assertFalse(r.refresh("ankara", dec))
        assertEquals(4, server.requestCount)
        server.takeRequest(); server.takeRequest(); server.takeRequest()
        assertEquals("\"v1\"", server.takeRequest().getHeader("If-None-Match"))
        assertNotNull(r.local("ankara", dec)) // the cache survived the 304
        assertFalse(r.refresh("ankara", dec)) // and the 304 counts as today's answer
        assertEquals(4, server.requestCount)
    }

    @Test fun otherMonthsHaveTheirOwnDayAndShareTheDaysIndex() = runTest {
        server.enqueue(MockResponse().setBody(index(""""ankara":["2026-12","2027-01"]""")))
        server.enqueue(MockResponse().setBody(menuJson()))
        server.enqueue(MockResponse().setBody(menuJson(month = "2027-01")))
        val r = repo()
        assertTrue(r.refresh("ankara", dec))
        assertTrue(r.refresh("ankara", YearMonth.of(2027, 1)))
        // index.json once for both months, then one file each
        assertEquals(3, server.requestCount)
        assertEquals(listOf("/menus/index.json", "/menus/2026-12/ankara.json", "/menus/2027-01/ankara.json"), List(3) { server.takeRequest().path })
        // The next day the index is asked for again.
        day = day.plusDays(1)
        server.enqueue(MockResponse().setResponseCode(404))
        assertFalse(r.refresh("ankara", dec))
        assertEquals(4, server.requestCount)
    }

    @Test fun missingRepositoryIsSilentAndRememberedForTheDay() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("404: Not Found"))
        val r = repo()
        assertFalse(r.refresh("ankara", dec))
        assertNull(r.local("ankara", dec))
        assertFalse(r.refresh("ankara", dec))
        assertEquals(1, server.requestCount)
    }

    @Test fun monthNotInIndexDownloadsNothing() = runTest {
        server.enqueue(MockResponse().setBody(index(""""izmir":["2026-12"]""")))
        assertFalse(repo().refresh("ankara", dec))
        assertEquals(1, server.requestCount)
    }

    @Test fun file404IsSilent() = runTest {
        server.enqueue(MockResponse().setBody(indexAnkaraDec))
        server.enqueue(MockResponse().setResponseCode(404))
        assertFalse(repo().refresh("ankara", dec))
        assertNull(repo().local("ankara", dec))
    }

    @Test fun networkErrorIsSilentAndRetriedLater() = runTest {
        server.shutdown()
        val r = repo()
        assertFalse(r.refresh("ankara", dec))
        // Not remembered: a failed attempt is no download.
        assertNull(settings.lastFetch("ankara", dec))
    }

    @Test fun serverErrorIsSilentAndNotRemembered() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        assertFalse(repo().refresh("ankara", dec))
        assertNull(settings.lastFetch("ankara", dec))
    }

    @Test fun loginPageInsteadOfJsonIsNotCachedNorRemembered() = runTest {
        server.enqueue(MockResponse().setBody("<html>Giriş yapın</html>"))
        assertFalse(repo().refresh("ankara", dec))
        assertNull(settings.lastFetch("ankara", dec))

        server.enqueue(MockResponse().setBody(indexAnkaraDec))
        server.enqueue(MockResponse().setBody("<html>Giriş yapın</html>"))
        assertFalse(repo().refresh("ankara", dec))
        assertNull(repo().local("ankara", dec))
        assertFalse(File(cacheDir, "2026-12/ankara.json").exists())
    }

    @Test fun fileForAnotherCityOrMonthIsNotCached() = runTest {
        enqueueFull(body = menuJson(city = "izmir"))
        assertFalse(repo().refresh("ankara", dec))
        assertFalse(File(cacheDir, "2026-12/ankara.json").exists())

        day = day.plusDays(1)
        enqueueFull(body = menuJson(month = "2026-11"))
        assertFalse(repo().refresh("ankara", dec))
        assertNull(repo().local("ankara", dec))
    }

    @Test fun oversizedBodyIsRefused() = runTest {
        server.enqueue(MockResponse().setBody(indexAnkaraDec))
        server.enqueue(MockResponse().setBody(menuJson(dinner = "x".repeat(MenuRepository.MAX_BYTES.toInt() + 10))))
        assertFalse(repo().refresh("ankara", dec))
        assertNull(repo().local("ankara", dec))
    }

    @Test fun redirectsAreNotFollowed() = runTest {
        val other = MockWebServer().also { it.start() }
        try {
            other.enqueue(MockResponse().setBody(indexAnkaraDec))
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", other.url("/menus/index.json")))
            assertFalse(repo().refresh("ankara", dec))
            assertEquals(0, other.requestCount)
        } finally {
            other.shutdown()
        }
    }

    @Test fun onlyHttpsAndOnlyThePinnedHost() = runTest {
        // Real defaults against a plain-http test server: refused before a socket is opened.
        assertFalse(repo(httpsOnly = true).refresh("ankara", dec))
        assertEquals(0, server.requestCount)
        // Right scheme setting but another host.
        assertFalse(repo(host = "example.com").refresh("ankara", dec))
        assertEquals(0, server.requestCount)
        assertEquals("raw.githubusercontent.com", MenuRepository.HOST)
        assertTrue(MenuRepository.BASE_URL.startsWith("https://raw.githubusercontent.com/yYusufAk/yurtnet/main/menus/"))
    }

    @Test fun unsafeCityKeysTouchNothing() = runTest {
        val r = repo()
        assertFalse(r.refresh("atlantis", dec)) // well-formed but not a province
        assertFalse(r.refresh("../x", dec))
        assertFalse(r.refresh("Ankara", dec))
        assertNull(r.local("../x", dec))
        assertEquals(0, server.requestCount)
    }

    @Test fun bundledCopyIsUsedWhenThereIsNoCache() = runTest {
        bundledFiles["menus/2026-12/ankara.json"] = menuJson(dinner = "Bundled")
        val menu = repo().local("ankara", dec)!!
        assertEquals("Bundled", menu.days.getValue(LocalDate.of(2026, 12, 13)).dinner!!.items[0][0])
    }

    @Test fun newerOfCacheAndBundledWins() = runTest {
        enqueueFull(body = menuJson(updated = "2026-12-11", dinner = "Cached"))
        val r = repo()
        assertTrue(r.refresh("ankara", dec))
        bundledFiles["menus/2026-12/ankara.json"] = menuJson(updated = "2026-12-05", dinner = "Old bundled")
        assertEquals("Cached", r.local("ankara", dec)!!.days.values.first().dinner!!.items[0][0])
        bundledFiles["menus/2026-12/ankara.json"] = menuJson(updated = "2026-12-12", dinner = "New bundled")
        assertEquals("New bundled", repo().local("ankara", dec)!!.days.values.first().dinner!!.items[0][0])
    }

    @Test fun corruptCacheFallsBackToBundled() = runTest {
        File(cacheDir, "2026-12").mkdirs()
        File(cacheDir, "2026-12/ankara.json").writeText("{broken")
        bundledFiles["menus/2026-12/ankara.json"] = menuJson(dinner = "Bundled")
        assertEquals("Bundled", repo().local("ankara", dec)!!.days.values.first().dinner!!.items[0][0])
    }

    @Test fun localIsReadOnceUntilANewDownloadLands() = runTest {
        var reads = 0
        bundledFiles["menus/2026-12/ankara.json"] = menuJson(dinner = "Bundled", updated = "2026-12-01")
        val r = MenuRepository(
            dir = cacheDir,
            bundled = { reads++; bundledFiles[it] },
            http = OkHttpClient(),
            memory = settings,
            now = { day.atTime(hour, 0) },
            baseUrl = server.url("/menus/"),
            allowedHost = server.hostName,
            httpsOnly = false,
        )
        assertEquals("Bundled", r.local("ankara", dec)!!.days.values.first().dinner!!.items[0][0])
        assertEquals("Bundled", r.local("ankara", dec)!!.days.values.first().dinner!!.items[0][0])
        assertNull(r.local("ankara", YearMonth.of(2027, 1)))
        assertNull(r.local("ankara", YearMonth.of(2027, 1))) // "nothing there" is remembered too
        assertEquals(2, reads)
        enqueueFull(body = menuJson(dinner = "Downloaded", updated = "2026-12-11"))
        assertTrue(r.refresh("ankara", dec))
        assertEquals("Downloaded", r.local("ankara", dec)!!.days.values.first().dinner!!.items[0][0])
    }

    @Test fun staleTempFilesAreSweptOnFirstUse() = runTest {
        File(cacheDir, "2026-12").mkdirs()
        val stale = File(cacheDir, "2026-12/menu-123.tmp").apply { writeText("half") }
        val other = File(cacheDir, "2026-12/notes.txt").apply { writeText("keep") }
        repo().local("ankara", dec)
        assertFalse(stale.exists())
        assertTrue(other.exists())
    }

    @Test fun failedAttemptsAreRetriedByTheNextCall() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        val r = repo()
        assertFalse(r.refresh("ankara", dec))
        enqueueFull()
        assertTrue(r.refresh("ankara", dec))
    }

    @Test fun githubIsAskedAgainInTheNextThreeHourPeriod() = runTest {
        enqueueFull()
        val r = repo()
        assertTrue(r.refresh("ankara", dec))
        hour = 11 // same period (09-12)
        assertFalse(r.refresh("ankara", dec))
        assertEquals(2, server.requestCount)
        hour = 12
        server.enqueue(MockResponse().setBody(indexAnkaraDec))
        server.enqueue(MockResponse().setResponseCode(304))
        assertFalse(r.refresh("ankara", dec))
        assertEquals(4, server.requestCount)
    }

    @Test fun periodsAreThreeHoursLong() {
        assertEquals("2026-12-13T00", MenuRepository.period(day.atTime(2, 59)))
        assertEquals("2026-12-13T09", MenuRepository.period(day.atTime(9, 0)))
        assertEquals("2026-12-13T21", MenuRepository.period(day.atTime(23, 59)))
    }

    @Test fun menusReadFromTheOldWebsiteAreDeleted() = runTest {
        val live = File(cacheDir, "live/2026-12/ankara.json").apply {
            parentFile!!.mkdirs()
            writeText(menuJson(dinner = "Adana Kebap"))
        }
        bundledFiles["menus/2026-12/ankara.json"] = menuJson(dinner = "Etsiz Nohut")
        assertEquals(listOf("Etsiz Nohut"), repo().local("ankara", dec)!!.days.getValue(day).dinner!!.labels())
        assertFalse(live.exists())
    }
}
