/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.cleansweep.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class AppTheme {
    SYSTEM,
    LIGHT,
    DARK,
    DARKER,
    AMOLED
}

/**
 * Semantic accent tokens shared across cards, badges, swipe stamps and summary stats so every
 * theme mode (including AMOLED and Dynamic Color) maintains balanced contrast and calm saturation.
 */
@Immutable
data class SemanticColors(
    val keep: Color,
    val keepContainer: Color,
    val onKeepContainer: Color,
    val keepStrong: Color,
    val keepBorder: Color,
    val delete: Color,
    val deleteContainer: Color,
    val onDeleteContainer: Color,
    val deleteStrong: Color,
    val move: Color,
    val moveContainer: Color,
    val onMoveContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val accentCyan: Color,
    val amoledCardSurface: Color = Color(0xFF0A0D12),
    val amoledCardMuted: Color = Color(0xFF07090D),
    val amoledElevatedPill: Color = Color(0xFF10141B),
    val amoledBarSurface: Color = Color(0xFF040609),
    val amoledDeckMid: Color = Color(0xFF0B0E14),
    val amoledTrack: Color = Color(0xFF171C24),
    val amoledHeroStart: Color = Color(0xFF0A121E)
)

private val LightSemanticColors = SemanticColors(
    keep = Color(0xFF158055),
    keepContainer = Color(0xFFDDF5EA),
    onKeepContainer = Color(0xFF063924),
    keepStrong = Color(0xFF158055),
    keepBorder = Color(0xFF158055),
    delete = Color(0xFFC62828),
    deleteContainer = Color(0xFFFDE4E4),
    onDeleteContainer = Color(0xFF530909),
    deleteStrong = Color(0xFFC62828),
    move = Color(0xFF0E6BA8),
    moveContainer = Color(0xFFDCF0FF),
    onMoveContainer = Color(0xFF062C47),
    warning = Color(0xFFB26A00),
    warningContainer = Color(0xFFFEF0D1),
    onWarningContainer = Color(0xFF472800),
    accentCyan = Color(0xFF0891B2)
)

private val DarkSemanticColors = SemanticColors(
    keep = Color(0xFF52E0A2),
    keepContainer = Color(0xFF103125),
    onKeepContainer = Color(0xFFBDF5DC),
    keepStrong = Color(0xFF17925F),
    keepBorder = Color(0xFF4ADEA0),
    delete = Color(0xFFFF8A80),
    deleteContainer = Color(0xFF391419),
    onDeleteContainer = Color(0xFFFFD8D5),
    deleteStrong = Color(0xFFD63B3B),
    move = Color(0xFF74C7FF),
    moveContainer = Color(0xFF0E2B42),
    onMoveContainer = Color(0xFFCBEAFF),
    warning = Color(0xFFFCD34D),
    warningContainer = Color(0xFF33260C),
    onWarningContainer = Color(0xFFFEF0C3),
    accentCyan = Color(0xFF38BDF8)
)

private val AmoledSemanticColors = DarkSemanticColors.copy(
    keepContainer = Color(0xFF081F17),
    deleteContainer = Color(0xFF260B0F),
    moveContainer = Color(0xFF071B2C),
    warningContainer = Color(0xFF221806)
)

