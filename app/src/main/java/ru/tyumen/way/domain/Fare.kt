package ru.tyumen.way.domain

import java.time.LocalDate
import java.util.Locale

enum class Payment(val title: String, private val initial: Int, private val next: Int) {
    BANK("Банковская карта / СБП", 4200, 4500),
    TTS("Транспортная карта ТТС", 4200, 4500),
    SCHOOL("Карта «Школьник»", 740, 800),
    STUDENT("Карта «Студент»", 1850, 2000),
    CASH("Наличные", 4300, 4700);

    // Times are minutes from the start of the service day, including after midnight.
    fun fare(date: LocalDate, departures: List<Int>): Int {
        var freeUntil = -1
        return departures.sumOf { minute ->
            if (this == TTS && minute <= freeUntil) {
                freeUntil = -1
                0
            } else {
                freeUntil = minute + 60
                if (date.plusDays(minute / 1440L).year >= 2027) next else initial
            }
        }
    }
}

fun Int.rubles(): String = if (this % 100 == 0) "${this / 100} ₽"
    else String.format(Locale.ROOT, "%d,%02d ₽", this / 100, this % 100)
