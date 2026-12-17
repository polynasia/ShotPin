package com.polynasia.shotpin.location

import com.polynasia.shotpin.data.SpotRepository

/**
 * "Pin here" as the map and the quick access (shortcut, tile) share it: saves a spot at the
 * current position, or says why it cannot. Never saves an approximate or stale position.
 */
class PinHere(private val location: LocationSource, private val repository: SpotRepository) {
    sealed interface Result {
        data class Saved(val spotId: Long) : Result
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
        else -> location.pinLocation()?.let { Result.Saved(repository.createSpot(it)) } ?: Result.NoLocation
    }
}
