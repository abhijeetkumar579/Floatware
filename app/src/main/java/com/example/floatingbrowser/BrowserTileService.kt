package com.example.floatingbrowser

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** The "Floating Browser" Quick Settings tile. */
class BrowserTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) {
            unlockAndRun { openBrowser() }
        } else {
            openBrowser()
        }
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val running = FloatingBrowserService.isRunning
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = if (running) "Open" else "Tap to open"
        tile.updateTile()
    }

    private fun openBrowser() {
        // With the overlay permission granted, start the service directly so the game
        // underneath is never interrupted. If Android refuses, fall back to the helper activity.
        if (Settings.canDrawOverlays(this)) {
            try {
                startForegroundService(FloatingBrowserService.showIntent(this, null))
                return
            } catch (e: Exception) {
                // fall through to the activity path
            }
        }
        val intent = Intent(this, LaunchActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
