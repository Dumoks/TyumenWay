package ru.tyumen.way.data.sync

import java.time.LocalDate
import java.util.Locale
import kotlinx.serialization.encodeToString
import ru.tyumen.way.data.local.ExtraTrip
import ru.tyumen.way.data.local.RouteEntity
import ru.tyumen.way.data.local.RouteGeometryEntity
import ru.tyumen.way.data.local.RouteStopCrossRef
import ru.tyumen.way.data.local.RouteType
import ru.tyumen.way.data.local.ScheduleEntity
import ru.tyumen.way.data.local.StopEntity
import ru.tyumen.way.data.remote.CheckpointDto
import ru.tyumen.way.data.remote.ExtraTripDto
import ru.tyumen.way.data.remote.NetworkModule
import ru.tyumen.way.data.remote.RouteCheckpointDto
import ru.tyumen.way.data.remote.RouteDto
import ru.tyumen.way.data.remote.RouteSequenceDto
import ru.tyumen.way.data.remote.TimesEntryDto
import ru.tyumen.way.util.DayMask
import ru.tyumen.way.util.TextNormalizer
import ru.tyumen.way.util.TransitTime

/**
 * Чистая (не зависящая от Android) логика преобразования ответов API в сущности Room.
 *
 * Основные правила расписания:
 *  1. Для каждого дня недели выбирается опорная дата — первое вхождение этого дня
 *     недели в горизонте планирования. Расписания опорных дат становятся базовыми
 *     записями (serviceDate = null) с маской дней недели.
 *  2. Для каждой даты горизонта, чьё расписание отличается от базового расписания
 *     своего дня недели, сохраняется точная запись с serviceDate = дата.
 *  3. Поэтому в пределах горизонта расписание всегда точное, а за его пределами
 *     используется базовая запись по дню недели.
 */
object SchedulePlanner {

    private const val COORDINATE_LOCALE_TAG: String = "en-US"
    private val coordinateLocale: Locale = Locale.forLanguageTag(COORDINATE_LOCALE_TAG)
    private val whitespaceRegex = Regex("\\s+")

    /** Ключ остановки в расписании маршрута. */
    private data class EntryKey(
        val direction: Int,
        val stopIndex: Int,
        val stopId: Int,
        val isPrimary: Boolean,
    )

    /** Нормализованное расписание одной остановки на одну дату. */
    private data class NormalizedEntry(
        val times: List<String>,
        val shortTrip: List<String>,
        val lowFloor: List<String>,
        val bigCar: List<String>,
        val middleCar: List<String>,
        val extraTrips: List<ExtraTrip>,
        val isEnd: Boolean,
    )

