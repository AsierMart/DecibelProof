package com.asiermart.decibelproof.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val SlateBg = Color(0xFF0B101B)
val SlateSurface = Color(0xFF131B2E)
val SlateSurfaceElevated = Color(0xFF1B263F)
val SlateOutline = Color(0xFF2D3C5E)

val AcousticTeal = Color(0xFF00E5C3)
val AcousticCyan = Color(0xFF38BDF8)
val WarningAmber = Color(0xFFFFB020)
val AlertCrimson = Color(0xFFFF4D6A)
val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)

private val DecibelDarkScheme = darkColorScheme(
    primary = AcousticTeal,
    onPrimary = Color(0xFF042620),
    primaryContainer = Color(0xFF0A3D35),
    onPrimaryContainer = Color(0xFFA7F3D0),
    secondary = AcousticCyan,
    onSecondary = Color(0xFF052436),
    secondaryContainer = Color(0xFF12324A),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = WarningAmber,
    onTertiary = Color(0xFF311D00),
    error = AlertCrimson,
    onError = Color(0xFF3B0510),
    background = SlateBg,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = SlateOutline
)

@Composable
fun DecibelProofTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DecibelDarkScheme,
        content = content
    )
}
