package ru.tyumen.way.domain

import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DepartureCalculatorTest {

    @Test
    fun upcoming_returnsNextThreeDeparturesIncludingCurrentMinute() {
        val times = listOf("06:00", "07:00", "07:30", "08:00", "08:15", "09:00")
        val result = DepartureCalculator.upcoming(times = times, nowMinutes = 7 * 60 + 30, limit = 3)

        assertEquals(listOf("07:30", "08:00", "08:15"), result.map { it.time })
        assertEquals(listOf(0, 30, 45), result.map { it.minutesLeft })
    }

    @Test
    fun upcoming_returnsEmptyWhenAllDeparturesPassed() {
        val result = DepartureCalculator.upcoming(listOf("06:00", "07:00"), nowMinutes = 22 * 60, limit = 3)
        assertTrue(result.isEmpty())
    }

    @Test
    fun upcoming_respectsLimitAndSkipsInvalidEntries() {
        val result = DepartureCalculator.upcoming(
            times = listOf("bad", "10:00", "10:05", "10:10", "10:15"),
            nowMinutes = 9 * 60,
            limit = 2,
        )
        assertEquals(listOf("10:00", "10:05"), result.map { it.time })
    }

    @Test
    fun upcoming_sortsUnsortedInputAndHandlesZeroLimit() {
        val result = DepartureCalculator.upcoming(listOf("11:00", "10:00", "10:30"), nowMinutes = 9 * 60, limit = 5)
        assertEquals(listOf("10:00", "10:30", "11:00"), result.map { it.time })
        assertTrue(DepartureCalculator.upcoming(listOf("10:00"), nowMinutes = 0, limit = 0).isEmpty())
    }

    @Test
    fun nowMinutes_convertsLocalTime() {
        assertEquals(18 * 60 + 45, DepartureCalculator.nowMinutes(LocalTime.of(18, 45)))
    }
}
