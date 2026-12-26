package ru.tyumen.way.di

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import ru.tyumen.way.data.live.LiveTransitRepository
import ru.tyumen.way.data.local.AppDatabase
import ru.tyumen.way.data.location.LocationProvider
import ru.tyumen.way.data.map.OfflineTileCacheManager
import ru.tyumen.way.data.network.NetworkMonitor
import ru.tyumen.way.data.remote.NetworkModule
import ru.tyumen.way.data.remote.TyumenTransportApi
import ru.tyumen.way.data.repository.SettingsRepository
import ru.tyumen.way.data.repository.TransitRepository
import ru.tyumen.way.data.sync.RouteRefreshService
import ru.tyumen.way.data.sync.SyncNotifications
import ru.tyumen.way.data.sync.SyncScheduler
import ru.tyumen.way.data.sync.SyncWorkKeys

/**
 * Ручной DI-контейнер приложения (без Hilt — меньше APK и быстрее сборка).
 */
class AppContainer(context: Context) {

    private val appContext: Context = context.applicationContext

    val database: AppDatabase = AppDatabase.create(appContext)

    /** Сетевой клиент фоновой синхронизации (длинные таймауты, высокая конкурентность). */
    val api: TyumenTransportApi = NetworkModule.createApi()

    /** Сетевой клиент коротких онлайн-опросов (/prediction/, /car/). */
    val liveApi: TyumenTransportApi = NetworkModule.createLiveApi()

    val networkMonitor: NetworkMonitor = NetworkMonitor(appContext)

    val transitRepository: TransitRepository = TransitRepository(database.transitDao())

    /** Точечное обновление выбранного маршрута на дату (без полной синхронизации). */
    val routeRefreshService: RouteRefreshService = RouteRefreshService(
        api = api,
        database = database,
    )

    val liveTransitRepository: LiveTransitRepository = LiveTransitRepository(
        api = liveApi,
        dao = database.transitDao(),
        networkMonitor = networkMonitor,
    )

    val settingsRepository: SettingsRepository = SettingsRepository(appContext)

    val locationProvider: LocationProvider = LocationProvider(appContext)

    val syncScheduler: SyncScheduler = SyncScheduler(appContext)

    private val offlineTileCacheManager: OfflineTileCacheManager = OfflineTileCacheManager(appContext)

    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val workManager: WorkManager = WorkManager.getInstance(appContext)

    /** Поток состояний разовой синхронизации (кнопка «Обновить базу» и первичная загрузка). */
    val manualSyncWork: Flow<List<WorkInfo>> =
        workManager.getWorkInfosForUniqueWorkFlow(SyncWorkKeys.UNIQUE_MANUAL_WORK)

    /** Поток состояний периодической синхронизации (раз в 7 дней). */
    val periodicSyncWork: Flow<List<WorkInfo>> =
        workManager.getWorkInfosForUniqueWorkFlow(SyncWorkKeys.UNIQUE_PERIODIC_WORK)

    /**
     * Вызывается один раз при старте процесса (главный поток):
     *  - создаёт канал уведомлений;
     *  - настраивает дисковый ambient-кэш тайлов и ставит в очередь офлайн-регион Тюмени;
     *  - регистрирует периодическую синхронизацию (первый запуск через 7 дней);
     *  - если база пуста, сразу ставит первичную загрузку (при наличии сети).
     */
    fun initialize() {
        SyncNotifications.ensureChannel(appContext)
        offlineTileCacheManager.configure()
        applicationScope.launch {
            syncScheduler.schedulePeriodic()
            if (database.transitDao().countStops() == 0) {
                syncScheduler.syncNow(SyncWorkKeys.TRIGGER_INITIAL)
            }
        }
    }

    fun syncNow() {
        syncScheduler.syncNow(SyncWorkKeys.TRIGGER_MANUAL)
    }
}