    /**
     * Собирает полный файл маршрута.
     *
     * @param timesByDate ответы /times/ по датам из route.dates.
     * @param globalHorizonStart общее начало горизонта синхронизации (самая ранняя дата
     *                           среди всех маршрутов). Если пусто, берётся начало
     *                           собственных дат маршрута.
     * @param globalHorizonEnd общий конец горизонта синхронизации. Нужен, чтобы
     *                         расписания разных маршрутов имели единый горизонт:
     *                         дата внутри него, отсутствующая в serviceDates маршрута,
     *                         означает «маршрут в этот день не работает».
     */
    fun buildRouteFile(
        route: RouteDto,
        routeKind: String,
        checkpointsById: Map<Int, CheckpointDto>,
        routeCheckpoints: List<RouteCheckpointDto>,
        sequence: List<RouteSequenceDto>,
        timesByDate: Map<String, List<TimesEntryDto>>,
        globalHorizonStart: String = "",
        globalHorizonEnd: String = "",
    ): StagedRouteFile {
        // Дата считается рабочей только если сервер вернул по ней непустое расписание.
        val declaredDates = normalizeDates(route.dates)
        val dates = declaredDates.filter { date -> timesByDate[date].orEmpty().isNotEmpty() }
        val routeName = route.description.trim().ifBlank { "Маршрут ${route.name.trim()}" }
        val number = route.name.trim()

        val stops = buildRouteStops(route.id, checkpointsById, routeCheckpoints)
        val geometry = buildGeometry(route.id, sequence)
        val schedules = buildSchedules(route.id, dates, checkpointsById, timesByDate)

        val hasSmallClassVehicles = timesByDate.values.asSequence()
            .flatMap { it.asSequence() }
            .any { it.isMiddleAndSmall == true }

        val entity = RouteEntity(
            id = route.id,
            number = number,
            type = if (hasSmallClassVehicles) RouteType.MINIBUS else RouteType.BUS,
            name = routeName,
            kind = routeKind.trim(),
            numberNormalized = TextNormalizer.normalize(number),
            direction0Name = buildHeadsign(0, stops, checkpointsById, routeName),
            direction1Name = buildHeadsign(1, stops, checkpointsById, routeName),
            scheduleHorizonStart = globalHorizonStart.ifBlank { dates.firstOrNull().orEmpty() },
            scheduleHorizonEnd = globalHorizonEnd.ifBlank { dates.lastOrNull().orEmpty() },
            serviceDates = dates.joinToString(separator = ","),
        )

        return StagedRouteFile(
            route = entity,
            stops = stops,
            geometry = geometry,
            schedules = schedules,
        )
    }

    /** Оставляет только корректные даты yyyy-MM-dd, без дубликатов, по возрастанию. */
    fun normalizeDates(rawDates: List<String>): List<String> =
        rawDates.asSequence()
            .mapNotNull { raw ->
                val value = raw.trim()
                runCatching { LocalDate.parse(value).toString() }.getOrNull()
            }
            .distinct()
            .sorted()
            .toList()

    /** Преобразует ответ /checkpoint/ в сущности остановок Room. */
    fun buildStops(dtos: List<CheckpointDto>): List<StopEntity> =
        dtos.asSequence()
            .filter { it.id > 0 && it.lat.isFinite() && it.lon.isFinite() }
            .filter { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }
            .filter { !(it.lat == 0.0 && it.lon == 0.0) }
            .distinctBy { it.id }
            .map { dto ->
                val name = dto.name.trim().ifBlank { "Остановка №${dto.id}" }
                val street = dto.description.trim().ifBlank { "Тюмень" }
                StopEntity(
                    id = dto.id,
                    name = name,
                    street = street,
                    lat = dto.lat,
                    lon = dto.lon,
                    codeNumber = dto.codeNumber.trim(),
                    heading = dto.heading?.takeIf { it.isFinite() }?.toFloat(),
                    nameNormalized = TextNormalizer.normalize(name),
                    streetNormalized = TextNormalizer.normalize(street),
                )
            }
            .toList()

    // ---------------------------------------------------------------------
    // Остановки маршрута и направления
    // ---------------------------------------------------------------------

    private fun buildRouteStops(
        routeId: Int,
        checkpointsById: Map<Int, CheckpointDto>,
        routeCheckpoints: List<RouteCheckpointDto>,
    ): List<RouteStopCrossRef> =
        routeCheckpoints.asSequence()
            .filter { it.checkpointId in checkpointsById && it.order >= 0 }
            .map { dto ->
                RouteStopCrossRef(
                    routeId = routeId,
                    direction = if (dto.forward) 0 else 1,
                    stopIndex = dto.order,
                    stopId = dto.checkpointId,
                    isPrimary = dto.primary,
                    isEnd = dto.end,
                )
            }
            .sortedWith(
                compareBy<RouteStopCrossRef> { it.direction }
                    .thenByDescending { it.isPrimary }
                    .thenBy { it.stopIndex }
                    .thenBy { it.stopId },
            )
            .distinctBy { listOf(it.routeId, it.direction, it.stopIndex, it.stopId, it.isPrimary) }
            .toList()

