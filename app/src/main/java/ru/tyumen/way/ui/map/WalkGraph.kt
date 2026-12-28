package ru.tyumen.way.ui.map

import java.io.DataInputStream
import java.io.InputStream
import java.util.PriorityQueue
import java.util.zip.GZIPInputStream
import kotlin.math.hypot
import ru.tyumen.way.domain.GeoPoint
import ru.tyumen.way.domain.RouteGeo

// One connected component. Each signed edge stores a relative node id and a road penalty bit.
internal class WalkGraph(input: InputStream) {
    private val lat: IntArray
    private val lon: IntArray
    private val offsets: IntArray
    private val edges: IntArray

    init {
        DataInputStream(GZIPInputStream(input).buffered()).use { data ->
            val count = data.readInt()
            lat = IntArray(count)
            lon = IntArray(count)
            offsets = IntArray(count + 1)
            var links = IntArray(count * 3)
            for (i in lat.indices) {
                lat[i] = data.readInt()
                lon[i] = data.readInt()
                val end = offsets[i] + data.readUnsignedByte()
                if (end > links.size) links = links.copyOf(end * 2)
                for (j in offsets[i] until end) links[j] = data.readInt() + 2 * i
                offsets[i + 1] = end
            }
            edges = links
        }
    }

    private fun nearest(p: GeoPoint): Int {
        val x = p.lat * 1e6
        val y = p.lon * 1e6
        var best = Double.POSITIVE_INFINITY
        var node = 0
        for (i in lat.indices) {
            val dx = lat[i] - x
            val dy = (lon[i] - y) * .542
            val d = dx * dx + dy * dy
            if (d < best) {
                best = d
                node = i
            }
        }
        return node
    }

    // Same local projection for edge costs and the admissible straight-line heuristic.
    private fun distance(i: Int, j: Int) =
        hypot((lat[i] - lat[j]).toDouble(), (lon[i] - lon[j]) * .542)

    private data class Visit(val node: Int, val cost: Double, val estimate: Double)

    fun route(a: GeoPoint, b: GeoPoint): Footpath {
        if (a == b) return Footpath(listOf(a), 0.0)
        val start = nearest(a)
        val goal = nearest(b)
        val open = PriorityQueue(compareBy(Visit::estimate))
        val costs = DoubleArray(lat.size) { Double.POSITIVE_INFINITY }
        val parent = IntArray(lat.size)
        costs[start] = 0.0
        open.add(Visit(start, 0.0, distance(start, goal)))
        while (open.isNotEmpty()) {
            val (i, cost) = open.remove()
            if (cost > costs[i]) continue
            if (i == goal) break
            for (j in offsets[i] until offsets[i + 1]) {
                val next = edges[j] ushr 1
                val weight = if (edges[j] and 1 == 0) 1.0 else 1.35
                val candidate = cost + distance(i, next) * weight
                if (candidate < costs[next]) {
                    parent[next] = i
                    costs[next] = candidate
                    open.add(Visit(next, candidate, candidate + distance(next, goal)))
                }
            }
        }
        check(costs[goal].isFinite())
        val points = buildList {
            add(b)
            var i = goal
            while (true) {
                val p = GeoPoint(lat[i] / 1e6, lon[i] / 1e6)
                if (last() != p) add(p)
                if (i == start) break
                i = parent[i]
            }
            if (last() != a) add(a)
        }.asReversed()
        return Footpath(points, points.zipWithNext(RouteGeo::distanceMeters).sum())
    }
}
