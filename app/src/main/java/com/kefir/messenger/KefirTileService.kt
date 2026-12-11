package com.kefir.messenger

import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat

class KefirTileService : TileService() {

    companion object {
        @Volatile
        private var lastActivatedAtMs: Long = 0L
    }

    override fun onTileAdded() {
        super.onTileAdded()
        syncAndApplyTileState()
    }

    override fun onStartListening() {
        super.onStartListening()
        syncAndApplyTileState()
    }

    override fun onClick() {
        super.onClick()
        val currentlyActive = AppPrefs.isBackgroundEnabled(this) &&
            (KefirBackgroundService.isRunning ||
                AppPrefs.getRooms(this).isEmpty() ||
                (System.currentTimeMillis() - lastActivatedAtMs) < 2500L)

        val newState = !currentlyActive
        AppPrefs.setBackgroundEnabled(this, newState)

        val serviceIntent = Intent(this, KefirBackgroundService::class.java).apply {
            action = KefirBackgroundService.ACTION_SYNC_ROOMS
        }

        if (newState) {
            lastActivatedAtMs = System.currentTimeMillis()
            KefirKeepAliveJobService.schedule(this)
            if (AppPrefs.getRooms(this).isNotEmpty()) {
                try {
                    ContextCompat.startForegroundService(this, serviceIntent)
                } catch (_: Exception) {
                }
            }
        } else {
            lastActivatedAtMs = 0L
            KefirKeepAliveJobService.cancel(this)
            stopService(serviceIntent)
        }

        applyTileState(newState)
    }

    private fun syncAndApplyTileState() {
        var enabled = AppPrefs.isBackgroundEnabled(this)
        val withinGraceWindow = (System.currentTimeMillis() - lastActivatedAtMs) < 2500L
        if (enabled && !withinGraceWindow && AppPrefs.getRooms(this).isNotEmpty() && !KefirBackgroundService.isRunning) {
            enabled = false
            AppPrefs.setBackgroundEnabled(this, false)
            KefirKeepAliveJobService.cancel(this)
        }
        applyTileState(enabled)
    }

    private fun applyTileState(enabled: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Кефир"
        tile.icon = Icon.createWithResource(this, R.drawable.ic_notification)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (enabled) "Фон включён" else "Фон выключен"
        }
        tile.updateTile()
    }
}
