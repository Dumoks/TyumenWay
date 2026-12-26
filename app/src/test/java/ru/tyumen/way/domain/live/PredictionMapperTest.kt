package ru.tyumen.way.domain.live

import java.time.OffsetDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.tyumen.way.data.remote.CarDto
import ru.tyumen.way.data.remote.PredictionInfoDto
import ru.tyumen.way.data.remote.PredictionObjectDto
import ru.tyumen.way.data.remote.PredictionOrderItemDto
import ru.tyumen.way.data.remote.PredictionResponse

class PredictionMapperTest {

    private fun tyumenMillis(iso: String): Long = OffsetDateTime.parse(iso).toInstant().toEpochMilli()

    @Test
    fun etaMinutes_usesDeparturePlanAndRoundsUp() {
        val now = tyumenMillis("2026-12-25T14:00:30+05:00")
        val info = PredictionInfoDto(
            precise = true,
            departurePlan = "2026-12-25T14:04:31+05:00",
            time = "14:04:31",
        )
        // 4 минуты 1 секунда → округление вверх до 5 минут.
        assertEquals(5, PredictionMapper.etaMinutes(info, now))
        assertEquals("14:04", PredictionMapper.arrivalTimeLabel(info))
    }

    @Test
    fun etaMinutes_clampsSlightlyLatePredictionToZeroAndDropsStale() {
        val now = tyumenMillis("2026-12-25T14:00:00+05:00")
        val slightlyLate = PredictionInfoDto(departurePlan = "2026-12-25T13:55:00+05:00")
        val stale = PredictionInfoDto(departurePlan = "2026-12-25T13:30:00+05:00")

        assertEquals(0, PredictionMapper.etaMinutes(slightlyLate, now))
        assertNull(PredictionMapper.etaMinutes(stale, now))
    }

    @Test
    fun etaMinutes_fallsBackToClockTimeAndHandlesMidnight() {
        val lateEvening = tyumenMillis("2026-12-25T23:55:00+05:00")
        val afterMidnight = PredictionInfoDto(time = "00:05:00")
        assertEquals(10, PredictionMapper.etaMinutes(afterMidnight, lateEvening))
        assertEquals("00:05", PredictionMapper.arrivalTimeLabel(afterMidnight))

        val morning = tyumenMillis("2026-12-25T10:00:00+05:00")
        val future = PredictionInfoDto(time = "10:05:30")
        assertEquals(6, PredictionMapper.etaMinutes(future, morning))
        assertEquals("10:05", PredictionMapper.arrivalTimeLabel(future))
        assertNull(PredictionMapper.etaMinutes(PredictionInfoDto(time = ""), morning))
    }

    @Test
    fun mapPredictions_expandsOrderJoinsCarsFiltersStaleAndSorts() {
        val now = tyumenMillis("2026-12-25T14:00:00+05:00")
        val response = PredictionResponse(
            total = 2,
            objects = listOf(
                PredictionObjectDto(
                    routeId = 14,
                    checkpointId = 146,
                    order = listOf(
                        PredictionOrderItemDto(
                            distance = 2500.0,
                            carId = 101,
                            checkpointsToCurrent = 3,
                            prediction = PredictionInfoDto(
                                precise = true,
                                departurePlan = "2026-12-25T14:08:00+05:00",
                            ),
                        ),
                        PredictionOrderItemDto(
                            distance = 800.0,
                            carId = 102,
                            checkpointsToCurrent = 1,
                            prediction = PredictionInfoDto(
                                precise = false,
                                isPlan = true,
                                departurePlan = "2026-12-25T14:03:00+05:00",
                            ),
                        ),
                        PredictionOrderItemDto(
                            distance = 900.0,
                            carId = 103,
                            checkpointsToCurrent = 1,
                            prediction = PredictionInfoDto(
                                departurePlan = "2026-12-25T13:20:00+05:00",
                            ),
                        ),
                    ),
                ),
                PredictionObjectDto(
                    routeId = 1251,
                    checkpointId = 741,
                    order = listOf(
                        PredictionOrderItemDto(
                            distance = 6325.0,
                            carId = 104,
                            checkpointsToCurrent = 9,
                            prediction = PredictionInfoDto(
                                precise = true,
                                departurePlan = "2026-12-25T14:12:00+05:00",
                            ),
                        ),
                    ),
                ),
            ),
        )
        val cars = mapOf(
            101 to CarDto(id = 101, number = "А001АА72"),
            102 to CarDto(id = 102, number = "В222ВВ72"),
        )

        val predictions = PredictionMapper.mapPredictions(response, cars, now)

        assertEquals(3, predictions.size)
        val first = predictions[0]
        assertEquals(14, first.routeId)
        assertEquals(146, first.stopId)
        assertEquals(102, first.carId)
        assertEquals("В222ВВ72", first.carNumber)
        assertEquals(3, first.etaMinutes)
        assertEquals("14:03", first.arrivalTime)
        assertEquals(false, first.precise)
        assertEquals(true, first.isPlan)
        assertEquals(800, first.distanceMeters)

        val second = predictions[1]
        assertEquals(101, second.carId)
        assertEquals("А001АА72", second.carNumber)
        assertEquals(8, second.etaMinutes)
        assertEquals(2500, second.distanceMeters)

        val third = predictions[2]
        assertEquals(1251, third.routeId)
        assertEquals(741, third.stopId)
        assertEquals(104, third.carId)
        assertNull(third.carNumber)
        assertEquals(12, third.etaMinutes)
    }

    @Test
    fun etaMinutes_acceptsInstantFormatWithoutOffset() {
        val now = tyumenMillis("2026-12-25T10:00:00+05:00")
        val info = PredictionInfoDto(departurePlan = "2026-12-25T05:02:01Z")
        assertEquals(3, PredictionMapper.etaMinutes(info, now))
    }
}
