package com.djransom.crewsync.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Crewsync's look: a soft slate blue-grey background, white cards with a light shadow, and a
 * navy bar/rail - the same navy as the daily-report PDF header, so the app and its paperwork
 * match. Picked from the Dec 2026 mockups ("A · Slate blue-grey").
 *
 * Everything on screen reads its colours from this scheme, so changing the look is a change here.
 */
object CrewsyncColors {
    val Navy = Color(0xFF1F3A5F)          // bars, rail, primary buttons, progress
    val NavyDeep = Color(0xFF15293F)
    val Steel = Color(0xFF4A6A8F)         // secondary accents, avatars
    val SteelLight = Color(0xFF7A93B0)
    val Tint = Color(0xFFE6ECF3)          // the page background
    val TintStrong = Color(0xFFDCE4EE)    // chips, selected rows, card header strips
    val TintSoft = Color(0xFFEEF2F7)      // menus, dialogs, sheets
    val Track = Color(0xFFE3E9F0)         // progress tracks, dividers
    val Ink = Color(0xFF1A2230)           // body text
    val InkSoft = Color(0xFF2A3545)
    val Muted = Color(0xFF5B6B80)         // labels, captions (4.5:1 on white)
    val Outline = Color(0xFFB8C3D1)
    val OutlineSoft = Color(0xFFDCE3EB)
    val Danger = Color(0xFFB3261E)
    val Success = Color(0xFF5E7A58)       // daily-log dot, "done"
    val Warm = Color(0xFFB35A1F)          // subs / deliveries on the calendar
}

val CrewsyncLightColors = lightColorScheme(
    primary = CrewsyncColors.Navy,
    onPrimary = Color.White,
    primaryContainer = CrewsyncColors.TintStrong,
    onPrimaryContainer = CrewsyncColors.Navy,
    secondary = CrewsyncColors.Steel,
    onSecondary = Color.White,
    secondaryContainer = CrewsyncColors.TintStrong,
    onSecondaryContainer = CrewsyncColors.Navy,
    tertiary = CrewsyncColors.Warm,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF6E3D6),
    onTertiaryContainer = Color(0xFF6A3410),
    background = CrewsyncColors.Tint,
    onBackground = CrewsyncColors.Ink,
    surface = Color.White,
    onSurface = CrewsyncColors.Ink,
    surfaceVariant = CrewsyncColors.Track,
    onSurfaceVariant = CrewsyncColors.Muted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,          // Card / ElevatedCard container
    surfaceContainer = Color(0xFFF4F7FA),        // text fields, chips
    surfaceContainerHigh = CrewsyncColors.TintSoft,   // dialogs, menus, bottom sheets
    surfaceContainerHighest = CrewsyncColors.Track,
    surfaceTint = CrewsyncColors.Navy,
    inverseSurface = CrewsyncColors.Ink,
    inverseOnSurface = Color.White,
    inversePrimary = Color(0xFFA9C0DC),
    outline = CrewsyncColors.Outline,
    outlineVariant = CrewsyncColors.OutlineSoft,
    error = CrewsyncColors.Danger,
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

/** Cards and buttons get a 14 dp radius (the mockup's), dialogs stay Material's larger one. */
val CrewsyncShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(9.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun CrewsyncTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = CrewsyncLightColors, shapes = CrewsyncShapes, content = content)
}
