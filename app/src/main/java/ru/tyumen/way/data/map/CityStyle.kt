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

    // Shortbread uses different source layers and "kind" instead of "class".
    val backup = mapOf(
        "blocks" to "land", "woodland" to "land", "gardens" to "sites",
        "water" to "water_polygons", "streams" to "water_lines", "buildings" to "buildings",
        "streets-edge" to "streets", "avenues-edge" to "streets", "streets" to "streets",
        "avenues" to "streets", "street-names" to "street_labels", "side-streets" to "street_labels",
        "house-numbers" to "addresses",
    )

    fun withOverview(json: String): String {
        val style = JsonParser.parseString(json).asJsonObject
        val sources = style.getAsJsonObject("sources")
        sources.add(PREVIEW, JsonObject().apply {
            addProperty("type", "vector")
            addProperty("minzoom", 8)
            addProperty("maxzoom", 12)
            add("bounds", JsonArray().apply {
                add(65.21513); add(56.84103); add(66.09754); add(57.43969)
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
            for (layer in original.drop(1)) {
                add(layer)
                val id = layer["id"].asString
                val sourceLayer = backup[id] ?: continue
                add(layer.deepCopy().apply {
                    addProperty("id", "backup-$id")
                    addProperty("source-layer", sourceLayer)
                    getAsJsonArray("filter")?.let { filter ->
                        filter.set(1, com.google.gson.JsonPrimitive("kind"))
                        if ("streets" in id) {
                            filter.add("residential")
                            filter.add("unclassified")
                            filter.add("living_street")
                        }
                    }
                })
            }
        })
        return style.toString()
    }
}
