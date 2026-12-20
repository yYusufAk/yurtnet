package io.github.yyusufak.yurtnet.core

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DayPageTest {
    private val day = LocalDate.of(2026, 12, 21)

    private fun button(title: String, selected: Boolean) =
        """<button class="relative" title="$title" aria-label="$title tarihini seç" aria-pressed="$selected"><span>21</span></button>"""

    private fun item(n: Int, vararg choices: String) =
        """<div class="px-4 py-3"><p class="text-[11px] font-semibold tracking-wider text-brand-light uppercase mb-1.5">$n. Yemek</p><div class="space-y-2">""" +
            choices.joinToString("") {
                """<div class="flex"><span class="text-sm text-slate-700 font-medium leading-tight">$it</span><span class="text-[11px]">1<!-- --> kcal</span></div>"""
            } + "</div></div>"

    private fun page(selected: String = "21 Aralık 2026", vararg items: String) =
        "<html><body><script>var x = '<span class=\"text-sm text-slate-700 font-medium leading-tight\">Gizli</span>';</script>" +
            button("20 Aralık 2026", false) + button(selected, true) + button("22 Aralık 2026", false) +
            """<div class="brand-gradient"><span class="text-white font-bold text-lg tracking-wide">Akşam Yemeği</span>""" +
            """<span class="text-white font-medium text-xs">918<!-- --> kcal</span></div>""" + items.joinToString("") + "</body></html>"

    @Test fun readsEveryChoiceOfEveryItem() {
        val meal = DayPage.parse(page(items = arrayOf(item(1, "Yayla Çorba", "Ezogelin Çorba"), item(2, "Erişte"), item(3, "Ali &amp; Veli"))), day)!!
        assertEquals(listOf(listOf("Yayla Çorba", "Ezogelin Çorba"), listOf("Erişte"), listOf("Ali & Veli")), meal.items)
        assertNull(meal.kcal) // the app shows no calories
        assertEquals(listOf("Yayla Çorba / Ezogelin Çorba", "Erişte", "Ali & Veli"), meal.labels())
    }

    @Test fun aPageForAnotherDayIsRefused() {
        assertNull(DayPage.parse(page(selected = "20 Aralık 2026", items = arrayOf(item(1, "Yayla Çorba"))), day))
    }

    @Test fun somethingElseIsRefused() {
        assertNull(DayPage.parse("<html>Just a moment...</html>", day))
        assertNull(DayPage.parse(page(), day)) // the right day but no items
        assertNull(DayPage.parse("", day))
    }

    @Test fun labelsAreTurkishDates() {
        assertEquals("1 Ocak 2027", DayPage.label(LocalDate.of(2027, 1, 1)))
        assertEquals("31 Ağustos 2026", DayPage.label(LocalDate.of(2026, 8, 31)))
    }

    @Test fun sizesAreCapped() {
        val many = (1..60).map { item(it, *Array(15) { c -> "Yemek $it-$c" }) }.toTypedArray()
        val meal = DayPage.parse(page(items = many), day)!!
        assertEquals(MenuParser.MAX_ITEMS, meal.items.size)
        assertEquals(MenuParser.MAX_CHOICES, meal.items[0].size)
    }
}

class MenuWriterTest {
    @Test fun whatIsWrittenReadsBackTheSame() {
        val d = LocalDate.of(2026, 12, 21)
        val days = mapOf(
            d to DayMenu(d, Meal(listOf(listOf("Omlet"), listOf("Zeytinli", "Peynirli Açma")), 645), Meal(listOf(listOf("Yayla \"Çorba\"")), null)),
            d.plusDays(1) to DayMenu(d.plusDays(1), null, Meal(listOf(listOf("Pilav")), 900)),
        )
        val menu = MenuParser.parse(MenuWriter.write("samsun", java.time.YearMonth.of(2026, 12), d, days))!!
        assertEquals("samsun", menu.city)
        assertEquals(d, menu.updated)
        assertEquals(days, menu.days)
    }
}
