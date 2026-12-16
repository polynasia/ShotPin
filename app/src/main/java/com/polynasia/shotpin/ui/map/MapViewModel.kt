package com.polynasia.shotpin.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.polynasia.shotpin.ShotPinApp
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.location.LocationProvider
import com.polynasia.shotpin.map.MapCamera
import com.polynasia.shotpin.map.MapMarker
import com.polynasia.shotpin.data.db.CategoryEntity
import com.polynasia.shotpin.model.GeoPoint
import com.polynasia.shotpin.ui.filter.CategoryFilter
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MapViewModel(
    private val repository: SpotRepository,
    private val locationProvider: LocationProvider,
    private val filter: CategoryFilter,
) : ViewModel() {

    sealed interface Event {
        data class PinSaved(val spotId: Long) : Event
        data object NoLocation : Event
    }

    val categories: StateFlow<List<CategoryEntity>> =
        repository.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val selection: StateFlow<Set<Long>> =
        combine(filter.selected, repository.categories, CategoryFilter::effective)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val markers: StateFlow<List<MapMarker>> =
        combine(repository.spots, repository.categories, filter.selected) { spots, categories, selected ->
            val colors = categories.associate { it.id to it.colorArgb }
            val active = CategoryFilter.effective(selected, categories)
            spots.filter { CategoryFilter.matches(it.categoryId, active) }.map { spot ->
                MapMarker(
                    id = spot.id,
                    position = GeoPoint(spot.latitude, spot.longitude),
                    title = spot.description,
                    colorArgb = colors[spot.categoryId] ?: CategoryFilter.UNCATEGORIZED_COLOR,
                )
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _camera = MutableStateFlow<MapCamera?>(null)
    val camera: StateFlow<MapCamera?> = _camera.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val events = Channel<Event>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    private var lastLocation: GeoPoint? = null
    private var cameraRequests = 0L

    fun toggleFilter(key: Long) = filter.toggle(key)

    fun clearFilter() = filter.clear()

    fun hasLocationPermission(): Boolean = locationProvider.hasPermission()

    fun centerOnMyLocation() {
        viewModelScope.launch {
            val location = locationProvider.currentLocation() ?: run {
                events.send(Event.NoLocation)
                return@launch
            }
            lastLocation = location
            _camera.value = MapCamera(location, DEFAULT_ZOOM, ++cameraRequests)
        }
    }

    /** Saves a spot at the current position right away; the editor then opens for details. */
    fun pinHere() {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                val location = locationProvider.currentLocation() ?: lastLocation
                if (location == null) {
                    events.send(Event.NoLocation)
                } else {
                    lastLocation = location
                    events.send(Event.PinSaved(repository.createSpot(location)))
                }
            } finally {
                _busy.value = false
            }
        }
    }

    companion object {
        const val DEFAULT_ZOOM = 16f

        val Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as ShotPinApp).container
                MapViewModel(container.spotRepository, container.locationProvider, container.categoryFilter)
            }
        }
    }
}
