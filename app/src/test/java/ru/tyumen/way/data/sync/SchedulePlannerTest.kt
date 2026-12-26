package ru.tyumen.way.data.sync

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.tyumen.way.data.local.ExtraTrip
import ru.tyumen.way.data.local.RouteType
import ru.tyumen.way.data.local.ScheduleCandidate
import ru.tyumen.way.data.remote.CheckpointDto
import ru.tyumen.way.data.remote.CheckpointRefDto
import ru.tyumen.way.data.remote.ExtraTripDto
import ru.tyumen.way.data.remote.RouteCheckpointDto
import ru.tyumen.way.data.remote.RouteDto
import ru.tyumen.way.data.remote.RouteSequenceDto
import ru.tyumen.way.data.remote.TimesEntryDto
import ru.tyumen.way.domain.ScheduleResolver

class SchedulePlannerTest {

    private val stops: Map<Int, CheckpointDto> = listOf(
        checkpoint(1, "A"),
        checkpoint(2, "B"),
        checkpoint(3, "C"),
    ).associateBy { it.id }

    private val routeCheckpoints = listOf(
        RouteCheckpointDto(routeId = 14, checkpointId = 1, forward = true, primary = true, order = 0),
        RouteCheckpointDto(routeId = 14, checkpointId = 2, forward = true, primary = true, order = 1),
        RouteCheckpointDto(routeId = 14, checkpointId = 3, forward = true, primary = true, order = 2, end = true),
        RouteCheckpointDto(routeId = 14, checkpointId = 3, forward = false, primary = true, order = 0),
        RouteCheckpointDto(routeId = 14, checkpointId = 2, forward = false, primary = true, order = 1),
        RouteCheckpointDto(routeId = 14, checkpointId = 1, forward = false, primary = true, order = 2, end = true),
    )

    private val sequence = listOf(
        RouteSequenceDto(
            id = 1,
            routeId = 14,
            forward = true,
            primary = true,
            path = listOf("65.500 57.100", "65.510 57.110", "65.520 57.120"),
        ),
        RouteSequenceDto(
            id = 2,
            routeId = 14,
            forward = false,
            primary = true,
            path = listOf("65.520 57.120", "65.510 57.110", "65.500 57.100"),
        ),
    )

    private val weekdays = listOf(
        "2026-12-21", // Пн
        "2026-12-22", // Вт
        "2026-12-23", // Ср
        "2026-12-24", // Чт
        "2026-12-25", // Пт
    )
    private val saturday = "2026-12-26"
    private val sunday = "2026-12-27"
    private val holidayMonday = "2026-12-28"
    private val allDates = weekdays + listOf(saturday, sunday, holidayMonday)

