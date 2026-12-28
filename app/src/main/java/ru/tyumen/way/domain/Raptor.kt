package ru.tyumen.way.domain

import java.time.LocalDate
import kotlin.math.ceil
import ru.tyumen.way.data.local.TimetableRow
import ru.tyumen.way.data.local.TransitDao
import ru.tyumen.way.util.TransitTime

data class Station(val id: Int, val name: String, val point: GeoPoint, val order: Int)
data class Service(val id: Int, val number: String, val direction: Int,
                   val stops: List<Station>, val trips: List<IntArray>)

suspend fun TransitDao.services(date: LocalDate, route: Int? = null): List<Service> =
    buildServices(timetable(date.toString(), 1 shl (date.dayOfWeek.value - 1), route))

// TGT publishes stop times without trip identifiers. Link adjacent columns in time
// order, breaking the run on a gap instead of jumping to an unrelated later bus.
fun buildServices(rows: List<TimetableRow>): List<Service> =
    rows.groupBy { it.routeId to it.direction }.values.map { group ->
        val calls = group.distinctBy { it.stopIndex to it.stopId }
        val stops = calls.map { Station(it.stopId, it.name, GeoPoint(it.lat, it.lon), it.stopIndex) }
        val trips = mutableListOf<IntArray>()
        var active = emptyList<IntArray>()
        for ((i, row) in calls.withIndex()) {
            val short = row.shortTripTimes.split(',')
            val times = row.times.split(',').filterNot { it in short }.mapNotNull(TransitTime::parseMinutes)
            val limit = if (i == 0) 0 else
                5 + (RouteGeo.distanceMeters(stops[i-1].point, stops[i].point) / 160).toInt()
            var cursor = 0
            active = times.map { time ->
                while (cursor < active.size && active[cursor][i-1] < time - limit) cursor++
                val trip = if (cursor < active.size && active[cursor][i-1] <= time &&
                    stops[i].order == stops[i-1].order + 1
                ) active[cursor++] else IntArray(stops.size) { -1 }.also { trips.add(it) }
                trip[i] = time
                trip
            }
        }
        val first = calls.first()
        Service(first.routeId, first.number, first.direction, stops, trips)
    }

data class Ride(val line: Service, val from: Int, val to: Int, val walk: Int,
                val wait: Int, val depart: Int, val arrive: Int) {
    val board get() = line.stops[from]
    val exit get() = line.stops[to]
}
data class Journey(val rides: List<Ride>, val endWalk: Int, val start: Int, val badge: String = "",
                   val footpaths: List<List<GeoPoint>> = emptyList(),
                   val walkingMeters: Double = 0.0) {
    val minutes get() = rides.last().arrive + endWalk - start
    val walking get() = rides.sumOf { it.walk } + endWalk
    val transfers get() = rides.size - 1
}

object Raptor {
    private data class Label(val ready: Int, val walk: Int, val path: List<Ride>)
    private fun walk(meters: Double) = ceil(meters * 1.2 / 80).toInt()

    // One round per boarding. Mark only stops improved by the preceding round.
    fun plan(lines: List<Service>, a: GeoPoint, b: GeoPoint, start: Int): List<Journey> {
        val stations = lines.flatMap { it.stops }.distinctBy { it.id }
        val grid = stations.groupBy { cell(it.point) }
        fun nearby(s: Station): List<Pair<Int, Int>> {
            val (x, y) = cell(s.point)
            return buildList {
                for (u in x-1..x+1) for (v in y-1..y+1) for (p in grid[u to v].orEmpty()) {
                    val d = RouteGeo.distanceMeters(s.point, p.point)
                    if (d <= 350) add(p.id to walk(d))
                }
            }
        }
        val marked = mutableMapOf<Int, Label>()
        val finish = mutableMapOf<Int, Int>()
        val best = mutableMapOf<Int, Int>()
        val results = mutableMapOf<List<Pair<Int, Int>>, Journey>()
        for (s in stations) {
            val access = RouteGeo.distanceMeters(a, s.point)
            if (access <= 900) {
                val w = walk(access)
                marked[s.id] = Label(start + w, w, emptyList())
                best[s.id] = start + w
            }
            val egress = RouteGeo.distanceMeters(b, s.point)
            if (egress <= 900) finish[s.id] = walk(egress)
        }
        for (round in 1..3) {
            if (marked.isEmpty() || finish.isEmpty()) break
            val reached = mutableMapOf<Int, Label>()
            for (line in lines) {
                if (line.stops.none { it.id in marked }) continue
                for (trip in line.trips) {
                    var board = -1
                    var source: Label? = null
                    for ((i, stop) in line.stops.withIndex()) {
                        val t = trip[i]
                        if (t < 0 || t < start) continue
                        val prev = source
                        if (prev != null && (stop.id in finish || t < (reached[stop.id]?.ready ?: Int.MAX_VALUE))) {
                            val ride = Ride(line, board, i, prev.walk, trip[board] - (prev.path.lastOrNull()?.arrive ?: start) - prev.walk, trip[board], t)
                            val path = prev.path + ride
                            finish[stop.id]?.let { walk ->
                                val key = path.map { it.line.id to it.line.direction }
                                val option = Journey(path, walk, start)
                                val old = results[key]
                                if (old == null || option.minutes < old.minutes ||
                                    (option.minutes == old.minutes && option.walking < old.walking)) results[key] = option
                            }
                            if (t < (reached[stop.id]?.ready ?: Int.MAX_VALUE))
                                reached[stop.id] = Label(t, 0, path)
                        }
                        val label = marked[stop.id] ?: continue
                        if (label.ready <= t && label.path.none { it.line.id == line.id } &&
                            (prev == null || label.walk < prev.walk)) {
                            board = i
                            source = label
                        }
                    }
                }
            }
            marked.clear()
            for ((id, arrival) in reached) {
                if (arrival.ready >= (best[id] ?: Int.MAX_VALUE)) continue
                for ((next, w) in nearby(arrival.path.last().exit)) {
                    val ready = arrival.ready + maxOf(2, w)
                    if (ready >= (best[next] ?: Int.MAX_VALUE)) continue
                    best[next] = ready
                    marked[next] = arrival.copy(ready = ready, walk = w)
                }
            }
        }
        return rank(results.values.toList())
    }

    private fun cell(p: GeoPoint) = (p.lat * 250).toInt() to (p.lon * 150).toInt()

    fun rank(options: List<Journey>): List<Journey> {
        val sorted = options.sortedWith(compareBy<Journey> { it.minutes }.thenBy { it.walking }.thenBy { it.walkingMeters })
            .distinctBy { j -> j.rides.map { it.line.id to it.line.direction } }
        val fast = sorted.firstOrNull() ?: return emptyList()
        val optimal = sorted.minBy {
            val walkMinutes = if (it.footpaths.isEmpty()) it.walking.toDouble() else it.walkingMeters / 80
            it.minutes + it.transfers * 8 + walkMinutes / 2
        }
        val direct = sorted.minWith(compareBy<Journey> { it.transfers }
            .thenBy { it === optimal || it === fast }.thenBy { it.minutes })
        return buildList {
            add(optimal.copy(badge = "Оптимальный"))
            if (direct !== optimal) {
                add(direct.copy(badge = if (direct.transfers == 0) "Без пересадок" else "Меньше пересадок"))
            }
            if (fast !== optimal && fast !== direct) add(fast.copy(badge = "Самый быстрый"))
            addAll(sorted.filter { it !== optimal && it !== direct && it !== fast })
        }
    }
}
