package com.polynasia.shotpin

import android.content.Context
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.data.db.ShotPinDatabase
import com.polynasia.shotpin.location.LocationProvider
import com.polynasia.shotpin.map.MapRenderer
import com.polynasia.shotpin.map.google.GoogleMapRenderer

/** Manual dependency wiring; small enough that a DI framework would not pay off. */
class AppContainer(context: Context) {
    private val database = ShotPinDatabase.build(context)

    val spotRepository = SpotRepository(database)
    val locationProvider = LocationProvider(context)

    /** Single switch point for the map provider. */
    val mapRenderer: MapRenderer = GoogleMapRenderer
}
