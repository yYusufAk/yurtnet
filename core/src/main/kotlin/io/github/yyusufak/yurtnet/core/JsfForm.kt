package io.github.yyusufak.yurtnet.core

import okhttp3.FormBody
import org.jsoup.Jsoup
import java.util.Locale

/** Builds PrimeFaces AJAX button posts from the home page; buttons are located by visible text, never by generated ids. */
internal object JsfForm {
    const val FORM_ID = "servisUpdateForm"
    val END_SESSION = listOf("Oturumu Sonlandır", "End Session")
    val LAST_ACTIONS = listOf("Son Hareketler Listesi", "Last Actions List")

    private val TR = Locale.forLanguageTag("tr")

    /** Returns the AJAX body for the button whose text matches one of [labels], or null when the form/button/ViewState is missing. */
    fun ajaxBody(homeHtml: String, labels: List<String>): FormBody? {
        val doc = Jsoup.parse(homeHtml)
        val form = doc.getElementById(FORM_ID) ?: return null
        val wanted = labels.map { normalize(it) }.toSet()
        val button = form.select("button").firstOrNull { normalize(it.text()) in wanted } ?: return null
        val name = button.attr("name").ifEmpty { button.id() }
        if (name.isEmpty()) return null
        val viewState = form.selectFirst("input[name=javax.faces.ViewState]")?.attr("value")
            ?: doc.selectFirst("input[name=javax.faces.ViewState]")?.attr("value")
            ?: return null
        return FormBody.Builder()
            .add("javax.faces.partial.ajax", "true")
            .add("javax.faces.source", name)
            .add("javax.faces.partial.execute", "@all")
            .add(name, name)
            .add(FORM_ID, FORM_ID)
            .add("javax.faces.ViewState", viewState)
            .build()
    }

    private fun normalize(s: String) = s.replace('\u00a0', ' ').trim().replace(Regex("\\s+"), " ").lowercase(TR)
}
