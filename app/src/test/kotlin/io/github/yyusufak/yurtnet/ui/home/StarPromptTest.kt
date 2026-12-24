package io.github.yyusufak.yurtnet.ui.home

import io.github.yyusufak.yurtnet.data.AppSettings
import io.github.yyusufak.yurtnet.data.MemoryDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StarPromptTest {
    private val day = 24 * 60 * 60_000L
    private val installed = 1_000 * day

    private fun shown(asks: StarAsks, day: Double) = StarPrompt.shouldShow(asks, installed, installed + (day * this.day).toLong())

    @Test fun firstAskComesFourDaysAfterTheInstall() {
        assertFalse(shown(StarAsks(), 0.0))
        assertFalse(shown(StarAsks(), 3.99))
        assertTrue(shown(StarAsks(), 4.0))
        assertTrue(shown(StarAsks(), 400.0))
    }

    @Test fun notNowBringsItBackOnceTenDaysLater() {
        val once = StarAsks(dismissals = 1, lastDismissedAtMs = installed + 6 * day)
        assertFalse(shown(once, 6.0))
        assertFalse(shown(once, 15.9))
        assertTrue(shown(once, 16.0))
        val twice = StarAsks(dismissals = 2, lastDismissedAtMs = installed + 16 * day)
        assertFalse(shown(twice, 400.0))
    }

    @Test fun neverAgainAfterTheStarButton() = assertFalse(shown(StarAsks(done = true), 400.0))

    @Test fun aClockSetBackAsksNothing() = assertFalse(shown(StarAsks(), -5.0))

    @Test fun theAnswersAreRemembered() = runTest {
        val store = MemoryDataStore()
        assertEquals(StarAsks(), AppSettings(store).starAsks.first())
        AppSettings(store).dismissStar(nowMs = 7)
        assertEquals(StarAsks(1, 7), AppSettings(store).starAsks.first())
        AppSettings(store).dismissStar(nowMs = 9)
        assertEquals(StarAsks(2, 9), AppSettings(store).starAsks.first())
        AppSettings(store).markStarDone()
        assertTrue(AppSettings(store).starAsks.first().done)
    }
}
