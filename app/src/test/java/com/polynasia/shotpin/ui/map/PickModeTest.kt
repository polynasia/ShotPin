package com.polynasia.shotpin.ui.map

import com.polynasia.shotpin.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PickModeTest {
    @Test
    fun oneDegreeOfLongitudeAtTheEquatorAtZoomZero() {
        val d = PickMode.screenDistanceDp(GeoPoint(0.0, 0.0), GeoPoint(0.0, 1.0), 0f)
        assertEquals(256.0 / 360.0, d, 1e-9)
    }

    @Test
    fun eachZoomLevelDoublesTheDistance() {
        val a = GeoPoint(48.1, 11.5)
        val b = GeoPoint(48.101, 11.502)
        val d17 = PickMode.screenDistanceDp(a, b, 17f)
        assertEquals(2 * d17, PickMode.screenDistanceDp(a, b, 18f), 1e-6)
    }

    @Test
    fun awayOnlyBeyondAQuarterOfTheShortSide() {
        val center = GeoPoint(48.1, 11.5)
        // At zoom 19, 0.0002° of longitude is about 75 dp on screen (x is linear in Mercator).
        val near = GeoPoint(48.1, 11.5002)
        assertFalse(PickMode.isAway(center, near, 19f, mapShortSideDp = 400f))
        assertTrue(PickMode.isAway(center, near, 19f, mapShortSideDp = 280f))
    }

    @Test
    fun theSamePointIsNeverAway() {
        val p = GeoPoint(48.1, 11.5)
        assertFalse(PickMode.isAway(p, p, 21f, mapShortSideDp = 0f))
    }
}
