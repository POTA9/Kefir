package com.kefir.messenger

import android.content.Context
import org.json.JSONArray

data class RoomInfo(val roomId: String, val name: String)

object AppPrefs {
    private const val PREFS_NAME = "kefir_prefs"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_CURRENT_ROOM_ID = "current_room_id"
    private const val KEY_ROOMS_JSON = "rooms_json"
    private const val KEY_IS_FOREGROUND = "is_foreground"
    private const val KEY_BG_ENABLED = "bg_enabled"
    private const val KEY_TILE_PINNED = "tile_pinned"
    private const val KEY_BATTERY_PROMPTED = "battery_prompted"
    private const val KEY_LAST_TS_PREFIX = "last_ts_"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveSyncState(context: Context, userId: String, currentRoomId: String, roomsJson: String) {
        prefs(context).edit()
            .putString(KEY_USER_ID, userId)
            .putString(KEY_CURRENT_ROOM_ID, currentRoomId)
            .putString(KEY_ROOMS_JSON, roomsJson)
            .apply()
    }

    fun getUserId(context: Context): String =
        prefs(context).getString(KEY_USER_ID, "") ?: ""

    fun getCurrentRoomId(context: Context): String =
        prefs(context).getString(KEY_CURRENT_ROOM_ID, "") ?: ""

    fun setAppInForeground(context: Context, inForeground: Boolean) {
        prefs(context).edit().putBoolean(KEY_IS_FOREGROUND, inForeground).apply()
    }

    fun isAppInForeground(context: Context): Boolean =
        prefs(context).getBoolean(KEY_IS_FOREGROUND, false)

    fun setBackgroundEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BG_ENABLED, enabled).apply()
    }

    fun isBackgroundEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BG_ENABLED, false)

    fun setTilePinned(context: Context, pinned: Boolean) {
        prefs(context).edit().putBoolean(KEY_TILE_PINNED, pinned).apply()
    }

    fun isTilePinned(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TILE_PINNED, false)

    fun wasBatteryPrompted(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BATTERY_PROMPTED, false)

    fun setBatteryPrompted(context: Context, prompted: Boolean) {
        prefs(context).edit().putBoolean(KEY_BATTERY_PROMPTED, prompted).apply()
    }

    fun getRooms(context: Context): List<RoomInfo> {
        val raw = prefs(context).getString(KEY_ROOMS_JSON, "[]") ?: "[]"
        val list = mutableListOf<RoomInfo>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("roomId", "")
                val name = obj.optString("name", "Чат $id")
                if (id.isNotEmpty()) {
                    list.add(RoomInfo(id, name))
                }
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun getLastNotifiedTs(context: Context, roomId: String): Long =
        prefs(context).getLong(KEY_LAST_TS_PREFIX + roomId, 0L)

    fun setLastNotifiedTs(context: Context, roomId: String, ts: Long) {
        prefs(context).edit().putLong(KEY_LAST_TS_PREFIX + roomId, ts).apply()
    }
}
