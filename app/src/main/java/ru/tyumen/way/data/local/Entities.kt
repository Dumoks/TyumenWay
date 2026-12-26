package ru.tyumen.way.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/** Тип маршрута. */
@Serializable
enum class RouteType {
    /** Городской автобус большого класса. */
    BUS,

    /** Маршрут, обслуживаемый автобусами малого и среднего класса. */
    MINIBUS,
}

/** Статус последней синхронизации офлайн-базы. */
@Serializable
enum class SyncStatus {
    NEVER,
    SUCCESS,
    ERROR,
}

/**
 * Остановка общественного транспорта Тюмени.
 *
 * @property street улица и направление остановки (поле description исходного API).
 * @property heading направление движения транспорта на остановке в градусах, если известно.
 */
@Serializable
@Entity(
    tableName = "stops",
    indices = [
        Index(value = ["nameNormalized"], name = "idx_stops_name_norm"),
        Index(value = ["streetNormalized"], name = "idx_stops_street_norm"),
    ],
)
data class StopEntity(
    @PrimaryKey val id: Int,
    val name: String,
    val street: String,
    val lat: Double,
    val lon: Double,
    val codeNumber: String = "",
    val heading: Float? = null,
    val nameNormalized: String = "",
    val streetNormalized: String = "",
)

/**
 * Маршрут Тюмени.
 *
 * @property number номер маршрута, например "14" или "120к".
 * @property name описание маршрута (конечные остановки).
 * @property kind категория из API: «Городской», «Пригородный», «Садоводческий».
 * @property direction0Name человекочитаемое направление 0 (прямое).
 * @property direction1Name человекочитаемое направление 1 (обратное).
 * @property serviceDates даты работы маршрута в пределах горизонта расписания (CSV, yyyy-MM-dd).
 */
@Serializable
@Entity(
    tableName = "routes",
    indices = [
        Index(value = ["numberNormalized"], name = "idx_routes_number_norm"),
    ],
)
data class RouteEntity(
    @PrimaryKey val id: Int,
    val number: String,
    val type: RouteType,
    val name: String,
    val kind: String = "",
    val numberNormalized: String = "",
    val direction0Name: String = "",
    val direction1Name: String = "",
    val scheduleHorizonStart: String = "",
    val scheduleHorizonEnd: String = "",
    val serviceDates: String = "",
)

/**
 * Связь маршрута и остановки для конкретного направления.
 *
 * Направление 0 соответствует forward = true, направление 1 — forward = false.
 * В одном направлении остановка может встречаться несколько раз (кольцевые участки)
 * и иметь неосновные (non-primary) варианты конечной остановки.
 */
@Serializable
@Entity(
    tableName = "route_stops",
    primaryKeys = ["routeId", "direction", "stopIndex", "stopId", "isPrimary"],
    indices = [
        Index(value = ["stopId", "routeId"], name = "idx_route_stops_stop_route"),
        Index(value = ["routeId", "direction", "stopIndex"], name = "idx_route_stops_route_order"),
    ],
)
data class RouteStopCrossRef(
    val routeId: Int,
    val direction: Int,
    val stopIndex: Int,
    val stopId: Int,
    val isPrimary: Boolean = true,
    val isEnd: Boolean = false,
)

/**
 * Участок нитки маршрута для отрисовки на карте.
 *
 * @property points координаты в формате "lon,lat;lon,lat;..." (WGS84).
 * @property segmentIndex порядковый номер участка внутри пары (маршрут, направление, primary).
 */
@Serializable
@Entity(
    tableName = "route_geometry",
    indices = [
        Index(value = ["routeId", "direction"], name = "idx_geometry_route_direction"),
    ],
)
data class RouteGeometryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routeId: Int,
    val direction: Int,
    val isPrimary: Boolean,
    val segmentIndex: Int,
    val points: String,
    val pointCount: Int,
)

/**
 * Дополнительный рейс из поля dop_times (например, «Рейс до Дом Обороны»).
 */
@Serializable
data class ExtraTrip(
    val name: String,
    val forward: Boolean = true,
    val times: List<String> = emptyList(),
)

