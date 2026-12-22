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

    private const val RESET_FORM_ID = "passwordForgetForm"
    private val RESET_BUTTON = listOf("Şifreyi Güncelle", "Update Password")

    /** The AJAX post of the "forgot password" form, or null when the page does not show that form. */
    fun resetPost(page: String, username: String, temporary: String, new: String): AjaxPost? {
        val doc = Jsoup.parse(page)
        val form = doc.getElementById(RESET_FORM_ID) ?: return null
        val wanted = RESET_BUTTON.map { normalize(it) }.toSet()
        val button = form.select("button").firstOrNull { normalize(it.text()) in wanted } ?: return null
        val name = button.attr("name").ifEmpty { button.id() }
        if (name.isEmpty()) return null
        val viewState = viewState(form) ?: viewState(doc) ?: return null
        val body = FormBody.Builder()
            .add("javax.faces.partial.ajax", "true")
            .add("javax.faces.source", name)
            .add("javax.faces.partial.execute", "@all")
            .add("javax.faces.partial.render", "@all")
            .add(name, name)
            .add(RESET_FORM_ID, RESET_FORM_ID)
            .add("$RESET_FORM_ID:usernameForUpdate", username)
            .add("$RESET_FORM_ID:txtGeciciSifre", temporary)
            .add("$RESET_FORM_ID:txtYeniParola", new)
            .add("$RESET_FORM_ID:txtParolaDogrulama", new)
            .add("javax.faces.ViewState", viewState)
            .build()
        return AjaxPost(form.attr("action"), body)
    }

    /**
     * Reads the answer to [resetPost] by PrimeFaces' own message classes. Only an info message or a redirect counts
     * as success; an answer with neither is [ResetResult.Unconfirmed].
     */
    fun resetAnswer(answer: String): ResetResult {
        val html = CDATA.findAll(answer).joinToString("") { it.groupValues[1] }
        val doc = Jsoup.parse(html)
        val refused = doc.select(".ui-messages-error, .ui-messages-fatal, .ui-messages-warn")
        if (refused.isNotEmpty()) {
            return ResetResult.Rejected(refused.first()!!.select("li").joinToString(" ") { it.text() }.trim())
        }
        if (doc.selectFirst(".ui-messages-info") != null) return ResetResult.Success
        if (answer.contains("<redirect ")) return ResetResult.Success
        return ResetResult.Unconfirmed
    }

    /** Id of the activities table (a PrimeFaces DataTable). */
    private const val ACTIVITIES_TABLE = "sorguSonuclari"
    private val CDATA = Regex("""<!\[CDATA\[(.*?)]]>""", RegexOption.DOT_MATCHES_ALL)
    private val VIEW_STATE_UPDATE = Regex("""<update id="[^"]*javax\.faces\.ViewState[^"]*"[^>]*><!\[CDATA\[(.*?)]]></update>""", RegexOption.DOT_MATCHES_ALL)

    /**
     * The PrimeFaces paginator request for the activities table: rows [first] until [first] + [rows], built from the
     * answer to the "Son Hareketler Listesi" button (its ViewState and the table's form). Null when either is missing.
     */
    fun activitiesPageBody(activitiesAnswer: String, first: Int, rows: Int): AjaxPost? {
        val viewState = VIEW_STATE_UPDATE.find(activitiesAnswer)?.groupValues?.get(1)?.trim()
            ?: Jsoup.parse(activitiesAnswer).selectFirst("input[name=javax.faces.ViewState]")?.attr("value")
            ?: return null
        val html = if (activitiesAnswer.contains("<partial-response")) {
            CDATA.findAll(activitiesAnswer).map { it.groupValues[1] }.maxByOrNull { it.length } ?: activitiesAnswer
        } else {
            activitiesAnswer
        }
        // The table sits outside every form on this page: PrimeFaces then posts through the document's first form.
        val doc = Jsoup.parse(html)
        val form = doc.getElementById(ACTIVITIES_TABLE)?.closest("form") ?: doc.selectFirst("form") ?: return null
        val formId = form.id().ifEmpty { return null }
        val body = FormBody.Builder()
            .add("javax.faces.partial.ajax", "true")
            .add("javax.faces.source", ACTIVITIES_TABLE)
            .add("javax.faces.partial.execute", ACTIVITIES_TABLE)
            .add("javax.faces.partial.render", ACTIVITIES_TABLE)
            .add(ACTIVITIES_TABLE, ACTIVITIES_TABLE)
            .add("${ACTIVITIES_TABLE}_pagination", "true")
            .add("${ACTIVITIES_TABLE}_first", first.toString())
            .add("${ACTIVITIES_TABLE}_rows", rows.toString())
            .add("${ACTIVITIES_TABLE}_encodeFeature", "true")
            .add(formId, formId)
            .add("javax.faces.ViewState", viewState)
            .build()
        return AjaxPost(form.attr("action"), body)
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
