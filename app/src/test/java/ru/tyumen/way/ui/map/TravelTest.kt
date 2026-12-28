package ru.tyumen.way.ui.map

import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import ru.tyumen.way.domain.*
import ru.tyumen.way.ui.apkName
import ru.tyumen.way.ui.newerVersion

class TravelTest {
    private val date = LocalDate.of(2026, 12, 31)

    @Test fun faresChangeAtLocalMidnight() {
        fun prices(day: LocalDate) = Payment.entries.map { it.fare(day, listOf(600)) }
        assertEquals(listOf(4200, 4200, 740, 1850, 4300), prices(date))
        assertEquals(listOf(4500, 4500, 800, 2000, 4700), prices(date.plusDays(1)))
        assertEquals(8700, Payment.BANK.fare(date, listOf(1439, 1440)))
        assertEquals("7,40 ₽", 740.rubles())
    }

    @Test fun onlyOneFreeBoardingWithinHour() {
        assertEquals(4200, Payment.TTS.fare(date, listOf(10, 70)))
        assertEquals(8400, Payment.TTS.fare(date, listOf(10, 71)))
        assertEquals(8400, Payment.TTS.fare(date, listOf(10, 20, 30)))
        assertEquals(12600, Payment.BANK.fare(date, listOf(10, 20, 30)))
    }

    @Test fun numericVersionsAndMatchingChannelOnly() {
        assertTrue(newerVersion("v1.10.0", "1.9.9"))
        assertFalse(newerVersion("v1.4.0", "1.4.0"))
        assertFalse(newerVersion("v2.0.0-rc", "1.4.0"))
        val files = listOf("arm64", "armv7", "universal", "galaxystore-arm64")
            .map { "TyumenWay-v1.5.0-$it-release.apk" }
        fun pick(vararg abis: String) = apkName("1.5.0", abis.toList(), files.toSet())
        assertEquals(files[0], pick("arm64-v8a", "armeabi-v7a"))
        assertEquals(files[1], pick("armeabi-v7a"))
        assertEquals(files[2], pick("x86"))
        assertNull(apkName("1.5.0", listOf("arm64-v8a"), setOf(files.last())))
    }

    @Test fun localPlacesAndBounds() {
        assertTrue(localSearch("школа 25").any { it.title.contains("25") })
        assertTrue(localSearch("Кристалл").any { it.detail.contains("Менделеева") })
        assertTrue(localSearch("тюмгу").isNotEmpty())
        assertFalse(inCity(GeoPoint(55.75, 37.61)))
    }

    @Test fun longerPathChangesBoardingAndOfflineResultsRemainDistinct() = runBlocking {
        val a = GeoPoint(57.15, 65.51)
        val b = GeoPoint(57.15, 65.59)
        val stops = listOf(Station(1, "A", a, 0), Station(2, "B", b, 1))
        val line = Service(1, "1", 0, stops, listOf(intArrayOf(602, 612), intArrayOf(610, 620)))
        val options = Raptor.plan(listOf(line), a, b, 600)
        val result = refine(options, a, b, false).single()
        assertEquals(602, result.rides.single().depart)
        val longer = result.retime(listOf(Footpath(listOf(a), 241.0), Footpath(listOf(b), 81.0)))!!
        assertEquals(610, longer.rides.single().depart)
        assertEquals(6, longer.rides.single().wait)
        assertEquals(22, longer.minutes)
    }
}
