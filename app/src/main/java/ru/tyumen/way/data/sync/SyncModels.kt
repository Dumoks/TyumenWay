package ru.tyumen.way.data.sync

import kotlinx.serialization.Serializable
import ru.tyumen.way.data.local.RouteEntity
import ru.tyumen.way.data.local.RouteGeometryEntity
import ru.tyumen.way.data.local.RouteStopCrossRef
import ru.tyumen.way.data.local.ScheduleEntity

/**
 * Промежуточный файл маршрута, который SyncEngine сохраняет в cacheDir после
 * обработки сетевых ответов. Из этих файлов база собирается одной транзакцией.
 */
@Serializable
data class StagedRouteFile(
    val route: RouteEntity,
    val stops: List<RouteStopCrossRef>,
    val geometry: List<RouteGeometryEntity>,
    val schedules: List<ScheduleEntity>,
)

/** Этап синхронизации. */
enum class SyncPhase {
    PREPARING,
    DOWNLOADING,
    SAVING,
    DONE,
}

/** Прогресс синхронизации для уведомления и экрана настроек. */
data class SyncProgress(
    val percent: Int,
    val stage: String,
    val phase: SyncPhase,
)

/** Итог успешной синхронизации. */
data class SyncReport(
    val stopsCount: Int,
    val routesCount: Int,
    val scheduleRowsCount: Int,
    val geometrySegmentsCount: Int,
    val horizonStart: String,
    val horizonEnd: String,
    val durationMs: Long,
)

/**
 * Ошибка синхронизации.
 *
 * @property retryable имеет ли смысл повторить попытку на уровне WorkManager.
 */
class SyncException(
    message: String,
    cause: Throwable? = null,
    val retryable: Boolean = false,
) : Exception(message, cause)

/** Ключи progressData / inputData / outputData для SyncWorker. */
object SyncWorkKeys {
    const val TRIGGER: String = "trigger"
    const val TRIGGER_PERIODIC: String = "periodic"
    const val TRIGGER_MANUAL: String = "manual"
    const val TRIGGER_INITIAL: String = "initial"

    const val PROGRESS_PERCENT: String = "progress_percent"
    const val PROGRESS_STAGE: String = "progress_stage"
    const val ERROR_MESSAGE: String = "error_message"

    const val UNIQUE_PERIODIC_WORK: String = "tyumen_way_periodic_sync"
    const val UNIQUE_MANUAL_WORK: String = "tyumen_way_manual_sync"
}
