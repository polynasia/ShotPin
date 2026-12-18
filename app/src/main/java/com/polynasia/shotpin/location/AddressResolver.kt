package com.polynasia.shotpin.location

import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Fills in the address of spots that have none yet: when spots are added (also restored
 * ones), whenever the app is opened and when the device gets a network connection again.
 * Spots are often saved outdoors without network, so a failed lookup is simply tried
 * again later.
 */
class AddressResolver(
    private val repository: SpotRepository,
    private val lookup: AddressLookup,
    private val scope: CoroutineScope,
) {
    private val lock = Mutex()

    /** Spots whose lookup could not be done now; skipped until the next [retry]. */
    private val unavailable = mutableSetOf<Long>()

    fun start() {
        scope.launch {
            repository.spots
                .map { spots -> spots.filter { it.address == null }.map { it.id }.toSet() }
                .distinctUntilChanged()
                .collect { resolveMissing() }
        }
    }

    /** Also tries the spots that could not be looked up before (app opened, network back). */
    fun retry() {
        scope.launch {
            lock.withLock { unavailable.clear() }
            resolveMissing()
        }
    }

    suspend fun resolveMissing() = lock.withLock {
        for (spot in repository.spotsWithoutAddress()) {
            if (spot.id in unavailable) continue
            // Runs in the app scope without a handler: an unexpected failure would crash the
            // app and, as the spot stays without address, do so again on every start.
            val result = try {
                lookup.addressAt(GeoPoint(spot.latitude, spot.longitude))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                AddressLookup.Result.Unavailable
            }
            when (result) {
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
