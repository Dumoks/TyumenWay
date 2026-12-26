package ru.tyumen.way.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TyumenPlaceTest {
    @Test
    fun searchesTitlesAddressesAndDescriptions() {
        for (place in TyumenPlace.entries) {
            for (query in listOf(place.title, place.address, place.description, "${place.lat}, ${place.lon}")) {
                assertEquals(query, listOf(place), TyumenPlace.search(query))
            }
        }
        assertEquals(TyumenPlace.CRYSTAL, TyumenPlace.search("ТРЦ кристалл").single())
        assertEquals(TyumenPlace.CITY_MALL, TyumenPlace.search(" Сити   МОЛЛ ").single())
        assertEquals(TyumenPlace.CITY_MALL, TyumenPlace.search("чаркова 60").single())
        assertEquals(TyumenPlace.SECRET, TyumenPlace.search("ВИВО").single())
    }

    @Test
    fun ignoresBlankAndRouteQueries() {
        for (query in listOf(" ", "…", "1", "57", "60", "65", "115", "Республики")) {
            assertTrue(query, TyumenPlace.search(query).isEmpty())
        }
    }

    @Test
    fun placesUseSpecifiedCoordinatesAndFocusAboveVisibilityThreshold() {
        assertEquals(
            listOf(57.1173 to 65.5494, 57.175327 to 65.656781, 57.174638 to 65.649274),
            TyumenPlace.entries.map { it.lat to it.lon },
        )
        assertEquals(13.5f, TyumenPlace.MIN_ZOOM, 0f)
        assertTrue(TyumenPlace.FOCUS_ZOOM > TyumenPlace.MIN_ZOOM)
    }
}
