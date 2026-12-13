package io.github.yyusufak.yurtnet.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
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

/** HTTP client for wifi.gsb.gov.tr (Spring Security login + JSF/PrimeFaces pages). See docs/portal-protocol.md. */
class PortalClient(
    client: OkHttpClient,
    private val cookies: CookieStore,
    private val baseUrl: HttpUrl = "https://wifi.gsb.gov.tr/".toHttpUrl(),
) : PortalApi {

    private val http: OkHttpClient = client.newBuilder()
        .cookieJar(StoreCookieJar(cookies))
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

    private class Page(val url: HttpUrl, val body: String)

    override suspend fun state(): PortalState = try {
        withContext(Dispatchers.IO) { parsePage(getHome()) }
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

    private suspend fun loginBlocking(tc: String, password: String): LoginResult {
        val form = FormBody.Builder()
            .add("j_username", tc)
            .add("j_password", password)
            .add("submit", "Giriş")
            .build()
        val page = recoverFromStaleCookie(
            send(Request.Builder().url(baseUrl.resolve("j_spring_security_check")!!).post(form).build()),
        )
        if (page.url.queryParameter("error") != null) {
            val message = errorMessage(page.body)
            return if (message.contains("yanlış", ignoreCase = true)) {
                LoginResult.WrongCredentials(message)
            } else {
                LoginResult.Rejected(message)
            }
        }
        return when (val state = parsePage(page)) {
            is PortalState.LoggedIn -> LoginResult.Success
            PortalState.LoginRequired -> LoginResult.Rejected("Giriş yapılamadı")
            is PortalState.DeviceLimit -> LoginResult.DeviceLimit(state.sessions)
            is PortalState.Unknown -> LoginResult.Error(IllegalStateException(state.reason))
            is PortalState.Unreachable -> LoginResult.Error(IllegalStateException(state.reason))
        }
    }

    override suspend fun logout(): Boolean = io(false) {
        val home = getHome()
        val body = JsfForm.ajaxBody(home.body, JsfForm.END_SESSION)
            ?: return@io isLoggedOut(parsePage(home))
        post(baseUrl.resolve("index.html")!!, body)
        val done = get(baseUrl.resolve("logout")!!)
        done.url.toString().contains("logout=1") ||
            done.body.contains("logout=1") ||
            isLoggedOut(parsePage(get(baseUrl)))
    }

    /** The device-limit page means this device holds no session either: nothing to log out of. */
    private fun isLoggedOut(state: PortalState) = state == PortalState.LoginRequired || state is PortalState.DeviceLimit

    override suspend fun endOtherSession(): Boolean = io(false) {
        val page = getHome()
        if (parsePage(page) !is PortalState.DeviceLimit) return@io false
        val ajax = JsfForm.endSessionPost(page.body) ?: return@io false
        // The action comes from the page: it must stay on the portal (the network interceptor enforces it too).
        val url = page.url.resolve(ajax.action) ?: return@io false
        if (url.host != baseUrl.host || url.port != baseUrl.port || url.scheme != baseUrl.scheme) return@io false
        post(url, ajax.body)
        true
    }

    override suspend fun activities(): ActivityPage? = io(null) {
        val home = getHome().body
        val body = JsfForm.ajaxBody(home, JsfForm.LAST_ACTIONS) ?: return@io null
        ActivityParser.parse(post(baseUrl.resolve("index.html")!!, body).body)
    }

    /**
     * GET of the home page that survives a poisoned session cookie: a login that ended on the device-limit page
     * can leave a JSESSIONID that keeps redirecting there, although the portal session is IP-bound and a request
     * without that cookie sees the logged-in home page (see docs/portal-protocol.md).
     */
    private suspend fun getHome(): Page = recoverFromStaleCookie(get(baseUrl))

    /**
     * [page] ended on the device-limit page: forget the cookies and ask for the home page once more. If that is
     * the logged-in home page the old cookie was stale: the cleared store stays (the new session cookie is kept)
     * and the fresh page is returned. Otherwise the cookies are restored and [page] is returned unchanged, so
     * the real device-limit page (and its ViewState, bound to that session) stays usable.
     */
    private suspend fun recoverFromStaleCookie(page: Page): Page {
        if (parsePage(page) !is PortalState.DeviceLimit) return page
        val saved = cookies.load()
        cookies.save(emptyList())
        var recovered = false
        try {
            val fresh = get(baseUrl)
            if (parsePage(fresh) is PortalState.LoggedIn) {
                recovered = true
                return fresh
            }
        } finally {
            if (!recovered) cookies.save(saved)
        }
        return page
    }

    private fun parsePage(page: Page): PortalState = HomePageParser.parse(page.body, page.url.encodedPath)

    private fun errorMessage(html: String): String {
        val doc = Jsoup.parse(html)
        val span = doc.select("span.myinfo").firstOrNull { it.attr("style").contains("red") }
            ?: doc.select("span.myinfo").firstOrNull { it.text().contains("yanlış", ignoreCase = true) }
        return span?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: "Giriş reddedildi"
    }

    private suspend fun get(url: HttpUrl): Page = send(Request.Builder().url(url).get().build())

    private suspend fun post(url: HttpUrl, body: RequestBody): Page = send(
        Request.Builder().url(url).post(body)
            .header("Faces-Request", "partial/ajax")
            .header("X-Requested-With", "XMLHttpRequest")
            .build(),
    )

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
                    val page = response.use { Page(it.request.url, it.body?.string().orEmpty()) }
                    cont.resume(page)
                } catch (e: IOException) {
                    cont.resumeWithException(e)
                }
            }
        })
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

        /** Base client: connect 5 s, read 10 s, whole call 20 s. The Android app extends it with newBuilder(). */
        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
