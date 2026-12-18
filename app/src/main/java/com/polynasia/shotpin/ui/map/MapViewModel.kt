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

    /** Point picked by long press; "pin" saves it instead of the current location. */
    private val _draft = MutableStateFlow<GeoPoint?>(null)
    val draft: StateFlow<GeoPoint?> = _draft.asStateFlow()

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
            moveTo(fresh, LOCATION_ZOOM, animate = true)
        }
    }

    /** "My location": back to the user's position; also drops a picked point. */
    fun centerOnMyLocation() {
        centeredOnStart = true // any centering counts, e.g. right after a permission grant
        _draft.value = null
        viewModelScope.launch {
            if (!location.isLocationEnabled()) {
                events.send(Event.LocationOff)
                return@launch
            }
            val current = location.currentLocation() ?: run {
                events.send(Event.NoLocation)
                return@launch
            }
            moveTo(current, LOCATION_ZOOM, animate = true)
        }
    }

    fun onMapLongClick(point: GeoPoint) {
        _draft.value = point
    }

    fun onDraftMoved(point: GeoPoint) {
        if (_draft.value != null) _draft.value = point
    }

    fun clearDraft() {
        _draft.value = null
    }

    fun zoomIn() = zoomBy(1f)

    fun zoomOut() = zoomBy(-1f)

    fun cycleViewType() = settings.setMapViewType(viewType.value.next())

    fun onCameraIdle(view: CameraView) = settings.saveCameraView(view)

    /**
     * Saves a spot right away: at the picked point if there is one, else at the current
     * location. The editor then opens for details. "Pin here" needs precise location with
     * the system switch on, and never uses a position older than about two minutes.
     */
    fun pin() {
        if (_busy.value) return
        val picked = _draft.value
        viewModelScope.launch {
            _busy.value = true
            try {
                if (picked != null) {
                    val id = repository.createSpot(picked)
                    // Only drop the draft if it was the one saved (not moved meanwhile).
                    if (_draft.value == picked) _draft.value = null
                    events.send(Event.PinSaved(id))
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

    private fun zoomBy(delta: Float) {
        _camera.value = CameraRequest.ZoomBy(delta, ++requestIds)
    }

    companion object {
        /** App start and "My location": close enough to place a pin precisely. */
        const val LOCATION_ZOOM = 19f
        const val FOCUS_ZOOM = 17f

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

/** Same form as the export uses for undescribed spots, in the device's time zone. */
internal fun pillTime(createdAt: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date(createdAt))
