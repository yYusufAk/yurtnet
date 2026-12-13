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

    private fun clean(s: String) = s.replace(' ', ' ').trim().replace(Regex("\\s+"), " ")
}
