package ru.tyumen.way.data.sync

import androidx.room.withTransaction
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import retrofit2.HttpException
import ru.tyumen.way.BuildConfig
import ru.tyumen.way.data.local.AppDatabase
import ru.tyumen.way.data.local.RouteEntity
import ru.tyumen.way.data.local.StopEntity
import ru.tyumen.way.data.local.SyncMetaEntity
import ru.tyumen.way.data.local.SyncStatus
import ru.tyumen.way.data.remote.CheckpointDto
import ru.tyumen.way.data.remote.NetworkModule
import ru.tyumen.way.data.remote.RouteDto
import ru.tyumen.way.data.remote.TyumenTransportApi

/**
 * Движок полной синхронизации офлайн-базы с API Тюменьгортранса.
 *
 * Алгоритм:
 *  1. Скачивает остановки, список маршрутов и их категории.
 *  2. Параллельно (с ограничением конкурентности) загружает для каждого маршрута
 *     порядок остановок, геометрию и расписание на каждую дату горизонта.
 *  3. Результат по каждому маршруту складывает в промежуточный JSON-файл в cacheDir.
 *  4. После успешной загрузки ВСЕХ маршрутов одной транзакцией Room заменяет
 *     содержимое таблиц. При любой ошибке до или во время транзакции прежняя
 *     база остаётся нетронутой.
 */
