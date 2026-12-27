package ru.tyumen.way.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Единый DAO приложения: поиск остановок, маршруты на остановке, расписания,
 * геометрия маршрутов и служебные операции синхронизации.
 */
@Dao
interface TransitDao {
    // Exact date overrides precede weekly rows, including empty cancellations.
    @Query("""
        SELECT s.routeId, r.number, s.direction, s.stopIndex, s.stopId,
               p.name, p.lat, p.lon, s.times, s.shortTripTimes
          FROM schedules s JOIN routes r ON r.id=s.routeId JOIN stops p ON p.id=s.stopId
         WHERE s.isPrimary=1 AND (:route IS NULL OR s.routeId=:route)
           AND (s.serviceDate=:date OR (s.serviceDate IS NULL AND (s.dayOfWeekMask & :bit)!=0
                AND (r.scheduleHorizonStart='' OR :date NOT BETWEEN r.scheduleHorizonStart AND r.scheduleHorizonEnd
                     OR instr(',' || r.serviceDates || ',', ',' || :date || ',')>0)))
         ORDER BY s.routeId, s.direction, s.stopIndex, s.serviceDate DESC
    """)
    suspend fun timetable(date: String, bit: Int, route: Int? = null): List<TimetableRow>


    // ---------------------------------------------------------------------
    // Счётчики и состояние синхронизации
    // ---------------------------------------------------------------------

    @Query("SELECT COUNT(*) FROM stops")
    suspend fun countStops(): Int

    @Query("SELECT COUNT(*) FROM stops")
    fun observeStopCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM routes")
    fun observeRouteCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM schedules")
    fun observeScheduleRowCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM route_geometry")
    fun observeGeometrySegmentCount(): Flow<Int>

    @Query("SELECT * FROM sync_meta WHERE id = 0")
    fun observeMeta(): Flow<SyncMetaEntity?>

    @Query("SELECT * FROM sync_meta WHERE id = 0")
    suspend fun getMeta(): SyncMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeta(meta: SyncMetaEntity)

    // ---------------------------------------------------------------------
    // Поиск и чтение остановок
    // ---------------------------------------------------------------------

    /**
     * Поиск остановок по названию или улице/направлению.
     * [normalizedQuery] должен быть заранее приведён через TextNormalizer.normalize().
     */
    @Query(
        """
        SELECT s.*,
               (SELECT COUNT(DISTINCT rs.routeId)
                  FROM route_stops AS rs
                 WHERE rs.stopId = s.id) AS routesCount
          FROM stops AS s
         WHERE s.nameNormalized LIKE '%' || :normalizedQuery || '%'
            OR s.streetNormalized LIKE '%' || :normalizedQuery || '%'
         ORDER BY CASE WHEN s.nameNormalized LIKE :normalizedQuery || '%' THEN 0 ELSE 1 END,
                  s.nameNormalized ASC,
                  s.id ASC
         LIMIT :limit
        """,
    )
    fun searchStops(normalizedQuery: String, limit: Int = 60): Flow<List<StopSearchResult>>

    @Query("SELECT * FROM stops WHERE id = :stopId LIMIT 1")
    fun observeStop(stopId: Int): Flow<StopEntity?>

    @Query("SELECT * FROM stops WHERE id = :stopId LIMIT 1")
    suspend fun getStop(stopId: Int): StopEntity?

    @Query("SELECT * FROM stops ORDER BY nameNormalized ASC, id ASC")
    suspend fun getAllStops(): List<StopEntity>

    /** Все остановки для отображения на карте (реактивно обновляется после синхронизации). */
    @Query("SELECT * FROM stops ORDER BY nameNormalized ASC, id ASC")
    fun observeAllStops(): Flow<List<StopEntity>>

    // ---------------------------------------------------------------------
    // Маршруты
    // ---------------------------------------------------------------------

    @Query("SELECT * FROM routes ORDER BY CAST(number AS INTEGER) ASC, number ASC, id ASC")
    fun observeAllRoutes(): Flow<List<RouteEntity>>

    @Query("SELECT * FROM routes ORDER BY CAST(number AS INTEGER) ASC, number ASC, id ASC")
    suspend fun getAllRoutes(): List<RouteEntity>

    @Query("SELECT * FROM routes WHERE id = :routeId LIMIT 1")
    suspend fun getRoute(routeId: Int): RouteEntity?

    @Query("SELECT * FROM routes WHERE id = :routeId LIMIT 1")
    fun observeRoute(routeId: Int): Flow<RouteEntity?>

    /**
     * Умный поиск маршрутов по номеру: точное совпадение, затем префикс,
     * затем вхождение; внутри группы — натуральная сортировка по номеру.
     */
    @Query(
        """
        SELECT * FROM routes
         WHERE numberNormalized LIKE '%' || :normalizedQuery || '%'
         ORDER BY CASE WHEN numberNormalized = :normalizedQuery THEN 0
                       WHEN numberNormalized LIKE :normalizedQuery || '%' THEN 1
                       ELSE 2 END,
                  CAST(number AS INTEGER) ASC,
                  number ASC,
                  id ASC
         LIMIT :limit
        """,
    )
    fun searchRoutes(normalizedQuery: String, limit: Int = 30): Flow<List<RouteEntity>>

