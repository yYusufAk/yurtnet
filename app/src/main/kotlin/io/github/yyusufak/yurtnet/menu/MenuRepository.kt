package io.github.yyusufak.yurtnet.menu

import io.github.yyusufak.yurtnet.core.Cities
import io.github.yyusufak.yurtnet.core.DayMenu
import io.github.yyusufak.yurtnet.core.DayPage
import io.github.yyusufak.yurtnet.core.Meal
import io.github.yyusufak.yurtnet.core.MenuIndex
import io.github.yyusufak.yurtnet.core.MenuParser
import io.github.yyusufak.yurtnet.core.MenuWriter
import io.github.yyusufak.yurtnet.core.MonthMenu
import io.github.yyusufak.yurtnet.data.MenuSettings
import io.github.yyusufak.yurtnet.net.await
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Month menus of one province: what is on the phone ([local]: the cached download or the copy bundled in the
 * APK, whichever is newer, with the meals read from the site's day pages on top) and the top-up ([refresh]).
 *
 * [local] never waits for the network, so the screen opens at once. [refresh] fetches `index.json` and, if it
 * lists the month, the month's file from GitHub; it does this at most once per [period] (three hours) per
 * (province, month) ([MenuSettings] keeps the period and the ETag) and only keeps a download that parses and really
 * is that province and month. For the current month it also reads today's and tomorrow's day pages of the menu
 * [site] (four requests, at most once per period per province, whatever came of the last visit), the only place with
 * every choice of an item; GitHub only has the first ones for many provinces, because the site lets a robot read
 * just a few pages a day, while one phone asking for its own province is like a person looking at it. A page that is
 * not that day's ([DayPage]) is ignored, and a 403 or 429 ends the visit. Nothing throws for network trouble
 * (offline, GSBWIFI before login, 404 while the repository has no data): the caller simply keeps what [local] gave.
 *
 * Network policy: HTTPS only, [allowedHost] (`raw.githubusercontent.com`) and the [site]'s host only, redirects off
 * (a redirect is just a failed answer), bodies capped at [MAX_BYTES] (256 KB), a fixed User-Agent and nothing else:
 * no cookies, no account, no device or personal data. The client is a plain one, not bound to the Wi-Fi network:
 * the data is public.
 *
 * Cache: `<dir>/<yyyy-MM>/<city>.json` from GitHub and `<dir>/live/<yyyy-MM>/<city>.json` from the day pages (same
 * format; each of its meals replaces that meal of the GitHub file), written through a temp file and an atomic rename.
 * [bundled] reads an asset by path (`menus/<yyyy-MM>/<city>.json`) and gives null when there is none.
 */
class MenuRepository(
    private val dir: File,
    private val bundled: (String) -> String?,
    http: OkHttpClient,
    private val memory: MenuSettings,
    private val now: () -> LocalDateTime,
    private val site: HttpUrl? = null,
    private val baseUrl: HttpUrl = BASE_URL.toHttpUrl(),
    private val allowedHost: String = HOST,
    private val httpsOnly: Boolean = true,
) {
    private val client: OkHttpClient = http.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /** One refresh at a time, so two screens (or a quick re-open) never write the same file together. */
    private val lock = Mutex()

    /** Results of [local] until a download of that file lands (the screens ask again and again); guarded by itself. */
    private val localMemo = HashMap<Pair<String, YearMonth>, MonthMenu?>()
    private var memoVersion = 0

    /** This period's answer about `index.json`, so several months cost one request. Used under [lock] only. */
    private var indexMemo: Pair<String, IndexAnswer>? = null

    private var swept = false

    /** What is on the phone for [city] and [month]; null when there is nothing (yet). Reads files only (once per file, then remembered). */
    suspend fun local(city: String, month: YearMonth): MonthMenu? = withContext(Dispatchers.IO) {
        if (!validKey(city)) return@withContext null
        sweepOnce()
        val key = city to month
        val version = synchronized(localMemo) {
            if (localMemo.containsKey(key)) return@withContext localMemo[key]
            memoVersion
        }
        val result = readLocal(city, month)
        synchronized(localMemo) { if (version == memoVersion) localMemo[key] = result }
        result
    }

    private fun readLocal(city: String, month: YearMonth): MonthMenu? {
        val base = readBase(city, month)
        val live = readFile(liveFile(city, month), city, month) ?: return base
        val days = HashMap(base?.days.orEmpty())
        for ((date, day) in live.days) {
            val old = days[date]
            days[date] = DayMenu(date, day.breakfast ?: old?.breakfast, day.dinner ?: old?.dinner)
        }
        return (base ?: live).copy(days = days)
    }

    private fun readBase(city: String, month: YearMonth): MonthMenu? {
        val cached = readCache(city, month)
        val shipped = try {
            bundled("menus/$month/$city.json")
        } catch (e: IOException) {
            null
        }?.let { parseFor(it, city, month) }
        return when {
            cached == null -> shipped
            shipped == null -> cached
            // A freshly installed APK may carry a newer month file than the one downloaded last week.
            (shipped.updated ?: LocalDate.MIN) > (cached.updated ?: LocalDate.MIN) -> shipped
            else -> cached
        }
    }

    /** Tops the cache up from GitHub and the day pages; true when something new was stored (call [local] again). */
    suspend fun refresh(city: String, month: YearMonth): Boolean {
        if (!validKey(city)) return false
        return lock.withLock {
            val at = now()
            val period = period(at)
            val fromGitHub = memory.lastFetch(city, month) != period && try {
                withContext(Dispatchers.IO) {
                    sweepOnce()
                    download(city, month, period)
                }
            } catch (e: IOException) {
                false // offline, timeout, blocked: try again at the next opening
            }
            val fromSite = month == YearMonth.from(at) && visitSite(city, at)
            fromGitHub || fromSite
        }
    }

    /** Reads today's and tomorrow's day pages of [city] into the `live` files; true when one of them changed. */
    private suspend fun visitSite(city: String, at: LocalDateTime): Boolean {
        val site = site ?: return false
        val period = period(at)
        if (memory.lastLive(city) == period) return false
        memory.recordLive(city, period) // whatever comes of it: at most four requests per period
        val today = at.toLocalDate()
        val found = ArrayList<DayMenu>()
        try {
            withContext(Dispatchers.IO) {
                sweepOnce()
                visit@ for (date in listOf(today, today.plusDays(1))) {
                    val meals = arrayOfNulls<Meal>(2)
                    for ((i, page) in listOf("kahvalti", "aksam").withIndex()) {
                        val url = site.newBuilder().addPathSegment(city).addPathSegment(page)
                            .addQueryParameter("date", date.toString()).build()
                        when (val r = get(url, etag = null, host = site.host)) {
                            is Got.Text -> meals[i] = DayPage.parse(r.text, date)
                            Got.Limited -> break@visit // the site wants a break: the rest waits for the next period
                            else -> Unit
                        }
                    }
                    if (meals[0] != null || meals[1] != null) found += DayMenu(date, meals[0], meals[1])
                }
            }
        } catch (e: IOException) {
            // offline or cut off halfway: keep what came
        }
        var changed = false
        for ((month, days) in found.groupBy { YearMonth.from(it.date) }) {
            try {
                if (storeLive(city, month, days, today)) changed = true
            } catch (e: IOException) {
                // a full disk: the GitHub menu stays
            }
        }
        return changed
    }

    /** Adds [days] to the `live` file of [month], dropping its days before yesterday; true when the file changed. */
    private fun storeLive(city: String, month: YearMonth, days: List<DayMenu>, today: LocalDate): Boolean {
        val target = liveFile(city, month)
        val old = readFile(target, city, month)?.days.orEmpty()
        val merged = old.filterKeys { !it.isBefore(today.minusDays(1)) } + days.associateBy { it.date }
        if (merged == old) return false
        write(target, MenuWriter.write(city, month, today, merged))
        synchronized(localMemo) {
            memoVersion++
            localMemo.remove(city to month)
        }
        return true
    }

    private suspend fun download(city: String, month: YearMonth, now: String): Boolean {
        val index = when (val answer = indexAnswer(now)) {
            is IndexAnswer.Listed -> answer.index
            IndexAnswer.Missing -> {
                memory.recordFetch(city, month, now, etag = null)
                return false
            }
            IndexAnswer.Retry -> return false
        }
        if (month !in index[city].orEmpty()) {
            memory.recordFetch(city, month, now, etag = null)
            return false
        }
        val cached = readCache(city, month)
        val etag = if (cached != null) memory.etag(city, month) else null
        return when (val r = get(baseUrl.resolve("$month/$city.json")!!, etag)) {
            is Got.Text -> {
                if (MenuParser.parse(r.text) == null) return false // not a menu file at all: ask again later
                if (parseFor(r.text, city, month) == null) {
                    memory.recordFetch(city, month, now, etag = null) // a menu, but for another place or month
                    return false
                }
                write(file(city, month), r.text)
                synchronized(localMemo) {
                    memoVersion++ // what [local] remembered is out of date
                    localMemo.remove(city to month)
                }
                memory.recordFetch(city, month, now, r.etag)
                true
            }
            Got.NotModified -> {
                memory.recordFetch(city, month, now, etag)
                false
            }
            Got.NotFound, Got.TooLarge -> {
                memory.recordFetch(city, month, now, etag = null)
                false
            }
            Got.Error, Got.Limited -> false
        }
    }

    private sealed interface IndexAnswer {
        data class Listed(val index: Map<String, Set<YearMonth>>) : IndexAnswer

        /** 404 or too large: there is no usable index (yet). */
        data object Missing : IndexAnswer

        /** Network trouble or not an index at all (e.g. a login page): ask again later. */
        data object Retry : IndexAnswer
    }

    /** `index.json`, asked for at most once a period by this process (definite answers only). */
    private suspend fun indexAnswer(now: String): IndexAnswer {
        indexMemo?.let { (day, answer) -> if (day == now) return answer }
        val answer = when (val r = get(baseUrl.resolve("index.json")!!, etag = null)) {
            is Got.Text -> MenuIndex.parse(r.text)?.let { IndexAnswer.Listed(it) } ?: return IndexAnswer.Retry
            Got.NotFound, Got.TooLarge -> IndexAnswer.Missing
            Got.NotModified, Got.Error, Got.Limited -> return IndexAnswer.Retry
        }
        indexMemo = now to answer
        return answer
    }

    private sealed interface Got {
        data class Text(val text: String, val etag: String?) : Got
        data object NotModified : Got
        data object NotFound : Got
        data object TooLarge : Got

        /** 403 or 429: asked too often. */
        data object Limited : Got
        data object Error : Got
    }

    private suspend fun get(url: HttpUrl, etag: String?, host: String = allowedHost): Got {
        if ((httpsOnly && !url.isHttps) || url.host != host) throw IOException("Blocked address")
        val request = Request.Builder().url(url)
            .header("User-Agent", USER_AGENT)
            .apply { if (etag != null) header("If-None-Match", etag) }
            .build()
        return client.newCall(request).await().use { r ->
            when (r.code) {
                304 -> Got.NotModified
                404 -> Got.NotFound
                403, 429 -> Got.Limited
                200 -> {
                    val source = r.body?.source() ?: throw IOException("Empty response")
                    source.request(MAX_BYTES + 1)
                    if (source.buffer.size > MAX_BYTES) Got.TooLarge else Got.Text(source.readUtf8(), r.header("ETag"))
                }
                else -> Got.Error // 3xx (redirects are not followed), 429, 5xx ...
            }
        }
    }

    /** Deletes the temp files a crash may have left behind; once per process, before the first read or write. */
    private fun sweepOnce() {
        synchronized(this) {
            if (swept) return
            swept = true
        }
        try {
            dir.walkTopDown().maxDepth(3)
                .filter { it.isFile && it.name.startsWith("menu-") && it.name.endsWith(".tmp") }
                .forEach { it.delete() }
        } catch (e: SecurityException) {
            // nothing to clean then
        }
    }

    private fun file(city: String, month: YearMonth) = File(File(dir, month.toString()), "$city.json")

    private fun liveFile(city: String, month: YearMonth) = File(File(File(dir, "live"), month.toString()), "$city.json")

    private fun readCache(city: String, month: YearMonth): MonthMenu? = readFile(file(city, month), city, month)

    private fun readFile(f: File, city: String, month: YearMonth): MonthMenu? {
        return try {
            if (!f.isFile || f.length() > MAX_BYTES) null else parseFor(f.readText(), city, month)
        } catch (e: IOException) {
            null
        }
    }

    /** The parsed month if the file really is [city]'s [month]; a misplaced file must never show as another place's menu. */
    private fun parseFor(text: String, city: String, month: YearMonth): MonthMenu? =
        MenuParser.parse(text)?.takeIf { it.month == month && it.city == city }

    private fun write(target: File, text: String) {
        val parent = target.parentFile ?: throw IOException("No directory")
        if (!parent.isDirectory && !parent.mkdirs() && !parent.isDirectory) throw IOException("Cannot create $parent")
        val tmp = File.createTempFile("menu-", ".tmp", parent)
        try {
            tmp.writeText(text)
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            tmp.delete() // gone after the move; removes the leftover after a failure
        }
    }

    companion object {
        const val HOST = "raw.githubusercontent.com"
        const val BASE_URL = "https://raw.githubusercontent.com/yYusufAk/yurtnet/main/menus/"
        const val USER_AGENT = "YurtNet"
        const val MAX_BYTES = 256L * 1024

        /** Three-hour periods ("2026-12-20T09"): GitHub and the site are asked at most once in each. */
        fun period(at: LocalDateTime): String = "%sT%02d".format(at.toLocalDate(), at.hour / 3 * 3)

        /** Keys name files and URL parts: only what [Cities] can produce passes (so never a path or a query). */
        fun validKey(city: String): Boolean = Cities.byKey(city) != null
    }
}
