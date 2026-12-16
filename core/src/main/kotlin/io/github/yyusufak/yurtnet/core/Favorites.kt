package io.github.yyusufak.yurtnet.core

import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Locale

/** Favourite dishes: how a dish name is remembered and recognised in a menu. */
object Favorites {
    private val TR: Locale = Locale.forLanguageTag("tr-TR")

    /** The form a favourite is stored and compared in: lower case (Turkish rules), letters and digits only. */
    fun key(dish: String): String = dish.lowercase(TR).filter { it.isLetterOrDigit() }

    /**
     * Whether [dish] is one of the [favorites] (names as the user starred them, or bare keys from older versions). Sources add garnish to a name ("Tavuk Külbastı + Patates"),
     * so a dish also matches when it contains a favourite.
     */
    fun matches(dish: String, favorites: Set<String>): Boolean {
        if (favorites.isEmpty()) return false
        val k = key(dish)
        return favorites.any { val f = key(it); f.isNotEmpty() && k.contains(f) }
    }

    /** The dishes of [meal] that are favourites, as the menu writes them. */
    fun inMeal(meal: Meal?, favorites: Set<String>): List<String> =
        meal?.items.orEmpty().flatten().filter { matches(it, favorites) }.distinct()
}

/** The next moment a daily reminder set for [time] is due: today if that is still ahead, else tomorrow. */
fun nextDailyAt(now: ZonedDateTime, time: LocalTime): ZonedDateTime {
    val today = now.toLocalDate().atTime(time).atZone(now.zone)
    return if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(time).atZone(now.zone)
}