val LocalSemanticColors = staticCompositionLocalOf { LightSemanticColors }

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF1356A4),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8E8FF),
    onPrimaryContainer = Color(0xFF061E3E),
    secondary = Color(0xFF475B73),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE7F6),
    onSecondaryContainer = Color(0xFF0E1D2F),
    tertiary = Color(0xFF0D7377),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFCCF0EE),
    onTertiaryContainer = Color(0xFF022628),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF7F9FC),
    onBackground = Color(0xFF161B22),
    surface = Color(0xFFF7F9FC),
    onSurface = Color(0xFF161B22),
    surfaceVariant = Color(0xFFE0E5EE),
    onSurfaceVariant = Color(0xFF444C58),
    outline = Color(0xFF727A87),
    outlineVariant = Color(0xFFC5CDD9),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF1F5FA),
    surfaceContainer = Color(0xFFEAEFF7),
    surfaceContainerHigh = Color(0xFFE3E9F3),
    surfaceContainerHighest = Color(0xFFDCE3EE)
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF8EC5FF),
    onPrimary = Color(0xFF002F5C),
    primaryContainer = Color(0xFF0F447E),
    onPrimaryContainer = Color(0xFFD8E8FF),
    secondary = Color(0xFFB6C6DB),
    onSecondary = Color(0xFF213144),
    secondaryContainer = Color(0xFF33445A),
    onSecondaryContainer = Color(0xFFDCE7F6),
    tertiary = Color(0xFF6FE3D8),
    onTertiary = Color(0xFF003734),
    tertiaryContainer = Color(0xFF0B4F4B),
    onTertiaryContainer = Color(0xFFBEF5EE),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0E1218),
    onBackground = Color(0xFFE4E8EF),
    surface = Color(0xFF0E1218),
    onSurface = Color(0xFFE4E8EF),
    surfaceVariant = Color(0xFF3E4654),
    onSurfaceVariant = Color(0xFFC1C9D6),
    outline = Color(0xFF8992A1),
    outlineVariant = Color(0xFF3A4250),
    surfaceContainerLowest = Color(0xFF090C11),
    surfaceContainerLow = Color(0xFF151A22),
    surfaceContainer = Color(0xFF1B212B),
    surfaceContainerHigh = Color(0xFF242B37),
    surfaceContainerHighest = Color(0xFF2E3644)
)

private val DarkerColorScheme = darkColorScheme(
    primary = Color(0xFF8EC5FF),
    onPrimary = Color(0xFF002F5C),
    primaryContainer = Color(0xFF0F447E),
    onPrimaryContainer = Color(0xFFD8E8FF),
    secondary = Color(0xFFB6C6DB),
    onSecondary = Color(0xFF213144),
    secondaryContainer = Color(0xFF2A384B),
    onSecondaryContainer = Color(0xFFDCE7F6),
    tertiary = Color(0xFF6FE3D8),
    onTertiary = Color(0xFF003734),
    tertiaryContainer = Color(0xFF0B4F4B),
    onTertiaryContainer = Color(0xFFBEF5EE),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF080A0F),
    onBackground = Color(0xFFE4E8EF),
    surface = Color(0xFF080A0F),
    onSurface = Color(0xFFE4E8EF),
    surfaceVariant = Color(0xFF181C24),
    onSurfaceVariant = Color(0xFFC1C9D6),
    outline = Color(0xFF8992A1),
    outlineVariant = Color(0xFF2D3340),
    surfaceContainerLowest = Color(0xFF050609),
    surfaceContainerLow = Color(0xFF0F1219),
    surfaceContainer = Color(0xFF141821),
    surfaceContainerHigh = Color(0xFF1B202C),
    surfaceContainerHighest = Color(0xFF232937)
)

private val AmoledColorScheme = darkColorScheme(
    primary = Color(0xFF8EC5FF),
    onPrimary = Color(0xFF002F5C),
    primaryContainer = Color(0xFF0F447E),
    onPrimaryContainer = Color(0xFFD8E8FF),
    secondary = Color(0xFFB6C6DB),
    onSecondary = Color(0xFF213144),
    onSecondaryContainer = Color(0xFFDCE7F6),
    tertiary = Color(0xFF6FE3D8),
    onTertiary = Color(0xFF003734),
    tertiaryContainer = Color(0xFF0B4F4B),
    onTertiaryContainer = Color(0xFFBEF5EE),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color.Black,
    onBackground = Color(0xFFE4E8EF),
    surface = Color.Black,
    onSurface = Color(0xFFE4E8EF),
    surfaceVariant = Color(0xFF181B20),
    onSurfaceVariant = Color(0xFFC1C9D6),
    outline = Color(0xFF8992A1),
    outlineVariant = Color(0xFF2A303B),
    secondaryContainer = Color(0xFF171B22),

    // Explicitly set surface containers to pure black for the AMOLED theme.
    // This ensures popups like DropdownMenu have a black background.
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color.Black,
    surfaceContainer = Color.Black,
    surfaceContainerHigh = Color.Black,
    surfaceContainerHighest = Color.Black
)

val LocalAppTheme = staticCompositionLocalOf { AppTheme.SYSTEM }

val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp) // For dialogs
)

