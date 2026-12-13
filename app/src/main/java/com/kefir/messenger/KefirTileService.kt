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
        if (AppPrefs.isTilePinned(this) && AppPrefs.getRooms(this).isNotEmpty() && !KefirBackgroundService.isRunning) {
            try {
                val intent = Intent(this, KefirBackgroundService::class.java).apply {
                    action = KefirBackgroundService.ACTION_SYNC_ROOMS
                }
                ContextCompat.startForegroundService(this, intent)
                KefirKeepAliveJobService.schedule(this)
                lastActivatedAtMs = System.currentTimeMillis()
            } catch (_: Exception) {
            }
        }
        syncAndApplyTileState()
    }

    override fun onClick() {
        super.onClick()
        val withinGraceWindow = (System.currentTimeMillis() - lastActivatedAtMs) < 2500L
        val currentlyActive = AppPrefs.isTilePinned(this) ||
            KefirBackgroundService.isRunning ||
            (AppPrefs.isBackgroundEnabled(this) && withinGraceWindow)

        val newState = !currentlyActive
        AppPrefs.setTilePinned(this, newState)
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
            applyTileState(
                active = KefirBackgroundService.isRunning || AppPrefs.isAppInForeground(this) || AppPrefs.getRooms(this).isNotEmpty(),
                pinned = true
            )
        } else {
            lastActivatedAtMs = 0L
            KefirKeepAliveJobService.cancel(this)
            stopService(serviceIntent)
            applyTileState(
                active = AppPrefs.isAppInForeground(this),
                pinned = false
            )
        }
    }

    private fun syncAndApplyTileState() {
        val withinGraceWindow = (System.currentTimeMillis() - lastActivatedAtMs) < 2500L
        val canReceive = KefirBackgroundService.isRunning ||
            AppPrefs.isAppInForeground(this) ||
            (AppPrefs.isTilePinned(this) && withinGraceWindow && AppPrefs.getRooms(this).isNotEmpty())
        applyTileState(active = canReceive, pinned = AppPrefs.isTilePinned(this))
    }

    private fun applyTileState(active: Boolean, pinned: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Кефир"
        tile.icon = Icon.createWithResource(this, R.drawable.ic_notification)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                active && pinned -> "Уведомления вкл (закреплено)"
                active -> "Уведомления вкл"
                else -> "Уведомления выкл"
            }
        }
        tile.updateTile()
    }
}
