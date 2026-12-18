package com.polynasia.shotpin.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.polynasia.shotpin.ShotPinApp
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.data.db.CategoryEntity
import com.polynasia.shotpin.data.settings.AppSettings
import com.polynasia.shotpin.location.LocationSource
import com.polynasia.shotpin.location.PinHere
import com.polynasia.shotpin.map.CameraGesture
import com.polynasia.shotpin.map.CameraRequest
import com.polynasia.shotpin.map.CameraView
import com.polynasia.shotpin.map.LabelRequest
import com.polynasia.shotpin.map.MapMarker
import com.polynasia.shotpin.map.MapViewType
import com.polynasia.shotpin.model.GeoPoint
import com.polynasia.shotpin.ui.filter.CategoryFilter
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.random.Random
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MapViewModel(
    private val repository: SpotRepository,
    private val location: LocationSource,
    private val filter: CategoryFilter,
    private val settings: AppSettings,
    focus: MapFocus,
) : ViewModel() {

    sealed interface Event {
        data class PinSaved(val spotId: Long) : Event
        data object NoLocation : Event
        data object NoPermission : Event
        data object LocationOff : Event
        data object ApproximateOnly : Event
    }

    /** Where the map starts: the last view, or an overview before the map was ever used. */
    val initialView: CameraView = settings.lastCameraView() ?: OVERVIEW

    val viewType: StateFlow<MapViewType> = settings.mapViewType

    val categories: StateFlow<List<CategoryEntity>> =
        repository.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val selection: StateFlow<Set<Long>> =
        combine(filter.selected, repository.categories, CategoryFilter::effective)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    // No exception for spots shown from the list: the list applies the same filter, so a
    // spot tapped there is always on the map.
    val markers: StateFlow<List<MapMarker>> =
        combine(repository.spots, repository.categories, filter.selected) { spots, categories, selected ->
            val colors = categories.associate { it.id to it.colorArgb }
            val active = CategoryFilter.effective(selected, categories)
            spots.filter { CategoryFilter.matches(it.categoryId, active) }.map { spot ->
                val title = spot.description.trim().lineSequence().firstOrNull().orEmpty()
                MapMarker(
                    id = spot.id,
                    position = GeoPoint(spot.latitude, spot.longitude),
                    title = title,
                    snippet = "",
                    colorArgb = colors[spot.categoryId] ?: CategoryFilter.UNCATEGORIZED_COLOR,
                    // Undescribed spots (often from quick access) show when they were saved.
                    pillTitle = title.ifBlank { pillTime(spot.createdAt) },
                )
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _camera = MutableStateFlow<CameraRequest?>(null)
    val camera: StateFlow<CameraRequest?> = _camera.asStateFlow()

    private val _label = MutableStateFlow<LabelRequest?>(null)
    val label: StateFlow<LabelRequest?> = _label.asStateFlow()

    /**
     * The map keeps the user's position under the crosshair; "pin" then saves a fresh fix.
     * On after the start centering and "My location"; off once the user pans, long-presses or
     * jumps to a spot from the list, and "pin" saves the map center. Never on without permission.
     */
    private val _following = MutableStateFlow(false)
    val following: StateFlow<Boolean> = _following.asStateFlow()

    /** Map center as of the last time the camera stopped. */
    private var lastView: CameraView = initialView

    /** Newest fix from the location updates, to re-center after a zoom gesture. */
    private var lastFix: GeoPoint? = null

    /**
     * Where following last put the map. Not [lastView]: that only changes once the camera
     * stops, so a fix arriving during the fly-in would compare against the old place.
     */
    private var followTarget: GeoPoint? = null

    /** Haptics on start/end of following, but not for the very first start (screen-owned). */
    var followedBefore = false

    /** A gesture is moving the map: following must not pull the map from under the finger. */
    private var gestureActive = false

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val pinHere = PinHere(location, repository)

    private val events = Channel<Event>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    // Random start: the renderer keeps the last applied id across process death, and a
    // fresh ViewModel counting from 0 could otherwise repeat it and be ignored.
    private var requestIds = Random.nextLong(Long.MAX_VALUE / 2)
    private var centeredOnStart = false
    private var startJob: Job? = null

    /** Decided once: the camera-idle callback saves a view as soon as the map is shown. */
    private val hadSavedView = settings.lastCameraView() != null

    init {
        viewModelScope.launch {
            focus.spotIds.collect { spotId ->
                // Before any suspension: a slow start fix must not pull the camera away again.
                centeredOnStart = true
                startJob?.cancel()
                _following.value = false
                showSpot(spotId)
            }
        }
    }

    fun toggleFilter(key: Long) = filter.toggle(key)

    fun clearFilter() = filter.clear()

    /** Permission just granted: the start centering if it has not run yet, else "my location". */
    fun onLocationGranted() {
        if (centeredOnStart) centerOnMyLocation() else centerOnStart()
    }

    fun hasLocationPermission(): Boolean = location.hasPermission()

    fun hasPreciseLocationPermission(): Boolean = location.hasPrecisePermission()

    /**
     * Centers on the user once per ViewModel, not each time the map is shown again. Without a
     * saved view (first start) it jumps to the last known position first, so the map does not
     * fly in from far away while waiting for a fresh fix.
     */
    fun centerOnStart() {
        if (centeredOnStart) return
        centeredOnStart = true
        startJob = viewModelScope.launch {
            if (!hadSavedView) {
                location.lastKnownLocation()?.let { moveTo(it, LOCATION_ZOOM, animate = false) }
            }
            val fresh = location.currentLocation() ?: return@launch
            lastFix = fresh
            followTarget = fresh
            _following.value = true
            moveTo(fresh, LOCATION_ZOOM, animate = true)
        }
    }

    /** "My location": back to the user's position, which the map then follows again. */
    fun centerOnMyLocation() {
        centeredOnStart = true // any centering counts, e.g. right after a permission grant
        viewModelScope.launch {
            if (!location.isLocationEnabled()) {
                events.send(Event.LocationOff)
                return@launch
            }
            val current = location.currentLocation() ?: run {
                events.send(Event.NoLocation)
                return@launch
            }
            lastFix = current
            followTarget = current
            _following.value = true
            moveTo(current, LOCATION_ZOOM, animate = true)
        }
    }

    /** Long press: brings the pressed point under the crosshair, keeping the zoom. */
    fun onMapLongClick(point: GeoPoint) {
        _following.value = false
        // "Pin" right away, during the glide, must save the pressed point.
        lastView = CameraView(point, lastView.zoom)
        moveTo(point, lastView.zoom, animate = true)
    }

    fun zoomIn() = zoomBy(1f)

    fun zoomOut() = zoomBy(-1f)

    fun cycleViewType() = settings.setMapViewType(viewType.value.next())

    fun onCameraGestureStart() {
        gestureActive = true
    }

    /** The map stays where it is; "My location" follows again. */
    fun stopFollowing() {
        _following.value = false
    }

    /** Showing a marker's label: following would slide it off the screen with the next fix. */
    fun onMarkerClick() {
        _following.value = false
    }

    /**
     * The camera stopped. A pan ends following. A zoom gesture does not: pinch and double tap
     * zoom around the fingers, so the map is put back on the user, who only wanted a closer
     * look.
     */
    fun onCameraIdle(view: CameraView, gesture: CameraGesture = CameraGesture.NONE) {
        settings.saveCameraView(view)
        lastView = view
        gestureActive = false
        when (gesture) {
            CameraGesture.NONE -> Unit
            CameraGesture.PAN -> _following.value = false
            CameraGesture.ZOOM -> if (_following.value) lastFix?.let(::follow)
        }
    }

    /**
     * Keeps the map on the user while following; collect while the map is visible. Small
     * moves are ignored, so GPS jitter at high zoom does not make the map twitch.
     */
    suspend fun followLocation() {
        location.locationUpdates().collect { fix ->
            lastFix = fix
            val shown = followTarget ?: lastView.target
            if (_following.value && !gestureActive && distanceMeters(fix, shown) > FOLLOW_MIN_METERS) {
                follow(fix)
            }
        }
    }

    /**
     * Saves a spot right away: while following at a fresh fix (the map center may lag behind
     * the user), else at the map center. The editor then opens for details; the map stays, so
     * several spots nearby can follow. A fix needs precise location with the system switch on,
     * and is never older than about two minutes.
     */
    fun pin() {
        if (_busy.value) return
        val center = lastView.target
        val atCenter = !_following.value
        viewModelScope.launch {
            _busy.value = true
            try {
                if (atCenter) {
                    events.send(Event.PinSaved(repository.createSpot(center)))
                } else {
                    events.send(
                        when (val result = pinHere.save()) {
                            is PinHere.Result.Saved -> Event.PinSaved(result.spotId)
                            PinHere.Result.NoPermission -> Event.NoPermission
                            PinHere.Result.LocationOff -> Event.LocationOff
                            PinHere.Result.ApproximateOnly -> Event.ApproximateOnly
                            PinHere.Result.NoLocation -> Event.NoLocation
                        },
                    )
                }
            } finally {
                _busy.value = false
            }
        }
    }

    private suspend fun showSpot(spotId: Long) {
        val spot = repository.observeSpot(spotId).first() ?: return
        moveTo(GeoPoint(spot.latitude, spot.longitude), FOCUS_ZOOM, animate = true)
        _label.value = LabelRequest(spotId, ++requestIds)
    }

    private fun moveTo(target: GeoPoint, zoom: Float, animate: Boolean) {
        _camera.value = CameraRequest.MoveTo(target, zoom, animate, ++requestIds)
    }

    private fun follow(target: GeoPoint) {
        followTarget = target
        _camera.value = CameraRequest.Follow(target, ++requestIds)
    }

    private fun zoomBy(delta: Float) {
        _camera.value = CameraRequest.ZoomBy(delta, ++requestIds)
    }

    companion object {
        /** App start and "My location": close enough to place a pin precisely. */
        const val LOCATION_ZOOM = 19f
        const val FOCUS_ZOOM = 17f

        /** Following ignores smaller moves of the fix (GPS jitter). */
        const val FOLLOW_MIN_METERS = 3.0

        /** Germany as a whole, for the very first start without a known position. */
        val OVERVIEW = CameraView(GeoPoint(51.16, 10.45), 5.5f)

        val Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as ShotPinApp).container
                MapViewModel(
                    container.spotRepository,
                    container.locationProvider,
                    container.categoryFilter,
                    container.settings,
                    container.mapFocus,
                )
            }
        }
    }
}

/** Short distances only (equirectangular); exact enough for the follow threshold. */
internal fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
    val metersPerDegree = 111_320.0
    val dLat = (a.latitude - b.latitude) * metersPerDegree
    val dLon = (a.longitude - b.longitude) * metersPerDegree * cos(Math.toRadians((a.latitude + b.latitude) / 2))
    return hypot(dLat, dLon)
}

/** Same form as the export uses for undescribed spots, in the device's time zone. */
internal fun pillTime(createdAt: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date(createdAt))
