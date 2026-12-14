package io.github.yyusufak.yurtnet.core

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** The portal's "maksimum cihaz hakkı dolu" page: the message and the sessions that hold the account's slot. */
data class DeviceLimitPage(val message: String, val sessions: List<ActiveSession>)

/**
 * Parses the device-limit page (see docs/portal-protocol.md). Recognised by its structure, never by generated ids:
 * a datatable whose rows each hold a form with a PrimeFaces confirm button (`data-pfconfirmcommand`, the
 * "Sonlandır" button). Never throws.
 */
object DeviceLimitParser {
    /** Final URL path of the page; a second, independent way to recognise it. */
    const val PATH_MARKER = "maksimumCihazHakkiDolu"

    /** Null when [html] is not the device-limit page. */
    fun parse(html: String): DeviceLimitPage? = try {
        parseDocument(Jsoup.parse(html))
    } catch (e: Exception) {
        null
    }

    /**
     * Whether a page the portal served is the device-limit page: by the URL path it was served from, or by its
     * structure (a changed URL still works). Sessions are empty when only the URL says so.
     */
    fun detect(html: String, path: String?): DeviceLimitPage? {
        val page = parse(html)
        if (page != null) return page
        return if (path != null && path.contains(PATH_MARKER)) DeviceLimitPage("", emptyList()) else null
    }

    /**
     * Whether [a] and [b] are the same listed session: by MAC, or by start time when a MAC is missing (a row
     * with an unreadable MAC cell must still be endable).
     */
    fun sameSession(a: ActiveSession, b: ActiveSession): Boolean =
        if (a.mac.isNotBlank() && b.mac.isNotBlank()) {
            sameMac(a.mac, b.mac)
        } else {
            // Raw cell text (NBSP, doubled spaces) vs the parser's cleaned text must still match.
            val x = clean(a.startedAt)
            x.isNotEmpty() && x == clean(b.startedAt)
        }

    /** Raw MACs compared without separators and case: "02-00-00-00-00-01" == "02:00:00:00:00:01". */
    fun sameMac(a: String, b: String): Boolean {
        fun norm(s: String) = s.filter { it.isLetterOrDigit() }.lowercase()
        val x = norm(a)
        return x.isNotEmpty() && x == norm(b)
    }

    internal fun parseDocument(doc: Document): DeviceLimitPage? {
        val rows = sessionRows(doc)
        if (rows.isEmpty()) return null
        val sessions = rows.map { row ->
            val cells = row.children().filter { it.tagName() == "td" }.map { clean(it.text()) }
            ActiveSession(startedAt = cells.getOrElse(0) { "" }, mac = cells.getOrElse(1) { "" })
        }
        return DeviceLimitPage(message(doc), sessions)
    }

    /**
     * Datatable body rows that contain a confirm button inside a form. Only the innermost such rows count: the
     * page's markup is sloppy and a lenient parser may nest the datatable inside an outer layout row.
     */
    internal fun sessionRows(doc: Document): List<Element> {
        val withButton = doc.select("tbody tr").filter { it.selectFirst("form button[data-pfconfirmcommand]") != null }
        return withButton.filter { row -> row.select("tr").none { it !== row && it in withButton } }
    }

    private fun message(doc: Document): String =
        doc.selectFirst(".ui-message-error-detail")?.text()?.let(::clean)?.takeIf { it.isNotEmpty() }.orEmpty()

    private fun clean(s: String) = s.replace('\u00a0', ' ').trim().replace(Regex("\\s+"), " ")
}
