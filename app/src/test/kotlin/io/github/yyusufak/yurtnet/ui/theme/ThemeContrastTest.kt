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

    private val light get() = LightColors
    private val dark get() = DarkColors

    @Test fun accentTextAndFilledButtonsRead() {
        for ((name, c, ext) in listOf(Triple("light", light, LightPrimaryText), Triple("dark", dark, DarkPrimaryText))) {
            assertReadable("$name accent text on background", ext, c.background)
            assertReadable("$name accent text on surface", ext, c.surface)
            assertReadable("$name primary on surface", c.primary, c.surface)
            assertReadable("$name onPrimary on primary", c.onPrimary, c.primary)
            assertReadable("$name onPrimaryContainer on primaryContainer", c.onPrimaryContainer, c.primaryContainer)
        }
    }

    @Test fun bodyAndSecondaryTextRead() {
        for ((name, c) in listOf("light" to light, "dark" to dark)) {
            assertReadable("$name onBackground", c.onBackground, c.background)
            assertReadable("$name onSurface", c.onSurface, c.surface)
            assertReadable("$name onSurfaceVariant on surfaceVariant", c.onSurfaceVariant, c.surfaceVariant)
            assertReadable("$name onSurfaceVariant on surface", c.onSurfaceVariant, c.surface)
        }
        assertReadable("light text2 on background", LightText2, LightBackground)
        assertReadable("light text3 on background", LightText3, LightBackground)
        assertReadable("light text3 on surface", LightText3, LightSurface)
        assertReadable("dark text2 on background", DarkText2, DarkBackground)
        assertReadable("dark text3 on surface", DarkText3, DarkSurface)
        assertReadable("dark text3 on surface2", DarkText3, DarkSurface2)
    }

    @Test fun statusColoursRead() {
        assertReadable("light social on surface", LightSocial, LightSurface)
        assertReadable("dark social on surface", DarkSocial, DarkSurface)
        assertReadable("light danger on surface", LightDanger, LightSurface)
        assertReadable("dark danger on surface", DarkDanger, DarkSurface)
        assertReadable("light warn on warnContainer", LightWarn, LightWarnContainer)
        assertReadable("dark warn on warnContainer", DarkWarn, DarkWarnContainer)
        assertReadable("light warn on surface", LightWarn, LightSurface)
        assertReadable("dark warn on surface", DarkWarn, DarkSurface)
    }
}
