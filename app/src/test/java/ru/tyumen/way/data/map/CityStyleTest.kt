package ru.tyumen.way.data.map

import com.google.gson.JsonParser
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CityStyleTest {
    private val assets = File("src/main/assets")
    private val style = JsonParser.parseString(
        CityStyle.withOverview(assets.resolve(OfflineTileCacheManager.STYLE_ASSET).readText()),
    ).asJsonObject
    private val layers = style.getAsJsonArray("layers").map { it.asJsonObject }

    @Test
    fun openFreeMapUsesTileJsonAndKnownLayers() {
        val city = style.getAsJsonObject("sources").getAsJsonObject("city")
        assertEquals("vector", city["type"].asString)
        assertEquals("https://tiles.openfreemap.org/planet", city["url"].asString)
        val expected = setOf("water", "waterway", "landuse", "landcover", "park", "building",
            "transportation", "transportation_name", "place", "water_name", "poi", "housenumber")
        assertEquals(expected, layers.filter { it["source"]?.asString == "city" }
            .map { it["source-layer"].asString }.toSet())
    }

    @Test
    fun localLayersAreBelowRemoteAndRetainTheSameFilters() {
        val ids = layers.map { it["id"].asString }
        assertEquals("background", ids.first())
        assertEquals(ids.size, ids.distinct().size)
        for (id in CityStyle.layers) {
            val index = ids.indexOf("overview-$id")
            assertTrue(index in 1 until ids.indexOf("blocks"))
            val local = layers[index]
            val remote = layers[ids.indexOf(id)]
            assertEquals("overview", local["source"].asString)
            for (key in listOf("source-layer", "filter", "type", "paint")) {
                assertEquals(remote[key], local[key])
            }
        }
    }

    @Test
    fun overviewCoversTheCityAtInitialZoom() {
        val source = style.getAsJsonObject("sources").getAsJsonObject("overview")
        assertEquals(12, source["maxzoom"].asInt)
        val template = source.getAsJsonArray("tiles")[0].asString.removePrefix("asset://")
        for (x in 2792..2795) for (y in 1250..1253) {
            val file = assets.resolve(template.replace("{z}/{x}/{y}", "12/$x/$y"))
            assertTrue(file.path, file.length() > 0)
            val bytes = file.readBytes().toString(Charsets.ISO_8859_1)
            assertTrue(file.path, "transportation" in bytes)
        }
    }
}
