package ru.tyumen.way.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import ru.tyumen.way.data.local.RouteType
import ru.tyumen.way.domain.live.LiveVehicle

class VehicleMotionTest {
    private val bus = LiveVehicle(
        carId = 11, routeId = 7, routeNumber = "7", routeType = RouteType.BUS, carNumber = "11",
        direction = 0, lat = 57.15, lon = 65.52, azimuth = 359f,
        nextStopId = 2, nextStopName = "Центр", etaMinutes = 3, distanceMeters = 500,
        checkpointsToCurrent = 1,
    )

    @Test
    fun shortTurnAcrossNorthAndExactFinalPosition() {
        val next = bus.copy(lat = 57.151, lon = 65.521, azimuth = 1f, etaMinutes = 2)
        val motion = VehicleMotion(listOf(bus), listOf(next))
        val middle = motion.frame(0.5f).single()
        assertEquals(0f, middle.azimuth, 0.001f)
        assertEquals(57.1505, middle.lat, 0.000001)
        assertEquals(65.5205, middle.lon, 0.000001)
        assertEquals(2, middle.etaMinutes)
        assertSame(next, motion.frame(1f).single())
        val reverse = VehicleMotion(listOf(next), listOf(bus))
        assertEquals(0f, reverse.frame(0.5f).single().azimuth, 0.001f)
    }

    @Test
    fun matchesByIdWhenOrderChangesAndRemovesStaleVehicles() {
        val fresh = bus.copy(carId = 12)
        val old = bus.copy(carId = 13)
        val motion = VehicleMotion(listOf(bus, old), listOf(fresh, bus.copy(lat = 57.151)))
        val frame = motion.frame(0.5f)
        assertEquals(listOf(12, 11), frame.map { it.carId })
        assertSame(fresh, frame.first())
        assertEquals(57.1505, frame.last().lat, 0.000001)
    }

    @Test
    fun skipsLargeJumpsRouteChangesAndMetadataOnlyUpdates() {
        for (target in listOf(
            bus.copy(lat = 57.3),
            bus.copy(direction = 1, azimuth = 30f),
            bus.copy(routeId = 9, azimuth = 30f),
            bus.copy(etaMinutes = 1),
        )) {
            val motion = VehicleMotion(listOf(bus), listOf(target))
            assertFalse(motion.hasMovement)
            assertSame(target, motion.frame(0f).single())
        }
    }
}
