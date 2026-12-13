package io.github.yyusufak.yurtnet.core

import okhttp3.FormBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.util.Locale

/** A PrimeFaces AJAX post: [action] is the form's action attribute (not yet resolved against the base URL). */
internal class AjaxPost(val action: String, val body: FormBody)

/** Builds PrimeFaces AJAX button posts; buttons are located by visible text or structure, never by generated ids. */
internal object JsfForm {
    const val FORM_ID = "servisUpdateForm"
    val END_SESSION = listOf("Oturumu Sonlandır", "End Session")
    val LAST_ACTIONS = listOf("Son Hareketler Listesi", "Last Actions List")

    private val TR = Locale.forLanguageTag("tr")
    private val SOURCE = Regex("""\bs\s*:\s*["']([^"']+)["']""")
    private val UPDATE = Regex("""\bu\s*:\s*["']([^"']+)["']""")

    /** Returns the AJAX body for the button whose text matches one of [labels], or null when the form/button/ViewState is missing. */
    fun ajaxBody(homeHtml: String, labels: List<String>): FormBody? {
        val doc = Jsoup.parse(homeHtml)
        val form = doc.getElementById(FORM_ID) ?: return null
        val wanted = labels.map { normalize(it) }.toSet()
        val button = form.select("button").firstOrNull { normalize(it.text()) in wanted } ?: return null
        val name = button.attr("name").ifEmpty { button.id() }
        if (name.isEmpty()) return null
        val viewState = viewState(form) ?: viewState(doc) ?: return null
        return build(source = name, formId = FORM_ID, render = null, viewState = viewState)
    }

    /**
     * The AJAX post of the "Sonlandır" button of the session row that is [confirmed] (same MAC; same start time when
     * a MAC is missing) on the device-limit page, or null when no row is (or no usable button). The ids come from the rendered `PrimeFaces.ab({s:"<button>",u:"<row form>"})` of the button's
     * `data-pfconfirmcommand` (the confirm dialog is client side only, nothing is sent for it); when that cannot
     * be read the button's own name and its form's id stand in. Unverified live, see docs/portal-protocol.md.
     */
    fun endSessionPost(deviceLimitHtml: String, confirmed: ActiveSession): AjaxPost? {
        val doc = Jsoup.parse(deviceLimitHtml)
        val row = DeviceLimitParser.sessionRows(doc).firstOrNull { row ->
            val cells = row.children().filter { it.tagName() == "td" }
            val listed = ActiveSession(cells.getOrNull(0)?.text().orEmpty(), cells.getOrNull(1)?.text().orEmpty())
            DeviceLimitParser.sameSession(listed, confirmed)
        } ?: return null
        val form = row.selectFirst("form") ?: return null
        val button = form.selectFirst("button[data-pfconfirmcommand]") ?: return null
        val command = button.attr("data-pfconfirmcommand")
        val source = SOURCE.find(command)?.groupValues?.get(1) ?: button.attr("name").ifEmpty { button.id() }
        val formId = UPDATE.find(command)?.groupValues?.get(1) ?: form.id().ifEmpty { form.attr("name") }
        if (source.isEmpty() || formId.isEmpty()) return null
        val viewState = viewState(form) ?: viewState(doc) ?: return null
        return AjaxPost(form.attr("action"), build(source, formId, render = formId, viewState = viewState))
    }

    private fun build(source: String, formId: String, render: String?, viewState: String): FormBody =
        FormBody.Builder()
            .add("javax.faces.partial.ajax", "true")
            .add("javax.faces.source", source)
            .add("javax.faces.partial.execute", "@all")
            .apply { if (render != null) add("javax.faces.partial.render", render) }
            .add(source, source)
            .add(formId, formId)
            .add("javax.faces.ViewState", viewState)
            .build()

    private fun viewState(scope: Element): String? = scope.selectFirst("input[name=javax.faces.ViewState]")?.attr("value")

    private fun normalize(s: String) = s.replace('\u00a0', ' ').trim().replace(Regex("\\s+"), " ").lowercase(TR)
}
