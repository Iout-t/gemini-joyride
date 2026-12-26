package com.example.geminijoyride

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class JoyrideTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState(ScreenCaptureService.isRunning)
    }

    override fun onClick() {
        super.onClick()
        if (ScreenCaptureService.isRunning) {
            stopService(Intent(this, ScreenCaptureService::class.java))
            updateTileState(false)
        } else {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(
                    PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
                )
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
    }

    private fun updateTileState(active: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (active) "Joyride Active" else "Gemini Joyride"
        tile.updateTile()
    }
}
