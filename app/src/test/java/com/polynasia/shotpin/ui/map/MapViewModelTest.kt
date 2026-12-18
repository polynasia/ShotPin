package com.polynasia.shotpin.ui.map

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polynasia.shotpin.data.PhotoStore
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.data.db.ShotPinDatabase
import com.polynasia.shotpin.data.settings.AppSettings
import com.polynasia.shotpin.location.LocationSource
import com.polynasia.shotpin.map.CameraRequest
import com.polynasia.shotpin.map.CameraView
import com.polynasia.shotpin.map.MapViewType
import com.polynasia.shotpin.model.GeoPoint
import com.polynasia.shotpin.ui.filter.CategoryFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class MapViewModelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dispatcher = StandardTestDispatcher()
    private lateinit var db: ShotPinDatabase
    private lateinit var repository: SpotRepository
    private lateinit var settings: AppSettings
    private val filter = CategoryFilter()
    private val focus = MapFocus()

    private class FakeLocation(var current: GeoPoint?, var lastKnown: GeoPoint? = null) : LocationSource {
        /** A fresh fix takes time on a device; tests that care set a delay. */
        var fixDelayMillis = 0L
        var permission = true
        var precise = true
        var enabled = true
        override fun hasPermission() = permission
        override fun hasPrecisePermission() = precise
        override fun isLocationEnabled() = enabled
        override suspend fun currentLocation(): GeoPoint? {
            delay(fixDelayMillis)
            return current
        }
        override suspend fun pinLocation() = current
        override suspend fun lastKnownLocation() = lastKnown
    }

    private val here = GeoPoint(48.1, 11.5)
    private val location = FakeLocation(here)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        context.getSharedPreferences(AppSettings.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        db = ShotPinDatabase.build(context, inMemory = true)
        repository = SpotRepository(db, PhotoStore(context))
        settings = AppSettings(context)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun newViewModel() = MapViewModel(repository, location, filter, settings, focus)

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
    fun pinWithoutPickedPointSavesCurrentLocation() = runTest(dispatcher) {
        val vm = newViewModel()
        vm.pin()
        waitFor { spots().isNotEmpty() }
        assertEquals(here, spots().single().let { GeoPoint(it.latitude, it.longitude) })
    }

    @Test
    fun pinHereWithLocationSwitchedOffSavesNothing() = runTest(dispatcher) {
        location.enabled = false
        val vm = newViewModel()
        vm.pin()
        waitFor { !vm.busy.value }
        assertEquals(MapViewModel.Event.LocationOff, vm.eventFlow.first())
        assertTrue(spots().isEmpty())
    }

    @Test
    fun pinHereWithApproximateLocationOnlySavesNothing() = runTest(dispatcher) {
        location.precise = false
        val vm = newViewModel()
        vm.pin()
        waitFor { !vm.busy.value }
        assertEquals(MapViewModel.Event.ApproximateOnly, vm.eventFlow.first())
        assertTrue(spots().isEmpty())
    }

    @Test
    fun pinHereNeverFallsBackToAnEarlierPosition() = runTest(dispatcher) {
        val vm = newViewModel()
        vm.centerOnMyLocation()
        runCurrent()
        location.current = null // e.g. indoors now, without any fix

        vm.pin()
        waitFor { !vm.busy.value }

        assertEquals(MapViewModel.Event.NoLocation, vm.eventFlow.first())
        assertTrue(spots().isEmpty())
    }

    @Test
    fun pinAtCenterNeedsNeitherPreciseLocationNorTheSystemSwitch() = runTest(dispatcher) {
        location.precise = false
        location.enabled = false
        location.current = null
        val vm = newViewModel()
        val center = GeoPoint(47.0, 10.0)
        vm.onCameraIdle(CameraView(center, 18f))

        vm.pin(atCenter = true)
        waitFor { spots().isNotEmpty() }

        assertEquals(center, spots().single().let { GeoPoint(it.latitude, it.longitude) })
    }

    @Test
    fun pillsShowTheTitleOrTheSaveTimeForUndescribedSpots() = runTest(dispatcher) {
        repository.createSpot(GeoPoint(1.0, 1.0), "Old bridge\nsecond line")
        repository.createSpot(GeoPoint(2.0, 2.0))
        val vm = newViewModel()
        backgroundScope.launch { vm.markers.collect {} }
        waitFor { vm.markers.value.size == 2 }

        val byTitle = vm.markers.value.associateBy { it.title }
        assertEquals("Old bridge", byTitle.getValue("Old bridge").pillTitle)
        val undescribed = byTitle.getValue("")
        assertTrue(Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}""").matches(undescribed.pillTitle))
    }

    @Test
    fun pickModeStaysAfterSavingAtCenter() = runTest(dispatcher) {
        location.lastKnown = here
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(here, 17f))
        vm.onCameraIdle(CameraView(GeoPoint(48.2, 11.5), 17f), byGesture = true)
        runCurrent()
        assertTrue(vm.pickMode.value)

        vm.pin(atCenter = true)
        waitFor { spots().isNotEmpty() && !vm.busy.value }

        assertTrue(vm.pickMode.value)
    }

    @Test
    fun gestureAwayFromOwnPositionStartsPickModeAndBackEndsIt() = runTest(dispatcher) {
        location.lastKnown = here
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(here, 19f))
        vm.onCameraIdle(CameraView(GeoPoint(48.101, 11.5), 19f), byGesture = true)
        runCurrent()
        assertTrue(vm.pickMode.value)

        vm.onCameraIdle(CameraView(here, 19f), byGesture = true)
        runCurrent()
        assertFalse(vm.pickMode.value)
    }

    @Test
    fun drivingOffCenterWithoutAGestureKeepsPinHere() = runTest(dispatcher) {
        location.lastKnown = GeoPoint(48.2, 11.6) // the user walked or drove on
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(here, 19f), byGesture = false)
        vm.zoomOut()
        vm.onCameraIdle(CameraView(here, 18f), byGesture = false)
        runCurrent()
        assertFalse(vm.pickMode.value)
    }

    @Test
    fun zoomGesturesNeverSwitch() = runTest(dispatcher) {
        location.lastKnown = here
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(here, 18f))
        // Pinch around the fingers: own dot far off-center afterwards, still "Pin here".
        vm.onCameraIdle(CameraView(GeoPoint(48.1005, 11.5005), 19f), byGesture = true)
        runCurrent()
        assertFalse(vm.pickMode.value)

        vm.onMapLongClick(GeoPoint(47.0, 10.0))
        // Pinch back onto the own position: pick mode stays as well.
        vm.onCameraIdle(CameraView(here, 17f), byGesture = true)
        runCurrent()
        assertTrue(vm.pickMode.value)
    }

    @Test
    fun gestureWithoutAKnownPositionStartsPickMode() = runTest(dispatcher) {
        location.lastKnown = null
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(here, 19f))
        vm.onCameraIdle(CameraView(here, 19f), byGesture = true)
        runCurrent()
        assertTrue(vm.pickMode.value)
    }

    @Test
    fun longPressCentersThePointKeepingZoomAndStartsPickMode() = runTest(dispatcher) {
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(here, 16f))
        val pressed = GeoPoint(47.0, 10.0)
        vm.onMapLongClick(pressed)

        assertTrue(vm.pickMode.value)
        val move = vm.camera.value as CameraRequest.MoveTo
        assertEquals(pressed, move.target)
        assertEquals(16f, move.zoom)
        assertTrue(move.animate)
    }

    @Test
    fun pinPointRightAfterLongPressSavesThePressedPoint() = runTest(dispatcher) {
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(here, 17f))
        val pressed = GeoPoint(47.0, 10.0)
        vm.onMapLongClick(pressed) // the glide has not ended, no idle yet

        vm.pin(atCenter = true)
        waitFor { spots().isNotEmpty() }

        assertEquals(pressed, spots().single().let { GeoPoint(it.latitude, it.longitude) })
    }

    @Test
    fun panWithoutPermissionDoesNotKeepPickModeAfterTheGrant() = runTest(dispatcher) {
        location.permission = false
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(here, 15f))
        vm.onCameraIdle(CameraView(GeoPoint(47.0, 10.0), 15f), byGesture = true)
        runCurrent()
        assertFalse(vm.pickMode.value)

        location.permission = true
        vm.onLocationGranted()
        runCurrent()
        assertFalse(vm.pickMode.value)
    }

    @Test
    fun startCenteringEndsPickModeFromAPanWhileWaiting() = runTest(dispatcher) {
        location.lastKnown = here
        location.fixDelayMillis = 2_000
        val vm = newViewModel()
        vm.centerOnStart()
        runCurrent()
        vm.onCameraIdle(CameraView(here, 15f))
        vm.onCameraIdle(CameraView(GeoPoint(47.0, 10.0), 15f), byGesture = true)
        runCurrent()
        assertTrue(vm.pickMode.value)

        advanceTimeBy(3_000)
        runCurrent()
        assertFalse(vm.pickMode.value)
    }

    @Test
    fun myLocationEndsPickMode() = runTest(dispatcher) {
        val vm = newViewModel()
        vm.onMapLongClick(GeoPoint(47.0, 10.0))
        vm.centerOnMyLocation()
        runCurrent()
        assertFalse(vm.pickMode.value)
        val move = vm.camera.value as CameraRequest.MoveTo
        assertEquals(here, move.target)
        assertEquals(MapViewModel.LOCATION_ZOOM, move.zoom)
    }

    @Test
    fun myLocationWithoutAFixKeepsPickMode() = runTest(dispatcher) {
        location.current = null
        val vm = newViewModel()
        vm.onMapLongClick(GeoPoint(47.0, 10.0))
        vm.centerOnMyLocation()
        runCurrent()
        assertTrue(vm.pickMode.value)
    }

    @Test
    fun showingASpotFromTheListMovesCameraAndShowsLabel() = runTest(dispatcher) {
        val id = repository.createSpot(GeoPoint(45.0, 9.0), "Beetle")
        val vm = newViewModel()

        focus.show(id)
        waitFor { vm.label.value?.markerId == id }

        val move = vm.camera.value as CameraRequest.MoveTo
        assertEquals(GeoPoint(45.0, 9.0), move.target)
        assertEquals(MapViewModel.FOCUS_ZOOM, move.zoom)
    }

    @Test
    fun listFocusCancelsASlowStartCentering() = runTest(dispatcher) {
        val id = repository.createSpot(GeoPoint(45.0, 9.0), "Beetle")
        location.fixDelayMillis = 5_000
        val vm = newViewModel()
        vm.centerOnStart()
        runCurrent()

        focus.show(id)
        waitFor { vm.label.value?.markerId == id }
        advanceTimeBy(10_000)
        runCurrent()

        assertEquals(GeoPoint(45.0, 9.0), (vm.camera.value as CameraRequest.MoveTo).target)
    }

    @Test
    fun grantOnFirstStartRunsTheStartCentering() = runTest(dispatcher) {
        location.lastKnown = GeoPoint(40.0, 5.0)
        location.fixDelayMillis = 2_000
        val vm = newViewModel()
        // The map saves its first idle view right away; the start logic must not be fooled.
        vm.onCameraIdle(MapViewModel.OVERVIEW)

        vm.onLocationGranted()
        runCurrent()

        val move = vm.camera.value as CameraRequest.MoveTo
        assertEquals(GeoPoint(40.0, 5.0), move.target)
        assertFalse(move.animate)
    }

    @Test
    fun zoomRequestsAreDistinct() = runTest(dispatcher) {
        val vm = newViewModel()
        vm.zoomIn()
        val first = vm.camera.value as CameraRequest.ZoomBy
        vm.zoomIn()
        val second = vm.camera.value as CameraRequest.ZoomBy
        assertEquals(1f, first.delta)
        assertTrue(first.id != second.id)
        vm.zoomOut()
        assertEquals(-1f, (vm.camera.value as CameraRequest.ZoomBy).delta)
    }

    @Test
    fun viewTypeCyclesAndIsRemembered() = runTest(dispatcher) {
        val vm = newViewModel()
        assertEquals(MapViewType.ROAD, vm.viewType.value)
        vm.cycleViewType()
        vm.cycleViewType()
        assertEquals(MapViewType.HYBRID, vm.viewType.value)
        assertEquals(MapViewType.HYBRID, AppSettings(context).mapViewType.value)
        vm.cycleViewType()
        assertEquals(MapViewType.ROAD, vm.viewType.value)
    }

    @Test
    fun startsAtLastViewOrOverview() = runTest(dispatcher) {
        assertEquals(MapViewModel.OVERVIEW, newViewModel().initialView)
        val view = CameraView(GeoPoint(47.123456789, 11.987654321), 14.5f)
        newViewModel().onCameraIdle(view)
        assertEquals(view, newViewModel().initialView)
    }

    @Test
    fun firstStartJumpsToLastKnownThenGlidesToFreshFix() = runTest(dispatcher) {
        location.lastKnown = GeoPoint(40.0, 5.0)
        location.fixDelayMillis = 2_000
        val vm = newViewModel()
        val seen = mutableListOf<CameraRequest>()
        backgroundScope.launch { vm.camera.collect { request -> request?.let(seen::add) } }
        runCurrent()

        vm.centerOnStart()
        runCurrent()
        advanceTimeBy(3_000)
        runCurrent()

        val moves = seen.filterIsInstance<CameraRequest.MoveTo>()
        assertEquals(listOf(GeoPoint(40.0, 5.0) to false, here to true), moves.map { it.target to it.animate })
        vm.centerOnStart() // only once per ViewModel
        runCurrent()
        assertEquals(2, seen.size)
    }
}
