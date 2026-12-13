package io.github.yyusufak.yurtnet.core

import java.text.Collator
import java.util.Locale

/** A province: [name] is shown, [key] (lowercase ASCII, e.g. "sanliurfa") names its menu files. */
data class City(val key: String, val name: String)

/** The 81 provinces, sorted by Turkish collation, with the search the city picker uses. */
object Cities {
    private val TR: Locale = Locale.forLanguageTag("tr-TR")

    private val NAMES = listOf(
        "Adana", "Adıyaman", "Afyonkarahisar", "Ağrı", "Aksaray", "Amasya", "Ankara", "Antalya", "Ardahan", "Artvin",
        "Aydın", "Balıkesir", "Bartın", "Batman", "Bayburt", "Bilecik", "Bingöl", "Bitlis", "Bolu", "Burdur", "Bursa",
        "Çanakkale", "Çankırı", "Çorum", "Denizli", "Diyarbakır", "Düzce", "Edirne", "Elazığ", "Erzincan", "Erzurum",
        "Eskişehir", "Gaziantep", "Giresun", "Gümüşhane", "Hakkari", "Hatay", "Iğdır", "Isparta", "İstanbul", "İzmir",
        "Kahramanmaraş", "Karabük", "Karaman", "Kars", "Kastamonu", "Kayseri", "Kilis", "Kırıkkale", "Kırklareli",
        "Kırşehir", "Kocaeli", "Konya", "Kütahya", "Malatya", "Manisa", "Mardin", "Mersin", "Muğla", "Muş", "Nevşehir",
        "Niğde", "Ordu", "Osmaniye", "Rize", "Sakarya", "Samsun", "Şanlıurfa", "Siirt", "Sinop", "Sivas", "Şırnak",
        "Tekirdağ", "Tokat", "Trabzon", "Tunceli", "Uşak", "Van", "Yalova", "Yozgat", "Zonguldak",
    )

    /** All provinces in Turkish alphabetical order (Ç after C, Ş after S, I before İ). */
    val all: List<City> by lazy {
        val collator = Collator.getInstance(TR)
        NAMES.sortedWith(collator).map { City(fold(it), it) }
    }

    private val byKey: Map<String, City> by lazy { all.associateBy { it.key } }

    fun byKey(key: String): City? = byKey[key]

    /** Provinces whose name contains [query], ignoring case the Turkish way and also matching ASCII spellings ("sanliurfa"). */
    fun search(query: String): List<City> {
        val q = fold(query.trim())
        if (q.isEmpty()) return all
        return all.filter { fold(it.name).contains(q) }
    }

    /** Lowercase (Turkish rules: I becomes ı, İ becomes i) with the Turkish letters replaced by their ASCII look-alikes. */
    internal fun fold(text: String): String {
        val lower = text.lowercase(TR)
        val out = StringBuilder(lower.length)
        for (c in lower) {
            out.append(
                when (c) {
                    'ç' -> 'c'
                    'ğ' -> 'g'
                    'ı' -> 'i'
                    'ö' -> 'o'
                    'ş' -> 's'
                    'ü' -> 'u'
                    'â' -> 'a'
                    'î' -> 'i'
                    'û' -> 'u'
                    else -> c
                },
            )
        }
        return out.toString()
    }
}
