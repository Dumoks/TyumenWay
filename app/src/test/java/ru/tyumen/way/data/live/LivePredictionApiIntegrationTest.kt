package ru.tyumen.way.data.live

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import ru.tyumen.way.data.remote.NetworkModule
import ru.tyumen.way.domain.live.PredictionMapper

/**
 * Проверка реальных ответов /prediction/ и /car/ через боевой Retrofit-клиент.
 * По умолчанию исключён из обычного прогона; запуск:
 *   LIVE_SYNC=true ./gradlew :app:testDebugUnitTest --tests "*LivePredictionApiIntegrationTest*"
 */
class LivePredictionApiIntegrationTest {

    @Test
    fun liveEndpoints_parseWithProductionClient() = runBlocking {
        assumeTrue("Live-тест запускается только с LIVE_SYNC=true", System.getProperty("liveSync") == "true")
        val api = NetworkModule.createLiveApi()

        val cars = api.getCars()
        println("LIVE CARS: total=${cars.total}, first=${cars.objects.firstOrNull()}")
        assertTrue(cars.objects.size > 500)
        assertTrue(cars.objects.any { it.number.isNotBlank() })

        val stopResponse = api.getPredictionByStop(741)
        val stopPredictions = PredictionMapper.mapPredictions(stopResponse, cars.objects.associateBy { it.id })
        println(
            "LIVE STOP 741: total=${stopResponse.total}, objects=${stopResponse.objects.size}, " +
                "predictions=${stopPredictions.take(3)}",
        )
        assertNotNull(stopResponse.success)
        stopResponse.objects.forEach { obj ->
            assertTrue(obj.routeId > 0 && obj.checkpointId > 0)
            obj.order.forEach { item ->
                assertTrue(item.carId > 0)
                assertTrue(item.prediction.time.isNotBlank())
            }
        }

        val routeResponse = api.getPredictionByRoute(996)
        val routePredictions = PredictionMapper.mapPredictions(routeResponse, cars.objects.associateBy { it.id })
        println(
            "LIVE ROUTE 996: total=${routeResponse.total}, objects=${routeResponse.objects.size}, " +
                "predictions=${routePredictions.take(5)}",
        )
        routeResponse.objects.forEach { obj ->
            assertTrue(obj.routeId == 996)
            assertTrue(obj.checkpointId > 0)
            obj.order.forEach { item ->
                assertTrue(item.carId > 0)
                assertTrue(item.distance >= 0.0)
            }
        }

        // Проверяем преобразование на реальном ответе: сдвигаем «сейчас» на 2 минуты
        // раньше расчётного прибытия первого экипажа (ночью сервер отдаёт только
        // устаревшие ночные прогнозы, которые в проде корректно отбрасываются).
        val sampleInfo = routeResponse.objects.firstOrNull()?.order?.firstOrNull()?.prediction
        val departure = sampleInfo?.let { PredictionMapper.parseDepartureInstant(it) }
        if (departure != null) {
            val simulatedNow = departure.toEpochMilli() - 120_000L
            val simulated = PredictionMapper.mapPredictions(
                routeResponse,
                cars.objects.associateBy { it.id },
                simulatedNow,
            )
            println("LIVE ROUTE 996 simulated mapping: ${simulated.take(3)}")
            assertTrue(simulated.isNotEmpty())
            assertTrue(simulated.any { it.etaMinutes == 2 })
            assertTrue(simulated.all { it.carNumber != null && it.arrivalTime.length == 5 })
        }

        val combined = api.getPredictionByStop(741, 1251)
        println("LIVE STOP 741 ROUTE 1251: total=${combined.total}, objects=${combined.objects.size}")
        assertNotNull(combined.success)
    }
}
