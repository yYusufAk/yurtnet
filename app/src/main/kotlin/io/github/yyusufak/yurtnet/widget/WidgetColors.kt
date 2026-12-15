package io.github.yyusufak.yurtnet.widget

import androidx.compose.ui.graphics.Color
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider as GlanceColor
import androidx.glance.color.ColorProviders
import androidx.glance.color.colorProviders
import io.github.yyusufak.yurtnet.ui.theme.*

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
    primary = day(LightPrimary, DarkPrimary),
    onPrimary = day(LightOnPrimary, DarkOnPrimary),
    primaryContainer = day(LightPrimaryContainer, DarkPrimaryContainer),
    onPrimaryContainer = day(LightOnPrimaryContainer, DarkOnPrimaryContainer),
    secondary = day(LightPrimary, DarkPrimary),
    onSecondary = day(LightOnPrimary, DarkOnPrimary),
    secondaryContainer = day(LightSurface, DarkSurface),
    onSecondaryContainer = day(LightOnSurface, DarkOnSurface),
    tertiary = day(LightPrimary, DarkPrimary),
    onTertiary = day(LightOnPrimary, DarkOnPrimary),
    tertiaryContainer = day(LightSurface, DarkSurface),
    onTertiaryContainer = day(LightOnSurface, DarkOnSurface),
    error = day(LightDanger, DarkDanger),
    errorContainer = day(LightSurface, DarkSurface),
    onError = day(LightOnPrimary, DarkOnPrimary),
    onErrorContainer = day(LightDanger, DarkDanger),
    background = day(LightBackground, DarkBackground),
    onBackground = day(LightOnSurface, DarkOnSurface),
    surface = day(LightSurface, DarkSurface),
    onSurface = day(LightOnSurface, DarkOnSurface),
    surfaceVariant = day(LightSurface2, DarkSurface2),
    onSurfaceVariant = day(LightOnSurface, DarkOnSurface),
    outline = day(LightOnSurface, DarkOnSurface),
    inverseOnSurface = day(LightSurface, DarkBackground),
    inverseSurface = day(LightOnSurface, DarkOnSurface),
    inversePrimary = day(DarkPrimary, LightPrimary),
    widgetBackground = day(LightBackground, DarkBackground),
)
