package ru.tyumen.way.util

import java.util.Locale

/**
 * Нормализация пользовательского ввода и названий остановок для поиска.
 *
 * SQLite LIKE не приводит регистр кириллицы, поэтому и сохраняемые строки,
 * и поисковый запрос приводятся к нижнему регистру, буква «ё» заменяется на «е»,
 * повторяющиеся пробелы схлопываются.
 */
object TextNormalizer {
    private val whitespaceRegex = Regex("\\s+")

    fun normalize(input: String): String =
        input.lowercase(Locale.ROOT)
            .replace('ё', 'е')
            .replace(whitespaceRegex, " ")
            .trim()
}
