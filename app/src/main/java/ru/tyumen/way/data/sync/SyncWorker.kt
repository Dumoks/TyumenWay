package ru.tyumen.way.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ru.tyumen.way.R
import ru.tyumen.way.TyumenWayApp
import ru.tyumen.way.data.local.SyncStatus
import ru.tyumen.way.di.AppContainer

/**
 * Фоновый воркер WorkManager: раз в 7 дней (или по кнопке в настройках) полностью
 * обновляет офлайн-базу остановок, маршрутов, геометрии и расписаний Тюмени.
 *
 * Во время загрузки работает как foreground service с прогресс-уведомлением.
 * Если система запрещает запуск foreground service из фона, синхронизация
 * продолжается как обычная фоновая задача, а прогресс доступен через WorkInfo.
 */
class SyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? TyumenWayApp
            ?: return Result.failure(workDataOf(SyncWorkKeys.ERROR_MESSAGE to "Приложение не инициализировано"))
        val container = app.container
        val trigger = inputData.getString(SyncWorkKeys.TRIGGER) ?: SyncWorkKeys.TRIGGER_PERIODIC

        return syncMutex.withLock {
            val dao = container.database.transitDao()
            val meta = dao.getMeta()
            val now = System.currentTimeMillis()

            // Периодический и первичный воркеры не дублируют синхронизацию,
            // выполненную менее двух суток назад (например, если после долгого
            // ожидания сети периодическая и первичная задачи стартовали вместе).
            // Явная ручная синхронизация из настроек выполняется всегда.
            val syncedRecently = meta?.lastStatus == SyncStatus.SUCCESS &&
                meta.lastSyncAt != null &&
                now - meta.lastSyncAt < PERIODIC_SKIP_WINDOW_MS
            if (trigger != SyncWorkKeys.TRIGGER_MANUAL && syncedRecently) {
                return@withLock Result.success()
            }

            runSync(container, trigger)
        }
    }

    private suspend fun runSync(container: AppContainer, trigger: String): Result {
        val engine = SyncEngine(
            api = container.api,
            database = container.database,
            stagingRoot = File(applicationContext.cacheDir, STAGING_DIR_NAME),
        )

        SyncNotifications.ensureChannel(applicationContext)

        var foregroundActive = false
        var lastUiUpdateNanos = 0L

        try {
            setForeground(
                SyncNotifications.foregroundInfo(
                    applicationContext,
                    percent = 0,
                    stage = applicationContext.getString(R.string.sync_stage_preparing),
                ),
            )
            foregroundActive = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Android 12+ может запретить старт foreground service из фона.
            foregroundActive = false
        }

        return try {
            val report = engine.sync { progress ->
                val nowNanos = System.nanoTime()
                val shouldUpdateUi = progress.phase == SyncPhase.DONE ||
                    nowNanos - lastUiUpdateNanos >= UI_UPDATE_INTERVAL_NANOS
                if (shouldUpdateUi) {
                    lastUiUpdateNanos = nowNanos
                    setProgress(
                        workDataOf(
                            SyncWorkKeys.PROGRESS_PERCENT to progress.percent,
                            SyncWorkKeys.PROGRESS_STAGE to progress.stage,
                        ),
                    )
                    if (foregroundActive) {
                        try {
                            setForeground(
                                SyncNotifications.foregroundInfo(
                                    applicationContext,
                                    progress.percent,
                                    progress.stage,
                                ),
                            )
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            foregroundActive = false
                        }
                    }
                }
            }

            Result.success(
                workDataOf(
                    OUTPUT_TRIGGER to trigger,
                    OUTPUT_ROUTES to report.routesCount,
                    OUTPUT_STOPS to report.stopsCount,
                    OUTPUT_DURATION_MS to report.durationMs,
                ),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: SyncException) {
            handleFailure(engine, error.message ?: "Ошибка синхронизации", error.retryable)
        } catch (error: Exception) {
            handleFailure(
                engine,
                error.message ?: error.javaClass.simpleName,
                retryable = true,
            )
        }
    }

    private suspend fun handleFailure(engine: SyncEngine, message: String, retryable: Boolean): Result {
        withContext(NonCancellable) {
            runCatching { engine.recordFailure(message) }
        }
        return if (retryable && runAttemptCount < MAX_WORKER_RETRIES) {
            Result.retry()
        } else {
            Result.failure(workDataOf(SyncWorkKeys.ERROR_MESSAGE to message))
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        SyncNotifications.ensureChannel(applicationContext)
        return SyncNotifications.foregroundInfo(
            applicationContext,
            percent = 0,
            stage = applicationContext.getString(R.string.sync_stage_preparing),
        )
    }

    companion object {
        const val STAGING_DIR_NAME: String = "sync-staging"
        const val MAX_WORKER_RETRIES: Int = 3
        const val OUTPUT_TRIGGER: String = "output_trigger"
        const val OUTPUT_ROUTES: String = "output_routes"
        const val OUTPUT_STOPS: String = "output_stops"
        const val OUTPUT_DURATION_MS: String = "output_duration_ms"

        private const val UI_UPDATE_INTERVAL_NANOS: Long = 500_000_000L
        private const val PERIODIC_SKIP_WINDOW_MS: Long = 2L * 24L * 60L * 60L * 1000L

        /** Сериализует одновременные запуски ручного и периодического воркеров в процессе. */
        private val syncMutex = Mutex()
    }
}
