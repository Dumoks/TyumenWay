package ru.tyumen.way.ui.map

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapPaletteTest {
    @Test
    fun labelsContrastWithTheirBackgroundsInBothThemes() {
        for (palette in listOf(MapPalette(lightColorScheme()), MapPalette(darkColorScheme()))) {
            with(palette) {
                for ((text, surface) in listOf(ink to ground, ink to road, parkInk to park, waterInk to water)) {
                    val first = Color(text).luminance() + 0.05f
                    val second = Color(surface).luminance() + 0.05f
                    assertTrue(maxOf(first, second) / minOf(first, second) >= 4.5f)
                }
            }
        }
    }

    @Test
    fun themeControlsBrightnessAndTintStaysSubtle() {
        val day = MapPalette(lightColorScheme())
        val night = MapPalette(darkColorScheme())
        assertTrue(Color(day.ground).luminance() > 0.75f)
        assertTrue(Color(night.ground).luminance() < 0.06f)
        assertTrue(Color(day.road).luminance() > Color(day.blocks).luminance())
        assertTrue(Color(night.road).luminance() > Color(night.blocks).luminance())
        val tinted = MapPalette(lightColorScheme(surfaceContainerLow = Color(0xFFFCE8EF)))
        assertNotEquals(day.ground, tinted.ground)
        assertTrue(abs(Color(day.ground).luminance() - Color(tinted.ground).luminance()) < 0.04f)
    }
}
