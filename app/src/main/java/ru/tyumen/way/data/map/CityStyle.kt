package ru.tyumen.way.data.map

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** Локальный обзор не входит в задания OfflineManager и не зависит от получения TileJSON. */
internal object CityStyle {
    const val PREVIEW = "overview"
    const val SOURCE = "city"
    val layers = setOf("blocks", "woodland", "parks", "gardens", "water", "streams",
        "rail", "streets-edge", "avenues-edge", "streets", "avenues")

    fun withOverview(json: String): String {
        val style = JsonParser.parseString(json).asJsonObject
        val sources = style.getAsJsonObject("sources")
        sources.add(PREVIEW, JsonObject().apply {
            addProperty("type", "vector")
            addProperty("minzoom", 12)
            addProperty("maxzoom", 12)
            add("bounds", JsonArray().apply {
                add(65.39063); add(57.04073); add(65.74218); add(57.23150)
            })
            add("tiles", JsonArray().apply { add("asset://overview/{z}/{x}/{y}.pbf") })
            addProperty("attribution", "<a href=\"https://openfreemap.org\">OpenFreeMap</a> " +
                "<a href=\"https://www.openmaptiles.org/\">© OpenMapTiles</a> " +
                "Data from <a href=\"https://www.openstreetmap.org/copyright\">OpenStreetMap</a>")
        })
        val original = style.getAsJsonArray("layers").map { it.asJsonObject }
        style.add("layers", JsonArray().apply {
            add(original.first())
            for (layer in original) {
                val id = layer["id"].asString
                if (id in layers) add(layer.deepCopy().apply {
                    addProperty("source", PREVIEW)
                    addProperty("id", "$PREVIEW-$id")
                })
            }
            original.drop(1).forEach { add(it) }
        })
        return style.toString()
    }
}
