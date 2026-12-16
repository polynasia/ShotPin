package com.polynasia.shotpin.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** Location access as the map needs it; an interface so ViewModel tests can fake it. */
interface LocationSource {
    fun hasPermission(): Boolean

    /** Fresh fix, falling back to the last known location; null without permission or fix. */
    suspend fun currentLocation(): GeoPoint?

    /** Last known location only; immediate, possibly old or null. */
    suspend fun lastKnownLocation(): GeoPoint?
}

class LocationProvider(private val context: Context) : LocationSource {
    private val client = LocationServices.getFusedLocationProviderClient(context)

    override fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Fresh fix with high accuracy; falls back to the last known location when no fix
     * arrives in time (e.g. indoors), so "pin here" never blocks for long.
     */
    override suspend fun currentLocation(): GeoPoint? = currentLocation(10_000)

    suspend fun currentLocation(timeoutMillis: Long): GeoPoint? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val cancellation = CancellationTokenSource()
        val fresh = try {
            runCatching {
                withTimeoutOrNull(timeoutMillis) {
                    client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancellation.token).await()
                }
            }.getOrNull()
        } finally {
            // Stops the location request if the timeout hit first.
            cancellation.cancel()
        }
        val location = fresh ?: runCatching { client.lastLocation.await() }.getOrNull()
        return location?.let { GeoPoint(it.latitude, it.longitude) }
    }

    override suspend fun lastKnownLocation(): GeoPoint? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        return runCatching { client.lastLocation.await() }.getOrNull()?.let { GeoPoint(it.latitude, it.longitude) }
    }
}
