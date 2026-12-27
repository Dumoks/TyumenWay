package ru.tyumen.way.ui.map

import java.time.LocalDate
import ru.tyumen.way.data.local.RouteAtStop
import ru.tyumen.way.data.local.RouteEntity
import ru.tyumen.way.data.local.RouteGeometryEntity
import ru.tyumen.way.data.local.RouteStopWithStop
import ru.tyumen.way.data.local.RouteType
import ru.tyumen.way.data.local.StopEntity
import ru.tyumen.way.domain.GeoPoint
import ru.tyumen.way.domain.ResolvedScheduleEntry
import ru.tyumen.way.domain.ScheduleEntryKey
import ru.tyumen.way.domain.StopSchedule
import ru.tyumen.way.domain.StopSearchItem
import ru.tyumen.way.domain.SyncUiState
import ru.tyumen.way.domain.live.LiveFeed
import ru.tyumen.way.domain.live.LiveVehicle
import ru.tyumen.way.domain.live.RouteLiveData
import ru.tyumen.way.domain.live.StopLiveData

/** Высота «свёрнутой» шторки (peek), dp. Используется и для отступов камеры. */
const val PLACE_CARD_HEIGHT_DP: Float = 144f
const val STOP_SHEET_PEEK_DP: Float = 272f
const val ROUTE_SHEET_PEEK_DP: Float = 320f

const val MAP_DOCK_HEIGHT_DP: Float = 88f

/** Откуда пользователь открыл карточку маршрута. */
enum class RouteEntrySource {
    STOP,
    SEARCH,
}

/** Конкретная запись остановки в направлении маршрута (учитывает повторные заезды). */
data class RouteStopSelection(
    val stopId: Int,
    val stopIndex: Int,
    val isPrimary: Boolean,
)

/** Что сейчас открыто в нижней шторке. */
sealed interface SheetMode {
    data object None : SheetMode

    data class Stop(val stopId: Int) : SheetMode

    data class Place(val place: TyumenPlace) : SheetMode

    data class Route(
        val routeId: Int,
        val direction: Int,
        val selectedStop: RouteStopSelection?,
        /** Остановка, с которой пользователь перешёл на маршрут (null — маршрут открыт из поиска). */
        val originStop: RouteStopSelection?,
        val source: RouteEntrySource,
        val date: LocalDate,
    ) : SheetMode
}

/** Координаты пользователя для слоя «Моё местоположение». */
data class UserLocation(
    val lat: Double,
    val lon: Double,
    val accuracyMeters: Float?,
)

/** Состояние карточки остановки в шторке. */
data class StopCardState(
    val stopId: Int,
    val stop: StopEntity? = null,
    val routes: List<RouteAtStop> = emptyList(),
    val schedule: StopSchedule? = null,
    val loading: Boolean = true,
    val live: LiveFeed<StopLiveData> = LiveFeed.Loading,
)

/** Состояние карточки маршрута в шторке. */
data class RouteCardState(
    val routeId: Int,
    val direction: Int,
    val originStopId: Int? = null,
    val route: RouteEntity? = null,
    /** Все остановки направления (основные и дополнительные). */
    val stops: List<RouteStopWithStop> = emptyList(),
    val primaryGeometry: List<RouteGeometryEntity> = emptyList(),
    val secondaryGeometry: List<RouteGeometryEntity> = emptyList(),
    /** Основные остановки направления в порядке следования — для списка и маркеров. */
    val primaryStops: List<RouteStopWithStop> = emptyList(),
    val selectedStop: RouteStopWithStop? = null,
    val selectedKey: ScheduleEntryKey? = null,
    val date: LocalDate,
    val schedule: StopSchedule? = null,
    val scheduleEntry: ResolvedScheduleEntry? = null,
    val scheduleLoading: Boolean = true,
    val loading: Boolean = true,
    val vehicles: List<LiveVehicle> = emptyList(),
    val live: LiveFeed<RouteLiveData> = LiveFeed.Loading,
    /** Идёт точечное обновление маршрута с api.tgt72.ru. */
    val refreshing: Boolean = false,
    /** Расписание на выбранную дату последний раз успешно обновлено с сервера. */
    val refreshedFromServer: Boolean = false,
)

/** Полное состояние главного экрана с картой. */
data class MapUiState(
    val today: LocalDate,
    val stops: List<StopEntity> = emptyList(),
    val stopsLoaded: Boolean = false,
    val stopCount: Int = 0,
    val syncState: SyncUiState? = null,
    val isOnline: Boolean = true,
    val searchActive: Boolean = false,
    val query: String = "",
    val searchRoutes: List<RouteEntity> = emptyList(),
    val searchStops: List<StopSearchItem> = emptyList(),
    val searchLoading: Boolean = false,
    val sheet: SheetMode = SheetMode.None,
    val stopCard: StopCardState? = null,
    val routeCard: RouteCardState? = null,
    val datePickerOpen: Boolean = false,
    val userLocation: UserLocation? = null,
) {
    /** База Room ещё пуста (или ещё читается) — показываем экран первичной загрузки. */
    val initialSyncPending: Boolean
        get() = !stopsLoaded || stops.isEmpty()

    /** Первичная синхронизация выполняется прямо сейчас. */
    val initialSyncRunning: Boolean
        get() = initialSyncPending &&
            syncState !is SyncUiState.Error &&
            syncState !is SyncUiState.Success

    /** Фоновое обновление уже загруженной базы (компактная плашка над панелью). */
    val backgroundSyncRunning: Boolean
        get() = stopsLoaded && stops.isNotEmpty() && syncState is SyncUiState.Running
}

/** Команды камере и слоям карты (однократные события из ViewModel). */
sealed interface MapCommand {
    data class FlyTo(
        val lat: Double,
        val lon: Double,
        val zoom: Double,
        /** Высота перекрытия снизу (шторка), dp. */
        val bottomPaddingDp: Float = 0f,
    ) : MapCommand

    data class FitRoute(
        val points: List<GeoPoint>,
        val bottomPaddingDp: Float = ROUTE_SHEET_PEEK_DP,
    ) : MapCommand

    data object ZoomIn : MapCommand

    data object ZoomOut : MapCommand
}

/** Данные маршрута для отрисовки на карте. */
data class MapRouteRender(
    val routeId: Int,
    val direction: Int,
    val routeType: RouteType,
    val primaryGeometry: List<RouteGeometryEntity>,
    val secondaryGeometry: List<RouteGeometryEntity>,
    val stops: List<RouteStopWithStop>,
    val selectedStopId: Int?,
    val selectedStopIndex: Int?,
    val selectedStopPrimary: Boolean?,
)

/** Снимок всего, что рисуется поверх базовой карты. */
data class MapRenderState(
    val trip: TripDrawing? = null,
    val stops: List<StopEntity> = emptyList(),
    val highlightedStop: GeoPoint? = null,
    val route: MapRouteRender? = null,
    val vehicles: List<LiveVehicle> = emptyList(),
    val userLocation: UserLocation? = null,
)
