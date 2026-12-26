package ru.tyumen.way.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.tyumen.way.data.local.RouteType
import ru.tyumen.way.data.local.ScheduleCandidate
import ru.tyumen.way.data.local.ScheduleEntity

class ScheduleResolverTest {

    private val horizonStart = "2026-12-21"
    private val horizonEnd = "2026-12-28"
    private val serviceDates = "2026-12-21,2026-12-22,2026-12-23,2026-12-28"

    @Test
    fun exactDateRowWinsOverWeekdayBaseline() {
        val date = LocalDate.of(2026, 12, 28)
        val exact = candidate(
            serviceDate = "2026-12-28",
            dayOfWeekMask = 1,
            times = "10:00",
            extraTripsJson = """[{"name":"Рейс до B","forward":true,"times":["10:05"]}]""",
        )
        val baseline = candidate(serviceDate = null, dayOfWeekMask = 127, times = "07:00,08:00")

        val schedule = ScheduleResolver.resolve(listOf(exact, baseline), date)

        assertFalse(schedule.usesWeekdayFallback)
        assertEquals(1, schedule.entries.size)
        val entry = schedule.entries.single()
        assertTrue(entry.fromExactDate)
        assertEquals(listOf("10:00"), entry.times)
        assertEquals(listOf("10:00", "10:05"), entry.allDepartureTimes)
        assertEquals("Рейс до B", entry.extraTrips.single().name)
    }

    @Test
    fun baselineRowWithinHorizonIsExactForServiceDay() {
        val date = LocalDate.of(2026, 12, 23) // Среда, бит 4
        val baseline = candidate(
            serviceDate = null,
            dayOfWeekMask = 31,
            times = "06:42,07:16,08:00",
            lowFloorTimes = "06:42,08:00",
            shortTripTimes = "08:00",
        )

        val schedule = ScheduleResolver.resolve(listOf(baseline), date)

        assertFalse(schedule.usesWeekdayFallback)
        val entry = schedule.entries.single()
        assertFalse(entry.fromExactDate)
        assertEquals(listOf("06:42", "07:16", "08:00"), entry.allDepartureTimes)
        assertEquals(setOf("06:42", "08:00"), entry.lowFloorTimes)
        assertEquals(setOf("08:00"), entry.shortTripTimes)
    }

    @Test
    fun baselineRowIsDroppedWhenRouteDoesNotOperateWithinHorizon() {
        val date = LocalDate.of(2026, 12, 24) // Четверга нет в serviceDates
        val baseline = candidate(serviceDate = null, dayOfWeekMask = 127)

        val schedule = ScheduleResolver.resolve(listOf(baseline), date)

        assertTrue(schedule.entries.isEmpty())
        assertFalse(schedule.usesWeekdayFallback)
    }

    @Test
    fun dateOutsideHorizonUsesWeekdayBaselineAndSetsFallbackFlag() {
        val date = LocalDate.of(2027, 1, 4) // Понедельник вне горизонта
        val baseline = candidate(serviceDate = null, dayOfWeekMask = 127, times = "07:00,07:30")

        val schedule = ScheduleResolver.resolve(listOf(baseline), date)

        assertTrue(schedule.usesWeekdayFallback)
        val entry = schedule.entries.single()
        assertFalse(entry.fromExactDate)
        assertEquals(listOf("07:00", "07:30"), entry.allDepartureTimes)
    }

    @Test
    fun emptyCandidatesProduceEmptySchedule() {
        val date = LocalDate.of(2026, 12, 23)
        val schedule = ScheduleResolver.resolve(emptyList(), date)
        assertTrue(schedule.entries.isEmpty())
        assertFalse(schedule.usesWeekdayFallback)
        assertEquals(date, schedule.date)
    }

    @Test
    fun resolverKeepsFirstRowPerEntryKeyAndSeparatesDirections() {
        val date = LocalDate.of(2026, 12, 23)
        val forward = candidate(
            direction = 0,
            stopIndex = 3,
            serviceDate = null,
            dayOfWeekMask = 31,
            times = "07:00",
        )
        val forwardDuplicateBaseline = candidate(
            direction = 0,
            stopIndex = 3,
            serviceDate = null,
            dayOfWeekMask = 127,
            times = "23:59",
        )
        val backward = candidate(
            direction = 1,
            stopIndex = 7,
            serviceDate = null,
            dayOfWeekMask = 31,
            times = "07:10",
            routeType = "MINIBUS",
        )

        val schedule = ScheduleResolver.resolve(listOf(forward, forwardDuplicateBaseline, backward), date)

        assertEquals(2, schedule.entries.size)
        assertEquals(ScheduleEntryKey(routeId = 14, direction = 0, stopIndex = 3, stopId = 10, isPrimary = true), schedule.entries[0].key)
        assertEquals(listOf("07:00"), schedule.entries[0].allDepartureTimes)
        assertEquals(RouteType.BUS, schedule.entries[0].routeType)
        assertEquals(ScheduleEntryKey(routeId = 14, direction = 1, stopIndex = 7, stopId = 10, isPrimary = true), schedule.entries[1].key)
        assertEquals(RouteType.MINIBUS, schedule.entries[1].routeType)
        assertEquals(schedule.entries[1], schedule.entryFor(backward.schedule.entryKeyForTest()))
    }

    @Test
    fun entriesAreSortedByNumericRouteNumber() {
        val date = LocalDate.of(2026, 12, 23)
        val candidates = listOf(
            candidate(routeId = 1, routeNumber = "10", dayOfWeekMask = 31),
            candidate(routeId = 2, routeNumber = "2", dayOfWeekMask = 31),
            candidate(routeId = 3, routeNumber = "1к", dayOfWeekMask = 31),
            candidate(routeId = 4, routeNumber = "1", dayOfWeekMask = 31),
        )

        val schedule = ScheduleResolver.resolve(candidates, date)

        assertEquals(listOf("1", "1к", "2", "10"), schedule.entries.map { it.routeNumber })
    }

    private fun ScheduleEntity.entryKeyForTest(): ScheduleEntryKey = ScheduleEntryKey(
        routeId = routeId,
        direction = direction,
        stopIndex = stopIndex,
        stopId = stopId,
        isPrimary = isPrimary,
    )

    private fun candidate(
        routeId: Int = 14,
        routeNumber: String = "14",
        routeType: String = "BUS",
        stopId: Int = 10,
        direction: Int = 0,
        stopIndex: Int = 0,
        isPrimary: Boolean = true,
        serviceDate: String? = null,
        dayOfWeekMask: Int = 31,
        times: String = "07:00,08:00",
        lowFloorTimes: String = "",
        shortTripTimes: String = "",
        extraTripsJson: String = "[]",
    ): ScheduleCandidate = ScheduleCandidate(
        schedule = ScheduleEntity(
            routeId = routeId,
            stopId = stopId,
            direction = direction,
            stopIndex = stopIndex,
            isPrimary = isPrimary,
            serviceDate = serviceDate,
            dayOfWeekMask = dayOfWeekMask,
            times = times,
            lowFloorTimes = lowFloorTimes,
            shortTripTimes = shortTripTimes,
            extraTripsJson = extraTripsJson,
        ),
        routeNumber = routeNumber,
        routeName = "A - C",
        routeType = routeType,
        serviceDates = serviceDates,
        horizonStart = horizonStart,
        horizonEnd = horizonEnd,
    )
}
