package ru.tyumen.way.ui.map

import android.Manifest
import android.os.Build
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.chrisbanes.haze.rememberHazeState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.camera.CameraPosition
import ru.tyumen.way.R
import ru.tyumen.way.di.AppContainer
import ru.tyumen.way.domain.DepartureCalculator
import ru.tyumen.way.domain.GeoPoint
import ru.tyumen.way.domain.SyncUiState

/**
 * Главный экран TyumenWay: карта MapLibre на весь экран, нижний поиск,
 * индикатор сети, кнопки масштаба/геолокации и Material 3 BottomSheetScaffold
 * с карточками остановки и маршрута.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapHomeScreen(
    container: AppContainer,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val viewModel: MapViewModel = viewModel(factory = MapViewModel.factory(container))
    val ui by viewModel.uiState.collectAsStateWithLifecycle()

    val haze = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocalView.current.isHardwareAccelerated) {
        rememberHazeState()
    } else null

    var firstFixJob by remember { mutableStateOf<Job?>(null) }
    // Онлайн-опросы живут только пока экран карты активен (не в фоне и не в настройках).
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onScreenStarted()
                Lifecycle.Event.ON_PAUSE -> viewModel.onScreenStopped()
                Lifecycle.Event.ON_STOP -> firstFixJob?.cancel()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            viewModel.onScreenStarted()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onScreenStopped()
        }
    }

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    // Текущее время (минуты от начала суток) для ближайших рейсов из Room.
    var nowMinutes by remember { mutableIntStateOf(DepartureCalculator.nowMinutes(LocalTime.now())) }
    LaunchedEffect(Unit) {
        while (isActive) {
            nowMinutes = DepartureCalculator.nowMinutes(LocalTime.now())
            val millisToNextMinute = 60_000L - (System.currentTimeMillis() % 60_000L)
            delay(millisToNextMinute.coerceAtLeast(1_000L))
        }
    }

    // Прячем клавиатуру при закрытии поиска (выбор результата или «Назад»).
    LaunchedEffect(ui.searchActive) {
        if (!ui.searchActive) {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }

    val colors = MaterialTheme.colorScheme
    // При возврате из настроек Navigation создаёт новый MapView.
    val camera = rememberSaveable { mutableStateOf<CameraPosition?>(null) }
    val controls = remember(scope) { CameraControls(scope) }
    val controller = remember {
        TransitMapController(
            context = context.applicationContext,
            initialColors = colors,
            initialCamera = camera.value,
            onCameraMoveStarted = {
                firstFixJob?.cancel()
                controls.onMoveStarted()
            },
            onCameraIdle = {
                camera.value = it
                controls.onIdle()
            },
            onPlaceClick = viewModel::openPlace,
            onStopClick = { stopId -> viewModel.openStopFromMap(stopId) },
            onRouteStopClick = { stopId, stopIndex, isPrimary ->
                viewModel.selectRouteStop(
                    RouteStopSelection(stopId = stopId, stopIndex = stopIndex, isPrimary = isPrimary),
                )
            },
        )
    }

    LaunchedEffect(controller, colors) { controller.updateColors(colors) }

    val assets = androidx.compose.ui.platform.LocalContext.current.applicationContext.assets
    val city = remember { CityData(assets) }
    LaunchedEffect(city) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { city.index } }
    var planner by remember { mutableStateOf<TripState?>(null) }
    val drawing = planner?.drawing
    val routeCard = ui.routeCard
    val stopCard = ui.stopCard
    val renderState = remember(
        drawing,
        ui.stops,
        stopCard?.stop,
        routeCard?.routeId,
        routeCard?.direction,
        routeCard?.route,
        routeCard?.primaryGeometry,
        routeCard?.secondaryGeometry,
        routeCard?.primaryStops,
        routeCard?.selectedStop,
        routeCard?.vehicles,
        ui.userLocation,
    ) {
        val highlighted: GeoPoint? = when {
            routeCard?.selectedStop != null -> GeoPoint(
                lat = routeCard.selectedStop.lat,
                lon = routeCard.selectedStop.lon,
            )

            stopCard?.stop != null -> GeoPoint(
                lat = stopCard.stop.lat,
                lon = stopCard.stop.lon,
            )

            else -> null
        }
        val routeRender = if (routeCard != null && routeCard.route != null) {
            MapRouteRender(
                routeId = routeCard.routeId,
                direction = routeCard.direction,
                routeType = routeCard.route.type,
                primaryGeometry = routeCard.primaryGeometry,
                secondaryGeometry = routeCard.secondaryGeometry,
                stops = routeCard.primaryStops,
                selectedStopId = routeCard.selectedStop?.stopId,
                selectedStopIndex = routeCard.selectedStop?.stopIndex,
                selectedStopPrimary = routeCard.selectedStop?.isPrimary,
            )
        } else {
            null
        }
        val vehicles = routeCard?.vehicles.orEmpty()
        MapRenderState(
            trip = drawing,
            stops = ui.stops,
            highlightedStop = highlighted,
            route = routeRender,
            vehicles = vehicles,
            userLocation = ui.userLocation,
        )
    }

    // ---------------------------------------------------------------------
    // Шторка Material 3
    // ---------------------------------------------------------------------
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded),
    )
    val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = sheetState)
    val snackbarHostState = scaffoldState.snackbarHostState

    val place = (ui.sheet as? SheetMode.Place)?.place
    val sheetVisible = ui.sheet != SheetMode.None && place == null && !ui.searchActive
    val sheetKind = ui.sheet::class
    LaunchedEffect(sheetVisible, sheetKind) {
        if (sheetVisible) {
            // Даём BottomSheetScaffold один кадр на пересчёт якорей под новое содержимое.
            withFrameNanos { }
            if (sheetState.currentValue == SheetValue.Hidden) {
                sheetState.partialExpand()
            }
        } else {
            sheetState.hide()
        }
    }

    // Пользователь смахнул шторку вниз до скрытого состояния — закрываем карточку.
    LaunchedEffect(sheetState) {
        var previous = sheetState.currentValue
        snapshotFlow { sheetState.currentValue }.collect { value ->
            if (value == SheetValue.Hidden && previous != SheetValue.Hidden) {
                viewModel.onSheetDismissedByUser()
            }
            previous = value
        }
    }

    val preferredPeek = when (ui.sheet) {
        is SheetMode.Route -> ROUTE_SHEET_PEEK_DP.dp
        is SheetMode.Stop -> STOP_SHEET_PEEK_DP.dp
        SheetMode.None, is SheetMode.Place -> 0.dp
    }
    val windowHeightDp = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp()
    }
    val density = LocalDensity.current
    val navigationInset = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
    val sheetPeekHeight = if (preferredPeek > 0.dp) {
        (preferredPeek + navigationInset).coerceAtMost(windowHeightDp * 0.48f)
    } else 0.dp
    val topInset = WindowInsets.statusBars.getTop(density).toFloat()
    val cover = if (planner != null) 295.dp + navigationInset else if (place != null) PLACE_CARD_HEIGHT_DP.dp + navigationInset else sheetPeekHeight
    SideEffect {
        with(density) { controller.setInsets(topInset, navigationInset.toPx(), cover.toPx()) }
    }
    val controlOffset by animateDpAsState(
        maxOf(cover, MAP_DOCK_HEIGHT_DP.dp + navigationInset) + 10.dp,
        spring(Spring.DampingRatioLowBouncy, 480f), label = "map_controls_offset",
    )
    val sheetMaxHeight = windowHeightDp * 0.88f
    // В Material 3 при равенстве высоты контента и peek исчезает промежуточный
    // якорь. Оставляем ход для свайпа даже во время загрузки короткой карточки.
    val sheetMinHeight = if (sheetPeekHeight > 0.dp) {
        (sheetPeekHeight + 56.dp).coerceAtMost(sheetMaxHeight)
    } else 0.dp
    val sheetShape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)

    // ---------------------------------------------------------------------
    // Каскадный Predictive Back
    // ---------------------------------------------------------------------
    var backProgress by remember { mutableFloatStateOf(0f) }
    val canHandleBack = !ui.initialSyncPending &&
        (ui.datePickerOpen || ui.searchActive || ui.sheet != SheetMode.None)
    PredictiveBackHandler(enabled = canHandleBack) { progressFlow ->
        try {
            progressFlow.collect { event ->
                backProgress = event.progress.coerceIn(0f, 1f)
            }
            backProgress = 0f
            viewModel.handleBack()
        } catch (cancelled: CancellationException) {
            backProgress = 0f
            throw cancelled
        }
    }

    // ---------------------------------------------------------------------
    // Геолокация: разрешение + текущая позиция
    // ---------------------------------------------------------------------
    val locationDisabledMessage = stringResource(R.string.map_location_disabled)
    val locationUnavailableMessage = stringResource(R.string.map_location_unavailable)
    val locationPermissionDeniedMessage = stringResource(R.string.map_location_permission_denied)

    val provider = container.locationProvider
    var permissionRevision by remember { mutableIntStateOf(0) }
    LaunchedEffect(lifecycleOwner, permissionRevision, provider) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (provider.hasLocationPermission()) {
                provider.updates().collect(viewModel::onUserLocation)
            } else {
                viewModel.clearLocation()
            }
        }
    }

    fun requestCurrentLocation() {
        firstFixJob?.cancel()
        if (viewModel.centerOnUser()) return
        firstFixJob = scope.launch {
            // Только на холодном старте без координат ждём первое событие подписки.
            val enabled = provider.isLocationEnabled()
            val found = withTimeoutOrNull(if (enabled) 6_000L else 500L) {
                viewModel.uiState.first { it.userLocation != null }
            }
            if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
            if (found != null) {
                viewModel.centerOnUser()
            } else {
                snackbarHostState.showSnackbar(if (enabled) locationUnavailableMessage else locationDisabledMessage)
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = container.locationProvider.hasLocationPermission() || grants.values.any { it }
        if (granted) {
            permissionRevision++
            requestCurrentLocation()
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(locationPermissionDeniedMessage)
            }
        }
    }

    val onMyLocationClick: () -> Unit = {
        if (container.locationProvider.hasLocationPermission()) {
            requestCurrentLocation()
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }
    }

    // ---------------------------------------------------------------------
    // Разметка: карта + плавающие элементы + шторка
    // ---------------------------------------------------------------------
    CompositionLocalProvider(LocalMapHaze provides haze) {
        Box(Modifier.fillMaxSize()) {
            BottomSheetScaffold(
                modifier = Modifier.fillMaxSize(),
                scaffoldState = scaffoldState,
                sheetPeekHeight = sheetPeekHeight,
                sheetShape = sheetShape,
                sheetContainerColor = Color.Transparent,
                sheetContentColor = MaterialTheme.colorScheme.onSurface,
                sheetTonalElevation = 0.dp,
                sheetShadowElevation = 10.dp,
                sheetSwipeEnabled = sheetVisible,
                sheetDragHandle = null,
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                sheetContent = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = sheetMinHeight, max = sheetMaxHeight)
                            .graphicsLayer {
                                translationY = backProgress * 120.dp.toPx()
                                alpha = 1f - 0.12f * backProgress
                            }
                            .mapGlass(sheetShape, tintAlpha = 0.60f, elevation = 0.dp)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                    ) {
                        if (ui.sheet != SheetMode.None && place == null) {
                            val expanded = sheetState.currentValue == SheetValue.Expanded
                            val toggle: () -> Unit = {
                                scope.launch {
                                    if (expanded) sheetState.partialExpand() else sheetState.expand()
                                }
                            }
                            Box(
                                Modifier.fillMaxWidth().height(48.dp)
                                    .semantics {
                                        val action = {
                                            toggle()
                                            true
                                        }
                                        if (expanded) collapse(action = action) else expand(action = action)
                                        dismiss {
                                            scope.launch { sheetState.hide() }
                                            true
                                        }
                                    }
                                    .clickable(
                                        onClickLabel = stringResource(
                                            if (expanded) R.string.sheet_collapse else R.string.sheet_expand,
                                        ),
                                        onClick = toggle,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                BottomSheetDefaults.DragHandle(width = 48.dp, height = 5.dp)
                            }
                        }
                        AnimatedContent(
                            targetState = ui,
                            contentKey = { it.stopCard?.stopId to it.routeCard?.routeId },
                            transitionSpec = {
                                (fadeIn(tween(180)) + slideInVertically(spring(Spring.DampingRatioLowBouncy, 450f)) { it / 6 } +
                                    scaleIn(spring(Spring.DampingRatioLowBouncy, 420f), initialScale = 0.95f)) togetherWith
                                    fadeOut(tween(110))
                            },
                            label = "map_sheet",
                        ) { page ->
                            when (val sheet = page.sheet) {
                                SheetMode.None, is SheetMode.Place -> Unit

                                is SheetMode.Stop -> {
                                    val card = page.stopCard
                                    if (card != null) {
                                        StopSheetContent(
                                            stopId = sheet.stopId,
                                            card = card,
                                            nowMinutes = nowMinutes,
                                            onClose = viewModel::closeSheet,
                                            onRouteClick = { option ->
                                                viewModel.openRouteFromStop(sheet.stopId, option)
                                            },
                                        )
                                    }
                                }

                                is SheetMode.Route -> {
                                    val card = page.routeCard
                                    if (card != null) {
                                        RouteSheetContent(
                                            card = card,
                                            today = page.today,
                                            nowMinutes = nowMinutes,
                                            onClose = viewModel::closeSheet,
                                            onRefresh = viewModel::refreshRouteNow,
                                            onDirectionSelected = viewModel::selectRouteDirection,
                                            onDateSelected = viewModel::selectDate,
                                            onOpenDatePicker = viewModel::openDatePicker,
                                            onStopSelected = viewModel::selectRouteStop,
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
            ) { _ ->
                Box(modifier = Modifier.fillMaxSize()) {
                    MapCanvas(
                        controller = controller,
                        renderState = renderState,
                        commands = viewModel.commands,
                        modifier = Modifier.fillMaxSize(),
                    )

                    val surface = MaterialTheme.colorScheme.surface
                    Spacer(
                        Modifier.fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(surface, Color.Transparent)))
                            .statusBarsPadding().height(8.dp),
                    )
                    Spacer(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, surface)))
                            .navigationBarsPadding().height(24.dp),
                    )

                    AnimatedContent(
                        targetState = place?.takeUnless { ui.searchActive },
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .navigationBarsPadding()
                            .padding(16.dp)
                            .graphicsLayer { alpha = 1f - backProgress },
                        transitionSpec = {
                            (fadeIn(tween(180)) + slideInVertically(spring(Spring.DampingRatioMediumBouncy, 480f)) { it / 2 } +
                                scaleIn(spring(Spring.DampingRatioLowBouncy, 420f), initialScale = 0.84f)) togetherWith
                                (fadeOut(tween(120)) + scaleOut(targetScale = 0.92f))
                        },
                        label = "place_card",
                    ) { selected ->
                        if (selected != null) {
                            PlaceCard(selected, onClose = viewModel::closeSheet)
                        }
                    }

                    // Затемнение под активным поиском.
                    AnimatedVisibility(
                        visible = ui.searchActive,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.32f))
                                .clickable(onClick = viewModel::closeSearch),
                        )
                    }

                    if (planner != null) {
                        TripPanel(planner!!, ui, controller, container.database.transitDao(), city, onMyLocationClick,
                            { planner = null }, Modifier.align(Alignment.BottomCenter))
                    } else if (ui.sheet == SheetMode.None || ui.searchActive) {
                        MapBottomOverlay(
                            state = ui,
                            onOpenSearch = viewModel::openSearch,
                            onCloseSearch = viewModel::closeSearch,
                            onQueryChange = viewModel::onQueryChange,
                            onStopSelected = viewModel::openStopFromSearch,
                            onPlaceSelected = viewModel::openPlace,
                            city = city,
                            onAddress = { destination ->
                                viewModel.closeSearch()
                                planner = TripState().apply {
                                    b = destination
                                    a = ui.userLocation?.let { Endpoint("Моё местоположение", GeoPoint(it.lat, it.lon)) }
                                }
                                controller.handleCommand(MapCommand.FlyTo(destination.point.lat, destination.point.lon, 17.0, 295f))
                            },
                            onRouteSelected = viewModel::openRouteFromSearch,
                            onOpenSettings = onOpenSettings,
                            onPlan = {
                                planner = TripState().apply {
                                    a = ui.userLocation?.let { Endpoint("Моё местоположение", GeoPoint(it.lat, it.lon)) }
                                }
                            },
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }

                    if (planner == null && !ui.searchActive && ui.sheet == SheetMode.None) {
                        Row(
                            Modifier.align(Alignment.BottomStart)
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                                .navigationBarsPadding().padding(start = 16.dp, bottom = 132.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (!ui.isOnline) NetworkStatusPill(isOnline = false)
                            val sync = ui.syncState as? SyncUiState.Running
                            if (ui.backgroundSyncRunning && sync != null) SyncProgressPill(sync.percent)
                        }
                    }

                    MapSideControls(
                        visible = (planner == null || planner?.picking == true || drawing != null) && controls.visible && !ui.searchActive && sheetState.targetValue != SheetValue.Expanded,
                        onZoomIn = viewModel::zoomIn,
                        onZoomOut = viewModel::zoomOut,
                        onMyLocation = onMyLocationClick,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .imePadding()
                            .padding(bottom = (controlOffset - 22.dp).coerceAtLeast(0.dp)),
                    )
                }
            }

            // Полноэкранная блокирующая карточка первичной загрузки базы.
            AnimatedVisibility(
                visible = ui.initialSyncPending,
                enter = fadeIn(tween(250)),
                exit = fadeOut(tween(350)),
            ) {
                InitialLoadOverlay(
                    isOnline = ui.isOnline,
                    syncState = ui.syncState,
                    onRetry = viewModel::retryInitialSync,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    // ---------------------------------------------------------------------
    // Material 3 DatePickerDialog для выбора произвольной даты расписания
    // ---------------------------------------------------------------------
    if (ui.datePickerOpen) {
        val routeSheet = ui.sheet as? SheetMode.Route
        if (routeSheet != null) {
            TripDatePickerDialog(
                initialDate = routeSheet.date,
                minDate = ui.today,
                maxDate = ui.today.plusDays(MAX_PICKER_DATE_OFFSET_DAYS),
                onDismiss = viewModel::dismissDatePicker,
                onDateSelected = viewModel::selectDate,
            )
        }
    }
}

/** Диалог выбора даты поездки (Material 3 DatePickerDialog). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TripDatePickerDialog(
    initialDate: LocalDate,
    minDate: LocalDate,
    maxDate: LocalDate,
    onDismiss: () -> Unit,
    onDateSelected: (LocalDate) -> Unit,
) {
    val minMillis = remember(minDate) { minDate.toUtcMillis() }
    val maxMillis = remember(maxDate) { maxDate.toUtcMillis() }
    val selectableDates = remember(minMillis, maxMillis, minDate, maxDate) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                utcTimeMillis in minMillis..maxMillis

            override fun isSelectableYear(year: Int): Boolean =
                year in minDate.year..maxDate.year
        }
    }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = remember(initialDate) { initialDate.toUtcMillis() },
        initialDisplayedMonthMillis = remember(initialDate) { initialDate.toUtcMillis() },
        selectableDates = selectableDates,
    )

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val selected = state.selectedDateMillis
                    if (selected != null) {
                        onDateSelected(selected.toLocalDateFromUtcMillis())
                    } else {
                        onDismiss()
                    }
                },
            ) {
                Text(text = stringResource(R.string.route_date_picker_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.route_date_picker_dismiss))
            }
        },
    ) {
        DatePicker(
            state = state,
            title = {
                Text(
                    text = stringResource(R.string.route_date_picker_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 24.dp, top = 16.dp),
                )
            },
            showModeToggle = true,
        )
    }
}

private fun LocalDate.toUtcMillis(): Long =
    atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.toLocalDateFromUtcMillis(): LocalDate =
    Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

private const val MAX_PICKER_DATE_OFFSET_DAYS: Long = 180L