    @Test
    fun buildRouteFile_buildsBaselinesOverridesAndMetadata() {
        val normalForward = entry(stopId = 1, forward = true, order = 0, times = listOf("7:00", "08:00", "08:00"))
            .copy(lowFloorTimes = listOf("07:00"), veryBigCarTimes = listOf("08:00"))
        val holidayForward = entry(
            stopId = 1,
            forward = true,
            order = 0,
            times = listOf("10:00"),
            isMiddleAndSmall = true,
        ).copy(
            dopTimes = mapOf(
                "1" to ExtraTripDto(forward = true, name = " Рейс до B ", times = listOf("10:05", "10:05")),
                "2" to ExtraTripDto(forward = true, name = "", times = listOf("10:20")),
                "3" to ExtraTripDto(forward = true, name = "Пустой", times = emptyList()),
            ),
        )
        val backwardConstant = entry(stopId = 3, forward = false, order = 0, times = listOf("09:00", "09:30"))

        val timesByDate = buildMap {
            weekdays.forEach { date ->
                put(date, listOf(normalForward, backwardConstant))
            }
            put(saturday, listOf(entry(stopId = 1, forward = true, order = 0, times = listOf("08:30")), backwardConstant))
            put(sunday, listOf(entry(stopId = 1, forward = true, order = 0, times = listOf("09:30")), backwardConstant))
            put(holidayMonday, listOf(holidayForward, backwardConstant))
        }

        val route = RouteDto(id = 14, name = " 14 ", description = "A - C", dates = allDates)

        val result = SchedulePlanner.buildRouteFile(
            route = route,
            routeKind = "Городской",
            checkpointsById = stops,
            routeCheckpoints = routeCheckpoints,
            sequence = sequence,
            timesByDate = timesByDate,
        )

        // Маршрут
        with(result.route) {
            assertEquals(14, id)
            assertEquals("14", number)
            assertEquals("A - C", name)
            assertEquals("Городской", kind)
            assertEquals(RouteType.MINIBUS, type)
            assertEquals("A → C", direction0Name)
            assertEquals("C → A", direction1Name)
            assertEquals("2026-12-21", scheduleHorizonStart)
            assertEquals("2026-12-28", scheduleHorizonEnd)
            assertEquals(allDates.joinToString(","), serviceDates)
        }

        // Связи остановок и направлений
        assertEquals(6, result.stops.size)
        val forwardStops = result.stops.filter { it.direction == 0 }.sortedBy { it.stopIndex }
        assertEquals(listOf(1, 2, 3), forwardStops.map { it.stopId })
        assertTrue(forwardStops.last().isEnd)
        assertTrue(result.stops.all { it.routeId == 14 && it.isPrimary })

        // Геометрия
        assertEquals(2, result.geometry.size)
        assertEquals("65.500000,57.100000;65.510000,57.110000;65.520000,57.120000", result.geometry[0].points)
        assertEquals(3, result.geometry[0].pointCount)
        assertEquals(0, result.geometry[0].direction)
        assertEquals(1, result.geometry[1].direction)

        // Расписание остановки 1 (прямое направление)
        val forwardSchedules = result.schedules.filter { it.stopId == 1 && it.direction == 0 }
        assertEquals(4, forwardSchedules.size)

        val weekdayBaseline = forwardSchedules.single { it.serviceDate == null && it.dayOfWeekMask == 31 }
        assertEquals("07:00,08:00", weekdayBaseline.times)
        assertEquals("07:00", weekdayBaseline.lowFloorTimes)
        assertEquals("08:00", weekdayBaseline.bigCarTimes)
        assertFalse(weekdayBaseline.isEnd)

        val saturdayBaseline = forwardSchedules.single { it.serviceDate == null && it.dayOfWeekMask == 32 }
        assertEquals("08:30", saturdayBaseline.times)

        val sundayBaseline = forwardSchedules.single { it.serviceDate == null && it.dayOfWeekMask == 64 }
        assertEquals("09:30", sundayBaseline.times)

        val holidayOverride = forwardSchedules.single { it.serviceDate == holidayMonday }
        assertEquals(1, holidayOverride.dayOfWeekMask)
        assertEquals("10:00", holidayOverride.times)
        val extraTrips = ScheduleResolver.decodeExtraTrips(holidayOverride.extraTripsJson)
        assertEquals(
            listOf(
                ExtraTrip(name = "Рейс до B", forward = true, times = listOf("10:05")),
                ExtraTrip(name = "Дополнительный рейс", forward = true, times = listOf("10:20")),
            ),
            extraTrips,
        )

        // Расписание остановки 3 (обратное направление): одинаково все 7 дней недели
        val backwardSchedules = result.schedules.filter { it.stopId == 3 && it.direction == 1 }
        assertEquals(1, backwardSchedules.size)
        val backwardBaseline = backwardSchedules.single()
        assertNull(backwardBaseline.serviceDate)
        assertEquals(127, backwardBaseline.dayOfWeekMask)
        assertEquals("09:00,09:30", backwardBaseline.times)
        assertEquals("[]", backwardBaseline.extraTripsJson)
    }

    @Test
    fun buildRouteFile_keepsBusTypeAndSingleDayMask() {
        val date = "2026-12-23" // Среда
        val route = RouteDto(id = 7, name = "7", description = "", dates = listOf(date))
        val times = mapOf(
            date to listOf(
                entry(stopId = 1, forward = true, order = 0, times = listOf("06:00"), isMiddleAndSmall = null),
                entry(stopId = 3, forward = false, order = 0, times = listOf("06:10"), isMiddleAndSmall = false),
            ),
        )

        val result = SchedulePlanner.buildRouteFile(
            route = route,
            routeKind = "",
            checkpointsById = stops,
            routeCheckpoints = routeCheckpoints,
            sequence = emptyList(),
            timesByDate = times,
        )

        assertEquals(RouteType.BUS, result.route.type)
        assertEquals("Маршрут 7", result.route.name)
        assertEquals("2026-12-23", result.route.scheduleHorizonStart)
        assertEquals("2026-12-23", result.route.scheduleHorizonEnd)
        assertEquals(2, result.schedules.size)
        assertTrue(result.schedules.all { it.serviceDate == null && it.dayOfWeekMask == 4 })
        assertTrue(result.geometry.isEmpty())
    }

