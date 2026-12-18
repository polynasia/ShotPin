package com.polynasia.shotpin.location

import com.polynasia.shotpin.model.GeoPoint

/** Compass for tests: [magnetic] is what the phone "points to"; true north = magnetic + [declination]. */
class FakeHeading(var magnetic: Float? = null, var declination: Float = 0f) : HeadingSource {
    override fun hasCompass() = magnetic != null
    override suspend fun magneticHeading() = magnetic
    override fun trueHeading(magnetic: Float, at: GeoPoint) = Compass.normalize(magnetic + declination)
}