    private fun buildHeadsign(
        direction: Int,
        stops: List<RouteStopCrossRef>,
        checkpointsById: Map<Int, CheckpointDto>,
        fallback: String,
    ): String {
        val ordered = stops.filter { it.direction == direction && it.isPrimary }.sortedBy { it.stopIndex }
        val first = ordered.firstOrNull()?.let { checkpointsById[it.stopId]?.name?.trim() }.orEmpty()
        val last = ordered.lastOrNull()?.let { checkpointsById[it.stopId]?.name?.trim() }.orEmpty()
        return if (first.isNotBlank() && last.isNotBlank() && first != last) {
            "$first → $last"
        } else {
            fallback
        }
    }

    // ---------------------------------------------------------------------
    // Геометрия
    // ---------------------------------------------------------------------

    private fun buildGeometry(
        routeId: Int,
        sequence: List<RouteSequenceDto>,
    ): List<RouteGeometryEntity> {
        val result = ArrayList<RouteGeometryEntity>(sequence.size)
        val segmentCounters = HashMap<Pair<Int, Boolean>, Int>()

        for (segment in sequence) {
            val encoded = encodePath(segment.path) ?: continue
            val direction = if (segment.forward) 0 else 1
            val group = direction to segment.primary
            val segmentIndex = segmentCounters[group] ?: 0
            segmentCounters[group] = segmentIndex + 1
            result += RouteGeometryEntity(
                routeId = routeId,
                direction = direction,
                isPrimary = segment.primary,
                segmentIndex = segmentIndex,
                points = encoded.first,
                pointCount = encoded.second,
            )
        }
        return result
    }

    /**
     * Кодирует путь из ["lon lat", ...] в "lon,lat;lon,lat".
     * Возвращает null, если корректных точек меньше двух.
     */
    fun encodePath(path: List<String>): Pair<String, Int>? {
        val points = ArrayList<String>(path.size)
        var previous: String? = null
        for (raw in path) {
            val parts = raw.trim().split(whitespaceRegex)
            if (parts.size < 2) continue
            val lon = parts[0].toDoubleOrNull() ?: continue
            val lat = parts[1].toDoubleOrNull() ?: continue
            if (lon !in -180.0..180.0 || lat !in -90.0..90.0) continue
            if (lon == 0.0 && lat == 0.0) continue
            val formatted = String.format(coordinateLocale, "%.6f,%.6f", lon, lat)
            if (formatted != previous) {
                points += formatted
                previous = formatted
            }
        }
        if (points.size < 2) return null
        return points.joinToString(separator = ";") to points.size
    }

    // ---------------------------------------------------------------------
    // Расписания
    // ---------------------------------------------------------------------

