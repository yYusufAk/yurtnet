package io.github.yyusufak.yurtnet.core

import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritesTest {
    private val favs = setOf(Favorites.key("Kabak Tatlısı"), Favorites.key("İrmik Helvası"))

    @Test
    fun matchesAFavoriteStoredAsItsDisplayName() {
        assertTrue(Favorites.matches("Sebzeli Çıtır Tavuk + Patates", setOf("Sebzeli Çıtır Tavuk")))
        assertFalse(Favorites.matches("Türlü", setOf("Sebzeli Çıtır Tavuk")))
    }

    @Test fun matchesRegardlessOfCaseAndSpacing() {
        assertTrue(Favorites.matches("KABAK  TATLISI", favs))
        assertTrue(Favorites.matches("irmik helvası", favs))
    }

    @Test fun matchesWithGarnishAround() {
        assertTrue(Favorites.matches("Kabak Tatlısı (Tahinli - Cevizli)", favs))
    }

    @Test fun otherDishesDoNotMatch() {
        assertFalse(Favorites.matches("Kabak Dolması", favs))
        assertFalse(Favorites.matches("Kabak Tatlısı", emptySet()))
        assertFalse(Favorites.matches("Ayran", setOf("")))
    }

    @Test fun findsTheFavouritesOfAMeal() {
        val meal = Meal(listOf(listOf("Düğün Çorba", "Mahluta Çorba"), listOf("Kabak Tatlısı", "Ayran")), null)
        assertEquals(listOf("Kabak Tatlısı"), Favorites.inMeal(meal, favs))
        assertEquals(emptyList<String>(), Favorites.inMeal(null, favs))
    }

    private val zone = ZoneId.of("Europe/Istanbul")
    private fun at(day: Int, h: Int, m: Int) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, zone)

    @Test fun reminderLaterToday() {
        assertEquals(at(16, 15, 50), nextDailyAt(at(16, 9, 0), LocalTime.of(15, 50)))
    }

    @Test fun reminderTomorrowWhenTheTimeHasPassedOrIsNow() {
        assertEquals(at(17, 15, 50), nextDailyAt(at(16, 18, 0), LocalTime.of(15, 50)))
        assertEquals(at(17, 15, 50), nextDailyAt(at(16, 15, 50), LocalTime.of(15, 50)))
    }
}
