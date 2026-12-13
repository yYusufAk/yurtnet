package io.github.yyusufak.yurtnet.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.DurationUnits
import java.util.Locale

/** The locale the UI is drawn in (the app language the user picked, else the phone's); reading it recomposes on a change. */
@Composable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/** The unit labels of the current language for [io.github.yyusufak.yurtnet.core.formatDuration]. */
@Composable
fun durationUnits(): DurationUnits = DurationUnits(
    day = stringResource(R.string.duration_day),
    hour = stringResource(R.string.duration_hour),
    minute = stringResource(R.string.duration_minute),
    second = stringResource(R.string.duration_second),
)