    /**
     * Все маршруты (с направлениями), проходящие через остановку.
     * Сортировка: сначала автобусы, затем минибусы, внутри — по номеру маршрута.
     */
    @Query(
        """
        SELECT r.*,
               rs.direction AS direction,
               rs.stopIndex AS stopIndex,
               rs.isPrimary AS isPrimary,
               rs.isEnd AS isEnd
          FROM route_stops AS rs
         INNER JOIN routes AS r ON r.id = rs.routeId
         WHERE rs.stopId = :stopId
         ORDER BY CASE WHEN r.type = 'BUS' THEN 0 ELSE 1 END,
                  CAST(r.number AS INTEGER) ASC,
                  r.number ASC,
                  rs.direction ASC,
                  rs.isPrimary DESC,
                  rs.stopIndex ASC
        """,
    )
    fun observeRoutesAtStop(stopId: Int): Flow<List<RouteAtStop>>

    @Query(
        """
        SELECT r.*,
               rs.direction AS direction,
               rs.stopIndex AS stopIndex,
               rs.isPrimary AS isPrimary,
               rs.isEnd AS isEnd
          FROM route_stops AS rs
         INNER JOIN routes AS r ON r.id = rs.routeId
         WHERE rs.stopId = :stopId
         ORDER BY CASE WHEN r.type = 'BUS' THEN 0 ELSE 1 END,
                  CAST(r.number AS INTEGER) ASC,
                  r.number ASC,
                  rs.direction ASC,
                  rs.isPrimary DESC,
                  rs.stopIndex ASC
        """,
    )
    suspend fun getRoutesAtStop(stopId: Int): List<RouteAtStop>

    /**
     * Остановки маршрута в заданном направлении: основные раньше дополнительных,
     * затем по порядку следования.
     */
    @Query(
        """
        SELECT rs.routeId AS routeId,
               rs.direction AS direction,
               rs.stopIndex AS stopIndex,
               rs.stopId AS stopId,
               rs.isPrimary AS isPrimary,
               rs.isEnd AS isEnd,
               s.name AS stopName,
               s.street AS stopStreet,
               s.lat AS lat,
               s.lon AS lon
          FROM route_stops AS rs
         INNER JOIN stops AS s ON s.id = rs.stopId
         WHERE rs.routeId = :routeId AND rs.direction = :direction
         ORDER BY rs.isPrimary DESC, rs.stopIndex ASC, rs.stopId ASC
        """,
    )
    suspend fun getRouteStops(routeId: Int, direction: Int): List<RouteStopWithStop>

    @Query(
        """
        SELECT rs.routeId AS routeId,
               rs.direction AS direction,
               rs.stopIndex AS stopIndex,
               rs.stopId AS stopId,
               rs.isPrimary AS isPrimary,
               rs.isEnd AS isEnd,
               s.name AS stopName,
               s.street AS stopStreet,
               s.lat AS lat,
               s.lon AS lon
          FROM route_stops AS rs
         INNER JOIN stops AS s ON s.id = rs.stopId
         WHERE rs.routeId = :routeId AND rs.direction = :direction
         ORDER BY rs.isPrimary DESC, rs.stopIndex ASC, rs.stopId ASC
        """,
    )
    fun observeRouteStops(routeId: Int, direction: Int): Flow<List<RouteStopWithStop>>

    // ---------------------------------------------------------------------
    // Геометрия маршрутов
    // ---------------------------------------------------------------------

    @Query(
        """
        SELECT * FROM route_geometry
         WHERE routeId = :routeId AND direction = :direction
         ORDER BY isPrimary DESC, segmentIndex ASC
        """,
    )
    suspend fun getRouteGeometry(routeId: Int, direction: Int): List<RouteGeometryEntity>

    @Query(
        """
        SELECT * FROM route_geometry
         WHERE routeId = :routeId AND direction = :direction AND isPrimary = :primaryOnly
         ORDER BY segmentIndex ASC
        """,
    )
    suspend fun getRouteGeometry(routeId: Int, direction: Int, primaryOnly: Boolean): List<RouteGeometryEntity>

    @Query(
        """
        SELECT * FROM route_geometry
         WHERE routeId = :routeId AND direction = :direction
         ORDER BY isPrimary DESC, segmentIndex ASC
        """,
    )
    fun observeRouteGeometry(routeId: Int, direction: Int): Flow<List<RouteGeometryEntity>>

    // ---------------------------------------------------------------------
    // Расписания
    // ---------------------------------------------------------------------

