package ru.tyumen.way.util

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitTimeTest {

    @Test
    fun parseMinutes_acceptsValidTimes() {
        assertEquals(0, TransitTime.parseMinutes("00:00"))
        assertEquals(402, TransitTime.parseMinutes("06:42"))
        assertEquals(1439, TransitTime.parseMinutes("23:59"))
        assertEquals(305, TransitTime.parseMinutes(" 5:05 "))
    }

    @Test
    fun parseMinutes_rejectsInvalidTimes() {
        assertNull(TransitTime.parseMinutes(""))
        assertNull(TransitTime.parseMinutes("24:00"))
        assertNull(TransitTime.parseMinutes("12:60"))
        assertNull(TransitTime.parseMinutes("12-30"))
        assertNull(TransitTime.parseMinutes("12:30:00"))
        assertNull(TransitTime.parseMinutes("ab:cd"))
    }

    @Test
    fun normalize_producesCanonicalFormat() {
        assertEquals("05:05", TransitTime.normalize("5:05"))
        assertEquals("23:59", TransitTime.normalize("23:59 "))
        assertNull(TransitTime.normalize("25:00"))
    }

    @Test
    fun normalizeList_removesDuplicatesAndSorts() {
        val result = TransitTime.normalizeList(listOf("8:00", "07:05", "bad", "08:00", "06:59"))
        assertEquals(listOf("06:59", "07:05", "08:00"), result)
    }

    @Test
    fun joinAndSplit_areSymmetric() {
        val joined = TransitTime.join(listOf("08:00", "06:42", "06:42"))
        assertEquals("06:42,08:00", joined)
        assertEquals(listOf("06:42", "08:00"), TransitTime.split(joined))
        assertTrue(TransitTime.split("").isEmpty())
    }

    @Test
    fun dayMask_mapsMondayToLowestBitAndSundayToHighest() {
        assertEquals(1, DayMask.bitForIsoDay(1))
        assertEquals(2, DayMask.bitForIsoDay(2))
        assertEquals(64, DayMask.bitForIsoDay(7))
        assertEquals(4, DayMask.bitFor(LocalDate.of(2026, 12, 23)))
        assertEquals(32, DayMask.bitFor(LocalDate.of(2026, 12, 26)))
        assertEquals(64, DayMask.bitFor(LocalDate.of(2026, 12, 27)))
        assertEquals(DayMask.ALL_DAYS, DayMask.bitForIsoDay(1) or DayMask.bitForIsoDay(2) or
            DayMask.bitForIsoDay(3) or DayMask.bitForIsoDay(4) or DayMask.bitForIsoDay(5) or
            DayMask.bitForIsoDay(6) or DayMask.bitForIsoDay(7))
        assertEquals(3, DayMask.indexOf(LocalDate.of(2026, 12, 24)))
    }

    @Test
    fun textNormalizer_lowercasesReplacesYoAndCollapsesSpaces() {
        assertEquals("ручеек сити молл", TextNormalizer.normalize("  Ручеёк   СИТИ\tМолл "))
        assertEquals("ул. республики", TextNormalizer.normalize("Ул. Республики"))
    }
}
