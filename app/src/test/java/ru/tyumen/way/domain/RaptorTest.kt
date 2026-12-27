package ru.tyumen.way.domain

import org.junit.Assert.*
import org.junit.Test
import ru.tyumen.way.data.local.RouteType
import ru.tyumen.way.data.local.TimetableRow
import ru.tyumen.way.domain.live.ScheduledVehicles

class RaptorTest {
    private fun stop(id: Int) = Station(id, "Stop $id", GeoPoint(57.15, 65.4 + id * .04), id)
    private fun line(id: Int, from: Int, to: Int, vararg times: IntArray) =
        Service(id, "$id", 0, listOf(stop(from), stop(to)), times.toList())

    @Test fun categoriesUseTotalTimeTransfersAndBalance() {
        val lines = listOf(
            line(1, 0, 3, intArrayOf(605, 645)),
            line(2, 0, 1, intArrayOf(601, 610)),
            line(3, 1, 3, intArrayOf(611, 619), intArrayOf(613, 630)),
            line(4, 1, 2, intArrayOf(612, 617)),
            line(5, 2, 3, intArrayOf(619, 625)),
            line(6, 0, 3, intArrayOf(599, 615), intArrayOf(630, 655)),
        )
        val options = Raptor.plan(lines, stop(0).point, stop(3).point, 600)
        assertEquals(listOf("Оптимальный", "Без пересадок", "Самый быстрый", ""), options.map { it.badge })
        assertEquals(listOf(30, 45, 25, 55), options.map { it.minutes })
        assertEquals(613, options.first().rides.last().depart)
    }

    @Test fun walkCanMissBusAndNoReturnIsInvented() {
        val line = line(1, 0, 1, intArrayOf(602, 612), intArrayOf(610, 620))
        val a = stop(0).point.copy(lat = 57.152)
        val b = stop(1).point
        val path = Raptor.plan(listOf(line), a, b, 600).first()
        assertEquals(4, path.walking)
        assertEquals(6, path.rides.first().wait)
        assertEquals(20, path.minutes)
        assertTrue(Raptor.plan(listOf(line), b, a, 600).isEmpty())
        assertTrue(Raptor.plan(listOf(line), a, b, 630).isEmpty())
    }

    @Test fun cancellationOverridesWeeklyAndNoJumpAcrossMissingStop() {
        fun row(i: Int, times: String) = TimetableRow(2, "2", 0, i, i, "S", 57.15, 65.4, times, "")
        val lines = buildServices(listOf(row(0, "10:00"), row(1, ""), row(1, "10:01"), row(2, "10:02")))
        assertTrue(lines.single().trips.none { it.first() >= 0 && it.last() >= 0 })
    }

    @Test fun scheduleFallbackUsesTrackAndStableIdsOnlyDuringService() {
        val line = line(1, 0, 1, intArrayOf(600, 610))
        val bend = GeoPoint(57.16, 65.42)
        val track = listOf(stop(0).point, bend, stop(1).point)
        fun tick(t: Int) = ScheduledVehicles.positions(line, RouteType.BUS, track, t)
        val estimated = tick(605 * 60)
        val bus = estimated.single()
        assertEquals(bend.lat, bus.lat, .00001)
        assertEquals(bus.carId, tick(606 * 60).single().carId)
        assertTrue(tick(599 * 60).isEmpty() && tick(610 * 60).isEmpty())
        assertEquals(estimated, ScheduledVehicles.select(emptyList(), estimated))
        assertEquals(estimated, ScheduledVehicles.select(listOf(bus.copy(lat = Double.NaN)), estimated))
        val gps = listOf(bus.copy(carId = 42))
        assertEquals(gps, ScheduledVehicles.select(gps, estimated))
    }
}
