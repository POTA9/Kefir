package com.kefir.messenger

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.service.quicksettings.TileService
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
import com.google.firebase.database.ValueEventListener

class KefirBackgroundService : Service() {

    companion object {
        const val ACTION_SYNC_ROOMS = "com.kefir.messenger.ACTION_SYNC_ROOMS"
        const val ACTION_CLEAR_UNREAD_BADGE = "com.kefir.messenger.ACTION_CLEAR_UNREAD_BADGE"
        const val EXTRA_ROOM_ID = "roomId"
        private const val BG_CHANNEL_ID = "kefir_bg_channel_v3"
        private const val MSG_CHANNEL_ID = "kefir_msg_channel"
        private const val CALL_CHANNEL_ID = "kefir_call_channel"
        const val BG_NOTIF_ID = 1001
        @Volatile
        var isRunning: Boolean = false
        @Volatile
        var hasUnreadAlert: Boolean = false
    }

    private data class ListenerEntry(val query: Query, val listener: ChildEventListener)
    private data class CallListenerEntry(val query: Query, val listener: ValueEventListener)

    private val roomListeners = mutableMapOf<String, ListenerEntry>()
    private val callListeners = mutableMapOf<String, CallListenerEntry>()
    private val activeCallKeysByRoom = mutableMapOf<String, String>()
    private val unreadMsgIdsByRoom = mutableMapOf<String, MutableSet<String>>()
    private var database: FirebaseDatabase? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannels()
        startForegroundCompat()
        initFirebase()
        refreshRoomListeners()
        if (AppPrefs.isTilePinned(this)) {
            KefirKeepAliveJobService.schedule(this)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!AppPrefs.isBackgroundEnabled(this)) {
            KefirKeepAliveJobService.cancel(this)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_CLEAR_UNREAD_BADGE) {
            hasUnreadAlert = false
            unreadMsgIdsByRoom.clear()
        }
        clearCurrentRoomNotificationsIfForeground()
        startForegroundCompat()
        refreshRoomListeners()
        isRunning = true
        if (AppPrefs.isTilePinned(this)) {
            KefirKeepAliveJobService.schedule(this)
        }
        requestTileRefresh()
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        hasUnreadAlert = false
        clearAllListeners()
        requestTileRefresh()
        super.onDestroy()
    }

    private fun requestTileRefresh() {
        try {
            TileService.requestListeningState(this, ComponentName(this, KefirTileService::class.java))
        } catch (_: Exception) {
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!AppPrefs.isTilePinned(this)) {
            AppPrefs.setBackgroundEnabled(this, false)
            KefirKeepAliveJobService.cancel(this)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            stopSelf()
            super.onTaskRemoved(rootIntent)
            return
        }
        if (AppPrefs.isTilePinned(this) && AppPrefs.getRooms(this).isNotEmpty()) {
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
            val triggerAt = SystemClock.elapsedRealtime() + 1000L
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent)
            } else {
                alarmManager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent)
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildBackgroundNotification(hasUnread: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val iconRes = if (hasUnread) R.drawable.ic_notification else R.drawable.ic_bg_cup_empty

        return NotificationCompat.Builder(this, BG_CHANNEL_ID)
            .setContentTitle("Кефир")
            .setContentText("Ожидание новых сообщений в фоне")
            .setSmallIcon(iconRes)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setGroup("kefir_bg")
            .setContentIntent(openAppIntent)
            .build()
    }

    private fun startForegroundCompat() {
        val notification = buildBackgroundNotification(hasUnreadAlert)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(BG_NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(BG_NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(BG_NOTIF_ID, notification)
            }
        } catch (_: Exception) {
            try {
                startForeground(BG_NOTIF_ID, notification)
            } catch (_: Exception) {
            }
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
        val callToRemove = callListeners.keys.filter { it !in activeIds }
        for (id in callToRemove) {
            callListeners.remove(id)?.let { it.query.removeEventListener(it.listener) }
            activeCallKeysByRoom.remove(id)
            cancelIncomingCallNotification(id)
        }

        if (rooms.isEmpty()) {
            stopSelf()
            return
        }

        for (room in rooms) {
            if (!roomListeners.containsKey(room.roomId)) {
                checkUnreadMessagesAndAttach(db, room)
            }
            if (!callListeners.containsKey(room.roomId)) {
                attachCallListener(db, room)
            }
        }
    }

    private fun checkUnreadMessagesAndAttach(db: FirebaseDatabase, room: RoomInfo) {
        val messagesRef = db.getReference("rooms/${room.roomId}/messages")
        messagesRef.orderByKey().limitToLast(15).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val myUserId = AppPrefs.getUserId(this@KefirBackgroundService)
                var lastNotifiedTs = AppPrefs.getLastNotifiedTs(this@KefirBackgroundService, room.roomId)
                var hasUnreadToNotify = false
                var maxTsSeen = lastNotifiedTs

                for (child in snapshot.children) {
                    val key = child.key ?: continue
                    val ts = child.child("ts").getValue(Long::class.java) ?: 0L
                    val from = child.child("from").getValue(String::class.java) ?: ""
                    val deleted = child.child("deleted").getValue(Boolean::class.java) ?: false
                    val delivered = child.child("delivered").getValue(Boolean::class.java) ?: false

                    if (ts > maxTsSeen) {
                        maxTsSeen = ts
                    }
                    if (deleted || from.isEmpty() || from == myUserId) continue

                    val isNewerThanLast = lastNotifiedTs > 0L && ts > lastNotifiedTs
                    val isUndelivered = !delivered
                    if (isUndelivered || isNewerThanLast) {
                        hasUnreadToNotify = true
                        unreadMsgIdsByRoom.getOrPut(room.roomId) { mutableSetOf() }.add(key)
                    }
                }

                if (maxTsSeen > lastNotifiedTs) {
                    AppPrefs.setLastNotifiedTs(this@KefirBackgroundService, room.roomId, maxTsSeen)
                }

                if (hasUnreadToNotify) {
                    val isViewingThisRoom = AppPrefs.isAppInForeground(this@KefirBackgroundService) &&
                        AppPrefs.getCurrentRoomId(this@KefirBackgroundService) == room.roomId
                    if (!isViewingThisRoom) {
                        val latestName = AppPrefs.getRooms(this@KefirBackgroundService)
                            .firstOrNull { it.roomId == room.roomId }?.name ?: room.name
                        showIncomingMessageNotification(room.roomId, latestName)
                    }
                }

                attachRoomListener(db, room)
            }

            override fun onCancelled(error: DatabaseError) {
                attachRoomListener(db, room)
            }
        })
    }

    private fun attachRoomListener(db: FirebaseDatabase, room: RoomInfo) {
        if (roomListeners.containsKey(room.roomId)) return

        val query = db.getReference("rooms/${room.roomId}/messages")
            .orderByKey()
            .limitToLast(15)

        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val key = snapshot.key ?: return
                val ts = snapshot.child("ts").getValue(Long::class.java) ?: 0L
                val from = snapshot.child("from").getValue(String::class.java) ?: ""
                val deleted = snapshot.child("deleted").getValue(Boolean::class.java) ?: false

                val lastNotifiedTs = AppPrefs.getLastNotifiedTs(this@KefirBackgroundService, room.roomId)
                if (deleted) return
                val myUserId = AppPrefs.getUserId(this@KefirBackgroundService)
                if (from == myUserId) return
                if (ts <= lastNotifiedTs) return

                AppPrefs.setLastNotifiedTs(this@KefirBackgroundService, room.roomId, ts)

                val isViewingThisRoom = AppPrefs.isAppInForeground(this@KefirBackgroundService) &&
                    AppPrefs.getCurrentRoomId(this@KefirBackgroundService) == room.roomId
                if (isViewingThisRoom) return

                unreadMsgIdsByRoom.getOrPut(room.roomId) { mutableSetOf() }.add(key)

                val latestName = AppPrefs.getRooms(this@KefirBackgroundService)
                    .firstOrNull { it.roomId == room.roomId }?.name ?: room.name

                showIncomingMessageNotification(room.roomId, latestName)
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                val key = snapshot.key ?: return
                val deleted = snapshot.child("deleted").getValue(Boolean::class.java) ?: false
                if (deleted) {
                    handleMessageRevoked(room.roomId, key)
                }
            }

            override fun onChildRemoved(snapshot: DataSnapshot) {
                val key = snapshot.key ?: return
                handleMessageRevoked(room.roomId, key)
            }

            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }

        query.addChildEventListener(listener)
        roomListeners[room.roomId] = ListenerEntry(query, listener)
    }

    private fun callNotifId(roomId: String): Int = ("call_$roomId").hashCode()

    private fun attachCallListener(db: FirebaseDatabase, room: RoomInfo) {
        if (callListeners.containsKey(room.roomId)) return

        val query = db.getReference("rooms/${room.roomId}/callState")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val myUserId = AppPrefs.getUserId(this@KefirBackgroundService)
                val activePeers = mutableListOf<Pair<String, Long>>()

                for (child in snapshot.children) {
                    val uid = child.key ?: continue
                    if (uid.isEmpty() || uid == myUserId || child.value == null) continue
                    val joinedAt = child.child("joinedAt").getValue(Long::class.java) ?: 0L
                    activePeers.add(uid to joinedAt)
                }

                if (activePeers.isEmpty()) {
                    activeCallKeysByRoom.remove(room.roomId)
                    cancelIncomingCallNotification(room.roomId)
                    return
                }

                val sessionKey = activePeers
                    .sortedBy { it.first }
                    .joinToString(",") { "${it.first}@${it.second}" }

                if (AppPrefs.isAppInForeground(this@KefirBackgroundService)) {
                    cancelIncomingCallNotification(room.roomId)
                    return
                }

                if (activeCallKeysByRoom[room.roomId] == sessionKey) return
                activeCallKeysByRoom[room.roomId] = sessionKey

                val latestName = AppPrefs.getRooms(this@KefirBackgroundService)
                    .firstOrNull { it.roomId == room.roomId }?.name ?: room.name
                showIncomingCallNotification(room.roomId, latestName, activePeers.size)
            }

            override fun onCancelled(error: DatabaseError) {}
        }

        query.addValueEventListener(listener)
        callListeners[room.roomId] = CallListenerEntry(query, listener)
    }

    private fun showIncomingCallNotification(roomId: String, roomTitle: String, peerCount: Int) {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_ROOM_ID, roomId)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            callNotifId(roomId),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = if (peerCount > 1) "Входящий звонок ($peerCount уч.)" else "Входящий звонок"
        val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

        val notification = NotificationCompat.Builder(this, CALL_CHANNEL_ID)
            .setContentTitle(roomTitle)
            .setContentText(body)
            .setSmallIcon(R.drawable.ic_notification)
            .setAutoCancel(true)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(ringtoneUri)
            .setGroup("kefir_call_$roomId")
            .setContentIntent(pendingIntent)
            .build()
            .apply {
                flags = flags or Notification.FLAG_INSISTENT
            }

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(callNotifId(roomId), notification)
    }

    private fun cancelIncomingCallNotification(roomId: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(callNotifId(roomId))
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
            .setGroup("kefir_msg_$roomId")
            .setContentIntent(pendingIntent)
            .build()

        hasUnreadAlert = true
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(BG_NOTIF_ID, buildBackgroundNotification(true))
        manager.notify(roomId.hashCode(), notification)
    }

    private fun clearCurrentRoomNotificationsIfForeground() {
        if (!AppPrefs.isAppInForeground(this)) return
        val currentRoomId = AppPrefs.getCurrentRoomId(this)
        if (currentRoomId.isEmpty()) return

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(currentRoomId.hashCode())
        activeCallKeysByRoom.keys.toList().forEach { rid ->
            cancelIncomingCallNotification(rid)
        }
        val removed = unreadMsgIdsByRoom.remove(currentRoomId) != null
        if (removed && unreadMsgIdsByRoom.values.all { it.isEmpty() } && hasUnreadAlert) {
            hasUnreadAlert = false
        }
    }

    private fun handleMessageRevoked(roomId: String, messageKey: String) {
        val roomUnread = unreadMsgIdsByRoom[roomId] ?: return
        if (!roomUnread.remove(messageKey)) return

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (roomUnread.isEmpty()) {
            unreadMsgIdsByRoom.remove(roomId)
            manager.cancel(roomId.hashCode())
        }

        if (unreadMsgIdsByRoom.values.all { it.isEmpty() } && hasUnreadAlert) {
            hasUnreadAlert = false
            manager.notify(BG_NOTIF_ID, buildBackgroundNotification(false))
        }
    }

    private fun clearAllListeners() {
        roomListeners.values.forEach { it.query.removeEventListener(it.listener) }
        roomListeners.clear()
        callListeners.values.forEach { it.query.removeEventListener(it.listener) }
        callListeners.clear()
        activeCallKeysByRoom.keys.toList().forEach { cancelIncomingCallNotification(it) }
        activeCallKeysByRoom.clear()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            manager.deleteNotificationChannel("kefir_bg_channel_v2")

            val bgChannel = NotificationChannel(
                BG_CHANNEL_ID,
                "Фоновая работа",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Поддержание соединения для получения сообщений в фоне"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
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

            val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val callChannel = NotificationChannel(
                CALL_CHANNEL_ID,
                "Входящие звонки",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Уведомления о входящих звонках в Кефир"
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(ringtoneUri, audioAttrs)
            }
            manager.createNotificationChannel(callChannel)
        }
    }
}
