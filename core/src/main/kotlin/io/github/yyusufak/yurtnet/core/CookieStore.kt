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
    internal companion object {
        /** One lock for every jar of the process: several PortalClients share the one persisted store. */
        private val lock = Any()

        /** Removes a JSESSIONID that an earlier version persisted (it is never sent). Never throws. */
        fun purgeSessionCookies(store: CookieStore) {
            try {
                synchronized(lock) {
                    val saved = store.load()
                    if (saved.any { it.name == OperationCookieJar.SESSION_COOKIE }) {
                        store.save(saved.filter { it.name != OperationCookieJar.SESSION_COOKIE })
                    }
                }
            } catch (e: Exception) {
                // The store only caches load-balancer cookies; a failing purge is harmless.
            }
        }
    }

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

/**
 * The cookie jar of ONE portal operation: JSESSIONID cookies live only in this object (a fresh web session per
 * operation, see [PortalClient]); every other cookie (BIGipServer load-balancer cookies) goes through the
 * persistent [store]. A JSESSIONID left in the store by an earlier version is never sent.
 */
internal class OperationCookieJar(store: CookieStore) : CookieJar {
    private val persistent = StoreCookieJar(store)
    private val session = mutableListOf<Cookie>()

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val own = synchronized(session) { session.filter { it.expiresAt > now && it.matches(url) } }
        return persistent.loadForRequest(url).filter { it.name != SESSION_COOKIE } + own
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val (mine, others) = cookies.partition { it.name == SESSION_COOKIE }
        if (mine.isNotEmpty()) {
            synchronized(session) {
                session.removeAll { old -> mine.any { it.name == old.name && it.domain == old.domain && it.path == old.path } }
                session += mine
            }
        }
        persistent.saveFromResponse(url, others)
    }

    internal companion object {
        const val SESSION_COOKIE = "JSESSIONID"
    }
}
