package io.github.yyusufak.yurtnet.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

enum class ThemeMode {
    SYSTEM, LIGHT, DARK;

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }
}

/** App colours that Material's scheme has no slot for (see tasarim/YURTNET_TASARIM.md). */
@Immutable
class YurtNetColors(
    /** Accent as text (links, text buttons). */
    val primaryText: Color,
    /** Total quota bar and "ok" accents. */
    val ok: Color,
    /** The social-media quota bar. */
    val social: Color,
    val warn: Color,
    val warnContainer: Color,
    val bad: Color,
    /** Outline of a destructive button. */
    val badLine: Color,
    /** Secondary and tertiary text. */
    val text2: Color,
    val text3: Color,
    /** Hairlines between rows and card borders; [line2] for inputs. */
    val line: Color,
    val line2: Color,
    /** Empty part of a progress bar. */
    val track: Color,
    /** Bottom navigation bar. */
    val nav: Color,
)

val LocalYurtNetColors = staticCompositionLocalOf<YurtNetColors> { error("YurtNetTheme missing") }

internal val LightColors = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightPrimary,
    onSecondary = LightOnPrimary,
    secondaryContainer = LightPrimaryContainer,
    onSecondaryContainer = LightOnPrimaryContainer,
    tertiary = LightSocial,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurface2,
    onSurfaceVariant = LightText2,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightSurface,
    surfaceContainer = LightSurface,
    surfaceContainerHigh = LightSurface2,
    surfaceContainerHighest = LightSurface2,
    outline = LightLine2,
    outlineVariant = LightLine,
    error = LightDanger,
    onError = LightOnPrimary,
)

internal val DarkColors = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkPrimary,
    onSecondary = DarkOnPrimary,
    secondaryContainer = DarkPrimaryContainer,
    onSecondaryContainer = DarkOnPrimaryContainer,
    tertiary = DarkSocial,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurface2,
    onSurfaceVariant = DarkText2,
    surfaceContainerLowest = DarkSurface,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = DarkSurface2,
    surfaceContainerHighest = DarkSurface2,
    outline = DarkLine2,
    outlineVariant = DarkLine,
    error = DarkDanger,
    onError = DarkOnPrimary,
)

private val LightExtras = YurtNetColors(
    primaryText = LightPrimaryText, ok = LightPrimary, social = LightSocial,
    warn = LightWarn, warnContainer = LightWarnContainer, bad = LightDanger, badLine = LightDangerLine,
    text2 = LightText2, text3 = LightText3, line = LightLine, line2 = LightLine2, track = LightTrack, nav = LightNav,
)

private val DarkExtras = YurtNetColors(
    primaryText = DarkPrimaryText, ok = DarkPrimary, social = DarkSocial,
    warn = DarkWarn, warnContainer = DarkWarnContainer, bad = DarkDanger, badLine = DarkDangerLine,
    text2 = DarkText2, text3 = DarkText3, line = DarkLine, line2 = DarkLine2, track = DarkTrack, nav = DarkNav,
)

@Composable
fun YurtNetTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (darkTheme) DarkColors else LightColors
    CompositionLocalProvider(LocalYurtNetColors provides if (darkTheme) DarkExtras else LightExtras) {
        MaterialTheme(colorScheme = scheme, typography = YurtNetTypography) {
            // Material 3 only sets the content colour inside Surface/Card; plain text on the screen background
            // (labels, footnotes) would stay black, unreadable on the dark background.
            CompositionLocalProvider(LocalContentColor provides scheme.onBackground, content = content)
        }
    }
}

object YurtNetTheme {
    val colors: YurtNetColors
        @Composable @ReadOnlyComposable get() = LocalYurtNetColors.current
}
