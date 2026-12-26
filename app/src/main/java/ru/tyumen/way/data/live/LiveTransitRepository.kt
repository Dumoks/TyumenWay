package ru.tyumen.way.data.live

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.tyumen.way.data.local.RouteEntity
import ru.tyumen.way.data.local.RouteGeometryEntity
import ru.tyumen.way.data.local.RouteStopWithStop
import ru.tyumen.way.data.local.TransitDao
import ru.tyumen.way.data.network.NetworkMonitor
import ru.tyumen.way.data.remote.CarDto
import ru.tyumen.way.data.remote.TyumenTransportApi
import ru.tyumen.way.domain.live.LiveFeed
import ru.tyumen.way.domain.live.LiveVehicleBuilder
import ru.tyumen.way.domain.live.PredictionMapper
import ru.tyumen.way.domain.live.RouteLiveData
import ru.tyumen.way.domain.live.StopLiveData

/**
 * Репозиторий живых данных Тюменьгортранса.
 *
 * Потоки [observeStopLive] и [observeRouteLive] опрашивают API каждые 10 секунд,
 * но только пока их кто-то собирает (открыта карточка остановки или маршрута)
 * и только при наличии интернета. При пропадании сети поток немедленно переходит
 * в [LiveFeed.Offline]; при восстановлении — сразу делает новый запрос.
 *
 * Онлайн-координаты экипажей восстанавливаются по прогнозам прибытия
 * (/prediction/?route_id=): для каждого car_id берётся ближайшая прогнозируемая
 * остановка, расстояние до неё и нитка маршрута из Room; гос. номер берётся из /car/.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveTransitRepository(
    private val api: TyumenTransportApi,
    private val dao: TransitDao,
    private val networkMonitor: NetworkMonitor,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val carsMutex = Mutex()

    @Volatile
    private var carsCache: Map<Int, CarDto> = emptyMap()

    @Volatile
    private var carsFetchedAt: Long = 0L

    @Volatile
    private var carsRefreshFailedAt: Long = 0L

    /** Живой прогноз прибытия на остановку по всем маршрутам. */
    fun observeStopLive(stopId: Int): Flow<LiveFeed<StopLiveData>> =
        networkMonitor.isOnline.flatMapLatest { online ->
            if (!online) {
                flowOf<LiveFeed<StopLiveData>>(LiveFeed.Offline)
            } else {
                flow<LiveFeed<StopLiveData>> {
                    emit(LiveFeed.Loading)
                    while (currentCoroutineContext().isActive) {
                        emit(fetchStopFeed(stopId))
                        delay(POLL_INTERVAL_MS)
                    }
                }
            }
        }.distinctUntilChanged()

    /** Живой прогноз и онлайн-положения экипажей для маршрута в выбранном направлении. */
    fun observeRouteLive(routeId: Int, direction: Int): Flow<LiveFeed<RouteLiveData>> =
        networkMonitor.isOnline.flatMapLatest { online ->
            if (!online) {
                flowOf<LiveFeed<RouteLiveData>>(LiveFeed.Offline)
            } else {
                flow<LiveFeed<RouteLiveData>> {
                    emit(LiveFeed.Loading)
                    val context = loadRouteContext(routeId, direction)
                    if (context == null) {
                        emit(LiveFeed.Unavailable("Маршрут не найден в локальной базе"))
                        return@flow
                    }
                    while (currentCoroutineContext().isActive) {
                        emit(fetchRouteFeed(context))
                        delay(POLL_INTERVAL_MS)
                    }
                }
            }
        }.distinctUntilChanged()

    private suspend fun fetchStopFeed(stopId: Int): LiveFeed<StopLiveData> = try {
        val response = api.getPredictionByStop(stopId)
        val cars = loadCars()
        val predictions = PredictionMapper.mapPredictions(response, cars, nowMillis())
        LiveFeed.Online(StopLiveData(predictions), nowMillis())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        LiveFeed.Unavailable(error.message?.takeIf { it.isNotBlank() } ?: "Сервер прогнозов недоступен")
    }

    private suspend fun fetchRouteFeed(context: RouteLiveContext): LiveFeed<RouteLiveData> = try {
        val response = api.getPredictionByRoute(context.route.id)
        val cars = loadCars()
        val now = nowMillis()
        val predictions = PredictionMapper.mapPredictions(response, cars, now)
        val carNumbers = cars.mapValues { entry -> entry.value.number }
        val vehicles = LiveVehicleBuilder.build(
            route = context.route,
            direction = context.direction,
            stopsInDirection = context.stops,
            geometryPrimary = context.geometryPrimary,
            predictions = predictions,
            carNumbersById = carNumbers,
        )
        LiveFeed.Online(RouteLiveData(vehicles = vehicles, predictions = predictions), now)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        LiveFeed.Unavailable(error.message?.takeIf { it.isNotBlank() } ?: "Сервер прогнозов недоступен")
    }

    private suspend fun loadRouteContext(routeId: Int, direction: Int): RouteLiveContext? {
        val route = dao.getRoute(routeId) ?: return null
        val stops = dao.getRouteStops(routeId, direction)
        val geometry = dao.getRouteGeometry(routeId, direction, primaryOnly = true)
        return RouteLiveContext(
            route = route,
            direction = direction,
            stops = stops,
            geometryPrimary = geometry,
        )
    }

    /**
     * Справочник ТС кэшируется в памяти на 6 часов. При ошибке обновления
     * используется прошлый снимок; повторная попытка — не чаще раза в минуту.
     */
    private suspend fun loadCars(): Map<Int, CarDto> {
        val cached = carsCache
        val now = nowMillis()
        if (cached.isNotEmpty() && now - carsFetchedAt < CARS_TTL_MS) return cached
        if (cached.isNotEmpty() && now - carsRefreshFailedAt < CARS_RETRY_AFTER_FAILURE_MS) return cached

        return carsMutex.withLock {
            val insideCache = carsCache
            val insideNow = nowMillis()
            if (insideCache.isNotEmpty() && insideNow - carsFetchedAt < CARS_TTL_MS) return@withLock insideCache
            if (insideCache.isNotEmpty() && insideNow - carsRefreshFailedAt < CARS_RETRY_AFTER_FAILURE_MS) {
                return@withLock insideCache
            }
            try {
                val fresh = api.getCars().objects
                    .filter { it.id > 0 }
                    .associateBy { it.id }
                if (fresh.isNotEmpty()) {
                    carsCache = fresh
                    carsFetchedAt = nowMillis()
                    fresh
                } else {
                    carsRefreshFailedAt = nowMillis()
                    insideCache
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                carsRefreshFailedAt = nowMillis()
                insideCache
            }
        }
    }

    private data class RouteLiveContext(
        val route: RouteEntity,
        val direction: Int,
        val stops: List<RouteStopWithStop>,
        val geometryPrimary: List<RouteGeometryEntity>,
    )

    companion object {
        const val POLL_INTERVAL_MS: Long = 10_000L
        private const val CARS_TTL_MS: Long = 6L * 60L * 60L * 1000L
        private const val CARS_RETRY_AFTER_FAILURE_MS: Long = 60L * 1000L
    }
}
