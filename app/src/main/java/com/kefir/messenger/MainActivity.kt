package com.kefir.messenger

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.service.quicksettings.TileService
import android.text.InputType
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var pendingRoomToOpen: String? = null
    private var pendingOpenAttachments = false
    private var isPageLoaded = false
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var pendingWebPermissionRequest: PermissionRequest? = null

    private val mediaPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val req = pendingWebPermissionRequest ?: return@registerForActivityResult
        pendingWebPermissionRequest = null
        val allowed = mutableListOf<String>()
        req.resources.forEach { res ->
            when (res) {
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> {
                    val ok = results[Manifest.permission.RECORD_AUDIO] == true ||
                        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (ok) allowed.add(res)
                }
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> {
                    val ok = results[Manifest.permission.CAMERA] == true ||
                        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    if (ok) allowed.add(res)
                }
            }
        }
        if (allowed.isNotEmpty()) {
            req.grant(allowed.toTypedArray())
        } else {
            req.deny()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        startBackgroundServiceIfNeeded()
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback ?: return@registerForActivityResult
        filePathCallback = null
        val uris = mutableListOf<Uri>()
        if (result.resultCode == RESULT_OK && result.data != null) {
            val data = result.data!!
            val clipData = data.clipData
            if (clipData != null) {
                for (i in 0 until clipData.itemCount) {
                    clipData.getItemAt(i).uri?.let { uris.add(it) }
                }
            } else {
                data.data?.let { uris.add(it) }
            }
        }
        callback.onReceiveValue(if (uris.isNotEmpty()) uris.toTypedArray() else null)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.parseColor("#0b0b16")
        window.navigationBarColor = Color.parseColor("#0b0b16")

        pendingRoomToOpen = intent?.getStringExtra(KefirBackgroundService.EXTRA_ROOM_ID)
        pendingOpenAttachments = intent?.getBooleanExtra(EXTRA_OPEN_ATTACHMENTS, false) ?: false

        webView = WebView(this)
        setContentView(webView)

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView.settings.apply {
            mediaPlaybackRequiresUserGesture = false
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
        }

        webView.setBackgroundColor(Color.parseColor("#0b0b16"))
        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                return assetLoader.shouldInterceptRequest(request.url)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url ?: return false
                if (url.host == "appassets.androidplatform.net") return false
                if (url.scheme == "http" || url.scheme == "https") {
                    openExternalUrl(url)
                    return true
                }
                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                isPageLoaded = true
                val roomId = pendingRoomToOpen
                val openAtt = pendingOpenAttachments
                if (!roomId.isNullOrEmpty()) {
                    pendingRoomToOpen = null
                    pendingOpenAttachments = false
                    openRoomInWebView(roomId, openAtt)
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest?) {
                if (request == null) return
                runOnUiThread {
                    val needed = mutableListOf<String>()
                    val grantable = mutableListOf<String>()
                    request.resources.forEach { res ->
                        when (res) {
                            PermissionRequest.RESOURCE_AUDIO_CAPTURE -> {
                                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                    grantable.add(res)
                                } else {
                                    needed.add(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                            PermissionRequest.RESOURCE_VIDEO_CAPTURE -> {
                                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                    grantable.add(res)
                                } else {
                                    needed.add(Manifest.permission.CAMERA)
                                }
                            }
                        }
                    }
                    if (needed.isEmpty()) {
                        if (grantable.isNotEmpty()) request.grant(grantable.toTypedArray()) else request.deny()
                    } else {
                        pendingWebPermissionRequest?.deny()
                        pendingWebPermissionRequest = request
                        mediaPermissionLauncher.launch(needed.distinct().toTypedArray())
                    }
                }
            }
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                return try {
                    val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                    fileChooserLauncher.launch(Intent.createChooser(intent, "Выберите файл"))
                    true
                } catch (_: Exception) {
                    this@MainActivity.filePathCallback = null
                    false
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message?
            ): Boolean {
                val href = view?.hitTestResult?.extra
                if (!href.isNullOrEmpty() && (href.startsWith("http://") || href.startsWith("https://"))) {
                    openExternalUrl(Uri.parse(href))
                }
                val tempWebView = WebView(this@MainActivity).apply {
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            v: WebView?,
                            req: WebResourceRequest?
                        ): Boolean {
                            val u = req?.url
                            if (u != null && (u.scheme == "http" || u.scheme == "https")) {
                                openExternalUrl(u)
                            }
                            v?.destroy()
                            return true
                        }
                    }
                }
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                transport.webView = tempWebView
                resultMsg.sendToTarget()
                return true
            }

            override fun onJsAlert(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?
            ): Boolean {
                AlertDialog.Builder(this@MainActivity)
                    .setMessage(message)
                    .setPositiveButton("OK") { _, _ -> result?.confirm() }
                    .setOnCancelListener { result?.cancel() }
                    .show()
                return true
            }

            override fun onJsConfirm(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?
            ): Boolean {
                AlertDialog.Builder(this@MainActivity)
                    .setMessage(message)
                    .setPositiveButton("Да") { _, _ -> result?.confirm() }
                    .setNegativeButton("Отмена") { _, _ -> result?.cancel() }
                    .setOnCancelListener { result?.cancel() }
                    .show()
                return true
            }

            override fun onJsPrompt(
                view: WebView?,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult?
            ): Boolean {
                val input = EditText(this@MainActivity).apply {
                    inputType = InputType.TYPE_CLASS_TEXT
                    setText(defaultValue ?: "")
                    setSelection(text.length)
                }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(message ?: "")
                    .setView(input)
                    .setPositiveButton("OK") { _, _ -> result?.confirm(input.text.toString()) }
                    .setNegativeButton("Отмена") { _, _ -> result?.cancel() }
                    .setOnCancelListener { result?.cancel() }
                    .show()
                return true
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                webView.evaluateJavascript(
                    "(function(){var a=document.getElementById('attachmentsPanel');if(a&&a.classList.contains('active')){var b=document.getElementById('attBackBtn');if(b)b.click();return 'closed';}var s=document.getElementById('sidebar');if(s&&s.classList.contains('open')){if(typeof closeSidebarNow==='function')closeSidebarNow();return 'closed';}return 'exit';})()"
                ) { res ->
                    if (res != "\"closed\"") {
                        moveTaskToBack(true)
                    }
                }
            }
        })

        AppPrefs.setBackgroundEnabled(this, true)
        requestNotificationPermissionIfNeeded()
        webView.loadUrl("https://appassets.androidplatform.net/assets/www/index.html")
    }

    private fun openExternalUrl(uri: Uri) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val roomId = intent.getStringExtra(KefirBackgroundService.EXTRA_ROOM_ID)
        val openAtt = intent.getBooleanExtra(EXTRA_OPEN_ATTACHMENTS, false)
        if (!roomId.isNullOrEmpty()) {
            if (isPageLoaded) {
                openRoomInWebView(roomId, openAtt)
            } else {
                pendingRoomToOpen = roomId
                pendingOpenAttachments = openAtt
            }
        }
    }

    override fun onStart() {
        super.onStart()
        AppPrefs.setAppInForeground(this, true)
        AppPrefs.setBackgroundEnabled(this, true)
        startBackgroundServiceIfNeeded()
        refreshQuickTile()
    }

    private fun clearUnreadNotifications() {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                nm.activeNotifications
                    .filter { it.id != KefirBackgroundService.BG_NOTIF_ID }
                    .forEach { nm.cancel(it.id) }
            }
            if (KefirBackgroundService.hasUnreadAlert) {
                KefirBackgroundService.hasUnreadAlert = false
                if (KefirBackgroundService.isRunning) {
                    val intent = Intent(this, KefirBackgroundService::class.java).apply {
                        action = KefirBackgroundService.ACTION_CLEAR_UNREAD_BADGE
                    }
                    startService(intent)
                }
            }
        } catch (_: Exception) {
        }
    }

    override fun onResume() {
        super.onResume()
        AppPrefs.setAppInForeground(this, true)
        clearUnreadNotifications()
        webView.onResume()
        if (isPageLoaded) {
            webView.post {
                webView.evaluateJavascript("if(window.onAndroidResume){window.onAndroidResume();}", null)
            }
        }
        refreshQuickTile()
    }

    override fun onPause() {
        super.onPause()
        webView.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            AppPrefs.setAppInForeground(this, false)
            refreshQuickTile()
        }
    }

    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations && !AppPrefs.isTilePinned(this)) {
            AppPrefs.setBackgroundEnabled(this, false)
            KefirKeepAliveJobService.cancel(this)
            try {
                stopService(Intent(this, KefirBackgroundService::class.java))
            } catch (_: Exception) {
            }
            refreshQuickTile()
        }
        super.onDestroy()
    }

    private fun refreshQuickTile() {
        try {
            TileService.requestListeningState(this, ComponentName(this, KefirTileService::class.java))
        } catch (_: Exception) {
        }
    }

    private fun openRoomInWebView(roomId: String, openAttachments: Boolean = false) {
        val safeRoomId = JSONObject.quote(roomId)
        val flag = if (openAttachments) "true" else "false"
        webView.post {
            webView.evaluateJavascript("if(window.openRoomFromAndroid){window.openRoomFromAndroid($safeRoomId,$flag);}", null)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        startBackgroundServiceIfNeeded()
    }

    private fun startBackgroundServiceIfNeeded() {
        try {
            val intent = Intent(this, KefirBackgroundService::class.java).apply {
                action = KefirBackgroundService.ACTION_SYNC_ROOMS
            }
            if (AppPrefs.isBackgroundEnabled(this) && AppPrefs.getRooms(this).isNotEmpty()) {
                ContextCompat.startForegroundService(this, intent)
                if (AppPrefs.isTilePinned(this)) {
                    KefirKeepAliveJobService.schedule(this)
                }
            } else {
                KefirKeepAliveJobService.cancel(this)
                stopService(intent)
            }
        } catch (_: Exception) {
        }
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun syncState(userId: String, currentRoomId: String, roomsJson: String) {
            AppPrefs.saveSyncState(applicationContext, userId, currentRoomId, roomsJson)
            val intent = Intent(applicationContext, KefirBackgroundService::class.java).apply {
                action = KefirBackgroundService.ACTION_SYNC_ROOMS
            }
            try {
                if (AppPrefs.isBackgroundEnabled(applicationContext) && AppPrefs.getRooms(applicationContext).isNotEmpty()) {
                    ContextCompat.startForegroundService(applicationContext, intent)
                } else {
                    applicationContext.stopService(intent)
                }
            } catch (_: Exception) {
            }
        }

        @JavascriptInterface
        fun copyText(text: String) {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Kefir", text))
        }

        @JavascriptInterface
        fun saveFileBase64(base64Data: String, fileName: String, mimeType: String) {
            try {
                val safeName = fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "file" }
                val bytes = Base64.decode(base64Data, Base64.DEFAULT)
                val safeMime = mimeType.ifBlank { "application/octet-stream" }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                        put(MediaStore.Downloads.MIME_TYPE, safeMime)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) {
                        contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    if (!dir.exists()) dir.mkdirs()
                    FileOutputStream(File(dir, safeName)).use { it.write(bytes) }
                }
                runOnUiThread {
                    Toast.makeText(applicationContext, "Сохранено в Загрузки: $safeName", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                runOnUiThread {
                    Toast.makeText(applicationContext, "Не удалось сохранить файл", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun notifyAttachment(roomTitle: String, fileName: String, sizeText: String, roomId: String) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    applicationContext,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) return
            }
            try {
                val intent = Intent(applicationContext, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(KefirBackgroundService.EXTRA_ROOM_ID, roomId)
                    putExtra(EXTRA_OPEN_ATTACHMENTS, true)
                }
                val pi = PendingIntent.getActivity(
                    applicationContext,
                    ("att_$roomId").hashCode(),
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notification = NotificationCompat.Builder(applicationContext, "kefir_msg_channel")
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(roomTitle.ifBlank { "Кефир" })
                    .setContentText("📎 Новое вложение: $fileName$sizeText")
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setContentIntent(pi)
                    .build()
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(("att_$roomId").hashCode(), notification)
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_ATTACHMENTS = "openAttachments"
    }
}
