package ru.tyumen.way.domain

import java.time.LocalTime
import ru.tyumen.way.util.TransitTime

/** Ближайшее отправление: точное время и сколько минут осталось до него. */
data class UpcomingDeparture(
    val time: String,
    val minutesLeft: Int,
)

/** Расчёт ближайших отправлений от текущего времени. */
object DepartureCalculator {

    /**
     * Возвращает до [limit] ближайших отправлений, которые ещё не ушли
     * (отправление в текущую минуту считается ближайшим).
     */
    fun upcoming(times: List<String>, nowMinutes: Int, limit: Int = 3): List<UpcomingDeparture> {
        if (limit <= 0) return emptyList()
        return times.asSequence()
            .mapNotNull { raw ->
                val minutes = TransitTime.parseMinutes(raw) ?: return@mapNotNull null
                if (minutes < nowMinutes) null else UpcomingDeparture(TransitTime.format(minutes), minutes - nowMinutes)
            }
            .sortedBy { it.minutesLeft }
            .take(limit)
            .toList()
    }

    /** Минуты от начала суток для текущего местного времени. */
    fun nowMinutes(time: LocalTime): Int = time.hour * 60 + time.minute
}
