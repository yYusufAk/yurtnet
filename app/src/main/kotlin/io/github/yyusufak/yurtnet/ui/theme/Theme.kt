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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

enum class ThemeMode {
    SYSTEM, LIGHT, DARK;

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }
}

/** App colours that Material's scheme has no slot for. */
@Immutable
class YurtNetColors(
    val headerBrush: Brush,
    val headerText: Color,
    /** Behind the header title: lifts its contrast on the darker gradient. Transparent in light mode. */
    val headerScrim: Color,
    val ok: Color,
    val warn: Color,
    val bad: Color,
)

val LocalYurtNetColors = staticCompositionLocalOf<YurtNetColors> { error("YurtNetTheme missing") }

// primary is the colour of text/icon accents (TextButton, OutlinedButton, links): it must read on the cream
// background (#FFF0B3), so it is the dark green; the yellow accent stays the FILLED container (primaryContainer).
internal val LightColors = lightColorScheme(
    primary = LightHeaderText,
    onPrimary = LightSurface,
    primaryContainer = LightAccent,
    onPrimaryContainer = LightOnSurface,
    secondary = LightHeaderText,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightAccent,
    onSurfaceVariant = LightOnSurface,
    secondaryContainer = LightAccent,
    onSecondaryContainer = LightOnSurface,
    error = BadLight,
)

internal val DarkColors = darkColorScheme(
    primary = DarkAccent,
    onPrimary = DarkBackground,
    primaryContainer = DarkAccent,
    onPrimaryContainer = DarkBackground,
    secondary = DarkHeaderText,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurface,
    onSurfaceVariant = DarkOnSurface,
    secondaryContainer = DarkSurface,
    onSecondaryContainer = DarkOnSurface,
    error = BadDark,
)

private val LightExtras = YurtNetColors(
    headerBrush = Brush.horizontalGradient(listOf(LightHeaderStart, LightHeaderEnd)),
    headerText = LightHeaderText,
    headerScrim = Color.Transparent,
    ok = OkLight,
    warn = WarnLight,
    bad = BadLight,
)

private val DarkExtras = YurtNetColors(
    headerBrush = Brush.horizontalGradient(listOf(DarkHeaderStart, DarkHeaderEnd)),
    headerText = DarkHeaderText,
    headerScrim = Color.Black.copy(alpha = 0.55f),
    ok = OkDark,
    warn = WarnDark,
    bad = BadDark,
)

@Composable
fun YurtNetTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (darkTheme) DarkColors else LightColors
    CompositionLocalProvider(LocalYurtNetColors provides if (darkTheme) DarkExtras else LightExtras) {
        MaterialTheme(colorScheme = scheme) {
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
