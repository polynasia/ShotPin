package com.polynasia.shotpin.ui

import com.polynasia.shotpin.data.backup.RestoreResult

/**
 * Outcome of work that outlives the screen that started it (export, backup, restore,
 * photo import).
 * Sent through `AppContainer.backgroundResults` and shown by MainActivity, so the user
 * still sees it after leaving the screen.
 */
sealed interface BackgroundResult {
    data class Exported(val count: Int) : BackgroundResult
    data object ExportFailed : BackgroundResult
    data object BackupWritten : BackgroundResult
    data object BackupFailed : BackgroundResult
    data class Restored(val result: RestoreResult) : BackgroundResult
    data object RestoreNotABackup : BackgroundResult
    data object RestoreFailed : BackgroundResult
    data object PhotosFailed : BackgroundResult
}
