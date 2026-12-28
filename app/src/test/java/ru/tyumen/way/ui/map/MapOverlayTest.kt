package ru.tyumen.way.ui.map

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import java.time.LocalDate
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.tyumen.way.BuildConfig
import ru.tyumen.way.domain.*
import ru.tyumen.way.ui.TravelHost
import ru.tyumen.way.ui.TravelPreferences
import ru.tyumen.way.ui.TravelSettings
import ru.tyumen.way.ui.theme.TyumenWayTheme

// Release APKs must not export the Compose test host. Register it only in Robolectric.
class OverlayTestApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        org.robolectric.Shadows.shadowOf(packageManager).addActivityIfNotPresent(
            android.content.ComponentName(this, androidx.activity.ComponentActivity::class.java),
        )
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OverlayTestApplication::class, qualifiers = "ru-rRU-w360dp-h800dp")
class MapOverlayTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun surveySettingsAndFareChipSharePayment() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        TravelPreferences(app).prefs.edit().putLong("checked", System.currentTimeMillis()).apply()
        val a = GeoPoint(57.15, 65.51)
        val b = GeoPoint(57.15, 65.59)
        val stops = listOf(Station(1, "A", a, 0), Station(2, "B", b, 1))
        val line = Service(1, "1", 0, stops, listOf(intArrayOf(602, 612)))
        val trip = Raptor.plan(listOf(line), a, b, 600).single()
        compose.setContent {
            TyumenWayTheme(dynamicColor = false) {
                TravelHost {
                    androidx.compose.foundation.layout.Column {
                        TravelSettings()
                        FareChip(trip, LocalDate.of(2026, 12, 31))
                    }
                }
            }
        }
        compose.onNodeWithText("Как вы обычно оплачиваете проезд в Тюмени?").assertIsDisplayed()
        Payment.entries.forEach { compose.onNodeWithText(it.title).assertIsDisplayed() }
        compose.onNodeWithText("Пропустить").performClick()
        compose.onNodeWithText("Тариф").performClick()
        compose.onNodeWithText("Карта «Школьник»").performClick()
        compose.onNodeWithText("7,40 ₽").assertIsDisplayed()
        compose.onNodeWithText("Проезд · Карта «Школьник»").performClick()
        compose.onNodeWithText("Наличные").performClick()
        compose.onNodeWithText("43 ₽").assertIsDisplayed()
        val check = compose.onNodeWithText("Проверить обновления")
        if (BuildConfig.ENABLE_GITHUB_UPDATER) check.assertIsDisplayed() else check.assertDoesNotExist()
    }

    @Test
    fun dockOpensFocusedSearchAndReturnsToSettings() {
        var settings = false
        compose.setContent {
            var state by remember { mutableStateOf(MapUiState(today = LocalDate.now())) }
            TyumenWayTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize()) {
                    MapBottomOverlay(
                        state = state,
                        city = remember { CityData(org.robolectric.RuntimeEnvironment.getApplication().assets) },
                        onAddress = {},
                        onOpenSearch = { state = state.copy(searchActive = true) },
                        onCloseSearch = { state = state.copy(searchActive = false) },
                        onQueryChange = { state = state.copy(query = it) },
                        onStopSelected = {}, onRouteSelected = {}, onPlaceSelected = {},
                        onPlan = {}, onOpenSettings = { settings = true },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
        compose.onNodeWithContentDescription("Настройки").assertIsDisplayed()
        compose.onNodeWithText("Маршрут").assertIsDisplayed()
        compose.onNodeWithText("Поиск").performClick()
        compose.onNode(hasSetTextAction()).assertIsDisplayed().assertIsFocused().performTextInput("25")
        compose.onNodeWithText("25").assertIsDisplayed()
        compose.onNodeWithContentDescription("Закрыть поиск").performClick()
        compose.onNodeWithContentDescription("Настройки").performClick()
        compose.runOnIdle { assertTrue(settings) }
    }
}
