package ru.tyumen.way.ui.map

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import ru.tyumen.way.data.location.DeviceLocation

class UserPositionTest {
    private val second = 1_000_000_000L
    private var now = 100 * second
    private val position = UserPosition { now }
    private val start = DeviceLocation(57.15, 65.52, 35f, now, "gps")

    @Test fun rejectsCellTowerAndAllowsAccuracyBoundary() {
        val cell = start.copy(provider = "network", accuracyMeters = 2500f)
        assertNull(position.accept(cell))
        assertNotNull(position.accept(cell.copy(accuracyMeters = 120f)))
    }

    @Test fun rejectsExpiredCacheEvenOnFirstFix() {
        val cached = start.copy(elapsedNanos = now - 30 * second)
        assertNull(position.accept(cached.copy(elapsedNanos = cached.elapsedNanos - 1)))
        assertNotNull(position.accept(cached))
    }

    @Test fun protectsGpsUntilTwentySeconds() {
        assertNotNull(position.accept(start))
        now += 19 * second
        val cell = start.copy(provider = "network", accuracyMeters = 36f, elapsedNanos = now)
        assertNull(position.accept(cell))
        assertNotNull(position.accept(cell.copy(accuracyMeters = 30f)))
        now += second
        assertNotNull(position.accept(cell.copy(elapsedNanos = now)))
    }

    @Test fun rejectsJumpWithoutMovingReferencePoint() {
        assertNotNull(position.accept(start))
        now += 21 * second
        val jump = start.copy(lon = 65.75, accuracyMeters = 70f, elapsedNanos = now, provider = "network")
        assertNull(position.accept(jump))
        now += second
        assertNotNull(position.accept(jump.copy(lon = 65.53, elapsedNanos = now)))
        assertNotNull(position.accept(jump.copy(accuracyMeters = 50f, elapsedNanos = now)))
    }

    @Test fun protectsPreciseFusedFixAndResetsOnClear() {
        val fused = start.copy(provider = "fused")
        assertNotNull(position.accept(fused))
        now += second
        val coarse = fused.copy(accuracyMeters = 90f, elapsedNanos = now)
        assertNull(position.accept(coarse))
        position.clear()
        assertNotNull(position.accept(coarse))
    }
}
