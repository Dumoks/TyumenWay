package ru.tyumen.way.util

import java.util.Locale

/**
 * Утилиты для точного времени прибытия в формате ЧЧ:мм (24-часовой цикл).
 */
object TransitTime {
    const val MINUTES_PER_DAY: Int = 24 * 60

    /**
     * Разбирает строку вида "06:42" в минуты от начала суток.
     * Возвращает null для некорректных значений.
     */
    fun parseMinutes(raw: String): Int? {
        val value = raw.trim()
        val separator = value.indexOf(':')
        if (separator <= 0 || separator != value.lastIndexOf(':')) return null

        val hours = value.substring(0, separator).toIntOrNull() ?: return null
        val minutes = value.substring(separator + 1).toIntOrNull() ?: return null
        if (hours !in 0..23 || minutes !in 0..59) return null
        return hours * 60 + minutes
    }

    /** Форматирует минуты от начала суток в "ЧЧ:мм". */
    fun format(minutes: Int): String {
        val safe = ((minutes % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        return String.format(Locale.US, "%02d:%02d", safe / 60, safe % 60)
    }

    /** Приводит время к каноническому виду "ЧЧ:мм" либо возвращает null. */
    fun normalize(raw: String): String? = parseMinutes(raw)?.let(::format)

    /**
     * Оставляет только корректное время, убирает дубликаты и сортирует по возрастанию.
     */
    fun normalizeList(times: List<String>): List<String> =
        times.asSequence()
            .mapNotNull(::normalize)
            .distinct()
            .sorted()
            .toList()

    /** Преобразует список времени в компактную строку для хранения в SQLite. */
    fun join(times: List<String>): String = normalizeList(times).joinToString(separator = ",")

    /** Разбирает строку "06:42,07:16" обратно в список. */
    fun split(csv: String): List<String> =
        if (csv.isBlank()) emptyList() else csv.split(',').mapNotNull(::normalize)
}
