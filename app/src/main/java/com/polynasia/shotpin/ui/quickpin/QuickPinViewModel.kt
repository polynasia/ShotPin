package com.polynasia.shotpin.ui.quickpin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.polynasia.shotpin.ShotPinApp
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.location.HeadingSource
import com.polynasia.shotpin.location.LocationSource
import com.polynasia.shotpin.location.PinHere
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The quick access window (app shortcut, Quick Settings tile): saves a spot at the current
 * position right away. One attempt per window; a retry follows the user's action on a
 * failure hint (allow precise location, turn location on, try again).
 */
class QuickPinViewModel(
    location: LocationSource,
    heading: HeadingSource,
    repository: SpotRepository,
    /**
     * Outlives the ViewModel so a fix that arrives as the window goes away is still saved.
     * The window itself cannot be closed while saving: location access ends with it.
     */
    private val saveScope: CoroutineScope,
) : ViewModel() {
    sealed interface State {
        data object Saving : State
        /** [weakAccuracyMeters]: the fix was vague; the window says so. */
        data class Saved(val spotId: Long, val weakAccuracyMeters: Int? = null) : State
        /** Why "pin here" could not save; never [PinHere.Result.Saved]. */
        data class Failed(val reason: PinHere.Result) : State
    }

    private val pinHere = PinHere(location, heading, repository)

    private val _state = MutableStateFlow<State>(State.Saving)
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        save()
    }

    /** Tries again after a failure; ignored while saving or once saved. */
    fun retry() {
        if (_state.value is State.Failed) save()
    }

    private fun save() {
        _state.value = State.Saving
        // A database error counts as "no location": the window offers a retry either way.
        val result = saveScope.async { runCatching { pinHere.save() }.getOrDefault(PinHere.Result.NoLocation) }
        viewModelScope.launch {
            _state.value = when (val done = result.await()) {
                is PinHere.Result.Saved -> State.Saved(done.spotId, done.weakAccuracyMeters)
                else -> State.Failed(done)
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as ShotPinApp).container
                QuickPinViewModel(
                    container.locationProvider,
                    container.compass,
                    container.spotRepository,
                    container.appScope,
                )
            }
        }
    }
}
