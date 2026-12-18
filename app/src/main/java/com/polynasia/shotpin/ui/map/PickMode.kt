package com.polynasia.shotpin.ui.map

import com.polynasia.shotpin.model.GeoPoint
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

/**
 * When the map counts as "away" from the user, so the crosshair replaces "Pin here".
 * Measured on screen, not in meters: what matters is whether the user's dot is visibly off
 * the center at the current zoom.
 */
internal object PickMode {
    /** The own position must be further than this share of the shorter map side from the center. */
    const val AWAY_SHARE = 0.25

    fun isAway(center: GeoPoint, own: GeoPoint, zoom: Float, mapShortSideDp: Float): Boolean =
        screenDistanceDp(center, own, zoom) > mapShortSideDp * AWAY_SHARE

    /** Web Mercator, as Google Maps draws it: the world is 256 dp wide at zoom 0. */
    fun screenDistanceDp(a: GeoPoint, b: GeoPoint, zoom: Float): Double {
        val worldDp = 256.0 * 2.0.pow(zoom.toDouble())
        return hypot((mercatorX(a) - mercatorX(b)) * worldDp, (mercatorY(a) - mercatorY(b)) * worldDp)
    }

    private fun mercatorX(p: GeoPoint) = (p.longitude + 180.0) / 360.0

    private fun mercatorY(p: GeoPoint): Double {
        val s = sin(p.latitude.coerceIn(-85.0, 85.0) * PI / 180.0)
        return 0.5 - ln((1 + s) / (1 - s)) / (4 * PI)
    }
}
