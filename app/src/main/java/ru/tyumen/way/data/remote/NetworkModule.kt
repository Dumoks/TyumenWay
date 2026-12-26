package ru.tyumen.way.data.remote

import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import ru.tyumen.way.BuildConfig

/** Сборка сетевого стека: JSON, OkHttp и Retrofit. */
object NetworkModule {

    val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        encodeDefaults = true
        isLenient = true
    }

    fun createOkHttpClient(): OkHttpClient {
        val dispatcher = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 16
        }
        return OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(75, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("User-Agent", "TyumenWay/${BuildConfig.VERSION_NAME} (Android)")
                    .header("Accept", "application/json")
                    .build()
                chain.proceed(request)
            }
            .build()
    }

    fun createApi(
        baseUrl: String = BuildConfig.API_BASE_URL,
        client: OkHttpClient = createOkHttpClient(),
        json: Json = this.json,
    ): TyumenTransportApi {
        val retrofit = Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
        return retrofit.create(TyumenTransportApi::class.java)
    }

    /**
     * Клиент для коротких онлайн-опросов (/prediction/, /car/): жёсткие таймауты,
     * чтобы зависший запрос не задерживал следующий тик 10-секундного цикла.
     */
    fun createLiveApi(baseUrl: String = BuildConfig.API_BASE_URL): TyumenTransportApi {
        val dispatcher = Dispatcher().apply {
            maxRequests = 16
            maxRequestsPerHost = 4
        }
        val client = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("User-Agent", "TyumenWay/${BuildConfig.VERSION_NAME} (Android)")
                    .header("Accept", "application/json")
                    .build()
                chain.proceed(request)
            }
            .build()
        return createApi(baseUrl = baseUrl, client = client, json = json)
    }
}
