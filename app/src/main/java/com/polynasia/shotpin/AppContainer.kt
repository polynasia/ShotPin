package com.polynasia.shotpin

import android.content.Context
import com.polynasia.shotpin.data.PhotoStore
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.export.ExportWriter
import com.polynasia.shotpin.data.db.ShotPinDatabase
import com.polynasia.shotpin.location.LocationProvider
import com.polynasia.shotpin.map.MapRenderer
import com.polynasia.shotpin.map.google.GoogleMapRenderer
import com.polynasia.shotpin.ui.filter.CategoryFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Manual dependency wiring; small enough that a DI framework would not pay off. */
class AppContainer(context: Context) {
    private val database = ShotPinDatabase.build(context)

    val spotRepository = SpotRepository(database, PhotoStore(context))
    val locationProvider = LocationProvider(context)
    val categoryFilter = CategoryFilter()
    val exportWriter = ExportWriter(context)

    /** For writes that must finish even when the screen that started them is gone. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Single switch point for the map provider. */
    val mapRenderer: MapRenderer = GoogleMapRenderer
}
