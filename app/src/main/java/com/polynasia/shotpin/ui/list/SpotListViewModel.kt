package com.polynasia.shotpin.ui.list

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.polynasia.shotpin.ShotPinApp
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.data.backup.BackupFormatException
import com.polynasia.shotpin.data.backup.BackupManager
import com.polynasia.shotpin.data.backup.RestoreResult
import com.polynasia.shotpin.data.db.CategoryEntity
import com.polynasia.shotpin.export.ExportFormat
import com.polynasia.shotpin.export.ExportSpot
import com.polynasia.shotpin.export.DocumentIo
import com.polynasia.shotpin.export.SpotExporter
import com.polynasia.shotpin.model.GeoPoint
import com.polynasia.shotpin.ui.filter.CategoryFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.zip.ZipException

data class SpotListItem(
    val id: Long,
    val position: GeoPoint,
    val description: String,
    val categoryName: String?,
    val categoryColorArgb: Int,
    val createdAt: Long,
)

class SpotListViewModel(
    private val repository: SpotRepository,
    private val filter: CategoryFilter,
    private val documentIo: DocumentIo,
    private val backupManager: BackupManager,
    private val saveScope: CoroutineScope,
    /** App-wide, so a backup still running after the screen was left blocks a second one. */
    private val backupRunning: MutableStateFlow<Boolean>,
) : ViewModel() {

    sealed interface Event {
        data class Exported(val count: Int) : Event
        data object ExportFailed : Event
        data object BackupWritten : Event
        data object BackupFailed : Event
        data class Restored(val result: RestoreResult) : Event
        data object RestoreNotABackup : Event
        data object RestoreFailed : Event
    }

    /** True while a backup or restore runs; menu entries are disabled meanwhile. */
    val busy: StateFlow<Boolean> = backupRunning.asStateFlow()

    private val events = Channel<Event>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    val categories: StateFlow<List<CategoryEntity>> =
        repository.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val selection: StateFlow<Set<Long>> =
        combine(filter.selected, repository.categories, CategoryFilter::effective)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** True when there are spots at all, so an empty filtered list can say why it is empty. */
    val hasSpots: StateFlow<Boolean> = repository.spots.map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val items: StateFlow<List<SpotListItem>> =
        combine(repository.spots, repository.categories, filter.selected) { spots, categories, selected ->
            val byId = categories.associateBy { it.id }
            val active = CategoryFilter.effective(selected, categories)
            spots.filter { CategoryFilter.matches(it.categoryId, active) }.map { spot ->
                val category = spot.categoryId?.let(byId::get)
                SpotListItem(
                    id = spot.id,
                    position = GeoPoint(spot.latitude, spot.longitude),
                    description = spot.description,
                    categoryName = category?.name,
                    categoryColorArgb = category?.colorArgb ?: CategoryFilter.UNCATEGORIZED_COLOR,
                    createdAt = spot.createdAt,
                )
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Exports the spots the current filter shows. Reads fresh data instead of the UI list,
     * and runs in [saveScope] so leaving the screen does not cut the file short.
     */
    fun export(target: Uri, format: ExportFormat, title: String, uncategorizedName: String) {
        saveScope.launch {
            val categories = repository.categories.first()
            val active = CategoryFilter.effective(filter.selected.value, categories)
            val byId = categories.associateBy { it.id }
            val spots = repository.spots.first()
                .filter { CategoryFilter.matches(it.categoryId, active) }
                .map { spot ->
                    val category = spot.categoryId?.let(byId::get)
                    ExportSpot(
                        description = spot.description,
                        categoryName = category?.name,
                        colorArgb = category?.colorArgb ?: CategoryFilter.UNCATEGORIZED_COLOR,
                        latitude = spot.latitude,
                        longitude = spot.longitude,
                        createdAt = spot.createdAt,
                    )
                }
            val content = SpotExporter(uncategorizedName).export(spots, format, title)
            events.send(if (documentIo.write(target, content)) Event.Exported(spots.size) else Event.ExportFailed)
        }
    }

    /** Writes all spots, categories and photos (ignores the filter). */
    fun backup(target: Uri) = runExclusive {
        val ok = documentIo.write(target) { backupManager.writeBackup(it) }
        events.send(if (ok) Event.BackupWritten else Event.BackupFailed)
    }

    fun restore(source: Uri) = runExclusive {
        val event = try {
            documentIo.read(source) { backupManager.restore(it) }?.let { Event.Restored(it) } ?: Event.RestoreFailed
        } catch (_: BackupFormatException) {
            Event.RestoreNotABackup
        } catch (_: ZipException) {
            Event.RestoreNotABackup
        } catch (_: IOException) {
            Event.RestoreFailed
        }
        events.send(event)
    }

    /** Runs in [saveScope]: a backup or restore must not stop when the screen is left. */
    private fun runExclusive(block: suspend () -> Unit) {
        if (!backupRunning.compareAndSet(expect = false, update = true)) return
        saveScope.launch {
            try {
                block()
            } finally {
                backupRunning.value = false
            }
        }
    }

    fun toggleFilter(key: Long) = filter.toggle(key)

    fun clearFilter() = filter.clear()

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as ShotPinApp).container
                SpotListViewModel(
                    container.spotRepository,
                    container.categoryFilter,
                    container.documentIo,
                    container.backupManager,
                    container.appScope,
                    container.backupRunning,
                )
            }
        }
    }
}
