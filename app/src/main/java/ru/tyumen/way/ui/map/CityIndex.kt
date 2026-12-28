package ru.tyumen.way.ui.map

import java.io.InputStream
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import ru.tyumen.way.data.local.StopEntity
import ru.tyumen.way.domain.GeoPoint
import ru.tyumen.way.domain.RouteGeo
import ru.tyumen.way.util.TextNormalizer

private val building = Regex("""\s*(корпус|корп|к|строение|стр)\.?\s*(?=\d)""")
private val housePattern = Regex("""\d+[а-яa-z]?(?:[/\-]\d+[а-яa-z]?)*(?: (?:к|стр)\d+[а-яa-z]?)*""")

internal fun formatAddress(street: String, house: String = ""): String {
    val road = street.trim().replace("улица ", "ул. ", ignoreCase = true)
        .replace(" улица", "", ignoreCase = true).let {
            if (street.endsWith(" улица", true)) "ул. $it" else it
        }
    val number = building.replace(house.lowercase().trim()) {
        if (it.groupValues[1].startsWith("к")) " к" else " стр"
    }.trim()
    return if (housePattern.matches(number)) "$road, $number" else road
}

internal fun nearbyName(point: GeoPoint, stops: List<StopEntity>): String {
    val nearest = stops.minByOrNull { RouteGeo.distanceMeters(point, GeoPoint(it.lat, it.lon)) }
    if (nearest != null && RouteGeo.distanceMeters(point, GeoPoint(nearest.lat, nearest.lon)) <= 400) {
        return "Рядом с ост. " + nearest.name
    }
    return String.format(Locale.ROOT, "Точка на карте (%.4f, %.4f)", point.lat, point.lon)
}

private val types = setOf("тюмень", "ул", "улица", "пр", "проспект", "пер", "переулок",
    "бульвар", "мкр", "микрорайон", "тракт", "дом", "д")
private val separators = Regex("[^а-яa-z0-9]+")
private val home = Regex("""\b(?:дом|д)\.?\s*(?=\d)""")

internal fun words(text: String): List<String> {
    val raw = TextNormalizer.normalize(text).replace("пр-т", "проспект").replace("б-р", "бульвар")
        .replace(home, "")
    return building.replace(raw) {
        if (it.groupValues[1].startsWith("к")) " к" else " стр"
    }.split(separators).filter { it.isNotEmpty() && it !in types }.map { if (it == "трц") "тц" else it }
}

private fun edits(a: String, b: String): Int {
    val limit = if (a.length >= 7) 2 else 1
    if (a.length < 4 || abs(a.length - b.length) > limit) return 99
    val row = IntArray(b.length + 1) { it }
    for (i in a.indices) {
        var diagonal = row[0]++
        var best = row[0]
        for (j in b.indices) {
            val old = row[j + 1]
            row[j + 1] = minOf(old + 1, row[j] + 1, diagonal + if (a[i] == b[j]) 0 else 1)
            diagonal = old
            best = minOf(best, row[j + 1])
        }
        if (best > limit) return 99
    }
    return if (row.last() <= limit) 2 + row.last() else 99
}

private class Query(text: String) {
    val terms = words(text)
    private val cache = terms.map { HashMap<String, Int>() }

    fun score(tokens: List<String>): Int {
        var total = 0
        for ((i, term) in terms.withIndex()) {
            val best = tokens.minOfOrNull { token ->
                cache[i].getOrPut(token) {
                    when {
                        token == term -> 0
                        term.any(Char::isDigit) -> if (token.takeWhile(Char::isDigit) == term) 1 else 99
                        token.startsWith(term) -> 1
                        term.length >= 3 && term in token -> 2
                        else -> edits(term, token)
                    }
                }
            } ?: return 99
            if (best == 99) return 99
            total += best
        }
        return total
    }
}

internal fun localSearch(query: String): List<Endpoint> {
    val key = Query(query)
    if (key.terms.isEmpty()) return emptyList()
    return landmarks.filter { key.score(words(it.title + " " + it.detail)) < 99 }
}

internal class CityIndex(input: InputStream) {
    private data class Entry(val kind: Char, val place: Endpoint, val tokens: List<String>)
    private val counts = HashMap<String, Int>()
    private val entries = ArrayList<Entry>()
    private val streets = HashMap<String, MutableList<GeoPoint>>()

    init {
        GZIPInputStream(input).bufferedReader().useLines { rows ->
            rows.forEach { row ->
                val (type, title, lat, lon, detail) = row.split('\t')
                val p = GeoPoint(lat.toInt() / 1e6, lon.toInt() / 1e6)
                if (type == "S") {
                    streets.getOrPut(title) { mutableListOf() }.add(p)
                } else {
                    val label = if (type == "H") formatAddress(title.substringBefore(", "), title.substringAfter(", ")) else title
                    if (type == "H") {
                        val road = label.substringBefore(", ")
                        counts[road] = counts.getOrDefault(road, 0) + 1
                    }
                    entries.add(Entry(type.first(), Endpoint(label, p, detail), words("$label $detail")))
                }
            }
        }
        for ((name, points) in streets) {
            entries.add(Entry('S', Endpoint(formatAddress(name), points[points.size / 2]), words(name)))
        }
    }

    fun reverse(point: GeoPoint): Endpoint? {
        var nearest: Endpoint? = null
        var distance = 150.0
        fun consider(p: GeoPoint, name: String) {
            if (abs(p.lat - point.lat) > .0014 || abs(p.lon - point.lon) > .0026) return
            val d = RouteGeo.distanceMeters(point, p)
            if (d <= distance) {
                distance = d
                nearest = Endpoint(name, p)
            }
        }
        for (e in entries) if (e.kind == 'H') consider(e.place.point, e.place.title)
        if (distance > 45) {
            for ((street, points) in streets) for (p in points) consider(p, street)
        }
        return nearest?.let { it.copy(title = formatAddressIfStreet(it.title)) }
    }

    private fun formatAddressIfStreet(title: String) = if (", " in title) title else formatAddress(title)

    fun search(text: String, stops: List<StopEntity>): List<Endpoint> {
        val q = Query(text)
        if (q.terms.isEmpty()) return emptyList()
        val hits = entries.mapNotNull { e ->
            val score = q.score(e.tokens)
            if (score >= 99) null else e to score
        }.sortedWith(compareBy<Pair<Entry, Int>> { it.second }
            .thenByDescending { counts[it.first.place.title.substringBefore(", ")] ?: 0 }).map { it.first }
        val stations = stops.mapNotNull {
            val score = q.score(words(it.name + " " + it.street))
            if (score >= 99) null else Endpoint(it.name, GeoPoint(it.lat, it.lon), it.street, it.id) to score
        }.sortedBy { it.second }.map { it.first }
        fun group(kind: Char) = hits.filter { it.kind == kind }.map { it.place }
        val homes = group('H').distinctBy { it.title }
        val roads = group('S')
        val objects = localSearch(text) + group('P')
        val first = roads.take(1) + homes.take(1) + stations.take(2) + objects.take(2)
        return (first + roads + homes + stations + objects).distinctBy { it.title to it.point }
    }
}

internal class CityData(assets: android.content.res.AssetManager) {
    val index by lazy { CityIndex(assets.open("tyumen_places.bin")) }
    val graph by lazy { WalkGraph(assets.open("tyumen_walk_graph.bin")) }
}
