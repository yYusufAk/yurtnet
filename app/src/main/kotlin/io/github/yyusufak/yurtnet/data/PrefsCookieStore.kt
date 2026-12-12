package io.github.yyusufak.yurtnet.data

import android.content.Context
import android.content.SharedPreferences
import io.github.yyusufak.yurtnet.core.CookieStore
import okhttp3.Cookie
import org.json.JSONArray
import org.json.JSONObject

/** Persists portal cookies in private SharedPreferences so sessions survive process restarts. */
class PrefsCookieStore(private val prefs: SharedPreferences) : CookieStore {

    constructor(context: Context) : this(context.getSharedPreferences("portal_cookies", Context.MODE_PRIVATE))

    override fun load(): List<Cookie> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { toCookie(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    override fun save(cookies: List<Cookie>) {
        val arr = JSONArray()
        cookies.forEach { arr.put(toJson(it)) }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private fun toJson(c: Cookie) = JSONObject()
        .put("n", c.name).put("v", c.value).put("d", c.domain).put("p", c.path)
        .put("e", c.expiresAt).put("s", c.secure).put("h", c.httpOnly).put("o", c.hostOnly)

    private fun toCookie(o: JSONObject): Cookie {
        val b = Cookie.Builder().name(o.getString("n")).value(o.getString("v")).path(o.getString("p"))
            .expiresAt(o.getLong("e"))
        if (o.getBoolean("o")) b.hostOnlyDomain(o.getString("d")) else b.domain(o.getString("d"))
        if (o.getBoolean("s")) b.secure()
        if (o.getBoolean("h")) b.httpOnly()
        return b.build()
    }

    private companion object {
        const val KEY = "cookies"
    }
}
