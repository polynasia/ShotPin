package com.polynasia.shotpin.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** A position with its accuracy (meters, 68 % radius); null if the provider gave none. */
data class Fix(val position: GeoPoint, val accuracyMeters: Float?)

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
    suspend fun pinLocation(): Fix?

    /** Last known location only; immediate, possibly old or null. */
    suspend fun lastKnownLocation(): GeoPoint?

    /** Ongoing fixes while collected; ends at once without permission. */
    fun locationUpdates(): Flow<GeoPoint>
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
     * Fresh fix with high accuracy for centering the map; falls back to the last known
     * location of any age when no fix arrives in time (e.g. indoors). Pinning uses
     * [pinLocation], which refuses old positions.
     */
    override suspend fun currentLocation(): GeoPoint? =
        currentLocation(10_000, maxFallbackAgeMillis = null)?.let { GeoPoint(it.latitude, it.longitude) }

    override suspend fun pinLocation(): Fix? = currentLocation(10_000, PIN_FALLBACK_MAX_AGE_MILLIS)?.let {
        Fix(GeoPoint(it.latitude, it.longitude), if (it.hasAccuracy()) it.accuracy else null)
    }

    /** [maxFallbackAgeMillis] null accepts a last known location of any age. */
    private suspend fun currentLocation(timeoutMillis: Long, maxFallbackAgeMillis: Long?): Location? {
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
        val result = fresh ?: runCatching { client.lastLocation.await() }.getOrNull()
            ?.takeIf { maxFallbackAgeMillis == null || it.ageMillis() <= maxFallbackAgeMillis }
        // runCatching also swallows the caller's cancellation; it must not look like "no fix".
        currentCoroutineContext().ensureActive()
        return result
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

    override fun locationUpdates(): Flow<GeoPoint> = callbackFlow {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            close()
            return@callbackFlow
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, UPDATE_INTERVAL_MILLIS)
            .setMinUpdateDistanceMeters(UPDATE_MIN_DISTANCE_METERS)
            .build()
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { trySend(GeoPoint(it.latitude, it.longitude)) }
            }
        }
        try {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper()).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Permission revoked meanwhile, Play services missing or updating: no following,
            // but no crash either.
            close()
        }
        awaitClose { client.removeLocationUpdates(callback) }
    }

    private companion object {
        const val PIN_FALLBACK_MAX_AGE_MILLIS = 2 * 60_000L

        /** Enough for following on foot; the map is only visible while the screen is on. */
        const val UPDATE_INTERVAL_MILLIS = 3_000L
        const val UPDATE_MIN_DISTANCE_METERS = 2f
    }
}
