package ru.tyumen.way.util

import java.time.DayOfWeek
import java.time.LocalDate

/** Битовая маска дней недели, используемая в ScheduleEntity.dayOfWeekMask. */
object DayMask {
    /** Бит 0 — понедельник, бит 6 — воскресенье. */
    const val ALL_DAYS: Int = 0b111_1111

    private val bits: IntArray = intArrayOf(1, 2, 4, 8, 16, 32, 64)

    /** Бит для дня недели java.time (понедельник = 1 ... воскресенье = 7). */
    fun bitForIsoDay(isoDayOfWeek: Int): Int {
        require(isoDayOfWeek in 1..7) { "Некорректный день недели: $isoDayOfWeek" }
        return bits[isoDayOfWeek - 1]
    }

    /** Бит для даты. */
    fun bitFor(date: LocalDate): Int = bitForIsoDay(date.dayOfWeek.value)

    /** Бит для DayOfWeek. */
    fun bitFor(dayOfWeek: DayOfWeek): Int = bitForIsoDay(dayOfWeek.value)

    /** Индекс дня недели 0..6 (0 — понедельник). */
    fun indexOf(date: LocalDate): Int = date.dayOfWeek.value - 1

    /** Индекс дня недели 0..6 (0 — понедельник). */
    fun indexOf(dayOfWeek: DayOfWeek): Int = dayOfWeek.value - 1
}