@Composable
fun CleanSweepTheme(
    theme: AppTheme = AppTheme.SYSTEM,
    useDynamicColors: Boolean = true,
    accentColorKey: String = "DEFAULT_BLUE",
    content: @Composable () -> Unit
) {
    val darkTheme = theme.isDark
    val supportsDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val context = LocalContext.current

    val colorScheme = when {
        // Handle special themes (AMOLED, DARKER) first.
        // If dynamic colors are on, a hybrid theme gets created.
        // combined with dynamic accent colors.
        (theme == AppTheme.AMOLED || theme == AppTheme.DARKER) -> {
            val baseColorScheme = if (theme == AppTheme.AMOLED) AmoledColorScheme else DarkerColorScheme
            if (useDynamicColors && supportsDynamic) {
                val dynamic = dynamicDarkColorScheme(context)
                baseColorScheme.copy(
                    primary = dynamic.primary,
                    onPrimary = dynamic.onPrimary,
                    primaryContainer = dynamic.primaryContainer,
                    onPrimaryContainer = dynamic.onPrimaryContainer,
                    secondary = dynamic.secondary,
                    onSecondary = dynamic.onSecondary,
                    secondaryContainer = dynamic.secondaryContainer,
                    onSecondaryContainer = dynamic.onSecondaryContainer,
                    tertiary = dynamic.tertiary,
                    onTertiary = dynamic.onTertiary,
                    tertiaryContainer = dynamic.tertiaryContainer,
                    onTertiaryContainer = dynamic.onTertiaryContainer
                )
            } else {
                val accentColor = predefinedAccentColors.find { it.key == accentColorKey }
                    ?: predefinedAccentColors.first()
                baseColorScheme.withCustomAccent(accentColor.darkColor, isDark = true)
            }
        }

        // For standard themes, fully replace with dynamic colors if enabled.
        useDynamicColors && supportsDynamic -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        // For standard themes when dynamic colors are off, use predefined accents.
        else -> {
            val baseColorScheme = when (theme) {
                AppTheme.LIGHT -> LightColorScheme
                AppTheme.DARK -> DarkColorScheme
                // For SYSTEM theme when dynamic colors are off
                else -> if (darkTheme) DarkColorScheme else LightColorScheme
            }
            val accentColor = predefinedAccentColors.find { it.key == accentColorKey }
                ?: predefinedAccentColors.first()
            baseColorScheme.withCustomAccent(
                accent = if (darkTheme) accentColor.darkColor else accentColor.lightColor,
                isDark = darkTheme
            )
        }
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars =
                !darkTheme
        }
    }

    val semanticColors = when {
        theme == AppTheme.AMOLED -> AmoledSemanticColors
        darkTheme -> DarkSemanticColors
        else -> LightSemanticColors
    }

    CompositionLocalProvider(
        LocalAppTheme provides theme,
        LocalSemanticColors provides semanticColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = ExpressiveShapes,
            content = content
        )
    }
}

val MaterialTheme.semanticColors: SemanticColors
    @Composable
    @ReadOnlyComposable
    get() = LocalSemanticColors.current

val AppTheme.isDark: Boolean
    @Composable
    @ReadOnlyComposable
    get() = when (this) {
        AppTheme.SYSTEM -> isSystemInDarkTheme()
        AppTheme.LIGHT -> false
        AppTheme.DARK, AppTheme.DARKER, AppTheme.AMOLED -> true
    }

/**
 * Derives coherent tonal container and secondary accents when the user picks a custom accent
 * color with Dynamic Color turned off, preventing blue containers from clashing with non-blue primaries.
 */
private fun ColorScheme.withCustomAccent(accent: Color, isDark: Boolean): ColorScheme =
    if (isDark) {
        copy(
            primary = accent,
            onPrimary = lerp(accent, Color.Black, 0.82f),
            primaryContainer = lerp(Color(0xFF141820), accent, 0.34f),
            onPrimaryContainer = lerp(accent, Color.White, 0.72f),
            secondaryContainer = lerp(surfaceContainer, accent, 0.2f),
            onSecondaryContainer = lerp(onSurface, accent, 0.2f)
        )
    } else {
        copy(
            primary = accent,
            onPrimary = Color.White,
            primaryContainer = lerp(Color.White, accent, 0.16f),
            onPrimaryContainer = lerp(accent, Color.Black, 0.62f),
            secondaryContainer = lerp(Color.White, accent, 0.1f),
            onSecondaryContainer = lerp(accent, Color.Black, 0.55f)
        )
    }