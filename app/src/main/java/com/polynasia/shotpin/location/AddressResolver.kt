package com.polynasia.shotpin.location

import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Fills in the address of spots that have none yet: when spots are added (also restored
 * ones), at app start and when the device gets a network connection again. Spots are
 * often saved outdoors without network, so a failed lookup is simply tried again later.
 */
class AddressResolver(
    private val repository: SpotRepository,
    private val lookup: AddressLookup,
    private val scope: CoroutineScope,
) {
    private val lock = Mutex()

    /** Spots whose lookup could not be done now; skipped until the network comes back. */
    private val unavailable = mutableSetOf<Long>()

    fun start() {
        scope.launch {
            repository.spots
                .map { spots -> spots.filter { it.address == null }.map { it.id }.toSet() }
                .distinctUntilChanged()
                .collect { resolveMissing() }
        }
    }

    /** The network is back: also retry the spots that could not be looked up before. */
    fun onNetworkAvailable() {
        scope.launch {
            lock.withLock { unavailable.clear() }
            resolveMissing()
        }
    }

    suspend fun resolveMissing() = lock.withLock {
        for (spot in repository.spotsWithoutAddress()) {
            if (spot.id in unavailable) continue
            when (val result = lookup.addressAt(GeoPoint(spot.latitude, spot.longitude))) {
                is AddressLookup.Result.Found -> repository.setAddress(spot.id, result.address)
                AddressLookup.Result.NotFound -> repository.setAddress(spot.id, "")
                AddressLookup.Result.Unavailable -> {
                    unavailable += spot.id
                    // Offline: the other spots would fail the same way.
                    return@withLock
                }
            }
        }
    }
}
