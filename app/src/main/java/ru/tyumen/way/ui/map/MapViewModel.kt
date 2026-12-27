package ru.tyumen.way.ui.map

import androidx.lifecycle.ViewModel
import ru.tyumen.way.domain.live.ScheduledVehicles
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.work.WorkInfo
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.tyumen.way.data.location.DeviceLocation
import ru.tyumen.way.data.live.LiveTransitRepository
import ru.tyumen.way.data.local.RouteAtStop
import ru.tyumen.way.data.local.RouteEntity
import ru.tyumen.way.data.local.RouteStopWithStop
import ru.tyumen.way.data.network.NetworkMonitor
import ru.tyumen.way.data.repository.SyncStatusMapper
import ru.tyumen.way.data.repository.TransitRepository
import ru.tyumen.way.data.sync.RouteRefreshService
import ru.tyumen.way.di.AppContainer
import ru.tyumen.way.domain.GeoPoint
import ru.tyumen.way.domain.RouteGeo
import ru.tyumen.way.domain.ScheduleEntryKey
import ru.tyumen.way.domain.SyncUiState
import ru.tyumen.way.domain.live.LiveFeed
import ru.tyumen.way.util.TextNormalizer

/**
 * ViewModel главного экрана с картой.
 *
 * Управляет:
 *  - умным поиском (цифры → маршруты + остановки, текст → остановки);
 *  - нижней шторкой (остановка / маршрут с направлением, остановкой и датой);
 *  - каскадным «Назад» и возвратом с маршрута на исходную остановку;
 *  - жизненным циклом 10-секундных онлайн-опросов: они запускаются только пока
 *    открыта карточка остановки или маршрута, и останавливаются при её закрытии.
 */