class SyncEngine(
    private val api: TyumenTransportApi,
    private val database: AppDatabase,
    private val stagingRoot: File,
    private val maxNetworkParallelism: Int = BuildConfig.MAX_SYNC_NETWORK_PARALLELISM,
    private val maxRoutesInFlight: Int = DEFAULT_ROUTES_IN_FLIGHT,
    private val minExpectedStops: Int = DEFAULT_MIN_EXPECTED_STOPS,
    private val minExpectedRoutes: Int = DEFAULT_MIN_EXPECTED_ROUTES,
) {
    private val json = NetworkModule.json

    private val completedNetworkUnits = AtomicInteger(0)
    private val completedSaveUnits = AtomicInteger(0)

    @Volatile
    private var totalNetworkUnits: Int = 0

    @Volatile
    private var totalSaveUnits: Int = -1

    private val progressMutex = Mutex()
    private var lastProgressNanos: Long = 0L

    /**
     * Выполняет полную синхронизацию.
     *
     * @param onProgress вызывается при изменении прогресса (не чаще ~4 раз в секунду,
     *                   а также принудительно на ключевых этапах).
     */
    suspend fun sync(onProgress: suspend (SyncProgress) -> Unit): SyncReport {
        val startedAt = System.currentTimeMillis()
        resetState()
        val runDir = File(stagingRoot, "run-$startedAt-${UUID.randomUUID()}")

        suspend fun emitProgress(force: Boolean, stage: String, phase: SyncPhase) {
            progressMutex.withLock {
                val now = System.nanoTime()
                if (!force && now - lastProgressNanos < PROGRESS_THROTTLE_NANOS) return
                lastProgressNanos = now
                val percent = computePercent(phase)
                onProgress(SyncProgress(percent = percent, stage = stage, phase = phase))
            }
        }

        val networkSemaphore = Semaphore(maxNetworkParallelism.coerceAtLeast(1))
        val routeSemaphore = Semaphore(maxRoutesInFlight.coerceAtLeast(1))

        suspend fun <T> networkCall(what: String, block: suspend () -> T): T =
            networkSemaphore.withPermit { fetchWithRetry(what, block) }

        suspend fun advanceNetwork(stage: String, force: Boolean = false) {
            completedNetworkUnits.incrementAndGet()
            emitProgress(force, stage, SyncPhase.DOWNLOADING)
        }

        try {
            withContext(Dispatchers.IO) {
                cleanupStaleRuns(keep = runDir.name)
                if (!runDir.mkdirs() && !runDir.isDirectory) {
                    throw SyncException("Не удалось создать каталог для синхронизации", retryable = true)
                }
            }

            emitProgress(force = true, stage = STAGE_STOPS, phase = SyncPhase.PREPARING)

            // ---------- Этап 1: остановки, маршруты, категории ----------
            val (checkpointsResponse, routesResponse, kindsResponse) = coroutineScope {
                val checkpoints = async {
                    networkCall("список остановок") { api.getCheckpoints() }
                        .also { advanceNetwork(STAGE_STOPS) }
                }
                val routes = async {
                    networkCall("список маршрутов") { api.getRoutesForSearch("today") }
                        .also { advanceNetwork(STAGE_STOPS) }
                }
                val kinds = async {
                    networkCall("категории маршрутов") { api.getRouteKinds() }
                        .also { advanceNetwork(STAGE_STOPS) }
                }
                Triple(checkpoints.await(), routes.await(), kinds.await())
            }

            val stops = buildStops(checkpointsResponse.objects)
            val routes = routesResponse.objects
                .asSequence()
                .filter { it.id > 0 && it.name.isNotBlank() }
                .distinctBy { it.id }
                .sortedBy { it.id }
                .toList()

            if (stops.size < minExpectedStops) {
                throw SyncException(
                    "Сервер вернул неполный список остановок (${stops.size}). Повторите попытку позже.",
                    retryable = true,
                )
            }
            if (routes.size < minExpectedRoutes) {
                throw SyncException(
                    "Сервер вернул неполный список маршрутов (${routes.size}). Повторите попытку позже.",
                    retryable = true,
                )
            }

            val validStopIds = stops.mapTo(HashSet()) { it.id }
            val checkpointsById: Map<Int, CheckpointDto> = checkpointsResponse.objects
                .asSequence()
                .filter { it.id in validStopIds }
                .associateBy { it.id }
            val kindsById: Map<Int, String> = kindsResponse.objects.associate { it.id to it.routeKind }

            val routeDates: Map<Int, List<String>> = routes.associate { route ->
                route.id to SchedulePlanner.normalizeDates(route.dates)
            }
            val allDeclaredDates = routeDates.values.flatten()
            val globalHorizonStart = allDeclaredDates.minOrNull().orEmpty()
            val globalHorizonEnd = allDeclaredDates.maxOrNull().orEmpty()
            totalNetworkUnits = INITIAL_NETWORK_UNITS + routes.sumOf { route ->
                ROUTE_FIXED_UNITS + routeDates.getValue(route.id).size
            }
            emitProgress(force = true, stage = STAGE_ROUTES, phase = SyncPhase.DOWNLOADING)

            // ---------- Этап 2: маршруты, остановки, геометрия, расписания ----------
            val stagedFiles: List<Pair<RouteEntity, File>> = coroutineScope {
                routes.mapIndexed { _, route ->
                    async {
                        routeSemaphore.withPermit {
                            val dates = routeDates.getValue(route.id)

                            val checkpointsDeferred = async {
                                networkCall("остановки маршрута ${route.name}") {
                                    api.getRouteCheckpoints(route.id)
                                }.also {
                                    advanceNetwork(STAGE_ROUTES)
                                }
                            }
                            val sequenceDeferred = async {
                                networkCall("геометрию маршрута ${route.name}") {
                                    api.getSequence(route.id)
                                }.also {
                                    advanceNetwork(STAGE_ROUTES)
                                }
                            }
                            val timesDeferred = dates.map { date ->
                                async {
                                    val response = networkCall("расписание маршрута ${route.name} на $date") {
                                        api.getTimes(date = date, routeId = route.id)
                                    }
                                    advanceNetwork(STAGE_SCHEDULES)
                                    date to response.objects
                                }
                            }

                            val timesByDate = timesDeferred.awaitAll().toMap()
                            val checkpoints = checkpointsDeferred.await()
                            val sequence = sequenceDeferred.await()

                            coroutineContext.ensureActive()

                            val staged = SchedulePlanner.buildRouteFile(
                                route = route,
                                routeKind = kindsById[route.id].orEmpty(),
                                checkpointsById = checkpointsById,
                                routeCheckpoints = checkpoints.objects,
                                sequence = sequence.objects,
                                timesByDate = timesByDate,
                                globalHorizonStart = globalHorizonStart,
                                globalHorizonEnd = globalHorizonEnd,
                            )

                            val file = File(runDir, "route_${route.id}.json")
                            writeStagedFile(file, staged)
                            advanceNetwork(STAGE_SCHEDULES)
                            staged.route to file
                        }
                    }
                }.awaitAll()
            }.sortedBy { it.first.id }

            // ---------- Этап 3: атомарная замена базы ----------
            totalSaveUnits = stagedFiles.size.coerceAtLeast(1)
            emitProgress(force = true, stage = STAGE_SCHEDULES, phase = SyncPhase.SAVING)

            val report = withContext(Dispatchers.IO) {
                saveToDatabase(
                    stops = stops,
                    stagedFiles = stagedFiles,
                    startedAt = startedAt,
                    onSavedRoute = { saved, total, _ ->
                        completedSaveUnits.set(saved)
                        emitProgress(
                            force = saved == total || saved % 10 == 0,
                            stage = STAGE_SCHEDULES,
                            phase = SyncPhase.SAVING,
                        )
                    },
                )
            }

            emitProgress(force = true, stage = "База обновлена", phase = SyncPhase.DONE)
            return report
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: SyncException) {
            throw error
        } catch (error: IOException) {
            throw SyncException(
                "Ошибка ввода-вывода при синхронизации: ${error.message ?: "неизвестная ошибка"}",
                error,
                retryable = true,
            )
        } catch (error: Exception) {
            throw SyncException(
                "Непредвиденная ошибка синхронизации: ${error.message ?: error.javaClass.simpleName}",
                error,
                retryable = true,
            )
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching { runDir.deleteRecursively() }
            }
        }
    }

    /** Записывает в sync_meta информацию о неудачной попытке, сохраняя прошлые данные. */
    suspend fun recordFailure(message: String, attemptAt: Long = System.currentTimeMillis()) {
        val dao = database.transitDao()
        val previous = dao.getMeta()
        dao.upsertMeta(
            (previous ?: SyncMetaEntity()).copy(
                lastAttemptAt = attemptAt,
                lastStatus = SyncStatus.ERROR,
                lastError = message.take(MAX_ERROR_LENGTH),
            ),
        )
    }

    private fun resetState() {
        completedNetworkUnits.set(0)
        completedSaveUnits.set(0)
        totalNetworkUnits = 0
        totalSaveUnits = -1
        lastProgressNanos = 0L
    }

    private fun computePercent(phase: SyncPhase): Int {
        if (phase == SyncPhase.DONE) return 100
        if (phase == SyncPhase.PREPARING) return 1
        if (phase == SyncPhase.SAVING) {
            val total = totalSaveUnits.coerceAtLeast(1)
            return (SAVE_START_PERCENT + completedSaveUnits.get() * (100 - SAVE_START_PERCENT) / total)
                .coerceIn(SAVE_START_PERCENT, 99)
        }
        val total = totalNetworkUnits
        if (total <= 0) return 2
        val percent = completedNetworkUnits.get().toLong() * SAVE_START_PERCENT / total
        return percent.toInt().coerceIn(1, SAVE_START_PERCENT)
    }

    private fun buildStops(dtos: List<CheckpointDto>): List<StopEntity> =
        SchedulePlanner.buildStops(dtos)

    private suspend fun writeStagedFile(file: File, staged: StagedRouteFile) {
        val encoded = json.encodeToString(staged)
        withContext(Dispatchers.IO) {
            file.writeText(encoded, Charsets.UTF_8)
        }
    }

    private suspend fun readStagedFile(file: File): StagedRouteFile {
        val text = withContext(Dispatchers.IO) { file.readText(Charsets.UTF_8) }
        return json.decodeFromString(text)
    }

    private suspend fun saveToDatabase(
        stops: List<StopEntity>,
        stagedFiles: List<Pair<RouteEntity, File>>,
        startedAt: Long,
        onSavedRoute: suspend (saved: Int, total: Int, route: RouteEntity) -> Unit,
    ): SyncReport {
        val dao = database.transitDao()
        var scheduleRowsCount = 0
        var geometrySegmentsCount = 0
        var horizonStart: String? = null
        var horizonEnd: String? = null

        database.withTransaction {
            // Полная замена таблиц внутри одной транзакции: читатели видят либо старую,
            // либо уже полностью новую базу.
            dao.clearSchedules()
            dao.clearGeometry()
            dao.clearRouteStops()
            dao.clearRoutes()
            dao.clearStops()

            stops.chunked(DB_CHUNK_STOPS).forEach { dao.insertStops(it) }
            stagedFiles.map { it.first }.chunked(DB_CHUNK_ROUTES).forEach { dao.insertRoutes(it) }

            val total = stagedFiles.size
            stagedFiles.forEachIndexed { index, (route, file) ->
                val staged = readStagedFile(file)
                staged.stops.chunked(DB_CHUNK_ROUTE_STOPS).forEach { dao.insertRouteStops(it) }

                val geometry = staged.geometry.map { it.copy(id = 0) }
                geometry.chunked(DB_CHUNK_GEOMETRY).forEach { dao.insertGeometry(it) }
                geometrySegmentsCount += geometry.size

                val schedules = staged.schedules.map { it.copy(id = 0) }
                schedules.chunked(DB_CHUNK_SCHEDULES).forEach { dao.insertSchedules(it) }
                scheduleRowsCount += schedules.size

                val routeStart = route.scheduleHorizonStart
                if (routeStart.isNotBlank()) {
                    val currentStart = horizonStart
                    if (currentStart == null || routeStart < currentStart) {
                        horizonStart = routeStart
                    }
                }
                val routeEnd = route.scheduleHorizonEnd
                if (routeEnd.isNotBlank()) {
                    val currentEnd = horizonEnd
                    if (currentEnd == null || routeEnd > currentEnd) {
                        horizonEnd = routeEnd
                    }
                }

                onSavedRoute(index + 1, total, route)
            }

            val finishedAt = System.currentTimeMillis()
            dao.upsertMeta(
                SyncMetaEntity(
                    id = SyncMetaEntity.SINGLETON_ID,
                    lastSyncAt = finishedAt,
                    lastAttemptAt = finishedAt,
                    lastStatus = SyncStatus.SUCCESS,
                    lastError = null,
                    stopsCount = stops.size,
                    routesCount = stagedFiles.size,
                    scheduleRowsCount = scheduleRowsCount,
                    geometrySegmentsCount = geometrySegmentsCount,
                    horizonStart = horizonStart,
                    horizonEnd = horizonEnd,
                    durationMs = (finishedAt - startedAt).coerceAtLeast(0L),
                    dataSource = BuildConfig.DATA_SOURCE_HOST,
                ),
            )
        }

        return SyncReport(
            stopsCount = stops.size,
            routesCount = stagedFiles.size,
            scheduleRowsCount = scheduleRowsCount,
            geometrySegmentsCount = geometrySegmentsCount,
            horizonStart = horizonStart.orEmpty(),
            horizonEnd = horizonEnd.orEmpty(),
            durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L),
        )
    }

    private suspend fun <T> fetchWithRetry(what: String, block: suspend () -> T): T {
        var lastError: Throwable? = null
        for (attempt in 0 until MAX_FETCH_ATTEMPTS) {
            coroutineContext.ensureActive()
            try {
                return block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (http: HttpException) {
                lastError = http
                if (http.code() !in RETRYABLE_HTTP_CODES) {
                    throw SyncException(
                        "Сервер отклонил запрос ($what): HTTP ${http.code()}",
                        http,
                        retryable = false,
                    )
                }
            } catch (io: IOException) {
                lastError = io
            } catch (serialization: SerializationException) {
                throw SyncException("Некорректный формат ответа сервера ($what)", serialization, retryable = false)
            }

            if (attempt < MAX_FETCH_ATTEMPTS - 1) {
                delay(RETRY_BASE_DELAY_MS * (1L shl attempt))
            }
        }
        val message = lastError?.message?.takeIf { it.isNotBlank() } ?: "неизвестная сетевая ошибка"
        throw SyncException("Не удалось загрузить $what: $message", lastError, retryable = true)
    }

    private fun cleanupStaleRuns(keep: String) {
        val cutoff = System.currentTimeMillis() - STALE_RUN_AGE_MS
        stagingRoot.listFiles()?.forEach { entry ->
            if (entry.isDirectory && entry.name != keep && entry.lastModified() < cutoff) {
                runCatching { entry.deleteRecursively() }
            }
        }
    }

    companion object {
        const val STAGE_STOPS: String = "Загрузка остановок"
        const val STAGE_ROUTES: String = "Загрузка маршрутов"
        const val STAGE_SCHEDULES: String = "Загрузка расписаний"

        const val DEFAULT_ROUTES_IN_FLIGHT: Int = 4
        const val DEFAULT_MIN_EXPECTED_STOPS: Int = 100
        const val DEFAULT_MIN_EXPECTED_ROUTES: Int = 10
        const val MAX_FETCH_ATTEMPTS: Int = 3
        const val RETRY_BASE_DELAY_MS: Long = 600L
        const val MAX_ERROR_LENGTH: Int = 500

        private const val INITIAL_NETWORK_UNITS: Int = 3
        private const val ROUTE_FIXED_UNITS: Int = 3 // остановки маршрута + геометрия + подготовка файла
        private const val SAVE_START_PERCENT: Int = 90
        private const val PROGRESS_THROTTLE_NANOS: Long = 250_000_000L

        private const val DB_CHUNK_STOPS: Int = 400
        private const val DB_CHUNK_ROUTES: Int = 200
        private const val DB_CHUNK_ROUTE_STOPS: Int = 400
        private const val DB_CHUNK_GEOMETRY: Int = 300
        private const val DB_CHUNK_SCHEDULES: Int = 300

        private val RETRYABLE_HTTP_CODES: Set<Int> = setOf(408, 425, 429, 500, 502, 503, 504, 507, 508, 509, 522, 524)

        private const val STALE_RUN_AGE_MS: Long = 24L * 60L * 60L * 1000L
    }
}
