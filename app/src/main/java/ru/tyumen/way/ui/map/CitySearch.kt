package ru.tyumen.way.ui.map

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import ru.tyumen.way.BuildConfig
import ru.tyumen.way.data.local.StopEntity
import ru.tyumen.way.domain.GeoPoint
import ru.tyumen.way.domain.RouteGeo
import ru.tyumen.way.util.TextNormalizer

private val cityHttp = OkHttpClient.Builder().callTimeout(4, TimeUnit.SECONDS).build()

// A new search or an expired routing budget should close the HTTP call immediately.
internal suspend fun cityJson(url: HttpUrl): JSONObject? = suspendCancellableCoroutine { continuation ->
    val request = Request.Builder().url(url)
        .header("User-Agent", "TyumenWay/${BuildConfig.VERSION_NAME} (github.com/Dumoks/TyumenWay)")
        .build()
    val call = cityHttp.newCall(request)
    continuation.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = continuation.resume(null)

        override fun onResponse(call: Call, response: Response) {
            val result = try {
                response.use { if (it.isSuccessful) JSONObject(it.body.string()) else null }
            } catch (_: IOException) {
                null
            } catch (_: JSONException) {
                null
            }
            continuation.resume(result)
        }
    })
}

internal val landmarks = listOf(
    Endpoint("ТюмГУ", GeoPoint(57.1597, 65.5320), "ул. Володарского, 6"),
    Endpoint("Тюменский индустриальный университет (ТИУ)", GeoPoint(57.1493, 65.5603), "ул. Володарского, 38"),
    Endpoint("Гимназия № 1", GeoPoint(57.1575, 65.5346), "ул. Володарского, 22"),
    Endpoint("Школа № 25", GeoPoint(57.1456, 65.5664), "ул. Холодильная, 78"),
    Endpoint("Цветной бульвар", GeoPoint(57.1485, 65.5422), "ул. Ленина"),
    Endpoint("Мост Влюблённых", GeoPoint(57.1666, 65.5193), "Набережная Туры"),
) + TyumenPlace.entries.filter { it != TyumenPlace.SECRET }.map { Endpoint(it.title, GeoPoint(it.lat, it.lon), it.address) }

private val addressPrefixes = setOf("тюмень", "ул", "улица", "дом", "д")
private val separators = Regex("[^а-яa-z0-9]+")
private fun words(text: String) = TextNormalizer.normalize(text).split(separators)
    .filter(String::isNotEmpty).map { if (it == "трц") "тц" else it }

internal fun localSearch(query: String): List<Endpoint> {
    val terms = words(query).filterNot { it in addressPrefixes }
    if (terms.isEmpty()) return emptyList()
    return landmarks.filter { place ->
        val tokens = words(place.title + " " + place.detail)
        terms.all { term ->
            tokens.any { token ->
                if (term.first().isDigit()) token.takeWhile(Char::isDigit) == term || token == term
                else token.startsWith(term)
            }
        }
    }
}

internal fun nearbyName(point: GeoPoint, stops: List<StopEntity>): String {
    val nearest = stops.minByOrNull { RouteGeo.distanceMeters(point, GeoPoint(it.lat, it.lon)) }
    val place = landmarks.minBy { RouteGeo.distanceMeters(point, it.point) }
    val distance = RouteGeo.distanceMeters(point, place.point)
    if (nearest == null || distance < RouteGeo.distanceMeters(point, GeoPoint(nearest.lat, nearest.lon))) {
        return if (distance < 100) place.title else "Ориентир · ${place.title}"
    }
    return listOf(nearest.street, "ост. ${nearest.name}").filter(String::isNotBlank).joinToString(" · ")
}

internal fun inCity(p: GeoPoint) = p.lat in 57.00..57.30 && p.lon in 65.25..65.90

internal suspend fun photon(query: String? = null, point: GeoPoint? = null): List<Endpoint> {
    if (point != null && !inCity(point)) return emptyList()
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

private fun JSONObject.field(key: String) = if (isNull(key)) "" else optString(key).trim()

internal fun parsePlaces(result: JSONObject, point: GeoPoint? = null): List<Endpoint> {
    val features = result.optJSONArray("features") ?: return emptyList()
    return (0 until features.length()).mapNotNull { i ->
        val feature = features.optJSONObject(i) ?: return@mapNotNull null
        val coords = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
        val p = GeoPoint(coords.optDouble(1), coords.optDouble(0))
        val data = feature.optJSONObject("properties") ?: return@mapNotNull null
        if (!inCity(p) || data.field("city") !in listOf("", "Тюмень", "Tyumen")) return@mapNotNull null
        if (point != null && RouteGeo.distanceMeters(point, p) > 250) return@mapNotNull null
        val street = data.field("street")
        val address = if (street.isBlank()) "" else listOf(street, data.field("housenumber"))
            .filter(String::isNotBlank).joinToString(", ")
        val title = data.field("name").ifBlank { address }
        if (title.isBlank()) null else Endpoint(title, p, if (address == title) "" else address)
    }.distinctBy { it.title to it.point }
}
