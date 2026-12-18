package com.polynasia.shotpin.ui.spot

import android.net.Uri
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
import com.polynasia.shotpin.data.db.PhotoEntity
import com.polynasia.shotpin.location.HeadingSource
import com.polynasia.shotpin.model.GeoPoint
import com.polynasia.shotpin.ui.BackgroundResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

data class SpotEditorState(
    val loaded: Boolean = false,
    val missing: Boolean = false,
    val position: GeoPoint? = null,
    val createdAt: Long = 0,
    val description: String = "",
    val notes: String = "",
    val categoryId: Long? = null,
    /** GPS accuracy at pinning (meters); null for spots pinned elsewhere than at a fix. */
    val accuracyMeters: Float? = null,
    /** Viewing direction, degrees from true north; null: none. */
    val headingDegrees: Float? = null,
    /** A compass reading is under way. */
    val measuring: Boolean = false,
)

/**
 * Edits one spot. Changes are saved automatically: description and notes after a short
 * pause in typing, everything else immediately. [saveScope] outlives the screen so a
 * pending save still lands when the user leaves right after typing.
 */
class SpotEditorViewModel(
    private val spotId: Long,
    private val repository: SpotRepository,
    private val saveScope: CoroutineScope,
    /** App-wide: an import can finish after the editor is gone. */
    private val results: SendChannel<BackgroundResult>,
    private val heading: HeadingSource,
    private val saveDelayMillis: Long = 500,
    /** Set right after a pin at a vague fix; shown once as a hint. */
    weakGpsMeters: Int? = null,
) : ViewModel() {

    sealed interface Event {
        data object Deleted : Event
        data object NoCompassReading : Event
        data class WeakGps(val accuracyMeters: Int) : Event
    }

    val hasCompass: Boolean = heading.hasCompass()

    private val _state = MutableStateFlow(SpotEditorState())
    val state: StateFlow<SpotEditorState> = _state.asStateFlow()

    val categories: StateFlow<List<CategoryEntity>> =
        repository.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val photos: StateFlow<List<PhotoEntity>> =
        repository.observePhotos(spotId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Live, because the lookup may finish while the editor is open (e.g. a new spot). */
    val address: StateFlow<String?> = repository.observeSpot(spotId).map { it?.address }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val events = Channel<Event>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    private var pendingSave: Job? = null
    @Volatile private var deleted = false
    private val saveLock = Mutex()

    init {
        weakGpsMeters?.let { events.trySend(Event.WeakGps(it)) }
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
                    notes = spot.notes,
                    categoryId = spot.categoryId,
                    accuracyMeters = spot.accuracyMeters,
                    headingDegrees = spot.headingDegrees,
                )
            }
        }
    }

    fun onDescriptionChange(text: String) {
        if (!_state.value.loaded) return
        _state.update { it.copy(description = text) }
        scheduleSave()
    }

    /** A whole new description at once (e.g. after dictation); saved immediately. */
    fun onDescriptionCommitted(text: String) {
        if (!_state.value.loaded) return
        _state.update { it.copy(description = text) }
        saveNow()
    }

    fun onNotesChange(text: String) {
        if (!_state.value.loaded) return
        _state.update { it.copy(notes = text) }
        scheduleSave()
    }

    /** New notes at once (e.g. after dictation); saved immediately. */
    fun onNotesCommitted(text: String) {
        if (!_state.value.loaded) return
        _state.update { it.copy(notes = text) }
        saveNow()
    }

    fun onCategorySelected(categoryId: Long?) {
        if (!_state.value.loaded) return
        _state.update { it.copy(categoryId = categoryId) }
        saveNow()
    }

    /** One of the eight compass points (index into COMPASS_POINTS), or null for none. */
    fun onDirectionPicked(pointIndex: Int?) {
        if (!_state.value.loaded) return
        setHeading(pointIndex?.let { it * 45f })
    }

    /** Takes the direction the phone points to now (the user aims it at the subject). */
    fun measureDirection() {
        val position = _state.value.position ?: return
        if (_state.value.measuring) return
        _state.update { it.copy(measuring = true) }
        viewModelScope.launch {
            val measured = heading.magneticHeading()?.let { heading.trueHeading(it, position) }
            _state.update { it.copy(measuring = false) }
            if (measured == null) events.send(Event.NoCompassReading) else setHeading(measured)
        }
    }

    private fun setHeading(degrees: Float?) {
        _state.update { it.copy(headingDegrees = degrees) }
        saveScope.launch {
            // Read under the lock: of two quick picks, whichever write runs last stores the newest.
            saveLock.withLock { if (!deleted) repository.setHeading(spotId, _state.value.headingDegrees) }
        }
    }

    /** Called when the screen goes away; writes a pending text change at once. */
    fun flush() {
        if (pendingSave?.isActive == true) saveNow()
    }

    /** A new camera target in the photo store; the screen hands its URI to the camera. */
    fun newCameraTarget(): Pair<String, Uri> = repository.photoStore.newCameraTarget()

    /** Camera returned; keeps the file if an image was written, else removes it. */
    fun onCameraResult(fileName: String, success: Boolean) {
        saveScope.launch {
            val store = repository.photoStore
            if (success && !deleted && store.hasContent(fileName)) {
                if (!repository.addPhoto(spotId, fileName)) results.send(BackgroundResult.PhotosFailed)
            } else {
                store.delete(fileName)
            }
        }
    }

    /** Copies picked images; runs in [saveScope] so leaving the screen does not cancel it. */
    fun importPhotos(sources: List<Uri>) {
        if (sources.isEmpty() || deleted) return
        saveScope.launch {
            val failed = repository.importPhotos(spotId, sources)
            if (failed > 0) results.send(BackgroundResult.PhotosFailed)
        }
    }

    fun photoFile(photo: PhotoEntity): File = repository.photoStore.file(photo.fileName)

    fun deletePhoto(photo: PhotoEntity) {
        saveScope.launch { repository.deletePhoto(photo) }
    }

    fun delete() {
        deleted = true
        pendingSave?.cancel()
        // saveScope: leaving the screen mid-delete must not cancel the file cleanup.
        saveScope.launch {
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
            repository.updateDetails(spotId, snapshot.description, snapshot.notes, snapshot.categoryId)
        }
    }

    companion object {
        const val ARG_SPOT_ID = "spotId"
        const val ARG_WEAK_GPS = "weakGps"
        private const val KEY_WEAK_GPS_SHOWN = "weakGpsShown"

        val Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as ShotPinApp).container
                val handle: SavedStateHandle = createSavedStateHandle()
                SpotEditorViewModel(
                    spotId = requireNotNull(handle.get<Long>(ARG_SPOT_ID)),
                    repository = container.spotRepository,
                    saveScope = container.appScope,
                    results = container.backgroundResults,
                    heading = container.compass,
                    // Once per pin: not again when the screen comes back after process death.
                    weakGpsMeters = handle.get<Int>(ARG_WEAK_GPS)
                        ?.takeIf { it >= 0 && handle.get<Boolean>(KEY_WEAK_GPS_SHOWN) != true }
                        ?.also { handle[KEY_WEAK_GPS_SHOWN] = true },
                )
            }
        }
    }
}
