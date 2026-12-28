package ru.tyumen.way.ui.map

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.RectF
import android.util.Log
import android.view.animation.LinearInterpolator
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import com.google.gson.JsonObject
import java.util.ArrayDeque
import kotlin.math.hypot
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.tile.TileOperation
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import ru.tyumen.way.data.local.RouteType
import ru.tyumen.way.data.local.StopEntity
import ru.tyumen.way.data.map.CityStyle
import ru.tyumen.way.data.map.OfflineTileCacheManager
import ru.tyumen.way.domain.GeoPoint
import ru.tyumen.way.domain.RouteGeo
import ru.tyumen.way.domain.live.LiveVehicle

/**
 * Управляет картой MapLibre: стилем, остановками и местами, ниткой
 * маршрута, маркерами остановок маршрута, онлайн-экипажами и геолокацией.
 *
 * Все методы вызываются на главном потоке (Compose / lifecycle / колбэки MapLibre).
 */
class TransitMapController(
    context: Context,
    initialColors: ColorScheme,
    private val initialCamera: CameraPosition?,
    private val onCameraMoveStarted: () -> Unit,
    private val onCameraIdle: (CameraPosition) -> Unit,
    private val onPlaceClick: (TyumenPlace) -> Unit,
    private val onStopClick: (Int) -> Unit,
    private val onRouteStopClick: (stopId: Int, stopIndex: Int, isPrimary: Boolean) -> Unit,
) {
    private val appContext: Context = context.applicationContext
    private val density: Float = appContext.resources.displayMetrics.density

    private var mapView: MapView? = null
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var detached: Boolean = false
    private var styleApplied: Boolean = false

    private var topInset = 0f
    private var bottomInset = 0f
    private var displayedUser: UserLocation? = null
    private var userAnimator: ValueAnimator? = null
    private var overviewVisible = true
    private var reportedCity = false
    private var moving = false

    private fun showOverview(target: Style, visible: Boolean) {
        if (overviewVisible == visible) return
        overviewVisible = visible
        val visibility = if (visible) Property.VISIBLE else Property.NONE
        for (id in CityStyle.layers) {
            setLayerVisibility(target, "${CityStyle.PREVIEW}-$id", visibility)
        }
    }

    private val refreshOverview = Runnable {
        val target = style ?: return@Runnable
        val libre = map ?: return@Runnable
        if (detached) return@Runnable
        // Проверяем фактическую отрисовку, а не только HTTP 200 или загрузку стиля.
        val w = libre.width
        val h = libre.height
        val center = RectF(w * .3f, h * .3f, w * .7f, h * .7f)
        if (overviewVisible && libre.queryRenderedFeatures(
                center, "overview-streets", "overview-avenues", "overview-blocks", "overview-water",
            ).isNotEmpty()
        ) {
            Log.i("TyumenMap", "Rendered overview features z=${libre.cameraPosition.zoom}")
        }
        val visible = libre.queryRenderedFeatures(
            center,
            "streets", "avenues", "blocks", "water", "woodland", "buildings",
            "backup-streets", "backup-avenues", "backup-buildings", "backup-water",
        ).isEmpty()
        if (!visible && !reportedCity) {
            reportedCity = true
            Log.i("TyumenMap", "Rendered city features")
        }
        // Отдельный сетевой тайл в центре не гарантирует покрытия всего обзора.
        showOverview(target, libre.cameraPosition.zoom < 13.0 || moving || visible)
    }

    private fun scheduleOverviewCheck() {
        mapView?.removeCallbacks(refreshOverview)
        mapView?.postDelayed(refreshOverview, 180L)
    }

    private val tileListener = MapView.OnTileActionListener { op, _, _, _, _, _, source ->
        if ((source == CityStyle.SOURCE || source == CityStyle.PREVIEW) && !detached) {
            if (op == TileOperation.EndParse || op == TileOperation.Error) scheduleOverviewCheck()
        }
    }
    private val loadError = MapView.OnDidFailLoadingMapListener { error ->
        Log.w("TyumenMap", "MapLibre: $error")
    }
    private var sheetPeekHeightPx: Float = 0f

    private val pendingCommands = ArrayDeque<MapCommand>()
    private var pendingState: MapRenderState? = null

    private var lastAppliedStops: List<StopEntity>? = null
    private var lastAppliedRoute: MapRouteRender? = null
    private var lastAppliedHighlight: GeoPoint? = null
    private var lastTrip: TripDrawing? = null
    private var lastAppliedVehicles: List<LiveVehicle>? = null
    private var lastAppliedUser: UserLocation? = null
    private var lastBaseStopsVisibility: String? = null

    private var colors = initialColors
    private val symbols = MapSymbols(density)
    private val labelIds = mutableSetOf<String>()
    private val missingImage = MapView.OnStyleImageMissingListener { id ->
        style?.let { registerLabel(it, id) }
    }
    private var displayedVehicles = emptyList<LiveVehicle>()
    private var vehicleAnimator: ValueAnimator? = null

    /** Привязывает контроллер к MapView и запускает асинхронную инициализацию карты. */
    fun attach(view: MapView) {
        if (detached) return
        mapView = view
        view.addOnTileActionListener(tileListener)
        view.addOnDidFailLoadingMapListener(loadError)
        view.addOnStyleImageMissingListener(missingImage)
        view.getMapAsync { libreMap ->
            if (!detached) onMapReady(libreMap)
        }
    }

    fun setInsets(top: Float, bottom: Float, sheet: Float) {
        topInset = top
        bottomInset = bottom
        sheetPeekHeightPx = sheet
        updateAttribution()
    }

    private fun updateAttribution() {
        val bottom = (maxOf(sheetPeekHeightPx, bottomInset + MAP_DOCK_HEIGHT_DP * density) + 6 * density).toInt()
        map?.uiSettings?.apply {
            if (attributionMarginBottom == bottom) return
            setLogoMargins(logoMarginLeft, 0, logoMarginRight, bottom)
            setAttributionMargins(attributionMarginLeft, 0, attributionMarginRight, bottom)
        }
    }

    private fun bottomPadding(dp: Float): Float = when {
        dp <= 0f -> bottomInset + MAP_DOCK_HEIGHT_DP * density
        sheetPeekHeightPx > 0f -> sheetPeekHeightPx
        else -> dp * density + bottomInset
    }

    /** Отвязывает контроллер (вызывается при уничтожении MapView). */
    fun detach() {
        detached = true
        userAnimator?.cancel()
        mapView?.removeOnTileActionListener(tileListener)
        mapView?.removeOnDidFailLoadingMapListener(loadError)
        mapView?.removeCallbacks(refreshOverview)
        vehicleAnimator?.cancel()
        vehicleAnimator = null
        mapView?.removeOnStyleImageMissingListener(missingImage)
        pendingCommands.clear()
        pendingState = null
        style = null
        styleApplied = false
        map = null
        mapView = null
    }

    private fun onMapReady(libreMap: MapLibreMap) {
        map = libreMap
        libreMap.uiSettings.isCompassEnabled = false
        libreMap.uiSettings.isLogoEnabled = false
        libreMap.uiSettings.isAttributionEnabled = true
        libreMap.uiSettings.isRotateGesturesEnabled = true
        libreMap.uiSettings.isTiltGesturesEnabled = false
        libreMap.uiSettings.isZoomGesturesEnabled = true
        libreMap.uiSettings.isScrollGesturesEnabled = true
        libreMap.uiSettings.isDoubleTapGesturesEnabled = true
        libreMap.uiSettings.isQuickZoomGesturesEnabled = true
        libreMap.setMinZoomPreference(MIN_ZOOM)
        libreMap.setMaxZoomPreference(MAX_ZOOM)
        libreMap.setTileCacheEnabled(true)
        libreMap.setPrefetchZoomDelta(PREFETCH_ZOOM_DELTA)
        libreMap.cameraPosition = initialCamera ?: CameraPosition.Builder()
            .target(LatLng(TYUMEN_CENTER_LAT, TYUMEN_CENTER_LON))
            .zoom(INITIAL_ZOOM)
            .build()

        updateAttribution()
        libreMap.addOnCameraMoveStartedListener {
            if (!detached) {
                moving = true
                style?.let { showOverview(it, true) }
                onCameraMoveStarted()
            }
        }
        libreMap.addOnCameraIdleListener {
            if (!detached) {
                moving = false
                scheduleOverviewCheck()
                onCameraIdle(libreMap.cameraPosition)
            }
        }
        libreMap.addOnMapClickListener { latLng -> handleMapClick(latLng) }

        val json = appContext.assets.open(OfflineTileCacheManager.STYLE_ASSET)
            .bufferedReader().use { it.readText() }
        val builder = Style.Builder().fromJson(CityStyle.withOverview(json))

        libreMap.setStyle(builder) { loadedStyle ->
            if (!detached && style == null) {
                onStyleLoaded(loadedStyle)
            }
        }

        drainPendingCommands()
    }

    private fun onStyleLoaded(loadedStyle: Style) {
        style = loadedStyle
        createSourcesAndLayers(loadedStyle)
        applyColors(loadedStyle)
        styleApplied = true
        scheduleOverviewCheck()
        pendingState?.let { state ->
            pendingState = null
            applyState(state)
        }
    }

    private fun zoomCurve(vararg values: Pair<Float, Float>): Expression = Expression.interpolate(
        Expression.linear(), Expression.zoom(),
        *values.map { (zoom, value) -> Expression.stop(zoom, value) }.toTypedArray(),
    )

    fun updateColors(scheme: ColorScheme) {
        if (colors === scheme) return
        colors = scheme
        style?.let { target ->
            applyColors(target)
            labelIds.forEach { registerLabel(target, it) }
        }
    }

    private fun registerLabel(target: Style, id: String) {
        val (prefix, ink) = when {
            id.startsWith(BUS_PREFIX) -> BUS_PREFIX to colors.onPrimary
            id.startsWith(MINI_PREFIX) -> MINI_PREFIX to colors.onTertiary
            else -> return
        }
        target.addImage(id, symbols.label(id.removePrefix(prefix), ink.toArgb()))
        labelIds.add(id)
    }

    private fun applyColors(target: Style) {
        val primary = colors.primary.toArgb()
        val tertiary = colors.tertiary.toArgb()
        val surface = colors.surface.toArgb()
        val palette = MapPalette(colors)
        palette.applyTo(target)
        target.addImage(IMAGE_STOP, symbols.stop(primary, colors.onPrimary.toArgb(), surface))
        target.addImage(IMAGE_PLACE, symbols.sparkle(tertiary, colors.onTertiary.toArgb(), surface))
        target.getLayerAs<SymbolLayer>(LAYER_STOP_ICONS)?.setProperties(
            PropertyFactory.textColor(palette.ink), PropertyFactory.textHaloColor(palette.ground),
        )
        target.getLayerAs<SymbolLayer>("trip-labels")?.setProperties(
            PropertyFactory.textColor(primary), PropertyFactory.textHaloColor(surface),
        )
        target.addImage(IMAGE_VEHICLE_BUS, symbols.vehicle(primary, surface))
        target.addImage(IMAGE_VEHICLE_MINIBUS, symbols.vehicle(tertiary, surface))
        fun circle(id: String, fill: Int, stroke: Int) {
            target.getLayerAs<CircleLayer>(id)?.setProperties(
                PropertyFactory.circleColor(fill), PropertyFactory.circleStrokeColor(stroke),
            )
        }
        circle(LAYER_STOPS, palette.dot, surface)
        circle(LAYER_HIGHLIGHT, colors.secondaryContainer.toArgb(), colors.onSecondaryContainer.toArgb())
        circle(LAYER_USER_LOCATION, 0xFF2478F5.toInt(), surface)
        val accent = if (lastAppliedRoute?.routeType == RouteType.MINIBUS) tertiary else primary
        target.getLayerAs<CircleLayer>(LAYER_ROUTE_STOPS)?.setProperties(PropertyFactory.circleColor(surface))
        target.getLayerAs<LineLayer>(LAYER_ROUTE_CASING)?.setProperties(PropertyFactory.lineColor(surface))
        setRouteAccent(target, accent)
    }

    private fun setRouteAccent(target: Style, accent: Int) {
        for (id in listOf(LAYER_ROUTE_LINE, LAYER_ROUTE_SECONDARY)) {
            target.getLayerAs<LineLayer>(id)?.setProperties(PropertyFactory.lineColor(accent))
        }
        target.getLayerAs<CircleLayer>(LAYER_ROUTE_STOPS)?.setProperties(PropertyFactory.circleStrokeColor(accent))
    }

    private fun createSourcesAndLayers(targetStyle: Style) {
        val empty = emptyFeatureCollection()

        targetStyle.addSource(GeoJsonSource(SOURCE_STOPS, empty))
        val places = TyumenPlace.entries.map { place ->
            Feature.fromGeometry(Point.fromLngLat(place.lon, place.lat)).apply {
                addStringProperty(PROP_PLACE, place.name)
            }
        }
        targetStyle.addSource(GeoJsonSource(SOURCE_PLACES, FeatureCollection.fromFeatures(places)))
        targetStyle.addSource(GeoJsonSource(SOURCE_ROUTE_PRIMARY, empty))
        targetStyle.addSource(GeoJsonSource(SOURCE_ROUTE_SECONDARY, empty))
        targetStyle.addSource(GeoJsonSource(SOURCE_ROUTE_STOPS, empty))
        targetStyle.addSource(GeoJsonSource(SOURCE_HIGHLIGHT, empty))
        targetStyle.addSource(GeoJsonSource(SOURCE_VEHICLES, empty))
        targetStyle.addSource(GeoJsonSource(SOURCE_USER_LOCATION, empty))

        // Нитка маршрута: пунктирная дополнительная трасса, контрастная обводка, цветная линия.
        targetStyle.addLayer(
            LineLayer(LAYER_ROUTE_SECONDARY, SOURCE_ROUTE_SECONDARY).withProperties(
                PropertyFactory.lineWidth(zoomCurve(10f to 2f, 17f to 4f)),
                PropertyFactory.lineOpacity(0.56f),
                PropertyFactory.lineDasharray(arrayOf(2.0f, 2.0f)),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        targetStyle.addLayer(
            LineLayer(LAYER_ROUTE_CASING, SOURCE_ROUTE_PRIMARY).withProperties(
                PropertyFactory.lineWidth(zoomCurve(10f to 7f, 14f to 10f, 17f to 13f)),
                PropertyFactory.lineOpacity(0.96f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        targetStyle.addLayer(
            LineLayer(LAYER_ROUTE_LINE, SOURCE_ROUTE_PRIMARY).withProperties(
                PropertyFactory.lineWidth(zoomCurve(10f to 3.5f, 14f to 6f, 17f to 8f)),
                PropertyFactory.lineOpacity(1.0f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )

        // Транспорт рисуется выше и получает приоритет при размещении символов.
        targetStyle.addLayer(
            SymbolLayer(LAYER_PLACES, SOURCE_PLACES).withProperties(
                PropertyFactory.iconImage(IMAGE_PLACE),
                PropertyFactory.iconOpacity(zoomCurve(TyumenPlace.MIN_ZOOM to 0f, 14.1f to 1f)),
                PropertyFactory.iconSize(zoomCurve(TyumenPlace.MIN_ZOOM to 0.68f, 15f to 1f)),
                PropertyFactory.iconAllowOverlap(false),
                PropertyFactory.iconIgnorePlacement(false),
                PropertyFactory.iconPadding(4f),
            ).apply { minZoom = TyumenPlace.MIN_ZOOM },
        )

        // Маленькая точка остаётся под значком, в том числе при коллизии двух подписей.
        val opacity = zoomCurve(14f to 0f, 14.2f to 1f, 15.5f to 0.75f)
        targetStyle.addLayer(
            CircleLayer(LAYER_STOPS, SOURCE_STOPS).withProperties(
                PropertyFactory.circleRadius(zoomCurve(9.5f to 1f, 12f to 1.8f, 14f to 3f, 15.5f to 2.5f)),
                PropertyFactory.circleOpacity(opacity),
                PropertyFactory.circleStrokeOpacity(opacity),
                PropertyFactory.circleStrokeWidth(zoomCurve(10f to 0.55f, 14f to 1.15f)),
            ).apply { minZoom = 14f },
        )
        targetStyle.addLayer(
            SymbolLayer(LAYER_STOP_ICONS, SOURCE_STOPS).withProperties(
                PropertyFactory.iconImage(IMAGE_STOP),
                PropertyFactory.iconSize(zoomCurve(12.5f to 0.42f, 15.5f to 0.94f, 17f to 1.08f)),
                PropertyFactory.iconOpacity(zoomCurve(12.5f to 0f, 13f to 0.85f, 14f to 1f, 14.2f to 0f)),
                PropertyFactory.iconAllowOverlap(false),
                PropertyFactory.iconPadding(zoomCurve(12.5f to 18f, 14.2f to 1f)),
                PropertyFactory.textField(Expression.get(PROP_NAME)),
                PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
                PropertyFactory.textSize(zoomCurve(15f to 11f, 17f to 13f)),
                PropertyFactory.textOpacity(zoomCurve(15f to 0f, 15.8f to 1f)),
                PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                PropertyFactory.textOffset(arrayOf(0f, 1.14f)),
                PropertyFactory.textMaxWidth(11f),
                PropertyFactory.textHaloWidth(1.5f),
                PropertyFactory.textOptional(true),
                PropertyFactory.textAllowOverlap(false),
            ).apply { minZoom = 12.5f },
        )

        // At close range labels can collide, the underlying pictograms must not.
        targetStyle.addLayer(
            SymbolLayer("stop-icons-close", SOURCE_STOPS).withProperties(
                PropertyFactory.iconImage(IMAGE_STOP),
                PropertyFactory.iconSize(zoomCurve(12.5f to 0.42f, 15.5f to 0.94f, 17f to 1.08f)),
                PropertyFactory.iconOpacity(zoomCurve(14f to 0f, 14.2f to 1f)),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
            ).apply { minZoom = 14f },
        )

        // Остановки активного маршрута.
        targetStyle.addLayer(
            CircleLayer(LAYER_ROUTE_STOPS, SOURCE_ROUTE_STOPS).withProperties(
                PropertyFactory.circleRadius(6.0f),
                PropertyFactory.circleStrokeWidth(2.5f),
                PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP),
            ),
        )

        targetStyle.addLayer(
            SymbolLayer("trip-labels", SOURCE_ROUTE_STOPS).withProperties(
                PropertyFactory.textField(Expression.get("tripLabel")),
                PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
                PropertyFactory.textSize(15f),
                PropertyFactory.textHaloWidth(2.5f),
                PropertyFactory.textOffset(arrayOf(0f, -1.4f)),
                PropertyFactory.textAllowOverlap(true),
            ).withFilter(Expression.has("tripLabel")),
        )

        // Подсвеченная остановка (выбранная в карточке остановки или маршрута).
        targetStyle.addLayer(
            CircleLayer(LAYER_HIGHLIGHT, SOURCE_HIGHLIGHT).withProperties(
                PropertyFactory.circleOpacity(0.96f),
                PropertyFactory.circleRadius(11.0f),
                PropertyFactory.circleStrokeWidth(3.5f),
                PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP),
            ),
        )

        val vehicleScale = zoomCurve(10f to 0.78f, 14f to 0.94f, 17f to 1.12f)
        // Онлайн-экипажи: автобусы и минибусы, поворот по азимуту движения.
        targetStyle.addLayer(
            SymbolLayer(LAYER_VEHICLES_BUS, SOURCE_VEHICLES)
                .withFilter(Expression.eq(Expression.get(PROP_TYPE), RouteType.BUS.name))
                .withProperties(
                    PropertyFactory.iconImage(IMAGE_VEHICLE_BUS),
                    PropertyFactory.iconRotate(Expression.get(PROP_BEARING)),
                    PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                    PropertyFactory.iconKeepUpright(false),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(false),
                    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_CENTER),
                    PropertyFactory.iconSize(vehicleScale),
                ),
        )
        targetStyle.addLayer(
            SymbolLayer(LAYER_VEHICLES_MINIBUS, SOURCE_VEHICLES)
                .withFilter(Expression.eq(Expression.get(PROP_TYPE), RouteType.MINIBUS.name))
                .withProperties(
                    PropertyFactory.iconImage(IMAGE_VEHICLE_MINIBUS),
                    PropertyFactory.iconRotate(Expression.get(PROP_BEARING)),
                    PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                    PropertyFactory.iconKeepUpright(false),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(false),
                    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_CENTER),
                    PropertyFactory.iconSize(vehicleScale),
                ),
        )

        targetStyle.addLayer(
            SymbolLayer(LAYER_VEHICLE_NUMBERS, SOURCE_VEHICLES).withProperties(
                PropertyFactory.iconImage(Expression.get(PROP_BADGE)),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(false),
                PropertyFactory.iconSize(vehicleScale),
            ),
        )

        // Точка «Моё местоположение».
        targetStyle.addLayer(
            CircleLayer(LAYER_USER_LOCATION, SOURCE_USER_LOCATION).withProperties(
                PropertyFactory.circleRadius(7.0f),
                PropertyFactory.circleStrokeWidth(3.5f),
                PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP),
            ),
        )
    }

    /** Применяет снимок слоёв карты. Можно вызывать до загрузки стиля — снимок запомнится. */
    fun applyState(state: MapRenderState) {
        if (detached) return
        if (!styleApplied) {
            pendingState = state
            return
        }
        val targetStyle = style ?: return

        // Базовые остановки.
        if (state.stops !== lastAppliedStops) {
            lastAppliedStops = state.stops
            val stops = buildStopsFeatureCollection(state.stops)
            setSourceGeoJson(targetStyle, SOURCE_STOPS, stops)
        }
        val baseVisibility = if (state.route == null && state.trip == null) Property.VISIBLE else Property.NONE
        if (baseVisibility != lastBaseStopsVisibility) {
            lastBaseStopsVisibility = baseVisibility
            setLayerVisibility(targetStyle, LAYER_STOP_ICONS, baseVisibility)
            setLayerVisibility(targetStyle, "stop-icons-close", baseVisibility)
            setLayerVisibility(targetStyle, LAYER_STOPS, baseVisibility)
        }

        // Нитка и остановки активного маршрута.
        if (state.trip != lastTrip || state.route != lastAppliedRoute) {
            lastTrip = state.trip
            lastAppliedRoute = state.route
            applyRoute(targetStyle, state.route)
            state.trip?.let { trip ->
                setRouteAccent(targetStyle, colors.primary.toArgb())
                setSourceGeoJson(targetStyle, SOURCE_ROUTE_PRIMARY, buildLinesFeatureCollection(trip.lines))
                setSourceGeoJson(targetStyle, SOURCE_ROUTE_SECONDARY, buildLinesFeatureCollection(trip.walks))
                setSourceGeoJson(targetStyle, SOURCE_ROUTE_STOPS, FeatureCollection.fromFeatures(
                    trip.pins.map { point ->
                        val label = when (point) {
                            trip.walks.first().first() -> "А"
                            trip.walks.last().last() -> "Б"
                            else -> trip.walks.drop(1).dropLast(1).indexOfFirst { it.last() == point }
                                .takeIf { it >= 0 }?.let { "Пересадка ${it + 1}" }
                        }
                        Feature.fromGeometry(Point.fromLngLat(point.lon, point.lat), JsonObject().apply {
                            if (label != null) addProperty("tripLabel", label)
                        })
                    },
                ))
            }
        }

        // Выбранная / подсвеченная остановка.
        if (state.highlightedStop != lastAppliedHighlight) {
            lastAppliedHighlight = state.highlightedStop
            setSourceGeoJson(targetStyle, SOURCE_HIGHLIGHT, buildHighlightFeatureCollection(state.highlightedStop))
        }

        // Онлайн-экипажи.
        if (state.vehicles != lastAppliedVehicles) {
            lastAppliedVehicles = state.vehicles
            animateVehicles(targetStyle, state.vehicles)
        }

        // Геолокация пользователя.
        if (state.userLocation != lastAppliedUser) {
            lastAppliedUser = state.userLocation
            animateUser(targetStyle, state.userLocation)
        }
    }

    private fun animateUser(target: Style, next: UserLocation?) {
        userAnimator?.cancel()
        val from = displayedUser
        fun draw(point: UserLocation?) {
            displayedUser = point
            setSourceGeoJson(target, SOURCE_USER_LOCATION, buildUserFeatureCollection(point))
        }
        // Первый фикс и большие скачки после чтения кэша показываем сразу.
        if (from == null || next == null || !ValueAnimator.areAnimatorsEnabled() ||
            (from.lat == next.lat && from.lon == next.lon) ||
            hypot(next.lat - from.lat, next.lon - from.lon) > 0.003
        ) {
            draw(next)
            return
        }
        userAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 850L
            interpolator = LinearInterpolator()
            var last = -32L
            addUpdateListener {
                val f = it.animatedFraction
                if (f < 1f && it.currentPlayTime - last < 32L) return@addUpdateListener
                last = it.currentPlayTime
                draw(next.copy(lat = from.lat + (next.lat - from.lat) * f, lon = from.lon + (next.lon - from.lon) * f))
            }
            start()
        }
    }

    private fun animateVehicles(targetStyle: Style, vehicles: List<LiveVehicle>) {
        vehicleAnimator?.cancel()
        vehicleAnimator = null
        val motion = VehicleMotion(displayedVehicles, vehicles)
        fun draw(frame: List<LiveVehicle>) {
            displayedVehicles = frame
            setSourceGeoJson(targetStyle, SOURCE_VEHICLES, buildVehiclesFeatureCollection(frame))
        }
        if (!motion.hasMovement || !ValueAnimator.areAnimatorsEnabled()) {
            draw(vehicles)
            return
        }
        var lastFrameMs = -32L
        vehicleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 9_800L
            interpolator = LinearInterpolator()
            addUpdateListener { animator ->
                // Пересобираем только небольшой GeoJSON транспорта, не чаще 30 раз/с.
                val fraction = animator.animatedFraction
                if (fraction < 1f && animator.currentPlayTime - lastFrameMs < 32L) return@addUpdateListener
                lastFrameMs = animator.currentPlayTime
                draw(motion.frame(fraction))
            }
            start()
        }
    }

    private fun applyRoute(targetStyle: Style, route: MapRouteRender?) {
        if (route == null) {
            setSourceGeoJson(targetStyle, SOURCE_ROUTE_PRIMARY, emptyFeatureCollection())
            setSourceGeoJson(targetStyle, SOURCE_ROUTE_SECONDARY, emptyFeatureCollection())
            setSourceGeoJson(targetStyle, SOURCE_ROUTE_STOPS, emptyFeatureCollection())
            return
        }
        val accent = if (route.routeType == RouteType.MINIBUS) colors.tertiary else colors.primary
        setRouteAccent(targetStyle, accent.toArgb())

        val primaryLines = RouteGeo.mergeSegments(route.primaryGeometry)
        val secondaryLines = RouteGeo.mergeSegments(route.secondaryGeometry)
        setSourceGeoJson(targetStyle, SOURCE_ROUTE_PRIMARY, buildLinesFeatureCollection(primaryLines))
        setSourceGeoJson(targetStyle, SOURCE_ROUTE_SECONDARY, buildLinesFeatureCollection(secondaryLines))

        setSourceGeoJson(targetStyle, SOURCE_ROUTE_STOPS, buildRouteStopsFeatureCollection(route))
    }

    private fun setSourceGeoJson(targetStyle: Style, sourceId: String, collection: FeatureCollection) {
        (targetStyle.getSource(sourceId) as? GeoJsonSource)?.setGeoJson(collection)
    }

    private fun setLayerVisibility(targetStyle: Style, layerId: String, visibility: String) {
        targetStyle.getLayer(layerId)?.setProperties(PropertyFactory.visibility(visibility))
    }

    // ---------------------------------------------------------------------
    // Команды камере
    // ---------------------------------------------------------------------

    fun handleCommand(command: MapCommand) {
        if (detached) return
        val libreMap = map
        if (libreMap == null) {
            pendingCommands.addLast(command)
            return
        }
        executeCommand(libreMap, command)
    }

    private fun drainPendingCommands() {
        val libreMap = map ?: return
        while (pendingCommands.isNotEmpty()) {
            executeCommand(libreMap, pendingCommands.removeFirst())
        }
    }

    private fun executeCommand(libreMap: MapLibreMap, command: MapCommand) {
        when (command) {
            is MapCommand.FlyTo -> flyTo(libreMap, command)
            is MapCommand.FitRoute -> fitRoute(libreMap, command)
            MapCommand.ZoomIn -> libreMap.animateCamera(CameraUpdateFactory.zoomIn(), 250)
            MapCommand.ZoomOut -> libreMap.animateCamera(CameraUpdateFactory.zoomOut(), 250)
        }
    }

    private fun flyTo(libreMap: MapLibreMap, command: MapCommand.FlyTo) {
        val mapHeight = currentMapHeight(libreMap)
        val rawTop = topInset + 16 * density
        val rawBottom = bottomPadding(command.bottomPaddingDp)
        val maxTotal = (mapHeight - MIN_FREE_MAP_HEIGHT_DP * density).coerceAtLeast(0f)
        val total = rawTop + rawBottom
        val scale = if (total > maxTotal && total > 0f) maxTotal / total else 1f
        val topBarHeightPx = rawTop * scale
        val bottomSheetHeightPx = rawBottom * scale
        val padding = doubleArrayOf(0.0, topBarHeightPx.toDouble(), 0.0, bottomSheetHeightPx.toDouble())

        val position = CameraPosition.Builder()
            .target(LatLng(command.lat, command.lon))
            .zoom(command.zoom.coerceIn(MIN_ZOOM, MAX_ZOOM))
            .padding(padding)
            .build()
        libreMap.animateCamera(CameraUpdateFactory.newCameraPosition(position), FLY_DURATION_MS)
    }

    private fun fitRoute(libreMap: MapLibreMap, command: MapCommand.FitRoute) {
        if (command.points.isEmpty()) return
        if (command.points.size == 1) {
            val p = command.points.first()
            flyTo(libreMap, MapCommand.FlyTo(p.lat, p.lon, ROUTE_FIT_SINGLE_ZOOM, command.bottomPaddingDp))
            return
        }
        val builder = LatLngBounds.Builder()
        for (point in command.points) {
            builder.include(LatLng(point.lat, point.lon))
        }
        val bounds = builder.build()

        val mapWidth = currentMapWidth(libreMap)
        val mapHeight = currentMapHeight(libreMap)
        val left = (FIT_SIDE_PADDING_DP * density).coerceAtMost(mapWidth * 0.18f)
        val right = (FIT_RIGHT_PADDING_DP * density).coerceAtMost(mapWidth * 0.31f)

        var top = topInset + 24 * density
        var bottom = bottomPadding(command.bottomPaddingDp)
        val maxVertical = (mapHeight - 32f * density).coerceAtLeast(0f)
        val verticalSum = top + bottom
        if (verticalSum > maxVertical && verticalSum > 0f) {
            val scale = maxVertical / verticalSum
            top *= scale
            bottom *= scale
        }

        libreMap.animateCamera(
            CameraUpdateFactory.newLatLngBounds(
                bounds,
                left.toInt().coerceAtLeast(0),
                top.toInt().coerceAtLeast(0),
                right.toInt().coerceAtLeast(0),
                bottom.toInt().coerceAtLeast(0),
            ),
            FIT_DURATION_MS,
        )
    }

    private fun currentMapHeight(libreMap: MapLibreMap): Float {
        val h = libreMap.height
        return if (h > 0f) h else appContext.resources.displayMetrics.heightPixels.toFloat()
    }

    private fun currentMapWidth(libreMap: MapLibreMap): Float {
        val w = libreMap.width
        return if (w > 0f) w else appContext.resources.displayMetrics.widthPixels.toFloat()
    }

    // ---------------------------------------------------------------------
    // Клики по карте
    // ---------------------------------------------------------------------

    var interceptTap: ((GeoPoint) -> Boolean)? = null

    private fun handleMapClick(latLng: LatLng): Boolean {
        if (interceptTap?.invoke(GeoPoint(latLng.latitude, latLng.longitude)) == true) return true
        val libreMap = map ?: return false
        if (style == null) return false
        val screenPoint = libreMap.projection.toScreenLocation(latLng)
        val radius = TOUCH_RADIUS_DP * density
        val touchRect = RectF(
            screenPoint.x - radius,
            screenPoint.y - radius,
            screenPoint.x + radius,
            screenPoint.y + radius,
        )

        val routeActive = lastAppliedRoute != null
        val stopLayer = if (routeActive) LAYER_ROUTE_STOPS else if (libreMap.cameraPosition.zoom < 14.2) LAYER_STOP_ICONS else LAYER_STOPS
        fun distance(feature: Feature): Float {
            val point = feature.geometry() as? Point ?: return Float.MAX_VALUE
            val px = libreMap.projection.toScreenLocation(LatLng(point.latitude(), point.longitude()))
            return hypot(px.x - screenPoint.x, px.y - screenPoint.y)
        }
        val stop = libreMap.queryRenderedFeatures(touchRect, stopLayer).minByOrNull(::distance)
        if (libreMap.cameraPosition.zoom > TyumenPlace.MIN_ZOOM) {
            val marker = libreMap.queryRenderedFeatures(touchRect, LAYER_PLACES).minByOrNull(::distance)
            if (marker != null && (stop == null || distance(marker) < distance(stop)) &&
                libreMap.queryRenderedFeatures(screenPoint, LAYER_VEHICLES_BUS, LAYER_VEHICLES_MINIBUS).isEmpty()
            ) {
                val id = marker.getStringProperty(PROP_PLACE)
                TyumenPlace.entries.firstOrNull { it.name == id }?.let {
                    onPlaceClick(it)
                    return true
                }
            }
        }
        val stopId = stop?.getNumberProperty(PROP_STOP_ID)?.toInt() ?: return false
        if (routeActive) {
            val index = stop.getNumberProperty(PROP_STOP_INDEX)?.toInt() ?: return false
            onRouteStopClick(stopId, index, stop.getBooleanProperty(PROP_IS_PRIMARY) ?: true)
        } else {
            onStopClick(stopId)
        }
        return true
    }

    // ---------------------------------------------------------------------
    // GeoJSON
    // ---------------------------------------------------------------------

    private fun emptyFeatureCollection(): FeatureCollection =
        FeatureCollection.fromFeatures(emptyList<Feature>())

    private fun buildStopsFeatureCollection(stops: List<StopEntity>): FeatureCollection {
        if (stops.isEmpty()) return emptyFeatureCollection()
        val features = ArrayList<Feature>(stops.size)
        for (stop in stops) {
            val properties = JsonObject().apply {
                addProperty(PROP_STOP_ID, stop.id)
                addProperty(PROP_NAME, stop.name)
            }
            features += Feature.fromGeometry(Point.fromLngLat(stop.lon, stop.lat), properties)
        }
        return FeatureCollection.fromFeatures(features)
    }

    private fun buildLinesFeatureCollection(lines: List<List<GeoPoint>>): FeatureCollection {
        if (lines.isEmpty()) return emptyFeatureCollection()
        val features = ArrayList<Feature>(lines.size)
        for (line in lines) {
            if (line.size < 2) continue
            val points = line.map { point -> Point.fromLngLat(point.lon, point.lat) }
            features += Feature.fromGeometry(LineString.fromLngLats(points))
        }
        return FeatureCollection.fromFeatures(features)
    }

    private fun buildRouteStopsFeatureCollection(route: MapRouteRender): FeatureCollection {
        val stops = route.stops
        if (stops.isEmpty()) return emptyFeatureCollection()
        val features = ArrayList<Feature>(stops.size)
        for (stop in stops) {
            val properties = JsonObject().apply {
                addProperty(PROP_STOP_ID, stop.stopId)
                addProperty(PROP_STOP_INDEX, stop.stopIndex)
                addProperty(PROP_IS_PRIMARY, stop.isPrimary)
                addProperty(PROP_NAME, stop.stopName)
            }
            features += Feature.fromGeometry(Point.fromLngLat(stop.lon, stop.lat), properties)
        }
        return FeatureCollection.fromFeatures(features)
    }

    private fun buildHighlightFeatureCollection(point: GeoPoint?): FeatureCollection {
        if (point == null) return emptyFeatureCollection()
        return FeatureCollection.fromFeatures(
            listOf(Feature.fromGeometry(Point.fromLngLat(point.lon, point.lat))),
        )
    }

    private fun buildVehiclesFeatureCollection(vehicles: List<LiveVehicle>): FeatureCollection {
        if (vehicles.isEmpty()) return emptyFeatureCollection()
        val features = ArrayList<Feature>(vehicles.size)
        for (vehicle in vehicles) {
            val properties = JsonObject().apply {
                val prefix = if (vehicle.routeType == RouteType.MINIBUS) MINI_PREFIX else BUS_PREFIX
                addProperty(PROP_BADGE, prefix + vehicle.routeNumber)
                addProperty(PROP_BEARING, vehicle.azimuth.toDouble())
                addProperty(PROP_TYPE, vehicle.routeType.name)
                addProperty(PROP_CAR_ID, vehicle.carId)
                addProperty(PROP_CAR_NUMBER, vehicle.carNumber)
            }
            features += Feature.fromGeometry(
                Point.fromLngLat(vehicle.lon, vehicle.lat),
                properties,
            )
        }
        return FeatureCollection.fromFeatures(features)
    }

    private fun buildUserFeatureCollection(location: UserLocation?): FeatureCollection {
        if (location == null) return emptyFeatureCollection()
        return FeatureCollection.fromFeatures(
            listOf(Feature.fromGeometry(Point.fromLngLat(location.lon, location.lat))),
        )
    }

    companion object {
        const val TYUMEN_CENTER_LAT: Double = 57.1522
        const val TYUMEN_CENTER_LON: Double = 65.5272
        const val INITIAL_ZOOM: Double = 12.4
        const val MIN_ZOOM: Double = 8.5
        const val MAX_ZOOM: Double = 18.5

        private const val PREFETCH_ZOOM_DELTA: Int = 0
        private const val TOUCH_RADIUS_DP: Float = 22f

        private const val FLY_DURATION_MS: Int = 700
        private const val FIT_DURATION_MS: Int = 800
        private const val ROUTE_FIT_SINGLE_ZOOM: Double = 15.5

        private const val FIT_SIDE_PADDING_DP: Float = 24f
        private const val FIT_RIGHT_PADDING_DP: Float = 98f
        private const val MIN_FREE_MAP_HEIGHT_DP: Float = 120f

        private const val BUS_PREFIX = "tyumen-bus-"
        private const val MINI_PREFIX = "tyumen-mini-"
        private const val PROP_BADGE = "badge"
        private const val LAYER_VEHICLE_NUMBERS = "vehicle-route-numbers"
        private const val SOURCE_PLACES = "tyumen-places"
        private const val LAYER_PLACES = "tyumen-places-markers"
        private const val PROP_PLACE = "place"
        private const val IMAGE_PLACE = "tyumen-sparkle"
        private const val IMAGE_STOP = "tyumen-stop"
        private const val LAYER_STOP_ICONS = "tyumen-stop-icons"
        private const val SOURCE_STOPS = "tyumen-stops-source"
        private const val LAYER_STOPS = "tyumen-stops-points"

        private const val SOURCE_ROUTE_PRIMARY = "active-route-primary-source"
        private const val SOURCE_ROUTE_SECONDARY = "active-route-secondary-source"
        private const val LAYER_ROUTE_SECONDARY = "active-route-secondary-layer"
        private const val LAYER_ROUTE_CASING = "active-route-casing-layer"
        private const val LAYER_ROUTE_LINE = "active-route-line-layer"

        private const val SOURCE_ROUTE_STOPS = "active-route-stops-source"
        private const val LAYER_ROUTE_STOPS = "active-route-stops-layer"

        private const val SOURCE_HIGHLIGHT = "highlighted-stop-source"
        private const val LAYER_HIGHLIGHT = "highlighted-stop-layer"

        private const val SOURCE_VEHICLES = "live-vehicles-source"
        private const val LAYER_VEHICLES_BUS = "live-vehicles-bus-layer"
        private const val LAYER_VEHICLES_MINIBUS = "live-vehicles-minibus-layer"

        private const val SOURCE_USER_LOCATION = "user-location-source"
        private const val LAYER_USER_LOCATION = "user-location-layer"

        private const val IMAGE_VEHICLE_BUS = "vehicle-marker-bus"
        private const val IMAGE_VEHICLE_MINIBUS = "vehicle-marker-minibus"

        private const val PROP_STOP_ID = "stopId"
        private const val PROP_STOP_INDEX = "stopIndex"
        private const val PROP_IS_PRIMARY = "isPrimary"
        private const val PROP_NAME = "name"
        private const val PROP_BEARING = "bearing"
        private const val PROP_TYPE = "type"
        private const val PROP_CAR_ID = "carId"
        private const val PROP_CAR_NUMBER = "carNumber"
    }
}
