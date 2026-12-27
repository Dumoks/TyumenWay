package ru.tyumen.way.domain.live

import ru.tyumen.way.data.local.RouteType
import ru.tyumen.way.domain.GeoPoint
import ru.tyumen.way.domain.RouteGeo
import ru.tyumen.way.domain.Service
import kotlin.math.ceil

object ScheduledVehicles {
    fun positions(line: Service, type: RouteType, track: List<GeoPoint>, seconds: Int): List<LiveVehicle> =
        line.trips.mapIndexedNotNull { index, times ->
            val to = times.indices.firstOrNull {
                it > 0 && times[it - 1] >= 0 && times[it - 1] * 60 <= seconds && seconds < times[it] * 60
            } ?: return@mapIndexedNotNull null
            val stop = line.stops[to]
            val points = RouteGeo.section(track, listOf(line.stops[to - 1].point, stop.point))
            val length = points.zipWithNext(RouteGeo::distanceMeters).sum()
            val remaining = times[to] * 60 - seconds
            val distance = length * remaining / ((times[to] - times[to - 1]) * 60)
            val placement = RouteGeo.locateVehicle(points, points.last(), distance)
                ?: return@mapIndexedNotNull null
            LiveVehicle(
                carId = -1 - index, routeId = line.id, routeNumber = line.number,
                routeType = type, carNumber = "", direction = line.direction,
                lat = placement.position.lat, lon = placement.position.lon, azimuth = placement.azimuth,
                nextStopId = stop.id, nextStopName = stop.name, etaMinutes = ceil(remaining / 60.0).toInt(),
                distanceMeters = distance.toInt(), checkpointsToCurrent = 1,
            )
        }

    fun select(gps: List<LiveVehicle>, timetable: List<LiveVehicle>): List<LiveVehicle> =
        gps.filter { it.lat in 56.0..58.0 && it.lon in 64.0..67.0 && it.azimuth.isFinite() }
            .ifEmpty { timetable }
}
