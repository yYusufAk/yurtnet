package io.github.yyusufak.yurtnet.core

import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuParserTest {
    private fun fixture(): String =
        javaClass.getResource("/fixtures/menu_ankara_2026-12.json")!!.readText()

    private fun file(days: String, month: String = "2026-12") =
        """{"city":"ankara","month":"$month","days":{$days}}"""

    @Test fun parsesMixedItems() {
        val menu = MenuParser.parse(fixture())!!
        assertEquals("ankara", menu.city)
        assertEquals(YearMonth.of(2026, 12), menu.month)
        assertEquals(LocalDate.of(2026, 12, 11), menu.updated)
        assertEquals(3, menu.days.size)

        val d13 = menu.days.getValue(LocalDate.of(2026, 12, 13))
        assertEquals(7, d13.breakfast!!.items.size)
        assertEquals(listOf("Sucuklu Omlet"), d13.breakfast!!.items[0])
        assertEquals(listOf("Domates Çorbası", "Toyga Çorbası"), d13.dinner!!.items[0])
        assertEquals(listOf("Orman Kebabı", "Kuşbaşı Tavuk Tava", "Bezelye Yemeği"), d13.dinner!!.items[1])

        // A plain string and an inner list in the same array.
        val d14 = menu.days.getValue(LocalDate.of(2026, 12, 14))
        assertEquals(listOf(listOf("Haşlanmış Yumurta"), listOf("Simit", "Poğaça"), listOf("Krem Peynir")), d14.breakfast!!.items)
        assertEquals(listOf(listOf("Ezogelin Çorba"), listOf("Makarna", "Pilav"), listOf("Karışık Salata")), d14.dinner!!.items)
    }

    @Test fun badDaySkipped() {
        val json = file(
            """
            "2026-12-01": {"breakfast":["A"]},
            "2026-12-02": "not an object",
            "2026-12-03": {"breakfast":[1,2]},
            "2026-12-04": {"dinner":{"x":1}},
            "2026-12-05": {},
            "yarin": {"breakfast":["B"]},
            "2026-12-06": {"dinner":[["C","D"]]}
            """,
        )
        val menu = MenuParser.parse(json)!!
        assertEquals(setOf(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 6)), menu.days.keys)
        assertNull(menu.days.getValue(LocalDate.of(2026, 12, 1)).dinner)
        assertNull(menu.days.getValue(LocalDate.of(2026, 12, 6)).breakfast)
    }

    @Test fun garbageReturnsNull() {
        assertNull(MenuParser.parse(""))
        assertNull(MenuParser.parse("not json"))
        assertNull(MenuParser.parse("[]"))
        assertNull(MenuParser.parse("{}"))
        assertNull(MenuParser.parse("""{"city":"ankara","days":{}}"""))
        assertNull(MenuParser.parse("""{"city":"ankara","month":"aralik","days":{}}"""))
        assertNull(MenuParser.parse("""{"month":"2026-12","days":{}}"""))
        assertNull(MenuParser.parse("""{"city":"ankara","month":"2026-12"}"""))
        assertNull(MenuParser.parse("""{"city":"ankara","month":"2026-12","days":[]}"""))
        assertNotNull(MenuParser.parse("""{"city":"ankara","month":"2026-12","days":{}}"""))
    }

    @Test fun kcalOptional() {
        val menu = MenuParser.parse(fixture())!!
        val d13 = menu.days.getValue(LocalDate.of(2026, 12, 13))
        assertNull(d13.breakfast!!.kcal)
        assertNull(d13.dinner!!.kcal)
        val d14 = menu.days.getValue(LocalDate.of(2026, 12, 14))
        assertEquals(620, d14.breakfast!!.kcal)
        assertEquals(910, d14.dinner!!.kcal)
        // No kcal object at all, and a day with a single meal.
        val d15 = menu.days.getValue(LocalDate.of(2026, 12, 15))
        assertNull(d15.breakfast!!.kcal)
        assertNull(d15.dinner)
        // Nonsense values are dropped, not fatal.
        val odd = MenuParser.parse(file(""""2026-12-01":{"breakfast":["A"],"kcal":{"breakfast":"many"}},"2026-12-02":{"breakfast":["A"],"kcal":{"breakfast":-5}}"""))!!
        assertNull(odd.days.getValue(LocalDate.of(2026, 12, 1)).breakfast!!.kcal)
        assertNull(odd.days.getValue(LocalDate.of(2026, 12, 2)).breakfast!!.kcal)
    }

    @Test fun datesOutsideMonthIgnored() {
        val menu = MenuParser.parse(
            file(""""2026-11-30":{"breakfast":["A"]},"2026-12-01":{"breakfast":["B"]},"2027-01-01":{"breakfast":["C"]},"2026-12-32":{"breakfast":["D"]}"""),
        )!!
        assertEquals(setOf(LocalDate.of(2026, 12, 1)), menu.days.keys)
    }

    @Test fun blankItemsDropped() {
        val menu = MenuParser.parse(file(""""2026-12-01":{"breakfast":["  A ","",[" ","B"],[]]}"""))!!
        assertEquals(listOf(listOf("A"), listOf("B")), menu.days.getValue(LocalDate.of(2026, 12, 1)).breakfast!!.items)
    }

    @Test fun cityIsLowercasedAndSourceOptional() {
        val menu = MenuParser.parse("""{"city":"Ankara","month":"2026-12","days":{}}""")!!
        assertEquals("ankara", menu.city)
        assertNull(menu.source)
        assertNull(menu.updated)
    }

    @Test fun mealLabelsJoinChoices() {
        val menu = MenuParser.parse(fixture())!!
        val dinner = menu.days.getValue(LocalDate.of(2026, 12, 13)).dinner!!
        assertEquals("Domates Çorbası / Toyga Çorbası", dinner.labels()[0])
        assertEquals("Pembe Sultan", dinner.labels()[3])
    }

    @Test fun previewShowsFirstTwoDinnerItemsOrNothing() {
        val menu = MenuParser.parse(fixture())!!
        assertEquals(
            listOf("Domates Çorbası / Toyga Çorbası", "Orman Kebabı / Kuşbaşı Tavuk Tava / Bezelye Yemeği"),
            dinnerPreview(menu, LocalDate.of(2026, 12, 13)),
        )
        assertTrue(dinnerPreview(menu, LocalDate.of(2026, 12, 15)).isEmpty()) // no dinner that day
        assertTrue(dinnerPreview(menu, LocalDate.of(2026, 12, 20)).isEmpty())
        assertTrue(dinnerPreview(null, LocalDate.of(2026, 12, 13)).isEmpty())
        assertFalse(dinnerPreview(menu, LocalDate.of(2026, 12, 14)).isEmpty())
    }
}

class MenuIndexTest {
    @Test fun parsesCitiesAndMonths() {
        val idx = MenuIndex.parse("""{"cities":{"ankara":["2026-12","2026-11"],"izmir":["2026-12"]}}""")!!
        assertEquals(setOf(YearMonth.of(2026, 12), YearMonth.of(2026, 11)), idx.getValue("ankara"))
        assertEquals(setOf(YearMonth.of(2026, 12)), idx.getValue("izmir"))
    }

    @Test fun emptyIndexIsValid() {
        assertEquals(emptyMap<String, Set<YearMonth>>(), MenuIndex.parse("""{"cities":{}}"""))
    }

    @Test fun garbageReturnsNullAndBadEntriesAreSkipped() {
        assertNull(MenuIndex.parse("nope"))
        assertNull(MenuIndex.parse("{}"))
        assertNull(MenuIndex.parse("""{"cities":[]}"""))
        val idx = MenuIndex.parse("""{"cities":{"ankara":["2026-12","bad",7],"izmir":"x","../etc":["2026-12"]}}""")!!
        assertEquals(setOf(YearMonth.of(2026, 12)), idx["ankara"])
        assertNull(idx["izmir"])
        assertNull(idx["../etc"])
    }
}
