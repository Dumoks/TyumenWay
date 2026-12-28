package ru.tyumen.way.ui.map

import android.app.Application
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.tyumen.way.domain.*
import ru.tyumen.way.ui.parseRelease
import ru.tyumen.way.ui.TravelPreferences

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CityResponseTest {
    @Test fun geocoderFiltersForeignResultsAndReadsHouseNumbers() {
        val result = JSONObject("""{"features":[
            {"geometry":{"coordinates":[65.53,57.15]},"properties":{"city":"Тюмень","street":"Ленина","housenumber":"1"}},
            {"geometry":{"coordinates":[65.52,57.16]},"properties":{"city":"Другой","name":"Школа"}}
        ]}""")
        assertEquals("Ленина, 1", parsePlaces(result).single().title)
        assertTrue(parsePlaces(result, GeoPoint(57.16, 65.51)).isEmpty())
    }

    @Test fun reverseNeverUsesNamesOrDistantAddresses() {
        val point = GeoPoint(57.15, 65.53)
        val data = JSONObject("""{"features":[
            {"geometry":{"coordinates":[65.53,57.15]},"properties":{"name":"ТРЦ Кристалл"}},
            {"geometry":{"coordinates":[65.53,57.1513]},"properties":{"name":"Ozon","street":"ул. Пермякова","housenumber":"50к1"}},
            {"geometry":{"coordinates":[65.53,57.1514]},"properties":{"street":"ул. Дальняя"}},
            {"geometry":{"coordinates":[65.53,57.15]},"properties":{"name":"Школа","street":"улица Осипенко"}}
        ]}""")
        assertEquals(listOf("ул. Осипенко", "ул. Пермякова, 50 к1"), parsePlaces(data, point).map { it.title })
        assertTrue(parsePlaces(data).any { it.title == "Ozon" })
    }

    @Test fun rejectsDrivingDirectionsAndKeepsPedestrianShape() {
        val a = GeoPoint(57.15, 65.53)
        val b = GeoPoint(57.15, 65.532)
        fun path(mode: String) = parseFootpath(JSONObject("""{"routes":[{
            "distance":190,"legs":[{"steps":[{"mode":"$mode"}]}],
            "geometry":{"coordinates":[[65.53,57.15],[65.531,57.1502],[65.532,57.15]]}
        }]}"""), a, b)
        assertNull(path("driving"))
        val walk = requireNotNull(path("walking"))
        assertEquals(3, walk.points.size)
        assertEquals(3, walk.minutes)
    }

    @Test fun stableReleaseOnlyAllowsOwnVersionedApks() {
        val name = "TyumenWay-v1.5.0-universal-release.apk"
        val url = "https://github.com/Dumoks/TyumenWay/releases/download/v1.5.0/$name"
        val json = JSONObject("""{"tag_name":"v1.5.0","body":"Изменения","assets":[
            {"name":"$name","browser_download_url":"$url","size":12345}
        ]}""")
        fun parse() = parseRelease(json, "1.4.0", listOf("arm64-v8a"))
        assertEquals(url, parse()?.url)
        assertEquals("Изменения", parse()?.notes)
        assertNull(parseRelease(json, "1.5.0", listOf("arm64-v8a")))
        json.put("prerelease", true)
        assertNull(parse())
        json.put("prerelease", false)
        json.getJSONArray("assets").getJSONObject(0).put("browser_download_url", "https://example.org/$name")
        assertThrows(IllegalArgumentException::class.java) { parse() }
    }

    @Test fun reroutesAccessTransferAndEgressAndRecomputesFare() = runTest {
        // Each walking leg connects two adjacent OSM nodes less than a minute apart.
        fun line(id: Int, from: GeoPoint, to: GeoPoint, vararg times: IntArray) = Service(
            id, id.toString(), 0, listOf(Station(id * 2, "A", from, 0),
                Station(id * 2 + 1, "B", to, 1)), times.toList(),
        )
        val lines = listOf(
            line(1, GeoPoint(57.150933, 65.497901), GeoPoint(57.14953, 65.529671), intArrayOf(605, 660)),
            line(2, GeoPoint(57.149897, 65.529063), GeoPoint(57.15013, 65.559829), intArrayOf(662, 670), intArrayOf(670, 680)),
        )
        val a = GeoPoint(57.150371, 65.498016)
        val b = GeoPoint(57.150517, 65.560573)
        val options = Raptor.plan(lines, a, b, 600)
        val requests = mutableListOf<String>()
        val router = WalkingRouter { url ->
            requests += url.host
            val (from, to) = url.pathSegments.last().split(';')
            JSONObject("""{"routes":[{"distance":241,"legs":[{"steps":[{"mode":"walking"}]}],
                "geometry":{"coordinates":[[$from],[$to]]}}]}""")
        }
        val graph = WalkGraph(java.io.File("src/main/assets/tyumen_walk_graph.bin").inputStream())
        val offline = refine(options, a, b, false, { graph }, router).single()
        assertTrue(requests.isEmpty())
        val result = refine(options, a, b, true, { graph }, router).single()
        assertEquals(List(3) { "routing.openstreetmap.de" }, requests)
        assertEquals(723.0, result.walkingMeters, 0.01)
        assertEquals(3, result.footpaths.size)
        assertEquals(670, result.rides.last().depart)
        val date = java.time.LocalDate.of(2026, 12, 31)
        assertEquals(4200, Payment.TTS.fare(date, offline.rides.map { it.depart }))
        assertEquals(8400, Payment.TTS.fare(date, result.rides.map { it.depart }))
    }

    @Test fun skipAndPaymentPersistAcrossRestarts() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val travel = TravelPreferences(context)
        assertTrue(travel.asking)
        travel.choose(null)
        assertFalse(TravelPreferences(context).asking)
        travel.choose(Payment.TTS)
        assertEquals(Payment.TTS, TravelPreferences(context).payment)
    }
}
