package com.rfwalker.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.rfwalker.app.R
import com.rfwalker.app.settings.ThemeMode

/**
 * IBM Plex Sans (variable, OFL, licence in assets/licenses). Bundled so text is the same width on every phone: the
 * S24's own font is wide and pushed labels into each other. Its digits are all the same width (checked: 600 units
 * each), so live values do not shift sideways as they change.
 */
@OptIn(ExperimentalTextApi::class)
private fun plex(weight: FontWeight) = Font(
    R.font.ibm_plex_sans, weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

val Plex = FontFamily(
    plex(FontWeight.Normal), plex(FontWeight.Medium), plex(FontWeight.SemiBold), plex(FontWeight.Bold),
)

/** Tabular figures where a font offers them as a feature (Plex already has them by default). */
private const val TABULAR = "tnum"

private val base = Typography()

private fun TextStyle.rf() = copy(fontFamily = Plex, fontFeatureSettings = TABULAR)

val RfTypography = Typography(
    displayLarge = base.displayLarge.rf(),
    displayMedium = base.displayMedium.rf().copy(fontSize = 44.sp, fontWeight = FontWeight.SemiBold),
    displaySmall = base.displaySmall.rf(),
    headlineLarge = base.headlineLarge.rf(),
    headlineMedium = base.headlineMedium.rf().copy(fontWeight = FontWeight.SemiBold),
    headlineSmall = base.headlineSmall.rf(),
    titleLarge = base.titleLarge.rf(),
    titleMedium = base.titleMedium.rf().copy(fontWeight = FontWeight.SemiBold),
    titleSmall = base.titleSmall.rf(),
    bodyLarge = base.bodyLarge.rf(),
    bodyMedium = base.bodyMedium.rf(),
    bodySmall = base.bodySmall.rf(),
    labelLarge = base.labelLarge.rf(),
    labelMedium = base.labelMedium.rf(),
    labelSmall = base.labelSmall.rf(),
)

/** Big readable number for field use. */
val BigNumberStyle: TextStyle get() = RfTypography.displayMedium

/** Whether the app draws dark: the app's own choice, or the phone's for System. */
@Composable
fun ThemeMode.isDark(): Boolean = when (this) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun RfWalkerTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (mode.isDark()) darkColorScheme() else lightColorScheme(),
        typography = RfTypography,
        content = content,
    )
}
