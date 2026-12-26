package ru.tyumen.way.ui.map

import ru.tyumen.way.data.location.DeviceLocation

/** Ответ lastLocation может прийти уже после первой свежей координаты. */
internal class UserPosition {
    private var latestNanos = Long.MIN_VALUE

    fun accept(fix: DeviceLocation): UserLocation? {
        if (fix.elapsedNanos < latestNanos) return null
        latestNanos = fix.elapsedNanos
        return UserLocation(fix.lat, fix.lon, fix.accuracyMeters)
    }

    fun clear() {
        latestNanos = Long.MIN_VALUE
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
