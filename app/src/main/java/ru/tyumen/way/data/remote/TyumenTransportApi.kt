package ru.tyumen.way.data.remote

import retrofit2.http.GET
import retrofit2.http.Query

/**
 * REST-интерфейс открытого API Тюменьгортранса (api.tgt72.ru/api/v5).
 *
 * Используется только для фоновой синхронизации офлайн-базы. После успешной
 * синхронизации все экраны работают исключительно с Room.
 */
interface TyumenTransportApi {

    /** Полный список остановок Тюмени с координатами. */
    @GET("checkpoint/")
    suspend fun getCheckpoints(): ApiListResponse<CheckpointDto>

    /** Маршруты, работающие в горизонте планирования (начиная с сегодняшнего дня). */
    @GET("routesforsearch/")
    suspend fun getRoutesForSearch(@Query("date") date: String = "today"): ApiListResponse<RouteDto>

    /** Категории маршрутов (Городской / Пригородный / Садоводческий). */
    @GET("route/")
    suspend fun getRouteKinds(): ApiListResponse<RouteKindDto>

    /** Порядок остановок маршрута в обоих направлениях. */
    @GET("routecheckpoint/")
    suspend fun getRouteCheckpoints(@Query("route_id") routeId: Int): ApiListResponse<RouteCheckpointDto>

    /** Геометрия (нитка) маршрута для отрисовки на карте. */
    @GET("sequence/")
    suspend fun getSequence(@Query("route_id") routeId: Int): ApiListResponse<RouteSequenceDto>

    /**
     * Расписание маршрута на дату по всем его остановкам и направлениям.
     * Без параметра checkpoint_id сервер возвращает полный набор строк маршрута.
     */
    @GET("times/")
    suspend fun getTimes(
        @Query("date") date: String,
        @Query("route_id") routeId: Int,
        @Query("show_intervals") showIntervals: Int = 1,
    ): ApiListResponse<TimesEntryDto>

    /**
     * Живой прогноз прибытия на остановку (по всем маршрутам или по одному).
     * Возвращает ближайшие экипажи с бортовым car_id, расстоянием и временем прибытия.
     */
    @GET("prediction/")
    suspend fun getPredictionByStop(
        @Query("checkpoint_id") checkpointId: Int,
        @Query("route_id") routeId: Int? = null,
    ): PredictionResponse

    /**
     * Живой прогноз по всему маршруту: для каждой остановки — приближающиеся экипажи.
     * Используется одновременно для прогноза на выбранной остановке и для расчёта
     * онлайн-положения автобусов вдоль геометрии маршрута.
     */
    @GET("prediction/")
    suspend fun getPredictionByRoute(
        @Query("route_id") routeId: Int,
    ): PredictionResponse

    /** Справочник транспортных средств: car_id → государственный номер. */
    @GET("car/")
    suspend fun getCars(): ApiListResponse<CarDto>
}
