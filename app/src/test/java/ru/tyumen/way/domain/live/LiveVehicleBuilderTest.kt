package ru.tyumen.way.domain.live

import kotlin.math.cos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.tyumen.way.data.local.RouteEntity
import ru.tyumen.way.data.local.RouteGeometryEntity
import ru.tyumen.way.data.local.RouteStopWithStop
import ru.tyumen.way.data.local.RouteType

class LiveVehicleBuilderTest {

    private val route = RouteEntity(
        id = 14,
        number = "14",
        type = RouteType.BUS,
        name = "A - C",
        direction0Name = "A → C",
        direction1Name = "C → A",
    )

    private val stops = listOf(
        RouteStopWithStop(14, 0, 0, 1, true, false, "A", "ул. A", 57.100, 65.500),
        RouteStopWithStop(14, 0, 1, 2, true, false, "B", "ул. B", 57.104, 65.500),
        RouteStopWithStop(14, 0, 2, 3, true, true, "C", "ул. C", 57.104, 65.506),
    )

    private val geometry = listOf(
        RouteGeometryEntity(0, 14, 0, true, 0, "65.500000,57.100000;65.500000,57.104000", 2),
        RouteGeometryEntity(0, 14, 0, true, 1, "65.500000,57.104000;65.506000,57.104000", 2),
    )

    private fun prediction(
        carId: Int,
        stopId: Int,
        checkpointsToCurrent: Int,
        distance: Int,
        eta: Int,
        routeId: Int = 14,
        carNumber: String? = null,
    ): StopArrivalPrediction = StopArrivalPrediction(
        routeId = routeId,
        stopId = stopId,
        carId = carId,
        carNumber = carNumber,
        etaMinutes = eta,
        arrivalTime = "14:00",
        precise = true,
        isPlan = false,
        distanceMeters = distance,
        checkpointsToCurrent = checkpointsToCurrent,
    )

    @Test
    fun build_reconstructsPositionsAzimuthsAndCarNumbers() {
        val predictions = listOf(
            // Для car 101 две остановки: ближайшая — stop 3 (1 остановка до неё).
            prediction(carId = 101, stopId = 3, checkpointsToCurrent = 1, distance = 100, eta = 2, carNumber = "А101АА72"),
            prediction(carId = 101, stopId = 2, checkpointsToCurrent = 2, distance = 400, eta = 1),
            // car 102 без номера в прогнозе — берём из справочника ТС.
            prediction(carId = 102, stopId = 2, checkpointsToCurrent = 1, distance = 50, eta = 1),
            // Чужая остановка (не в этом направлении) — игнорируется.
            prediction(carId = 103, stopId = 999, checkpointsToCurrent = 1, distance = 10, eta = 1),
            // Чужой маршрут — игнорируется.
            prediction(carId = 105, stopId = 2, checkpointsToCurrent = 1, distance = 10, eta = 1, routeId = 99),
            // car 104 уже на остановке 1, номера нет нигде — запасная подпись.
            prediction(carId = 104, stopId = 1, checkpointsToCurrent = 0, distance = 0, eta = 0),
        )

        val vehicles = LiveVehicleBuilder.build(
            route = route,
            direction = 0,
            stopsInDirection = stops,
            geometryPrimary = geometry,
            predictions = predictions,
            carNumbersById = mapOf(102 to "В202ВВ72"),
        )

        assertEquals(3, vehicles.size)
        assertEquals(listOf(104, 102, 101), vehicles.map { it.carId })

        val atStart = vehicles[0]
        assertEquals(1, atStart.nextStopId)
        assertEquals(57.100, atStart.lat, 1e-9)
        assertEquals(65.500, atStart.lon, 1e-9)
        assertEquals(0f, atStart.azimuth, 0.5f)
        assertEquals("ТС №104", atStart.carNumber)

        val northbound = vehicles[1]
        assertEquals(2, northbound.nextStopId)
        assertEquals("В202ВВ72", northbound.carNumber)
        assertEquals(65.500, northbound.lon, 1e-9)
        assertEquals(57.104 - 50.0 / 110_540.0, northbound.lat, 1e-6)
        assertEquals(0f, northbound.azimuth, 0.5f)
        assertEquals(50, northbound.distanceMeters)
        assertEquals(1, northbound.checkpointsToCurrent)

        val eastbound = vehicles[2]
        assertEquals(3, eastbound.nextStopId)
        assertEquals("C", eastbound.nextStopName)
        assertEquals("А101АА72", eastbound.carNumber)
        assertEquals(57.104, eastbound.lat, 1e-7)
        val metersPerLonDegree = 111_320.0 * cos(Math.toRadians(57.104))
        assertEquals(65.506 - 100.0 / metersPerLonDegree, eastbound.lon, 1e-6)
        assertEquals(90f, eastbound.azimuth, 0.5f)
        assertEquals(2, eastbound.etaMinutes)
        assertTrue(eastbound.routeType == RouteType.BUS)
    }

    @Test
    fun build_returnsEmptyForNoStopsOrNoPredictions() {
        assertTrue(
            LiveVehicleBuilder.build(route, 0, emptyList(), geometry, listOf(prediction(1, 1, 0, 0, 0))).isEmpty(),
        )
        assertTrue(
            LiveVehicleBuilder.build(route, 0, stops, geometry, emptyList()).isEmpty(),
        )
    }

    @Test
    fun build_fallsBackToTargetStopWhenGeometryMissing() {
        val vehicles = LiveVehicleBuilder.build(
            route = route,
            direction = 0,
            stopsInDirection = stops,
            geometryPrimary = emptyList(),
            predictions = listOf(prediction(201, 2, 1, 300, 4, carNumber = "Е777ЕЕ72")),
        )
        val vehicle = vehicles.single()
        assertEquals(57.104, vehicle.lat, 1e-9)
        assertEquals(65.500, vehicle.lon, 1e-9)
        assertEquals(0f, vehicle.azimuth, 0.01f)
        assertEquals("Е777ЕЕ72", vehicle.carNumber)
    }
}
