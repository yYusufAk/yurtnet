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
    private val waits = mutableListOf<Long>()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = MemoryCookieStore()
        portal = PortalClient(PortalClient.defaultHttp(), store, server.url("/"), wait = { waits += it })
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
    fun loginIsASuccessEvenWhenTheQuotaOfTheHomePageCannotBeRead() = runBlocking {
        val broken = fixture("home_tr.html").replace("31.12.2026", "yarın")
        server.enqueue(redirect("/"))
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html; charset=UTF-8").setBody(broken))

        assertEquals(LoginResult.Success, portal.login("12345678901", "pw"))
    }

    @Test
    fun loginWithAnUnknownPackageTypeIsASuccess() = runBlocking {
        server.enqueue(redirect("/"))
        server.enqueue(html("home_tr_unknown_package.html"))

        assertEquals(LoginResult.Success, portal.login("12345678901", "pw"))
    }

    @Test
    fun anUnreadableNonHomePageAfterLoginIsStillAnError() = runBlocking {
        server.enqueue(redirect("/"))
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html; charset=UTF-8").setBody("<html><body>bakım</body></html>"))

        assertTrue(portal.login("12345678901", "pw") is LoginResult.Error)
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

    // ---- requests the dorm Wi-Fi swallows ----

    private fun impatient() = PortalClient(PortalClient.defaultHttp(), store, server.url("/"), stallMs = 300)
    private fun swallowed() = MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)

    @Test
    fun aSwallowedPageRequestIsAskedAgainInsteadOfHangingUntilTheTimeout() = runBlocking {
        server.enqueue(swallowed())
        server.enqueue(html("home_tr.html"))
        val state = withTimeout(5_000) { impatient().state() }
        assertTrue(state.toString(), state is PortalState.LoggedIn)
    }

    @Test
    fun aSlowPageStillGetsTheFullTimeoutOnTheSecondTry() = runBlocking {
        server.enqueue(swallowed())
        server.enqueue(html("home_tr.html").setHeadersDelay(1, TimeUnit.SECONDS))
        assertTrue(impatient().state() is PortalState.LoggedIn)
    }

    @Test
    fun aSwallowedEndRequestIsSentAgainWhenWeAreStillLoggedIn() = runBlocking {
        server.enqueue(html("home_tr.html"))
        server.enqueue(swallowed())
        server.enqueue(html("logout_done.html"))
        server.enqueue(html("home_tr.html")) // still logged in: the end request never arrived
        server.enqueue(html("home_tr.html"))
        server.enqueue(MockResponse().setBody("<partial-response/>"))
        server.enqueue(redirect("/cikisSon.html?logout=1"))
        server.enqueue(html("logout_done.html"))
        assertTrue(withTimeout(5_000) { impatient().logout() })
        val sent = List(server.requestCount) { next() }
        assertEquals(2, sent.count { it.method == "POST" })
    }

    @Test
    fun aSwallowedAnswerToTheEndRequestIsNotSentAgainWhenWeAreLoggedOut() = runBlocking {
        server.enqueue(html("home_tr.html"))
        server.enqueue(swallowed())
        server.enqueue(html("logout_done.html"))
        server.enqueue(html("login_page.html"))
        assertTrue(withTimeout(5_000) { impatient().logout() })
        val sent = List(server.requestCount) { next() }
        assertEquals(1, sent.count { it.method == "POST" })
    }

    // ---- a login right after our own logout ----

    private var now = 100_000L
    private fun clocked() = PortalClient(
        PortalClient.defaultHttp(), store, server.url("/"), wait = { waits += it }, logoutClock = LogoutClock { now },
    )

    private fun enqueueLogoutThenLogin() {
        server.enqueue(html("home_tr.html"))
        server.enqueue(html("logout_done.html"))
        server.enqueue(redirect("/cikisSon.html?logout=1"))
        server.enqueue(html("logout_done.html"))
        server.enqueue(redirect("/"))
        server.enqueue(html("home_tr.html"))
    }

    /** Seen live: the portal closes a login sent within a second of our logout together with the old session. */
    @Test
    fun aLoginRightAfterOurLogoutWaitsUntilThePortalHasClosedTheOldSession() = runBlocking {
        val client = clocked()
        enqueueLogoutThenLogin()
        assertTrue(client.logout())
        now += 400
        assertEquals(LoginResult.Success, client.login("12345678901", "pw"))
        assertEquals(listOf(LogoutClock.SETTLE_MS - 400), waits)
    }

    @Test
    fun aLoginLongAfterOurLogoutIsSentAtOnce() = runBlocking {
        val client = clocked()
        enqueueLogoutThenLogin()
        assertTrue(client.logout())
        now += LogoutClock.SETTLE_MS
        assertEquals(LoginResult.Success, client.login("12345678901", "pw"))
        assertEquals(emptyList<Long>(), waits)
    }

    @Test
    fun aLoginWithoutAnEarlierLogoutIsSentAtOnce() = runBlocking {
        server.enqueue(redirect("/"))
        server.enqueue(html("home_tr.html"))
        assertEquals(LoginResult.Success, clocked().login("12345678901", "pw"))
        assertEquals(emptyList<Long>(), waits)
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
        server.enqueue(html("home_tr.html").setHeadersDelay(17, TimeUnit.SECONDS))
        val started = System.nanoTime()

        val result = runBlocking { portal.login("12345678901", "pw") }

        assertTrue(result.toString(), result is LoginResult.Error)
        val seconds = (System.nanoTime() - started) / 1_000_000_000
        assertTrue("took ${seconds}s", seconds < 22)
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

    // ---- a portal that behaves like the live one (docs/portal-protocol.md) ----

    private val oneSession = listOf(ActiveSession("13-12-2026 01:06:24", "02-00-00-00-00-01"))

    private enum class EndAnswer { OK, VIEW_EXPIRED, ERROR_ELEMENT, SERVER_ERROR, PLAIN_HTML, REDIRECT_TO_LOGIN, PAGE_UPDATE_WITH_ERROR_WORDS }

    /**
     * Live facts it models: a request without a session cookie from a device that has no portal session gets the
     * login page, even while another device holds the account's only slot; the device-limit page exists only in
     * the web session that the login POST created (the JSESSIONID it set); a device that is logged in sees the
     * home page in any session; a second login of a logged-in device lands on the limit page too.
     */
    private inner class Sim(
        /** This device (IP) has a portal session. */
        var loggedIn: Boolean = false,
        /** Another device holds the account's one slot. */
        var otherDeviceHolds: Boolean = false,
        /** An old JSESSIONID still sees the home page although the portal session was ended elsewhere. */
        var oldCookieSeesHome: Boolean = false,
        /** After the end request: logins that still land on the limit page. */
        var blockedLogins: Int = 0,
        /** The next N login posts fail (a hop to a foreign host: IOException). */
        var failingLogins: Int = 0,
        var wrongPassword: Boolean = false,
        var endAnswer: EndAnswer = EndAnswer.OK,
        var evilAction: Boolean = false,
        var rowMac: String? = null,
    ) : Dispatcher() {
        val log = mutableListOf<String>()
        val endBodies = mutableListOf<String>()
        val endCookies = mutableListOf<String>()
        var endPosted = false
        val loginPosts get() = log.count { it.startsWith("POST /j_spring_security_check") }
        val endPosts get() = endBodies.size

        private fun limitPage(): MockResponse {
            var body = fixture("device_limit.html")
            rowMac?.let { body = body.replace("02-00-00-00-00-01", it) }
            if (evilAction) body = body.replace("action=\"/maksimumCihazHakkiDolu.html\" enctype=\"application/x-www-form-urlencoded\">\n<input type=\"hidden\" name=\"j_idt20:0:j_idt26\"", "action=\"http://evil.example/steal\" enctype=\"application/x-www-form-urlencoded\">\n<input type=\"hidden\" name=\"j_idt20:0:j_idt26\"")
            return MockResponse().setHeader("Content-Type", "text/html; charset=UTF-8").setBody(body)
        }

        private fun home(): MockResponse = html("home_tr.html").addHeader("Set-Cookie", "JSESSIONID=fresh; Path=/; HttpOnly")

        private fun limitSession(): MockResponse = redirect("/").addHeader("Set-Cookie", "JSESSIONID=$LIMIT; Path=/; HttpOnly")

        override fun dispatch(request: RecordedRequest): MockResponse {
            val cookie = request.getHeader("Cookie").orEmpty()
            log += "${request.method} ${request.path} ${if (cookie.isEmpty()) "-" else cookie}"
            val inLimitSession = cookie.contains("JSESSIONID=$LIMIT")
            val path = request.path
            return when {
                request.method == "GET" && path == "/" -> when {
                    inLimitSession -> redirect("/maksimumCihazHakkiDolu.html")
                    loggedIn -> home()
                    oldCookieSeesHome && cookie.contains("JSESSIONID=$OLD") -> home()
                    else -> redirect("/login.html")
                }
                request.method == "GET" && path == "/maksimumCihazHakkiDolu.html" ->
                    if (inLimitSession) limitPage() else redirect("/login.html")
                path == "/maksimumCihazHakkiDolu.html" -> {
                    if (!inLimitSession) {
                        MockResponse().setHeader("Content-Type", "text/xml").setBody("<partial-response><error><error-name>javax.faces.application.ViewExpiredException</error-name></error></partial-response>")
                    } else {
                        endBodies += request.body.readUtf8()
                        endCookies += cookie
                        endPosted = true
                        when (endAnswer) {
                            EndAnswer.OK -> MockResponse().setHeader("Content-Type", "text/xml").setBody("<partial-response><redirect url=\"/login.html\"/></partial-response>")
                            EndAnswer.VIEW_EXPIRED -> MockResponse().setBody("<partial-response><error><error-name>javax.faces.application.ViewExpiredException</error-name></error></partial-response>")
                            EndAnswer.ERROR_ELEMENT -> MockResponse().setBody("<partial-response><error><error-message>boom</error-message></error></partial-response>")
                            EndAnswer.SERVER_ERROR -> MockResponse().setResponseCode(500).setBody("<partial-response/>")
                            EndAnswer.PLAIN_HTML -> html("login_page.html")
                            EndAnswer.REDIRECT_TO_LOGIN -> redirect("/login.html")
                            // A full-page update (like the home page's END_SESSION answer) whose HTML mentions "<error" and "Exception".
                            EndAnswer.PAGE_UPDATE_WITH_ERROR_WORDS -> MockResponse().setHeader("Content-Type", "text/xml").setBody("<partial-response><changes><update id=\"javax.faces.ViewRoot\"><![CDATA[<html><script>/* <error> NullPointerException */</script></html>]]></update></changes></partial-response>")
                        }
                    }
                }
                path == "/j_spring_security_check" -> when {
                    failingLogins > 0 -> { failingLogins--; redirect("http://evil.example/") }
                    wrongPassword -> redirect("/login.html?error=true")
                    loggedIn -> limitSession() // a second login of a logged-in device counts as a second device
                    otherDeviceHolds && (!endPosted || blockedLogins > 0) -> {
                        if (endPosted) blockedLogins--
                        limitSession()
                    }
                    else -> {
                        loggedIn = true
                        otherDeviceHolds = false
                        redirect("/").addHeader("Set-Cookie", "JSESSIONID=ok; Path=/; HttpOnly")
                    }
                }
                path == "/login.html?error=true" -> html("login_wrong_password.html")
                path == "/login.html" -> html("login_page.html")
                path == "/index.html" -> {
                    val body = request.body.readUtf8()
                    if (body.contains("j_idt125")) html("activities_p1.xml", "text/xml; charset=UTF-8")
                    else MockResponse().setBody("<partial-response/>")
                }
                path == "/logout" -> redirect("/cikisSon.html?logout=1")
                path == "/cikisSon.html?logout=1" -> html("logout_done.html")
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

    // ---- state / login / logout / activities in fresh sessions ----

    @Test
    fun aLoggedOutDeviceIsLoginRequiredEvenWhileAnotherDeviceHoldsTheSlot() = runBlocking {
        sim(Sim(otherDeviceHolds = true))

        assertEquals(PortalState.LoginRequired, portal.state())
    }

    @Test
    fun anOldSessionCookieIsNeverSentSoAStaleCookieCannotPoisonTheState() = runBlocking {
        val sim = sim(Sim(loggedIn = true))
        store.saved = listOf(oldCookie())

        assertTrue(portal.state() is PortalState.LoggedIn)
        assertTrue(portal.state() is PortalState.LoggedIn)

        assertTrue(sim.log.toString(), sim.log.all { it.endsWith(" -") }) // no Cookie header at all
        assertTrue(store.saved.none { it.value == "fresh" }) // a session id is never persisted
    }

    @Test
    fun loggedOutPortalIsReportedEvenIfAnOldSessionCookieStillSeesTheHomePage() = runBlocking {
        val sim = sim(Sim(oldCookieSeesHome = true))
        store.saved = listOf(oldCookie(), bigIp())

        assertEquals(PortalState.LoginRequired, portal.state())

        // The load-balancer cookie still goes along, the old JSESSIONID does not.
        assertEquals("GET / BIGipServerpool_aps_portal=xyz", sim.log.first())
    }

    @Test
    fun aJsessionidLeftOnDiskByAnEarlierVersionIsRemovedOnTheFirstOperation() = runBlocking {
        sim(Sim(loggedIn = true))
        store.saved = listOf(oldCookie(), bigIp())

        portal.state()

        assertEquals(listOf("BIGipServerpool_aps_portal"), store.saved.map { it.name })
    }

    @Test
    fun loginPostsEvenWhenAnOldSessionCookieClaimsToBeLoggedIn() = runBlocking {
        val sim = sim(Sim(oldCookieSeesHome = true))
        store.saved = listOf(oldCookie())

        assertEquals(LoginResult.Success, portal.login("12345678901", "pw"))

        assertEquals(1, sim.loginPosts)
        assertTrue(sim.log.toString(), sim.log.none { it.contains("JSESSIONID=$OLD") })
    }

    @Test
    fun logoutOfAPortalThatIsAlreadyLoggedOutNeedsNoAjaxDespiteAnOldCookie() = runBlocking {
        val sim = sim(Sim(oldCookieSeesHome = true))
        store.saved = listOf(oldCookie())

        assertTrue(portal.logout())
        assertTrue(sim.log.toString(), sim.log.none { it.startsWith("POST") })
    }

    @Test
    fun logoutOfALoggedInDeviceGoesThroughTheAjaxFlow() = runBlocking {
        val sim = sim(Sim(loggedIn = true))

        assertTrue(portal.logout())

        assertTrue(sim.log.toString(), sim.log.any { it.startsWith("GET /logout") })
    }

    @Test
    fun cookiesStillFlowInsideOneOperationSoTheAjaxPostKeepsItsSession() = runBlocking {
        val sim = sim(Sim(loggedIn = true))
        store.saved = listOf(oldCookie())

        assertNotNull(portal.activities())

        val ajax = sim.log.single { it.startsWith("POST /index.html") }
        assertTrue(ajax, ajax.contains("JSESSIONID=fresh"))
        assertTrue(sim.log.toString(), sim.log.none { it.contains("JSESSIONID=$OLD") })
    }

    // ---- the device limit is learned from a login answer ----

    @Test
    fun loginReportsTheDeviceLimitFromTheSessionOfThePost() = runBlocking {
        val sim = sim(Sim(otherDeviceHolds = true))

        assertEquals(LoginResult.DeviceLimit(oneSession), portal.login("12345678901", "pw"))

        // The limit page was fetched inside the web session that the login POST created.
        assertTrue(sim.log.toString(), sim.log.any { it.startsWith("GET /maksimumCihazHakkiDolu.html") && it.contains("JSESSIONID=$LIMIT") })
    }

    @Test
    fun aSecondLoginOfALoggedInDeviceLandsOnTheLimitPageButStillCountsAsSuccess() = runBlocking {
        val sim = sim(Sim(loggedIn = true))

        assertEquals(LoginResult.Success, portal.login("12345678901", "pw"))
        assertEquals(1, sim.loginPosts)
    }

    @Test
    fun aFailingRecheckKeepsTheRealDeviceLimitAnswer() = runBlocking {
        // The post lands on the limit page, then the fresh-session look fails: still the limit, not an error.
        server.enqueue(redirect("/"))
        server.enqueue(redirect("/maksimumCihazHakkiDolu.html"))
        server.enqueue(html("device_limit.html"))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))

        assertEquals(LoginResult.DeviceLimit(oneSession), portal.login("12345678901", "pw"))
    }

    // ---- take over: login, end the confirmed row in the same session, poll ----

    private val confirmed = ActiveSession("13-12-2026 01:06:24", "02-00-00-00-00-01")

    @Test
    fun takeOverEndsTheConfirmedRowInsideTheLoginSessionAndPollsUntilItWorks() = runBlocking {
        val sim = sim(Sim(otherDeviceHolds = true, blockedLogins = 2))

        val result = portal.takeOver("12345678901", "pw", confirmed)

        assertEquals(TakeOverResult.Done(LoginResult.Success), result)
        assertEquals(1, sim.endPosts)
        // The end request carries the session that the first login POST created (where the limit page lives).
        assertTrue(sim.endCookies.single(), sim.endCookies.single().contains("JSESSIONID=$LIMIT"))
        assertEquals(
            "javax.faces.partial.ajax=true" +
                "&javax.faces.source=j_idt20%3A0%3Aj_idt26%3Aj_idt27" +
                "&javax.faces.partial.execute=%40all" +
                "&javax.faces.partial.render=j_idt20%3A0%3Aj_idt26" +
                "&j_idt20%3A0%3Aj_idt26%3Aj_idt27=j_idt20%3A0%3Aj_idt26%3Aj_idt27" +
                "&j_idt20%3A0%3Aj_idt26=j_idt20%3A0%3Aj_idt26" +
                "&javax.faces.ViewState=0000000000000000000%3A0000000000000000000",
            sim.endBodies.single(),
        )
        assertEquals(listOf(2_000L, 3_000L, 5_000L), waits)
        assertEquals(1 + 3, sim.loginPosts)
    }

    @Test
    fun takeOverSendsTheAjaxHeaders() = runBlocking {
        val sim = sim(Sim(otherDeviceHolds = true))
        portal.takeOver("12345678901", "pw", confirmed)
        val ajax = generateSequence { server.takeRequest(50, TimeUnit.MILLISECONDS) }
            .first { it.method == "POST" && it.path == "/maksimumCihazHakkiDolu.html" }
        assertEquals("partial/ajax", ajax.getHeader("Faces-Request"))
        assertEquals("XMLHttpRequest", ajax.getHeader("X-Requested-With"))
        assertEquals(1, sim.endPosts)
    }

    @Test
    fun takeOverGivesUpAfterThirtySeconds() = runBlocking {
        val sim = sim(Sim(otherDeviceHolds = true, blockedLogins = 99))

        val result = portal.takeOver("12345678901", "pw", confirmed)

        assertTrue(result.toString(), result is TakeOverResult.Done && result.login is LoginResult.DeviceLimit)
        assertEquals(listOf(2_000L, 3_000L, 5_000L, 10_000L, 10_000L), waits)
        assertEquals(30_000L, waits.sum())
        assertEquals(1 + 5, sim.loginPosts)
    }

    @Test
    fun takeOverTreatsAFailedHopAsRetryable() = runBlocking {
        // The first login (in the session that ends the row) works normally; the polling logins hit failing hops.
        val sim = sim(Sim(otherDeviceHolds = true))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (sim.endPosted && request.path == "/j_spring_security_check" && sim.failingLogins == 0 && sim.loginPosts < 3) {
                    sim.failingLogins = 1
                }
                return sim.dispatch(request)
            }
        }

        val result = portal.takeOver("12345678901", "pw", confirmed)

        assertEquals(TakeOverResult.Done(LoginResult.Success), result)
        assertTrue(waits.size >= 2) // at least one retry after a failed hop
    }

    @Test
    fun takeOverEndsNothingWhenTheConfirmedSessionIsNotInTheListAnymore() = runBlocking {
        val sim = sim(Sim(otherDeviceHolds = true, rowMac = "02-00-00-00-00-99"))

        val result = portal.takeOver("12345678901", "pw", confirmed)

        assertEquals(TakeOverResult.ListChanged(listOf(ActiveSession("13-12-2026 01:06:24", "02-00-00-00-00-99"))), result)
        assertEquals(0, sim.endPosts)
        assertTrue(waits.isEmpty())
        assertEquals(1, sim.loginPosts)
    }

    @Test
    fun takeOverMatchesTheMacIgnoringSeparatorsAndCase() = runBlocking {
        val sim = sim(Sim(otherDeviceHolds = true))

        val result = portal.takeOver("12345678901", "pw", ActiveSession("x", "02:00:00:00:00:01"))

        assertEquals(TakeOverResult.Done(LoginResult.Success), result)
        assertEquals(1, sim.endPosts)
    }

    @Test
    fun takeOverTreatsOnlyARecognisableAnswerAsEnded() = runBlocking {
        for (answer in listOf(EndAnswer.VIEW_EXPIRED, EndAnswer.ERROR_ELEMENT, EndAnswer.SERVER_ERROR, EndAnswer.PLAIN_HTML)) {
            waits.clear()
            val sim = sim(Sim(otherDeviceHolds = true, endAnswer = answer))

            val result = portal.takeOver("12345678901", "pw", confirmed)

            assertEquals(answer.toString(), TakeOverResult.EndFailed, result)
            assertEquals(answer.toString(), 1, sim.loginPosts) // no credentials for nothing
            assertTrue(waits.isEmpty())
        }
    }

    @Test
    fun takeOverAcceptsARedirectToTheLoginPageAsEnded() = runBlocking {
        sim(Sim(otherDeviceHolds = true, endAnswer = EndAnswer.REDIRECT_TO_LOGIN))

        assertEquals(TakeOverResult.Done(LoginResult.Success), portal.takeOver("12345678901", "pw", confirmed))
    }

    @Test
    fun takeOverIgnoresErrorWordsInsideAnUpdatedPage() = runBlocking {
        sim(Sim(otherDeviceHolds = true, endAnswer = EndAnswer.PAGE_UPDATE_WITH_ERROR_WORDS))

        assertEquals(TakeOverResult.Done(LoginResult.Success), portal.takeOver("12345678901", "pw", confirmed))
    }

    @Test
    fun takeOverCanEndARowWithoutAMacByItsStartTime() = runBlocking {
        val sim = sim(Sim(otherDeviceHolds = true, rowMac = ""))

        val result = portal.takeOver("12345678901", "pw", ActiveSession("13-12-2026 01:06:24", ""))

        assertEquals(TakeOverResult.Done(LoginResult.Success), result)
        assertEquals(1, sim.endPosts)
    }

    @Test
    fun takeOverChecksOnceMoreAfterTheLastLoginBeforeSayingItIsStillOpen() = runBlocking {
        // The slot frees up between the last login and the final look: no wrong "still open".
        val sim = sim(Sim(otherDeviceHolds = true, blockedLogins = 99))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (sim.loginPosts >= 6 && request.method == "GET" && request.path == "/") sim.loggedIn = true
                return sim.dispatch(request)
            }
        }

        // After the sixth login post (the first plus five polls) the session comes up; only the final look sees it.
        val result = portal.takeOver("12345678901", "pw", confirmed)

        assertEquals(TakeOverResult.Done(LoginResult.Success), result)
    }

    @Test
    fun takeOverNeverPostsToAForeignOrigin() = runBlocking {
        val sim = sim(Sim(otherDeviceHolds = true, evilAction = true))

        assertEquals(TakeOverResult.EndFailed, portal.takeOver("12345678901", "pw", confirmed))
        assertEquals(0, sim.endPosts)
        assertEquals(1, sim.loginPosts)
    }

    @Test
    fun takeOverOfAnAlreadyLoggedInDeviceEndsNothing() = runBlocking {
        val sim = sim(Sim(loggedIn = true))

        assertEquals(TakeOverResult.Done(LoginResult.Success), portal.takeOver("12345678901", "pw", confirmed))
        assertEquals(0, sim.endPosts)
    }

    @Test
    fun takeOverWhenTheSlotIsFreeJustLogsIn() = runBlocking {
        val sim = sim(Sim())

        assertEquals(TakeOverResult.Done(LoginResult.Success), portal.takeOver("12345678901", "pw", confirmed))
        assertEquals(0, sim.endPosts)
        assertEquals(1, sim.loginPosts)
    }

    @Test
    fun takeOverStopsOnWrongPassword() = runBlocking {
        val sim = sim(Sim(otherDeviceHolds = true, wrongPassword = true))

        val result = portal.takeOver("12345678901", "bad", confirmed)

        assertTrue(result.toString(), result is TakeOverResult.Done && result.login is LoginResult.WrongCredentials)
        assertEquals(0, sim.endPosts)
    }

    @Test
    fun takeOverOnANetworkErrorIsAnErrorNotACrash() = runBlocking {
        server.shutdown()

        val result = portal.takeOver("12345678901", "pw", confirmed)

        assertTrue(result.toString(), result is TakeOverResult.Done && result.login is LoginResult.Error)
    }

    private companion object {
        const val LIMIT = "limit-session"
        const val OLD = "old"
    }
}
