package com.lostnfound.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.lostnfound.app.data.ItemType

/*
 * Brand colours: an electric indigo (decided with the owner: bright and modern, stands out in
 * screenshots). Fixed rather than taken from the wallpaper (Android 12+ dynamic colour), so the app
 * looks the same on every phone, in screenshots and in the demo video.
 * Values are Material 3 tonal steps: tone 40 for light primaries, tone 80 for dark, 90/30 for
 * containers, and near-white/near-black neutrals tinted slightly towards the indigo.
 */

private val Light = lightColorScheme(
    primary = Color(0xFF4F46E5),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE2DFFF),
    onPrimaryContainer = Color(0xFF110068),
    inversePrimary = Color(0xFFC3C0FF),
    secondary = Color(0xFF5C5D72),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE1E0F9),
    onSecondaryContainer = Color(0xFF191A2C),
    tertiary = Color(0xFFA0410D),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDBCC),
    onTertiaryContainer = Color(0xFF351000),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFBF8FF),
    onBackground = Color(0xFF1B1B21),
    surface = Color(0xFFFBF8FF),
    onSurface = Color(0xFF1B1B21),
    surfaceVariant = Color(0xFFE4E1EC),
    onSurfaceVariant = Color(0xFF47464F),
    outline = Color(0xFF787680),
    outlineVariant = Color(0xFFC8C5D0),
    inverseSurface = Color(0xFF303036),
    inverseOnSurface = Color(0xFFF3EFF7),
    surfaceDim = Color(0xFFDCD9E0),
    surfaceBright = Color(0xFFFBF8FF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5F2FA),
    surfaceContainer = Color(0xFFEFEDF4),
    surfaceContainerHigh = Color(0xFFEAE7EF),
    surfaceContainerHighest = Color(0xFFE4E1E9),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFC3C0FF),
    onPrimary = Color(0xFF23159B),
    primaryContainer = Color(0xFF3A2DC9),
    onPrimaryContainer = Color(0xFFE2DFFF),
    inversePrimary = Color(0xFF4F46E5),
    secondary = Color(0xFFC5C4DD),
    onSecondary = Color(0xFF2E2F42),
    secondaryContainer = Color(0xFF444559),
    onSecondaryContainer = Color(0xFFE1E0F9),
    tertiary = Color(0xFFFFB59A),
    onTertiary = Color(0xFF5A1B00),
    tertiaryContainer = Color(0xFF812800),
    onTertiaryContainer = Color(0xFFFFDBCC),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF131318),
    onBackground = Color(0xFFE4E1E9),
    surface = Color(0xFF131318),
    onSurface = Color(0xFFE4E1E9),
    surfaceVariant = Color(0xFF47464F),
    onSurfaceVariant = Color(0xFFC8C5D0),
    outline = Color(0xFF918F9A),
    outlineVariant = Color(0xFF47464F),
    inverseSurface = Color(0xFFE4E1E9),
    inverseOnSurface = Color(0xFF303036),
    surfaceDim = Color(0xFF131318),
    surfaceBright = Color(0xFF39383F),
    surfaceContainerLowest = Color(0xFF0E0E13),
    surfaceContainerLow = Color(0xFF1B1B21),
    surfaceContainer = Color(0xFF1F1F25),
    surfaceContainerHigh = Color(0xFF2A292F),
    surfaceContainerHighest = Color(0xFF35343A),
)

/** The brand colour itself, for places that need it in both themes (app icon, glass button). */
val BrandIndigo = Color(0xFF4F46E5)

@Composable
fun LostnFoundTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}

/*
 * Lost is coral (needs attention), found is green (good news). The same bright labels in light and
 * dark mode, with dark text: both pass 4.5:1 contrast on their own colour.
 */
private val LostLabel = Color(0xFFFF7A45)
private val OnLostLabel = Color(0xFF2A0C00)
private val FoundLabel = Color(0xFF12B76A)
private val OnFoundLabel = Color(0xFF002814)

val ItemType.labelColor: Color get() = if (this == ItemType.LOST) LostLabel else FoundLabel
val ItemType.onLabelColor: Color get() = if (this == ItemType.LOST) OnLostLabel else OnFoundLabel
