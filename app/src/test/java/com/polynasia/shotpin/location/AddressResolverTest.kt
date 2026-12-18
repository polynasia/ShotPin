package com.polynasia.shotpin.location

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polynasia.shotpin.data.PhotoStore
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.data.db.ShotPinDatabase
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AddressResolverTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ShotPinDatabase
    private lateinit var repository: SpotRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Answers by latitude; [online] switches every lookup to Unavailable. */
    private class FakeLookup : AddressLookup {
        var online = true
        var failing = false
        val asked = mutableListOf<Double>()
        override suspend fun addressAt(position: GeoPoint): AddressLookup.Result {
            synchronized(asked) { asked += position.latitude }
            if (failing) throw IllegalStateException("geocoder broken")
            return when {
                !online -> AddressLookup.Result.Unavailable
                position.latitude == 0.0 -> AddressLookup.Result.NotFound
                else -> AddressLookup.Result.Found("Street ${position.latitude.toInt()}")
            }
        }
    }

    private val lookup = FakeLookup()

    @Before
    fun setUp() {
        db = ShotPinDatabase.build(context, inMemory = true)
        repository = SpotRepository(db, PhotoStore(context))
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    private fun address(id: Long) = runBlocking { db.spotDao().getById(id)?.address }

    private fun waitFor(condition: () -> Boolean) {
        repeat(500) {
            if (condition()) return
            Thread.sleep(10)
        }
        throw AssertionError("condition not reached")
    }

    @Test
    fun foundAddressesAreStoredAndNothingFoundIsStoredAsEmpty() = runBlocking {
        val street = repository.createSpot(GeoPoint(5.0, 1.0))
        val sea = repository.createSpot(GeoPoint(0.0, 1.0))
        val resolver = AddressResolver(repository, lookup, scope)

        resolver.resolveMissing()

        assertEquals("Street 5", address(street))
        assertEquals("", address(sea))
        // Both have an answer now; a second run asks nothing.
        val asked = lookup.asked.size
        resolver.resolveMissing()
        assertEquals(asked, lookup.asked.size)
    }

    @Test
    fun offlineLeavesTheAddressUnknownUntilTheNetworkIsBack() = runBlocking {
        lookup.online = false
        val id = repository.createSpot(GeoPoint(7.0, 1.0))
        val resolver = AddressResolver(repository, lookup, scope)

        resolver.resolveMissing()
        assertNull(address(id))
        // Not asked again while still offline.
        resolver.resolveMissing()
        assertEquals(1, lookup.asked.size)

        lookup.online = true
        resolver.retry()
        waitFor { address(id) == "Street 7" }
    }

    @Test
    fun aFailingLookupIsTreatedAsUnavailableAndRetriedLater() = runBlocking {
        lookup.failing = true
        val id = repository.createSpot(GeoPoint(3.0, 1.0))
        val resolver = AddressResolver(repository, lookup, scope)

        resolver.resolveMissing()
        assertNull(address(id))

        lookup.failing = false
        resolver.retry()
        waitFor { address(id) == "Street 3" }
    }

    @Test
    fun newSpotsAreLookedUpAutomatically() {
        val resolver = AddressResolver(repository, lookup, scope)
        resolver.start()

        val id = runBlocking { repository.createSpot(GeoPoint(9.0, 1.0)) }

        waitFor { address(id) == "Street 9" }
    }

    @Test
    fun addressesAreShortStreetAndTownWithTheFullLineAsFallback() {
        assertEquals("Isartorplatz 1, 80331 München", formatAddress("Isartorplatz", "1", "80331", "München", "x"))
        assertEquals("80331 München", formatAddress(null, null, "80331", "München", "x"))
        assertEquals("Alpine pass, Austria", formatAddress(null, null, null, null, " Alpine pass, Austria "))
        assertNull(formatAddress(null, null, null, null, null))
        assertNull(formatAddress("", null, null, null, ""))
    }
}
