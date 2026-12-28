package ru.tyumen.way.ui.map

import android.location.LocationManager
import android.os.SystemClock
import ru.tyumen.way.data.location.DeviceLocation
import ru.tyumen.way.domain.GeoPoint
import ru.tyumen.way.domain.RouteGeo

/** Ответ lastLocation может прийти уже после первой свежей координаты. */
internal class UserPosition(private val clock: () -> Long = SystemClock::elapsedRealtimeNanos) {
    private var latest: DeviceLocation? = null
    private var precise: DeviceLocation? = null

    fun accept(fix: DeviceLocation): UserLocation? {
        val now = clock()
        val accuracy = fix.accuracyMeters
        if (accuracy != null && accuracy > 120f) return null
        if (now - fix.elapsedNanos !in 0L..30_000_000_000L) return null

        // Fused не раскрывает источник сигнала. Защищаем и его точные замеры.
        val fused = fix.provider == "fused"
        val reference = precise
        if (reference != null && now - reference.elapsedNanos < 20_000_000_000L &&
            (fix.provider == LocationManager.NETWORK_PROVIDER || (fused && (accuracy == null || accuracy > 35f))) &&
            (accuracy == null || accuracy > requireNotNull(reference.accuracyMeters))
        ) return null

        latest?.let { previous ->
            val delta = fix.elapsedNanos - previous.elapsedNanos
            if (delta < 0) return null
            if (accuracy != null && accuracy > 50f) {
                val meters = RouteGeo.distanceMeters(
                    GeoPoint(previous.lat, previous.lon), GeoPoint(fix.lat, fix.lon),
                )
                val seconds = delta / 1_000_000_000.0
                if (meters > 500 && meters > seconds * (160.0 / 3.6)) return null
            }
        }
        if ((fix.provider == LocationManager.GPS_PROVIDER || fused) && accuracy != null && accuracy <= 35f) {
            precise = fix
        }
        latest = fix
        return UserLocation(fix.lat, fix.lon, fix.accuracyMeters)
    }

    fun clear() {
        latest = null
        precise = null
    }
}

/** Камеру двигает только явный запрос пользователя. */
internal fun MapUiState.userCameraCommand(): MapCommand.FlyTo? {
    val point = userLocation ?: return null
    val bottom = when (sheet) {
        SheetMode.None -> 0f
        is SheetMode.Place -> PLACE_CARD_HEIGHT_DP
        is SheetMode.Stop -> STOP_SHEET_PEEK_DP
        is SheetMode.Route -> ROUTE_SHEET_PEEK_DP
    }
    return MapCommand.FlyTo(point.lat, point.lon, zoom = 15.5, bottomPaddingDp = bottom)
}
