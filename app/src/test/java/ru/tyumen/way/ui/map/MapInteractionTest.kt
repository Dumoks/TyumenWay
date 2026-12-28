package ru.tyumen.way.ui.map

import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.tyumen.way.data.location.DeviceLocation

class MapInteractionTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun controlsStayHiddenUntilHalfASecondAfterLastGesture() = runTest {
        val buttons = CameraControls(this)
        assertTrue(buttons.visible)
        buttons.onMoveStarted()
        assertFalse(buttons.visible)
        buttons.onIdle()
        advanceTimeBy(450L)
        buttons.onMoveStarted()
        advanceTimeBy(500L)
        assertFalse(buttons.visible)
        buttons.onIdle()
        advanceTimeBy(499L)
        assertFalse(buttons.visible)
        advanceTimeBy(1L)
        runCurrent()
        assertTrue(buttons.visible)
    }

    @Test
    fun lateCachedLocationCannotOverrideANewerFix() {
        val position = UserPosition { 200L }
        val cached = DeviceLocation(57.15, 65.52, null, 100L)
        val new = cached.copy(lat = 57.16, elapsedNanos = 200L)
        assertEquals(new.lat, position.accept(new)?.lat)
        assertNull(position.accept(cached))
        position.clear()
        assertEquals(cached.lat, position.accept(cached)?.lat)
    }

    @Test
    fun cameraUsesCurrentStateAndAccountsForPlaceCard() {
        val state = MapUiState(today = LocalDate.now())
        assertNull(state.userCameraCommand())
        val located = state.copy(userLocation = UserLocation(57.12, 65.56, 10f))
        val expected = MapCommand.FlyTo(57.12, 65.56, 15.5)
        assertEquals(expected, located.userCameraCommand())
        val withCard = located.copy(sheet = SheetMode.Place(TyumenPlace.CRYSTAL))
        assertEquals(expected.copy(bottomPaddingDp = PLACE_CARD_HEIGHT_DP), withCard.userCameraCommand())
    }
}
