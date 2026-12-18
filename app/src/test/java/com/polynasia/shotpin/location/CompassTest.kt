package com.polynasia.shotpin.location

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.cos
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class CompassTest {
    /** Rotation vector (x, y, z, w) of a rotation by [degrees] about [axis]. */
    private fun rotation(axis: FloatArray, degrees: Double): FloatArray {
        val half = Math.toRadians(degrees) / 2
        val s = sin(half).toFloat()
        return floatArrayOf(axis[0] * s, axis[1] * s, axis[2] * s, cos(half).toFloat())
    }

    private fun compose(a: FloatArray, b: FloatArray): FloatArray {
        // Quaternion product a * b, (x, y, z, w).
        val (ax, ay, az, aw) = a.toList()
        val (bx, by, bz, bw) = b.toList()
        return floatArrayOf(
            aw * bx + ax * bw + ay * bz - az * by,
            aw * by - ax * bz + ay * bw + az * bx,
            aw * bz + ax * by - ay * bx + az * bw,
            aw * bw - ax * bx - ay * by - az * bz,
        )
    }

    @Test
    fun flatPhoneHeadsWhereItsTopPoints() {
        // Flat, top to the north, then turned 90° clockwise seen from above (to the east).
        val east = rotation(floatArrayOf(0f, 0f, 1f), -90.0)
        assertEquals(90f, Compass.magneticHeading(east), 0.5f)
        assertEquals(0f, Compass.magneticHeading(floatArrayOf(0f, 0f, 0f, 1f)), 0.5f)
    }

    @Test
    fun uprightPhoneHeadsWhereItsCameraLooks() {
        // Tilted up 90° about its x axis: the back camera now looks north.
        val upright = rotation(floatArrayOf(1f, 0f, 0f), 90.0)
        assertEquals(0f, Compass.magneticHeading(upright), 0.5f)
        // The same, turned to face west.
        val west = compose(rotation(floatArrayOf(0f, 0f, 1f), 90.0), upright)
        assertEquals(270f, Compass.magneticHeading(west), 0.5f)
    }

    @Test
    fun compassPointsCoverEightSectors() {
        assertEquals("N", compassPoint(0f))
        assertEquals("N", compassPoint(359f))
        assertEquals("NE", compassPoint(47f))
        assertEquals("E", compassPoint(90f))
        assertEquals("SW", compassPoint(225f))
        assertEquals("NW", compassPoint(337f))
        assertEquals(350f, Compass.normalize(-10f))
    }
}
