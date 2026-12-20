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
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.RecordedRequest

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

    private fun repo(httpsOnly: Boolean = false, host: String = server.hostName, site: Boolean = false) = MenuRepository(
        dir = cacheDir,
        bundled = { bundledFiles[it] },
        http = OkHttpClient(),
        memory = settings,
        now = { day.atTime(hour, 0) },
        site = if (site) server.url("/site/") else null,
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

    private fun dayPage(date: String, vararg items: List<String>) =
        """<button title="$date" aria-pressed="true"></button>""" + items.withIndex().joinToString("") { (i, choices) ->
            """<p class="x uppercase mb-1.5">${i + 1}. Yemek</p>""" +
                choices.joinToString("") { """<span class="text-sm text-slate-700 font-medium leading-tight">$it</span>""" }
        }

    /** Answers by path: GitHub as given, the site's day pages from [pages] ("kahvalti?date=2026-12-13" to a body or a code). */
    private fun serve(github: Map<String, String>, pages: Map<String, Any>) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path!!
                github[path]?.let { return MockResponse().setBody(it) }
                val page = pages[path.removePrefix("/site/ankara/")] ?: return MockResponse().setResponseCode(404)
                return if (page is Int) MockResponse().setResponseCode(page) else MockResponse().setBody(page as String)
            }
        }
    }

    @Test fun dayPagesAddEveryChoiceOnTopOfGithub() = runTest {
        serve(
            mapOf("/menus/index.json" to indexAnkaraDec, "/menus/2026-12/ankara.json" to menuJson(dinner = "Mercimek Çorbası")),
            mapOf(
                "aksam?date=2026-12-13" to dayPage("13 Aralık 2026", listOf("Mercimek Çorbası", "Ezogelin Çorba"), listOf("Pilav")),
                "kahvalti?date=2026-12-14" to dayPage("14 Aralık 2026", listOf("Omlet")),
                "aksam?date=2026-12-14" to dayPage("13 Aralık 2026", listOf("Yanlış gün")), // the site fell back to another day
            ),
        )
        val r = repo(site = true)
        assertTrue(r.refresh("ankara", dec))
        val menu = r.local("ankara", dec)!!
        val today = menu.days.getValue(day)
        assertEquals(listOf("Mercimek Çorbası / Ezogelin Çorba", "Pilav"), today.dinner!!.labels())
        assertNull(today.breakfast)
        val tomorrow = menu.days.getValue(day.plusDays(1))
        assertEquals(listOf("Omlet"), tomorrow.breakfast!!.labels())
        assertNull(tomorrow.dinner)
        assertEquals(6, server.requestCount) // index, month file, four day pages
        val paths = List(6) { server.takeRequest().path }
        assertTrue("/site/ankara/kahvalti?date=2026-12-13" in paths)
        // A new instance reads the same files, and the same period asks nobody.
        val again = repo(site = true)
        assertEquals(today, again.local("ankara", dec)!!.days.getValue(day))
        assertFalse(again.refresh("ankara", dec))
        assertEquals(6, server.requestCount)
        // Another month asks GitHub only: this instance's first index request, which lists no January.
        assertFalse(again.refresh("ankara", YearMonth.of(2027, 1)))
        assertEquals(7, server.requestCount)
        assertEquals("/menus/index.json", server.takeRequest().path)
    }

    @Test fun aLimitEndsTheVisitUntilTheNextPeriod() = runTest {
        serve(mapOf("/menus/index.json" to index()), mapOf("kahvalti?date=2026-12-13" to 429))
        val r = repo(site = true)
        assertFalse(r.refresh("ankara", dec))
        assertEquals(2, server.requestCount) // the index and one day page
        assertFalse(r.refresh("ankara", dec))
        assertEquals(2, server.requestCount)
        hour = 13
        serve(mapOf("/menus/index.json" to index()), mapOf("kahvalti?date=2026-12-13" to dayPage("13 Aralık 2026", listOf("Omlet"))))
        assertTrue(r.refresh("ankara", dec))
        assertEquals(listOf("Omlet"), r.local("ankara", dec)!!.days.getValue(day).breakfast!!.labels())
    }

    @Test fun liveDaysBeforeYesterdayAreDropped() = runTest {
        serve(mapOf("/menus/index.json" to index()), mapOf("aksam?date=2026-12-13" to dayPage("13 Aralık 2026", listOf("Pilav"))))
        val r = repo(site = true)
        assertTrue(r.refresh("ankara", dec))
        day = LocalDate.of(2026, 12, 16)
        serve(mapOf("/menus/index.json" to index()), mapOf("aksam?date=2026-12-16" to dayPage("16 Aralık 2026", listOf("Makarna"))))
        assertTrue(r.refresh("ankara", dec))
        val days = r.local("ankara", dec)!!.days
        assertEquals(setOf(LocalDate.of(2026, 12, 16)), days.keys)
    }
}
