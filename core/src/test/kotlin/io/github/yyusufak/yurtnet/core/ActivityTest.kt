package io.github.yyusufak.yurtnet.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        val page = ActivityParser.parse(fixture("activities_p1.xml"))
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
        val page = ActivityParser.parse(html)
        assertEquals(10, page.rows.size)
        assertEquals(1, page.pageCount)
    }

    @Test
    fun unparseableInputGivesEmptyPage() {
        assertEquals(ActivityPage(emptyList(), 1, 1), ActivityParser.parse("<html><body>nothing</body></html>"))
        assertEquals(ActivityPage(emptyList(), 1, 1), ActivityParser.parse(""))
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
}
