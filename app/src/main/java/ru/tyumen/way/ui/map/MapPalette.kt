package ru.tyumen.way.ui.map

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import ru.tyumen.way.data.map.CityStyle

/** Нейтральная основа сохраняет различимость воды и зелени при любом цвете обоев. */
internal class MapPalette(scheme: ColorScheme) {
    private val dark = scheme.surface.luminance() < scheme.onSurface.luminance()

    private fun tone(day: Long, night: Long, tint: Color, amount: Float = 0.20f) =
        lerp(Color(if (dark) night else day), tint, amount).toArgb()

    val ground = tone(0xFFEFF1F4, 0xFF20242A, scheme.surfaceContainerLow)
    val blocks = tone(0xFFE6E9ED, 0xFF282C33, scheme.surfaceVariant, 0.15f)
    val building = tone(0xFFDFE3E8, 0xFF31363D, scheme.surfaceVariant)
    val park = tone(0xFFCDE5D3, 0xFF263F37, scheme.surfaceContainerLow, 0.08f)
    val water = tone(0xFFB1D6EB, 0xFF1D394F, scheme.surfaceContainerLowest, 0.08f)
    private val rail = tone(0xFFB6BDC6, 0xFF424A53, scheme.outlineVariant)
    val edge = tone(0xFFD9DEE4, 0xFF24282E, scheme.surfaceContainerLow, 0.12f)
    val road = tone(0xFFFFFFFF, 0xFF515963, scheme.surfaceContainerLowest, 0.10f)
    val mainRoad = tone(0xFFFFFEFC, 0xFF626B77, scheme.surfaceContainerLow, 0.12f)
    val ink = tone(0xFF505B68, 0xFFD4DBE4, scheme.onSurfaceVariant)
    val subtleInk = tone(0xFF646F7B, 0xFFB8C1CE, scheme.onSurfaceVariant)
    val parkInk = tone(0xFF40654E, 0xFFAFD6BB, scheme.onSurfaceVariant, 0.10f)
    val waterInk = tone(0xFF315C7B, 0xFFA5D1EE, scheme.onSurfaceVariant, 0.10f)
    val dot = tone(0xFF466684, 0xFFAAC3DC, scheme.primary, 0.28f)

    fun applyTo(style: Style) {
        style.getLayerAs<BackgroundLayer>("background")?.setProperties(PropertyFactory.backgroundColor(ground))
        fun fill(id: String, color: Int) {
            val paint = PropertyFactory.fillColor(color)
            style.getLayerAs<FillLayer>(id)?.setProperties(paint)
            style.getLayerAs<FillLayer>("backup-$id")?.setProperties(paint)
            if (id in CityStyle.layers) {
                style.getLayerAs<FillLayer>("${CityStyle.PREVIEW}-$id")?.setProperties(paint)
            }
        }
        fun line(id: String, color: Int) {
            val paint = PropertyFactory.lineColor(color)
            style.getLayerAs<LineLayer>(id)?.setProperties(paint)
            style.getLayerAs<LineLayer>("backup-$id")?.setProperties(paint)
            if (id in CityStyle.layers) {
                style.getLayerAs<LineLayer>("${CityStyle.PREVIEW}-$id")?.setProperties(paint)
            }
        }
        fun label(id: String, color: Int, halo: Int = ground) {
            for (key in listOf(id, "backup-$id")) style.getLayerAs<SymbolLayer>(key)?.setProperties(
                PropertyFactory.textColor(color), PropertyFactory.textHaloColor(halo),
            )
        }
        fill("blocks", blocks)
        fill("buildings", building)
        fill("woodland", park)
        fill("gardens", park)
        fill("parks", park)
        fill("water", water)
        line("streams", water)
        line("rail", rail)
        line("paths", road)
        line("streets-edge", edge)
        line("avenues-edge", edge)
        line("streets", road)
        line("avenues", mainRoad)
        label("house-numbers", subtleInk, building)
        label("park-names", parkInk, park)
        label("river-names", waterInk, water)
        label("water-names", waterInk, water)
        label("side-streets", ink)
        label("street-names", ink)
        label("districts", subtleInk)
        label("city-name", ink)
    }
}
