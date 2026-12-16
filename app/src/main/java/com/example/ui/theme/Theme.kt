package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val InstrumentDarkColorScheme =
  darkColorScheme(
    primary = ScopeCyan,
    onPrimary = InstrumentBg,
    primaryContainer = ScopeCyanDim,
    onPrimaryContainer = TextPrimary,
    secondary = AcPresentAmber,
    onSecondary = InstrumentBg,
    secondaryContainer = AcPresentSurface,
    onSecondaryContainer = AcPresentAmber,
    tertiary = NoAcTeal,
    onTertiary = InstrumentBg,
    tertiaryContainer = NoAcSurface,
    onTertiaryContainer = NoAcTeal,
    background = InstrumentBg,
    onBackground = TextPrimary,
    surface = InstrumentSurface,
    onSurface = TextPrimary,
    surfaceVariant = InstrumentSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = InstrumentBorder,
    error = AcPresentHot,
    onError = InstrumentBg,
  )

@Composable
fun ACProbeTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = InstrumentDarkColorScheme,
    typography = Typography,
    content = content,
  )
}
