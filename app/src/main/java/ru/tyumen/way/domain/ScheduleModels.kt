package ru.tyumen.way.domain

import java.time.LocalDate
import ru.tyumen.way.data.local.ExtraTrip
import ru.tyumen.way.data.local.RouteAtStop
import ru.tyumen.way.data.local.RouteEntity
import ru.tyumen.way.data.local.RouteType
import ru.tyumen.way.data.local.RouteStopCrossRef
import ru.tyumen.way.data.local.StopEntity
import ru.tyumen.way.data.local.SyncMetaEntity

/** Уникальный ключ остановки в расписании маршрута. */
data class ScheduleEntryKey(
    val routeId: Int,
    val direction: Int,
    val stopIndex: Int,
    val stopId: Int,
    val isPrimary: Boolean,
)

/** Разрешённое расписание одной остановки маршрута на выбранную дату. */
data class ResolvedScheduleEntry(
    val key: ScheduleEntryKey,
    val routeNumber: String,
    val routeType: RouteType,
    /** Основные рейсы в формате ЧЧ:мм. */
    val times: List<String>,
    /** Все отправления, включая дополнительные рейсы, без дублей. */
    val allDepartureTimes: List<String>,
    val lowFloorTimes: Set<String>,
    val shortTripTimes: Set<String>,
    val extraTrips: List<ExtraTrip>,
    /** true, если строка расписания является точной записью на дату, а не базовой. */
    val fromExactDate: Boolean,
)

/** Расписание всех маршрутов остановки на дату. */
data class StopSchedule(
    val date: LocalDate,
    val entries: List<ResolvedScheduleEntry>,
    /** true, если дата вне горизонта синхронизации и используется резервное расписание по дню недели. */
    val usesWeekdayFallback: Boolean,
) {
    fun entryFor(key: ScheduleEntryKey): ResolvedScheduleEntry? = entries.firstOrNull { it.key == key }
}

/** Направление маршрута для отображения на экране остановки. */
data class RouteDirectionOption(
    val route: RouteEntity,
    val direction: Int,
    val stopIndex: Int,
    val isPrimary: Boolean,
    val isEnd: Boolean,
) {
    fun keyFor(stopId: Int): ScheduleEntryKey = ScheduleEntryKey(
        routeId = route.id,
        direction = direction,
        stopIndex = stopIndex,
        stopId = stopId,
        isPrimary = isPrimary,
    )
}

fun RouteAtStop.toDirectionOption(): RouteDirectionOption = RouteDirectionOption(
    route = route,
    direction = direction,
    stopIndex = stopIndex,
    isPrimary = isPrimary,
    isEnd = isEnd,
)

/** Состояние синхронизации для пользовательского интерфейса. */
sealed interface SyncUiState {
    /** База ещё ни разу не загружалась и синхронизация не запущена. */
    data object NeverSynced : SyncUiState

    /** Разовая синхронизация в очереди: ждёт сеть или повторной попытки. */
    data class Waiting(val stage: String) : SyncUiState

    /** Синхронизация выполняется прямо сейчас. */
    data class Running(val percent: Int, val stage: String) : SyncUiState

    /** Последняя синхронизация успешна. */
    data class Success(val meta: SyncMetaEntity) : SyncUiState

    /** Последняя попытка завершилась ошибкой. */
    data class Error(val message: String, val lastSuccessAt: Long?) : SyncUiState
}

/** Полное состояние экрана/Settings: данные, метаданные и статус синхронизации. */
data class TransitOverview(
    val stopCount: Int,
    val routeCount: Int,
    val scheduleRowCount: Int,
    val meta: SyncMetaEntity?,
    val syncState: SyncUiState,
)

/** Результат поиска остановки для UI. */
data class StopSearchItem(
    val stop: StopEntity,
    val routesCount: Int,
)
