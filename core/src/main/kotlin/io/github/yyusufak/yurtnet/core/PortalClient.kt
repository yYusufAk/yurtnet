package io.github.yyusufak.yurtnet.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

/** HTTP client for wifi.gsb.gov.tr (Spring Security login + JSF/PrimeFaces pages). See docs/portal-protocol.md. */
class PortalClient(
    client: OkHttpClient,
    cookies: CookieStore,
    private val baseUrl: HttpUrl = "https://wifi.gsb.gov.tr/".toHttpUrl(),
) : PortalApi {

    private val http: OkHttpClient = client.newBuilder()
        .cookieJar(StoreCookieJar(cookies))
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("Accept-Language", ACCEPT_LANGUAGE).build())
        }
        .build()

    private class Page(val url: HttpUrl, val body: String)

    override suspend fun state(): PortalState = try {
        withContext(Dispatchers.IO) { HomePageParser.parse(get(baseUrl).body) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        PortalState.Unknown("Ağ hatası: ${e.javaClass.simpleName}")
    }

    override suspend fun login(tc: String, password: String): LoginResult = try {
        withContext(Dispatchers.IO) { loginBlocking(tc, password) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        LoginResult.Error(e)
    }

    private fun loginBlocking(tc: String, password: String): LoginResult {
        val form = FormBody.Builder()
            .add("j_username", tc)
            .add("j_password", password)
            .add("submit", "Giriş")
            .build()
        val page = send(Request.Builder().url(baseUrl.resolve("j_spring_security_check")!!).post(form).build())
        if (page.url.queryParameter("error") != null) {
            val message = errorMessage(page.body)
            return if (message.contains("yanlış", ignoreCase = true)) {
                LoginResult.WrongCredentials(message)
            } else {
                LoginResult.Rejected(message)
            }
        }
        return when (val state = HomePageParser.parse(page.body)) {
            is PortalState.LoggedIn -> LoginResult.Success
            PortalState.LoginRequired -> LoginResult.Rejected("Giriş yapılamadı")
            is PortalState.Unknown -> LoginResult.Error(IllegalStateException(state.reason))
        }
    }

    override suspend fun logout(): Boolean = io(false) {
        val home = get(baseUrl).body
        val body = JsfForm.ajaxBody(home, JsfForm.END_SESSION)
            ?: return@io HomePageParser.parse(home) == PortalState.LoginRequired
        post(baseUrl.resolve("index.html")!!, body)
        val done = get(baseUrl.resolve("logout")!!)
        done.url.toString().contains("logout=1") ||
            done.body.contains("logout=1") ||
            HomePageParser.parse(get(baseUrl).body) == PortalState.LoginRequired
    }

    override suspend fun activities(): ActivityPage? = io(null) {
        val home = get(baseUrl).body
        val body = JsfForm.ajaxBody(home, JsfForm.LAST_ACTIONS) ?: return@io null
        ActivityParser.parse(post(baseUrl.resolve("index.html")!!, body).body)
    }

    private fun errorMessage(html: String): String {
        val doc = Jsoup.parse(html)
        val span = doc.select("span.myinfo").firstOrNull { it.attr("style").contains("red") }
            ?: doc.select("span.myinfo").firstOrNull { it.text().contains("yanlış", ignoreCase = true) }
        return span?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: "Giriş reddedildi"
    }

    private fun get(url: HttpUrl): Page = send(Request.Builder().url(url).get().build())

    private fun post(url: HttpUrl, body: RequestBody): Page = send(
        Request.Builder().url(url).post(body)
            .header("Faces-Request", "partial/ajax")
            .header("X-Requested-With", "XMLHttpRequest")
            .build(),
    )

    private fun send(request: Request): Page = http.newCall(request).execute().use { response ->
        Page(response.request.url, response.body?.string().orEmpty())
    }

    private suspend fun <T> io(onFailure: T, block: () -> T): T = try {
        withContext(Dispatchers.IO) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onFailure
    }

    companion object {
        const val ACCEPT_LANGUAGE = "tr-TR,tr"

        /** Base client: connect 5 s, read 10 s. The Android app extends it with newBuilder(). */
        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
