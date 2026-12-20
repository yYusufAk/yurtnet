package io.github.yyusufak.yurtnet.core

import java.time.LocalDate

/**
 * Reads one meal from a day page of the menu site (`/<city>/kahvalti?date=…` or `/<city>/aksam?date=…`), the only
 * place there with every choice of an item. The page has one card per meal: a "N. Yemek" heading per item, then one
 * line per choice. Its selected day button carries the date as "21 Aralık 2026"; a page for another day (the site
 * falls back to today for a date it does not have) gives null, as does anything that is not such a page. Sizes are
 * capped like [MenuParser]'s. Nothing here throws.
 */
object DayPage {
    private val MONTHS = listOf(
        "Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık",
    )
    private val SELECTED = Regex("""title="([^"]{1,40})"[^>]*aria-pressed="true"""")
    private val ITEM_HEADING = Regex("""uppercase mb-1\.5">\s*\d{1,2}\. Yemek\s*</p>""")
    private val CHOICE = Regex("""<span class="text-sm text-slate-700 font-medium leading-tight">([^<]{1,300})</span>""")
    private val KCAL = Regex("""text-white font-medium text-xs">(\d{1,4})""")
    private val SCRIPT = Regex("""<script\b.*?</script>""", RegexOption.DOT_MATCHES_ALL)

    fun label(date: LocalDate): String = "${date.dayOfMonth} ${MONTHS[date.monthValue - 1]} ${date.year}"

    fun parse(html: String, date: LocalDate): Meal? {
        val page = SCRIPT.replace(html, "")
        if (SELECTED.find(page)?.groupValues?.get(1) != label(date)) return null
        val parts = ITEM_HEADING.split(page)
        if (parts.size < 2) return null
        val items = parts.drop(1).take(MenuParser.MAX_ITEMS).map { part ->
            CHOICE.findAll(part).map { unescape(it.groupValues[1]).trim().take(MenuParser.MAX_CHARS) }
                .filter { it.isNotEmpty() }.take(MenuParser.MAX_CHOICES).toList()
        }.filter { it.isNotEmpty() }
        if (items.isEmpty()) return null
        val kcal = KCAL.find(parts[0])?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..9999 }
        return Meal(items, kcal)
    }

    private fun unescape(text: String): String = text
        .replace("&#x27;", "'").replace("&#39;", "'").replace("&quot;", "\"")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
}
