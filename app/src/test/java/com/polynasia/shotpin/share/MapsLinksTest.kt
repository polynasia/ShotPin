package com.polynasia.shotpin.share

import com.polynasia.shotpin.model.GeoPoint
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Locale

class MapsLinksTest {
    private lateinit var savedLocale: Locale
    private val point = GeoPoint(48.137154, 11.576124)

    @Before
    fun setUp() {
        savedLocale = Locale.getDefault()
        // German formatting uses a decimal comma, which would break the URLs.
        Locale.setDefault(Locale.GERMANY)
    }

    @After
    fun tearDown() = Locale.setDefault(savedLocale)

    @Test
    fun googleMapsUrlUsesDotDecimalsInGermanLocale() {
        assertEquals(
            "https://www.google.com/maps/search/?api=1&query=48.137154,11.576124",
            MapsLinks.googleMapsUrl(point),
        )
    }

    @Test
    fun geoUriEncodesLabel() {
        assertEquals(
            "geo:48.137154,11.576124?q=48.137154,11.576124(Old%20bridge%20%26%20river)",
            MapsLinks.geoUri(point, "Old bridge & river"),
        )
    }

    @Test
    fun geoUriWithoutLabel() {
        assertEquals("geo:-33.856800,151.215300?q=-33.856800,151.215300", MapsLinks.geoUri(GeoPoint(-33.8568, 151.2153), " "))
    }
}
