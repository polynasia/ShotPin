package com.polynasia.shotpin.location

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume

/** Turns a position into a postal address. */
interface AddressLookup {
    sealed interface Result {
        data class Found(val address: String) : Result
        /** Looked up, but there is no address there (e.g. open countryside or water). */
        data object NotFound : Result
        /** Could not ask now (offline, service down); try again later. */
        data object Unavailable : Result
    }

    suspend fun addressAt(position: GeoPoint): Result
}

/**
 * Android's built-in geocoder: free and without an API key, but it needs a network
 * connection (and a geocoding service on the device, which Google devices have).
 */
class GeocoderAddressLookup(private val context: Context) : AddressLookup {
    override suspend fun addressAt(position: GeoPoint): AddressLookup.Result {
        if (!Geocoder.isPresent()) return AddressLookup.Result.Unavailable
        val geocoder = Geocoder(context, Locale.getDefault())
        // Some devices never answer while offline; a missing answer counts as "try later".
        val addresses = withTimeoutOrNull(TIMEOUT_MILLIS) { lookUp(geocoder, position) }
            ?: return AddressLookup.Result.Unavailable
        val address = addresses.getOrNull() ?: return AddressLookup.Result.Unavailable
        val first = address.firstOrNull() ?: return AddressLookup.Result.NotFound
        val text = formatAddress(
            street = first.thoroughfare,
            number = first.subThoroughfare,
            postalCode = first.postalCode,
            locality = first.locality,
            fallbackLine = first.getAddressLine(0),
        )
        return if (text == null) AddressLookup.Result.NotFound else AddressLookup.Result.Found(text)
    }

    /** Success with the (possibly empty) list, or failure when the service could not be asked. */
    private suspend fun lookUp(geocoder: Geocoder, position: GeoPoint): kotlin.Result<List<Address>> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { continuation ->
                try {
                    geocoder.getFromLocation(
                        position.latitude,
                        position.longitude,
                        1,
                        object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                continuation.resume(kotlin.Result.success(addresses))
                            }

                            override fun onError(errorMessage: String?) {
                                continuation.resume(kotlin.Result.failure(IOException(errorMessage)))
                            }
                        },
                    )
                } catch (_: IllegalArgumentException) {
                    continuation.resume(kotlin.Result.success(emptyList()))
                }
            }
        } else {
            // Not withContext: it would wait for the blocking call even after the timeout.
            // This way only the waiting is cancelled; a hung call keeps just its IO thread.
            suspendCancellableCoroutine { continuation ->
                Dispatchers.IO.asExecutor().execute {
                    val result = try {
                        @Suppress("DEPRECATION")
                        kotlin.Result.success(geocoder.getFromLocation(position.latitude, position.longitude, 1).orEmpty())
                    } catch (e: IOException) {
                        kotlin.Result.failure(e)
                    } catch (_: IllegalArgumentException) {
                        // Invalid coordinates (e.g. from a hand-edited backup): treated as "no
                        // address", so the spot is not looked up again on every start.
                        kotlin.Result.success(emptyList())
                    } catch (e: RuntimeException) {
                        // Uncaught on this thread it would crash the app, not reach the caller.
                        kotlin.Result.failure(e)
                    }
                    if (continuation.isActive) continuation.resume(result)
                }
            }
        }

    private companion object {
        const val TIMEOUT_MILLIS = 20_000L
    }
}

/**
 * Short form "Street 1, 12345 Town"; the geocoder's full line (with country) only when the
 * parts are missing. Null when there is nothing usable.
 */
fun formatAddress(
    street: String?,
    number: String?,
    postalCode: String?,
    locality: String?,
    fallbackLine: String?,
): String? {
    val streetPart = listOfNotNull(street, number).joinToString(" ").trim()
    val placePart = listOfNotNull(postalCode, locality).joinToString(" ").trim()
    val short = listOf(streetPart, placePart).filter { it.isNotEmpty() }.joinToString(", ")
    return short.ifEmpty { fallbackLine?.trim().orEmpty() }.ifEmpty { null }
}
