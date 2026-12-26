package ru.tyumen.way.domain.live

import ru.tyumen.way.data.local.RouteEntity
import ru.tyumen.way.data.local.RouteGeometryEntity
import ru.tyumen.way.data.local.RouteStopWithStop
import ru.tyumen.way.domain.GeoPoint
import ru.tyumen.way.domain.RouteGeo
import ru.tyumen.way.domain.VehiclePlacement

/**
 * Восстанавливает онлайн-положения экипажей на нитке выбранного направления.
 *
 * Для каждого car_id берётся ближайшая по числу остановок прогнозируемая остановка
 * (минимальное checkpoints_to_current, затем минимальное расстояние). Экипаж
 * размещается на полилинии маршрута за `distance` метров до этой остановки,
 * азимут берётся по направлению движения сегмента полилинии.
 */
object LiveVehicleBuilder {

    fun build(
        route: RouteEntity,
        direction: Int,
        stopsInDirection: List<RouteStopWithStop>,
        geometryPrimary: List<RouteGeometryEntity>,
        predictions: List<StopArrivalPrediction>,
        carNumbersById: Map<Int, String> = emptyMap(),
    ): List<LiveVehicle> {
        if (stopsInDirection.isEmpty() || predictions.isEmpty()) return emptyList()

        // Остановка маршрута в этом направлении: примем основную (primary) запись,
        // если остановка встречается несколько раз.
        val stopById = LinkedHashMap<Int, RouteStopWithStop>()
        for (stop in stopsInDirection.sortedWith(compareByDescending<RouteStopWithStop> { it.isPrimary }.thenBy { it.stopIndex })) {
            stopById.putIfAbsent(stop.stopId, stop)
        }

        val polyline = RouteGeo.buildPolyline(geometryPrimary)

        val predictionsByCar = LinkedHashMap<Int, MutableList<StopArrivalPrediction>>()
        for (prediction in predictions) {
            if (prediction.routeId != route.id) continue
            if (prediction.stopId !in stopById) continue
            predictionsByCar.getOrPut(prediction.carId) { ArrayList() } += prediction
        }

        val vehicles = ArrayList<LiveVehicle>(predictionsByCar.size)
        for ((carId, carPredictions) in predictionsByCar) {
            val nearest = carPredictions.minWithOrNull(
                compareBy<StopArrivalPrediction> { it.checkpointsToCurrent }
                    .thenBy { it.distanceMeters }
                    .thenBy { it.etaMinutes },
            ) ?: continue
            val targetStop = stopById[nearest.stopId] ?: continue
            val targetPoint = GeoPoint(lat = targetStop.lat, lon = targetStop.lon)

            val placement: VehiclePlacement = RouteGeo.locateVehicle(
                polyline = polyline,
                target = targetPoint,
                distanceBeforeTargetMeters = nearest.distanceMeters.toDouble(),
            ) ?: VehiclePlacement(position = targetPoint, azimuth = 0f)

            val carNumber = nearest.carNumber?.takeIf { it.isNotBlank() }
                ?: carNumbersById[carId]?.takeIf { it.isNotBlank() }
                ?: "ТС №$carId"

            vehicles += LiveVehicle(
                carId = carId,
                routeId = route.id,
                routeNumber = route.number,
                routeType = route.type,
                carNumber = carNumber,
                direction = direction,
                lat = placement.position.lat,
                lon = placement.position.lon,
                azimuth = placement.azimuth,
                nextStopId = targetStop.stopId,
                nextStopName = targetStop.stopName,
                etaMinutes = nearest.etaMinutes,
                distanceMeters = nearest.distanceMeters,
                checkpointsToCurrent = nearest.checkpointsToCurrent,
            )
        }

        return vehicles.sortedWith(
            compareBy<LiveVehicle> { stopById[it.nextStopId]?.stopIndex ?: Int.MAX_VALUE }
                .thenBy { it.carNumber },
        )
    }
}