    @Test
    fun buildRouteFile_skipsStopsUnknownToCheckpointDirectory() {
        val routeCheckpointsWithUnknown = routeCheckpoints + RouteCheckpointDto(
            routeId = 14,
            checkpointId = 999,
            forward = true,
            primary = false,
            order = 3,
        )
        val date = "2026-12-23"
        val times = mapOf(
            date to listOf(
                entry(stopId = 1, forward = true, order = 0, times = listOf("06:00")),
                entry(stopId = 999, forward = true, order = 3, times = listOf("06:30"), isPrimary = false),
            ),
        )

        val result = SchedulePlanner.buildRouteFile(
            route = RouteDto(id = 14, name = "14", description = "A - C", dates = listOf(date)),
            routeKind = "Городской",
            checkpointsById = stops,
            routeCheckpoints = routeCheckpointsWithUnknown,
            sequence = emptyList(),
            timesByDate = times,
        )

        assertTrue(result.stops.none { it.stopId == 999 })
        assertTrue(result.schedules.none { it.stopId == 999 })
        assertEquals(1, result.schedules.size)
    }

    @Test
    fun buildRouteFile_usesGlobalHorizonAndExcludesDatesWithoutTimetable() {
        val route = RouteDto(
            id = 26,
            name = "26",
            description = "A - C",
            dates = listOf("2026-12-23", "2026-12-24"),
        )
        val times = mapOf(
            "2026-12-23" to listOf(
                entry(stopId = 1, forward = true, order = 0, times = listOf("06:00")),
                entry(stopId = 3, forward = false, order = 0, times = listOf("06:10")),
            ),
            "2026-12-24" to emptyList(),
        )

        val result = SchedulePlanner.buildRouteFile(
            route = route,
            routeKind = "Городской",
            checkpointsById = stops,
            routeCheckpoints = routeCheckpoints,
            sequence = emptyList(),
            timesByDate = times,
            globalHorizonStart = "2026-12-16",
            globalHorizonEnd = "2027-01-06",
        )

        assertEquals("2026-12-16", result.route.scheduleHorizonStart)
        assertEquals("2027-01-06", result.route.scheduleHorizonEnd)
        assertEquals("2026-12-23", result.route.serviceDates)
        assertEquals(2, result.schedules.size)
        assertTrue(result.schedules.all { it.serviceDate == null && it.dayOfWeekMask == 4 })

        // 24 декабря внутри общего горизонта, но маршрут в этот день не работает:
        // даже строка с маской на все дни недели не должна дать расписание.
        val candidatesForThursday = result.schedules.map { schedule ->
            ScheduleCandidate(
                schedule = schedule.copy(dayOfWeekMask = 127),
                routeNumber = result.route.number,
                routeName = result.route.name,
                routeType = result.route.type.name,
                serviceDates = result.route.serviceDates,
                horizonStart = result.route.scheduleHorizonStart,
                horizonEnd = result.route.scheduleHorizonEnd,
            )
        }
        assertTrue(ScheduleResolver.resolve(candidatesForThursday, LocalDate.of(2026, 12, 24)).entries.isEmpty())
    }

    @Test
    fun encodePath_deduplicatesPointsAndSkipsInvalid() {
        val encoded = SchedulePlanner.encodePath(
            listOf(
                "65.5 57.1",
                "65.5 57.1",
                "мусор",
                "200 57.1",
                "65.6 95.0",
                "0 0",
                "65.6 57.2",
            ),
        )
        assertNotNull(encoded)
        assertEquals("65.500000,57.100000;65.600000,57.200000", encoded?.first)
        assertEquals(2, encoded?.second)

        assertNull(SchedulePlanner.encodePath(listOf("65.5 57.1", "65.5 57.1")))
        assertNull(SchedulePlanner.encodePath(emptyList()))
    }

    @Test
    fun normalizeDates_filtersInvalidAndSortsDistinct() {
        val normalized = SchedulePlanner.normalizeDates(
            listOf("2026-12-25", "not-a-date", "2026-12-21", "2026-12-25", " 2026-12-22 "),
        )
        assertEquals(listOf("2026-12-21", "2026-12-22", "2026-12-25"), normalized)
    }

    private fun checkpoint(id: Int, name: String): CheckpointDto = CheckpointDto(
        id = id,
        name = name,
        description = "ул. $name",
        lat = 57.15 + id * 0.001,
        lon = 65.53 + id * 0.001,
        codeNumber = "000$id",
    )

    private fun entry(
        stopId: Int,
        forward: Boolean,
        order: Int,
        times: List<String>,
        isPrimary: Boolean = true,
        isEnd: Boolean = false,
        isMiddleAndSmall: Boolean? = false,
    ): TimesEntryDto = TimesEntryDto(
        checkpoint = CheckpointRefDto(id = stopId, name = "Stop $stopId"),
        routeId = 14,
        isForward = forward,
        isPrimary = isPrimary,
        order = order,
        times = times,
        isMiddleAndSmall = isMiddleAndSmall,
        isEnd = isEnd,
    )
}
