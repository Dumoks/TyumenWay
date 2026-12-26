package ru.tyumen.way.data.sync

import androidx.room.withTransaction
import java.time.LocalDate
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import ru.tyumen.way.data.local.AppDatabase
import ru.tyumen.way.data.local.ScheduleEntity
import ru.tyumen.way.data.remote.ApiListResponse
import ru.tyumen.way.data.remote.CheckpointDto
import ru.tyumen.way.data.remote.RouteCheckpointDto
import ru.tyumen.way.data.remote.RouteDto
import ru.tyumen.way.data.remote.RouteSequenceDto
import ru.tyumen.way.data.remote.TimesEntryDto
import ru.tyumen.way.data.remote.TyumenTransportApi
import ru.tyumen.way.util.DayMask

/**
 * Точечная синхронизация одного маршрута на выбранную дату.
 *
 * Скачивает с api.tgt72.ru только данные конкретного маршрута (остановки,
 * геометрию и расписание на дату) и атомарно перезаписывает их в Room.
 * Полная база остановок и остальных маршрутов при этом не затрагивается,
 * поэтому обновление занимает менее секунды.
 */
class RouteRefreshService(
    private val api: TyumenTransportApi,
    private val database: AppDatabase,
) {

    private data class FetchBundle(
        val routes: ApiListResponse<RouteDto>,
        val checkpoints: ApiListResponse<CheckpointDto>,
        val routeCheckpoints: ApiListResponse<RouteCheckpointDto>,
        val sequence: ApiListResponse<RouteSequenceDto>,
        val times: ApiListResponse<TimesEntryDto>,
    )

    /**
     * Обновляет маршрут [routeId] на дату [date]. Бросает исключение при сетевой
     * ошибке или некорректном ответе сервера; в этом случае локальная база остаётся
     * нетронутой.
     */
    suspend fun refreshRoute(routeId: Int, date: LocalDate) {
        val dao = database.transitDao()
        val dateIso = date.toString()
        val existingRoute = dao.getRoute(routeId)
        val meta = dao.getMeta()

        val fetched = coroutineScope {
            val routesDeferred = async { api.getRoutesForSearch("today") }
            val checkpointsDeferred = async { api.getCheckpoints() }
            val routeCheckpointsDeferred = async { api.getRouteCheckpoints(routeId) }
            val sequenceDeferred = async { api.getSequence(routeId) }
            val timesDeferred = async {
                api.getTimes(date = dateIso, routeId = routeId, showIntervals = 1)
            }
            FetchBundle(
                routes = routesDeferred.await(),
                checkpoints = checkpointsDeferred.await(),
                routeCheckpoints = routeCheckpointsDeferred.await(),
                sequence = sequenceDeferred.await(),
                times = timesDeferred.await(),
            )
        }

        val remoteRoute = fetched.routes.objects.firstOrNull { it.id == routeId }
        val routeDto = remoteRoute ?: existingRoute?.let { stored ->
            RouteDto(
                id = stored.id,
                name = stored.number,
                description = stored.name,
                dates = stored.serviceDates
                    .split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() },
            )
        } ?: throw SyncException("Маршрут №$routeId не найден на сервере", retryable = false)

        val builtStops = SchedulePlanner.buildStops(fetched.checkpoints.objects)
        val validStopIds = builtStops.mapTo(HashSet()) { it.id }
        val checkpointsById = fetched.checkpoints.objects
            .asSequence()
            .filter { it.id in validStopIds }
            .associateBy { it.id }

        val staged = SchedulePlanner.buildRouteFile(
            route = routeDto,
            routeKind = existingRoute?.kind.orEmpty(),
            checkpointsById = checkpointsById,
            routeCheckpoints = fetched.routeCheckpoints.objects,
            sequence = fetched.sequence.objects,
            timesByDate = mapOf(dateIso to fetched.times.objects),
            globalHorizonStart = meta?.horizonStart.orEmpty(),
            globalHorizonEnd = meta?.horizonEnd.orEmpty(),
        )

        val routeStopIds = staged.stops.mapTo(HashSet()) { it.stopId }
        val stopsToSave = builtStops.filter { it.id in routeStopIds }

        val freshDates = SchedulePlanner.normalizeDates(routeDto.dates)
        val freshServiceDates = freshDates.joinToString(",")
        val baseRoute = existingRoute ?: staged.route
        val updatedRoute = baseRoute.copy(
            number = staged.route.number.ifBlank { baseRoute.number },
            name = staged.route.name.ifBlank { baseRoute.name },
            numberNormalized = staged.route.numberNormalized.ifBlank { baseRoute.numberNormalized },
            direction0Name = staged.route.direction0Name.ifBlank { baseRoute.direction0Name },
            direction1Name = staged.route.direction1Name.ifBlank { baseRoute.direction1Name },
            serviceDates = freshServiceDates.ifBlank { baseRoute.serviceDates },
            scheduleHorizonStart = baseRoute.scheduleHorizonStart.ifBlank { staged.route.scheduleHorizonStart },
            scheduleHorizonEnd = baseRoute.scheduleHorizonEnd.ifBlank { staged.route.scheduleHorizonEnd },
        )

        val dateBit = DayMask.bitFor(date)
        val exactSchedules = staged.schedules.map { schedule ->
            schedule.copy(
                id = 0,
                serviceDate = dateIso,
                dayOfWeekMask = dateBit,
            )
        }
        // Если дата входит в рабочие даты маршрута, но сервер вернул пустое
        // расписание, сохраняем пустые точные строки, чтобы перекрыть устаревшее
        // базовое расписание именно на эту дату.
        val schedulesToSave = if (exactSchedules.isEmpty() && dateIso in freshDates) {
            staged.stops.map { ref ->
                ScheduleEntity(
                    routeId = routeId,
                    stopId = ref.stopId,
                    direction = ref.direction,
                    stopIndex = ref.stopIndex,
                    isPrimary = ref.isPrimary,
                    serviceDate = dateIso,
                    dayOfWeekMask = dateBit,
                    times = "",
                    isEnd = ref.isEnd,
                )
            }
        } else {
            exactSchedules
        }
        val geometryToSave = staged.geometry.map { it.copy(id = 0) }

        database.withTransaction {
            if (stopsToSave.isNotEmpty()) {
                stopsToSave.chunked(DB_CHUNK_STOPS).forEach { dao.insertStops(it) }
            }
            dao.insertRoutes(listOf(updatedRoute))

            dao.deleteRouteStopsForRoute(routeId)
            staged.stops.chunked(DB_CHUNK_ROUTE_STOPS).forEach { dao.insertRouteStops(it) }

            dao.deleteRouteGeometryForRoute(routeId)
            geometryToSave.chunked(DB_CHUNK_GEOMETRY).forEach { dao.insertGeometry(it) }

            dao.deleteRouteScheduleOverrides(routeId, dateIso)
            schedulesToSave.chunked(DB_CHUNK_SCHEDULES).forEach { dao.insertSchedules(it) }
        }
    }

    private companion object {
        const val DB_CHUNK_STOPS: Int = 400
        const val DB_CHUNK_ROUTE_STOPS: Int = 400
        const val DB_CHUNK_GEOMETRY: Int = 300
        const val DB_CHUNK_SCHEDULES: Int = 300
    }
}
