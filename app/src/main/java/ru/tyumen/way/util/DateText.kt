package ru.tyumen.way.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Форматирование дат, времени и длительностей для русского интерфейса. */
object DateText {
    private val RU_LOCALE: Locale = Locale.forLanguageTag("ru-RU")

    private val dateTimeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", RU_LOCALE)
    private val dayMonthFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMMM", RU_LOCALE)
    private val dayMonthShortFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMM", RU_LOCALE)
    private val weekdayShortFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("EE", RU_LOCALE)

    fun formatDateTime(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMillis).atZone(zone).format(dateTimeFormatter)

    /** «25 декабря» */
    fun formatDayMonth(date: LocalDate): String = date.format(dayMonthFormatter)

    /** «25 дек» */
    fun formatDayMonthShort(date: LocalDate): String =
        date.format(dayMonthShortFormatter).removeSuffix(".")

    /** «пт» */
    fun formatWeekdayShort(date: LocalDate): String =
        date.format(weekdayShortFormatter).removeSuffix(".")

    /** «1 мин 20 с», «45 с», «2 мин». */
    fun formatDuration(durationMillis: Long): String {
        val totalSeconds = (durationMillis / 1000L).coerceAtLeast(0L)
        if (totalSeconds < 60L) return "$totalSeconds с"
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return if (seconds == 0L) "$minutes мин" else "$minutes мин $seconds с"
    }
}
