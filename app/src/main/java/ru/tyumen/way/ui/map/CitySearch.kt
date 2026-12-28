package ru.tyumen.way.ui.map

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import ru.tyumen.way.data.local.StopEntity
import ru.tyumen.way.domain.GeoPoint
import ru.tyumen.way.domain.RouteGeo
import ru.tyumen.way.util.TextNormalizer

private val cityHttp = OkHttpClient.Builder().callTimeout(4, TimeUnit.SECONDS).build()

internal suspend fun cityJson(url: HttpUrl): JSONObject? = withContext(Dispatchers.IO) {
    try {
        val request = Request.Builder().url(url).header("User-Agent", "TyumenWay/1.4 (github.com/Dumoks/TyumenWay)").build()
        cityHttp.newCall(request).execute().use { if (it.isSuccessful) JSONObject(it.body.string()) else null }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

internal val landmarks = listOf(
    Endpoint("ТюмГУ", GeoPoint(57.1597, 65.5320), "ул. Володарского, 6"),
    Endpoint("Тюменский индустриальный университет (ТИУ)", GeoPoint(57.1493, 65.5603), "ул. Володарского, 38"),
    Endpoint("Гимназия № 1", GeoPoint(57.1575, 65.5346), "ул. Володарского, 22"),
    Endpoint("Школа № 25", GeoPoint(57.1456, 65.5664), "ул. Холодильная, 78"),
    Endpoint("Цветной бульвар", GeoPoint(57.1485, 65.5422), "ул. Ленина"),
    Endpoint("Мост Влюблённых", GeoPoint(57.1666, 65.5193), "Набережная Туры"),
) + TyumenPlace.entries.filter { it != TyumenPlace.SECRET }.map { Endpoint(it.title, GeoPoint(it.lat, it.lon), it.address) }

internal fun localSearch(query: String): List<Endpoint> {
    val words = TextNormalizer.normalize(query).split(Regex("[^а-яa-z0-9]+")).filter(String::isNotEmpty)
    return landmarks.filter { place ->
        val text = TextNormalizer.normalize(place.title + " " + place.detail)
        words.isNotEmpty() && words.all { it in text }
    }
}

internal fun nearbyName(point: GeoPoint, stops: List<StopEntity>): String {
    val nearest = stops.minByOrNull { RouteGeo.distanceMeters(point, GeoPoint(it.lat, it.lon)) }
    val place = landmarks.minBy { RouteGeo.distanceMeters(point, it.point) }
    val distance = RouteGeo.distanceMeters(point, place.point)
    return when {
        distance < 100 -> place.title
        nearest != null -> "Ближайшая остановка · ${nearest.name}"
        else -> "Ориентир · ${place.title}"
    }
}

internal fun inCity(p: GeoPoint) = p.lat in 57.00..57.30 && p.lon in 65.25..65.90

internal suspend fun photon(query: String? = null, point: GeoPoint? = null): List<Endpoint> {
    val url = if (point == null) {
        "https://photon.komoot.io/api/".toHttpUrl().newBuilder()
            .addQueryParameter("q", "Тюмень $query").addQueryParameter("bbox", "65.25,57.00,65.90,57.30")
    } else {
        "https://photon.komoot.io/reverse".toHttpUrl().newBuilder()
            .addQueryParameter("lat", point.lat.toString()).addQueryParameter("lon", point.lon.toString())
    }
    val result = cityJson(url.addQueryParameter("limit", "6").build()) ?: return emptyList()
    return parsePlaces(result, point)
}

internal fun parsePlaces(result: JSONObject, point: GeoPoint? = null): List<Endpoint> {
    val features = result.optJSONArray("features") ?: return emptyList()
    return (0 until features.length()).mapNotNull { i ->
        val feature = features.optJSONObject(i) ?: return@mapNotNull null
        val coords = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
        val p = GeoPoint(coords.optDouble(1), coords.optDouble(0))
        val data = feature.optJSONObject("properties") ?: return@mapNotNull null
        if (!inCity(p) || data.optString("city") !in listOf("", "Тюмень", "Tyumen")) return@mapNotNull null
        if (point != null && RouteGeo.distanceMeters(point, p) > 250) return@mapNotNull null
        val address = listOf(data.optString("street"), data.optString("housenumber")).filter { it.isNotBlank() }.joinToString(", ")
        val title = data.optString("name").ifBlank { address }
        if (title.isBlank()) null else Endpoint(title, p, if (address == title) "" else address)
    }
}
