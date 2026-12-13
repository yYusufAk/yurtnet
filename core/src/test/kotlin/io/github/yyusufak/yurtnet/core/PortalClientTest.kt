package io.github.yyusufak.yurtnet.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Cookie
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
    fun reusesCookies() = runBlocking {
        server.enqueue(html("login_page.html").addHeader("Set-Cookie", "JSESSIONID=abc123; Path=/; HttpOnly"))
        server.enqueue(html("home_tr.html"))

        portal.state()
        portal.state()

        assertEquals(listOf("JSESSIONID"), store.saved.map { it.name })
        assertEquals("abc123", store.saved.single().value)
        assertNull(next().getHeader("Cookie"))
        assertEquals("JSESSIONID=abc123", next().getHeader("Cookie"))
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
}
