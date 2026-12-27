package ru.tyumen.way.domain.live

import ru.tyumen.way.data.local.RouteType

/** Живой прогноз прибытия одного экипажа на остановку. */
data class StopArrivalPrediction(
    val routeId: Int,
    val stopId: Int,
    val carId: Int,
    val carNumber: String?,
    val etaMinutes: Int,
    /** Время прибытия в формате ЧЧ:мм (местное время Тюмени). */
    val arrivalTime: String,
    val precise: Boolean,
    val isPlan: Boolean,
    val distanceMeters: Int,
    val checkpointsToCurrent: Int,
)

/** Онлайн-положение автобуса/минибуса на нитке выбранного маршрута и направления. */
data class LiveVehicle(
    val carId: Int,
    val routeId: Int,
    val routeNumber: String,
    val routeType: RouteType,
    val carNumber: String,
    val direction: Int,
    val lat: Double,
    val lon: Double,
    /** Азимут движения в градусах: 0 — север, 90 — восток. */
    val azimuth: Float,
    val nextStopId: Int,
    val nextStopName: String,
    val etaMinutes: Int,
    val distanceMeters: Int,
    val checkpointsToCurrent: Int,
)

/** Данные живого прогноза для остановки (все маршруты). */
data class StopLiveData(
    val predictions: List<StopArrivalPrediction>,
)

/** Данные живого прогноза для маршрута: экипажи на нитке и прогнозы по остановкам. */
data class RouteLiveData(
    val vehicles: List<LiveVehicle>,
    val predictions: List<StopArrivalPrediction>,
    val coordinates: List<LiveVehicle> = emptyList(),
)

/** Состояние потока живых данных. */
sealed interface LiveFeed<out T> {
    /** Первый запрос ещё выполняется. */
    data object Loading : LiveFeed<Nothing>

    /** Нет подключения к интернету: показываем расписание из Room. */
    data object Offline : LiveFeed<Nothing>

    /** Данные получены онлайн. */
    data class Online<T>(
        val value: T,
        val updatedAt: Long,
    ) : LiveFeed<T>

    /** Сеть есть, но сервер прогнозов временно недоступен. */
    data class Unavailable(
        val message: String,
    ) : LiveFeed<Nothing>
}

/** Прогнозы для конкретной остановки из ленты маршрута, отсортированные по прибытию. */
fun RouteLiveData.predictionsForStop(stopId: Int): List<StopArrivalPrediction> =
    predictions.filter { it.stopId == stopId }.sortedWith(compareBy({ it.etaMinutes }, { it.arrivalTime }))

/** Прогнозы для конкретного маршрута из ленты остановки, отсортированные по прибытию. */
fun StopLiveData.predictionsForRoute(routeId: Int): List<StopArrivalPrediction> =
    predictions.filter { it.routeId == routeId }.sortedWith(compareBy({ it.etaMinutes }, { it.arrivalTime }))
