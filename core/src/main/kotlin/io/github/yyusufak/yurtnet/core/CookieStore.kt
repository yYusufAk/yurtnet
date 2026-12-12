package io.github.yyusufak.yurtnet.core

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/** Persistence for portal cookies (JSESSIONID, BIGipServer...). */
interface CookieStore {
    fun load(): List<Cookie>
    fun save(cookies: List<Cookie>)
}

/** Adapts a [CookieStore] to OkHttp's [CookieJar]; expired cookies are dropped, same name/domain/path is replaced. */
internal class StoreCookieJar(private val store: CookieStore) : CookieJar {
    private val lock = Any()

    override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(lock) {
        val now = System.currentTimeMillis()
        store.load().filter { it.expiresAt > now && it.matches(url) }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        synchronized(lock) {
            val now = System.currentTimeMillis()
            fun key(c: Cookie) = Triple(c.name, c.domain, c.path)
            val incoming = cookies.map { key(it) }.toSet()
            val merged = store.load().filter { key(it) !in incoming } + cookies
            store.save(merged.filter { it.expiresAt > now })
        }
    }
}
