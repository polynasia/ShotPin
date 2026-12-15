package com.polynasia.shotpin.share

import com.polynasia.shotpin.model.GeoPoint
import java.util.Locale

object MapsLinks {
    /** Coordinates always with a dot as decimal separator, whatever the device locale. */
    fun coordinates(point: GeoPoint): String =
        String.format(Locale.ROOT, "%.6f,%.6f", point.latitude, point.longitude)

    /** Universal Google Maps URL; opens the Maps app if installed, else the browser. */
    fun googleMapsUrl(point: GeoPoint): String =
        "https://www.google.com/maps/search/?api=1&query=${coordinates(point)}"

    /** geo: URI with a pin label, understood by most map apps. */
    fun geoUri(point: GeoPoint, label: String): String {
        val coords = coordinates(point)
        val query = if (label.isBlank()) coords else "$coords(${encode(label)})"
        return "geo:$coords?q=$query"
    }

    private fun encode(text: String): String =
        java.net.URLEncoder.encode(text.trim(), "UTF-8").replace("+", "%20")
}
