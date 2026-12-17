package com.polynasia.shotpin

import android.content.Context
import com.polynasia.shotpin.data.PhotoStore
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.data.backup.BackupManager
import com.polynasia.shotpin.data.backup.BackupProgress
import com.polynasia.shotpin.data.settings.AppSettings
import com.polynasia.shotpin.export.DocumentIo
import com.polynasia.shotpin.data.db.ShotPinDatabase
import com.polynasia.shotpin.location.LocationProvider
import com.polynasia.shotpin.map.MapRenderer
import com.polynasia.shotpin.map.google.GoogleMapRenderer
import com.polynasia.shotpin.service.BackupService
import com.polynasia.shotpin.ui.BackgroundResult
import com.polynasia.shotpin.ui.filter.CategoryFilter
import com.polynasia.shotpin.ui.map.MapFocus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow

/** Manual dependency wiring; small enough that a DI framework would not pay off. */
class AppContainer(private val context: Context) {
    private val database = ShotPinDatabase.build(context)

    private val photoStore = PhotoStore(context)
    val spotRepository = SpotRepository(database, photoStore)
    val backupManager = BackupManager(database, photoStore)
    /** Non-null while a backup or restore runs; also guards against running two at once. */
    val backupProgress = MutableStateFlow<BackupProgress?>(null)
    val backgroundResults = Channel<BackgroundResult>(Channel.BUFFERED)
    val locationProvider = LocationProvider(context)
    val categoryFilter = CategoryFilter()
    val settings = AppSettings(context)
    val mapFocus = MapFocus()
    val documentIo = DocumentIo(context)

    /** For writes that must finish even when the screen that started them is gone. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Protects a running backup or restore from being frozen or killed in the background. */
    fun startBackupService() = BackupService.start(context)

    /** Single switch point for the map provider. */
    val mapRenderer: MapRenderer = GoogleMapRenderer
}
