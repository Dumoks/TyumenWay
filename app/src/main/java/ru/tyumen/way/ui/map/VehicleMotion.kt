package ru.tyumen.way.ui.map

import ru.tyumen.way.domain.GeoPoint
import ru.tyumen.way.domain.RouteGeo
import ru.tyumen.way.domain.live.LiveVehicle

/** Только отображение между двумя снимками. Прогноз, номер и остальные поля — из нового. */
internal class VehicleMotion(previous: List<LiveVehicle>, private val targets: List<LiveVehicle>) {
    private val starts: List<LiveVehicle?>

    init {
        val byId = previous.associateBy { it.carId }
        starts = targets.map { end ->
            byId[end.carId]?.takeIf { start ->
                start.routeId == end.routeId && start.direction == end.direction &&
                    (start.lat != end.lat || start.lon != end.lon || start.azimuth != end.azimuth) &&
                    // Не вести маркер через полгорода после перерыва в обновлениях.
                    RouteGeo.distanceMeters(GeoPoint(start.lat, start.lon), GeoPoint(end.lat, end.lon)) <= 350.0
            }
        }
    }

    val hasMovement = starts.any { it != null }

    fun frame(fraction: Float): List<LiveVehicle> {
        if (fraction >= 1f || !hasMovement) return targets
        return targets.mapIndexed { index, end ->
            val start = starts[index] ?: return@mapIndexed end
            val delta = (end.azimuth - start.azimuth + 540f) % 360f - 180f
            end.copy(
                lat = start.lat + (end.lat - start.lat) * fraction,
                lon = start.lon + (end.lon - start.lon) * fraction,
                azimuth = (start.azimuth + delta * fraction + 360f) % 360f,
            )
        }
    }
}