class MapViewModel(
    private val repository: TransitRepository,
    private val liveRepository: LiveTransitRepository,
    private val networkMonitor: NetworkMonitor,
    private val routeRefreshService: RouteRefreshService,
    private val manualSyncWork: Flow<List<WorkInfo>>,
    private val periodicSyncWork: Flow<List<WorkInfo>>,
    private val onSyncRequested: () -> Unit,
    private val todayProvider: () -> LocalDate = { LocalDate.now() },
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        MapUiState(
            today = todayProvider(),
            isOnline = networkMonitor.isCurrentlyOnline(),
        ),
    )
    val uiState: StateFlow<MapUiState> = _uiState.asStateFlow()

    private val commandChannel = Channel<MapCommand>(Channel.BUFFERED)
    val commands: Flow<MapCommand> = commandChannel.receiveAsFlow()

    private var searchJob: Job? = null
    private var stopLoadJob: Job? = null
    private var stopPollJob: Job? = null
    private var routeOpenJob: Job? = null
    private var routeLoadJob: Job? = null
    private var routeSwitchJob: Job? = null
    private var routePollJob: Job? = null
    private var routeRefreshJob: Job? = null
    private var scheduleJob: Job? = null

    init {
        viewModelScope.launch {
            repository.observeAllStops().collect { stops ->
                _uiState.update { state -> state.copy(stops = stops, stopsLoaded = true) }
            }
        }
        viewModelScope.launch {
            combine(
                repository.observeStopCount(),
                manualSyncWork,
                periodicSyncWork,
                repository.observeMeta(),
                networkMonitor.isOnline,
            ) { stopCount, manual, periodic, meta, online ->
                MapSyncSnapshot(
                    stopCount = stopCount,
                    syncState = SyncStatusMapper.map(manual, periodic, meta),
                    isOnline = online,
                )
            }.collect { snapshot ->
                _uiState.update { state ->
                    state.copy(
                        stopCount = snapshot.stopCount,
                        syncState = snapshot.syncState,
                        isOnline = snapshot.isOnline,
                    )
                }
            }
        }
    }

    /** Запускает повторную первичную загрузку базы из полноэкранного экрана ошибки. */
    fun retryInitialSync() {
        onSyncRequested()
    }

    // ---------------------------------------------------------------------
    // Поиск
    // ---------------------------------------------------------------------

    fun openSearch() {
        // Пока идёт поиск, шторка скрыта, поэтому онлайн-опросы карточки приостанавливаем.
        stopPollJob?.cancel()
        routePollJob?.cancel()
        _uiState.update { state -> state.copy(searchActive = true) }
    }

    fun closeSearch() {
        closeSearchInternal()
        resumePollingForCurrentSheet()
    }

    /** Возобновляет 10-секундный опрос, если под поиском оставалась открытая карточка. */
    private fun resumePollingForCurrentSheet() {
        when (val sheet = _uiState.value.sheet) {
            is SheetMode.Stop -> if (stopPollJob?.isActive != true) startStopPolling(sheet.stopId)
            is SheetMode.Route -> if (routePollJob?.isActive != true) startRoutePolling(sheet.routeId, sheet.direction)
            SheetMode.None, is SheetMode.Place -> Unit
        }
    }

    private fun startStopPolling(stopId: Int) {
        stopPollJob?.cancel()
        stopPollJob = viewModelScope.launch {
            liveRepository.observeStopLive(stopId).collect { feed ->
                _uiState.update { state ->
                    val card = state.stopCard
                    if (state.sheet == SheetMode.Stop(stopId) && card != null && card.stopId == stopId) {
                        state.copy(stopCard = card.copy(live = feed))
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun onQueryChange(rawQuery: String) {
        val normalized = TextNormalizer.normalize(rawQuery)
        _uiState.update { state ->
            state.copy(
                searchActive = true,
                query = rawQuery,
                searchLoading = normalized.isNotEmpty(),
                searchRoutes = if (normalized.isEmpty()) emptyList() else state.searchRoutes,
                searchStops = if (normalized.isEmpty()) emptyList() else state.searchStops,
            )
        }
        searchJob?.cancel()
        if (normalized.isEmpty()) return

        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            val includeRoutes = normalized.any { it.isDigit() }
            val stopsDeferred = async { repository.searchStops(normalized, SEARCH_STOPS_LIMIT).first() }
            val routesDeferred = if (includeRoutes) {
                async { repository.searchRoutes(normalized, SEARCH_ROUTES_LIMIT).first() }
            } else {
                null
            }
            val stops = stopsDeferred.await()
            val routes = routesDeferred?.await().orEmpty()
            if (_uiState.value.query == rawQuery) {
                _uiState.update { state ->
                    state.copy(
                        searchRoutes = if (includeRoutes) routes else emptyList(),
                        searchStops = stops,
                        searchLoading = false,
                    )
                }
            }
        }
    }

    fun openPlace(place: TyumenPlace) {
        cancelCardJobs()
        closeSearchInternal()
        _uiState.update {
            it.copy(sheet = SheetMode.Place(place), stopCard = null, routeCard = null, datePickerOpen = false)
        }
        commandChannel.trySend(
            MapCommand.FlyTo(place.lat, place.lon, TyumenPlace.FOCUS_ZOOM, PLACE_CARD_HEIGHT_DP),
        )
    }

    fun openStopFromSearch(stopId: Int) {
        openStop(stopId = stopId, flyTo = true)
    }

    fun openRouteFromSearch(route: RouteEntity) {
        cancelCardJobs()
        closeSearchInternal()
        _uiState.update { state ->
            state.copy(
                sheet = SheetMode.None,
                stopCard = null,
                routeCard = null,
                datePickerOpen = false,
            )
        }
        val date = todayProvider()
        routeOpenJob = viewModelScope.launch {
            val stops0 = repository.getRouteStops(route.id, 0)
            val direction = if (stops0.isNotEmpty()) 0 else 1
            val stops = if (direction == 0) stops0 else repository.getRouteStops(route.id, 1)
            val first = pickDefaultSelection(stops)
            openRouteInternal(
                routeId = route.id,
                direction = direction,
                initialSelection = first,
                originStop = null,
                source = RouteEntrySource.SEARCH,
                date = date,
                fitCamera = true,
            )
        }
    }

    // ---------------------------------------------------------------------
    // Карточка остановки
    // ---------------------------------------------------------------------

    fun openStopFromMap(stopId: Int) {
        openStop(stopId = stopId, flyTo = true)
    }

    fun openStop(stopId: Int, flyTo: Boolean = true) {
        cancelCardJobs()
        closeSearchInternal()
        val today = todayProvider()
        _uiState.update { state ->
            state.copy(
                today = today,
                sheet = SheetMode.Stop(stopId),
                stopCard = StopCardState(stopId = stopId),
                routeCard = null,
                datePickerOpen = false,
            )
        }

        stopLoadJob = viewModelScope.launch {
            val stop = repository.getStop(stopId)
            val routes = repository.getRoutesAtStop(stopId)
            val schedule = repository.getSchedule(stopId, today)
            _uiState.update { state ->
                val card = state.stopCard
                if (state.sheet == SheetMode.Stop(stopId) && card != null && card.stopId == stopId) {
                    state.copy(
                        stopCard = card.copy(
                            stop = stop,
                            routes = routes,
                            schedule = schedule,
                            loading = false,
                        ),
                    )
                } else {
                    state
                }
            }
            if (flyTo && stop != null) {
                commandChannel.trySend(
                    MapCommand.FlyTo(
                        lat = stop.lat,
                        lon = stop.lon,
                        zoom = STOP_FOCUS_ZOOM,
                        bottomPaddingDp = STOP_SHEET_PEEK_DP,
                    ),
                )
            }
        }

        startStopPolling(stopId)
    }

    fun openRouteFromStop(stopId: Int, option: RouteAtStop) {
        val origin = RouteStopSelection(
            stopId = stopId,
            stopIndex = option.stopIndex,
            isPrimary = option.isPrimary,
        )
        closeSearchInternal()
        openRouteInternal(
            routeId = option.route.id,
            direction = option.direction,
            initialSelection = origin,
            originStop = origin,
            source = RouteEntrySource.STOP,
            date = todayProvider(),
            fitCamera = true,
        )
    }

    // ---------------------------------------------------------------------
    // Карточка маршрута
    // ---------------------------------------------------------------------

    private fun openRouteInternal(
        routeId: Int,
        direction: Int,
        initialSelection: RouteStopSelection?,
        originStop: RouteStopSelection?,
        source: RouteEntrySource,
        date: LocalDate,
        fitCamera: Boolean,
    ) {
        cancelCardJobs()
        val mode = SheetMode.Route(
            routeId = routeId,
            direction = direction,
            selectedStop = initialSelection,
            originStop = originStop,
            source = source,
            date = date,
        )
        _uiState.update { state ->
            state.copy(
                today = todayProvider(),
                sheet = mode,
                stopCard = null,
                routeCard = RouteCardState(
                    routeId = routeId,
                    direction = direction,
                    originStopId = originStop?.stopId,
                    selectedStop = null,
                    date = date,
                ),
                datePickerOpen = false,
            )
        }
        loadRouteAndSchedule(routeId, direction, fitCamera)
        startRoutePolling(routeId, direction)
        refreshRouteFromServer(routeId = routeId, date = date, manual = false)
    }

    private fun loadRouteAndSchedule(routeId: Int, direction: Int, fitCamera: Boolean) {
        routeLoadJob?.cancel()
        scheduleJob?.cancel()
        routeLoadJob = viewModelScope.launch {
            val route = repository.getRoute(routeId)
            val allStops = repository.getRouteStops(routeId, direction)
            val geometry = repository.getRouteGeometry(routeId, direction)
            val latestMode = _uiState.value.sheet as? SheetMode.Route ?: return@launch
            if (latestMode.routeId != routeId || latestMode.direction != direction) return@launch

            val primaryStops = allStops
                .filter { it.isPrimary }
                .sortedBy { it.stopIndex }
                .ifEmpty { allStops }
            val selected = resolveSelection(latestMode.selectedStop, latestMode.originStop?.stopId, allStops)
            val selectedKey = selected?.let { scheduleKey(routeId, direction, it) }

            _uiState.update { state ->
                val card = state.routeCard
                val mode = state.sheet as? SheetMode.Route
                if (card != null && mode != null && mode.routeId == routeId && mode.direction == direction) {
                    state.copy(
                        sheet = mode.copy(selectedStop = selected?.toSelection()),
                        routeCard = card.copy(
                            route = route,
                            originStopId = mode.originStop?.stopId,
                            stops = allStops,
                            primaryGeometry = geometry.filter { it.isPrimary },
                            secondaryGeometry = geometry.filter { !it.isPrimary },
                            primaryStops = primaryStops,
                            selectedStop = selected,
                            selectedKey = selectedKey,
                            loading = false,
                        ),
                    )
                } else {
                    state
                }
            }

            if (fitCamera) {
                val points = geometry.filter { it.isPrimary }
                    .flatMap { segment -> RouteGeo.decodePoints(segment.points) }
                    .ifEmpty { allStops.map { stop -> GeoPoint(stop.lat, stop.lon) } }
                if (points.isNotEmpty()) {
                    commandChannel.trySend(
                        MapCommand.FitRoute(
                            points = points,
                            bottomPaddingDp = ROUTE_SHEET_PEEK_DP,
                        ),
                    )
                }
            }

            val refreshedMode = _uiState.value.sheet as? SheetMode.Route ?: return@launch
            if (refreshedMode.routeId == routeId && refreshedMode.direction == direction) {
                loadRouteSchedule(routeId, direction, selected, refreshedMode.date)
            }
        }
    }

    private fun loadRouteSchedule(
        routeId: Int,
        direction: Int,
        stop: RouteStopWithStop?,
        date: LocalDate,
    ) {
        scheduleJob?.cancel()
        val stopKey = stop?.let { scheduleKey(routeId, direction, it) }
        _uiState.update { state ->
            val card = state.routeCard
            if (card != null && card.routeId == routeId && card.direction == direction) {
                state.copy(
                    routeCard = card.copy(
                        selectedStop = stop,
                        selectedKey = stopKey,
                        date = date,
                        schedule = null,
                        scheduleEntry = null,
                        scheduleLoading = stop != null,
                    ),
                )
            } else {
                state
            }
        }
        if (stop == null || stopKey == null) return

        scheduleJob = viewModelScope.launch {
            val schedule = repository.getScheduleForRouteStop(routeId, stop.stopId, date)
            val entry = schedule.entryFor(stopKey)
            _uiState.update { state ->
                val card = state.routeCard
                val mode = state.sheet as? SheetMode.Route
                if (card != null && mode != null &&
                    mode.routeId == routeId && mode.direction == direction && mode.date == date &&
                    card.selectedStop != null && card.selectedStop.stopId == stop.stopId &&
                    card.selectedStop.stopIndex == stop.stopIndex && card.selectedStop.isPrimary == stop.isPrimary
                ) {
                    state.copy(
                        routeCard = card.copy(
                            schedule = schedule,
                            scheduleEntry = entry,
                            scheduleLoading = false,
                        ),
                    )
                } else {
                    state
                }
            }
        }
    }

    fun selectRouteDirection(newDirection: Int) {
        val mode = _uiState.value.sheet as? SheetMode.Route ?: return
        if (newDirection !in 0..1 || newDirection == mode.direction) return
        routeSwitchJob?.cancel()
        routeSwitchJob = viewModelScope.launch {
            val newStops = repository.getRouteStops(mode.routeId, newDirection)
            val latest = _uiState.value.sheet as? SheetMode.Route ?: return@launch
            if (latest.routeId != mode.routeId || latest.direction != mode.direction) return@launch

            val preferredStopId = latest.originStop?.stopId ?: latest.selectedStop?.stopId
            val selection = preferredStopId?.let { stopId ->
                newStops.firstOrNull { it.stopId == stopId && it.isPrimary }
                    ?: newStops.firstOrNull { it.stopId == stopId }
            }
            val updatedMode = latest.copy(direction = newDirection, selectedStop = selection?.toSelection())
            routePollJob?.cancel()
            _uiState.update { state ->
                state.copy(
                    sheet = updatedMode,
                    routeCard = state.routeCard?.copy(
                        direction = newDirection,
                        stops = emptyList(),
                        primaryGeometry = emptyList(),
                        secondaryGeometry = emptyList(),
                        primaryStops = emptyList(),
                        selectedStop = null,
                        selectedKey = null,
                        schedule = null,
                        scheduleEntry = null,
                        scheduleLoading = true,
                        live = LiveFeed.Loading,
                        vehicles = emptyList(),
                    ),
                )
            }
            loadRouteAndSchedule(latest.routeId, newDirection, fitCamera = true)
            startRoutePolling(latest.routeId, newDirection)
        }
    }

    fun selectRouteStop(selection: RouteStopSelection) {
        val state = _uiState.value
        val mode = state.sheet as? SheetMode.Route ?: return
        val card = state.routeCard ?: return
        val stop = card.stops.firstOrNull { candidate ->
            candidate.stopId == selection.stopId &&
                candidate.stopIndex == selection.stopIndex &&
                candidate.isPrimary == selection.isPrimary
        } ?: return

        _uiState.update { current ->
            val currentMode = current.sheet as? SheetMode.Route ?: return@update current
            current.copy(
                sheet = currentMode.copy(selectedStop = selection),
                routeCard = current.routeCard?.copy(
                    selectedStop = stop,
                    selectedKey = scheduleKey(mode.routeId, mode.direction, stop),
                    scheduleLoading = true,
                ),
            )
        }
        loadRouteSchedule(mode.routeId, mode.direction, stop, mode.date)
        commandChannel.trySend(
            MapCommand.FlyTo(
                lat = stop.lat,
                lon = stop.lon,
                zoom = STOP_FOCUS_ZOOM,
                bottomPaddingDp = ROUTE_SHEET_PEEK_DP,
            ),
        )
    }

    fun selectDate(date: LocalDate) {
        val mode = _uiState.value.sheet as? SheetMode.Route ?: return
        val updatedMode = mode.copy(date = date)
        _uiState.update { state ->
            val card = state.routeCard
            state.copy(
                sheet = updatedMode,
                routeCard = if (card != null && card.routeId == mode.routeId) {
                    card.copy(date = date, refreshedFromServer = false)
                } else {
                    card
                },
                datePickerOpen = false,
            )
        }
        loadRouteSchedule(mode.routeId, mode.direction, _uiState.value.routeCard?.selectedStop, date)
        refreshRouteFromServer(routeId = mode.routeId, date = date, manual = false)
    }

    /** Принудительно обновляет расписание и геометрию открытого маршрута на выбранную дату. */
    fun refreshRouteNow() {
        val mode = _uiState.value.sheet as? SheetMode.Route ?: return
        refreshRouteFromServer(routeId = mode.routeId, date = mode.date, manual = true)
    }

    /**
     * Точечное обновление одного маршрута с api.tgt72.ru. При успехе данные в Room
     * перезаписываются, после чего карточка и карта перечитываются из базы.
     */
    private fun refreshRouteFromServer(routeId: Int, date: LocalDate, manual: Boolean) {
        if (!networkMonitor.isCurrentlyOnline()) {
            if (manual) {
                _uiState.update { state ->
                    val card = state.routeCard
                    if (card != null && card.routeId == routeId && card.refreshing) {
                        state.copy(routeCard = card.copy(refreshing = false))
                    } else {
                        state
                    }
                }
            }
            return
        }
        if (manual && _uiState.value.routeCard?.refreshing == true) return

        routeRefreshJob?.cancel()
        _uiState.update { state ->
            val card = state.routeCard
            if (card != null && card.routeId == routeId) {
                state.copy(routeCard = card.copy(refreshing = true, date = date))
            } else {
                state
            }
        }

        routeRefreshJob = viewModelScope.launch {
            val success = try {
                routeRefreshService.refreshRoute(routeId, date)
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }

            val mode = _uiState.value.sheet as? SheetMode.Route
            val card = _uiState.value.routeCard
            if (success && card != null && mode != null && mode.routeId == routeId && mode.date == date) {
                _uiState.update { state ->
                    val current = state.routeCard
                    if (current != null && current.routeId == routeId) {
                        state.copy(routeCard = current.copy(refreshing = false, refreshedFromServer = true))
                    } else {
                        state
                    }
                }
                loadRouteAndSchedule(routeId, mode.direction, fitCamera = false)
            } else {
                _uiState.update { state ->
                    val current = state.routeCard
                    if (current != null && current.routeId == routeId && current.refreshing) {
                        state.copy(routeCard = current.copy(refreshing = false))
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun openDatePicker() {
        if (_uiState.value.sheet is SheetMode.Route) {
            _uiState.update { state -> state.copy(datePickerOpen = true) }
        }
    }

    fun dismissDatePicker() {
        _uiState.update { state -> state.copy(datePickerOpen = false) }
    }

    fun closeSheet() {
        cancelCardJobs()
        _uiState.update { state ->
            state.copy(
                sheet = SheetMode.None,
                stopCard = null,
                routeCard = null,
                datePickerOpen = false,
            )
        }
    }

    /** Пользователь смахнул шторку вниз до скрытого состояния. */
    fun onSheetDismissedByUser() {
        val state = _uiState.value
        if (!state.searchActive && (state.sheet is SheetMode.Stop || state.sheet is SheetMode.Route)) {
            closeSheet()
        }
    }

    // ---------------------------------------------------------------------
    // Карта, геолокация, каскадный Back
    // ---------------------------------------------------------------------

    /**
     * Экран карты стал видимым (ON_RESUME): возобновляем онлайн-опрос, если
     * открыта карточка и поиск не активен.
     */
    fun onScreenStarted() {
        if (!_uiState.value.searchActive) {
            resumePollingForCurrentSheet()
        }
    }

    /** Экран карты ушёл в фон или открылись настройки: онлайн-опросы останавливаем. */
    fun onScreenStopped() {
        stopPollJob?.cancel()
        routePollJob?.cancel()
    }

    fun zoomIn() {
        commandChannel.trySend(MapCommand.ZoomIn)
    }

    fun zoomOut() {
        commandChannel.trySend(MapCommand.ZoomOut)
    }

    private val userPosition = UserPosition()

    fun onUserLocation(fix: DeviceLocation) {
        val point = userPosition.accept(fix) ?: return
        _uiState.update { it.copy(userLocation = point) }
    }

    fun clearLocation() {
        userPosition.clear()
        _uiState.update { it.copy(userLocation = null) }
    }

    fun centerOnUser(): Boolean {
        val command = _uiState.value.userCameraCommand() ?: return false
        return commandChannel.trySend(command).isSuccess
    }

    /**
     * Строгий каскад обработки «Назад»:
     *  1. DatePicker → закрыть.
     *  2. Активный поиск → закрыть.
     *  3. Маршрут, открытый с остановки → вернуться на эту остановку.
     *  4. Маршрут из поиска или остановка → свернуть шторку к карте.
     *  5. Пустая карта → false (система сворачивает приложение).
     */
    fun handleBack(): Boolean {
        val state = _uiState.value
        if (state.datePickerOpen) {
            dismissDatePicker()
            return true
        }
        if (state.searchActive) {
            closeSearch()
            return true
        }
        return when (val sheet = state.sheet) {
            SheetMode.None -> false
            is SheetMode.Place, is SheetMode.Stop -> {
                closeSheet()
                true
            }
            is SheetMode.Route -> {
                val origin = sheet.originStop
                if (origin != null) {
                    openStop(stopId = origin.stopId, flyTo = true)
                } else {
                    closeSheet()
                }
                true
            }
        }
    }

    // ---------------------------------------------------------------------
    // Внутренние помощники
    // ---------------------------------------------------------------------

    private fun startRoutePolling(routeId: Int, direction: Int) {
        routePollJob?.cancel()
        routePollJob = viewModelScope.launch {
            combine(liveRepository.observeRouteLive(routeId, direction),
                liveRepository.scheduled(routeId, direction)) { feed, scheduled ->
                val data = (feed as? LiveFeed.Online)?.value
                val vehicles = ScheduledVehicles.select(data?.coordinates.orEmpty(), scheduled)
                feed to vehicles
            }.collect { (feed, vehicles) ->
                _uiState.update { state ->
                    val card = state.routeCard
                    val mode = state.sheet as? SheetMode.Route
                    if (card != null && mode != null &&
                        card.routeId == routeId && card.direction == direction &&
                        mode.routeId == routeId && mode.direction == direction
                    ) {
                        state.copy(routeCard = card.copy(live = feed, vehicles = vehicles))
                    } else {
                        state
                    }
                }
            }
        }
    }

    private fun cancelCardJobs() {
        stopLoadJob?.cancel()
        stopPollJob?.cancel()
        routeOpenJob?.cancel()
        routeLoadJob?.cancel()
        routeSwitchJob?.cancel()
        routePollJob?.cancel()
        routeRefreshJob?.cancel()
        scheduleJob?.cancel()
    }

    private fun closeSearchInternal() {
        searchJob?.cancel()
        _uiState.update { state ->
            state.copy(
                searchActive = false,
                query = "",
                searchRoutes = emptyList(),
                searchStops = emptyList(),
                searchLoading = false,
            )
        }
    }

    private fun resolveSelection(
        preferred: RouteStopSelection?,
        originStopId: Int?,
        stops: List<RouteStopWithStop>,
    ): RouteStopWithStop? {
        if (stops.isEmpty()) return null
        preferred?.let { selection ->
            stops.firstOrNull { stop ->
                stop.stopId == selection.stopId && stop.stopIndex == selection.stopIndex && stop.isPrimary == selection.isPrimary
            }?.let { return it }
        }
        originStopId?.let { originId ->
            (stops.firstOrNull { it.stopId == originId && it.isPrimary } ?: stops.firstOrNull { it.stopId == originId })
                ?.let { return it }
        }
        preferred?.let { selection ->
            (stops.firstOrNull { it.stopId == selection.stopId && it.isPrimary } ?: stops.firstOrNull { it.stopId == selection.stopId })
                ?.let { return it }
        }
        return stops.firstOrNull { it.isPrimary } ?: stops.first()
    }

    private fun pickDefaultSelection(stops: List<RouteStopWithStop>): RouteStopSelection? =
        (stops.firstOrNull { it.isPrimary } ?: stops.firstOrNull())?.toSelection()

    private fun scheduleKey(routeId: Int, direction: Int, stop: RouteStopWithStop): ScheduleEntryKey =
        ScheduleEntryKey(
            routeId = routeId,
            direction = direction,
            stopIndex = stop.stopIndex,
            stopId = stop.stopId,
            isPrimary = stop.isPrimary,
        )

    private fun RouteStopWithStop.toSelection(): RouteStopSelection =
        RouteStopSelection(stopId = stopId, stopIndex = stopIndex, isPrimary = isPrimary)

    companion object {
        private const val SEARCH_DEBOUNCE_MS: Long = 140L
        private const val SEARCH_STOPS_LIMIT: Int = 30
        private const val SEARCH_ROUTES_LIMIT: Int = 20

        private const val STOP_FOCUS_ZOOM: Double = 15.6

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                MapViewModel(
                    repository = container.transitRepository,
                    liveRepository = container.liveTransitRepository,
                    networkMonitor = container.networkMonitor,
                    routeRefreshService = container.routeRefreshService,
                    manualSyncWork = container.manualSyncWork,
                    periodicSyncWork = container.periodicSyncWork,
                    onSyncRequested = container::syncNow,
                )
            }
        }
    }
}

/** Снимок состояния фоновой синхронизации для главного экрана. */
private data class MapSyncSnapshot(
    val stopCount: Int,
    val syncState: SyncUiState,
    val isOnline: Boolean,
)
