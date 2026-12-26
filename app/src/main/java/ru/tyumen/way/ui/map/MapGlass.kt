package ru.tyumen.way.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/** Один источник на карту. Без аппаратного RenderEffect не создаём слой захвата. */
internal val LocalMapHaze = staticCompositionLocalOf<HazeState?> { null }

@Composable
internal fun Modifier.mapGlass(
    shape: Shape,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    tintAlpha: Float = 0.46f,
    elevation: Dp = 4.dp,
): Modifier {
    val state = LocalMapHaze.current
    val fallback = color.copy(alpha = 0.95f)
    val base = shadow(elevation, shape, clip = false)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f), shape)
        .clip(shape)
    if (state == null) return base.background(fallback)
    return base.hazeEffect(
        state = state,
        style = HazeStyle(
            backgroundColor = MaterialTheme.colorScheme.surface,
            tint = HazeTint(color.copy(alpha = tintAlpha)),
            fallbackTint = HazeTint(fallback),
            blurRadius = 22.dp,
            noiseFactor = 0.025f,
        ),
    ) {
        blurEnabled = true
        // TextureView обновляет текстуру вне обычных рекомпозиций Compose.
        forceInvalidateOnPreDraw = true
    }
}
