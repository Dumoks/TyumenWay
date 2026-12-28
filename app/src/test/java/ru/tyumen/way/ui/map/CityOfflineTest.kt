package ru.tyumen.way.ui.map

import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import ru.tyumen.way.data.local.StopEntity
import ru.tyumen.way.domain.GeoPoint
import ru.tyumen.way.domain.RouteGeo

class CityOfflineTest {
    private val a = GeoPoint(57.117144, 65.549561)
    private val b = GeoPoint(57.119369, 65.579187)

    companion object {
        private val index by lazy { CityIndex(File("src/main/assets/tyumen_places.bin").inputStream()) }
        private val graph by lazy { WalkGraph(File("src/main/assets/tyumen_walk_graph.bin").inputStream()) }
    }

    @Test fun strictLocalLabelsAndFallback() {
        assertNull(index.reverse(GeoPoint(57.1640, 65.553)))
        assertEquals("ул. Дмитрия Менделеева, 1а", index.reverse(a)?.title)
        assertEquals("ул. Пермякова, 50", index.reverse(b)?.title)
        assertEquals("ул. Осипенко, 39а", formatAddress("улица Осипенко", "39А"))
        assertEquals("ул. Пермякова, 50 к1 стр2", formatAddress("улица Пермякова", "50 корпус 1 стр. 2"))
        assertEquals("ул. Пермякова", formatAddress("улица Пермякова", "Ozon"))
        val stop = StopEntity(1, "Тест", "", a.lat + .003, a.lon)
        assertEquals("Рядом с ост. Тест", nearbyName(a, listOf(stop)))
        assertEquals("Точка на карте (57.1171, 65.5496)", nearbyName(a, listOf(stop.copy(lat = a.lat + .004))))
    }

    @Test fun offlineSuggestionsIncludeStreetsStopsHousesAndTypos() {
        val stop = StopEntity(1, "Рынок", "ул. Пермякова", b.lat, b.lon)
        for (text in listOf("ул пермякова", "Пермякова улица", "перм", "пермякава", "пирмякава")) {
            val matches = index.search(text, listOf(stop)).take(10)
            assertTrue(text, matches.any { it.title == "ул. Пермякова" })
            assertTrue(text, matches.any { it.title.startsWith("ул. Пермякова, ") })
            assertTrue(text, matches.any { it.title == "Рынок" })
        }
        assertEquals(listOf("пермякова", "50", "к1"), words("УЛ. Пермякова д.50 корп. 1"))
        assertEquals(words("Пермякова 50 к1"), words("ул пермякова 50к1"))
        assertTrue(index.search("пермякова 50", emptyList()).any { it.title == "ул. Пермякова, 50" })
        assertTrue(index.search("Кристалл", emptyList()).any { "Кристалл" in it.title })
    }

    @Test fun timeoutAndOfflineUseSameNetwork() = runTest {
        var requests = 0
        val router = WalkingRouter { requests++; delay(5000); null }
        val offline = router.route(a, b, false) { graph }
        assertEquals(0, requests)
        assertEquals(offline, router.route(a, b, true) { graph })
        assertEquals(1, requests)
        assertTrue(offline.points.size > 10)
        assertEquals(a, offline.points.first())
        assertEquals(b, offline.points.last())
        assertTrue(offline.meters > RouteGeo.distanceMeters(a, b))
        assertTrue(offline.meters < 4000)
        val outside = GeoPoint(58.0, 65.5)
        assertEquals(listOf(a, outside), router.route(a, outside, false) { graph }.points)
    }
}
