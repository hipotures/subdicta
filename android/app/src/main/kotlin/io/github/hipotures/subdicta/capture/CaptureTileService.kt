package io.github.hipotures.subdicta.capture

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.hipotures.subdicta.subdicta

/** Quick Settings tile: takes a Subdicta screenshot of the app under the shade. */
class CaptureTileService : TileService() {
    override fun onTileAdded() {
        subdicta.prefs.tileAdded = true
    }

    override fun onTileRemoved() {
        subdicta.prefs.tileAdded = false
    }

    override fun onStartListening() {
        subdicta.prefs.tileAdded = true
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            subtitle = if (CaptureService.instance != null) null else "Enable in Subdicta"
            updateTile()
        }
    }

    override fun onClick() {
        val service = CaptureService.instance
        if (service != null) {
            service.captureFromShade()
            return
        }
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }
}