    private fun buildSchedules(
        routeId: Int,
        dates: List<String>,
        checkpointsById: Map<Int, CheckpointDto>,
        timesByDate: Map<String, List<TimesEntryDto>>,
    ): List<ScheduleEntity> {
        if (dates.isEmpty()) return emptyList()

        val entriesByDate = HashMap<String, Map<EntryKey, NormalizedEntry>>(dates.size * 2)
        val allKeys = LinkedHashSet<EntryKey>()

        for (date in dates) {
            val map = LinkedHashMap<EntryKey, NormalizedEntry>()
            for (dto in timesByDate[date].orEmpty()) {
                if (dto.checkpoint.id !in checkpointsById) continue
                val key = EntryKey(
                    direction = if (dto.isForward) 0 else 1,
                    stopIndex = dto.order,
                    stopId = dto.checkpoint.id,
                    isPrimary = dto.isPrimary,
                )
                map[key] = normalizeEntry(dto)
            }
            entriesByDate[date] = map
            allKeys += map.keys
        }

        // Опорная дата для каждого дня недели — первое его вхождение в горизонте.
        val baselineDateByWeekday = arrayOfNulls<String>(7)
        for (date in dates) {
            val weekdayIndex = DayMask.indexOf(LocalDate.parse(date))
            if (baselineDateByWeekday[weekdayIndex] == null) {
                baselineDateByWeekday[weekdayIndex] = date
            }
        }

        val result = ArrayList<ScheduleEntity>()

        for (key in allKeys) {
            val baselineByWeekday = HashMap<Int, NormalizedEntry>(7)
            val masksBySignature = LinkedHashMap<NormalizedEntry, Int>()

            for (weekdayIndex in 0..6) {
                val baselineDate = baselineDateByWeekday[weekdayIndex] ?: continue
                val signature = entriesByDate[baselineDate]?.get(key) ?: continue
                baselineByWeekday[weekdayIndex] = signature
                masksBySignature[signature] = (masksBySignature[signature] ?: 0) or DayMask.bitForIsoDay(weekdayIndex + 1)
            }

            for ((signature, mask) in masksBySignature) {
                result += toEntity(
                    routeId = routeId,
                    key = key,
                    signature = signature,
                    serviceDate = null,
                    dayOfWeekMask = mask,
                )
            }

            for (date in dates) {
                val weekdayIndex = DayMask.indexOf(LocalDate.parse(date))
                val signature = entriesByDate[date]?.get(key) ?: continue
                if (baselineByWeekday[weekdayIndex] == signature) continue
                result += toEntity(
                    routeId = routeId,
                    key = key,
                    signature = signature,
                    serviceDate = date,
                    dayOfWeekMask = DayMask.bitForIsoDay(weekdayIndex + 1),
                )
            }
        }

        return result
    }

    private fun normalizeEntry(dto: TimesEntryDto): NormalizedEntry {
        val extraTrips = dto.dopTimes.values.asSequence()
            .mapNotNull { extra -> normalizeExtraTrip(extra) }
            .distinct()
            .sortedWith(
                compareBy<ExtraTrip> { it.times.firstOrNull() ?: "99:99" }
                    .thenBy { it.name }
                    .thenBy { it.forward },
            )
            .toList()

        return NormalizedEntry(
            times = TransitTime.normalizeList(dto.times),
            shortTrip = TransitTime.normalizeList(dto.shortTrip),
            lowFloor = TransitTime.normalizeList(dto.lowFloorTimes),
            bigCar = TransitTime.normalizeList(dto.veryBigCarTimes),
            middleCar = TransitTime.normalizeList(dto.middleCarTimes),
            extraTrips = extraTrips,
            isEnd = dto.isEnd,
        )
    }

    private fun normalizeExtraTrip(dto: ExtraTripDto): ExtraTrip? {
        val times = TransitTime.normalizeList(dto.times)
        if (times.isEmpty()) return null
        return ExtraTrip(
            name = dto.name.trim().ifBlank { "Дополнительный рейс" },
            forward = dto.forward,
            times = times,
        )
    }

    private fun toEntity(
        routeId: Int,
        key: EntryKey,
        signature: NormalizedEntry,
        serviceDate: String?,
        dayOfWeekMask: Int,
    ): ScheduleEntity = ScheduleEntity(
        routeId = routeId,
        stopId = key.stopId,
        direction = key.direction,
        stopIndex = key.stopIndex,
        isPrimary = key.isPrimary,
        serviceDate = serviceDate,
        dayOfWeekMask = dayOfWeekMask,
        times = signature.times.joinToString(separator = ","),
        shortTripTimes = signature.shortTrip.joinToString(separator = ","),
        lowFloorTimes = signature.lowFloor.joinToString(separator = ","),
        bigCarTimes = signature.bigCar.joinToString(separator = ","),
        middleCarTimes = signature.middleCar.joinToString(separator = ","),
        extraTripsJson = encodeExtraTrips(signature.extraTrips),
        isEnd = signature.isEnd,
    )

    private fun encodeExtraTrips(extraTrips: List<ExtraTrip>): String =
        if (extraTrips.isEmpty()) "[]" else NetworkModule.json.encodeToString(extraTrips)
}
