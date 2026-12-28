package ru.tyumen.way.ui.map

import android.app.Application
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.tyumen.way.domain.GeoPoint
import ru.tyumen.way.domain.Payment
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
