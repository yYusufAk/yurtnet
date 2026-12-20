package io.github.yyusufak.yurtnet.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** One meal: ordered items; each item has one or more choices ("A / B"). [kcal] is optional (sources disagree on it). */
data class Meal(val items: List<List<String>>, val kcal: Int?) {
    /** One display line per item, its choices joined with " / ". */
    fun labels(): List<String> = items.map { it.joinToString(" / ") }
}

data class DayMenu(val date: LocalDate, val breakfast: Meal?, val dinner: Meal?)

data class MonthMenu(
    val city: String,
    val month: YearMonth,
    val source: String?,
    val updated: LocalDate?,
    val days: Map<LocalDate, DayMenu>,
)

/** The first two dinner items of [date] as display lines (the home card), or nothing when there is no dinner. */
/** Breakfast service is over at this time; from then on the home card shows dinner. */
val BREAKFAST_ENDS: LocalTime = LocalTime.of(12, 30)

/** The meal the home card shows: [meal] is null when the day has nothing to show. */
data class HomeMeal(val meal: Meal?, val breakfast: Boolean)

/** Breakfast until [BREAKFAST_ENDS], dinner from then on. A day without a breakfast menu shows dinner all day. */
fun homeMeal(menu: MonthMenu?, date: LocalDate, time: LocalTime): HomeMeal {
    val day = menu?.days?.get(date)
    val breakfast = day?.breakfast?.takeIf { time < BREAKFAST_ENDS && it.labels().isNotEmpty() }
    return if (breakfast != null) HomeMeal(breakfast, true) else HomeMeal(day?.dinner, false)
}

/**
 * Reads one month file of a city (`menus/<yyyy-MM>/<city>.json`, see menus/README.md). Uses kotlinx-serialization's
 * element API, so no generated serializers are needed. Garbage or a file without city/month/days gives null; a
 * single broken day is skipped, as is a day outside the file's month. Sizes are capped: at most [MAX_ITEMS] items per
 * meal (the rest is dropped), [MAX_CHOICES] choices per item (the rest is dropped) and [MAX_CHARS] characters per
 * string (cut off). Nothing here throws.
 */
object MenuParser {
    fun parse(json: String): MonthMenu? {
        val root = try {
            Json.parseToJsonElement(json) as? JsonObject
        } catch (e: IllegalArgumentException) {
            null // SerializationException is an IllegalArgumentException
        } ?: return null
        val city = root.string("city")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        val month = root.string("month")?.let(::yearMonth) ?: return null
        val daysJson = root["days"] as? JsonObject ?: return null
        val days = HashMap<LocalDate, DayMenu>()
        for ((key, value) in daysJson) {
            val date = localDate(key) ?: continue
            if (YearMonth.from(date) != month) continue
            val day = day(date, value) ?: continue
            days[date] = day
        }
        return MonthMenu(
            city = city,
            month = month,
            source = root.string("source")?.takeIf { it.isNotBlank() },
            updated = root.string("updated")?.let(::localDate),
            days = days,
        )
    }

    private fun day(date: LocalDate, element: JsonElement): DayMenu? {
        val obj = element as? JsonObject ?: return null
        val kcal = obj["kcal"] as? JsonObject
        val breakfast = meal(obj["breakfast"], kcal?.get("breakfast"))
        val dinner = meal(obj["dinner"], kcal?.get("dinner"))
        if (breakfast === INVALID || dinner === INVALID) return null
        if (breakfast == null && dinner == null) return null
        return DayMenu(date, breakfast.takeIf { it !== INVALID }, dinner.takeIf { it !== INVALID })
    }

    /** null: the meal is absent (or empty); [INVALID]: present but not readable, which spoils the whole day. */
    private fun meal(items: JsonElement?, kcal: JsonElement?): Meal? {
        if (items == null || items is JsonNull) return null
        val array = items as? JsonArray ?: return INVALID
        val parsed = ArrayList<List<String>>()
        for (item in array) {
            if (parsed.size >= MAX_ITEMS) break // the rest is dropped
            val choices = when (item) {
                is JsonPrimitive -> if (item.isString) listOf(item.content) else return INVALID
                is JsonArray -> item.take(MAX_CHOICES).map { choice -> (choice as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return INVALID }
                else -> return INVALID
            }.map { it.trim().take(MAX_CHARS) }.filter { it.isNotEmpty() }
            if (choices.isNotEmpty()) parsed += choices
        }
        if (parsed.isEmpty()) return null
        val kcalValue = (kcal as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull?.takeIf { it in 1..9999 }
        return Meal(parsed, kcalValue)
    }

    private val INVALID = Meal(emptyList(), null)

    /** Caps that keep a hostile or broken file from filling the screen: items per meal, choices per item, characters per string. */
    const val MAX_ITEMS = 40
    const val MAX_CHOICES = 10
    const val MAX_CHARS = 120

    internal fun yearMonth(text: String): YearMonth? = try {
        YearMonth.parse(text)
    } catch (e: java.time.format.DateTimeParseException) {
        null
    }

    private fun localDate(text: String): LocalDate? = try {
        LocalDate.parse(text)
    } catch (e: java.time.format.DateTimeParseException) {
        null
    }

    private fun JsonObject.string(name: String): String? =
        (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
}

/** Writes days in the format [MenuParser] reads (a choice-less item as a plain string, kcal per meal when known). */
object MenuWriter {
    fun write(city: String, month: YearMonth, updated: LocalDate, days: Map<LocalDate, DayMenu>): String {
        fun items(meal: Meal): JsonElement =
            JsonArray(meal.items.map { if (it.size == 1) JsonPrimitive(it[0]) else JsonArray(it.map(::JsonPrimitive)) })
        return buildJsonObject {
            put("city", city)
            put("month", month.toString())
            put("updated", updated.toString())
            putJsonObject("days") {
                for ((date, day) in days.toSortedMap()) {
                    putJsonObject(date.toString()) {
                        day.breakfast?.let { put("breakfast", items(it)) }
                        day.dinner?.let { put("dinner", items(it)) }
                        val kcal = listOfNotNull(
                            day.breakfast?.kcal?.let { "breakfast" to it },
                            day.dinner?.kcal?.let { "dinner" to it },
                        )
                        if (kcal.isNotEmpty()) putJsonObject("kcal") { kcal.forEach { (meal, value) -> put(meal, value) } }
                    }
                }
            }
        }.toString()
    }
}

/** `menus/index.json`: which months exist for which city (`{"cities":{"ankara":["2026-12"]}}`). */
object MenuIndex {
    private val KEY = Regex("[a-z]{2,30}")

    /** City key to its months; null when the file is not an index. Entries that are not a valid key/month are skipped. */
    fun parse(json: String): Map<String, Set<YearMonth>>? {
        val root = try {
            Json.parseToJsonElement(json) as? JsonObject
        } catch (e: IllegalArgumentException) {
            null
        } ?: return null
        val cities = root["cities"] as? JsonObject ?: return null
        val result = HashMap<String, Set<YearMonth>>()
        for ((key, value) in cities) {
            if (!KEY.matches(key)) continue
            val months = (value as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.let(MenuParser::yearMonth) }
                ?.toSet() ?: continue
            result[key] = months
        }
        return result
    }
}
