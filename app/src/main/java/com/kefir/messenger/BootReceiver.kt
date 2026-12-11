package com.kefir.messenger

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            if (AppPrefs.isBackgroundEnabled(context) && AppPrefs.getRooms(context).isNotEmpty()) {
                val serviceIntent = Intent(context, KefirBackgroundService::class.java).apply {
                    this.action = KefirBackgroundService.ACTION_SYNC_ROOMS
                }
                ContextCompat.startForegroundService(context, serviceIntent)
            }
        }
    }
}