/**
 * Точное расписание прибытия для остановки, маршрута и направления.
 *
 * Поддерживаются два вида записей:
 *  - базовая запись по дням недели: [serviceDate] == null, [dayOfWeekMask] содержит
 *    несколько дней недели с одинаковым расписанием;
 *  - уточнение на конкретную дату: [serviceDate] == "yyyy-MM-dd". Такая запись
 *    имеет приоритет над базовой и хранится только для дат, отличающихся от базовой.
 *
 * Время прибытия хранится точным списком "ЧЧ:мм" через запятую.
 */
@Serializable
@Entity(
    tableName = "schedules",
    indices = [
        Index(value = ["routeId", "stopId", "serviceDate"], name = "idx_schedules_route_stop_date"),
        Index(value = ["routeId", "stopId", "dayOfWeekMask"], name = "idx_schedules_route_stop_dow"),
        Index(value = ["stopId", "serviceDate"], name = "idx_schedules_stop_date"),
        Index(value = ["routeId", "direction", "stopIndex"], name = "idx_schedules_route_entry"),
    ],
)
data class ScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routeId: Int,
    val stopId: Int,
    val direction: Int,
    val stopIndex: Int,
    val isPrimary: Boolean,
    /** Конкретная дата yyyy-MM-dd либо null для базового расписания по дням недели. */
    val serviceDate: String? = null,
    /** Бит 0 — понедельник, бит 1 — вторник, ..., бит 6 — воскресенье. */
    val dayOfWeekMask: Int,
    /** Основные рейсы: "06:42,07:16,...". */
    val times: String,
    /** Рейсы, следующие только до промежуточной конечной (short_trip). */
    val shortTripTimes: String = "",
    /** Рейсы с поддержкой маломобильных пассажиров (physically_challenged_support). */
    val lowFloorTimes: String = "",
    /** Рейсы большого класса / большой вместимости (very_big_car_times). */
    val bigCarTimes: String = "",
    /** Рейсы среднего класса (middle_car_times). */
    val middleCarTimes: String = "",
    /** Дополнительные рейсы в JSON-виде (список ExtraTrip). */
    val extraTripsJson: String = "[]",
    val isEnd: Boolean = false,
)

/**
 * Служебная таблица с состоянием последней синхронизации (одна строка, id = 0).
 */
@Serializable
@Entity(tableName = "sync_meta")
data class SyncMetaEntity(
    @PrimaryKey val id: Int = SINGLETON_ID,
    val lastSyncAt: Long? = null,
    val lastAttemptAt: Long? = null,
    val lastStatus: SyncStatus = SyncStatus.NEVER,
    val lastError: String? = null,
    val stopsCount: Int = 0,
    val routesCount: Int = 0,
    val scheduleRowsCount: Int = 0,
    val geometrySegmentsCount: Int = 0,
    val horizonStart: String? = null,
    val horizonEnd: String? = null,
    val durationMs: Long = 0,
    val dataSource: String = "api.tgt72.ru",
) {
    companion object {
        const val SINGLETON_ID: Int = 0
    }
}

/** Результат поиска остановки вместе с числом маршрутов, проходящих через неё. */
data class StopSearchResult(
    @Embedded val stop: StopEntity,
    val routesCount: Int,
)

/** Маршрут, проходящий через остановку, с направлением и позицией остановки. */
data class RouteAtStop(
    @Embedded val route: RouteEntity,
    val direction: Int,
    val stopIndex: Int,
    val isPrimary: Boolean,
    val isEnd: Boolean,
)

/** Остановка в составе маршрута (для экрана маршрута и построения направлений). */
data class RouteStopWithStop(
    val routeId: Int,
    val direction: Int,
    val stopIndex: Int,
    val stopId: Int,
    val isPrimary: Boolean,
    val isEnd: Boolean,
    val stopName: String,
    val stopStreet: String,
    val lat: Double,
    val lon: Double,
)

/**
 * Кандидат расписания для остановки на дату: строка расписания плюс метаданные
 * маршрута, необходимые для проверки дня работы и разрешения fallback.
 */
data class ScheduleCandidate(
    @Embedded val schedule: ScheduleEntity,
    val routeNumber: String,
    val routeName: String,
    val routeType: String,
    val serviceDates: String,
    val horizonStart: String,
    val horizonEnd: String,
)

/** Строка состояния для UI: последняя попытка синхронизации и её итог. */
data class SyncStateSnapshot(
    val meta: SyncMetaEntity?,
    val stopsCount: Int,
    val routesCount: Int,
    val scheduleRowsCount: Int,
)
