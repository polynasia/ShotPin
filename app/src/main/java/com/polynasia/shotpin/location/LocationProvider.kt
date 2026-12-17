package com.polynasia.shotpin.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** Location access as the map needs it; an interface so ViewModel tests can fake it. */
interface LocationSource {
    fun hasPermission(): Boolean

    /** Approximate-only grants (Android 12+) blur fixes by kilometers; useless for pins. */
    fun hasPrecisePermission(): Boolean

    /** System-wide location switch; when off, no fix ever arrives. */
    fun isLocationEnabled(): Boolean

    /** Fresh fix, falling back to the last known location; null without permission or fix. */
    suspend fun currentLocation(): GeoPoint?

    /**
     * For saving a spot: a fresh fix, else the last known location only if it is recent;
     * a stale one could be kilometers from where the user stands now.
     */
    suspend fun pinLocation(): GeoPoint?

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

    override fun hasPrecisePermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    override fun isLocationEnabled(): Boolean {
        val manager = context.getSystemService(LocationManager::class.java) ?: return false
        return LocationManagerCompat.isLocationEnabled(manager)
    }

    /**
     * Fresh fix with high accuracy; falls back to the last known location when no fix
     * arrives in time (e.g. indoors), so "pin here" never blocks for long.
     */
    override suspend fun currentLocation(): GeoPoint? = currentLocation(10_000, maxFallbackAgeMillis = null)

    override suspend fun pinLocation(): GeoPoint? = currentLocation(10_000, PIN_FALLBACK_MAX_AGE_MILLIS)

    /** [maxFallbackAgeMillis] null accepts a last known location of any age. */
    suspend fun currentLocation(timeoutMillis: Long, maxFallbackAgeMillis: Long?): GeoPoint? {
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
            ?.takeIf { maxFallbackAgeMillis == null || it.ageMillis() <= maxFallbackAgeMillis }
        return location?.let { GeoPoint(it.latitude, it.longitude) }
    }

    private fun Location.ageMillis(): Long =
        (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1_000_000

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

    private companion object {
        const val PIN_FALLBACK_MAX_AGE_MILLIS = 2 * 60_000L
    }
}
