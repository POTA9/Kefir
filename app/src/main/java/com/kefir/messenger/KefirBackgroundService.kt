package com.kefir.messenger

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.Query

class KefirBackgroundService : Service() {

    companion object {
        const val ACTION_SYNC_ROOMS = "com.kefir.messenger.ACTION_SYNC_ROOMS"
        const val EXTRA_ROOM_ID = "roomId"
        private const val BG_CHANNEL_ID = "kefir_bg_channel"
        private const val MSG_CHANNEL_ID = "kefir_msg_channel"
        private const val BG_NOTIF_ID = 1001
    }

    private data class ListenerEntry(val query: Query, val listener: ChildEventListener)

    private val roomListeners = mutableMapOf<String, ListenerEntry>()
    private var database: FirebaseDatabase? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        startForegroundCompat()
        initFirebase()
        refreshRoomListeners()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!AppPrefs.isBackgroundEnabled(this)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundCompat()
        refreshRoomListeners()
        return START_STICKY
    }

    override fun onDestroy() {
        clearAllListeners()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (AppPrefs.isBackgroundEnabled(this) && AppPrefs.getRooms(this).isNotEmpty()) {
            val restartIntent = Intent(applicationContext, KefirBackgroundService::class.java).apply {
                action = ACTION_SYNC_ROOMS
            }
            val pendingIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(
                    applicationContext,
                    1,
                    restartIntent,
                    PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                PendingIntent.getService(
                    applicationContext,
                    1,
                    restartIntent,
                    PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
                )
            }
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarmManager.set(
                AlarmManager.ELAPSED_REALTIME,
                SystemClock.elapsedRealtime() + 2000L,
                pendingIntent
            )
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundCompat() {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, BG_CHANNEL_ID)
            .setContentTitle("Кефир")
            .setContentText("Ожидание новых сообщений в фоне")
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(openAppIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(BG_NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(BG_NOTIF_ID, notification)
        }
    }

    private fun initFirebase() {
        if (FirebaseApp.getApps(this).isEmpty()) {
            val options = FirebaseOptions.Builder()
                .setApiKey("AIzaSyAR21MKU5STNWCrU16Xs_mLY6niK86raM4")
                .setApplicationId("1:244516690744:web:d3d81fb91880036bf13fcd")
                .setDatabaseUrl("https://messi-cfd69-default-rtdb.firebaseio.com")
                .setProjectId("messi-cfd69")
                .build()
            FirebaseApp.initializeApp(this, options)
        }
        database = FirebaseDatabase.getInstance()
    }

    private fun refreshRoomListeners() {
        val db = database ?: return
        val rooms = AppPrefs.getRooms(this)
        val activeIds = rooms.map { it.roomId }.toSet()

        val toRemove = roomListeners.keys.filter { it !in activeIds }
        for (id in toRemove) {
            roomListeners.remove(id)?.let { it.query.removeEventListener(it.listener) }
        }

        if (rooms.isEmpty()) {
            stopSelf()
            return
        }

        for (room in rooms) {
            if (!roomListeners.containsKey(room.roomId)) {
                attachRoomListener(db, room)
            }
        }
    }

    private fun attachRoomListener(db: FirebaseDatabase, room: RoomInfo) {
        val query = db.getReference("rooms/${room.roomId}/messages")
            .orderByKey()
            .limitToLast(1)

        val listenerAttachedAt = System.currentTimeMillis()
        var initialSnapshotHandled = false

        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val ts = snapshot.child("ts").getValue(Long::class.java) ?: 0L
                val from = snapshot.child("from").getValue(String::class.java) ?: ""
                val deleted = snapshot.child("deleted").getValue(Boolean::class.java) ?: false

                val lastNotifiedTs = AppPrefs.getLastNotifiedTs(this@KefirBackgroundService, room.roomId)

                if (!initialSnapshotHandled) {
                    initialSnapshotHandled = true
                    if (ts > lastNotifiedTs) {
                        AppPrefs.setLastNotifiedTs(this@KefirBackgroundService, room.roomId, ts)
                    }
                    return
                }

                if (deleted) return
                val myUserId = AppPrefs.getUserId(this@KefirBackgroundService)
                if (from == myUserId) return
                if (ts <= lastNotifiedTs || ts < listenerAttachedAt - 3000L) return

                AppPrefs.setLastNotifiedTs(this@KefirBackgroundService, room.roomId, ts)

                val isViewingThisRoom = AppPrefs.isAppInForeground(this@KefirBackgroundService) &&
                    AppPrefs.getCurrentRoomId(this@KefirBackgroundService) == room.roomId
                if (isViewingThisRoom) return

                val latestName = AppPrefs.getRooms(this@KefirBackgroundService)
                    .firstOrNull { it.roomId == room.roomId }?.name ?: room.name

                showIncomingMessageNotification(room.roomId, latestName)
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }

        query.addChildEventListener(listener)
        roomListeners[room.roomId] = ListenerEntry(query, listener)
    }

    private fun showIncomingMessageNotification(roomId: String, roomTitle: String) {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_ROOM_ID, roomId)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            roomId.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, MSG_CHANNEL_ID)
            .setContentTitle(roomTitle)
            .setContentText("• Новое сообщение")
            .setSmallIcon(R.drawable.ic_notification)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(pendingIntent)
            .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(roomId.hashCode(), notification)
    }

    private fun clearAllListeners() {
        roomListeners.values.forEach { it.query.removeEventListener(it.listener) }
        roomListeners.clear()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val bgChannel = NotificationChannel(
                BG_CHANNEL_ID,
                "Фоновая работа",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "Поддержание соединения для получения сообщений в фоне"
                setShowBadge(false)
                setSound(null, null)
            }
            manager.createNotificationChannel(bgChannel)

            val msgChannel = NotificationChannel(
                MSG_CHANNEL_ID,
                "Новые сообщения",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Уведомления о входящих сообщениях в Кефир"
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(msgChannel)
        }
    }
}
