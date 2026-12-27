package ru.tyumen.way.domain

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import ru.tyumen.way.data.local.RouteGeometryEntity

/** Географическая точка (WGS84). */
data class GeoPoint(
    val lat: Double,
    val lon: Double,
)

/** Положение и азимут транспортного средства на нитке маршрута. */
data class VehiclePlacement(
    val position: GeoPoint,
    /** Азимут движения в градусах: 0 — север, 90 — восток, 180 — юг, 270 — запад. */
    val azimuth: Float,
)

/**
 * Геометрические расчёты для ниток маршрутов и онлайн-положения транспорта.
 *
 * Публичный API отдаёт для каждого приближающегося экипажа расстояние до остановки
 * и число остановок до неё. Зная упорядоченную нитку маршрута, положение экипажа
 * восстанавливается обратным отсчётом вдоль полилинии от целевой остановки,
 * а азимут — по направлению соответствующего сегмента нитки.
 */
object RouteGeo {
    /** Restrict matching to subsequent vertices on loops and retraced streets. */
    fun section(track: List<GeoPoint>, calls: List<GeoPoint>): List<GeoPoint> {
        if (track.size < 2 || calls.size < 2) return calls
        var first = 0
        var last = 0
        for ((i, point) in calls.withIndex()) {
            val index = (last..track.lastIndex).minByOrNull { distanceMeters(track[it], point) } ?: return calls
            if (distanceMeters(track[index], point) > 160) return calls
            if (i == 0) first = index
            last = index
        }
        return if (last > first) track.subList(first, last + 1) else calls
    }


    private const val METERS_PER_DEG_LAT: Double = 110_540.0
    private const val METERS_PER_DEG_LON_EQUATOR: Double = 111_320.0

    /** Декодирует строку "lon,lat;lon,lat;..." в список точек. */
    fun decodePoints(encoded: String): List<GeoPoint> {
        if (encoded.isBlank()) return emptyList()
        val result = ArrayList<GeoPoint>()
        for (rawPair in encoded.split(';')) {
            val pair = rawPair.trim()
            if (pair.isEmpty()) continue
            val comma = pair.indexOf(',')
            if (comma <= 0 || comma == pair.lastIndex) continue
            val lon = pair.substring(0, comma).trim().toDoubleOrNull() ?: continue
            val lat = pair.substring(comma + 1).trim().toDoubleOrNull() ?: continue
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
            result += GeoPoint(lat = lat, lon = lon)
        }
        return result
    }

    /**
     * Склеивает непрерывные участки нитки в линии для отрисовки.
     * Следующий участок, начинающийся в последней точке предыдущего, продолжает его.
     */
    fun mergeSegments(segments: List<RouteGeometryEntity>): List<List<GeoPoint>> {
        val lines = ArrayList<MutableList<GeoPoint>>()
        for (segment in segments.sortedBy { it.segmentIndex }) {
            val points = decodePoints(segment.points)
            if (points.size < 2) continue
            val lastLine = lines.lastOrNull()
            if (lastLine != null && lastLine.last() == points.first()) {
                lastLine.addAll(points.drop(1))
            } else {
                lines += points.toMutableList()
            }
        }
        return lines
    }

    /**
     * Строит единую полилинию для обратного отсчёта расстояний.
     * Если между участками есть разрыв, точки всё равно соединяются по порядку.
     */
    fun buildPolyline(geometry: List<RouteGeometryEntity>): List<GeoPoint> {
        val merged = ArrayList<GeoPoint>()
        for (line in mergeSegments(geometry)) {
            for (point in line) {
                if (merged.lastOrNull() != point) merged += point
            }
        }
        return merged
    }

