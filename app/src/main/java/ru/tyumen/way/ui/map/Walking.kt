package ru.tyumen.way.ui.map

import kotlin.math.ceil
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import ru.tyumen.way.domain.*

internal data class Footpath(val points: List<GeoPoint>, val meters: Double) {
    val minutes get() = ceil(meters / 80).toInt()
}

private const val PRIMARY = "https://router.project-osrm.org/route/v1/foot/"
private const val PEDESTRIAN = "https://routing.openstreetmap.de/routed-foot/route/v1/foot/"

// Reuse the pedestrian server for this search if the demo server routes cars.
internal class WalkingRouter(private val request: suspend (HttpUrl) -> JSONObject? = ::cityJson) {
    private var usePrimary = true

    suspend fun route(a: GeoPoint, b: GeoPoint): Footpath? {
        val path = "${a.lon},${a.lat};${b.lon},${b.lat}?overview=full&geometries=geojson&steps=true"
        if (usePrimary) {
            val result = request((PRIMARY + path).toHttpUrl())
            result?.let { parseFootpath(it, a, b) }?.let { return it }
            usePrimary = false
        }
        return request((PEDESTRIAN + path).toHttpUrl())?.let { parseFootpath(it, a, b) }
    }
}

internal fun parseFootpath(result: JSONObject, a: GeoPoint, b: GeoPoint): Footpath? {
    if (result.optString("code", "Ok") != "Ok") return null
    val route = result.optJSONArray("routes")?.optJSONObject(0) ?: return null
    // Some public OSRM deployments ignore the profile in the URL.
    val legs = route.optJSONArray("legs") ?: return null
    if (legs.length() != 1) return null
    val steps = legs.optJSONObject(0)?.optJSONArray("steps") ?: return null
    if (steps.length() == 0 || (0 until steps.length()).any {
            steps.optJSONObject(it)?.optString("mode") !in listOf("walking", "foot")
        }) return null
    val coords = route.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return null
    val points = (0 until coords.length()).map {
        val pair = coords.optJSONArray(it) ?: return null
        GeoPoint(pair.optDouble(1), pair.optDouble(0)).takeIf(::inCity) ?: return null
    }
    val meters = route.optDouble("distance")
    if (points.size < 2 || !meters.isFinite() || meters <= 0) return null
    val access = RouteGeo.distanceMeters(a, points.first()) + RouteGeo.distanceMeters(b, points.last())
    if (access > 100 || meters + access + 5 < RouteGeo.distanceMeters(a, b)) return null
    return Footpath((listOf(a) + points + b).distinctConsecutive(), meters + access)
}

private fun List<GeoPoint>.distinctConsecutive() = filterIndexed { i, p -> i == 0 || p != this[i - 1] }

internal fun Journey.retime(paths: List<Footpath>): Journey? {
    var arrival = start
    val updated = rides.mapIndexed { i, ride ->
        val walk = paths[i].minutes
        val ready = arrival + maxOf(if (i == 0) 0 else 2, walk)
        val trip = ride.line.trips.filter { it[ride.from] >= ready && it[ride.to] >= it[ride.from] }
            .minByOrNull { it[ride.to] } ?: return null
        val depart = trip[ride.from]
        ride.copy(walk = walk, wait = depart - arrival - walk, depart = depart, arrive = trip[ride.to])
            .also { arrival = it.arrive }
    }
    return copy(rides = updated, endWalk = paths.last().minutes, footpaths = paths.map { it.points },
        walkingMeters = paths.sumOf { it.meters }, badge = "")
}

internal suspend fun refine(
    options: List<Journey>,
    a: GeoPoint,
    b: GeoPoint,
    online: Boolean,
    router: WalkingRouter = WalkingRouter(),
): List<Journey> {
    val candidates = options.take(6)
    val walks = mutableMapOf<Pair<GeoPoint, GeoPoint>, Footpath>()
    fun legs(j: Journey) = (listOf(a) + j.rides.map { it.exit.point }).zip(j.rides.map { it.board.point } + b)
    if (online) withTimeoutOrNull(12_000) {
        // Pace public OSRM calls, counting time already spent waiting for the server.
        var lastRequest: kotlin.time.TimeMark? = null
        for ((from, to) in candidates.flatMap(::legs).distinct()) {
            if (from == to || !inCity(from) || !inCity(to)) continue
            lastRequest?.let { delay(1000 - it.elapsedNow().inWholeMilliseconds) }
            lastRequest = kotlin.time.TimeSource.Monotonic.markNow()
            val path = router.route(from, to) ?: continue
            walks[Pair(from, to)] = path
        }
    }
    val updated = candidates.mapNotNull { j ->
        j.retime(legs(j).map { (from, to) ->
            walks[Pair(from, to)] ?: Footpath(listOf(from, to), RouteGeo.distanceMeters(from, to) * 1.2)
        })
    }
    return Raptor.rank(updated).take(3)
}
