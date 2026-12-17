package com.polynasia.shotpin.service

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.polynasia.shotpin.R
import com.polynasia.shotpin.ShotPinApp
import com.polynasia.shotpin.data.backup.BackupProgress
import com.polynasia.shotpin.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps the process in the foreground while a backup or restore runs, so Android does not
 * freeze or kill it when the user leaves the app; a killed backup leaves a truncated ZIP.
 * The work itself runs in `AppContainer.appScope`; this service only mirrors
 * `AppContainer.backupProgress` in a notification and stops once it turns null.
 */
class BackupService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val progress = (application as ShotPinApp).container.backupProgress
        // Always first: a service started with startForegroundService must reach this in time,
        // even if the work has already finished.
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(progress.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        if (watcher == null) {
            watcher = scope.launch {
                progress.collect { current ->
                    if (current == null) {
                        stop()
                    } else {
                        NotificationManagerCompat.from(this@BackupService).let { manager ->
                            if (manager.areNotificationsEnabled()) manager.notify(NOTIFICATION_ID, notification(current))
                        }
                        // The system drops too frequent updates; StateFlow hands over the latest.
                        delay(UPDATE_INTERVAL_MILLIS)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15+ limits dataSync services (6 hours a day); end cleanly when told. */
    override fun onTimeout(startId: Int, fgsType: Int) = stop()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun stop() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(progress: BackupProgress?) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_backup)
            .setContentTitle(
                getString(if (progress?.kind == BackupProgress.Kind.RESTORE) R.string.notification_restoring else R.string.notification_backing_up),
            )
            .apply {
                if (progress != null && progress.total > 0) {
                    setContentText(getString(R.string.notification_photo_progress, progress.done, progress.total))
                    setProgress(progress.total, progress.done, false)
                } else {
                    setProgress(0, 0, true)
                }
            }
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .build()

    companion object {
        private const val CHANNEL_ID = "backup"
        private const val NOTIFICATION_ID = 1
        private const val UPDATE_INTERVAL_MILLIS = 500L

        /**
         * Best effort: without the service the work still runs, only unprotected (e.g. when
         * Android refuses a foreground service start from the background).
         */
        fun start(context: Context) {
            NotificationManagerCompat.from(context).createNotificationChannel(
                NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                    .setName(context.getString(R.string.notification_channel_backup))
                    .build(),
            )
            try {
                ContextCompat.startForegroundService(context, Intent(context, BackupService::class.java))
            } catch (_: IllegalStateException) {
                // ForegroundServiceStartNotAllowedException (Android 12+) is an IllegalStateException.
            } catch (_: SecurityException) {
                // Missing manifest permission in a broken build; the work still runs.
            }
        }
    }
}
