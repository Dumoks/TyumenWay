package ru.tyumen.way.ui.map

import ru.tyumen.way.util.TextNormalizer

enum class TyumenPlace(
    val title: String,
    val description: String,
    val lat: Double,
    val lon: Double,
    val address: String,
) {
    CRYSTAL(
        "ТРЦ «Кристалл»", "Столица Восточного княжества",
        57.1173, 65.5494, "Тюмень, ул. Дмитрия Менделеева, 1А",
    ),
    CITY_MALL(
        "ТРЦ «Тюмень Сити Молл»", "Самое главное здание Тюмени",
        57.175327, 65.656781, "Тюмень, ул. Тимофея Чаркова, 60",
    ),
    SECRET(
        "Секретная точка", "Очень холодный виво юзер ❄️",
        57.174638, 65.649274, "57.174638, 65.649274",
    );

    companion object {
        const val MIN_ZOOM = 13.5f
        const val FOCUS_ZOOM = 16.0

        private val punctuation = Regex("[^а-яa-z0-9]+")
        private fun words(text: String) = TextNormalizer.normalize(text).replace(punctuation, " ").trim()

        fun search(query: String): List<TyumenPlace> {
            val key = words(query)
            if (key.length < 2 || key.all(Char::isDigit)) return emptyList()
            return entries.filter { place ->
                key in words(place.title) || key in words(place.address) ||
                    key in words(place.description) ||
                    key in words("${place.lat} ${place.lon}")
            }
        }
    }
}
