package io.github.yyusufak.yurtnet.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import io.github.yyusufak.yurtnet.R

/**
 * Inter, bundled (res/font/inter.ttf, a variable font under the SIL OFL, see docs/licenses). Only the weights 400,
 * 600 and 700 are used (minSdk 26 supports variation settings). Compose's "medium" slot maps to 600 too.
 */
@OptIn(ExperimentalTextApi::class)
val InterFamily = FontFamily(
    Font(R.font.inter, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.inter, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.inter, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.inter, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

private fun style(size: Int, weight: FontWeight, lineHeight: Int, letterSpacing: TextUnit = 0.sp) =
    TextStyle(fontFamily = InterFamily, fontWeight = weight, fontSize = size.sp, lineHeight = lineHeight.sp, letterSpacing = letterSpacing)

/**
 * The design's scale: screen title 22 · quota figure 20 · card title 17 · row title 16 · body 15 · caption/label 13.
 * Mapped onto Material's slots so existing `MaterialTheme.typography.*` call sites pick it up.
 */
internal val YurtNetTypography = Typography(
    headlineMedium = style(22, FontWeight.Bold, 28, (-0.3).sp), // screen title
    headlineSmall = style(22, FontWeight.Bold, 28, (-0.3).sp),
    titleLarge = style(22, FontWeight.Bold, 28, (-0.3).sp),
    titleMedium = style(17, FontWeight.SemiBold, 24), // card title
    titleSmall = style(16, FontWeight.Medium, 22), // row title
    bodyLarge = style(16, FontWeight.Normal, 22),
    bodyMedium = style(15, FontWeight.Normal, 22), // body
    bodySmall = style(13, FontWeight.Normal, 18), // caption
    labelLarge = style(15, FontWeight.SemiBold, 20), // buttons
    labelMedium = style(13, FontWeight.SemiBold, 18),
    labelSmall = style(13, FontWeight.Normal, 18),
    displaySmall = style(20, FontWeight.Bold, 26), // quota figure
)

/** The quota figure style (20, bold). */
val QuotaFigureStyle = style(20, FontWeight.Bold, 26)
