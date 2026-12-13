package io.github.yyusufak.yurtnet.res

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** The Turkish (base) and English string files must stay in step: same names, same format placeholders. */
class StringParityTest {
    private val res = File("src/main/res")

    private class Entry(val kind: String, val text: String, val formatted: Boolean)

    private fun load(dir: String): Map<String, Entry> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(res, "$dir/strings.xml"))
        val out = LinkedHashMap<String, Entry>()
        val nodes = doc.documentElement.childNodes
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as? Element ?: continue
            val name = e.getAttribute("name")
            val formatted = e.getAttribute("formatted") != "false"
            when (e.tagName) {
                "string" -> out["string:$name"] = Entry("string", e.textContent, formatted)
                "plurals" -> {
                    val items = e.getElementsByTagName("item")
                    for (j in 0 until items.length) {
                        val item = items.item(j) as Element
                        out["plurals:$name:${item.getAttribute("quantity")}"] = Entry("plurals", item.textContent, formatted)
                    }
                }
                "string-array" -> {
                    val items = e.getElementsByTagName("item")
                    for (j in 0 until items.length) out["array:$name:$j"] = Entry("array", items.item(j).textContent, formatted)
                }
            }
        }
        return out
    }

    /** %1$s, %2$d, %1$.1f, %1$02d, plain %s ...; sorted so the order inside a sentence may differ per language. */
    private fun placeholders(text: String): List<String> =
        Regex("%(?:\\d+\\$)?[-#+ 0,(]*\\d*(?:\\.\\d+)?[a-zA-Z]").findAll(text.replace("%%", "")).map { it.value }.sorted().toList()

    @Test fun englishHasExactlyTheSameNamesAsTheBase() {
        val base = load("values").keys
        val en = load("values-en").keys
        assertEquals("missing in values-en", emptySet<String>(), base - en)
        assertEquals("extra in values-en", emptySet<String>(), en - base)
        assertTrue(base.isNotEmpty())
    }

    @Test fun placeholdersMatch() {
        val base = load("values")
        val en = load("values-en")
        val bad = base.filter { (key, tr) ->
            val other = en[key] ?: return@filter false
            tr.formatted && other.formatted && placeholders(tr.text) != placeholders(other.text)
        }.keys
        assertEquals("placeholder mismatch", emptySet<String>(), bad)
    }

    @Test fun unformattedStringsAreUnformattedInBothLanguages() {
        val base = load("values")
        val en = load("values-en")
        val bad = base.filter { (key, tr) -> en[key]?.let { it.formatted != tr.formatted } == true }.keys
        assertEquals("formatted= differs", emptySet<String>(), bad)
    }

    @Test fun apostrophesAreEscapedOrAbsent() {
        // An unescaped ' makes aapt2 fail on some strings and silently eat text on others; both files must escape.
        for (dir in listOf("values", "values-en")) {
            val raw = File(res, "$dir/strings.xml").readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
            val bad = Regex("(?<!\\\\)'").findAll(raw).count()
            assertEquals("unescaped apostrophes in $dir", 0, bad)
        }
    }

    @Test fun localeConfigListsTheShippedLanguages() {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(res, "xml/locales_config.xml"))
        val tags = doc.getElementsByTagName("locale").let { n -> (0 until n.length).map { (n.item(it) as Element).getAttribute("android:name") } }
        assertEquals(setOf("tr", "en"), tags.toSet())
        assertTrue(File(res, "values-en/strings.xml").exists())
    }
}
