package ru.tyumen.way.data.repository

import androidx.work.WorkInfo
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import ru.tyumen.way.data.local.RouteAtStop
import ru.tyumen.way.data.local.RouteEntity
import ru.tyumen.way.data.local.RouteGeometryEntity
import ru.tyumen.way.data.local.RouteStopWithStop
import ru.tyumen.way.data.local.StopEntity
import ru.tyumen.way.data.local.SyncMetaEntity
import ru.tyumen.way.data.local.TransitDao
import ru.tyumen.way.domain.RouteDirectionOption
import ru.tyumen.way.domain.ScheduleResolver
import ru.tyumen.way.domain.StopSchedule
import ru.tyumen.way.domain.StopSearchItem
import ru.tyumen.way.domain.TransitOverview
import ru.tyumen.way.domain.toDirectionOption
import ru.tyumen.way.util.DayMask
import ru.tyumen.way.util.TextNormalizer

/**
 * Репозиторий офлайн-данных. Все методы чтения работают исключительно с Room
 * и реактивно обновляются после фоновой синхронизации.
 */
class TransitRepository(private val dao: TransitDao) {

    /**
     * Поиск остановок по названию или улице. Пустой запрос возвращает пустой поток
     * без обращения к базе.
     */
    fun searchStops(rawQuery: String, limit: Int = SEARCH_RESULT_LIMIT): Flow<List<StopSearchItem>> {
        val normalized = TextNormalizer.normalize(rawQuery)
        if (normalized.isEmpty()) return flowOf(emptyList())
        return dao.searchStops(normalized, limit).map { rows ->
            rows.map { StopSearchItem(stop = it.stop, routesCount = it.routesCount) }
        }
    }

    /**
     * Умный поиск маршрутов по номеру. Используется только для запросов,
     * содержащих цифры (например, «25», «120к»).
     */
    fun searchRoutes(rawQuery: String, limit: Int = ROUTE_SEARCH_LIMIT): Flow<List<RouteEntity>> {
        val normalized = TextNormalizer.normalize(rawQuery)
        if (normalized.isEmpty()) return flowOf(emptyList())
        return dao.searchRoutes(normalized, limit)
    }

    fun observeStop(stopId: Int): Flow<StopEntity?> = dao.observeStop(stopId)

    suspend fun getStop(stopId: Int): StopEntity? = dao.getStop(stopId)

    suspend fun getRoute(routeId: Int): RouteEntity? = dao.getRoute(routeId)

    suspend fun getRoutesAtStop(stopId: Int): List<RouteAtStop> = dao.getRoutesAtStop(stopId)

    /** Все остановки Тюмени для карты. */
    fun observeAllStops(): Flow<List<StopEntity>> = dao.observeAllStops()

    /** Количество остановок в локальной базе (0 — база ещё не загружена). */
    fun observeStopCount(): Flow<Int> = dao.observeStopCount()

    /** Служебные метаданные последней синхронизации. */
    fun observeMeta(): Flow<SyncMetaEntity?> = dao.observeMeta()

    /** Все остановки Тюмени (однократное чтение). */
    suspend fun getAllStops(): List<StopEntity> = dao.getAllStops()

    /**
     * Расписание всех маршрутов остановки на дату (однократное чтение из Room).
     */
    suspend fun getSchedule(stopId: Int, date: LocalDate): StopSchedule =
        ScheduleResolver.resolve(
            candidates = dao.observeScheduleCandidates(
                stopId = stopId,
                dateIso = date.toString(),
                dayBit = DayMask.bitFor(date),
            ).first(),
            date = date,
        )

    /**
     * Расписание конкретного маршрута на остановке на дату (однократное чтение).
     */
    suspend fun getScheduleForRouteStop(routeId: Int, stopId: Int, date: LocalDate): StopSchedule =
        ScheduleResolver.resolve(
            candidates = dao.observeScheduleCandidatesForRouteStop(
                routeId = routeId,
                stopId = stopId,
                dateIso = date.toString(),
                dayBit = DayMask.bitFor(date),
            ).first(),
            date = date,
        )

    /** Обзор базы: счётчики, метаданные и статус синхронизации. */
    fun observeOverview(
        manualWork: Flow<List<WorkInfo>>,
        periodicWork: Flow<List<WorkInfo>>,
    ): Flow<TransitOverview> = combine(
        dao.observeStopCount(),
        dao.observeRouteCount(),
        dao.observeScheduleRowCount(),
        dao.observeMeta(),
        combine(manualWork, periodicWork) { manual, periodic -> manual to periodic },
    ) { stopCount, routeCount, scheduleRowCount, meta, (manual, periodic) ->
        TransitOverview(
            stopCount = stopCount,
            routeCount = routeCount,
            scheduleRowCount = scheduleRowCount,
            meta = meta,
            syncState = SyncStatusMapper.map(manual, periodic, meta),
        )
    }

    /** Все маршруты и направления, проходящие через остановку. */
    fun observeRoutesAtStop(stopId: Int): Flow<List<RouteDirectionOption>> =
        dao.observeRoutesAtStop(stopId).map { list -> list.map(RouteAtStop::toDirectionOption) }

    /** Расписание всех маршрутов остановки на выбранную дату с учётом точных дат и дня недели. */
    fun observeSchedule(stopId: Int, date: LocalDate): Flow<StopSchedule> =
        dao.observeScheduleCandidates(
            stopId = stopId,
            dateIso = date.toString(),
            dayBit = DayMask.bitFor(date),
        ).map { candidates -> ScheduleResolver.resolve(candidates, date) }

    /** Остановки маршрута в заданном направлении (для будущих экранов маршрута). */
    suspend fun getRouteStops(routeId: Int, direction: Int): List<RouteStopWithStop> =
        dao.getRouteStops(routeId, direction)

    /** Геометрия маршрута: все участки, основные раньше дополнительных. */
    suspend fun getRouteGeometry(routeId: Int, direction: Int): List<RouteGeometryEntity> =
        dao.getRouteGeometry(routeId, direction)

    companion object {
        const val SEARCH_RESULT_LIMIT: Int = 60
        const val ROUTE_SEARCH_LIMIT: Int = 30
    }
}
