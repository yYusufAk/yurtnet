package io.github.yyusufak.yurtnet.menu

import io.github.yyusufak.yurtnet.core.MenuIndex
import io.github.yyusufak.yurtnet.core.MenuParser
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The menu files shipped in the APK must be readable by the app (scripts/fetch_menu.py writes them). */
class BundledMenusTest {
    private val root = File("src/main/assets/menus")

    @Test fun everyListedMonthParsesWithBothMeals() {
        val index = MenuIndex.parse(File(root, "index.json").readText())!!
        assertTrue(index.isNotEmpty())
        for ((city, months) in index) {
            for (month in months) {
                val menu = MenuParser.parse(File(root, "$month/$city.json").readText())
                assertNotNull("$month/$city", menu)
                assertEquals(city, menu!!.city)
                assertEquals(month, menu.month)
                assertTrue("$month/$city has no days", menu.days.isNotEmpty())
                for (day in menu.days.values) {
                    assertNotNull("${day.date} breakfast", day.breakfast)
                    assertNotNull("${day.date} dinner", day.dinner)
                }
            }
        }
    }
}
