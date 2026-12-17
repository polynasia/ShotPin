package com.polynasia.shotpin.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.polynasia.shotpin.ui.quickpin.QuickPinActivity

/** Quick Settings tile "Pin spot here": opens the quick access window. */
class QuickPinTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        // An action, not a switch: always shown as inactive.
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val intent = QuickPinActivity.intent(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            // The Intent variant is the only one before Android 14 (and throws from 14 on).
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
