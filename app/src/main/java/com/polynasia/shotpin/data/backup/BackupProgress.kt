package com.polynasia.shotpin.data.backup

/** A running backup or restore; [total] is 0 while the photo count is not known yet. */
data class BackupProgress(val kind: Kind, val done: Int = 0, val total: Int = 0) {
    enum class Kind { BACKUP, RESTORE }
}
