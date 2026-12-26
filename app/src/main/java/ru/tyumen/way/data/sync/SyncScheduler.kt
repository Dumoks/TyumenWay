package ru.tyumen.way.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit
import ru.tyumen.way.BuildConfig

/**
 * Планировщик синхронизации:
 *  - периодическая работа раз в 7 дней (гибкий интервал 1 день, только при наличии сети);
 *  - разовая работа по кнопке «Обновить базу» в настройках или при первом запуске.
 */
class SyncScheduler(
    context: Context,
    private val workManager: WorkManager = WorkManager.getInstance(context.applicationContext),
) {
    private val networkConstraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    /**
     * Регистрирует периодическую синхронизацию. Первый запуск — через 7 дней после
     * регистрации; начальная загрузка выполняется отдельным разовым воркером.
     * ExistingPeriodicWorkPolicy.KEEP сохраняет уже существующее расписание.
     */
    fun schedulePeriodic() {
        val intervalDays = BuildConfig.SYNC_INTERVAL_DAYS.toLong().coerceAtLeast(1L)
        val request = PeriodicWorkRequestBuilder<SyncWorker>(
            repeatInterval = intervalDays,
            repeatIntervalTimeUnit = TimeUnit.DAYS,
            flexTimeInterval = 1L,
            flexTimeIntervalUnit = TimeUnit.DAYS,
        )
            .setInitialDelay(intervalDays, TimeUnit.DAYS)
            .setInputData(workDataOf(SyncWorkKeys.TRIGGER to SyncWorkKeys.TRIGGER_PERIODIC))
            .setConstraints(networkConstraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .addTag(TAG_SYNC)
            .build()

        workManager.enqueueUniquePeriodicWork(
            SyncWorkKeys.UNIQUE_PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    /**
     * Ставит разовую синхронизацию в очередь. Если такая работа уже ожидает сеть
     * или выполняется, повторный запрос игнорируется (ExistingWorkPolicy.KEEP).
     */
    fun syncNow(trigger: String = SyncWorkKeys.TRIGGER_MANUAL) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setInputData(workDataOf(SyncWorkKeys.TRIGGER to trigger))
            .setConstraints(networkConstraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.SECONDS)
            .addTag(TAG_SYNC)
            .build()

        workManager.enqueueUniqueWork(
            SyncWorkKeys.UNIQUE_MANUAL_WORK,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    companion object {
        const val TAG_SYNC: String = "tyumen_way_sync"
    }
}
