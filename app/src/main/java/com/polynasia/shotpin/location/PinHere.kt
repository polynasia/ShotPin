package com.polynasia.shotpin.location

import com.polynasia.shotpin.data.SpotRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Pinning at the user's position, as the map and the quick access (shortcut, tile) share it:
 * saves a spot at a fresh fix with its accuracy and the phone's viewing direction, or says why
 * it cannot. Never saves an approximate or stale position.
 */
class PinHere(
    private val location: LocationSource,
    private val heading: HeadingSource,
    private val repository: SpotRepository,
) {
    sealed interface Result {
        /** [weakAccuracyMeters]: set when the fix is too vague to trust without a hint. */
        data class Saved(val spotId: Long, val weakAccuracyMeters: Int? = null) : Result
        data object NoPermission : Result
        data object LocationOff : Result
        data object ApproximateOnly : Result
        data object NoLocation : Result
    }

    suspend fun save(): Result = when {
        !location.hasPermission() -> Result.NoPermission
        !location.isLocationEnabled() -> Result.LocationOff
        // Android 12+ blurs approximate grants by kilometers.
        !location.hasPrecisePermission() -> Result.ApproximateOnly
        else -> saveAtFix()
    }

    private suspend fun saveAtFix(): Result = coroutineScope {
        // Measured right away, while the phone still points where the user aimed it.
        val direction = async { heading.magneticHeading() }
        val fix = location.pinLocation() ?: run {
            direction.cancel()
            return@coroutineScope Result.NoLocation
        }
        val id = repository.createSpot(
            fix.position,
            accuracyMeters = fix.accuracyMeters,
            headingDegrees = direction.await()?.let { heading.trueHeading(it, fix.position) },
        )
        Result.Saved(id, fix.accuracyMeters?.takeIf { it >= WEAK_ACCURACY_METERS }?.let { Math.round(it) })
    }

    companion object {
        /** From here on the saved position may be off by more than a typical subject distance. */
        const val WEAK_ACCURACY_METERS = 25f
    }
}
