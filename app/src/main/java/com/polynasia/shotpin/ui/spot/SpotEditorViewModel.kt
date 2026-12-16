package com.polynasia.shotpin.ui.spot

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.polynasia.shotpin.ShotPinApp
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.data.db.CategoryEntity
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SpotEditorState(
    val loaded: Boolean = false,
    val missing: Boolean = false,
    val position: GeoPoint? = null,
    val createdAt: Long = 0,
    val description: String = "",
    val categoryId: Long? = null,
)

/**
 * Edits one spot. Changes are saved automatically: the description after a short
 * pause in typing, everything else immediately. [saveScope] outlives the screen so a
 * pending save still lands when the user leaves right after typing.
 */
class SpotEditorViewModel(
    private val spotId: Long,
    private val repository: SpotRepository,
    private val saveScope: CoroutineScope,
    private val saveDelayMillis: Long = 500,
) : ViewModel() {

    enum class Event { Deleted }

    private val _state = MutableStateFlow(SpotEditorState())
    val state: StateFlow<SpotEditorState> = _state.asStateFlow()

    val categories: StateFlow<List<CategoryEntity>> =
        repository.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val events = Channel<Event>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    private var pendingSave: Job? = null
    @Volatile private var deleted = false
    private val saveLock = Mutex()

    init {
        viewModelScope.launch {
            val spot = repository.observeSpot(spotId).first()
            _state.value = if (spot == null) {
                SpotEditorState(loaded = true, missing = true)
            } else {
                SpotEditorState(
                    loaded = true,
                    position = GeoPoint(spot.latitude, spot.longitude),
                    createdAt = spot.createdAt,
                    description = spot.description,
                    categoryId = spot.categoryId,
                )
            }
        }
    }

    fun onDescriptionChange(text: String) {
        if (!_state.value.loaded) return
        _state.update { it.copy(description = text) }
        scheduleSave()
    }

    fun onDictation(text: String) {
        if (!_state.value.loaded) return
        _state.update { it.copy(description = DescriptionText.append(it.description, text)) }
        saveNow()
    }

    fun onCategorySelected(categoryId: Long?) {
        if (!_state.value.loaded) return
        _state.update { it.copy(categoryId = categoryId) }
        saveNow()
    }

    /** Called when the screen goes away; writes a pending description change at once. */
    fun flush() {
        if (pendingSave?.isActive == true) saveNow()
    }

    fun delete() {
        deleted = true
        pendingSave?.cancel()
        viewModelScope.launch {
            saveLock.withLock { repository.deleteSpot(spotId) }
            events.send(Event.Deleted)
        }
    }

    private fun scheduleSave() {
        pendingSave?.cancel()
        pendingSave = viewModelScope.launch {
            delay(saveDelayMillis)
            persist()
        }
    }

    private fun saveNow() {
        pendingSave?.cancel()
        pendingSave = null
        saveScope.launch { persist() }
    }

    private suspend fun persist() {
        saveLock.withLock {
            // Read state under the lock so a slower earlier save can never overwrite a newer
            // one, and re-check for a delete that started while waiting.
            val snapshot = _state.value
            if (deleted || snapshot.missing) return
            repository.updateDetails(spotId, snapshot.description, snapshot.categoryId)
        }
    }

    companion object {
        const val ARG_SPOT_ID = "spotId"

        val Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as ShotPinApp).container
                val handle: SavedStateHandle = createSavedStateHandle()
                SpotEditorViewModel(
                    spotId = requireNotNull(handle.get<Long>(ARG_SPOT_ID)),
                    repository = container.spotRepository,
                    saveScope = container.appScope,
                )
            }
        }
    }
}
