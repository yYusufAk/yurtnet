package io.github.yyusufak.yurtnet.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

/** WCAG contrast of the colours that carry text; 4.5:1 is the AA minimum for normal text. */
class ThemeContrastTest {
    private fun channel(c: Float): Double = if (c <= 0.03928f) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

    private fun luminance(c: Color): Double = 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)

    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = luminance(a).let { la -> luminance(b).let { lb -> if (la >= lb) la to lb else lb to la } }
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun assertReadable(name: String, fg: Color, bg: Color) {
        val ratio = contrast(fg, bg)
        assertTrue("$name: contrast %.2f < 4.5".format(ratio), ratio >= 4.5)
    }

    @Test fun lightPrimaryAccentTextReadsOnTheBackgroundAndSurface() {
        assertReadable("light primary on background", LightColors.primary, LightColors.background)
        assertReadable("light primary on surface", LightColors.primary, LightColors.surface)
    }

    @Test fun lightFilledContainersKeepTheYellowAndTheirTextReads() {
        assertTrue(LightColors.primaryContainer == LightAccent)
        assertReadable("light onPrimaryContainer on primaryContainer", LightColors.onPrimaryContainer, LightColors.primaryContainer)
    }

    @Test fun darkThemeIsUnchangedAndReadable() {
        assertTrue(DarkColors.primary == DarkAccent)
        assertTrue(DarkColors.primaryContainer == DarkAccent)
        assertReadable("dark primary on background", DarkColors.primary, DarkColors.background)
        assertReadable("dark onPrimaryContainer on primaryContainer", DarkColors.onPrimaryContainer, DarkColors.primaryContainer)
    }

    @Test fun bodyTextReadsInBothThemes() {
        assertReadable("light onBackground", LightColors.onBackground, LightColors.background)
        assertReadable("light onSurface", LightColors.onSurface, LightColors.surface)
        assertReadable("dark onBackground", DarkColors.onBackground, DarkColors.background)
        assertReadable("dark onSurface", DarkColors.onSurface, DarkColors.surface)
    }
}
