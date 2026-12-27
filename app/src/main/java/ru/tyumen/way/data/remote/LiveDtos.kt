package ru.tyumen.way.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Ответ /prediction/ — живой прогноз прибытия по остановке или маршруту. */
@Serializable
data class PredictionResponse(
    val total: Int = 0,
    val objects: List<PredictionObjectDto> = emptyList(),
    @SerialName("request_time") val requestTime: String? = null,
    val success: Boolean? = null,
)

/** Прогнозы для одной пары «маршрут — остановка». */
@Serializable
data class PredictionObjectDto(
    @SerialName("route_id") val routeId: Int = 0,
    @SerialName("checkpoint_id") val checkpointId: Int = 0,
    val order: List<PredictionOrderItemDto> = emptyList(),
)

/** Один приближающийся экипаж в прогнозе прибытия. */
@Serializable
data class PredictionOrderItemDto(
    val distance: Double = 0.0,
    @SerialName("car_id") val carId: Int = 0,
    @SerialName("checkpoints_to_current") val checkpointsToCurrent: Int = 0,
    val prediction: PredictionInfoDto = PredictionInfoDto(),
    // Optional only. Public responses generally contain distance and ETA alone.
    val lat: Double? = null,
    val lon: Double? = null,
    val azimuth: Float? = null,
)

/** Время прибытия и признак достоверности прогноза. */
@Serializable
data class PredictionInfoDto(
    val precise: Boolean = false,
    @SerialName("is_plan") val isPlan: Boolean = false,
    val accurancy: Int = 0,
    @SerialName("departure_plan") val departurePlan: String? = null,
    /** Время в формате "ЧЧ:мм:сс" (местное время Тюмени). */
    val time: String = "",
)

/** Транспортное средство из /car/ (бортовой/государственный номер). */
@Serializable
data class CarDto(
    val id: Int,
    val number: String = "",
    @SerialName("car_class_id") val carClassId: Int = 0,
    @SerialName("has_air_conditioner") val hasAirConditioner: Boolean = false,
    @SerialName("has_equipment_for_disabled_persons") val hasEquipmentForDisabledPersons: Boolean = false,
)
