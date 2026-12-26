package ru.tyumen.way.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Общий конверт ответов API Тюменьгортранса (api.tgt72.ru/api/v5).
 */
@Serializable
data class ApiListResponse<T>(
    val total: Int = 0,
    val objects: List<T> = emptyList(),
    val success: Boolean? = null,
)

/** Остановка из /checkpoint/. */
@Serializable
data class CheckpointDto(
    val id: Int,
    val name: String = "",
    /** Улица и направление остановки, например «ул. А. Пушкина, 11 а (в сторону ...)». */
    val description: String = "",
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val heading: Double? = null,
    @SerialName("code_number") val codeNumber: String = "",
    @SerialName("routes_ids") val routeIds: List<Int> = emptyList(),
)

/** Маршрут из /routesforsearch/. */
@Serializable
data class RouteDto(
    val id: Int,
    val name: String = "",
    val description: String = "",
    @SerialName("active_from") val activeFrom: String? = null,
    @SerialName("active_to") val activeTo: String? = null,
    @SerialName("new") val isNew: Boolean = false,
    val outdated: Boolean = false,
    /** Даты работы маршрута в горизонте планирования (yyyy-MM-dd). */
    val dates: List<String> = emptyList(),
    val checkpoints: List<Int> = emptyList(),
)

/** Маршрут из /route/ — содержит категорию маршрута. */
@Serializable
data class RouteKindDto(
    val id: Int,
    val name: String = "",
    @SerialName("route_kind") val routeKind: String = "",
)

/** Остановка маршрута из /routecheckpoint/. */
@Serializable
data class RouteCheckpointDto(
    @SerialName("route_id") val routeId: Int = 0,
    @SerialName("checkpoint_id") val checkpointId: Int,
    val forward: Boolean = true,
    val primary: Boolean = true,
    val order: Int = 0,
    val end: Boolean = false,
)

/** Участок геометрии маршрута из /sequence/. */
@Serializable
data class RouteSequenceDto(
    val id: Long = 0,
    @SerialName("route_id") val routeId: Int = 0,
    val forward: Boolean = true,
    val primary: Boolean = true,
    /** Координаты в виде строк "lon lat". */
    val path: List<String> = emptyList(),
)

/** Ссылка на остановку внутри расписания. */
@Serializable
data class CheckpointRefDto(
    val id: Int,
    val name: String = "",
)

/** Дополнительный рейс из поля dop_times. */
@Serializable
data class ExtraTripDto(
    val forward: Boolean = true,
    val name: String = "",
    val times: List<String> = emptyList(),
)

/** Строка расписания из /times/: все рейсы маршрута для одной остановки и направления. */
@Serializable
data class TimesEntryDto(
    val checkpoint: CheckpointRefDto,
    @SerialName("route_id") val routeId: Int = 0,
    @SerialName("is_forward") val isForward: Boolean = true,
    @SerialName("is_primary") val isPrimary: Boolean = true,
    val order: Int = 0,
    val times: List<String> = emptyList(),
    @SerialName("short_trip") val shortTrip: List<String> = emptyList(),
    @SerialName("very_big_car_times") val veryBigCarTimes: List<String> = emptyList(),
    @SerialName("middle_car_times") val middleCarTimes: List<String> = emptyList(),
    @SerialName("physically_challenged_support") val lowFloorTimes: List<String> = emptyList(),
    @SerialName("is_middle_and_small") val isMiddleAndSmall: Boolean? = null,
    @SerialName("is_end") val isEnd: Boolean = false,
    @SerialName("dop_times") val dopTimes: Map<String, ExtraTripDto> = emptyMap(),
    val direction: String? = null,
)
