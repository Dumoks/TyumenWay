package ru.tyumen.way.data.sync

import android.app.Application
import androidx.room.Room
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import ru.tyumen.way.data.local.AppDatabase
import ru.tyumen.way.data.local.RouteType
import ru.tyumen.way.data.local.SyncStatus
import ru.tyumen.way.data.remote.NetworkModule
import ru.tyumen.way.domain.ScheduleResolver
import ru.tyumen.way.util.DayMask

/**
 * Полный интеграционный прогон синхронизации against live API Тюменьгортранса
 * с реальной Room (in-memory) под Robolectric.
 *
 * По умолчанию пропускается, чтобы обычные unit-тесты не зависели от сети.
 * Запуск вручную:
 *   ./gradlew :app:testDebugUnitTest --tests "*LiveSyncIntegrationTest*" -DliveSync=true
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LiveSyncIntegrationTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var database: AppDatabase

    @Before
    fun setUp() {
        assumeTrue("Live-тест запускается только с -DliveSync=true", System.getProperty("liveSync") == "true")
        val context = RuntimeEnvironment.getApplication()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        if (::database.isInitialized) {
            database.close()
        }
    }

    @Test
    fun fullSync_populatesDatabaseAndQueriesReturnConsistentOfflineData() = runBlocking {
        val engine = SyncEngine(
            api = NetworkModule.createApi(),
            database = database,
            stagingRoot = temporaryFolder.newFolder("staging"),
        )
        val progressUpdates = CopyOnWriteArrayList<SyncProgress>()

        val report = engine.sync { progress -> progressUpdates += progress }
        println("LIVE SYNC REPORT: $report")
        println("Progress updates: ${progressUpdates.size}, percents=${progressUpdates.map { it.percent }.distinct().sorted()}")

        assertTrue("Остановок должно быть больше 1000", report.stopsCount > 1000)
        assertTrue("Маршрутов должно быть больше 100", report.routesCount > 100)
        assertTrue("Строк расписания должно быть много", report.scheduleRowsCount > 20_000)
        assertTrue("Участков геометрии должно быть много", report.geometrySegmentsCount > 1_000)
        assertTrue(report.horizonStart < report.horizonEnd)
        assertTrue(progressUpdates.isNotEmpty())
        assertTrue(progressUpdates.all { it.percent in 0..100 })
        assertEquals(100, progressUpdates.last().percent)

        val dao = database.transitDao()
        val meta = dao.getMeta()!!
        assertEquals(SyncStatus.SUCCESS, meta.lastStatus)
        assertEquals(report.stopsCount, meta.stopsCount)
        assertEquals(report.routesCount, meta.routesCount)
        assertEquals(report.scheduleRowsCount, meta.scheduleRowsCount)
        assertEquals(report.geometrySegmentsCount, meta.geometrySegmentsCount)

        val allRoutes = dao.getAllRoutes()
        println(
            "Route types: BUS=${allRoutes.count { it.type == RouteType.BUS }}, " +
                "MINIBUS=${allRoutes.count { it.type == RouteType.MINIBUS }}",
        )
        assertTrue(allRoutes.any { it.type == RouteType.BUS })
        assertTrue(allRoutes.any { it.type == RouteType.MINIBUS })
        assertTrue(allRoutes.all { it.direction0Name.isNotBlank() && it.direction1Name.isNotBlank() })
        println("Example route: ${allRoutes.first { it.number == "14" }}")

        // Поиск по нормализованному запросу (ё → е, регистр не важен).
        val search = dao.searchStops("сити", 20).first()
        println("Search 'сити': " + search.take(5).map { "${it.stop.name} (${it.routesCount})" })
        assertTrue(search.any { it.stop.name.contains("Сити", ignoreCase = true) })

        val streetSearch = dao.searchStops("республики", 20).first()
        println("Search 'республики': ${streetSearch.size} results")
        assertTrue(streetSearch.isNotEmpty())

        // Маршруты на остановке + расписание внутри горизонта и вне его.
        val stop = dao.getStop(741) ?: search.first { it.routesCount > 0 }.stop
        val routesAtStop = dao.getRoutesAtStop(stop.id)
        println("Stop #${stop.id} '${stop.name}': ${routesAtStop.size} route-directions")
        assertTrue(routesAtStop.isNotEmpty())
        assertTrue(routesAtStop.all { it.route.id == it.route.id && it.stopIndex >= 0 })

        val horizonDate = LocalDate.parse(meta.horizonStart!!).plusDays(2)
        var candidates = dao.getScheduleCandidates(stop.id, horizonDate.toString(), DayMask.bitFor(horizonDate))
        var schedule = ScheduleResolver.resolve(candidates, horizonDate)
        if (schedule.entries.isEmpty()) {
            val altDate = LocalDate.parse(meta.horizonEnd!!)
            candidates = dao.getScheduleCandidates(stop.id, altDate.toString(), DayMask.bitFor(altDate))
            schedule = ScheduleResolver.resolve(candidates, altDate)
            assertTrue("На остановке должен быть хотя бы один день с расписанием", schedule.entries.isNotEmpty())
        }
        println(
            "Schedule for ${schedule.date}: entries=${schedule.entries.size}, fallback=${schedule.usesWeekdayFallback}, " +
                "first=${schedule.entries.firstOrNull()?.let { "${it.routeNumber}: ${it.allDepartureTimes.take(6)}" }}",
        )
        assertFalse(schedule.usesWeekdayFallback)
        assertTrue(schedule.entries.all { it.allDepartureTimes.isNotEmpty() })

        val futureDate = LocalDate.parse(meta.horizonEnd!!).plusDays(5)
        val futureCandidates = dao.getScheduleCandidates(stop.id, futureDate.toString(), DayMask.bitFor(futureDate))
        val futureSchedule = ScheduleResolver.resolve(futureCandidates, futureDate)
        println("Future ${futureDate}: entries=${futureSchedule.entries.size}, fallback=${futureSchedule.usesWeekdayFallback}")
        assertTrue(futureSchedule.entries.isNotEmpty())
        assertTrue(futureSchedule.usesWeekdayFallback)

        // Геометрия и порядок остановок для первого маршрута.
        val option = routesAtStop.first()
        val geometry = dao.getRouteGeometry(option.route.id, option.direction)
        val routeStops = dao.getRouteStops(option.route.id, option.direction)
        println("Route ${option.route.number} dir=${option.direction}: geometry segments=${geometry.size}, stops=${routeStops.size}")
        assertTrue(geometry.isNotEmpty())
        assertTrue(geometry.all { it.pointCount >= 2 && it.points.contains(';') })
        assertTrue(routeStops.isNotEmpty())

        // Точные даты-исключения и базовые строки по дням недели присутствуют в базе.
        val exactRows = database.scalarLong("SELECT COUNT(*) FROM schedules WHERE serviceDate IS NOT NULL")
        val baselineRows = database.scalarLong("SELECT COUNT(*) FROM schedules WHERE serviceDate IS NULL")
        val distinctDates = database.scalarLong("SELECT COUNT(DISTINCT serviceDate) FROM schedules WHERE serviceDate IS NOT NULL")
        println("Schedule rows: baseline=$baselineRows, exactDate=$exactRows, distinctOverrideDates=$distinctDates")
        assertTrue(baselineRows > 0)
        assertTrue(exactRows > 0)
        assertTrue(distinctDates > 0)

        // Проверяем, что покрыты все даты горизонта (в serviceDates маршрутов).
        val allServiceDates = allRoutes.flatMap { it.serviceDates.split(',') }.filter { it.isNotBlank() }.toSet()
        println("Service dates in horizon: ${allServiceDates.size} (${allServiceDates.minOrNull()} .. ${allServiceDates.maxOrNull()})")
        assertEquals(meta.horizonStart, allServiceDates.minOrNull())
        assertEquals(meta.horizonEnd, allServiceDates.maxOrNull())

        println("LIVE SYNC TEST PASSED")
    }

    private fun AppDatabase.scalarLong(sql: String): Long =
        openHelper.readableDatabase.query(sql).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        }
}