    /**
     * Все строки расписания для остановки на дату: точные записи на дату и базовые
     * записи по дню недели. Точные записи идут раньше базовых для каждого ключа
     * (маршрут, направление, позиция, primary), поэтому репозиторий берёт первую
     * строку на ключ.
     *
     * @param dateIso дата в формате yyyy-MM-dd.
     * @param dayBit бит дня недели: 1 — понедельник, ..., 64 — воскресенье.
     */
    @Query(
        """
        SELECT s.*,
               r.number AS routeNumber,
               r.name AS routeName,
               r.type AS routeType,
               r.serviceDates AS serviceDates,
               r.scheduleHorizonStart AS horizonStart,
               r.scheduleHorizonEnd AS horizonEnd
          FROM schedules AS s
         INNER JOIN routes AS r ON r.id = s.routeId
         WHERE s.stopId = :stopId
           AND (
                 s.serviceDate = :dateIso
              OR (s.serviceDate IS NULL AND (s.dayOfWeekMask & :dayBit) != 0)
           )
         ORDER BY s.routeId ASC,
                  s.direction ASC,
                  s.stopIndex ASC,
                  s.isPrimary DESC,
                  CASE WHEN s.serviceDate = :dateIso THEN 0 ELSE 1 END,
                  s.id ASC
        """,
    )
    fun observeScheduleCandidates(stopId: Int, dateIso: String, dayBit: Int): Flow<List<ScheduleCandidate>>

    @Query(
        """
        SELECT s.*,
               r.number AS routeNumber,
               r.name AS routeName,
               r.type AS routeType,
               r.serviceDates AS serviceDates,
               r.scheduleHorizonStart AS horizonStart,
               r.scheduleHorizonEnd AS horizonEnd
          FROM schedules AS s
         INNER JOIN routes AS r ON r.id = s.routeId
         WHERE s.stopId = :stopId
           AND (
                 s.serviceDate = :dateIso
              OR (s.serviceDate IS NULL AND (s.dayOfWeekMask & :dayBit) != 0)
           )
         ORDER BY s.routeId ASC,
                  s.direction ASC,
                  s.stopIndex ASC,
                  s.isPrimary DESC,
                  CASE WHEN s.serviceDate = :dateIso THEN 0 ELSE 1 END,
                  s.id ASC
        """,
    )
    suspend fun getScheduleCandidates(stopId: Int, dateIso: String, dayBit: Int): List<ScheduleCandidate>

    /** То же, что observeScheduleCandidates, но для конкретного маршрута на остановке. */
    @Query(
        """
        SELECT s.*,
               r.number AS routeNumber,
               r.name AS routeName,
               r.type AS routeType,
               r.serviceDates AS serviceDates,
               r.scheduleHorizonStart AS horizonStart,
               r.scheduleHorizonEnd AS horizonEnd
          FROM schedules AS s
         INNER JOIN routes AS r ON r.id = s.routeId
         WHERE s.stopId = :stopId
           AND s.routeId = :routeId
           AND (
                 s.serviceDate = :dateIso
              OR (s.serviceDate IS NULL AND (s.dayOfWeekMask & :dayBit) != 0)
           )
         ORDER BY s.direction ASC,
                  s.stopIndex ASC,
                  s.isPrimary DESC,
                  CASE WHEN s.serviceDate = :dateIso THEN 0 ELSE 1 END,
                  s.id ASC
        """,
    )
    fun observeScheduleCandidatesForRouteStop(
        routeId: Int,
        stopId: Int,
        dateIso: String,
        dayBit: Int,
    ): Flow<List<ScheduleCandidate>>

    // ---------------------------------------------------------------------
    // Массовая запись и очистка (используются SyncEngine в одной транзакции)
    // ---------------------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStops(stops: List<StopEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRoutes(routes: List<RouteEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRouteStops(refs: List<RouteStopCrossRef>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGeometry(segments: List<RouteGeometryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSchedules(schedules: List<ScheduleEntity>)

    // ---------------------------------------------------------------------
    // Точечное обновление одного маршрута
    // ---------------------------------------------------------------------

    @Query("DELETE FROM route_stops WHERE routeId = :routeId")
    suspend fun deleteRouteStopsForRoute(routeId: Int)

    @Query("DELETE FROM route_geometry WHERE routeId = :routeId")
    suspend fun deleteRouteGeometryForRoute(routeId: Int)

    @Query("DELETE FROM schedules WHERE routeId = :routeId AND serviceDate = :dateIso")
    suspend fun deleteRouteScheduleOverrides(routeId: Int, dateIso: String)

    @Query("DELETE FROM schedules")
    suspend fun clearSchedules()

    @Query("DELETE FROM route_geometry")
    suspend fun clearGeometry()

    @Query("DELETE FROM route_stops")
    suspend fun clearRouteStops()

    @Query("DELETE FROM routes")
    suspend fun clearRoutes()

    @Query("DELETE FROM stops")
    suspend fun clearStops()
}
