package com.example.minibrowser

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.view.ContextThemeWrapper
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

class BrowserService : Service() {
    private val binder = LocalBinder()
    inner class LocalBinder : Binder() { fun get() = this@BrowserService }

    /** WebView hidup di service supaya halaman tetap jalan saat Activity di-stop. */
    lateinit var webView: WebView
        private set

    /** True selama ada halaman yang sedang dibuka (dipakai Activity setelah dibuat ulang). */
    var pageOpen = false
        private set

    /** 0 = Off, 1 = Always visible (default, selalu nyala), 2 = Always hidden */
    var spoofMode: Int = 1
        set(value) {
            if (field == value) return
            field = value
            if (::webView.isInitialized) applySpoof()
        }

    private var scriptHandler: ScriptHandler? = null
    private var clearHistoryPending = false

    private val docStartSupported: Boolean
        get() = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate() {
        super.onCreate()
        val ctx = ContextThemeWrapper(applicationContext, android.R.style.Theme_DeviceDefault_Light)
        webView = WebView(ctx).apply {
            visibility = View.GONE
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val s = request.url.scheme?.lowercase()
                    // Tetap di dalam app untuk http/https; skema lain (intent:, market:, dll) diblok.
                    return s != "http" && s != "https" && s != "about"
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    // Fallback untuk WebView lama yang tidak mendukung document-start script.
                    if (!docStartSupported) view.evaluateJavascript(spoofScript(spoofMode), null)
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    if (clearHistoryPending) {
                        view.clearHistory()
                        clearHistoryPending = false
                    }
                }
            }
        }
        applySpoof()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(1, n)
        }
        return START_STICKY
    }

    // ---- API untuk Activity ----

    fun loadUrl(url: String) {
        pageOpen = true
        clearHistoryPending = false
        applySpoof() // spoof hanya aktif setelah situs dibuka
        webView.loadUrl(url)
    }

    fun clearPage() {
        pageOpen = false
        webView.stopLoading()
        clearHistoryPending = true
        webView.loadUrl("about:blank")
    }

    /** @return true kalau history WebView dipakai untuk mundur satu halaman. */
    fun goBack(): Boolean {
        if (!webView.canGoBack()) return false
        webView.goBack()
        return true
    }

    // ---- Visibility spoof ----

    private fun applySpoof() {
        val js = spoofScript(spoofMode)
        if (docStartSupported) {
            scriptHandler?.remove()
            scriptHandler = WebViewCompat.addDocumentStartJavaScript(webView, js, setOf("*"))
        }
        webView.evaluateJavascript(js, null)
    }

    private fun spoofScript(mode: Int): String = """
        (function () {
          var w = window, d = document;
          w.__mbMode = $mode;
          if (w.__mbHooked) return;
          w.__mbHooked = true;
          var block = function (e) { if (w.__mbMode !== 0) e.stopImmediatePropagation(); };
          ['visibilitychange', 'webkitvisibilitychange', 'blur', 'pagehide', 'freeze'].forEach(function (n) {
            w.addEventListener(n, block, true);
            d.addEventListener(n, block, true);
          });
          function hook(name, fake) {
            var desc = Object.getOwnPropertyDescriptor(Document.prototype, name);
            if (!desc || !desc.get) return;
            Object.defineProperty(d, name, {
              configurable: true,
              get: function () { return w.__mbMode === 0 ? desc.get.call(d) : fake(); }
            });
          }
          var state = function () { return w.__mbMode === 2 ? 'hidden' : 'visible'; };
          var hid = function () { return w.__mbMode === 2; };
          hook('visibilityState', state);
          hook('webkitVisibilityState', state);
          hook('hidden', hid);
          hook('webkitHidden', hid);
          var realFocus = d.hasFocus;
          d.hasFocus = function () { return w.__mbMode === 0 ? realFocus.call(d) : w.__mbMode === 1; };
        })();
    """.trimIndent()

    // ---- Notifikasi ----

    private fun buildNotification(): Notification {
        val channelId = "minibrowser"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "Mini Browser", NotificationManager.IMPORTANCE_LOW)
            ch.description = "Keeps Mini Browser running in the background"
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("Mini Browser")
            .setContentText("Running in the background")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        scriptHandler?.remove()
        (webView.parent as? android.view.ViewGroup)?.removeView(webView)
        webView.destroy()
        @Suppress("DEPRECATION")
        stopForeground(true)
        super.onDestroy()
    }
}
