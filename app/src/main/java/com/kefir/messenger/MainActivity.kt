package com.kefir.messenger

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ComponentName
import android.app.NotificationManager
import android.content.Intent
import android.service.quicksettings.TileService
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var pendingRoomToOpen: String? = null
    private var isPageLoaded = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        startBackgroundServiceIfNeeded()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.parseColor("#0b0b16")
        window.navigationBarColor = Color.parseColor("#0b0b16")

        pendingRoomToOpen = intent?.getStringExtra(KefirBackgroundService.EXTRA_ROOM_ID)

        webView = WebView(this)
        setContentView(webView)

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView.settings.apply {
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

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                isPageLoaded = true
                val roomId = pendingRoomToOpen
                if (!roomId.isNullOrEmpty()) {
                    pendingRoomToOpen = null
                    openRoomInWebView(roomId)
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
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
                    "(function(){var s=document.getElementById('sidebar');if(s&&s.classList.contains('open')){if(typeof closeSidebarNow==='function')closeSidebarNow();return 'closed';}return 'exit';})()"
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val roomId = intent.getStringExtra(KefirBackgroundService.EXTRA_ROOM_ID)
        if (!roomId.isNullOrEmpty()) {
            if (isPageLoaded) {
                openRoomInWebView(roomId)
            } else {
                pendingRoomToOpen = roomId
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

    private fun openRoomInWebView(roomId: String) {
        val safeRoomId = JSONObject.quote(roomId)
        webView.post {
            webView.evaluateJavascript("if(window.openRoomFromAndroid){window.openRoomFromAndroid($safeRoomId);}", null)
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
    }
}
