package com.kefir.messenger

import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat

class KefirTileService : TileService() {

    override fun onTileAdded() {
        super.onTileAdded()
        updateTileState()
    }

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val currentlyActive = AppPrefs.isBackgroundEnabled(this) &&
            (KefirBackgroundService.isRunning || AppPrefs.getRooms(this).isEmpty())
        val newState = !currentlyActive
        AppPrefs.setBackgroundEnabled(this, newState)

        val serviceIntent = Intent(this, KefirBackgroundService::class.java).apply {
            action = KefirBackgroundService.ACTION_SYNC_ROOMS
        }

        if (newState) {
            KefirKeepAliveJobService.schedule(this)
            if (AppPrefs.getRooms(this).isNotEmpty()) {
                ContextCompat.startForegroundService(this, serviceIntent)
            }
        } else {
            KefirKeepAliveJobService.cancel(this)
            stopService(serviceIntent)
        }

        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        var enabled = AppPrefs.isBackgroundEnabled(this)
        if (enabled && AppPrefs.getRooms(this).isNotEmpty() && !KefirBackgroundService.isRunning) {
            enabled = false
            AppPrefs.setBackgroundEnabled(this, false)
            KefirKeepAliveJobService.cancel(this)
        }
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Кефир"
        tile.icon = Icon.createWithResource(this, R.drawable.ic_notification)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (enabled) "Фон включён" else "Фон выключен"
        }
        tile.updateTile()
    }
}
