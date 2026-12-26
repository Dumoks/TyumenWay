package ru.tyumen.way.data.map

import android.content.Context
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition

/**
 * Дисковый кэш тайлов карты:
 *  - увеличивает ambient-кэш MapLibre до 100 МБ (все просмотренные тайлы сохраняются
 *    на диск и доступны без сети);
 *  - один раз создаёт офлайн-регион центральной части Тюмени (зум 10–15) и
 *    докачивает его при каждом запуске, пока загрузка не завершится.
 *
 * Регион хранится в офлайн-базе MapLibre и переживает перезапуски приложения.
 * Если сети нет, загрузка просто продолжится при следующем запуске.
 */
class OfflineTileCacheManager(context: Context) {

    private val appContext: Context = context.applicationContext

    /** Вызывается один раз при старте приложения (на главном потоке). */
    fun configure() {
        val manager = runCatching { OfflineManager.getInstance(appContext) }.getOrNull() ?: return
        runCatching {
            manager.setMaximumAmbientCacheSize(AMBIENT_CACHE_BYTES, null)
        }
        runCatching { ensureCityRegion(manager) }
    }

    private fun ensureCityRegion(manager: OfflineManager) {
        manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                val existing = offlineRegions?.firstOrNull { region ->
                    region.metadata.decodeToString() == REGION_METADATA
                }
                if (existing != null) {
                    resumeIfNeeded(existing)
                } else {
                    createRegion(manager)
                }
            }

            override fun onError(error: String) {
                createRegion(manager)
            }
        })
    }

    private fun createRegion(manager: OfflineManager) {
        // Центральная часть Тюмени: векторные тайлы и шрифт для подписей.
        val bounds = LatLngBounds.Builder()
            .include(LatLng(57.205, 65.670))
            .include(LatLng(57.095, 65.435))
            .build()
        val definition = OfflineTilePyramidRegionDefinition(
            STYLE_URI,
            bounds,
            MIN_OFFLINE_ZOOM,
            MAX_OFFLINE_ZOOM,
            appContext.resources.displayMetrics.density,
        )
        runCatching {
            manager.createOfflineRegion(
                definition,
                REGION_METADATA.toByteArray(Charsets.UTF_8),
                object : OfflineManager.CreateOfflineRegionCallback {
                    override fun onCreate(offlineRegion: OfflineRegion) {
                        resumeIfNeeded(offlineRegion)
                    }

                    override fun onError(error: String) {
                        // При ошибке создания региона продолжает работать ambient-кэш.
                    }
                },
            )
        }
    }

    private fun resumeIfNeeded(region: OfflineRegion) {
        runCatching {
            region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                override fun onStatus(status: OfflineRegionStatus?) {
                    if (status == null || status.isComplete) return
                    region.setObserver(object : OfflineRegion.OfflineRegionObserver {
                        private var reportedTiles = false

                        override fun onStatusChanged(status: OfflineRegionStatus) {
                            if (status.completedTileCount > 0 && !reportedTiles) {
                                reportedTiles = true
                                android.util.Log.i("TyumenMap", "Offline region: tiles available")
                            }
                            if (status.isComplete) {
                                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                            }
                        }

                        override fun onError(error: OfflineRegionError) {
                            // Сеть недоступна или сервер тайлов временно не отвечает:
                            // незавершённый регион докачается при следующем запуске.
                        }

                        override fun mapboxTileCountLimitExceeded(limit: Long) {
                            region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                        }
                    })
                    region.setDownloadState(OfflineRegion.STATE_ACTIVE)
                }

                override fun onError(error: String?) {
                    // Состояние региона недоступно — повторная попытка при следующем запуске.
                }
            })
        }
    }

    companion object {
        /** Локальный стиль в assets, используемый и для карты, и для офлайн-региона. */
        // Для local:// обработчик NativeHttpRequest читает файлы из assets/integration/.
        private const val STYLE_NAME = "tyumen_style.json"
        const val STYLE_ASSET = "integration/$STYLE_NAME"
        private const val STYLE_URI = "local://$STYLE_NAME"

        const val REGION_METADATA: String = "tyumen-city-vector-v3"
        const val MIN_OFFLINE_ZOOM: Double = 10.0
        const val MAX_OFFLINE_ZOOM: Double = 15.0
        const val AMBIENT_CACHE_BYTES: Long = 100L * 1024L * 1024L
    }
}
