package io.github.yyusufak.yurtnet.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.LocalDateTime

class ActivityTest {
    private fun fixture(name: String): String {
        val stream = checkNotNull(javaClass.getResourceAsStream("/fixtures/$name")) { "missing fixture $name" }
        return stream.use { String(it.readBytes(), Charsets.UTF_8) }
    }

    private fun row(time: LocalDateTime, down: Long, up: Long, dur: Long?) =
        ActivityRow(time, "ÖRNEK YURDU", down, up, dur)

    private val sample = listOf(
        row(LocalDateTime.of(2026, 12, 11, 9, 18), 0, 0, null),
        row(LocalDateTime.of(2026, 12, 10, 7, 49), 1871, 111, 34080),
        row(LocalDateTime.of(2026, 12, 10, 7, 49), 0, 0, 0),
        row(LocalDateTime.of(2026, 12, 9, 15, 30), 0, 0, null),
    )

    @Test
    fun parsesPartialResponse() {
        val page = ActivityParser.parse(fixture("activities_p1.xml"))!!
        assertEquals(10, page.rows.size)
        assertEquals(1, page.page)
        assertEquals(1, page.pageCount)
        assertEquals("ÖRNEK YURDU", page.rows[0].dorm)

        val first = page.rows[0]
        assertEquals(LocalDateTime.of(2026, 12, 11, 20, 1, 0), first.loginTime)
        assertEquals(0L, first.downloadMb)
        assertEquals(0L, first.uploadMb)
        assertNull(first.durationSec)

        val known = page.rows.single { it.loginTime == LocalDateTime.of(2026, 12, 11, 4, 52, 0) && it.downloadMb == 365L }
        assertEquals(919L, known.uploadMb)
        assertEquals(32723L, known.durationSec)
    }

    @Test
    fun acceptsPlainHtmlWithoutCdata() {
        val xml = fixture("activities_p1.xml")
        val start = xml.indexOf("<![CDATA[") + "<![CDATA[".length
        val html = xml.substring(start, xml.indexOf("]]>", start))
        val page = ActivityParser.parse(html)!!
        assertEquals(10, page.rows.size)
        assertEquals(1, page.pageCount)
    }

    @Test
    fun unparseableInputGivesNull() {
        assertNull(ActivityParser.parse("<html><body>nothing</body></html>"))
        assertNull(ActivityParser.parse(""))
    }

    private fun table(headers: List<String>, vararg rows: List<String>): String =
        "<table id=\"sorguSonuclari\"><thead><tr>" + headers.joinToString("") { "<th>$it</th>" } +
            "</tr></thead><tbody id=\"sorguSonuclari_data\">" +
            rows.joinToString("") { r -> "<tr>" + r.joinToString("") { "<td>$it</td>" } + "</tr>" } +
            "</tbody></table>"

    @Test
    fun mapsColumnsByHeaderTextNotPosition() {
        val html = table(
            listOf("Süre(Sn)", "Servis", "Yurt Adı", "Giriş Saati", "Yükleme(MB)", "İndirme(MB)"),
            listOf("32723", "", "TEST YURDU", "11.12.2026 04:52:00", "919", "365"),
            listOf("", "", "TEST YURDU", "11.12.2026 20:01:00", "0", "7"),
        )
        val page = ActivityParser.parse(html)!!
        assertEquals(
            listOf(
                ActivityRow(LocalDateTime.of(2026, 12, 11, 4, 52, 0), "TEST YURDU", 365, 919, 32723),
                ActivityRow(LocalDateTime.of(2026, 12, 11, 20, 1, 0), "TEST YURDU", 7, 0, null),
            ),
            page.rows,
        )
    }

    @Test
    fun missingRequiredHeaderGivesNull() {
        val html = table(
            listOf("Giriş Saati", "Yurt Adı", "Yükleme(MB)", "Süre(Sn)", "Servis"),
            listOf("11.12.2026 04:52:00", "TEST YURDU", "919", "32723", ""),
        )
        assertNull(ActivityParser.parse(html))
    }

    @Test
    fun noRecordsPlaceholderGivesEmptyNonNullPage() {
        val html = "<table id=\"sorguSonuclari\"><thead><tr><th>Giriş Saati</th><th>Yurt Adı</th>" +
            "<th>İndirme(MB)</th><th>Yükleme(MB)</th><th>Süre(Sn)</th><th>Servis</th></tr></thead>" +
            "<tbody id=\"sorguSonuclari_data\"><tr class=\"ui-datatable-empty-message\">" +
            "<td colspan=\"6\">Kayıt bulunamadı.</td></tr></tbody></table>"
        assertEquals(ActivityPage(emptyList(), 1, 1), ActivityParser.parse(html))
    }

    @Test
    fun hidesZeroRowsButKeepsOpenSession() {
        val visible = visibleActivities(sample, showEmpty = false)
        assertEquals(listOf(sample[0], sample[1]), visible)
    }

    @Test
    fun showEmptyKeepsAll() {
        assertEquals(sample, visibleActivities(sample, showEmpty = true))
    }

    @Test
    fun keepsNewestOpenRowEvenWhenNotFirstInList() {
        val older = row(LocalDateTime.of(2026, 12, 9, 8, 0), 0, 0, null)
        val newest = row(LocalDateTime.of(2026, 12, 11, 9, 0), 0, 0, null)
        val used = row(LocalDateTime.of(2026, 12, 10, 8, 0), 5, 5, 100)
        assertEquals(listOf(used, newest), visibleActivities(listOf(older, used, newest), showEmpty = false))
    }

    @Test
    fun hidesNewestZeroRowWithKnownDuration() {
        val newest = row(LocalDateTime.of(2026, 12, 11, 9, 0), 0, 0, 0)
        val used = row(LocalDateTime.of(2026, 12, 10, 8, 0), 5, 5, 100)
        assertEquals(listOf(used), visibleActivities(listOf(newest, used), showEmpty = false))
    }

    @Test
    fun tiedNewestOpenRowsKeepOnlyTheFirst() {
        val t = LocalDateTime.of(2026, 12, 11, 9, 0)
        val first = row(t, 0, 0, null)
        val second = row(t, 0, 0, null)
        val visible = visibleActivities(listOf(first, second), showEmpty = false)
        assertEquals(1, visible.size)
        assertSame(first, visible.single())
    }
}
