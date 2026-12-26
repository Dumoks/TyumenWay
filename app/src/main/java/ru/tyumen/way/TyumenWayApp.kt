package ru.tyumen.way

import android.app.Application
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Dispatcher
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil
import ru.tyumen.way.di.AppContainer

/**
 * Точка входа процесса: инициализирует MapLibre (OpenGL ES), создаёт DI-контейнер
 * и запускает планировщик синхронизации и дискового кэша тайлов.
 */
class TyumenWayApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // MapLibre должен быть инициализирован до создания MapView и OfflineManager.
        MapLibre.getInstance(this)
        // Локальные ресурсы не должны ждать сетевых запросов офлайн-региона.
        val local = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val asset = bundledMapAsset(request.url.encodedPath) ?: return@addInterceptor chain.proceed(request)
            val bytes = assets.open(asset).use { it.readBytes() }
            if (asset.startsWith("overview/")) android.util.Log.i("TyumenMap", "Bundled detail tile")
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(bytes.toResponseBody()).build()
        }.build()
        val network = OkHttpClient.Builder()
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = 16 })
            .readTimeout(20, TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                val response = chain.proceed(chain.request())
                if (response.isSuccessful && response.request.url.encodedPath.startsWith("/planet/")) {
                    android.util.Log.d("TyumenMap", "OpenFreeMap response received")
                }
                response
            }.build()
        HttpRequestUtil.setOkHttpClient(
            okhttp3.Call.Factory { request ->
                val bundled = request.url.host == "tiles.openfreemap.org" &&
                    bundledMapAsset(request.url.encodedPath) != null
                (if (bundled) local else network).newCall(request)
            },
        )
        container = AppContainer(this)
        container.initialize()
    }

    private fun bundledMapAsset(path: String): String? {
        val glyphs = "/fonts/Noto%20Sans%20Regular/"
        if (path.startsWith(glyphs)) {
            val file = path.removePrefix(glyphs)
            return when (file) {
                "0-255.pbf", "1024-1279.pbf", "8192-8447.pbf", "8448-8703.pbf" -> "mapfonts/$file"
                else -> null
            }
        }
        // Используем только совпадающую редакцию данных OpenFreeMap.
        val tile = path.removePrefix("/planet/20261220_080001_pt/14/")
        return when (tile) {
            "11174/5006.pbf", "11175/5009.pbf", "11180/5004.pbf", "11179/5004.pbf" -> "overview/14/$tile"
            else -> null
        }
    }
}
