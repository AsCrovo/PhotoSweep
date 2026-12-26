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

package com.cleansweep.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.ui.theme.LocalAppTheme
import com.cleansweep.ui.theme.isDark
import com.cleansweep.ui.theme.semanticColors

/**
 * Full-bleed atmospheric backdrop shared across PhotoSweep screens.
 *
 * Adds subtle top-edge radial light inspired by the v1.3.0 ocean-sky-mint icon while keeping
 * AMOLED mode pure black (#000000) across the majority of the viewport for OLED power savings.
 */
@Composable
fun AmbientBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val appTheme = LocalAppTheme.current
    val isDark = appTheme.isDark
    val isAmoled = appTheme == AppTheme.AMOLED
    val isDarker = appTheme == AppTheme.DARKER

    val baseColor = if (isAmoled) Color.Black else MaterialTheme.colorScheme.background
    val primaryGlow = MaterialTheme.colorScheme.primary
    val tertiaryGlow = MaterialTheme.colorScheme.tertiary

    val primaryAlpha = when {
        isAmoled -> 0.07f
        isDarker -> 0.11f
        isDark -> 0.15f
        else -> 0.11f
    }
    val secondaryAlpha = when {
        isAmoled -> 0.05f
        isDarker -> 0.08f
        isDark -> 0.11f
        else -> 0.09f
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseColor)
            .drawBehind {
                val width = size.width
                val height = size.height
                // Top-left primary glow
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            primaryGlow.copy(alpha = primaryAlpha),
                            primaryGlow.copy(alpha = primaryAlpha * 0.35f),
                            Color.Transparent
                        ),
                        center = Offset(width * 0.12f, height * 0.04f),
                        radius = width * 0.85f
                    ),
                    radius = width * 0.85f,
                    center = Offset(width * 0.12f, height * 0.04f)
                )
                // Top-right mint/tertiary glow
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            tertiaryGlow.copy(alpha = secondaryAlpha),
                            tertiaryGlow.copy(alpha = secondaryAlpha * 0.3f),
                            Color.Transparent
                        ),
                        center = Offset(width * 0.92f, height * 0.14f),
                        radius = width * 0.72f
                    ),
                    radius = width * 0.72f,
                    center = Offset(width * 0.92f, height * 0.14f)
                )
            },
        content = content
    )
}

/**
 * Smooth rounded progress bar with an active gradient fill.
 */
@Composable
fun GradientProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp,
    startColor: Color = MaterialTheme.colorScheme.primary,
    endColor: Color = MaterialTheme.colorScheme.tertiary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(
        alpha = if (LocalAppTheme.current == AppTheme.AMOLED) 0.55f else 1f
    )
) {
    val clamped = progress.coerceIn(0f, 1f)
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED

    val amoledTrack = MaterialTheme.semanticColors.amoledTrack
    Box(
        modifier = modifier
            .height(height)
            .clip(CircleShape)
            .background(if (isAmoled) amoledTrack else trackColor)
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(clamped)
                    .clip(CircleShape)
                    .background(
                        brush = Brush.horizontalGradient(
                            colors = listOf(startColor, endColor)
                        )
                    )
            )
        }
    }
}

/**
 * Returns a balanced hairline border for cards across Light, Dark, and AMOLED themes.
 */
@Composable
fun cardHairlineBorder(
    emphasized: Boolean = false,
    accentColor: Color = MaterialTheme.colorScheme.primary
): BorderStroke {
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val isDark = LocalAppTheme.current.isDark
    return when {
        emphasized -> BorderStroke(
            width = 1.dp,
            color = accentColor.copy(alpha = if (isAmoled) 0.55f else 0.42f)
        )
        isAmoled -> BorderStroke(
            width = 0.85.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        )
        isDark -> BorderStroke(
            width = 0.85.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)
        )
        else -> BorderStroke(
            width = 0.85.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.52f)
        )
    }
}

/**
 * Colored rounded-square icon badge used in Settings rows and hero cards.
 */
@Composable
fun ColoredIconBadge(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    iconSize: Dp = 19.dp,
    cornerRadius: Dp = 11.dp
) {
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(tint.copy(alpha = if (isAmoled) 0.16f else 0.13f))
            .border(0.75.dp, tint.copy(alpha = if (isAmoled) 0.36f else 0.24f), shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Small semantic capsule badge (e.g., Recommended, Cloud-safe, 30-day retention).
 */
@Composable
fun SemanticTagPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    borderColor: Color = contentColor.copy(alpha = 0.24f)
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(0.75.dp, borderColor)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}
