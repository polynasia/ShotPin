package com.polynasia.shotpin.location

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.atan2

/** Viewing direction from the phone's sensors; an interface so tests can fake it. */
interface HeadingSource {
    fun hasCompass(): Boolean

    /**
     * Where the phone points now, degrees clockwise from magnetic north; null without compass
     * or reading in time.
     */
    suspend fun magneticHeading(): Float?

    /** [magnetic] turned to true north with the declination at [at]. */
    fun trueHeading(magnetic: Float, at: GeoPoint): Float
}

class CompassHeading(context: Context) : HeadingSource {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val rotation = sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    override fun hasCompass(): Boolean = rotation != null

    override suspend fun magneticHeading(): Float? {
        val sensor = rotation ?: return null
        val manager = sensors ?: return null
        val vector = withTimeoutOrNull(TIMEOUT_MILLIS) {
            suspendCancellableCoroutine<FloatArray> { cont ->
                var events = 0
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        // The first events after registering can still carry an old orientation.
                        if (++events < SETTLE_EVENTS || !cont.isActive) return
                        manager.unregisterListener(this)
                        cont.resume(event.values.clone())
                    }

                    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
                }
                manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
                cont.invokeOnCancellation { manager.unregisterListener(listener) }
            }
        } ?: return null
        return Compass.magneticHeading(vector)
    }

    override fun trueHeading(magnetic: Float, at: GeoPoint): Float {
        val declination = GeomagneticField(
            at.latitude.toFloat(),
            at.longitude.toFloat(),
            0f,
            System.currentTimeMillis(),
        ).declination
        return Compass.normalize(magnetic + declination)
    }

    private companion object {
        const val TIMEOUT_MILLIS = 1_000L
        const val SETTLE_EVENTS = 3
    }
}

internal object Compass {
    /**
     * Magnetic heading from a rotation vector. Held upright (tilted more than about 45°), the
     * back camera's direction counts, as when aiming at a subject; held flat, the phone's top.
     */
    fun magneticHeading(rotationVector: FloatArray): Float {
        val r = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(r, rotationVector)
        // Rows of r: world east, north, up; columns: device x, y, z.
        val upright = abs(r[8]) < UPRIGHT_UP_COMPONENT
        val (east, north) = if (upright) -r[2] to -r[5] else r[1] to r[4]
        return normalize(Math.toDegrees(atan2(east, north).toDouble()).toFloat())
    }

    fun normalize(degrees: Float): Float = ((degrees % 360f) + 360f) % 360f

    /** cos(45°): the screen's normal points less than this much up when held upright. */
    private const val UPRIGHT_UP_COMPONENT = 0.7071f
}

/** "N", "NE", ... for a heading; eight sectors of 45°. */
fun compassPoint(degrees: Float): String =
    COMPASS_POINTS[(((Compass.normalize(degrees) + 22.5f) / 45f).toInt()) % 8]

/** Headings the editor offers, in order: N, NE, ... NW. */
val COMPASS_POINTS = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
