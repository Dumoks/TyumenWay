package ru.tyumen.way.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.tyumen.way.data.local.RouteGeometryEntity

class RouteGeoTest {

    @Test
    fun decodePoints_parsesValidPairsAndSkipsBroken() {
        val points = RouteGeo.decodePoints("65.500000,57.100000;bad;65.6,57.2;200,57.1;65.7;65.8,57.3")
        assertEquals(
            listOf(
                GeoPoint(57.1, 65.5),
                GeoPoint(57.2, 65.6),
                GeoPoint(57.3, 65.8),
            ),
            points,
        )
        assertTrue(RouteGeo.decodePoints("").isEmpty())
    }

    @Test
    fun mergeSegments_joinsContiguousSegmentsAndKeepsGapsSeparate() {
        val segments = listOf(
            segment(index = 1, points = "65.520000,57.120000;65.530000,57.130000"),
            segment(index = 0, points = "65.500000,57.100000;65.510000,57.110000;65.520000,57.120000"),
            segment(index = 2, points = "65.600000,57.200000;65.610000,57.210000"),
        )

        val lines = RouteGeo.mergeSegments(segments)

        assertEquals(2, lines.size)
        assertEquals(4, lines[0].size)
        assertEquals(GeoPoint(57.1, 65.5), lines[0].first())
        assertEquals(GeoPoint(57.13, 65.53), lines[0].last())
        assertEquals(2, lines[1].size)

        val polyline = RouteGeo.buildPolyline(segments)
        assertEquals(6, polyline.size)
    }

    @Test
    fun bearingDegrees_cardinalDirections() {
        val origin = GeoPoint(57.15, 65.55)
        assertEquals(0f, RouteGeo.bearingDegrees(origin, GeoPoint(57.16, 65.55)), 0.2f)
        assertEquals(90f, RouteGeo.bearingDegrees(origin, GeoPoint(57.15, 65.56)), 0.2f)
        assertEquals(180f, RouteGeo.bearingDegrees(origin, GeoPoint(57.14, 65.55)), 0.2f)
        assertEquals(270f, RouteGeo.bearingDegrees(origin, GeoPoint(57.15, 65.54)), 0.2f)
    }

    @Test
    fun locateVehicle_walksBackAlongNorthboundLine() {
        val start = GeoPoint(57.100, 65.500)
        val end = GeoPoint(57.110, 65.500)
        val polyline = listOf(start, end)

        val placement = RouteGeo.locateVehicle(polyline, target = end, distanceBeforeTargetMeters = 500.0)
        assertNotNull(placement)
        val p = placement!!
        assertEquals(500.0 / 110_540.0, end.lat - p.position.lat, 1e-6)
        assertEquals(65.500, p.position.lon, 1e-9)
        assertEquals(0f, p.azimuth, 0.2f)

        val atStop = RouteGeo.locateVehicle(polyline, target = end, distanceBeforeTargetMeters = 0.0)!!
        assertEquals(end.lat, atStop.position.lat, 1e-9)
        assertEquals(end.lon, atStop.position.lon, 1e-9)

        val clamped = RouteGeo.locateVehicle(polyline, target = end, distanceBeforeTargetMeters = 50_000.0)!!
        assertEquals(start.lat, clamped.position.lat, 1e-9)
        assertEquals(0f, clamped.azimuth, 0.2f)
    }

    @Test
    fun locateVehicle_walksBackAlongEastboundLineWithCorrectAzimuth() {
        val lat = 57.15
        val start = GeoPoint(lat, 65.500)
        val end = GeoPoint(lat, 65.510)
        val metersPerLonDegree = 111_320.0 * cos(Math.toRadians(lat))

        val placement = RouteGeo.locateVehicle(listOf(start, end), target = end, distanceBeforeTargetMeters = 200.0)!!
        val expectedLon = end.lon - 200.0 / metersPerLonDegree
        assertEquals(expectedLon, placement.position.lon, 1e-7)
        assertEquals(lat, placement.position.lat, 1e-9)
        assertEquals(90f, placement.azimuth, 0.2f)
    }

    @Test
    fun locateVehicle_usesSegmentDirectionAtIntermediateVertex() {
        // Полилиния: на север, затем на восток. Цель — конец восточного участка.
        val a = GeoPoint(57.100, 65.500)
        val b = GeoPoint(57.105, 65.500)
        val c = GeoPoint(57.105, 65.505)
        val placement = RouteGeo.locateVehicle(listOf(a, b, c), target = c, distanceBeforeTargetMeters = 20.0)!!
        assertEquals(90f, placement.azimuth, 0.5f)
        assertEquals(57.105, placement.position.lat, 1e-7)
    }

    @Test
    fun locateVehicle_returnsNullForEmptyPolyline() {
        assertNull(RouteGeo.locateVehicle(emptyList(), GeoPoint(57.15, 65.55), 100.0))
    }

    @Test
    fun shiftCenterAboveBottomSheet_movesCameraSouthSoTargetIsHigher() {
        val targetLat = 57.1522
        val targetLon = 65.5272
        val zoom = 15.0
        val bottomPaddingPx = 600f
        val shifted = RouteGeo.shiftCenterAboveBottomSheet(targetLat, targetLon, zoom, bottomPaddingPx)

        assertTrue("Центр камеры должен уйти южнее цели", shifted.lat < targetLat)
        assertEquals(targetLon, shifted.lon, 1e-9)

        val world = 256.0 * 2.0.pow(zoom)
        val targetY = latToY(targetLat, world)
        val cameraY = latToY(shifted.lat, world)
        // Цель должна оказаться на 300 px выше центра экрана.
        assertEquals(bottomPaddingPx / 2.0, cameraY - targetY, 0.05)

        val unchanged = RouteGeo.shiftCenterAboveBottomSheet(targetLat, targetLon, zoom, 0f)
        assertEquals(targetLat, unchanged.lat, 1e-12)
    }

    private fun latToY(lat: Double, world: Double): Double {
        val sinLat = sin(Math.toRadians(lat))
        return (0.5 - ln((1.0 + sinLat) / (1.0 - sinLat)) / (4.0 * PI)) * world
    }

    private fun segment(index: Int, points: String): RouteGeometryEntity = RouteGeometryEntity(
        id = 0,
        routeId = 14,
        direction = 0,
        isPrimary = true,
        segmentIndex = index,
        points = points,
        pointCount = points.split(';').size,
    )
}
