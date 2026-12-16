package io.github.yyusufak.yurtnet.core

import java.time.LocalDate
import java.time.LocalTime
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
        assertEquals(listOf("Örnek Omlet"), d13.breakfast!!.items[0])
        assertEquals(listOf("Örnek Çorba A", "Örnek Çorba B"), d13.dinner!!.items[0])
        assertEquals(listOf("Örnek Ana Yemek A", "Örnek Ana Yemek B", "Örnek Ana Yemek C"), d13.dinner!!.items[1])

        // A plain string and an inner list in the same array.
        val d14 = menu.days.getValue(LocalDate.of(2026, 12, 14))
        assertEquals(listOf(listOf("Örnek Yumurta"), listOf("Örnek Simit", "Örnek Poğaça"), listOf("Örnek Krem Peynir")), d14.breakfast!!.items)
        assertEquals(listOf(listOf("Örnek Çorba"), listOf("Örnek Makarna", "Örnek Pilav"), listOf("Örnek Salata")), d14.dinner!!.items)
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

    @Test fun sizesAreCapped() {
        val manyItems = (1..100).joinToString(",") { """"item$it"""" }
        val manyChoices = (1..30).joinToString(",") { """"c$it"""" }
        val long = "x".repeat(500)
        val menu = MenuParser.parse(
            file(""""2026-12-01":{"breakfast":[$manyItems],"dinner":[[$manyChoices],"$long"]}"""),
        )!!
        val day = menu.days.getValue(LocalDate.of(2026, 12, 1))
        assertEquals(MenuParser.MAX_ITEMS, day.breakfast!!.items.size)
        assertEquals("item1", day.breakfast!!.items.first().single())
        assertEquals("item${MenuParser.MAX_ITEMS}", day.breakfast!!.items.last().single())
        assertEquals(MenuParser.MAX_CHOICES, day.dinner!!.items[0].size)
        assertEquals("c1", day.dinner!!.items[0].first())
        assertEquals(MenuParser.MAX_CHARS, day.dinner!!.items[1].single().length)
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
        assertEquals("Örnek Çorba A / Örnek Çorba B", dinner.labels()[0])
        assertEquals("Örnek Tatlı", dinner.labels()[3])
    }

    @Test fun homeShowsBreakfastUntilHalfPastTwelveThenDinner() {
        val menu = MenuParser.parse(
            """{"city":"ankara","month":"2026-12","updated":"2026-12-11","days":{
                "2026-12-13":{"breakfast":["Simit"],"dinner":["Çorba"]},
                "2026-12-14":{"dinner":["Pilav"]}}}""",
        )!!
        fun at(day: Int, h: Int, m: Int) = homeMeal(menu, LocalDate.of(2026, 12, day), LocalTime.of(h, m))
        assertTrue(at(13, 7, 0).breakfast)
        assertEquals(listOf("Simit"), at(13, 12, 29).meal!!.labels())
        assertFalse(at(13, 12, 30).breakfast)
        assertEquals(listOf("Çorba"), at(13, 19, 0).meal!!.labels())
        assertFalse(at(14, 8, 0).breakfast) // no breakfast that day: dinner all day
        assertEquals(listOf("Pilav"), at(14, 8, 0).meal!!.labels())
        assertNull(at(20, 8, 0).meal)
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
