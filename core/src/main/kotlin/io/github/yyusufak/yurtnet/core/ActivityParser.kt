package io.github.yyusufak.yurtnet.core

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class ActivityRow(
    val loginTime: LocalDateTime,
    val dorm: String,
    val downloadMb: Long,
    val uploadMb: Long,
    val durationSec: Long?, // empty duration (open session) = null
)

/**
 * One page of the list: [page] (1-based) of [pageCount] pages of 10 rows; [total] is the number of records the site
 * holds (null when the page did not say).
 */
data class ActivityPage(val rows: List<ActivityRow>, val page: Int, val pageCount: Int, val total: Int? = null)

/** Parses the "Son Hareketler" table from a PrimeFaces partial-response or plain HTML. Returns null when the input is not a recognisable table. Never throws. */
object ActivityParser {
    private val TIME_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
    private val CDATA_REGEX = Regex("""<!\[CDATA\[(.*?)]]>""", RegexOption.DOT_MATCHES_ALL)
    private val PAGER_REGEX = Regex("""\((\d+)\s+of\s+(\d+)\)""")
    private val ROW_COUNT_REGEX = Regex("""rowCount\s*:\s*(\d+)""")

    private enum class Col(val label: String) {
        TIME("giriş saati"),
        DORM("yurt adı"),
        DOWN("indirme(mb)"),
        UP("yükleme(mb)"),
        DURATION("süre(sn)"),
    }

    private val labelToCol: Map<String, Col> = Col.entries.associateBy { it.label }

    fun parse(html: String): ActivityPage? = try {
        parseOrThrow(html)
    } catch (e: Exception) {
        null
    }

    private fun parseOrThrow(input: String): ActivityPage? {
        val doc = Jsoup.parse(extractHtml(input))
        val table = doc.getElementById("sorguSonuclari") ?: return null

        val index = mutableMapOf<Col, Int>()
        table.select("thead th").forEachIndexed { i, th ->
            labelToCol[normalize(th.text())]?.let { index.putIfAbsent(it, i) }
        }
        if (Col.entries.any { it !in index }) return null

        val rows = doc.select("tbody#sorguSonuclari_data tr").mapNotNull { toRow(it, index) }

        val pager = table.selectFirst(".ui-paginator-current")?.text()?.let { PAGER_REGEX.find(it) }
        val page = pager?.groupValues?.get(1)?.toIntOrNull() ?: 1
        val pageCount = pager?.groupValues?.get(2)?.toIntOrNull() ?: 1
        val total = ROW_COUNT_REGEX.find(input)?.groupValues?.get(1)?.toIntOrNull()
        return ActivityPage(rows, page, pageCount, total)
    }

    /**
     * The rows of a later page: the answer to a paginator request is only `<tr>` rows (no table, no header), so the
     * columns are taken in the table's fixed order (see [Col]). Null when nothing recognisable is in it. Never throws.
     */
    fun parseRows(answer: String): List<ActivityRow>? = try {
        val table = Jsoup.parse("<table><tbody>" + extractHtml(answer) + "</tbody></table>")
        val index = Col.entries.withIndex().associate { (i, c) -> c to i }
        val rows = table.select("tbody tr").mapNotNull { toRow(it, index) }
        rows.takeIf { it.isNotEmpty() }
    } catch (e: Exception) {
        null
    }

    /** Unwraps the CDATA payload of a partial-response; plain HTML passes through. */
    private fun extractHtml(input: String): String {
        if (!input.contains("<partial-response")) return input
        return CDATA_REGEX.findAll(input).map { it.groupValues[1] }.maxByOrNull { it.length } ?: input
    }

    private fun toRow(tr: Element, index: Map<Col, Int>): ActivityRow? {
        val cells = tr.children().filter { it.tagName() == "td" }.map { clean(it.text()) }
        fun cell(c: Col): String? = cells.getOrNull(index.getValue(c))
        return try {
            ActivityRow(
                loginTime = LocalDateTime.parse(cell(Col.TIME) ?: return null, TIME_FORMAT),
                dorm = cell(Col.DORM) ?: return null,
                downloadMb = toLong(cell(Col.DOWN)) ?: return null,
                uploadMb = toLong(cell(Col.UP)) ?: return null,
                durationSec = cell(Col.DURATION)?.takeIf { it.isNotEmpty() }?.let { toLong(it) ?: return null },
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun toLong(s: String?): Long? = s?.toLongOrNull() ?: s?.toDoubleOrNull()?.toLong()

    private fun clean(s: String): String = s.replace('\u00a0', ' ').trim()

    private fun normalize(s: String): String =
        clean(s).replace(Regex("\\s+"), " ").lowercase(java.util.Locale.forLanguageTag("tr"))
}
