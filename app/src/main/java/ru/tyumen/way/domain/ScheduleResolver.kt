package ru.tyumen.way.domain

import java.time.LocalDate
import ru.tyumen.way.data.local.ExtraTrip
import ru.tyumen.way.data.local.RouteType
import ru.tyumen.way.data.local.ScheduleCandidate
import ru.tyumen.way.data.local.ScheduleEntity
import ru.tyumen.way.data.remote.NetworkModule
import ru.tyumen.way.util.TransitTime

/**
 * Чистая логика выбора актуального расписания из строк, возвращённых SQL-запросом.
 *
 * DAO возвращает для каждого ключа остановки сначала точную запись на дату
 * (serviceDate == date), затем базовую запись по дню недели (serviceDate == null).
 * Резолвер:
 *  - берёт первую строку на каждый ключ;
 *  - отбрасывает базовую строку, если дата входит в горизонт расписания маршрута,
 *    но маршрут в этот день не работает (дата отсутствует в serviceDates);
 *  - помечает расписание как резервное (usesWeekdayFallback), только если дата
 *    находится вне горизонта и пришлось использовать базовую строку.
 */
object ScheduleResolver {

    fun resolve(candidates: List<ScheduleCandidate>, date: LocalDate): StopSchedule {
        if (candidates.isEmpty()) {
            return StopSchedule(date = date, entries = emptyList(), usesWeekdayFallback = false)
        }

        val dateIso = date.toString()
        val seenKeys = HashSet<ScheduleEntryKey>()
        val entries = ArrayList<ResolvedScheduleEntry>()
        var usedFallback = false

        for (candidate in candidates) {
            val schedule = candidate.schedule
            val key = schedule.entryKey()

            // Первая строка на ключ — самая приоритетная (точная дата раньше базовой).
            if (!seenKeys.add(key)) continue

            val withinHorizon = candidate.horizonStart.isNotBlank() &&
                candidate.horizonEnd.isNotBlank() &&
                dateIso >= candidate.horizonStart &&
                dateIso <= candidate.horizonEnd

            if (schedule.serviceDate == null) {
                if (withinHorizon && !operatesOn(candidate.serviceDates, dateIso)) {
                    // Маршрут не работает в этот день горизонта — расписания нет.
                    continue
                }
                if (!withinHorizon) {
                    usedFallback = true
                }
            } else if (schedule.serviceDate != dateIso) {
                // Защита от неожиданных строк: точная запись должна совпадать с датой.
                continue
            }

            entries += toResolvedEntry(candidate, key, schedule)
        }

        entries.sortWith(
            compareBy<ResolvedScheduleEntry> { it.routeNumber.numericPrefix() ?: Long.MAX_VALUE }
                .thenBy { it.routeNumber.length }
                .thenBy { it.routeNumber }
                .thenBy { it.key.routeId }
                .thenBy { it.key.direction }
                .thenBy { !it.key.isPrimary }
                .thenBy { it.key.stopIndex },
        )

        return StopSchedule(
            date = date,
            entries = entries,
            usesWeekdayFallback = usedFallback && entries.isNotEmpty(),
        )
    }

    private fun toResolvedEntry(
        candidate: ScheduleCandidate,
        key: ScheduleEntryKey,
        schedule: ScheduleEntity,
    ): ResolvedScheduleEntry {
        val times = TransitTime.split(schedule.times)
        val extraTrips = decodeExtraTrips(schedule.extraTripsJson)
        val allDepartures = (times + extraTrips.flatMap { it.times })
            .distinct()
            .sorted()

        return ResolvedScheduleEntry(
            key = key,
            routeNumber = candidate.routeNumber,
            routeType = RouteType.entries.firstOrNull { it.name == candidate.routeType } ?: RouteType.BUS,
            times = times,
            allDepartureTimes = allDepartures,
            lowFloorTimes = TransitTime.split(schedule.lowFloorTimes).toSet(),
            shortTripTimes = TransitTime.split(schedule.shortTripTimes).toSet(),
            extraTrips = extraTrips,
            fromExactDate = schedule.serviceDate != null,
        )
    }

    private fun ScheduleEntity.entryKey(): ScheduleEntryKey = ScheduleEntryKey(
        routeId = routeId,
        direction = direction,
        stopIndex = stopIndex,
        stopId = stopId,
        isPrimary = isPrimary,
    )

    private fun operatesOn(serviceDatesCsv: String, dateIso: String): Boolean {
        if (serviceDatesCsv.isBlank()) return false
        return serviceDatesCsv.split(',').any { it == dateIso }
    }

    /** Декодирует дополнительные рейсы; при повреждённых данных возвращает пустой список. */
    fun decodeExtraTrips(json: String): List<ExtraTrip> {
        if (json.isBlank() || json == "[]") return emptyList()
        return runCatching {
            NetworkModule.json.decodeFromString<List<ExtraTrip>>(json)
        }.getOrDefault(emptyList())
    }

    private fun String.numericPrefix(): Long? =
        takeWhile { it.isDigit() }.toLongOrNull()
}
