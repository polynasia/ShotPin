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
import com.polynasia.shotpin.data.backup.BackupProgress
import com.polynasia.shotpin.data.db.CategoryEntity
import com.polynasia.shotpin.export.ExportFormat
import com.polynasia.shotpin.export.ExportSpot
import com.polynasia.shotpin.export.DocumentIo
import com.polynasia.shotpin.export.SpotExporter
import com.polynasia.shotpin.model.GeoPoint
import com.polynasia.shotpin.ui.BackgroundResult
import com.polynasia.shotpin.ui.filter.CategoryFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.zip.ZipException

data class SpotListItem(
    val id: Long,
    val position: GeoPoint,
    val description: String,
    val notes: String,
    /** Null or empty while unknown. */
    val address: String?,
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
    private val backupProgress: MutableStateFlow<BackupProgress?>,
    /** App-wide, so results still reach the user after the list screen was left. */
    private val results: SendChannel<BackgroundResult>,
    /** Starts the foreground service that keeps the process alive during the work. */
    private val keepAlive: () -> Unit,
) : ViewModel() {
    /** True while a backup or restore runs; menu entries are disabled meanwhile. */
    val busy: StateFlow<Boolean> = backupProgress.map { it != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, backupProgress.value != null)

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
                    notes = spot.notes,
                    address = spot.address,
                    categoryName = category?.name,
                    categoryColorArgb = category?.colorArgb ?: CategoryFilter.UNCATEGORIZED_COLOR,
                    createdAt = spot.createdAt,
                )
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _marked = MutableStateFlow<Set<Long>>(emptySet())

    /**
     * Spots ticked for deleting several at once (selection mode while not empty). Only spots
     * the list still shows count: a spot hidden by the filter or deleted elsewhere drops out,
     * so a bulk delete never removes something the user cannot see.
     */
    val marked: StateFlow<Set<Long>> =
        combine(_marked, items) { marked, list -> marked intersect list.mapTo(HashSet()) { it.id } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    init {
        // Spots the filter hides (or that were deleted) leave the selection for good; they
        // must not come back ticked when the filter changes again.
        viewModelScope.launch {
            items.collect { list ->
                val shown = list.mapTo(HashSet()) { it.id }
                _marked.update { it intersect shown }
            }
        }
    }

    // Changes build on the raw set (not on [marked], which updates a dispatch later, so two
    // quick taps would see the same old state), pruned to what the list shows.
    private fun shownIds(): Set<Long> = items.value.mapTo(HashSet()) { it.id }

    fun toggleMarked(id: Long) = _marked.update { raw ->
        val current = raw intersect shownIds()
        if (id in current) current - id else current + id
    }

    fun markAll() {
        _marked.value = shownIds()
    }

    fun clearMarked() {
        _marked.value = emptySet()
    }

    /** Deletes the ticked spots with their photos; runs on even if the screen is left. */
    fun deleteMarked() {
        val ids = _marked.value intersect shownIds()
        _marked.value = emptySet()
        if (ids.isEmpty()) return
        saveScope.launch { ids.forEach { repository.deleteSpot(it) } }
    }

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
                        notes = spot.notes,
                        address = spot.address,
                        headingDegrees = spot.headingDegrees,
                        accuracyMeters = spot.accuracyMeters,
                    )
                }
            val content = SpotExporter(uncategorizedName).export(spots, format, title)
            results.send(if (documentIo.write(target, content)) BackgroundResult.Exported(spots.size) else BackgroundResult.ExportFailed)
        }
    }

    /** Writes all spots, categories and photos (ignores the filter). */
    fun backup(target: Uri) = runExclusive(BackupProgress.Kind.BACKUP) { onProgress ->
        // A half-written ZIP would look like a valid backup in the folder.
        val ok = documentIo.write(target, deleteOnFailure = true) { backupManager.writeBackup(it, onProgress = onProgress) }
        results.send(if (ok) BackgroundResult.BackupWritten else BackgroundResult.BackupFailed)
    }

    fun restore(source: Uri) = runExclusive(BackupProgress.Kind.RESTORE) { onProgress ->
        val event = try {
            documentIo.read(source) { backupManager.restore(it, onProgress) }?.let { BackgroundResult.Restored(it) } ?: BackgroundResult.RestoreFailed
        } catch (_: BackupFormatException) {
            BackgroundResult.RestoreNotABackup
        } catch (_: ZipException) {
            BackgroundResult.RestoreNotABackup
        } catch (_: IOException) {
            BackgroundResult.RestoreFailed
        }
        results.send(event)
    }

    /**
     * Runs in [saveScope]: a backup or restore must not stop when the screen is left, and
     * [keepAlive] keeps Android from freezing or killing the process meanwhile.
     */
    private fun runExclusive(
        kind: BackupProgress.Kind,
        block: suspend (onProgress: (Int, Int) -> Unit) -> Unit,
    ) {
        if (!backupProgress.compareAndSet(expect = null, update = BackupProgress(kind))) return
        keepAlive()
        saveScope.launch {
            try {
                block { done, total -> backupProgress.value = BackupProgress(kind, done, total) }
            } finally {
                backupProgress.value = null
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
                    container.backupProgress,
                    container.backgroundResults,
                    container::startBackupService,
                )
            }
        }
    }
}
