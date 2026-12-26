package ru.tyumen.way.domain.live

import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import ru.tyumen.way.data.remote.CarDto
import ru.tyumen.way.data.remote.PredictionInfoDto
import ru.tyumen.way.data.remote.PredictionResponse

/**
 * Преобразование ответов /prediction/ и /car/ в доменные модели.
 *
 * Время прибытия считается по абсолютному `departure_plan` (ISO-8601 со смещением
 * +05:00); если его нет — по полю `time` в часовом поясе Тюмени. Устаревшие прогнозы
 * (расчётное время уже прошло более чем на 15 минут) отбрасываются: сервер иногда
 * оставляет в ответе экипажи, чей терминал давно не выходил на связь.
 */
object PredictionMapper {

    /** Тюмень использует UTC+5 круглый год (Asia/Yekaterinburg). */
    val TYUMEN_ZONE: ZoneId = ZoneId.of("Asia/Yekaterinburg")

    private const val STALE_PREDICTION_MILLIS: Long = 15L * 60L * 1000L
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    /** Разбирает ISO-время отправления из прогноза (со смещением или UTC). */
    fun parseDepartureInstant(info: PredictionInfoDto): Instant? {
        val raw = info.departurePlan?.trim().orEmpty()
        if (raw.isNotEmpty()) {
            runCatching { return OffsetDateTime.parse(raw).toInstant() }
            runCatching { return Instant.parse(raw) }
        }
        return null
    }

    /**
     * Минут до прибытия (округление вверх, не меньше нуля).
     * Возвращает null, если прогноз устарел более чем на 15 минут.
     */
    fun etaMinutes(
        info: PredictionInfoDto,
        nowMillis: Long = System.currentTimeMillis(),
    ): Int? {
        val departure = parseDepartureInstant(info)
        val departureMillis: Long = if (departure != null) {
            departure.toEpochMilli()
        } else {
            val parsed = parseClockTime(info.time) ?: return null
            val now = Instant.ofEpochMilli(nowMillis).atZone(TYUMEN_ZONE)
            var target = now.toLocalDate().atTime(parsed).atZone(TYUMEN_ZONE).toInstant()
            // Если время уже сильно в прошлом — это рейс после полуночи.
            if (Duration.between(now.toInstant(), target).toMinutes() < -12L * 60L) {
                target = target.plus(Duration.ofDays(1))
            }
            target.toEpochMilli()
        }

        val diffMillis = departureMillis - nowMillis
        if (diffMillis < -STALE_PREDICTION_MILLIS) return null
        if (diffMillis <= 0L) return 0
        return ceil(diffMillis / 60_000.0).toInt().coerceAtLeast(0)
    }

    /** Время прибытия ЧЧ:мм для отображения. */
    fun arrivalTimeLabel(info: PredictionInfoDto): String {
        val departure = parseDepartureInstant(info)
        if (departure != null) {
            return departure.atZone(TYUMEN_ZONE).format(timeFormatter)
        }
        val parsed = parseClockTime(info.time) ?: return "--:--"
        return parsed.format(timeFormatter)
    }

    private fun parseClockTime(raw: String): LocalTime? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        val parts = value.split(':')
        if (parts.size !in 2..3) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        val second = if (parts.size == 3) parts[2].substringBefore('.').toIntOrNull() ?: 0 else 0
        if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
        return LocalTime.of(hour, minute, second)
    }

    /**
     * Собирает прогнозы остановки или маршрута из ответа API.
     * Для каждого объекта ответа (пара route_id + checkpoint_id) разворачиваются
     * все элементы order.
     */
    fun mapPredictions(
        response: PredictionResponse,
        cars: Map<Int, CarDto>,
        nowMillis: Long = System.currentTimeMillis(),
    ): List<StopArrivalPrediction> {
        val result = ArrayList<StopArrivalPrediction>()
        for (obj in response.objects) {
            if (obj.routeId <= 0 || obj.checkpointId <= 0) continue
            for (item in obj.order) {
                val info = item.prediction
                val eta = etaMinutes(info, nowMillis) ?: continue
                if (item.carId <= 0) continue
                val carNumber = cars[item.carId]?.number?.trim()?.takeIf { it.isNotEmpty() }
                result += StopArrivalPrediction(
                    routeId = obj.routeId,
                    stopId = obj.checkpointId,
                    carId = item.carId,
                    carNumber = carNumber,
                    etaMinutes = eta,
                    arrivalTime = arrivalTimeLabel(info),
                    precise = info.precise,
                    isPlan = info.isPlan,
                    distanceMeters = item.distance.coerceAtLeast(0.0).toInt(),
                    checkpointsToCurrent = item.checkpointsToCurrent.coerceAtLeast(0),
                )
            }
        }
        return result.sortedWith(compareBy({ it.etaMinutes }, { it.arrivalTime }, { it.routeId }, { it.carId }))
    }
}
