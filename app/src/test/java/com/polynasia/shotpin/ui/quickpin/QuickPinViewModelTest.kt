package com.polynasia.shotpin.ui.quickpin

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polynasia.shotpin.data.PhotoStore
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.data.db.ShotPinDatabase
import com.polynasia.shotpin.location.FakeHeading
import com.polynasia.shotpin.location.Fix
import com.polynasia.shotpin.location.LocationSource
import com.polynasia.shotpin.location.PinHere
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class QuickPinViewModelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dispatcher = StandardTestDispatcher()
    private lateinit var db: ShotPinDatabase
    private lateinit var repository: SpotRepository

    private class FakeLocation(var current: GeoPoint?) : LocationSource {
        var permission = true
        var precise = true
        var enabled = true
        override fun hasPermission() = permission
        override fun hasPrecisePermission() = precise
        override fun isLocationEnabled() = enabled
        override suspend fun currentLocation() = current
        override suspend fun pinLocation() = current?.let { Fix(it, 5f) }
        override suspend fun lastKnownLocation() = current
        override fun locationUpdates() = emptyFlow<GeoPoint>()
    }

    private val here = GeoPoint(48.1, 11.5)
    private val location = FakeLocation(here)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        db = ShotPinDatabase.build(context, inMemory = true)
        repository = SpotRepository(db, PhotoStore(context))
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun TestScope.newViewModel() = QuickPinViewModel(location, FakeHeading(), repository, backgroundScope)

    private fun spots() = runBlocking { db.spotDao().getAll() }

    /** Runs the test dispatcher until [condition] holds; Room answers on its own threads. */
    private fun TestScope.waitFor(condition: () -> Boolean) {
        repeat(500) {
            runCurrent()
            if (condition()) return
            Thread.sleep(10)
        }
        throw AssertionError("condition not reached")
    }

    @Test
    fun savesAtTheCurrentPositionRightAway() = runTest(dispatcher) {
        val vm = newViewModel()
        waitFor { vm.state.value is QuickPinViewModel.State.Saved }

        val saved = vm.state.value as QuickPinViewModel.State.Saved
        val spot = spots().single()
        assertEquals(spot.id, saved.spotId)
        assertEquals(here, GeoPoint(spot.latitude, spot.longitude))
    }

    @Test
    fun locationSwitchedOffSavesNothingUntilRetried() = runTest(dispatcher) {
        location.enabled = false
        val vm = newViewModel()
        waitFor { vm.state.value != QuickPinViewModel.State.Saving }
        assertEquals(QuickPinViewModel.State.Failed(PinHere.Result.LocationOff), vm.state.value)
        assertTrue(spots().isEmpty())

        location.enabled = true
        vm.retry()
        waitFor { vm.state.value is QuickPinViewModel.State.Saved }
        assertEquals(1, spots().size)
    }

    @Test
    fun reportsWhyItCannotSave() = runTest(dispatcher) {
        location.permission = false
        val noPermission = newViewModel()
        waitFor { noPermission.state.value != QuickPinViewModel.State.Saving }
        assertEquals(QuickPinViewModel.State.Failed(PinHere.Result.NoPermission), noPermission.state.value)

        location.permission = true
        location.precise = false
        val approximate = newViewModel()
        waitFor { approximate.state.value != QuickPinViewModel.State.Saving }
        assertEquals(QuickPinViewModel.State.Failed(PinHere.Result.ApproximateOnly), approximate.state.value)

        location.precise = true
        location.current = null
        val noFix = newViewModel()
        waitFor { noFix.state.value != QuickPinViewModel.State.Saving }
        assertEquals(QuickPinViewModel.State.Failed(PinHere.Result.NoLocation), noFix.state.value)
        assertTrue(spots().isEmpty())
    }

    @Test
    fun retryIsIgnoredOnceSaved() = runTest(dispatcher) {
        val vm = newViewModel()
        waitFor { vm.state.value is QuickPinViewModel.State.Saved }
        vm.retry()
        runCurrent()
        assertEquals(1, spots().size)
    }
}
