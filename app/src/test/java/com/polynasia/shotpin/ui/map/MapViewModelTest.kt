package com.polynasia.shotpin.ui.map

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polynasia.shotpin.data.PhotoStore
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.data.db.ShotPinDatabase
import com.polynasia.shotpin.data.settings.AppSettings
import com.polynasia.shotpin.location.FakeHeading
import com.polynasia.shotpin.location.Fix
import com.polynasia.shotpin.location.LocationSource
import com.polynasia.shotpin.map.CameraGesture
import com.polynasia.shotpin.map.CameraRequest
import com.polynasia.shotpin.map.CameraView
import com.polynasia.shotpin.map.MapViewType
import com.polynasia.shotpin.model.GeoPoint
import com.polynasia.shotpin.ui.filter.CategoryFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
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
            // Like the real provider (runCatching around await): a cancel does not throw here.
            try {
                delay(fixDelayMillis)
            } catch (_: CancellationException) {
            }
            return current
        }
        var accuracy: Float? = 5f
        override suspend fun pinLocation() = current?.let { Fix(it, accuracy) }
        var lastKnownDelayMillis = 0L
        override suspend fun lastKnownLocation(): GeoPoint? {
            delay(lastKnownDelayMillis)
            return lastKnown
        }
        val updates = MutableSharedFlow<GeoPoint>(extraBufferCapacity = 8)
        override fun locationUpdates(): Flow<GeoPoint> = updates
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

    private val heading = FakeHeading()

    private fun newViewModel() = MapViewModel(repository, location, filter, settings, focus, heading)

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

    /** A ViewModel that follows the user, as after the start centering. */
    private fun TestScope.followingViewModel(): MapViewModel {
        val vm = newViewModel()
        vm.centerOnMyLocation()
        runCurrent()
        assertTrue(vm.following.value)
        return vm
    }

    @Test
    fun pinWhileFollowingSavesAFreshFix() = runTest(dispatcher) {
        val vm = followingViewModel()
        val walkedOn = GeoPoint(48.1002, 11.5)
        location.current = walkedOn // the map center may still lag behind
        vm.pin()
        waitFor { spots().isNotEmpty() }
        assertEquals(walkedOn, spots().single().let { GeoPoint(it.latitude, it.longitude) })
    }

    @Test
    fun pinWhileFollowingStoresAccuracyAndTrueHeading() = runTest(dispatcher) {
        heading.magnetic = 40f
        heading.declination = 3f
        location.accuracy = 6f
        val vm = followingViewModel()
        vm.pin()
        waitFor { spots().isNotEmpty() && !vm.busy.value }
        val spot = spots().single()
        assertEquals(6f, spot.accuracyMeters)
        assertEquals(43f, spot.headingDegrees)
        assertEquals(MapViewModel.Event.PinSaved(spot.id, null), vm.eventFlow.first()) // accurate: no hint
    }

    @Test
    fun aVagueFixGetsTheWeakGpsHint() = runTest(dispatcher) {
        location.accuracy = 31.6f
        val vm = followingViewModel()
        vm.pin()
        waitFor { spots().isNotEmpty() && !vm.busy.value }
        assertEquals(MapViewModel.Event.PinSaved(spots().single().id, 32), vm.eventFlow.first())
    }

    @Test
    fun pinAtTheCenterStoresNeitherAccuracyNorHeading() = runTest(dispatcher) {
        heading.magnetic = 40f
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(GeoPoint(47.0, 10.0), 18f), CameraGesture.PAN)
        vm.pin()
        waitFor { spots().isNotEmpty() }
        assertEquals(null, spots().single().accuracyMeters)
        assertEquals(null, spots().single().headingDegrees)
    }

    @Test
    fun pinWhileFollowingWithLocationSwitchedOffSavesNothing() = runTest(dispatcher) {
        val vm = followingViewModel()
        location.enabled = false
        vm.pin()
        waitFor { !vm.busy.value }
        assertEquals(MapViewModel.Event.LocationOff, vm.eventFlow.first())
        assertTrue(spots().isEmpty())
    }

    @Test
    fun pinWhileFollowingWithApproximateLocationOnlySavesNothing() = runTest(dispatcher) {
        val vm = followingViewModel()
        location.precise = false
        vm.pin()
        waitFor { !vm.busy.value }
        assertEquals(MapViewModel.Event.ApproximateOnly, vm.eventFlow.first())
        assertTrue(spots().isEmpty())
    }

    @Test
    fun pinWhileFollowingNeverFallsBackToAnEarlierPosition() = runTest(dispatcher) {
        val vm = followingViewModel()
        location.current = null // e.g. indoors now, without any fix

        vm.pin()
        waitFor { !vm.busy.value }

        assertEquals(MapViewModel.Event.NoLocation, vm.eventFlow.first())
        assertTrue(spots().isEmpty())
    }

    @Test
    fun pinWithoutFollowingSavesTheCenterWithoutPreciseLocationOrTheSystemSwitch() = runTest(dispatcher) {
        location.precise = false
        location.enabled = false
        location.current = null
        val vm = newViewModel()
        assertFalse(vm.following.value)
        val center = GeoPoint(47.0, 10.0)
        vm.onCameraIdle(CameraView(center, 18f), CameraGesture.PAN) // the user picked it

        vm.pin()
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

        val (described, undescribed) = vm.markers.value.partition { it.position == GeoPoint(1.0, 1.0) }
        assertEquals("Old bridge", described.single().pillTitle)
        assertTrue(Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}""").matches(undescribed.single().pillTitle))
    }

    @Test
    fun labelsShowTheTitleAndTheAddressOrTheSaveTime() = runTest(dispatcher) {
        val withAddress = repository.createSpot(GeoPoint(1.0, 1.0), "Old bridge")
        repository.setAddress(withAddress, "Main St 1")
        val noAddressFound = repository.createSpot(GeoPoint(2.0, 2.0), "Mill")
        repository.setAddress(noAddressFound, "") // the geocoder found nothing
        repository.createSpot(GeoPoint(3.0, 3.0))
        val vm = newViewModel()
        backgroundScope.launch { vm.markers.collect {} }
        waitFor { vm.markers.value.size == 3 && vm.markers.value.any { it.snippet == "Main St 1" } }

        val byPosition = vm.markers.value.associateBy { it.position }
        val time = Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}""")
        assertEquals("Old bridge", byPosition.getValue(GeoPoint(1.0, 1.0)).title)
        assertEquals("Main St 1", byPosition.getValue(GeoPoint(1.0, 1.0)).snippet)
        assertTrue(time.matches(byPosition.getValue(GeoPoint(2.0, 2.0)).snippet))
        val undescribed = byPosition.getValue(GeoPoint(3.0, 3.0))
        assertTrue(time.matches(undescribed.title)) // the save time is the headline
        assertEquals("", undescribed.snippet)
    }

    @Test
    fun startCenteringStartsFollowing() = runTest(dispatcher) {
        val vm = newViewModel()
        assertFalse(vm.following.value)
        vm.centerOnStart()
        runCurrent()
        assertTrue(vm.following.value)
    }

    @Test
    fun panEndsFollowingAndSavingKeepsItOff() = runTest(dispatcher) {
        val vm = followingViewModel()
        vm.onCameraIdle(CameraView(here, 19f))
        vm.onCameraGestureStart()
        vm.onCameraIdle(CameraView(GeoPoint(48.101, 11.5), 19f), CameraGesture.PAN)
        assertFalse(vm.following.value)

        vm.pin()
        waitFor { spots().isNotEmpty() && !vm.busy.value }
        assertFalse(vm.following.value)
    }

    @Test
    fun zoomGestureKeepsFollowingAndPutsTheMapBackOnTheUser() = runTest(dispatcher) {
        val vm = followingViewModel()
        vm.onCameraIdle(CameraView(here, 19f))
        vm.onCameraGestureStart()
        // Pinch around the fingers: the own position slid off-center.
        vm.onCameraIdle(CameraView(GeoPoint(48.1005, 11.5005), 20f), CameraGesture.ZOOM)

        assertTrue(vm.following.value)
        assertEquals(here, (vm.camera.value as CameraRequest.Follow).target)
    }

    @Test
    fun zoomGestureWithoutFollowingLeavesTheMap() = runTest(dispatcher) {
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(here, 19f), CameraGesture.ZOOM)
        assertFalse(vm.following.value)
        assertEquals(null, vm.camera.value)
    }

    @Test
    fun followingMovesTheMapOnlyBeyondGpsJitter() = runTest(dispatcher) {
        val vm = followingViewModel()
        backgroundScope.launch { vm.followLocation() }
        runCurrent() // subscribe before the first emit; the shared flow keeps no replay
        vm.onCameraIdle(CameraView(here, 19f))
        val before = vm.camera.value

        location.updates.tryEmit(GeoPoint(48.100015, 11.5)) // about 1.7 m
        runCurrent()
        assertTrue(vm.camera.value === before)

        val walkedOn = GeoPoint(48.100025, 11.5) // about 2.8 m
        location.updates.tryEmit(walkedOn)
        runCurrent()
        // Follow keeps whatever zoom the camera has or is heading to (zoom buttons, fly-in).
        assertEquals(walkedOn, (vm.camera.value as CameraRequest.Follow).target)
    }

    @Test
    fun aFixDuringTheFlyInComparesWithItsTargetNotTheOldView() = runTest(dispatcher) {
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(GeoPoint(47.0, 10.0), 13f)) // saved view far away
        backgroundScope.launch { vm.followLocation() }
        runCurrent() // subscribe before the first emit; the shared flow keeps no replay
        vm.centerOnMyLocation()
        runCurrent()
        val flyIn = vm.camera.value as CameraRequest.MoveTo
        assertEquals(MapViewModel.LOCATION_ZOOM, flyIn.zoom)

        location.updates.tryEmit(GeoPoint(48.10001, 11.5)) // the same place, glide still running
        runCurrent()
        assertTrue(vm.camera.value === flyIn)
    }

    @Test
    fun centerDistanceShowsOnlyWhenNotFollowingAndAtRest() = runTest(dispatcher) {
        val vm = followingViewModel()
        vm.onCameraIdle(CameraView(here, 19f))
        runCurrent()
        assertEquals(null, vm.centerDistance.value) // following: "Pin" saves the fix

        vm.onCameraGestureStart()
        runCurrent()
        assertEquals(null, vm.centerDistance.value) // moving: no stale value
        vm.onCameraIdle(CameraView(GeoPoint(48.1001, 11.5), 19f), CameraGesture.PAN)
        runCurrent()
        assertEquals(11.1, vm.centerDistance.value!!, 0.1)
    }

    @Test
    fun centerDistanceUsesTheLastKnownPositionWithoutUpdates() = runTest(dispatcher) {
        location.lastKnown = here
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(GeoPoint(48.1, 11.5001), 19f), CameraGesture.PAN)
        runCurrent()
        assertEquals(7.4, vm.centerDistance.value!!, 0.1)
    }

    @Test
    fun centerDistanceNeedsAKnownPosition() = runTest(dispatcher) {
        location.lastKnown = null
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(here, 19f))
        runCurrent()
        assertEquals(null, vm.centerDistance.value)
    }

    @Test
    fun aFreshFixIsNotReplacedByTheLastKnownPosition() = runTest(dispatcher) {
        location.lastKnown = GeoPoint(47.0, 10.0) // old, from far away
        location.lastKnownDelayMillis = 1_000
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(here, 19f)) // asks for the last known position
        vm.centerOnMyLocation() // the fresh fix arrives while it waits
        runCurrent()
        advanceTimeBy(2_000)
        runCurrent()
        vm.onCameraIdle(CameraView(GeoPoint(48.1001, 11.5), 19f), CameraGesture.PAN)
        runCurrent()
        assertEquals(11.1, vm.centerDistance.value!!, 0.1)
    }

    @Test
    fun pinBeforeAnyChoiceSavesAFixNotTheOldView() = runTest(dispatcher) {
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(GeoPoint(47.0, 10.0), 13f)) // saved view, another town
        // The start fix has not arrived yet: the map does not follow, nothing was picked.
        vm.pin()
        waitFor { spots().isNotEmpty() }
        val spot = spots().single()
        assertEquals(here, GeoPoint(spot.latitude, spot.longitude))
        assertEquals(5f, spot.accuracyMeters)
    }

    @Test
    fun pinBeforeAnyChoiceWithLocationOffSavesNothing() = runTest(dispatcher) {
        location.enabled = false
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(GeoPoint(47.0, 10.0), 13f))
        vm.pin()
        waitFor { !vm.busy.value }
        assertEquals(MapViewModel.Event.LocationOff, vm.eventFlow.first())
        assertTrue(spots().isEmpty())
    }

    @Test
    fun noDistanceBeforeAPlaceIsPicked() = runTest(dispatcher) {
        location.lastKnown = here
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(GeoPoint(47.0, 10.0), 13f)) // "Pin" would save a fix here
        runCurrent()
        assertEquals(null, vm.centerDistance.value)
    }

    @Test
    fun aPendingMyLocationDoesNotOverrideALongPress() = runTest(dispatcher) {
        location.fixDelayMillis = 3_000
        val vm = newViewModel()
        vm.centerOnMyLocation()
        runCurrent()
        val pressed = GeoPoint(47.0, 10.0)
        vm.onMapLongClick(pressed)
        advanceTimeBy(5_000)
        runCurrent()

        assertFalse(vm.following.value)
        assertEquals(pressed, (vm.camera.value as CameraRequest.MoveTo).target)
    }

    @Test
    fun aCancelledMyLocationShowsNoHint() = runTest(dispatcher) {
        location.fixDelayMillis = 3_000
        location.current = null // would end in "no location" if it ran to the end
        val vm = newViewModel()
        vm.centerOnMyLocation()
        runCurrent()
        vm.onMapLongClick(GeoPoint(47.0, 10.0))
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(null, withTimeoutOrNull(100) { vm.eventFlow.first() })
    }

    @Test
    fun aPendingStartCenteringDoesNotOverrideAPan() = runTest(dispatcher) {
        location.fixDelayMillis = 3_000
        val vm = newViewModel()
        vm.centerOnStart()
        runCurrent()
        vm.onCameraIdle(CameraView(GeoPoint(47.0, 10.0), 13f), CameraGesture.PAN)
        val before = vm.camera.value
        advanceTimeBy(5_000)
        runCurrent()

        assertFalse(vm.following.value)
        assertTrue(vm.camera.value === before)
    }

    @Test
    fun tappingAMarkerKeepsTheDistance() = runTest(dispatcher) {
        location.lastKnown = here
        val vm = newViewModel()
        vm.onCameraIdle(CameraView(GeoPoint(48.1001, 11.5), 19f), CameraGesture.PAN)
        runCurrent()
        vm.onMarkerClick() // a pill or cone: the camera does not move, no idle follows
        runCurrent()
        assertEquals(11.1, vm.centerDistance.value!!, 0.1)
    }

    @Test
    fun northUpAsksTheMapToTurnAndKeepsFollowing() = runTest(dispatcher) {
        val vm = followingViewModel()
        vm.onBearingChanged(37f)
        assertEquals(37f, vm.bearing.value)

        vm.northUp()
        assertTrue(vm.camera.value is CameraRequest.NorthUp)
        assertTrue(vm.following.value)
    }

    @Test
    fun theNorthButtonShowsOnlyWhenTheMapIsTurned() {
        assertFalse(isRotated(0f))
        assertFalse(isRotated(0.3f))
        assertFalse(isRotated(359.8f))
        assertFalse(isRotated(-0.2f))
        assertTrue(isRotated(12f))
        assertTrue(isRotated(-12f))
        assertTrue(isRotated(359f))
    }

    @Test
    fun distancesAreFormattedForAGlance() {
        assertEquals("8 m", formatDistance(8.4))
        assertEquals("140 m", formatDistance(137.0))
        assertEquals("1.2 km", formatDistance(1_234.0))
        assertEquals("12 km", formatDistance(12_345.0))
    }

    @Test
    fun tappingAMarkerEndsFollowing() = runTest(dispatcher) {
        val vm = followingViewModel()
        vm.onMarkerClick()
        assertFalse(vm.following.value)
    }

    @Test
    fun followingNeverPullsTheMapFromUnderAFinger() = runTest(dispatcher) {
        val vm = followingViewModel()
        backgroundScope.launch { vm.followLocation() }
        runCurrent() // subscribe before the first emit; the shared flow keeps no replay
        vm.onCameraIdle(CameraView(here, 19f))
        val before = vm.camera.value

        vm.onCameraGestureStart()
        location.updates.tryEmit(GeoPoint(48.1001, 11.5))
        runCurrent()
        assertTrue(vm.camera.value === before)
    }

    @Test
    fun noFollowingMovesAfterAPan() = runTest(dispatcher) {
        val vm = followingViewModel()
        backgroundScope.launch { vm.followLocation() }
        runCurrent() // subscribe before the first emit; the shared flow keeps no replay
        vm.onCameraIdle(CameraView(GeoPoint(47.0, 10.0), 19f), CameraGesture.PAN)
        val before = vm.camera.value

        location.updates.tryEmit(GeoPoint(48.1001, 11.5))
        runCurrent()
        assertTrue(vm.camera.value === before)
    }

    @Test
    fun longPressEndsFollowingAndCentersThePointKeepingZoom() = runTest(dispatcher) {
        val vm = followingViewModel()
        vm.onCameraIdle(CameraView(here, 16f))
        val pressed = GeoPoint(47.0, 10.0)
        vm.onMapLongClick(pressed)

        assertFalse(vm.following.value)
        val move = vm.camera.value as CameraRequest.MoveTo
        assertEquals(pressed, move.target)
        assertEquals(16f, move.zoom)
        assertTrue(move.animate)
    }

    @Test
    fun pinRightAfterLongPressSavesThePressedPoint() = runTest(dispatcher) {
        val vm = followingViewModel()
        vm.onCameraIdle(CameraView(here, 17f))
        val pressed = GeoPoint(47.0, 10.0)
        vm.onMapLongClick(pressed) // the glide has not ended, no idle yet

        vm.pin()
        waitFor { spots().isNotEmpty() }

        assertEquals(pressed, spots().single().let { GeoPoint(it.latitude, it.longitude) })
    }

    @Test
    fun myLocationFollowsAgain() = runTest(dispatcher) {
        val vm = followingViewModel()
        vm.onMapLongClick(GeoPoint(47.0, 10.0))
        vm.centerOnMyLocation()
        runCurrent()
        assertTrue(vm.following.value)
        val move = vm.camera.value as CameraRequest.MoveTo
        assertEquals(here, move.target)
        assertEquals(MapViewModel.LOCATION_ZOOM, move.zoom)
    }

    @Test
    fun myLocationWithoutAFixDoesNotFollow() = runTest(dispatcher) {
        location.current = null
        val vm = newViewModel()
        vm.centerOnMyLocation()
        runCurrent()
        assertFalse(vm.following.value)
    }

    @Test
    fun listFocusEndsFollowing() = runTest(dispatcher) {
        val vm = followingViewModel()
        val id = repository.createSpot(GeoPoint(47.0, 10.0))
        focus.show(id)
        waitFor { vm.label.value != null }
        assertFalse(vm.following.value)
    }

    @Test
    fun distanceIsAboutRightForShortHops() {
        assertEquals(11.1, distanceMeters(GeoPoint(48.1, 11.5), GeoPoint(48.1001, 11.5)), 0.1)
        assertEquals(7.4, distanceMeters(GeoPoint(48.1, 11.5), GeoPoint(48.1, 11.5001)), 0.1)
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
