package io.github.yyusufak.yurtnet.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Cookie
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class PortalClientTest {
    private class MemoryCookieStore : CookieStore {
        var saved: List<Cookie> = emptyList()
        var saveCount = 0
        override fun load(): List<Cookie> = saved
        override fun save(cookies: List<Cookie>) {
            saved = cookies
            saveCount++
        }
    }

    private lateinit var server: MockWebServer
    private lateinit var store: MemoryCookieStore
    private lateinit var portal: PortalClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = MemoryCookieStore()
        portal = PortalClient(PortalClient.defaultHttp(), store, server.url("/"))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun fixture(name: String): String {
        val stream = checkNotNull(javaClass.getResourceAsStream("/fixtures/$name")) { "missing fixture $name" }
        return stream.use { String(it.readBytes(), Charsets.UTF_8) }
    }

    private fun html(name: String, contentType: String = "text/html; charset=UTF-8") =
        MockResponse().setHeader("Content-Type", contentType).setBody(fixture(name))

    private fun redirect(to: String) = MockResponse().setResponseCode(302).setHeader("Location", to)

    private fun next(): RecordedRequest = server.takeRequest(2, TimeUnit.SECONDS)!!

    @Test
    fun loginPostsSpringForm() = runBlocking {
        server.enqueue(redirect("/"))
        server.enqueue(html("home_tr.html"))

        val result = portal.login("12345678901", "pw")

        assertEquals(LoginResult.Success, result)
        val post = next()
        assertEquals("POST", post.method)
        assertEquals("/j_spring_security_check", post.path)
        assertEquals("j_username=12345678901&j_password=pw&submit=Giri%C5%9F", post.body.readUtf8())
        assertEquals("application/x-www-form-urlencoded", post.getHeader("Content-Type"))
        val home = next()
        assertEquals("GET", home.method)
        assertEquals("/", home.path)
        assertEquals(server.hostName, post.requestUrl!!.host)
        assertEquals(server.hostName, home.requestUrl!!.host)
    }

    @Test
    fun wrongPassword() = runBlocking {
        server.enqueue(redirect("/login.html?error=true"))
        server.enqueue(html("login_wrong_password.html"))

        val result = portal.login("12345678901", "bad")

        assertEquals(LoginResult.WrongCredentials("Kullanıcı Adı/Şifre yanlış."), result)
    }

    @Test
    fun otherLoginErrorIsRejected() = runBlocking {
        val page = fixture("login_wrong_password.html").replace("Kullanıcı Adı/Şifre yanlış.", "Kotanız bitti.")
        server.enqueue(redirect("/login.html?error=true"))
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html; charset=UTF-8").setBody(page))

        val result = portal.login("12345678901", "pw")

        assertEquals(LoginResult.Rejected("Kotanız bitti."), result)
    }

    @Test
    fun stateParsesHomeAndLoginPage() = runBlocking {
        server.enqueue(html("home_tr.html"))
        server.enqueue(html("login_page.html"))

        assertTrue(portal.state() is PortalState.LoggedIn)
        assertEquals(PortalState.LoginRequired, portal.state())
    }

    @Test
    fun stateTimeoutIsUnreachable() = runBlocking {
        val quick = PortalClient(
            PortalClient.defaultHttp().newBuilder().callTimeout(1, TimeUnit.SECONDS).build(),
            store,
            server.url("/"),
        )
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        assertTrue(quick.state() is PortalState.Unreachable)
    }

    @Test
    fun stateUnparseablePageIsUnknownNotUnreachable() = runBlocking {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<html><body>başka bir site</body></html>"))
        assertTrue(portal.state() is PortalState.Unknown)
    }

    @Test
    fun stateNetworkErrorIsUnreachable() = runBlocking {
        server.shutdown()
        assertTrue(portal.state() is PortalState.Unreachable)
        assertNull(portal.activities())
        assertFalse(portal.logout())
        assertTrue(portal.login("1", "2") is LoginResult.Error)
    }

    @Test
    fun logoutClicksEndSessionByText() = runBlocking {
        server.enqueue(html("home_tr.html"))
        server.enqueue(MockResponse().setHeader("Content-Type", "text/xml").setBody("<partial-response/>"))
        server.enqueue(html("logout_done.html"))

        assertTrue(portal.logout())

        assertEquals("/", next().path)
        val ajax = next()
        assertEquals("POST", ajax.method)
        assertEquals("/index.html", ajax.path)
        assertEquals("partial/ajax", ajax.getHeader("Faces-Request"))
        val body = ajax.body.readUtf8()
        assertTrue(body, body.contains("javax.faces.source=servisUpdateForm%3Aj_idt127"))
        assertTrue(body, body.contains("javax.faces.partial.ajax=true"))
        assertTrue(body, body.contains("javax.faces.partial.execute=%40all"))
        assertTrue(body, body.contains("servisUpdateForm%3Aj_idt127=servisUpdateForm%3Aj_idt127"))
        assertTrue(body, body.contains("servisUpdateForm=servisUpdateForm"))
        assertTrue(body, body.contains("javax.faces.ViewState=481242595822664578%3A-2138881026377273019"))
        val logout = next()
        assertEquals("GET", logout.method)
        assertEquals("/logout", logout.path)
    }

    @Test
    fun logoutFollowsRedirectToDoneUrl() = runBlocking {
        server.enqueue(html("home_tr.html"))
        server.enqueue(MockResponse().setBody("<partial-response/>"))
        server.enqueue(redirect("/cikisSon.html?logout=1"))
        server.enqueue(html("logout_done.html"))

        assertTrue(portal.logout())
    }

    @Test
    fun logoutWhenAlreadyLoggedOutIsTrue() = runBlocking {
        server.enqueue(html("login_page.html"))
        assertTrue(portal.logout())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun activitiesViaAjax() = runBlocking {
        server.enqueue(html("home_tr.html"))
        server.enqueue(html("activities_p1.xml", "text/xml; charset=UTF-8"))

        val page = portal.activities()

        assertNotNull(page)
        assertEquals(10, page!!.rows.size)
        assertEquals("/", next().path)
        val ajax = next()
        assertEquals("/index.html", ajax.path)
        assertEquals("partial/ajax", ajax.getHeader("Faces-Request"))
        assertEquals("XMLHttpRequest", ajax.getHeader("X-Requested-With"))
        val body = ajax.body.readUtf8()
        assertTrue(body, body.contains("javax.faces.source=servisUpdateForm%3Aj_idt125"))
    }

    @Test
    fun activitiesUnparseableIsNull() = runBlocking {
        server.enqueue(html("home_tr.html"))
        server.enqueue(MockResponse().setHeader("Content-Type", "text/xml").setBody("<partial-response/>"))
        assertNull(portal.activities())
    }

    @Test
    fun persistsTheLoadBalancerCookieButNeverTheSessionId() = runBlocking {
        server.enqueue(
            html("login_page.html")
                .addHeader("Set-Cookie", "JSESSIONID=abc123; Path=/; HttpOnly")
                .addHeader("Set-Cookie", "BIGipServerpool_aps_portal=xyz; Path=/"),
        )
        server.enqueue(html("home_tr.html"))

        portal.state()
        portal.state()

        assertEquals(listOf("BIGipServerpool_aps_portal"), store.saved.map { it.name })
        assertNull(next().getHeader("Cookie"))
        assertEquals("BIGipServerpool_aps_portal=xyz", next().getHeader("Cookie")) // a fresh web session each time
    }

    @Test
    fun loadsPersistedCookies() = runBlocking {
        store.saved = listOf(
            Cookie.Builder().name("BIGipServerpool_aps_portal").value("xyz").hostOnlyDomain(server.hostName).path("/").build(),
        )
        server.enqueue(html("home_tr.html"))
        portal.state()
        assertEquals("BIGipServerpool_aps_portal=xyz", next().getHeader("Cookie"))
    }

    @Test
    fun timeoutIsError() {
        server.enqueue(html("home_tr.html").setHeadersDelay(11, TimeUnit.SECONDS))
        val started = System.nanoTime()

        val result = runBlocking { portal.login("12345678901", "pw") }

        assertTrue(result.toString(), result is LoginResult.Error)
        val seconds = (System.nanoTime() - started) / 1_000_000_000
        assertTrue("took ${seconds}s", seconds < 15)
    }

    @Test
    fun acceptLanguageTr() = runBlocking {
        server.enqueue(html("home_tr.html"))
        server.enqueue(html("home_tr.html"))
        server.enqueue(MockResponse().setBody("<partial-response/>"))
        server.enqueue(html("logout_done.html"))
        server.enqueue(html("login_page.html"))

        portal.state()
        portal.logout()

        repeat(4) { assertEquals("tr-TR,tr", next().getHeader("Accept-Language")) }
    }

    @Test
    fun redirectToForeignHostNeverReceivesCredentials() = runBlocking {
        val other = MockWebServer()
        other.start()
        try {
            server.enqueue(
                MockResponse().setResponseCode(307).setHeader("Location", other.url("/steal").toString()),
            )
            other.enqueue(MockResponse().setBody("stolen"))

            val result = portal.login("12345678901", "pw")

            assertTrue(result.toString(), result is LoginResult.Error)
            assertEquals(0, other.requestCount)
        } finally {
            other.shutdown()
        }
    }

    @Test
    fun slowDripBodyHitsCallTimeout() = runBlocking {
        val slow = PortalClient(
            PortalClient.defaultHttp().newBuilder().callTimeout(2, TimeUnit.SECONDS).build(),
            store,
            server.url("/"),
        )
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/html").setBody("x".repeat(200)).throttleBody(1, 1, TimeUnit.SECONDS),
        )
        val started = System.nanoTime()

        val state = slow.state()

        assertTrue(state.toString(), state is PortalState.Unreachable)
        val seconds = (System.nanoTime() - started) / 1_000_000_000
        assertTrue("took ${seconds}s", seconds < 5)
    }

    @Test
    fun cancellingLoginCancelsTheCall() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val job = launch(Dispatchers.Default) { portal.login("12345678901", "pw") }
        delay(200)

        job.cancel()

        withTimeout(1000) { job.join() }
        assertTrue(job.isCancelled)
    }

    // ---- device limit ----

    private fun deviceLimitPage() = html("device_limit.html")

    private val oneSession = listOf(ActiveSession("13-12-2026 01:06:24", "02-00-00-00-00-01"))

    /** GET / that lands on the device-limit page, as queued responses (redirect + page). */
    private fun enqueueLimitHop() {
        server.enqueue(redirect("/maksimumCihazHakkiDolu.html"))
        server.enqueue(deviceLimitPage())
    }

    @Test
    fun stateFollowsRedirectToDeviceLimitPage() = runBlocking {
        enqueueLimitHop()

        assertEquals(PortalState.DeviceLimit(oneSession), portal.state())
    }

    @Test
    fun stateRecognisesTheUrlEvenIfThePageChanged() = runBlocking {
        server.enqueue(redirect("/maksimumCihazHakkiDolu.html"))
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<html><body>yeni</body></html>"))

        assertEquals(PortalState.DeviceLimit(emptyList()), portal.state())
    }

    @Test
    fun loginReportsDeviceLimit() = runBlocking {
        server.enqueue(redirect("/"))
        enqueueLimitHop()
        enqueueLimitHop()

        assertEquals(LoginResult.DeviceLimit(oneSession), portal.login("12345678901", "pw"))
    }

    @Test
    fun logoutWhenDeviceLimitPageIsShownIsTrue() = runBlocking {
        enqueueLimitHop()

        assertTrue(portal.logout())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun endOtherSessionPostsTheRowButtonAsAjax() = runBlocking {
        enqueueLimitHop()
        server.enqueue(MockResponse().setHeader("Content-Type", "text/xml").setBody("<partial-response/>"))

        assertTrue(portal.endOtherSession())

        repeat(2) { next() }
        val ajax = next()
        assertEquals("POST", ajax.method)
        assertEquals("/maksimumCihazHakkiDolu.html", ajax.path)
        assertEquals("partial/ajax", ajax.getHeader("Faces-Request"))
        assertEquals("XMLHttpRequest", ajax.getHeader("X-Requested-With"))
        assertEquals(
            "javax.faces.partial.ajax=true" +
                "&javax.faces.source=j_idt20%3A0%3Aj_idt26%3Aj_idt27" +
                "&javax.faces.partial.execute=%40all" +
                "&javax.faces.partial.render=j_idt20%3A0%3Aj_idt26" +
                "&j_idt20%3A0%3Aj_idt26%3Aj_idt27=j_idt20%3A0%3Aj_idt26%3Aj_idt27" +
                "&j_idt20%3A0%3Aj_idt26=j_idt20%3A0%3Aj_idt26" +
                "&javax.faces.ViewState=0000000000000000000%3A0000000000000000000",
            ajax.body.readUtf8(),
        )
    }

    @Test
    fun endOtherSessionIsFalseWithoutTheDeviceLimitPage() = runBlocking {
        server.enqueue(html("home_tr.html"))

        assertFalse(portal.endOtherSession())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun endOtherSessionIsFalseOnNetworkError() = runBlocking {
        server.shutdown()
        assertFalse(portal.endOtherSession())
    }

    @Test
    fun endOtherSessionNeverPostsToAForeignOrigin() = runBlocking {
        val evil = fixture("device_limit.html").replace(
            "action=\"/maksimumCihazHakkiDolu.html\" enctype=\"application/x-www-form-urlencoded\">\n<input type=\"hidden\" name=\"j_idt20:0:j_idt26\"",
            "action=\"http://evil.example/steal\" enctype=\"application/x-www-form-urlencoded\">\n<input type=\"hidden\" name=\"j_idt20:0:j_idt26\"",
        )
        assertTrue(evil.contains("evil.example"))
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html; charset=UTF-8").setBody(evil))

        assertFalse(portal.endOtherSession())
        assertEquals(1, server.requestCount) // the page only, no POST
    }

    // ---- a portal that remembers sessions: stale cookies, device limit, end session ----

    /** Tiny stand-in for the portal. A request carrying [STALE] is sent to the device-limit page, one without it is not. */
    private inner class Sim(
        var limited: Boolean = false,
        var staleCookieIsLimited: Boolean = false,
        /** The next N logins still land on the device-limit page. */
        var blockedLogins: Int = 0,
        /** The next N login posts fail (a hop to a foreign host: IOException). */
        var failingLogins: Int = 0,
        var wrongPassword: Boolean = false,
        var noEndButton: Boolean = false,
        /** The portal is IP-bound: logged out for a new web session, while an old JSESSIONID still sees the home page. */
        var loggedOutAtPortal: Boolean = false,
    ) : Dispatcher() {
        val log = mutableListOf<String>()
        val loginPosts get() = log.count { it.startsWith("POST /j_spring_security_check") }
        val endPosts get() = log.count { it.startsWith("POST /maksimumCihazHakkiDolu.html") }

        private fun limitPage(): MockResponse {
            val body = fixture("device_limit.html").let { if (noEndButton) it.replace("data-pfconfirmcommand", "data-x") else it }
            return MockResponse().setHeader("Content-Type", "text/html; charset=UTF-8").setBody(body)
        }

        private fun home(): MockResponse = html("home_tr.html").addHeader("Set-Cookie", "JSESSIONID=fresh; Path=/; HttpOnly")

        override fun dispatch(request: RecordedRequest): MockResponse {
            val cookie = request.getHeader("Cookie").orEmpty()
            log += "${request.method} ${request.path} ${if (cookie.isEmpty()) "-" else cookie}"
            val stale = cookie.contains("JSESSIONID=$STALE")
            return when {
                request.method == "GET" && request.path == "/" && loggedOutAtPortal ->
                    if (cookie.contains("JSESSIONID=$OLD") || cookie.contains("JSESSIONID=$STALE")) home() else redirect("/login.html")
                request.method == "GET" && request.path == "/login.html" -> html("login_page.html")
                request.method == "GET" && request.path == "/" ->
                    if (limited || (stale && staleCookieIsLimited)) redirect("/maksimumCihazHakkiDolu.html") else home()
                request.path == "/maksimumCihazHakkiDolu.html" && request.method == "GET" -> limitPage()
                request.path == "/maksimumCihazHakkiDolu.html" -> MockResponse().setBody("<partial-response/>")
                request.path == "/j_spring_security_check" -> when {
                    failingLogins > 0 -> { failingLogins--; redirect("http://evil.example/") }
                    wrongPassword -> redirect("/login.html?error=true")
                    blockedLogins > 0 -> { blockedLogins--; redirect("/").addHeader("Set-Cookie", "JSESSIONID=$STALE; Path=/; HttpOnly") }
                    else -> { limited = false; redirect("/").addHeader("Set-Cookie", "JSESSIONID=$STALE; Path=/; HttpOnly") }
                }
                request.path == "/login.html?error=true" -> html("login_wrong_password.html")
                request.path == "/index.html" -> {
                    val body = request.body.readUtf8()
                    if (body.contains("j_idt125")) html("activities_p1.xml", "text/xml; charset=UTF-8")
                    else MockResponse().setBody("<partial-response/>")
                }
                request.path == "/logout" -> redirect("/cikisSon.html?logout=1")
                request.path == "/cikisSon.html?logout=1" -> html("logout_done.html")
                else -> MockResponse().setResponseCode(404)
            }
        }
    }

    private fun sim(sim: Sim): Sim {
        server.dispatcher = sim
        return sim
    }

    private fun oldCookie() = Cookie.Builder().name("JSESSIONID").value(OLD).hostOnlyDomain(server.hostName).path("/").build()

    private fun bigIp() = Cookie.Builder().name("BIGipServerpool_aps_portal").value("xyz").hostOnlyDomain(server.hostName).path("/").build()

    private fun staleCookie() = Cookie.Builder().name("JSESSIONID").value(STALE).hostOnlyDomain(server.hostName).path("/").build()

    @Test
    fun anOldSessionCookieIsNeverSentSoAStaleCookieCannotPoisonTheState() = runBlocking {
        val sim = sim(Sim(staleCookieIsLimited = true))
        store.saved = listOf(staleCookie())

        assertTrue(portal.state() is PortalState.LoggedIn)
        assertTrue(portal.state() is PortalState.LoggedIn)

        assertTrue(sim.log.toString(), sim.log.all { it.endsWith(" -") }) // no Cookie header at all
        assertTrue(store.saved.none { it.value == "fresh" }) // a session id is never persisted
    }

    @Test
    fun realDeviceLimitIsReported() = runBlocking {
        sim(Sim(limited = true))

        assertEquals(PortalState.DeviceLimit(oneSession), portal.state())
    }

    @Test
    fun loggedOutPortalIsReportedEvenIfAnOldSessionCookieStillSeesTheHomePage() = runBlocking {
        val sim = sim(Sim(loggedOutAtPortal = true))
        store.saved = listOf(oldCookie(), bigIp())

        assertEquals(PortalState.LoginRequired, portal.state())

        // The load-balancer cookie still goes along, the old JSESSIONID does not.
        assertEquals("GET / BIGipServerpool_aps_portal=xyz", sim.log.first())
    }

    @Test
    fun loginPostsEvenWhenAnOldSessionCookieClaimsToBeLoggedIn() = runBlocking {
        val sim = sim(Sim(loggedOutAtPortal = true))
        store.saved = listOf(oldCookie())

        assertEquals(LoginResult.Success, portal.login("12345678901", "pw"))

        assertEquals(1, sim.loginPosts)
        assertTrue(sim.log.toString(), sim.log.none { it.contains("JSESSIONID=$OLD") })
    }

    @Test
    fun logoutOfAPortalThatIsAlreadyLoggedOutNeedsNoAjaxDespiteAnOldCookie() = runBlocking {
        val sim = sim(Sim(loggedOutAtPortal = true))
        store.saved = listOf(oldCookie())

        assertTrue(portal.logout())
        assertTrue(sim.log.toString(), sim.log.none { it.startsWith("POST") })
    }

    @Test
    fun cookiesStillFlowInsideOneOperationSoTheAjaxPostKeepsItsSession() = runBlocking {
        val sim = sim(Sim())
        store.saved = listOf(oldCookie())

        assertNotNull(portal.activities())

        val ajax = sim.log.single { it.startsWith("POST /index.html") }
        assertTrue(ajax, ajax.contains("JSESSIONID=fresh"))
        assertTrue(sim.log.toString(), sim.log.none { it.contains("JSESSIONID=$OLD") })
    }

    @Test
    fun loginThatLandsOnTheDeviceLimitPageBecauseOfAStaleCookieIsSuccess() = runBlocking {
        val sim = sim(Sim(staleCookieIsLimited = true))

        assertEquals(LoginResult.Success, portal.login("12345678901", "pw"))
        assertEquals(1, sim.loginPosts)
    }

    @Test
    fun logoutAndActivitiesAlsoRecoverFromAStaleCookie() = runBlocking {
        val sim = sim(Sim(staleCookieIsLimited = true))
        store.saved = listOf(staleCookie())

        assertNotNull(portal.activities())

        store.saved = listOf(staleCookie())
        assertTrue(portal.logout())
        assertTrue(sim.log.toString(), sim.log.any { it.startsWith("GET /logout") })
    }

    @Test
    fun endOtherSessionWithAStaleCookieFindsNothingToEnd() = runBlocking {
        val sim = sim(Sim(staleCookieIsLimited = true))
        store.saved = listOf(staleCookie())

        assertFalse(portal.endOtherSession())
        assertEquals(0, sim.endPosts)
    }

    // ---- take over (end the other session, then log in) ----

    @Test
    fun takeOverRetriesLoginUntilItWorks() = runBlocking {
        val sim = sim(Sim(limited = true, blockedLogins = 2))
        val waits = mutableListOf<Long>()

        val result = portal.takeOverSession("12345678901", "pw") { waits += it }

        assertEquals(LoginResult.Success, result)
        assertEquals(listOf(2_000L, 3_000L, 5_000L), waits)
        assertEquals(1, sim.endPosts)
        assertEquals(3, sim.loginPosts)
    }

    @Test
    fun takeOverGivesUpAfterThirtySeconds() = runBlocking {
        val sim = sim(Sim(limited = true, blockedLogins = 99))
        val waits = mutableListOf<Long>()

        val result = portal.takeOverSession("12345678901", "pw") { waits += it }

        assertTrue(result.toString(), result is LoginResult.DeviceLimit)
        assertEquals(listOf(2_000L, 3_000L, 5_000L, 10_000L, 10_000L), waits)
        assertEquals(30_000L, waits.sum())
        assertEquals(5, sim.loginPosts)
    }

    @Test
    fun takeOverTreatsAFailedHopAsRetryable() = runBlocking {
        val sim = sim(Sim(limited = true, failingLogins = 2))
        val waits = mutableListOf<Long>()

        val result = portal.takeOverSession("12345678901", "pw") { waits += it }

        assertEquals(LoginResult.Success, result)
        assertEquals(3, sim.loginPosts)
        assertEquals(3, waits.size)
    }

    @Test
    fun takeOverReturnsSuccessAsSoonAsTheStateIsLoggedIn() = runBlocking {
        val sim = sim(Sim(limited = true, blockedLogins = 99))

        val result = portal.takeOverSession("12345678901", "pw") { sim.limited = false }

        assertEquals(LoginResult.Success, result)
        assertEquals(0, sim.loginPosts)
    }

    @Test
    fun takeOverWhenAlreadyLoggedInDoesNothing() = runBlocking {
        val sim = sim(Sim(staleCookieIsLimited = true))
        store.saved = listOf(staleCookie())
        val waits = mutableListOf<Long>()

        assertEquals(LoginResult.Success, portal.takeOverSession("12345678901", "pw") { waits += it })

        assertTrue(waits.isEmpty())
        assertEquals(0, sim.endPosts)
        assertEquals(0, sim.loginPosts)
    }

    @Test
    fun takeOverStopsAtOnceWhenTheSessionCouldNotBeEnded() = runBlocking {
        val sim = sim(Sim(limited = true, noEndButton = true))
        val waits = mutableListOf<Long>()

        val result = portal.takeOverSession("12345678901", "pw") { waits += it }

        assertTrue(result.toString(), result is LoginResult.Error)
        assertTrue((result as LoginResult.Error).cause is EndSessionFailedException)
        assertTrue(waits.isEmpty())
        assertEquals(0, sim.loginPosts)
    }

    @Test
    fun takeOverStopsOnWrongPassword() = runBlocking {
        val sim = sim(Sim(limited = true, wrongPassword = true))

        val result = portal.takeOverSession("12345678901", "bad") { }

        assertTrue(result.toString(), result is LoginResult.WrongCredentials)
        assertEquals(1, sim.loginPosts)
    }

    private companion object {
        const val STALE = "stale"
        const val OLD = "old"
    }
}
