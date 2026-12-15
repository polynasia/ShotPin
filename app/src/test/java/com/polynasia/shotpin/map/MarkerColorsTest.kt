package com.polynasia.shotpin.map

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkerColorsTest {
    @Test
    fun primaryHues() {
        assertEquals(0f, markerHue(0xFFFF0000.toInt()), 0.01f)
        assertEquals(120f, markerHue(0xFF00FF00.toInt()), 0.01f)
        assertEquals(240f, markerHue(0xFF0000FF.toInt()), 0.01f)
    }

    @Test
    fun negativeHueWrapsAround() {
        assertEquals(300f, markerHue(0xFFFF00FF.toInt()), 0.01f)
    }

    @Test
    fun grayHasHueZero() {
        assertEquals(0f, markerHue(0xFF757575.toInt()), 0.01f)
    }
}
