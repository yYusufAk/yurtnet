package io.github.yyusufak.yurtnet.core

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Parses the wifi.gsb.gov.tr home page (TR or EN) into login state and quota packages. Never throws. */
object HomePageParser {
    private val DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val TIME_REGEX = Regex(
        """(\d+)\s*(?:gn|Day)\s+(\d+)\s*(?:sa|h)\s+(\d+)\s*(?:dk|m)\s+(\d+)\s*(?:sn|s)""",
        RegexOption.IGNORE_CASE,
    )

    private enum class Field(vararg val labels: String) {
        TYPE("Paket Tipi", "Package Type"),
        TOTAL("Toplam Kota (MB)", "Total Quota (MB)"),
        REMAINING("Toplam Kalan Kota (MB)", "Total Remaining Quota (MB)"),
        START("Başlangıç Tarihi", "Start Date"),
        END("Sona Erme Tarihi", "Expiration Date"),
        TIME("Kalan Kota Zamanı", "Remaining Quota Time"),
    }

    private val labelToField: Map<String, Field> =
        Field.entries.flatMap { f -> f.labels.map { normalize(it) to f } }.toMap()

    /**
     * [path] is the URL path the page was served from, when known: the device-limit page is recognised by it
     * ([DeviceLimitParser.PATH_MARKER]) as well as by its structure, so a redesigned page still counts.
     */
    fun parse(html: String, path: String? = null): PortalState = try {
        parseOrThrow(html, path)
    } catch (e: Exception) {
        PortalState.Unknown("Ayrıştırma hatası: ${e.javaClass.simpleName}")
    }

    private fun parseOrThrow(html: String, path: String?): PortalState {
        val doc = Jsoup.parse(html)
        val deviceLimit by lazy { DeviceLimitParser.parseDocument(doc) }
        if (path != null && path.contains(DeviceLimitParser.PATH_MARKER)) {
            return PortalState.DeviceLimit(deviceLimit?.sessions.orEmpty())
        }
        val quotaBlock = doc.getElementById("mainPanel:kotaDisplay")
        if (quotaBlock == null) {
            return when {
                doc.selectFirst("form[action*=j_spring_security_check]") != null -> PortalState.LoginRequired
                deviceLimit != null -> PortalState.DeviceLimit(deviceLimit!!.sessions)
                else -> PortalState.Unknown("Ana sayfa ya da giriş formu bulunamadı")
            }
        }

        val fullName = doc.select("span.myinfo").map { clean(it.text()) }.firstOrNull { it.isNotEmpty() }
            ?: return PortalState.Unknown("Ad soyad okunamadı")

        val groups = collectPackageFields(quotaBlock)
        if (groups.isEmpty()) return PortalState.Unknown("Kota paketi bulunamadı")

        val packages = groups.map { fields ->
            toPackage(fields) ?: return PortalState.Unknown("Kota alanı okunamadı: $fields")
        }
        return PortalState.LoggedIn(fullName, packages)
    }

    /** Splits label/value rows into one field map per package; rows before the first "Paket Tipi" (session info) are skipped. */
    private fun collectPackageFields(block: Element): List<Map<Field, String>> {
        val groups = mutableListOf<MutableMap<Field, String>>()
        for (row in block.select("tr")) {
            val cells = row.children().filter { it.tagName() == "td" || it.tagName() == "th" }
            if (cells.size != 2) continue
            val field = labelToField[normalize(cells[0].text())] ?: continue
            val value = clean(cells[1].text())
            if (field == Field.TYPE) {
                groups += mutableMapOf(Field.TYPE to value)
            } else {
                groups.lastOrNull()?.put(field, value)
            }
        }
        return groups
    }

    private fun toPackage(f: Map<Field, String>): QuotaPackage? {
        val type = when (normalize(f[Field.TYPE] ?: return null)) {
            "toplam", "total" -> PackageType.TOTAL
            "sosyal medya", "social media" -> PackageType.SOCIAL_MEDIA
            else -> return null
        }
        return QuotaPackage(
            type = type,
            totalMb = f[Field.TOTAL]?.toDoubleOrNull() ?: return null,
            remainingMb = f[Field.REMAINING]?.toDoubleOrNull() ?: return null,
            start = parseDate(f[Field.START]) ?: return null,
            end = parseDate(f[Field.END]) ?: return null,
            remainingTimeSec = parseDuration(f[Field.TIME]) ?: return null,
        )
    }

    private fun parseDate(s: String?): LocalDate? {
        if (s == null) return null
        return try { LocalDate.parse(s, DATE_FORMAT) } catch (_: Exception) { null }
    }

    private fun parseDuration(s: String?): Long? {
        val m = TIME_REGEX.matchEntire(s ?: return null) ?: return null
        val (d, h, min, sec) = m.destructured
        return d.toLong() * 86_400 + h.toLong() * 3_600 + min.toLong() * 60 + sec.toLong()
    }

    private fun clean(s: String): String = s.replace('\u00a0', ' ').trim()

    private fun normalize(s: String): String =
        clean(s).trimEnd(':').trim().replace(Regex("\\s+"), " ").lowercase(java.util.Locale.ROOT)
}
