package io.github.yyusufak.yurtnet.widget

import androidx.compose.ui.graphics.Color
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider as GlanceColor
import androidx.glance.color.ColorProviders
import androidx.glance.color.colorProviders
import io.github.yyusufak.yurtnet.ui.theme.BadDark
import io.github.yyusufak.yurtnet.ui.theme.BadLight
import io.github.yyusufak.yurtnet.ui.theme.DarkAccent
import io.github.yyusufak.yurtnet.ui.theme.DarkBackground
import io.github.yyusufak.yurtnet.ui.theme.DarkOnSurface
import io.github.yyusufak.yurtnet.ui.theme.DarkSurface
import io.github.yyusufak.yurtnet.ui.theme.LightAccent
import io.github.yyusufak.yurtnet.ui.theme.LightBackground
import io.github.yyusufak.yurtnet.ui.theme.LightOnSurface
import io.github.yyusufak.yurtnet.ui.theme.LightSurface
import io.github.yyusufak.yurtnet.ui.theme.OkDark
import io.github.yyusufak.yurtnet.ui.theme.OkLight

private fun day(light: Color, dark: Color) = ColorProvider(day = light, night = dark)

/** Progress track: the text colour at low alpha, so it stays visible on the cream and on the dark background. */
internal val TrackColor: GlanceColor = ColorProvider(
    day = LightOnSurface.copy(alpha = 0.18f),
    night = DarkOnSurface.copy(alpha = 0.28f),
)

/**
 * The app's palette as a Glance theme. Glance resolves day/night against the system's dark mode when the
 * widget is drawn, so the widget follows the system (not the app's own theme setting, which the launcher
 * process cannot see).
 */
internal val YurtNetGlanceColors: ColorProviders = colorProviders(
    primary = day(LightAccent, DarkAccent),
    onPrimary = day(LightOnSurface, DarkBackground),
    primaryContainer = day(LightAccent, DarkAccent),
    onPrimaryContainer = day(LightOnSurface, DarkBackground),
    secondary = day(OkLight, OkDark),
    onSecondary = day(LightSurface, DarkBackground),
    secondaryContainer = day(LightSurface, DarkSurface),
    onSecondaryContainer = day(LightOnSurface, DarkOnSurface),
    tertiary = day(OkLight, OkDark),
    onTertiary = day(LightSurface, DarkBackground),
    tertiaryContainer = day(LightSurface, DarkSurface),
    onTertiaryContainer = day(LightOnSurface, DarkOnSurface),
    error = day(BadLight, BadDark),
    errorContainer = day(LightSurface, DarkSurface),
    onError = day(LightSurface, DarkBackground),
    onErrorContainer = day(BadLight, BadDark),
    background = day(LightBackground, DarkBackground),
    onBackground = day(LightOnSurface, DarkOnSurface),
    surface = day(LightSurface, DarkSurface),
    onSurface = day(LightOnSurface, DarkOnSurface),
    surfaceVariant = day(LightAccent, DarkSurface),
    onSurfaceVariant = day(LightOnSurface, DarkOnSurface),
    outline = day(LightOnSurface, DarkOnSurface),
    inverseOnSurface = day(LightSurface, DarkBackground),
    inverseSurface = day(LightOnSurface, DarkOnSurface),
    inversePrimary = day(DarkAccent, LightAccent),
    widgetBackground = day(LightBackground, DarkBackground),
)
