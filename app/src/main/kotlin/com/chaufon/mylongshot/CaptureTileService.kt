package com.chaufon.mylongshot

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class CaptureTileService : TileService() {
    override fun onTileAdded() { Settings(this).tileAdded = true }
    override fun onTileRemoved() { Settings(this).tileAdded = false }

    override fun onStartListening() {
        Settings(this).tileAdded = true
        qsTile?.apply {
            state = if (CaptureService.current == null) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        val running = CaptureService.current
        when {
            running != null -> running.stopFromTile()
            isLocked -> unlockAndRun { begin() }
            else -> begin()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun begin() {
        val intent = Intent(this, ConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            startActivityAndCollapse(intent)
        }
    }
}
