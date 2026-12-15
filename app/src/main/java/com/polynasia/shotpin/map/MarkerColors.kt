package com.polynasia.shotpin.map

import kotlin.math.max
import kotlin.math.min

/** Hue in degrees (0..360) of an ARGB color, for providers that tint markers by hue. */
fun markerHue(colorArgb: Int): Float {
    val r = ((colorArgb shr 16) and 0xFF) / 255f
    val g = ((colorArgb shr 8) and 0xFF) / 255f
    val b = (colorArgb and 0xFF) / 255f
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val delta = maxC - minC
    if (delta == 0f) return 0f
    val hue = when (maxC) {
        r -> 60f * (((g - b) / delta) % 6f)
        g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }
    return if (hue < 0f) hue + 360f else hue
}
