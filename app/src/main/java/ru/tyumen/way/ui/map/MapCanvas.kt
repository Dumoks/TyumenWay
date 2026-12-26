package ru.tyumen.way.ui.map

import android.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.flow.Flow
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView

/**
 * Composable-обёртка над MapLibre MapView.
 *
 * Аккуратно пробрасывает жизненный цикл Activity во View (onCreate/onStart/onResume/
 * onPause/onStop/onDestroy), применяет снимки слоёв и выполняет команды камере.
 */
@Composable
fun MapCanvas(
    controller: TransitMapController,
    renderState: MapRenderState,
    commands: Flow<MapCommand>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val haze = LocalMapHaze.current
    val mapView = remember {
        // SurfaceView рисует в отдельном окне. TextureView попадает в слой Compose
        // вместе с маркерами, без копирования кадров через Bitmap / PixelCopy.
        val options = MapLibreMapOptions.createFromAttributes(context)
            .textureMode(haze != null)
            .foregroundLoadColor(Color.TRANSPARENT)
        MapView(context, options).also { view -> view.onCreate(null) }
    }

    DisposableEffect(lifecycleOwner, mapView, controller) {
        val lifecycle = lifecycleOwner.lifecycle
        var started = false
        var resumed = false
        var destroyed = false

        fun doStart() {
            if (!started && !destroyed) {
                started = true
                mapView.onStart()
            }
        }

        fun doResume() {
            doStart()
            if (!resumed && !destroyed) {
                resumed = true
                mapView.onResume()
            }
        }

        fun doPause() {
            if (resumed && !destroyed) {
                resumed = false
                mapView.onPause()
            }
        }

        fun doStop() {
            doPause()
            if (started && !destroyed) {
                started = false
                mapView.onStop()
            }
        }

        fun doDestroy() {
            if (!destroyed) {
                doPause()
                doStop()
                destroyed = true
                controller.detach()
                mapView.onDestroy()
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> doStart()
                Lifecycle.Event.ON_RESUME -> doResume()
                Lifecycle.Event.ON_PAUSE -> doPause()
                Lifecycle.Event.ON_STOP -> doStop()
                Lifecycle.Event.ON_DESTROY -> doDestroy()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)

        val currentState = lifecycle.currentState
        if (currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            doResume()
        } else if (currentState.isAtLeast(Lifecycle.State.STARTED)) {
            doStart()
        }

        onDispose {
            lifecycle.removeObserver(observer)
            doDestroy()
        }
    }

    LaunchedEffect(mapView, controller) {
        controller.attach(mapView)
    }

    LaunchedEffect(controller, renderState) {
        controller.applyState(renderState)
    }

    LaunchedEffect(controller, commands) {
        commands.collect { command -> controller.handleCommand(command) }
    }

    Box(if (haze == null) modifier else modifier.hazeSource(haze)) {
        AndroidView(factory = { mapView }, modifier = Modifier.matchParentSize())
    }
}
