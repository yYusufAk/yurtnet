package io.github.yyusufak.yurtnet.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import org.jsoup.Jsoup
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * HTTP client for wifi.gsb.gov.tr (Spring Security login + JSF/PrimeFaces pages). See docs/portal-protocol.md.
 *
 * Every top-level operation ([state], [login], [logout], [activities], [takeOver]) runs in a FRESH portal
 * web session: the JSESSIONID of an earlier operation is never sent (it is not even stored), while the
 * BIGipServer load-balancer cookies are persisted in [cookies] as before. Inside one operation cookies flow
 * normally (the JSF ViewState posts need their session). Why: the portal's real state is bound to the IP, not to
 * the cookie, and a remembered JSESSIONID lies in both directions: after a login that ended on the device-limit
 * page it kept redirecting there, and after the portal session was ended elsewhere it kept showing the logged-in
 * home page, so the app believed it was online. The device-limit page itself belongs to the session the login
 * POST created (a fresh session never sees it), hence [takeOver] runs login and end request in one session.
 */
class PortalClient(
    client: OkHttpClient,
    private val cookies: CookieStore,
    private val baseUrl: HttpUrl = "https://wifi.gsb.gov.tr/".toHttpUrl(),
    /** Cumulative moments after the end request at which [takeOver] logs in again. */
    private val takeOverSchedule: List<Long> = TAKE_OVER_SCHEDULE_MS,
    /** Waits between the retries; tests record instead of sleeping. */
    private val wait: suspend (Long) -> Unit = { delay(it) },
    private val logoutClock: LogoutClock = LogoutClock(),
    /** A page that has not come after this long is asked for again on a new connection. */
    private val stallMs: Long = STALL_MS,
) : PortalApi {

    /** The legacy-JSESSIONID purge runs once, on the first operation (an IO thread), under the cookie lock. */
    private val purged = java.util.concurrent.atomic.AtomicBoolean(false)

    private val base: OkHttpClient = client.newBuilder()
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("Accept-Language", ACCEPT_LANGUAGE).build())
        }
        // Network interceptor sees every redirect hop: credentials must never leave the portal origin.
        .addNetworkInterceptor { chain ->
            val url = chain.request().url
            if (url.host != baseUrl.host || url.port != baseUrl.port || url.scheme != baseUrl.scheme) {
                throw IOException("Blocked request to foreign origin: ${url.scheme}://${url.host}:${url.port}")
            }
            chain.proceed(chain.request())
        }
        .build()

    private class Page(val url: HttpUrl, val body: String, val code: Int = 200)

    /** One operation's HTTP session: its own JSESSIONID jar, the persistent BIGip cookies shared through [cookies]. */
    private inner class Session {
        init {
            if (purged.compareAndSet(false, true)) StoreCookieJar.purgeSessionCookies(cookies)
        }

        private val http: OkHttpClient = base.newBuilder().cookieJar(OperationCookieJar(cookies)).build()

        /**
         * The dorm Wi-Fi now and then swallows a request, mostly while the portal opens or closes a session; the
         * connection then hangs until the read timeout although a new one is answered at once. So the first try is
         * short (giving up closes its connection), the second has the full timeouts for a portal that is just slow.
         */
        suspend fun get(url: HttpUrl): Page {
            val request = Request.Builder().url(url).get().build()
            return withTimeoutOrNull(stallMs) { send(request) } ?: send(request)
        }

        suspend fun post(url: HttpUrl, body: RequestBody): Page = send(
            Request.Builder().url(url).post(body)
                .header("Faces-Request", "partial/ajax")
                .header("X-Requested-With", "XMLHttpRequest")
                .build(),
        )

        suspend fun postForm(url: HttpUrl, body: RequestBody): Page = send(Request.Builder().url(url).post(body).build())

        /** Cancellation-aware: cancelling the coroutine cancels the underlying call. */
        private suspend fun send(request: Request): Page = suspendCancellableCoroutine { cont ->
            val call = http.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val page = response.use { Page(it.request.url, it.body?.string().orEmpty(), it.code) }
                        cont.resume(page)
                    } catch (e: IOException) {
                        cont.resumeWithException(e)
                    }
                }
            })
        }
    }

    override suspend fun state(): PortalState = try {
        withContext(Dispatchers.IO) { parsePage(Session().get(baseUrl)) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        PortalState.Unreachable("Ağ hatası: ${e.javaClass.simpleName}")
    } catch (e: Exception) {
        PortalState.Unknown("Beklenmeyen hata: ${e.javaClass.simpleName}")
    }

    override suspend fun login(tc: String, password: String): LoginResult = try {
        withContext(Dispatchers.IO) { loginBlocking(tc, password) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        LoginResult.Error(e)
    }

    override suspend fun resetPassword(username: String, temporary: String, new: String): ResetResult {
        var sent = false
        return try {
            withContext(Dispatchers.IO) {
                val session = Session()
                val page = session.get(baseUrl.resolve("forgetPasswordEdevlet.html")!!)
                val post = JsfForm.resetPost(page.body, username, temporary, new)
                val url = post?.let { page.url.resolve(it.action) }
                if (post == null || url == null) {
                    ResetResult.Error(IllegalStateException("no reset form"))
                } else {
                    sent = true
                    val answer = session.post(url, post.body)
                    if (answer.code in 200..299) JsfForm.resetAnswer(answer.body) else ResetResult.Unconfirmed
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (sent) ResetResult.Unconfirmed else ResetResult.Error(e)
        }
    }

    private fun loginForm(tc: String, password: String): FormBody = FormBody.Builder()
        .add("j_username", tc)
        .add("j_password", password)
        .add("submit", "Giriş")
        .build()

    /** Every login goes through here: none is sent while the portal is still closing our last session. */
    private suspend fun postLogin(session: Session, tc: String, password: String): Page {
        val left = logoutClock.waitMs()
        if (left > 0) wait(left)
        return session.postForm(baseUrl.resolve("j_spring_security_check")!!, loginForm(tc, password))
    }

    private suspend fun loginBlocking(tc: String, password: String): LoginResult {
        val result = loginResultOf(postLogin(Session(), tc, password))
        // A second login of a device that is in fact already logged in lands on the limit page too, while a request
        // in a new web session shows the logged-in home page: then the login stands.
        if (result is LoginResult.DeviceLimit && freshSessionIsLoggedIn()) return LoginResult.Success
        return result
    }

    /** What the answer to a login post means. */
    private fun loginResultOf(page: Page): LoginResult {
        if (page.url.queryParameter("error") != null) {
            val message = errorMessage(page.body)
            return if (message.contains("yanlış", ignoreCase = true)) {
                LoginResult.WrongCredentials(message)
            } else {
                LoginResult.Rejected(message)
            }
        }
        DeviceLimitParser.detect(page.body, page.url.encodedPath)?.let { return LoginResult.DeviceLimit(it.sessions) }
        return when (val state = parsePage(page)) {
            is PortalState.LoggedIn -> LoginResult.Success
            PortalState.LoginRequired -> LoginResult.Rejected("")
            // The quota could not be read, yet this is the logged-in home page: the login worked.
            is PortalState.Unknown ->
                if (HomePageParser.isHomePage(page.body)) LoginResult.Success else LoginResult.Error(IllegalStateException(state.reason))
            is PortalState.Unreachable -> LoginResult.Error(IllegalStateException(state.reason))
        }
    }

    /** A new web session sees the logged-in home page. A failing request counts as "no". */
    private suspend fun freshSessionIsLoggedIn(): Boolean = try {
        parsePage(Session().get(baseUrl)) is PortalState.LoggedIn
    } catch (e: IOException) {
        false
    }

    override suspend fun takeOver(tc: String, password: String, confirmed: ActiveSession): TakeOverResult = try {
        withContext(Dispatchers.IO) { takeOverBlocking(tc, password, confirmed) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        TakeOverResult.Done(LoginResult.Error(e))
    }

    private suspend fun takeOverBlocking(tc: String, password: String, confirmed: ActiveSession): TakeOverResult {
        val session = Session()
        val page = postLogin(session, tc, password)
        val first = loginResultOf(page)
        if (first !is LoginResult.DeviceLimit) return TakeOverResult.Done(first)
        if (freshSessionIsLoggedIn()) return TakeOverResult.Done(LoginResult.Success)
        // Same web session as the login POST: the limit page and its ViewState exist only here.
        val post = JsfForm.endSessionPost(page.body, confirmed)
        if (post == null) {
            val listed = first.sessions
            return if (listed.isNotEmpty() && listed.none { DeviceLimitParser.sameSession(it, confirmed) }) {
                TakeOverResult.ListChanged(listed)
            } else {
                TakeOverResult.EndFailed
            }
        }
        // The action comes from the page: it must stay on the portal (the network interceptor enforces it too).
        val url = page.url.resolve(post.action) ?: return TakeOverResult.EndFailed
        if (url.host != baseUrl.host || url.port != baseUrl.port || url.scheme != baseUrl.scheme) return TakeOverResult.EndFailed
        if (!endSucceeded(session.post(url, post.body))) return TakeOverResult.EndFailed

        // The other session closes with a delay (and single hops may fail meanwhile): retry in fresh sessions.
        var last: LoginResult = LoginResult.Error(IllegalStateException("no login attempted"))
        var elapsed = 0L
        for (at in takeOverSchedule) {
            wait(at - elapsed)
            elapsed = at
            if (freshSessionIsLoggedIn()) return TakeOverResult.Done(LoginResult.Success)
            last = try {
                loginResultOf(postLogin(Session(), tc, password))
            } catch (e: IOException) {
                LoginResult.Error(e)
            }
            if (last !is LoginResult.DeviceLimit && last !is LoginResult.Error) return TakeOverResult.Done(last)
        }
        // One last look: the final login may have landed on the limit page although the session is up by now.
        if (freshSessionIsLoggedIn()) return TakeOverResult.Done(LoginResult.Success)
        return TakeOverResult.Done(last)
    }

    /**
     * The end request counts as done only on a recognisable success: HTTP 2xx and a JSF `<partial-response>` XML
     * document with no top-level `<error>` element (ViewExpired and other server errors arrive that way; text
     * inside an `<update>`'s CDATA, such as a whole page, is ignored), or a redirect to the login page, which the
     * confirm dialog announces. Anything else is a failure, so no credentials are sent for nothing. The exact live
     * answer is unverified (docs/portal-protocol.md).
     */
    private fun endSucceeded(page: Page): Boolean {
        if (page.code !in 200..299) return false
        if (page.url.encodedPath.endsWith("login.html")) return true
        val root = try {
            Jsoup.parse(page.body, "", org.jsoup.parser.Parser.xmlParser()).selectFirst("partial-response")
        } catch (e: Exception) {
            null
        } ?: return false
        return root.children().none { it.tagName() == "error" }
    }

    override suspend fun logout(): Boolean = io(false) {
        // A second round only when the end request got no answer and the portal still shows us logged in.
        endOwnSession() ?: endOwnSession() ?: false
    }

    /** Whether we are logged out now; null when the end request got lost, i.e. it is worth sending again. */
    private suspend fun endOwnSession(): Boolean? {
        val session = Session()
        val home = session.get(baseUrl)
        val body = JsfForm.ajaxBody(home.body, JsfForm.END_SESSION) ?: return isLoggedOut(parsePage(home))
        val answered: Boolean
        val done = try {
            answered = withTimeoutOrNull(stallMs) { session.post(baseUrl.resolve("index.html")!!, body) } != null
            session.get(baseUrl.resolve("logout")!!)
        } finally {
            logoutClock.markEnded() // also when an answer got lost: the portal may have ended the session
        }
        // The goodbye page proves nothing when the end request itself may never have arrived.
        if (answered && (done.url.toString().contains("logout=1") || done.body.contains("logout=1"))) return true
        if (isLoggedOut(parsePage(Session().get(baseUrl)))) return true
        return if (answered) false else null
    }

    private fun isLoggedOut(state: PortalState) = state == PortalState.LoginRequired

    override suspend fun activities(): ActivityPage? = activitiesPage(0)

    /**
     * Page [page] of the list, all inside one web session: the "Son Hareketler Listesi" button first (it also gives
     * the page count and the ViewState), then, for a later page, the table's own paginator request.
     */
    override suspend fun activitiesPage(page: Int): ActivityPage? = io(null) {
        val session = Session()
        val home = session.get(baseUrl).body
        val body = JsfForm.ajaxBody(home, JsfForm.LAST_ACTIONS) ?: return@io null
        val answer = session.post(baseUrl.resolve("index.html")!!, body).body
        val first = ActivityParser.parse(answer) ?: return@io null
        if (page <= 0) return@io first
        if (page >= first.pageCount) return@io null
        val request = JsfForm.activitiesPageBody(answer, first = page * ACTIVITY_PAGE_SIZE, rows = ACTIVITY_PAGE_SIZE) ?: return@io null
        val rows = ActivityParser.parseRows(session.post(baseUrl.resolve(request.action)!!, request.body).body) ?: return@io null
        ActivityPage(rows, page + 1, first.pageCount, first.total)
    }

    private fun parsePage(page: Page): PortalState = HomePageParser.parse(page.body, page.url.encodedPath)

    private fun errorMessage(html: String): String {
        val doc = Jsoup.parse(html)
        val span = doc.select("span.myinfo").firstOrNull { it.attr("style").contains("red") }
            ?: doc.select("span.myinfo").firstOrNull { it.text().contains("yanlış", ignoreCase = true) }
        return span?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: "" // the portal said nothing: the UI then shows only its own (localized) "login rejected"
    }

    private suspend fun <T> io(onFailure: T, block: suspend () -> T): T = try {
        withContext(Dispatchers.IO) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onFailure
    }

    companion object {
        const val ACCEPT_LANGUAGE = "tr-TR,tr"

        const val STALL_MS = 3_000L

        /** Rows per page of the site's activity table. */
        const val ACTIVITY_PAGE_SIZE = 10

        /** Cumulative moments (ms after the end request) at which [takeOver] logs in again. */
        val TAKE_OVER_SCHEDULE_MS: List<Long> = listOf(2_000, 5_000, 10_000, 20_000, 30_000)

        /**
         * Base client: connect 8 s, read 15 s, whole call 30 s (at busy hours the portal has needed 11 s for a TLS
         * handshake alone). The Android app extends it with newBuilder().
         */
        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