    /** Расстояние между точками в метрах (локальная равнопромежуточная проекция). */
    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
        val meanLatRad = Math.toRadians((a.lat + b.lat) / 2.0)
        val dx = (b.lon - a.lon) * METERS_PER_DEG_LON_EQUATOR * cos(meanLatRad)
        val dy = (b.lat - a.lat) * METERS_PER_DEG_LAT
        return hypot(dx, dy)
    }

    /** Азимут из точки [from] в точку [to] в градусах [0..360), 0 — север. */
    fun bearingDegrees(from: GeoPoint, to: GeoPoint): Float {
        val meanLatRad = Math.toRadians((from.lat + to.lat) / 2.0)
        val dx = (to.lon - from.lon) * METERS_PER_DEG_LON_EQUATOR * cos(meanLatRad)
        val dy = (to.lat - from.lat) * METERS_PER_DEG_LAT
        val degrees = Math.toDegrees(atan2(dx, dy))
        return ((degrees % 360.0 + 360.0) % 360.0).toFloat()
    }

    /**
     * Восстанавливает положение экипажа, который находится в [distanceBeforeTargetMeters]
     * метрах пути до остановки [target] (по направлению движения вдоль [polyline]).
     */
    fun locateVehicle(
        polyline: List<GeoPoint>,
        target: GeoPoint,
        distanceBeforeTargetMeters: Double,
    ): VehiclePlacement? {
        if (polyline.isEmpty()) return null
        if (polyline.size == 1) return VehiclePlacement(polyline[0], 0f)

        val cumulative = DoubleArray(polyline.size)
        for (i in 1 until polyline.size) {
            cumulative[i] = cumulative[i - 1] + distanceMeters(polyline[i - 1], polyline[i])
        }

        var nearestIndex = 0
        var nearestDistance = Double.MAX_VALUE
        for (i in polyline.indices) {
            val d = distanceMeters(polyline[i], target)
            if (d < nearestDistance) {
                nearestDistance = d
                nearestIndex = i
            }
        }

        val targetDistance = cumulative[nearestIndex]
        val distanceBefore = distanceBeforeTargetMeters.coerceAtLeast(0.0)

        if (polyline.size == 2 && cumulative[1] <= 0.0) {
            return VehiclePlacement(polyline[0], 0f)
        }

        if (distanceBefore >= targetDistance) {
            val start = polyline[0]
            val firstMoving = (1 until polyline.size).firstOrNull { cumulative[it] > cumulative[it - 1] } ?: 1
            return VehiclePlacement(start, bearingDegrees(polyline[0], polyline[firstMoving]))
        }

        val desired = targetDistance - distanceBefore
        var segment = 0
        for (i in 0 until polyline.size - 1) {
            if (desired >= cumulative[i] && desired <= cumulative[i + 1]) {
                segment = i
                break
            }
        }
        val segmentStart = cumulative[segment]
        val segmentLength = cumulative[segment + 1] - segmentStart
        val fraction = if (segmentLength <= 0.0) 0.0 else ((desired - segmentStart) / segmentLength).coerceIn(0.0, 1.0)
        val a = polyline[segment]
        val b = polyline[segment + 1]
        val position = GeoPoint(
            lat = a.lat + (b.lat - a.lat) * fraction,
            lon = a.lon + (b.lon - a.lon) * fraction,
        )
        return VehiclePlacement(position, bearingDegrees(a, b))
    }

    /**
     * Сдвигает центр камеры к югу, чтобы целевая точка оказалась выше центра экрана
     * и не пряталась за выдвижной шторкой (padding — высота перекрытия в пикселях).
     */
    fun shiftCenterAboveBottomSheet(
        lat: Double,
        lon: Double,
        zoom: Double,
        bottomPaddingPx: Float,
    ): GeoPoint {
        if (bottomPaddingPx <= 0f) return GeoPoint(lat, lon)
        val world = 256.0 * 2.0.pow(zoom)
        val sinLat = sin(Math.toRadians(lat)).coerceIn(-0.9999, 0.9999)
        val mercatorY = (0.5 - ln((1.0 + sinLat) / (1.0 - sinLat)) / (4.0 * PI)) * world
        val shiftedY = mercatorY + bottomPaddingPx / 2.0
        val newLat = Math.toDegrees(
            kotlin.math.atan(sinh(PI * (1.0 - 2.0 * shiftedY / world))),
        )
        return GeoPoint(lat = newLat, lon = lon)
    }
}
