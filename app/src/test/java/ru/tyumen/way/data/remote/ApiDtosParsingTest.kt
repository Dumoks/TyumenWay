package ru.tyumen.way.data.remote

import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiDtosParsingTest {

    private val json = NetworkModule.json

    @Test
    fun timesResponse_parsesRealShapeIncludingNullsAndUnknownFields() {
        val raw = """
            {
              "total": 1,
              "objects": [
                {
                  "short_trip": ["08:00"],
                  "is_forward": true,
                  "very_big_car_times": ["07:34"],
                  "prev_cps": [148],
                  "dop_times": {
                    "27975": {"forward": true, "name": "Рейс до Дом Обороны", "times": ["23:02"]}
                  },
                  "is_primary": true,
                  "next_cps": [186],
                  "direction": "ул. Энтузиастов - Школа №73",
                  "is_middle_and_small": null,
                  "times": ["06:42", "07:16"],
                  "checkpoint": {"id": 146, "name": "ул. Холодильная"},
                  "route_id": 14,
                  "intervals": [10, 63],
                  "is_end": false,
                  "physically_challenged_support": ["06:42"],
                  "order": 15,
                  "middle_car_times": null,
                  "some_future_field": {"nested": true}
                }
              ],
              "success": true
            }
        """.trimIndent()

        val parsed = json.decodeFromString<ApiListResponse<TimesEntryDto>>(raw)

        assertEquals(1, parsed.total)
        assertEquals(true, parsed.success)
        val entry = parsed.objects.single()
        assertEquals(146, entry.checkpoint.id)
        assertEquals("ул. Холодильная", entry.checkpoint.name)
        assertEquals(14, entry.routeId)
        assertTrue(entry.isForward)
        assertTrue(entry.isPrimary)
        assertEquals(15, entry.order)
        assertEquals(listOf("06:42", "07:16"), entry.times)
        assertEquals(listOf("08:00"), entry.shortTrip)
        assertEquals(listOf("07:34"), entry.veryBigCarTimes)
        assertEquals(emptyList<String>(), entry.middleCarTimes)
        assertEquals(listOf("06:42"), entry.lowFloorTimes)
        assertNull(entry.isMiddleAndSmall)
        assertFalse(entry.isEnd)
        assertEquals("Рейс до Дом Обороны", entry.dopTimes.getValue("27975").name)
        assertEquals(listOf("23:02"), entry.dopTimes.getValue("27975").times)
    }

    @Test
    fun checkpointsAndRoutes_parseSnakeCaseFields() {
        val checkpointsRaw = """
            {
              "total": 2,
              "objects": [
                {
                  "code_number": "02083",
                  "projected_lat": 57.1076,
                  "name": "ДК Поиск",
                  "lon": 65.7334,
                  "heading": 204.0,
                  "projected_lon": 65.7334,
                  "lat": 57.1076,
                  "routes_ids": [836, 1211],
                  "id": 1,
                  "description": "ул. А. Пушкина, 11 а"
                },
                {
                  "id": 2,
                  "name": "Без описания",
                  "lat": 57.15,
                  "lon": 65.53
                }
              ]
            }
        """.trimIndent()
        val checkpoints = json.decodeFromString<ApiListResponse<CheckpointDto>>(checkpointsRaw)
        assertEquals(2, checkpoints.objects.size)
        with(checkpoints.objects[0]) {
            assertEquals(1, id)
            assertEquals("02083", codeNumber)
            assertEquals("ДК Поиск", name)
            assertEquals("ул. А. Пушкина, 11 а", description)
            assertEquals(listOf(836, 1211), routeIds)
            assertEquals(204.0, heading!!, 0.0001)
        }
        with(checkpoints.objects[1]) {
            assertEquals("", description)
            assertEquals("", codeNumber)
            assertNull(heading)
            assertTrue(routeIds.isEmpty())
        }

        val routesRaw = """
            {
              "total": 1,
              "objects": [
                {
                  "id": 14,
                  "name": "1",
                  "description": "ул. Энтузиастов - Школа №73",
                  "active_from": "2014-03-25",
                  "active_to": "2030-05-01",
                  "new": false,
                  "outdated": false,
                  "dates": ["2026-12-24", "2026-12-25"],
                  "checkpoints": [146, 148, 149]
                }
              ]
            }
        """.trimIndent()
        val routes = json.decodeFromString<ApiListResponse<RouteDto>>(routesRaw)
        val route = routes.objects.single()
        assertEquals(14, route.id)
        assertEquals("1", route.name)
        assertFalse(route.isNew)
        assertFalse(route.outdated)
        assertEquals(listOf("2026-12-24", "2026-12-25"), route.dates)
        assertEquals(listOf(146, 148, 149), route.checkpoints)
    }

    @Test
    fun routeKindsCheckpointsAndSequence_parse() {
        val kinds = json.decodeFromString<ApiListResponse<RouteKindDto>>(
            """{"total":1,"objects":[{"id":1300,"name":"21","route_kind":"Пригородный","checkpoints_ids":[1,2]}]}""",
        )
        assertEquals("Пригородный", kinds.objects.single().routeKind)

        val routeCheckpoints = json.decodeFromString<ApiListResponse<RouteCheckpointDto>>(
            """{"total":1,"objects":[{"end":true,"checkpoint_id":333,"primary":true,"route_id":14,"forward":false,"order":0}]}""",
        )
        with(routeCheckpoints.objects.single()) {
            assertEquals(333, checkpointId)
            assertEquals(14, routeId)
            assertFalse(forward)
            assertTrue(primary)
            assertTrue(end)
        }

        val sequence = json.decodeFromString<ApiListResponse<RouteSequenceDto>>(
            """{"total":1,"objects":[{"forward":true,"route_id":14,"primary":true,"id":599743,"path":["65.6687936 57.1543562","65.6688780 57.1544010"]}]}""",
        )
        with(sequence.objects.single()) {
            assertEquals(14, routeId)
            assertTrue(forward)
            assertTrue(primary)
            assertEquals(listOf("65.6687936 57.1543562", "65.6688780 57.1544010"), path)
        }
    }
}
