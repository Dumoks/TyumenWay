package ru.tyumen.way.data.remote

import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveDtosParsingTest {

    private val json = NetworkModule.json

    @Test
    fun predictionResponse_parsesStopAndRouteLevelPayloads() {
        val raw = """
            {
              "total": 2,
              "objects": [
                {
                  "route_id": 1251,
                  "checkpoint_id": 741,
                  "order": [
                    {
                      "distance": 6325,
                      "car_id": 10334,
                      "prediction": {
                        "precise": true,
                        "is_plan": false,
                        "accurancy": 50,
                        "departure_plan": "2026-12-24T23:29:46+05:00",
                        "time": "23:30:06",
                        "extra_future_field": 1
                      },
                      "checkpoints_to_current": 9
                    },
                    {
                      "distance": 1200.5,
                      "car_id": 10335,
                      "prediction": {
                        "time": "23:40:00"
                      }
                    }
                  ]
                },
                {
                  "route_id": 996,
                  "checkpoint_id": 1018,
                  "order": []
                }
              ],
              "request_time": "2026-12-25 00:32:01.338329+05:00",
              "success": true
            }
        """.trimIndent()

        val parsed = json.decodeFromString<PredictionResponse>(raw)

        assertEquals(2, parsed.total)
        assertEquals(true, parsed.success)
        assertEquals("2026-12-25 00:32:01.338329+05:00", parsed.requestTime)
        assertEquals(2, parsed.objects.size)

        val first = parsed.objects[0]
        assertEquals(1251, first.routeId)
        assertEquals(741, first.checkpointId)
        assertEquals(2, first.order.size)
        val item = first.order[0]
        assertEquals(6325.0, item.distance, 0.001)
        assertEquals(10334, item.carId)
        assertEquals(9, item.checkpointsToCurrent)
        assertTrue(item.prediction.precise)
        assertFalse(item.prediction.isPlan)
        assertEquals(50, item.prediction.accurancy)
        assertEquals("2026-12-24T23:29:46+05:00", item.prediction.departurePlan)
        assertEquals("23:30:06", item.prediction.time)

        val minimal = first.order[1]
        assertEquals(1200.5, minimal.distance, 0.001)
        assertEquals(10335, minimal.carId)
        assertEquals(0, minimal.checkpointsToCurrent)
        assertFalse(minimal.prediction.precise)
        assertNull(minimal.prediction.departurePlan)
        assertEquals("23:40:00", minimal.prediction.time)

        val empty = parsed.objects[1]
        assertEquals(996, empty.routeId)
        assertEquals(1018, empty.checkpointId)
        assertTrue(empty.order.isEmpty())
    }

    @Test
    fun carsResponse_parsesSnakeCaseAndDefaults() {
        val raw = """
            {
              "total": 2,
              "objects": [
                {
                  "has_air_conditioner": false,
                  "has_equipment_for_disabled_persons": true,
                  "car_class_id": 5,
                  "id": 10500,
                  "number": "TEST-01"
                },
                {
                  "id": 10501
                }
              ]
            }
        """.trimIndent()

        val parsed = json.decodeFromString<ApiListResponse<CarDto>>(raw)
        assertEquals(2, parsed.objects.size)
        with(parsed.objects[0]) {
            assertEquals(10500, id)
            assertEquals("TEST-01", number)
            assertEquals(5, carClassId)
            assertFalse(hasAirConditioner)
            assertTrue(hasEquipmentForDisabledPersons)
        }
        with(parsed.objects[1]) {
            assertEquals(10501, id)
            assertEquals("", number)
            assertEquals(0, carClassId)
            assertFalse(hasEquipmentForDisabledPersons)
        }
    }
}
