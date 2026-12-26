package ru.tyumen.way.util

import java.text.NumberFormat
import java.util.Locale

/** Форматирование чисел с разделителями разрядов для русского интерфейса. */
object NumberText {
    private val RU_LOCALE: Locale = Locale.forLanguageTag("ru-RU")

    fun format(value: Int): String = NumberFormat.getIntegerInstance(RU_LOCALE).format(value.toLong())

    fun format(value: Long): String = NumberFormat.getIntegerInstance(RU_LOCALE).format(value)
}
